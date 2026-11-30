# Serveur local ONIP (sans nom de domaine)

Configuration en service sur le serveur du bureau (`172.16.0.214`, Ubuntu 20.04, compte `devops`,
dossier `~/carto-onip`). Le backend et PostgreSQL utilisent `backend/docker-compose.prod.yml` ;
ce dossier ajoute Caddy (HTTPS par une autorité interne) et les réglages propres au serveur.

```
téléphones / PC ──443 (HTTPS)──> Caddy ──> backend:8080 ──> postgres:5432
                ──8080 (HTTP)──────────────> backend       (transition, voir plus bas)
                ──8000──> nginx : page de téléchargement de l'APK et du certificat
```

## Fichiers sur le serveur (`~/carto-onip`)

| Fichier | Origine |
|---|---|
| `docker-compose.prod.yml` | copie de `backend/docker-compose.prod.yml` |
| `docker-compose.override.yml`, `Caddyfile` | ce dossier |
| `.env` | secrets générés sur le serveur (jamais dans git), voir `backend/.env.example` |
| `apk/` | `carto-onip.apk`, `onip-ca.crt`, `index.html` servis sur le port 8000 |

`BOOTSTRAP_AGENT_USERNAME` vaut le même nom que l'admin : le compte de test `agent1` n'est
ainsi jamais recréé au démarrage.

## Mise à jour du backend

Le serveur (1 processeur, 2 Go) ne compile pas : l'image se construit sur un poste puis s'envoie.

```bash
cd backend && docker build -t carto-onip/facm01-backend:latest .
docker save carto-onip/facm01-backend:latest | gzip | ssh devops@172.16.0.214 'cat > ~/carto-onip/backend-image.tar.gz'
ssh devops@172.16.0.214
cd ~/carto-onip && gunzip -c backend-image.tar.gz | docker load
docker compose -f docker-compose.prod.yml -f docker-compose.override.yml up -d --no-build
```

## Certificat HTTPS

- Caddy crée son autorité interne (« Caddy Local Authority », racine valable 10 ans) dans le volume
  `carto-onip-caddy-data` et renouvelle seul le certificat du serveur.
- La racine est intégrée à l'app Android (`android-app/app/src/main/res/raw/onip_ca.crt`).
  **Ne pas supprimer le volume `carto-onip-caddy-data`** : une nouvelle racine obligerait à
  republier l'app. Si cela arrive, récupérer la nouvelle racine
  (`https://172.16.0.214/ca.crt`), remplacer `onip_ca.crt`, augmenter `versionCode` et publier.
- Sur un PC, installer `onip-ca.crt` comme autorité de confiance pour éviter l'alerte du navigateur.
- Si l'adresse IP du serveur change, remplacer `172.16.0.214` dans le `Caddyfile` : demander une
  adresse fixe au service informatique.

## Sauvegarde de la base

`backup.sh` (ce dossier, copié dans `~/carto-onip`) tourne chaque nuit à 2 h (heure de Kinshasa)
depuis la crontab de `devops` ; il garde les 14 dernières sauvegardes dans `~/carto-onip/backups/`
et écrit son journal dans `backups/backup.log`.

- **Copier régulièrement `~/carto-onip/backups/` hors du serveur** (clé USB, autre machine).
- Restaurer (base vide : arrêter le backend, supprimer puis recréer la base avant) :
  `gunzip -c backups/carto_onip_rdc-AAAAMMJJ-HHMMSS.sql.gz | docker exec -i carto-onip-prod-postgres psql -U facm01 -d carto_onip_rdc`

## À faire

- [ ] Fermer le port 8080 en HTTP quand tous les téléphones ont l'app 1.1 : remplacer
      `"${BACKEND_PORT:-8080}:8080"` par `"127.0.0.1:8080:8080"` dans le compose du serveur.
