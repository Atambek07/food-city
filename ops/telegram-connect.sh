#!/usr/bin/env bash
# Подключает Telegram-бота к проду: гостевые уведомления (order, core) и алерты Grafana/Uptime.
#   ops/telegram-connect.sh   — спросит токен (ввод скрыт) и найдёт ваш чат для алертов
# Перед запуском напишите своему боту любое сообщение: нужен id чата, куда слать алерты
# (или задайте FC_CHAT_ID=<id>).
# Запросы к Bot API идут с сервера: api.telegram.org доступен не из всякой сети.
# Шаги на сервере: getMe → id чата (getUpdates) → копия .env и четыре переменные (TELEGRAM_BOT_TOKEN,
# TELEGRAM_BOT_USERNAME, ALERT_TELEGRAM_BOT_TOKEN, ALERT_TELEGRAM_CHAT_ID) → пересоздание order-service,
# core-service, grafana → тестовое сообщение. Здесь: секреты репозитория для Uptime.
# Токен не попадает в аргументы команд (ps) и в историю shell: только stdin и process substitution.
set -euo pipefail

HOST=${FC_HOST:-foodcity-kg.denmarkeast.cloudapp.azure.com}
FC_SSH=${FC_SSH:-azureuser@$(getent hosts "$HOST" | awk '{print $1}')}
REPO=${FC_REPO:-Atambek07/food-city}

read -rsp "Токен бота от @BotFather: " TOKEN; echo
[[ $TOKEN =~ ^[0-9]+:[A-Za-z0-9_-]{30,}$ ]] || { echo "Это не похоже на токен бота" >&2; exit 1; }
echo "Сервер: $FC_SSH"

# сервер печатает последней строкой «OK <username> <chat_id>»
result=$(printf '%s\n%s\n' "$TOKEN" "${FC_CHAT_ID:-}" | ssh -o BatchMode=yes "$FC_SSH" '
set -euo pipefail
read -r TOKEN; read -r CHAT || true
api() { curl -fsS --max-time 20 -K <(printf "url = \"https://api.telegram.org/bot%s/%s\"\n" "$TOKEN" "$1") "${@:2}"; }
me=$(api getMe) || { echo "Telegram не принял токен" >&2; exit 1; }
USERNAME=$(python3 -c "import json,sys; print(json.load(sys.stdin)[\"result\"][\"username\"])" <<< "$me")
if [ -z "$CHAT" ]; then
  updates=$(api getUpdates) || { echo "getUpdates не ответил (бот уже опрашивает order-service?): задайте FC_CHAT_ID" >&2; exit 1; }
  CHAT=$(python3 -c "
import json, sys
d = json.load(sys.stdin)
ids = [u[\"message\"][\"chat\"][\"id\"] for u in d.get(\"result\", []) if u.get(\"message\", {}).get(\"chat\", {}).get(\"type\") == \"private\"]
print(ids[-1] if ids else \"\")" <<< "$updates")
fi
if [ -z "$CHAT" ]; then
  # почему пусто: webhook, чужой опрос (сообщения уже забраны) или просто нет сообщений — без токена в выводе
  api getWebhookInfo | python3 -c "
import json, sys
r = json.load(sys.stdin)[\"result\"]
print(\"webhook:\", r.get(\"url\") or \"нет\", \"| в очереди:\", r.get(\"pending_update_count\"),
      \"| ошибка:\", r.get(\"last_error_message\") or \"нет\")" >&2 || true
  echo "Нет сообщений боту в очереди. Напишите @$USERNAME любое сообщение и сразу запустите снова;" >&2
  echo "если опять пусто — их забирает другой процесс с этим токеном. Тогда: FC_CHAT_ID=<ваш id> ops/telegram-connect.sh" >&2
  exit 1
fi
cd ~/food-city
cp .env ".env.bak.$(date +%Y%m%d%H%M%S)"
set_var() { grep -v "^$1=" .env > .env.tmp || true; printf "%s=%s\n" "$1" "$2" >> .env.tmp; mv .env.tmp .env; }
set_var TELEGRAM_BOT_TOKEN "$TOKEN"
set_var TELEGRAM_BOT_USERNAME "$USERNAME"
set_var ALERT_TELEGRAM_BOT_TOKEN "$TOKEN"
set_var ALERT_TELEGRAM_CHAT_ID "$CHAT"
chmod 600 .env
docker compose -f compose.yaml -f compose.prod.yaml up -d --force-recreate order-service core-service grafana 2>&1 | tail -3 >&2
api sendMessage --data-urlencode "chat_id=$CHAT" \
  --data-urlencode "text=✅ Food City: бот подключён. Сюда будут приходить алерты прода." > /dev/null
echo "OK $USERNAME $CHAT"')

read -r status USERNAME CHAT <<< "$(tail -1 <<< "$result")"
[[ $status == OK ]] || { echo "Сервер не подтвердил подключение" >&2; exit 1; }
echo "Бот @$USERNAME подключён на сервере, чат алертов $CHAT"

gh secret set ALERT_TELEGRAM_BOT_TOKEN --repo "$REPO" <<< "$TOKEN"
gh secret set ALERT_TELEGRAM_CHAT_ID --repo "$REPO" <<< "$CHAT"
echo "Готово: в Telegram должно прийти сообщение от @$USERNAME"
