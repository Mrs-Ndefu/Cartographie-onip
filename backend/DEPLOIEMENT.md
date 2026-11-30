# Déploiement du backend sur un serveur local (Docker)

Prérequis sur le serveur : Docker Engine + plugin Compose (Linux), ou Docker Desktop (Windows).

## Première installation

```bash
git clone <dépôt> && cd Cartographie/backend
cp .env.example .env          # puis remplir les mots de passe et JWT_SECRET
docker compose -f docker-compose.prod.yml up -d --build
docker compose -f docker-compose.prod.yml logs -f backend   # attendre « Started »
```

- Tableau de bord : `http://<ip-du-serveur>:8080/dashboard`
- Application Android : URL du serveur `http://<ip-du-serveur>:8080`
- La base PostgreSQL n'est pas exposée sur le réseau ; ses données sont dans le volume
  `carto-onip-prod-pgdata` (survit aux redémarrages et aux mises à jour).
- Donner une IP fixe au serveur (réservation DHCP) : les téléphones enregistrent cette adresse.
- Ouvrir le port 8080 dans le pare-feu du serveur.

## Mise à jour

```bash
git pull
docker compose -f docker-compose.prod.yml up -d --build
```

## Sauvegarde / restauration

```bash
# Sauvegarde (à planifier chaque jour, copie hors du serveur)
docker exec carto-onip-prod-postgres pg_dump -U facm01 -Fc carto_onip_rdc > facm01_$(date +%F).dump

# Restauration
docker exec -i carto-onip-prod-postgres pg_restore -U facm01 -d carto_onip_rdc --clean < facm01_AAAA-MM-JJ.dump
```

## Reprendre les données de la base de développement

```bash
pg_dump -h localhost -U facm01 -Fc carto_onip_rdc > dev.dump        # sur le poste de dev
docker exec -i carto-onip-prod-postgres pg_restore -U facm01 -d carto_onip_rdc --clean < dev.dump
```

## À prévoir

HTTPS (reverse proxy Caddy/Nginx devant le port 8080) — voir `TODO.md` à la racine.
