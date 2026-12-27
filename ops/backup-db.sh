#!/usr/bin/env bash
# Бэкап прод-данных Food City (ТЗ v1.0 §7, R0): обе БД (pg_dump -Fc) + фото блюд. Запуск из корня репозитория на VM:
#   ops/backup-db.sh                  # в /var/backups/food-city, хранит 14 дней
#   BACKUP_DIR=/mnt/x KEEP_DAYS=30 ops/backup-db.sh
# Пароли не нужны: pg_dump запускается внутри контейнера БД под его POSTGRES_USER.
# Каждый дамп сразу проверяется (pg_restore --list): битый файл — ошибка, а не «успешный» бэкап.
# shortcut: копии лежат на той же VM; вынести их наружу (другой сервер или хранилище) — после решения владельца.
set -euo pipefail

BACKUP_DIR=${BACKUP_DIR:-/var/backups/food-city}
KEEP_DAYS=${KEEP_DAYS:-14}
COMPOSE=(docker compose -f compose.yaml -f compose.prod.yaml)
STAMP=$(date +%Y-%m-%dT%H%M)
TARGET="$BACKUP_DIR/$STAMP"

[[ -f compose.prod.yaml ]] || { echo "Запускайте из корня репозитория (нет compose.prod.yaml)" >&2; exit 1; }
[[ "$KEEP_DAYS" =~ ^[0-9]+$ && "$KEEP_DAYS" -ge 1 ]] || { echo "KEEP_DAYS — целое число от 1" >&2; exit 1; }

mkdir -p "$TARGET"
chmod 700 "$BACKUP_DIR" "$TARGET"
trap 'echo "Бэкап не завершён, неполная папка: $TARGET" >&2' ERR

for db in core order; do
  file="$TARGET/${db}_db.dump"
  "${COMPOSE[@]}" exec -T "${db}-db" sh -c "pg_dump -U \"\$POSTGRES_USER\" -d ${db}_db -Fc" > "$file"
  # проверка дампа тем же pg_restore, что будет восстанавливать
  "${COMPOSE[@]}" exec -T "${db}-db" pg_restore --list < "$file" > /dev/null
  echo "ok ${db}_db: $(du -h "$file" | cut -f1)"
done

"${COMPOSE[@]}" exec -T core-service tar -C /app/files -cf - . > "$TARGET/core-files.tar"
tar -tf "$TARGET/core-files.tar" > /dev/null
echo "ok core-files: $(du -h "$TARGET/core-files.tar" | cut -f1)"

chmod 600 "$TARGET"/*
trap - ERR
# старые копии: папки вида 2026-12-27T0300 старше KEEP_DAYS дней
find "$BACKUP_DIR" -mindepth 1 -maxdepth 1 -type d -name '20??-??-??T????' -mtime +"$KEEP_DAYS" -exec rm -r -- {} +
echo "Бэкап готов: $TARGET"
