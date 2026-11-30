#!/usr/bin/env bash
# Sauvegarde quotidienne de la base du serveur local, lancée par la crontab de devops :
#   0 1 * * * /home/devops/carto-onip/backup.sh >> /home/devops/carto-onip/backups/backup.log 2>&1
# (1 h UTC = 2 h à Kinshasa.) Garde les KEEP dernières sauvegardes. Copier régulièrement le
# dossier backups/ hors du serveur (clé USB, autre machine) : une panne de disque emporterait tout.
set -euo pipefail
cd "$(dirname "$0")"

BACKUP_DIR="${BACKUP_DIR:-$PWD/backups}"
KEEP="${KEEP:-14}"
set -a; . ./.env; set +a

mkdir -p "$BACKUP_DIR"
umask 077
file="$BACKUP_DIR/carto_onip_rdc-$(date +%Y%m%d-%H%M%S).sql.gz"
tmp="$file.part"
docker exec carto-onip-prod-postgres pg_dump -U "$DB_USER" -d "$DB_NAME" --no-owner | gzip > "$tmp"
# Une sauvegarde vide ou tronquée ne doit pas remplacer les bonnes (ni les faire supprimer).
gzip -t "$tmp"
[ "$(gzip -dc "$tmp" | grep -c 'PostgreSQL database dump complete')" -ge 1 ]
mv "$tmp" "$file"
echo "$(date -Iseconds) sauvegarde : $file ($(du -h "$file" | cut -f1))"

ls -1t "$BACKUP_DIR"/carto_onip_rdc-*.sql.gz | tail -n +$((KEEP + 1)) | xargs -r rm --
