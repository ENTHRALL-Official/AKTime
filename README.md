<p align="center">
  <img src="docs/icon.png" alt="" width="88" height="88">
</p>

<h1 align="center">AKTime</h1>

<p align="center">
  Расписание, замены и задания для студентов<br>
  Архангельского колледжа телекоммуникаций им. Б. Л. Розинга
</p>

<p align="center">
  <a href="https://github.com/ENTHRALL-Official/AKTime/releases/latest/download/AKTime.apk"><img src="docs/download.png" width="212" height="48" alt="Скачать APK для Android"></a>
  <br>
  Android 8.0+ · <a href="https://github.com/ENTHRALL-Official/AKTime/releases/latest">Что нового</a> · <a href="docs/README.md">Документация</a>
</p>

## Скриншоты

На экранах показаны демонстрационные данные. Нажмите на изображение, чтобы открыть его в полном размере.

<table>
  <tr>
    <td width="33%" align="center" valign="top">
      <strong>Расписание на день</strong><br>
      <a href="docs/screenshots/day.png"><img src="docs/screenshots/day.png" alt="Пары с временем, номерами аудиторий и двумя подгруппами" width="230"></a>
    </td>
    <td width="33%" align="center" valign="top">
      <strong>Календарь</strong><br>
      <a href="docs/screenshots/month.png"><img src="docs/screenshots/month.png" alt="Учебный месяц с количеством пар по дням" width="230"></a>
    </td>
    <td width="33%" align="center" valign="top">
      <strong>Справочник АКТ</strong><br>
      <a href="feature/guide/src/screenshotTestDefaultDebug/reference/ru/aktime/feature/guide/GuidePreviewKt/GuideHome_1d00421d_0.png"><img src="feature/guide/src/screenshotTestDefaultDebug/reference/ru/aktime/feature/guide/GuidePreviewKt/GuideHome_1d00421d_0.png" alt="Поиск, темы, избранное и ответы о колледже" width="230"></a>
    </td>
  </tr>
  <tr>
    <td width="33%" align="center" valign="top">
      <strong>План недели</strong><br>
      <a href="app/src/test/resources/reference/planner.png"><img src="app/src/test/resources/reference/planner.png" alt="Свободные окна для учебных и личных дел" width="230"></a>
    </td>
    <td width="33%" align="center" valign="top">
      <strong>Сессия</strong><br>
      <a href="app/src/test/resources/reference/exams.png"><img src="app/src/test/resources/reference/exams.png" alt="Экзамены, консультации и импорт вопросов" width="230"></a>
    </td>
    <td width="33%" align="center" valign="top">
      <strong>Повторение</strong><br>
      <a href="app/src/test/resources/reference/review.png"><img src="app/src/test/resources/reference/review.png" alt="Вопросы на сегодня и создание карточки" width="230"></a>
    </td>
  </tr>
  <tr>
    <td width="33%" align="center" valign="top">
      <strong>Замены</strong><br>
      <a href="app/src/test/resources/reference/changes.png"><img src="app/src/test/resources/reference/changes.png" alt="История изменений занятий и время проверки" width="230"></a>
    </td>
    <td width="33%" align="center" valign="top">
      <strong>Дорога и корпуса</strong><br>
      <a href="app/src/test/resources/reference/commute.png"><img src="app/src/test/resources/reference/commute.png" alt="Маршрут до колледжа и поиск кабинета" width="230"></a>
    </td>
    <td width="33%" align="center" valign="top">
      <strong>Работа по сменам</strong><br>
      <a href="app/src/test/resources/reference/shifts.png"><img src="app/src/test/resources/reference/shifts.png" alt="Создание рабочего графика и проверка пересечений с парами" width="230"></a>
    </td>
  </tr>
</table>

## Первые пять минут

1. [Скачайте AKTime.apk](https://github.com/ENTHRALL-Official/AKTime/releases/latest/download/AKTime.apk) на телефон, откройте файл и нажмите «Установить». Если AKTime уже установлен, выберите «Обновить».
2. Найдите группу, например «РПО-62», и выберите подгруппу. Вариант «Обе» покажет все аудитории и всех преподавателей пары.
3. Откройте **«Расписание»** с доступом к интернету. AKTime загрузит текущую и следующую недели с [сайта АКТ](https://arcotel.ru/studentam/raspisanie-i-grafiki/raspisanie-zanyatiy-studentov-ochnoy-i-vecherney-form-obucheniya). Сохранённые дни можно смотреть без сети.

## Что умеет AKTime

- **Сегодня** показывает ближайшую пару, аудиторию, время до конца занятий и дела на день.
- **Расписание** помогает заметить перенос или смену кабинета. Потяните список вниз перед выходом, чтобы проверить изменения.
- **Задания** можно создать прямо из пары. Если в расписании уже есть следующее занятие по предмету, приложение предложит его дату как срок сдачи.
- **Справочник АКТ** помогает найти аудиторию, бланк или ответ на вопрос о колледже. Попробуйте запросы «общежитие», «пересдача» или «договор на практику».

В **«Настройках» → «Управление модулями»** можно выбрать из 16 дополнительных функций. Например, в «Сессии» удобно распределить вопросы по дням, а в «Практике» — вести дневник и выгрузить отчёт в PDF или DOCX. [Все модули и примеры](docs/MODULES.md)

## Данные и работа без сети

Регистрация не нужна. Задания, настройки и сохранённые материалы хранятся на телефоне. Для переноса на другое устройство создайте [резервную копию](docs/USER_GUIDE.md#личная-копия).

Для обновления расписания нужен интернет. Текст справочника уже есть в приложении. Для распознавания фотографий, PDF или аудио можно отдельно скачать [офлайн-пакеты](docs/STORAGE.md). После загрузки обработка идёт на устройстве.

## Документация и обратная связь

- [Установка и обновление](docs/USER_GUIDE.md#установка-и-обновление) · [Частые вопросы](docs/USER_GUIDE.md#частые-вопросы) · [Данные и разрешения](docs/PRIVACY.md)
- [Вся документация](docs/README.md) · [Руководство по приложению](docs/USER_GUIDE.md) · [Источники справочника](docs/GUIDE_SOURCES.md)
- [Сборка и тесты](docs/DEVELOPMENT.md) · [Архитектура](docs/ARCHITECTURE.md) · [Дизайн-система](docs/DESIGN.md)
- [Все выпуски](https://github.com/ENTHRALL-Official/AKTime/releases) · [Сообщить об ошибке](https://github.com/ENTHRALL-Official/AKTime/issues/new/choose) · [Предложить изменения](.github/CONTRIBUTING.md)

При сообщении об ошибке укажите версии AKTime и Android, шаги для воспроизведения и ожидаемый результат. Если ошибка в расписании, приложите дату и номер пары. Перед отправкой снимка экрана скройте личные данные.

## Лицензия

Код и документация AKTime доступны по [лицензии MIT](LICENSE). Сторонние компоненты распространяются на условиях их собственных лицензий. [Сторонние материалы и источники](docs/DEVELOPMENT.md#сторонние-ресурсы)
