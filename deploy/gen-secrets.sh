#!/usr/bin/env bash
# Crée deploy/.env à partir de .env.example en générant tous les secrets.
# Usage : ./gen-secrets.sh <domaine-api> <domaine-app> <email-acme> <email-admin>
set -euo pipefail
cd "$(dirname "$0")"

if [ -e .env ]; then
  echo ".env existe déjà : rien n'est écrasé." >&2
  exit 1
fi
if [ $# -ne 4 ]; then
  echo "Usage : $0 <domaine-api> <domaine-app> <email-acme> <email-admin>" >&2
  exit 1
fi

rand() { openssl rand -base64 48 | tr -dc 'A-Za-z0-9' | head -c "$1"; }

umask 077
sed -e "s|^API_DOMAIN=.*|API_DOMAIN=$1|" \
    -e "s|^APP_DOMAIN=.*|APP_DOMAIN=$2|" \
    -e "s|^ACME_EMAIL=.*|ACME_EMAIL=$3|" \
    -e "s|^BOOTSTRAP_ADMIN_USERNAME=.*|BOOTSTRAP_ADMIN_USERNAME=$4|" \
    -e "s|^DB_PASSWORD=.*|DB_PASSWORD=$(rand 32)|" \
    -e "s|^JWT_SECRET=.*|JWT_SECRET=$(rand 64)|" \
    -e "s|^BOOTSTRAP_ADMIN_PASSWORD=.*|BOOTSTRAP_ADMIN_PASSWORD=$(rand 16)|" \
    -e "s|^BOOTSTRAP_AGENT_PASSWORD=.*|BOOTSTRAP_AGENT_PASSWORD=$(rand 16)|" \
    .env.example > .env

echo "deploy/.env créé (lisible par vous seul)."
echo "Mot de passe du premier administrateur : voir BOOTSTRAP_ADMIN_PASSWORD dans deploy/.env"
