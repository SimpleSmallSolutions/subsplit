# Сторонние компоненты

[English](NOTICE.md) | Русский

Код Subsplit распространяется по лицензии MIT (файл LICENSE). В APK входят компоненты
с собственными лицензиями:

| Компонент | Как используется | Лицензия |
| --- | --- | --- |
| [Xray-core](https://github.com/XTLS/Xray-core) | Неизменённый бинарный файл `libxray.so`, запускается отдельным процессом для проверки серверов. Скачивается скриптом `scripts/fetch-xray.sh` из официальных релизов | MPL-2.0 — исходный код: https://github.com/XTLS/Xray-core |
| AndroidX, Jetpack Compose, Material 3, WorkManager | Библиотеки приложения | Apache-2.0 |
| Kotlin, kotlinx.coroutines | Язык и библиотеки | Apache-2.0 |

Только для тестов (в APK не входят): JUnit 4 (EPL-1.0), org.json (Public Domain).

Данные, которые приложение скачивает во время работы и не содержит в себе: список сетей РФ
из [Loyalsoldier/geoip](https://github.com/Loyalsoldier/geoip) (CC-BY-SA-4.0).

Геофайлы (`geosite.dat`, `geoip.dat`) в приложение не входят. Каталог сервисов и правила используют имена
категорий из [Chocolate4U/Iran-v2ray-rules](https://github.com/Chocolate4U/Iran-v2ray-rules) (GPL-3.0); сами файлы
загружает v2rayNG.

Совместимость с v2rayNG (формат правил маршрутизации, схема `v2rayng://`, вид Custom-профиля)
реализована заново по наблюдаемым форматам; код v2rayNG (GPL-3.0) в проект не копировался.
Встроенный шаблон профиля повторяет значения настроек v2rayNG по умолчанию.
