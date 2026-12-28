# Политика безопасности AKTime

## Поддерживаемые версии

Исправления безопасности выпускаются только для последней стабильной версии из [GitHub Releases](https://github.com/ENTHRALL-Official/AKTime/releases/latest).

## Как сообщить об уязвимости

Не создавайте публичную задачу для уязвимостей (подмена APK, обход проверки обновлений, утечка резервных копий, уязвимости парсера или импорта файлов).

Используйте приватное сообщение через [GitHub Security Advisories](https://github.com/ENTHRALL-Official/AKTime/security/advisories/new). Укажите:

- версию AKTime и Android;
- описание проблемы и шаги воспроизведения;
- возможные последствия.

Не прикладывайте настоящие резервные копии, пароли, ключи подписи и документы студентов.

## Подпись APK и проверки целостности

- Официальные сборки публикуются только в [ENTHRALL-Official/AKTime Releases](https://github.com/ENTHRALL-Official/AKTime/releases) под именем `AKTime.apk`.
- Встроенное обновление ([AppUpdates.kt](../app/src/main/kotlin/ru/aktime/app/AppUpdates.kt)) проверяет размер, SHA-256 (при наличии `digest` в Releases), имя пакета, версию, возрастание `versionCode` и единственный сертификат подписи (`d683eae4927066cada191557a8fe466c2914e6d8fff5df144d86fead3b950f37`).
- Ручную сборку проверяйте по `SHA256SUMS.txt` и `apksigner verify --verbose --print-certs AKTime.apk`.
- Подробности о локальном хранении и шифровании резервных копий (`AES-256-GCM`, `PBKDF2-HMAC-SHA256`, 600 000 итераций) описаны в [PRIVACY.md](../docs/PRIVACY.md) и [ARCHITECTURE.md](../docs/ARCHITECTURE.md#контракты-данных-и-навигации).
