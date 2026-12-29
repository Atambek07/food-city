#!/usr/bin/env bash
# Копия ночных бэкапов прода на этот компьютер: если VM пропадёт, данные останутся.
#   FC_SSH=azureuser@<ip> FC_KEY=~/.ssh/key ops/pull-backups.sh [папка]
# Папка по умолчанию: ~/Workspace/01_ACTIVE_PROJECTS/13_Food_City_Backups. Сначала делает свежий бэкап на VM.
# rsync без --delete: здесь копии хранятся дольше, чем 14 дней на VM.
set -euo pipefail

: "${FC_SSH:?укажите FC_SSH=пользователь@адрес прод-VM}"
KEY=${FC_KEY:-$HOME/.ssh/food-city-oci}
DEST=${1:-$HOME/Workspace/01_ACTIVE_PROJECTS/13_Food_City_Backups}
SSH=(ssh -i "$KEY" -o BatchMode=yes -o ConnectTimeout=20)

mkdir -p "$DEST"
chmod 700 "$DEST"
"${SSH[@]}" "$FC_SSH" 'cd ~/food-city && BACKUP_DIR=$HOME/backups/food-city ops/backup-db.sh'
rsync -a --chmod=D700,F600 -e "${SSH[*]}" "$FC_SSH:backups/food-city/" "$DEST/"
latest=$(ls -1d "$DEST"/20??-??-??T???? | tail -1)
for f in core_db.dump order_db.dump core-files.tar; do
  [[ -s "$latest/$f" ]] || { echo "В $latest нет $f" >&2; exit 1; }
done
tar -tf "$latest/core-files.tar" > /dev/null
echo "Копии на этом компьютере: $DEST (последняя $(basename "$latest"), всего $(ls -1d "$DEST"/20??-* | wc -l))"
