# Автоматизация

[English](automation.md) | Русский · [← Документация](README.ru.md)

Проверка запускается по расписанию, после потери Wi-Fi или командой из Tasker. Полный справочник по Tasker — на отдельных страницах: [Subsplit + Tasker](subsplit-tasker.ru.md) и [v2rayNG + Tasker](v2rayng-tasker.ru.md).

- **Расписание:** Настройки → «Автопроверка»: выключено, 1, 3, 6, 12 или 24 часа (WorkManager, нужна сеть).
- **Проверка при отключении от Wi-Fi:** когда Wi-Fi пропадает, проверка ставится через N минут
  (по умолчанию 5). Если Wi-Fi вернётся раньше, она отменяется. За сетью следит та же постоянная
  служба, что раздаёт подписки: Android не сообщает приложениям о смене сети через манифест.
- **Tasker** — действие «Send Intent»: Package `com.samas.subsplit`,
  Class `com.samas.subsplit.TaskerReceiver`, Target: Broadcast Receiver (без Package/Class
  Android 8+ не доставит интент), Action:
  - `com.samas.subsplit.action.RUN` — проверить;
  - `com.samas.subsplit.action.SERVER_START` / `SERVER_STOP` — сервер подписок.

  Добавьте Extra `key:<ключ>`: с 0.12.0 команда без подходящего ключа отклоняется, а если ключ в
  приложении не задан, отклоняются все команды. Для RUN можно передать `request_id:<что угодно>` —
  он вернётся в событиях.
  В начале проверки рассылается `com.samas.subsplit.action.STARTED` (`%reason %request_id`),
  по окончании — `com.samas.subsplit.action.DONE` с переменными `%success %error %working %checked
  %reason %request_id %lists %finished` и по счётчику на список: `%list_ru %list_world %list_bridge
  %list_ge`… Подробно — в [docs/subsplit-tasker.ru.md](subsplit-tasker.ru.md).
  Управление самим v2rayNG из Tasker (плагин, ссылки `v2rayng://`, перезапуск) —
  [docs/v2rayng-tasker.ru.md](v2rayng-tasker.ru.md).
