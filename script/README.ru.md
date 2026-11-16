# subsplit

[English](README.md) | Русский

Раз в сутки забирает подписки, через Xray подключается к каждому серверу,
узнаёт реальную страну выхода, проверяет страну входа и публикует 4 подписки.

Страна выхода определяется по Cloudflare trace на обычных сайтах (cloudflare.com, chatgpt.com).
Сервисы проверки IP (ipinfo и др.) опрашиваются вторым измерением: многие «мосты» с входом в РФ
выпускают их через Россию, а остальной трафик за рубеж. Такие серверы помечаются « ⇄RU».

| Файл | Что внутри |
|---|---|
| `ru.txt` | выход в России |
| `world.txt` | выход вне России |
| `<код>.txt` | до трёх списков по странам выхода (`subset_countries`, напр. `ge.txt`, `kz.txt`) |
| `bridge.txt` | подмножество `world`: вход (адрес сервера) в России, выход за рубежом |

Нерабочие серверы, заглушки и дубли отбрасываются, внутри группы — сортировка по задержке.
На выходе обычные ссылки (`vless://`, `trojan://`, `hysteria2://`, `ss://`, `vmess://`),
поэтому в v2rayNG на них действуют ваши правила маршрутизации.

Лог скрипт пишет на английском.

## Установка (Debian 12 / Ubuntu 24.04; Python 3.11+)

```bash
sudo apt install -y python3 unzip curl openssl
sudo useradd --system --home /var/lib/subsplit --shell /usr/sbin/nologin subsplit

# Xray-core
cd /tmp && curl -LO https://github.com/XTLS/Xray-core/releases/latest/download/Xray-linux-64.zip
sudo unzip -o Xray-linux-64.zip xray -d /usr/local/bin && sudo chmod 755 /usr/local/bin/xray

# скрипт и конфиг
sudo install -D -m 755 subsplit.py /opt/subsplit/subsplit.py
sudo install -D -m 600 -o subsplit -g subsplit config.example.toml /etc/subsplit/config.toml
TOKEN=$(openssl rand -hex 16); echo "TOKEN=$TOKEN"
sudo sed -i "s/CHANGE_ME_TOKEN/$TOKEN/" /etc/subsplit/config.toml
# каталог раздачи: группа nginx (www-data), setgid — файлы 0640 читает только nginx
sudo install -d -m 2750 -o subsplit -g www-data /var/www/subsplit
sudo install -d -m 700 -o subsplit -g subsplit /var/lib/subsplit
sudoedit /etc/subsplit/config.toml        # вставить ссылки подписок
```

Пробный прогон без записи файлов:

```bash
sudo -u subsplit python3 /opt/subsplit/subsplit.py -c /etc/subsplit/config.toml --dry-run
```

Таймер и раздача:

```bash
sudo cp subsplit.service subsplit.timer /etc/systemd/system/
sudo systemctl daemon-reload
sudo systemctl start subsplit.service && journalctl -u subsplit -n 40 --no-pager
sudo systemctl enable --now subsplit.timer
# nginx: вставить nginx-subsplit.conf в server{} с HTTPS, затем
sudo nginx -t && sudo systemctl reload nginx
```

В v2rayNG: «Подписки» → «+» → `https://ВАШ_ДОМЕН/subsplit/<TOKEN>/world.txt` (и так же `ru`, `ge`, `bridge`).

## Диагностика

- `journalctl -u subsplit` — лог прогона: что пропущено и почему, итог по группам.
- `/var/lib/subsplit/status.json` — по каждому серверу: страна и IP выхода, что видят чекеры
  (`checker_country`, `split`), IP входа, задержка, ошибка.

## Поведение при сбоях

- Подписка не скачалась / пустая → берётся последний удачный вариант из кэша.
- Группа опустела → остаётся вчерашний файл (`keep_previous_if_empty`).
- Не ответил ни один сервер (нет сети на хосте) → файлы не трогаются, код выхода 3.
- Повторный запуск во время работы блокируется.

## Ограничения

- Не переносятся в ссылки: `mux` (включите Mux в настройках v2rayNG, если нужен),
  `finalmask`/фрагментация, цепочки `dialerProxy`/`proxySettings`.
- Пропускаются: kcp, shadowsocks с plugin, hysteria2 с obfs, TLS без проверки сертификата,
  VLESS без шифрования на публичный адрес (его отвергает сам Xray 26).
- Проверка идёт с вашего сервера. Если провайдер пускает на сервер только с российских IP
  (часть «белых списков»), с зарубежного VPS такой сервер будет выглядеть мёртвым.
- Страна выхода — по данным Cloudflare (`loc` в trace). Провайдер может направлять разные сайты
  через разные выходы; Subsplit видит выход для cloudflare.com/chatgpt.com и для сервисов проверки IP.
- Вход «в РФ» определяется по первому IPv4 адреса сервера и списку сетей Loyalsoldier `ru.txt`.
- User-Agent `Streisand` для провайдеров, ограничивающих клиенты, — обход их ограничения;
  это может противоречить его условиям.

## Безопасность

Выходные файлы содержат рабочие ключи. Доступ только по секретному токену в пути,
только по HTTPS, `access_log off`, листинг каталогов закрыт. Файлы пишутся с правами 0640
(владелец subsplit, группа www-data) — другие пользователи сервера их не прочитают
(`out_mode` в конфиге, если нужно иначе).

На время проверки Xray открывает локальные HTTP-прокси на 127.0.0.1 — через них разрешены
только запросы к гео-сервисам из конфига, всё остальное блокируется. Загрузки подписок
ограничены 20 МБ. Токен скомпрометирован —
сгенерируйте новый, переименуйте каталог и обновите `out_dir`.
