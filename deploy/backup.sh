#!/usr/bin/env bash
# Sauvegarde de la base PostgreSQL de production, à lancer chaque nuit (cron) :
#   0 2 * * * /chemin/vers/deploy/backup.sh >> /var/log/facm01-backup.log 2>&1
# Garde les 14 dernières sauvegardes. Copier régulièrement BACKUP_DIR hors du serveur.
set -euo pipefail
cd "$(dirname "$0")"

BACKUP_DIR="${BACKUP_DIR:-/var/backups/facm01}"
KEEP="${KEEP:-14}"
set -a; . ./.env; set +a

mkdir -p "$BACKUP_DIR"
file="$BACKUP_DIR/carto_onip_rdc-$(date +%Y%m%d-%H%M%S).sql.gz"
docker compose -f docker-compose.prod.yml exec -T postgres \
  pg_dump -U "$DB_USER" -d "$DB_NAME" --no-owner | gzip > "$file"
echo "$(date -Iseconds) sauvegarde : $file ($(du -h "$file" | cut -f1))"

ls -1t "$BACKUP_DIR"/carto_onip_rdc-*.sql.gz | tail -n +$((KEEP + 1)) | xargs -r rm --
