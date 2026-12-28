# Сторонние компоненты и лицензии

Лицензия [MIT](../LICENSE) распространяется на собственный код и документацию AKTime. Сторонние библиотеки, встроенные ресурсы, инструменты и материалы колледжа сохраняют условия своих правообладателей.

Версии библиотек зафиксированы в [gradle/libs.versions.toml](../gradle/libs.versions.toml), зависимости скриптов справочника — в [tools/guide/requirements.txt](../tools/guide/requirements.txt).

## Встроенные ресурсы

| Ресурс                                 | Лицензия                  | Файл лицензии                                                                     |
| -------------------------------------- | ------------------------- | --------------------------------------------------------------------------------- |
| Material Symbols Rounded               | Apache-2.0                | [MATERIAL-SYMBOLS-LICENSE.txt](../core/designsystem/MATERIAL-SYMBOLS-LICENSE.txt) |
| Noto Sans                              | SIL Open Font License 1.1 | [NotoSans-LICENSE.txt](../core/files/src/main/assets/NotoSans-LICENSE.txt)        |
| Языковые данные Tesseract (`tessdata`) | Apache-2.0                | [LICENSE](../core/files/src/main/assets/tessdata/LICENSE)                         |

## Библиотеки приложения

Лицензии ниже сверены по POM-файлам в кэше Gradle и официальным репозиториям проектов.

| Компонент                                                                    | Версия                        | Лицензия                           |
| ---------------------------------------------------------------------------- | ----------------------------- | ---------------------------------- |
| AndroidX Compose BOM (UI, Foundation, Material 3, Adaptive Navigation Suite) | `2026.12.00`                  | Apache-2.0                         |
| AndroidX Activity / Lifecycle / Navigation 3                                 | `1.13.0` / `2.11.1` / `1.2.2` | Apache-2.0                         |
| AndroidX Room (`room-runtime`, `room-compiler`)                              | `2.8.5`                       | Apache-2.0                         |
| AndroidX DataStore Preferences                                               | `1.3.0`                       | Apache-2.0                         |
| AndroidX WorkManager                                                         | `2.12.0`                      | Apache-2.0                         |
| AndroidX ProfileInstaller                                                    | `1.4.1`                       | Apache-2.0                         |
| Koin (`koin-android`, `koin-androidx-compose`, `koin-compose-navigation3`)   | `4.2.2`                       | Apache-2.0                         |
| Kotlinx Coroutines Android                                                   | `1.11.0`                      | Apache-2.0                         |
| Kotlinx Datetime                                                             | `0.8.0`                       | Apache-2.0                         |
| Kotlinx Serialization JSON                                                   | `1.12.0`                      | Apache-2.0                         |
| OkHttp                                                                       | `5.5.1`                       | Apache-2.0                         |
| jsoup                                                                        | `1.24.1`                      | MIT                                |
| `desugar_jdk_libs_nio`                                                       | `2.1.5`                       | GPL-2.0-only с Classpath Exception |

## Офлайн-распознавание (подключаемые пакеты и байткод-привязка)

| Компонент                        | Версия   | Лицензия                                                  |
| -------------------------------- | -------- | --------------------------------------------------------- |
| Tesseract4Android                | `4.9.0`  | Apache-2.0                                                |
| Vosk Android                     | `0.3.75` | Apache-2.0                                                |
| JNA (`net.java.dev.jna:jna`)     | `5.18.1` | LGPL-2.1-or-later или Apache-2.0 (двойное лицензирование) |
| OW2 ASM (только на этапе сборки) | `9.9.1`  | BSD-3-Clause                                              |

## Тесты и инструменты

| Компонент                                                        | Версия            | Лицензия                                                             |
| ---------------------------------------------------------------- | ----------------- | -------------------------------------------------------------------- |
| Android Gradle Plugin (`com.android.tools.build:gradle`)         | `9.5.3`           | Apache-2.0                                                           |
| Kotlin (`kotlin-gradle-plugin`, Compose Compiler, Serialization) | `2.4.21`          | Apache-2.0                                                           |
| KSP (`symbol-processing-gradle-plugin`)                          | `2.3.15`          | Apache-2.0                                                           |
| AndroidX Baseline Profile plugin (`androidx.baselineprofile`)    | `1.5.0`           | Apache-2.0                                                           |
| AndroidX Compose UI Tooling (`shottooling`)                      | `1.13.1`          | Apache-2.0                                                           |
| Android Screenshot Validation API (`screenshot-validation-api`)  | `0.0.1-alpha18`   | Apache-2.0                                                           |
| AndroidX Test Runner / Ext JUnit                                 | `1.7.0` / `1.3.0` | Apache-2.0                                                           |
| Kotlinx Coroutines Test                                          | `1.11.0`          | Apache-2.0                                                           |
| JUnit 4                                                          | `4.13.2`          | EPL-1.0                                                              |
| Robolectric                                                      | `4.18.1`          | MIT                                                                  |
| AndroidX Benchmark Macro / UI Automator                          | `1.5.0` / `2.4.1` | Apache-2.0 (не закэшированы локально, стандартная лицензия AndroidX) |
| `requests` (Python)                                              | `>=2.32,<3`       | Apache-2.0                                                           |
| `lxml` (Python)                                                  | `>=5,<7`          | BSD-3-Clause                                                         |
| `PyMuPDF` (Python)                                               | `>=1.24,<2`       | AGPL-3.0                                                             |

## Материалы колледжа

Официальные документы и сведения АКТ (ф) СПбГУТ, на которые ссылается встроенный справочник, перечислены в [GUIDE_SOURCES.md](GUIDE_SOURCES.md). Они не входят под действие лицензии MIT и принадлежат их правообладателям.
