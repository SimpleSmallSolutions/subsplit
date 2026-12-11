# Устройство и сборка из исходников

[English](building.md) | Русский · [← Документация](README.ru.md)

## Как это устроено

- `core/` — чистый Kotlin без Android: разбор ссылок и JSON-конфигов, проверка через Xray,
  группы, локальный HTTP-сервер. Логика та же, что в `subsplit.py`. Разбор ссылок сверен
  с Python-версией на реальных конфигах. Тексты ядра для пользователя (лог проверки, ошибки,
  предупреждения) лежат в `core/src/main/resources/subsplit/messages*.properties`.
- `app/` — Compose-интерфейс, WorkManager (проверки), служба переднего плана
  (сервер на 127.0.0.1 и слежение за Wi-Fi), приёмник интентов для Tasker. Тексты интерфейса —
  в `res/values/strings.xml` (английский) и `res/values-ru/strings.xml` (русский).
- Xray лежит в APK как `lib/<abi>/libxray.so` и запускается отдельным процессом из
  `nativeLibraryDir`. Для каждой проверки поднимается один Xray с N локальными HTTP-входами.
- Данные приложения: `files/config.json` (настройки), `files/engine/` (кэш подписок, `out/*.txt`,
  `status.json`), `files/last.log`. Резервное копирование выключено: в файлах ключи от серверов.

## Сборка из исходников

Нужны JDK 17 (как в CI) и Android SDK (platform 36, build-tools 35.0.0).
Неподходящий JDK выглядит как непонятная ошибка `java.lang.IllegalArgumentException: <версия>`
из `org.jetbrains.kotlin.com.intellij.util.lang.JavaVersion.parse`: Gradle работает на версии,
которую плагин Kotlin не умеет читать (например, 25). Укажите в `JAVA_HOME` (или
`-Dorg.gradle.java.home=…`) JDK 17 и повторите сборку.

```bash
echo "sdk.dir=$HOME/Android/Sdk" > local.properties
scripts/fetch-xray.sh              # скачивает закреплённую версию Xray для arm64-v8a и x86_64 в app/src/main/jniLibs
./gradlew :core:test               # тесты ядра
./gradlew :app:assembleRelease     # подпись из keystore.properties, см. ниже
```

Подпись: `keystore.properties` и `subsplit-release.jks` лежат рядом с проектом (в git не попадают,
см. `.gitignore`). Собирайте обновления **тем же ключом**, иначе Android не даст обновить
приложение поверх: придётся удалять его вместе с настройками. Сохраните ключ в надёжном месте.

Сквозной тест ядра на стенде с локальными VLESS-серверами и моками гео-сервисов:
`XRAY_BIN=/путь/к/xray E2E_BASE=http://127.0.0.9:8000 ./gradlew :core:test`
или просто `XRAY_BIN=/путь/к/xray core/src/test/e2e/run.sh` (поднимает стенд сам).

Версия Xray: `scripts/fetch-xray.sh` скачивает версию, закреплённую в скрипте, и сверяет каждый
архив с записанным там SHA-256, а не только с файлом `.dgst` из того же релиза (его подменили бы
вместе с архивом). Чтобы перейти на новый Xray, запустите `scripts/fetch-xray.sh v<версия>`,
проверьте сборку и перенесите напечатанные хеши и версию в скрипт.

GitHub Actions использует `.github/workflows/build.yml`. Каждый пуш в `main` и каждый pull request
запускают тесты, debug-сборку и lint и выкладывают debug APK. Actions закреплены по хешам коммитов.

Отдельная задача `release` собирает подписанный APK для тегов `v*`, когда заданы все четыре секрета
подписи. Настройки находятся в **Settings → Environments → release**.

- В разделе **Environment secrets** находятся `KEYSTORE_B64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`
  и `KEY_PASSWORD`. Храните эти четыре секрета только в окружении `release`.
- В разделе **Deployment branches and tags** выберите **Selected branches and tags** и добавьте
  правило типа **Tag** с шаблоном `v*`. Оставьте список правил для веток пустым.
- Оставьте **Required reviewers** выключенным. Задача запускается без ручного подтверждения.

Имя владельца GitHub не требует смены ключа подписи. У существующего сертификата
могут оставаться старые поля владельца: смена сертификата нарушит совместимость
обновлений. Для локального ключа из `_local/` задайте `storeFile=_local/subsplit-SimpleSmallSolutions-release.jks`
в корневом `keystore.properties`; пароли и ключ не добавляйте в Git.

Версия 0.10.2 переходит на новый ключ с `CN=Subsplit, O=SimpleSmallSolutions`.
Перед установкой поверх версии со старой подписью экспортируйте настройки,
удалите старое приложение, установите новый APK и восстановите бэкап.
При локальной сборке новый ключ: `_local/subsplit-SimpleSmallSolutions-release.jks`.
GitHub Actions для такой же подписи требует обновления `KEYSTORE_B64` и
связанных секретов новым ключом; старый ключ сохранён только для прежних выпусков.
