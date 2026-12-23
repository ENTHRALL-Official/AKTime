"""Проверка АКТ. Без --online читает локальный кэш. Не изменяет редакционные ответы."""
from concurrent.futures import ThreadPoolExecutor
from datetime import date, timedelta
from pathlib import Path
import argparse
import hashlib
import io
import json
import re
import sys
import zipfile
from urllib.parse import unquote, urljoin, urlsplit

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
CACHE = HERE / ".cache" / "checked"
sys.path.insert(0, str(HERE / ".deps"))
import requests
from lxml import html, etree

REVIEWED = json.loads((HERE / "reviewed.json").read_text(encoding="utf8"))
MAX_SIZE = 12 * 1024 * 1024
USER_AGENT = "Mozilla/5.0 (compatible; AKTime/2.0; +https://arcotel.ru)"


def canonical(content, kind):
    if kind == "html":
        return re.sub(rb"\?[0-9]{5,}(?=['\"])", b"", content).replace(b"\r\n", b"\n")
    return content


def clean(node):
    return " ".join(node.text_content().split())


def fetch(url, online):
    if urlsplit(url).netloc != "arcotel.ru" or not url.startswith("https://arcotel.ru/"):
        raise ValueError("Проверьте адрес источника")
    path = CACHE / hashlib.sha256(url.encode()).hexdigest()
    if not online:
        return path.read_bytes()
    for attempt in range(3):
        try:
            return fetch_to(url, path)
        except requests.RequestException:
            if attempt == 2:
                raise


def fetch_to(url, path):
    with requests.get(url, timeout=(18, 30), stream=True, allow_redirects=False,
                      headers={"User-Agent": USER_AGENT}) as response:
        if response.status_code != 200:
            raise ValueError(f"HTTP {response.status_code}")
        data = bytearray()
        for block in response.iter_content(chunk_size=16384):
            data.extend(block)
            if len(data) > MAX_SIZE:
                raise ValueError("Слишком большой файл")
    path.write_bytes(data)
    return bytes(data)


def validate(content, kind, doc):
    if not content or len(content) > MAX_SIZE:
        raise ValueError("Неверный размер")
    if kind == "pdf":
        import pymupdf
        if not content.startswith(b"%PDF-") or b"%%EOF" not in content[-4096:]:
            raise ValueError("Некорректный PDF")
        with pymupdf.open(stream=content, filetype="pdf") as f:
            if f.is_encrypted or f.is_repaired or len(f) != doc["pages"]:
                raise ValueError("Структура PDF изменилась")
            # Для сканов сохраняем растровые страницы для ручной сверки.
            for i, p in enumerate(f, 1):
                if len(p.get_text().strip()) < 100:
                    p.get_pixmap(matrix=pymupdf.Matrix(1.4, 1.4)).save(CACHE / f'{doc["documentId"]}-{i}.png')
    elif kind == "docx":
        with zipfile.ZipFile(io.BytesIO(content)) as z:
            if sum(item.file_size for item in z.infolist()) > MAX_SIZE:
                raise ValueError("Документ превышает лимит")
            text = etree.fromstring(z.read("word/document.xml"), parser=etree.XMLParser(resolve_entities=False))
            if "СПбГУТ" not in "".join(text.itertext()):
                raise ValueError("Неизвестная форма")
    elif kind == "html":
        dom = html.fromstring(content.decode("utf8"))
        if dom.xpath('//input[@type="password"]') or not dom.xpath('//title'):
            raise ValueError("Вместо источника форма входа или ошибка")
    else:
        raise ValueError("Неизвестный формат")
    return hashlib.sha256(canonical(content, kind)).hexdigest()


def extract_rooms(content):
    rooms = {}
    for row in html.fromstring(content.decode("utf8")).xpath("//tr"):
        cells = [clean(cell) for cell in row.xpath("./td")]
        if len(cells) < 2 or "Папанина" not in cells[0]:
            continue
        room = re.fullmatch(r"Ауд\.\s*(\d+[а-я]?)\.?\s+(.+)", cells[1])
        if not room:
            continue
        building = re.search(r"((?:учебный|лабораторный) корпус)\s*,\s*(\d этаж)", cells[0])
        if not building:
            raise ValueError("Не удалось прочитать адрес аудитории")
        number, purpose = room.groups()
        info = dict(number=number, address="Архангельск, ул. Папанина, 24",
                    building=building[1].capitalize(), floor=building[2], purpose=purpose.split(". ")[0].rstrip("."))
        if number in rooms:
            if rooms[number]["building"] != info["building"] or rooms[number]["floor"] != info["floor"]:
                raise ValueError(f"Конфликт аудитории {number}")
            if info["purpose"] not in rooms[number]["purpose"]:
                rooms[number]["purpose"] += " · " + info["purpose"]
        else:
            rooms[number] = info
    if len(rooms) < 40:
        raise ValueError("Список аудиторий неполон")
    return list(rooms.values())


def audit(online):
    CACHE.mkdir(exist_ok=True, parents=True)
    links = {u for d in REVIEWED.values() for u in (d["url"], d["sourceUrl"])}
    with ThreadPoolExecutor(2) as pool:
        source = dict(zip(sorted(links), pool.map(lambda url: fetch(url, online), sorted(links))))
    changed = []
    for key, doc in REVIEWED.items():
        digest = validate(source[doc["url"]], doc["type"], doc)
        if digest != doc["checksum"]:
            changed.append((key, digest))
        if doc["sourceUrl"] != doc["url"]:
            dom = html.fromstring(source[doc["sourceUrl"]].decode("utf8"))
            links = [unquote(urljoin(doc["sourceUrl"], a).replace(":443/", "/")) for a in dom.xpath('//a/@href')]
            if unquote(doc["url"]) not in links:
                raise ValueError(f"{key} · пропала ссылка на странице")
    if changed:
        raise ValueError(f"Документы изменились. Проверьте новую редакцию вручную. {changed}")
    return extract_rooms(source[REVIEWED["objects"]["url"]])


def build(rooms):
    from questions import questions, help_items
    answers = []
    for row in questions:
        title, answer, actions, tags, scope, key, page, section, contact, phone, address, form = questions[row]
        d = REVIEWED[key].copy()
        if not 0 <= page <= d.pop("pages"):
            raise ValueError(f"{row} · нет такой страницы")
        if date.fromisoformat(d["expires"]) < date.today():
            raise ValueError(f"{key} · проверьте актуальность")
        if not scope or not title or not actions or not section:
            raise ValueError(f"{row} · незаполненное поле")
        d.update(id=row, title=title, answer=answer, steps=actions, keywords=tags,
                 topicId=row.split("-")[0], scope=scope, page=page, section=section,
                 contact=contact, phone=phone, address=address, form=form)
        if "2026/2027" in scope:
            d.update(yearEnd="2027-08-31")
        if key == "contract":
            d.update(yearEnd="2026-12-31")
        answers.append(d)
    for answer_id, module, title, answer in help_items:
        answers.append(dict(id=answer_id, topicId="app", title=title, answer=answer,
            scope="Личная функция AKTime", steps=[], documentId="app-" + module, keywords=module, version="1",
            sourceTitle="Помощь по AKTime", sourceUrl="", url="", publisher="AKTime", type="app",
            section=title, revision="", checked="", expires="", checksum=""))
    for a in answers:
        a["related"] = [x["id"] for x in answers if x["topicId"] == a["topicId"] and a["id"] != x["id"]][:4]
        a["actionIds"] = [hashlib.sha256(step.encode()).hexdigest()[:12] for step in a["steps"]]
    validate_catalog(answers)
    out = ROOT / "core/guide/src/main/assets/akt-guide.json"
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(dict(edition=2, answers=answers, rooms=rooms), ensure_ascii=False, indent=2) + "\n", encoding="utf8")
    report(answers, rooms)


def validate_catalog(answers):
    from questions import help_items
    official = [a for a in answers if a["topicId"] != "app"]
    for key in ("title", "id", "answer"):
        if len({a[key] for a in answers}) != len(answers):
            raise ValueError(f"Дублируется {key}")
    if len(official) < 40 or len({a["topicId"] for a in official}) < 10 or len(answers)-len(official) != len(help_items):
        raise ValueError("Неполный набор")
    ids = {a["id"] for a in answers}
    for a in answers:
        if any(key not in ids for key in a["related"]):
            raise ValueError("Неизвестный переход")
    if set(REVIEWED) != {a["documentId"] for a in official}:
        raise ValueError("Есть неиспользованный или неизвестный источник")


TOPICS = {
    "schedule": "Расписание и замены", "exams": "Сессия и долги",
    "practice": "Практика", "projects": "Курсовые и дипломы",
    "support": "Стипендии и поддержка", "dorm": "Общежитие",
    "forms": "Справки и обращения", "campus": "Корпуса и доступность",
    "work": "Работа", "digital": "Пропуск и сервисы",
}


def render_report(answers, rooms):
    official = [a for a in answers if a["topicId"] != "app"]
    topics = list(dict.fromkeys(a["topicId"] for a in official))
    dates = sorted({date.fromisoformat(a["checked"]) for a in official})
    checked = f"{dates[0]:%d.%m.%Y}"
    if len(dates) > 1:
        checked += f" — {dates[-1]:%d.%m.%Y}"
    sources = {a["documentId"] for a in official}
    lines = ["# Источники справочника АКТ", "",
        "[Документация](README.md) · [Как пользоваться справочником](USER_GUIDE.md#справочник-акт) · "
        "[Как обновить источники](#повторная-проверка)", "",
        "| Проверка источников | Вопросы | Первоисточники | Аудитории | Подсказки AKTime |",
        "| --- | ---: | ---: | ---: | ---: |",
        f'| {checked} | {len(official)} | '
        f'{len(sources)} | {len(rooms)} | {len(answers) - len(official)} |', "",
        "Выберите тему и откройте ссылку в колонке «Источник». Номер PDF соответствует странице в просмотрщике. "
        "Проверьте учебный год, филиал и редакцию документа. Сроки и условия могут измениться после даты сверки. "
        "Подсказки AKTime описывают функции приложения и учитываются отдельно.", "",
        "## Темы", ""]
    for topic in topics:
        title = TOPICS[topic]
        lines.append(f'- [{title}](#{title.lower().replace(" ", "-")})')
    for topic in topics:
        lines += ["", f"## {TOPICS[topic]}", "",
                  "| Вопрос | Источник | Где искать | Редакция |", "| --- | --- | --- | --- |"]
        for a in official:
            if a["topicId"] != topic:
                continue
            pos = a["section"] + (f' · PDF, с. {a["page"]}' if a["page"] else "")
            lines.append(f'| {a["title"]} | [{a["sourceTitle"]}]({a["url"]}) | {pos} | {a["revision"]} |')
        lines += ["", "[К темам](#темы)"]
    lines += ["", "## Повторная проверка", "",
        "Порядок работы со встроенной редакцией описан в [архитектуре](ARCHITECTURE.md#обновление-справочника). "
        "Для пересборки только этой страницы из встроенного каталога используйте `python tools/guide/audit.py --report`. "
        "Команда сохраняет даты исходной сверки.", "",
        "Для сверки с сайтом АКТ выполните команды в корне проекта.", "", "```powershell",
        "python -m pip install --target tools/guide/.deps -r tools/guide/requirements.txt",
        "python tools/guide/audit.py --online", "python tools/guide/audit.py --build", "python tools/guide/test_audit.py", "```",
        "", "Без `--online` используется кэш предыдущей проверки. Изображения страниц для ручной сверки лежат в `tools/guide/.cache/checked`. "
        "В [reviewed.json](../tools/guide/reviewed.json) хранятся официальные страницы, адреса файлов, редакции, даты проверки, сроки и контрольные суммы. "
        "Для HTML при сравнении игнорируется меняющийся числовой параметр загрузки CSS и JS. Для остальных типов сравниваются исходные байты.",
        "", "Новая редакция требует проверки оригинала человеком. При изменении сравните найденный документ с разделом АКТ, откройте вложение, "
        "сверьте область применения, номера, страницы и сроки, затем обновите `reviewed.json` и соответствующие ответы в [questions.py](../tools/guide/questions.py). "
        "Сохраняйте идентификаторы вопросов и документов. При изменении содержания измените версию и увеличьте `edition` в [audit.py](../tools/guide/audit.py). "
        "Не меняйте шаг ради стилистики, так как ключ импорта включает контрольную сумму его текста. "
        "Повторите онлайн-проверку и сборку пакета, проверьте миграцию. Новая редакция поступает с обновлением приложения. "
        "Фоновая проверка только отмечает изменение и не переписывает правила.", ""]
    return "\n".join(lines)


def report(answers, rooms):
    (ROOT / "docs/GUIDE_SOURCES.md").write_text(render_report(answers, rooms), encoding="utf8")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--online", action="store_true")
    parser.add_argument("--build", action="store_true")
    parser.add_argument("--report", action="store_true", help="Обновить только Markdown из встроенной редакции")
    args = parser.parse_args()
    if args.report:
        if args.online or args.build:
            parser.error("--report применяется отдельно от --online и --build")
        catalog = json.loads((ROOT / "core/guide/src/main/assets/akt-guide.json").read_text(encoding="utf8"))
        report(catalog["answers"], catalog["rooms"])
        raise SystemExit(0)
    rooms = audit(args.online)
    print(f"Проверено источников {len(REVIEWED)}, аудиторий {len(rooms)}")
    if args.build:
        build(rooms)
