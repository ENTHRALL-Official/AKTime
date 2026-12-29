# Сборка и проверка AKTime

[Документация](README.md) · [Как предложить изменение](../.github/CONTRIBUTING.md) · [История проверок](https://github.com/ENTHRALL-Official/AKTime/actions/workflows/ci.yml)

Установочный файл лежит в [последнем выпуске](https://github.com/ENTHRALL-Official/AKTime/releases/latest). Для работы с исходниками нужны JDK 25, Android SDK Platform 37.1 и Build Tools 36.0.0. Проект использует Gradle Wrapper и компилирует код для JVM 17.

## Подготовка

```sh
git clone https://github.com/ENTHRALL-Official/AKTime.git
cd AKTime
```

В Android Studio откройте корень проекта и укажите JDK 25 в настройках Gradle. Для командной строки задайте `JAVA_HOME` и `ANDROID_HOME`. Если инструменты установлены в стандартные каталоги Windows, выполните в PowerShell

```powershell
$env:JAVA_HOME = "$env:ProgramFiles\Android\Android Studio\jbr"
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
$env:Path = "$env:JAVA_HOME\bin;$env:ANDROID_HOME\platform-tools;$env:Path"
```

При первой сборке Gradle загружает зависимости из Google Maven, Maven Central и JitPack. Для обновления справочника нужен Python 3.12 с зависимостями из [requirements.txt](../tools/guide/requirements.txt).

## Release APK

В Windows используйте `.\gradlew.bat` вместо `./gradlew`.

```sh
./gradlew :app:assembleRelease
```

R8 оптимизирует код и сокращает ресурсы. Результат сборки — `app/build/outputs/apk/release/app-release-unsigned.apk`. Перед установкой APK нужно подписать. Для локальной сборки можно использовать **Build → Generate Signed Bundle / APK** в Android Studio и собственный ключ. Для обновления установленного приложения требуется совместимая подпись.

При подготовке выпуска увеличьте `versionCode` и измените `versionName` в [конфигурации приложения](../app/build.gradle.kts). После подписания проверьте пакет `ru.aktime.app`, версию и сертификат средствами Android SDK Build Tools.

```sh
aapt dump badging AKTime.apk
apksigner verify --verbose --print-certs AKTime.apk
```

Публикуйте стабильный выпуск в [GitHub Releases](https://github.com/ENTHRALL-Official/AKTime/releases) с тегом вида `vX.Y.Z`, совпадающим с `versionName` APK после префикса `v`. Приложите подписанный файл **AKTime.apk** и `SHA256SUMS.txt`. Эти имена используют прямая ссылка в README и встроенное обновление. Для установки поверх предыдущего выпуска используйте совместимую подпись и больший `versionCode`. Укажите в описании выпуска SHA-256 файла и сертификата, а также ссылку на [галерею](SCREENSHOTS.md). Ключи, пароли и личные резервные копии храните вне репозитория.

При запуске по тегу `v*` workflow [release.yml](../.github/workflows/release.yml) проверяет совпадение тега с `versionName`, отсутствие уже опубликованного выпуска, возрастание `versionCode` относительно последнего релиза, прогоняет тесты JVM, Lint, скриншот-тесты и `test_audit.py`, собирает `:app:assembleRelease`, подписывает APK через `zipalign` и `apksigner`, сверяет закреплённый SHA-256 сертификата подписи (`d683eae4927066cada191557a8fe466c2914e6d8fff5df144d86fead3b950f37`), формирует `SHA256SUMS.txt`, добавляет отпечаток и ссылку на галерею и публикует выпуск с `--verify-tag`. При ручном запуске (`workflow_dispatch`) подписанный APK и `SHA256SUMS.txt` сохраняются в артефакт `aktime-dry-run-release` на 7 дней без публикации релиза. Все GitHub Actions зафиксированы по SHA коммитов. Для работы workflow настройте в GitHub Secrets значения `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` и `KEY_PASSWORD`.

## Проверки

В [GitHub Actions](../.github/workflows/ci.yml) выполняются локальные тесты JVM и Robolectric, Android Lint, сравнение снимков расписания и справочника, сборка `:app:assembleRelease`, а также тесты сборщика справочника.

```sh
./gradlew testDebugUnitTest lintDebug :app:assembleRelease
./gradlew :feature:schedule:testDebugScreenshotTestDefaultTestSuite :feature:guide:testDebugScreenshotTestDefaultTestSuite
python -m pip install -r tools/guide/requirements.txt
python tools/guide/test_audit.py
```

При расхождении снимков проверьте отчёт и сам экран. Если изменение ожидаемо, обновите эталоны только затронутого модуля задачей `updateDebugScreenshotTestDefaultTestSuite`.

### Тесты на эмуляторе

Для этих сценариев нужен отдельный чистый эмулятор API 37. [Скрипт PowerShell](../tools/Test-AKTimeLab.ps1) проверяет имя AVD, серийный номер, версию Android и готовность устройства.

```powershell
.\tools\Test-AKTimeLab.ps1 -Avd AKTimeLab -Serial emulator-5554
```

Для теста речи передайте `-VoiceFixtures` с путём к каталогу, содержащему `files-ru.zip`. Это архив модели `vosk-model-small-ru-0.22.zip` с контрольной суммой из [Voice.kt](../core/files/src/main/kotlin/ru/aktime/core/files/Voice.kt). Для проверки импорта добавьте туда [ZIP-пакет под архитектуру эмулятора](STORAGE.md#перенос-без-интернета).

## Обновление документации

Главная страница проекта находится в [README](../README.md), указатель материалов — в [docs/README.md](README.md). Для ссылок между файлами используйте относительные пути, чтобы они открывались и в ветке с изменениями. Оформление и порядок генерации кадров описаны в разделе [«Снимки для документации»](#снимки-для-документации). HTML-фикстуры парсера содержат вымышленные группы, занятия и преподавателей. Перед заменой проверьте, что в кадре нет личных уведомлений и документов.

Список функций сверяйте с [модулями Gradle](../feature) и [тестом реестра](../app/src/test/kotlin/ru/aktime/app/RegistryTest.kt). При изменении названия проверьте каталог, подсказки в приложении и руководство. Для пересборки только отчёта по уже встроенной редакции справочника выполните из корня проекта

```sh
python tools/guide/audit.py --report
python tools/guide/test_audit.py
```

Режим `--report` не обращается к сайту колледжа. Для проверки новых документов используйте [полный порядок сверки](GUIDE_SOURCES.md#повторная-проверка). Текущая редакция справочника (`edition 2`) проверена `2026-12-17` и требует повторной сверки до **`2027-01-16`** (`expires` в `core/guide/src/main/assets/akt-guide.json`).

## Устройство проекта

| Каталог                               | Что в нём                                                                         |
| ------------------------------------- | --------------------------------------------------------------------------------- |
| [app](../app)                         | Запуск приложения, навигация, фоновые задачи и регистрация функций                |
| [feature](../feature)                 | Экраны и подключаемые модули                                                      |
| [core](../core)                       | Общие модели, данные, сетевой клиент, интерфейс, справочник и файлы               |
| [build-logic](../build-logic)         | Настройки сборки и плагины Gradle                                                 |
| [baselineprofile](../baselineprofile) | Сценарий запуска для задачи `:app:generateBaselineProfile` на тестовом устройстве |
| [tools](../tools)                     | Проверка источников и сборка пакетов распознавания                                |

[Архитектура и добавление модуля](ARCHITECTURE.md) · [Дизайн-система](DESIGN.md) · [Источники справочника](GUIDE_SOURCES.md) · [Версии зависимостей](../gradle/libs.versions.toml)

## Сторонние ресурсы

Лицензия [MIT](../LICENSE) относится к собственному коду и документации AKTime. Материалы колледжа, на которые ссылается [справочник](GUIDE_SOURCES.md), сохраняют условия своих правообладателей.

Полный список библиотек, встроенных ресурсов и инструментов разработки приведён в [ACKNOWLEDGEMENTS.md](ACKNOWLEDGEMENTS.md).

## Снимки для документации

Запустите набор `DocumentationScreenshotsTest`. Он отрисовывает экраны в тёмном режиме со стилем «Жидкое стекло» и демонстрационными данными.

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests '*DocumentationScreenshotsTest'
```

Для снимков вместе с нижней панелью, гайдами и параметрами модуля «ИИ» (`ai-options.png`) запустите отдельный набор на демонстрационном профиле.

```powershell
$env:AKTIME_CAPTURE_RELEASE_GALLERY = '1'
.\gradlew.bat :app:testDebugUnitTest --tests '*ReleaseGalleryTest.captureReleaseScreens'
.\gradlew.bat :app:testDebugUnitTest --tests '*ReleaseGalleryTest.captureStudyScreens'
Remove-Item Env:AKTIME_CAPTURE_RELEASE_GALLERY
```

Запускайте `captureStudyScreens` после базовой галереи. Этот сценарий записывает актуальные снимки расписания и добавляет журнал, поиск преподавателей и настройки карточек.

Файлы размером 360 × 800 появляются в `app/build/documentation-screenshots/`. Проверьте текст, контраст и содержимое кадра. Затем замените одноимённые PNG в [галерее](screenshots). Снимки виджетов рабочего стола получают отдельно, а эталоны регрессионных тестов хранятся в каталогах `reference`. Для выпуска проверьте [журнал изменений](CHANGELOG.md), добавьте ссылку на [галерею](SCREENSHOTS.md) в описание GitHub Releases и проверьте скачивание APK без входа.
