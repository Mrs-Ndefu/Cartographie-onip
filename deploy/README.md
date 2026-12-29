# Déploiement de production FACM01

Backend (API + tableau de bord), base PostgreSQL et application web de saisie, sur un serveur
Linux avec Docker, derrière Caddy (HTTPS automatique). L'APK Android release se construit à part
(`android-release.sh`).

Pour le serveur local du bureau, sans nom de domaine : voir `serveur-local/README.md`.

```
Internet ──443──> Caddy ──> backend:8080 ──> postgres:5432
                    └──> app web (fichiers statiques)
```

Seuls les ports 80 et 443 sont ouverts. PostgreSQL et le port 8080 ne sont pas exposés.

## Prérequis

- Serveur Ubuntu 22.04/24.04, 2 Go de RAM minimum, 20 Go de disque.
- Docker et le plugin compose : `curl -fsSL https://get.docker.com | sh`
- Deux noms DNS (enregistrements A) pointant vers l'IP du serveur, par exemple :
  - `api.<domaine>` : API et tableau de bord ;
  - `saisie.<domaine>` : application web de saisie.
- Pare-feu : `ufw allow OpenSSH && ufw allow 80,443/tcp && ufw enable`

## Premier déploiement

```bash
git clone https://github.com/Mrs-Ndefu/Cartographie-onip.git
cd Cartographie-onip/deploy
./gen-secrets.sh api.<domaine> saisie.<domaine> <email-contact> <email-admin>
docker compose -f docker-compose.prod.yml up -d --build
docker compose -f docker-compose.prod.yml logs -f backend   # attendre "Started Facm01Application"
```

Puis :

1. Ouvrir `https://api.<domaine>/dashboard` et se connecter avec `BOOTSTRAP_ADMIN_USERNAME` et
   `BOOTSTRAP_ADMIN_PASSWORD` (dans `deploy/.env`). Changer ce mot de passe.
2. Désactiver le compte agent de démarrage (`BOOTSTRAP_AGENT_USERNAME`).
3. Importer le personnel (Gérer les agents > Personnel importé), puis créer les comptes.
4. Créer les zones et importer les sites.
5. Installer la sauvegarde quotidienne :
   `sudo crontab -e` puis `0 2 * * * /chemin/Cartographie-onip/deploy/backup.sh >> /var/log/facm01-backup.log 2>&1`

## Mise à jour

```bash
cd Cartographie-onip && git pull
cd deploy && ./backup.sh && docker compose -f docker-compose.prod.yml up -d --build
```

Le schéma de la base est mis à jour automatiquement au démarrage (`ddl-auto: update`) : d'où la
sauvegarde avant chaque mise à jour.

### Migrations SQL (dossier `migrations/`)

Pour ceux qui préfèrent mettre la base à jour à l'avance (ou vérifier ce qui change), chaque
évolution du schéma est aussi livrée sous forme de script SQL **idempotent** (on peut le relancer
sans risque) :

| Script | Contenu |
|---|---|
| `migrations/2026-12-24-rh-paie-campagnes.sql` | Module RH / paie / campagnes : 15 nouvelles tables, colonnes « créé par » sur `agents`, rotation des photos de foyers, conversion de `agents.photo` (oid → bytea) |
| `migrations/2026-12-24b-previsions-remuneration-journaliere.sql` | Prévisions des campagnes (ménages estimés, estimation INS), transport / prime / extra journaliers sur la grille et les contrats |
| `migrations/2026-12-26-objectifs-campagne.sql` | Objectif total de foyers saisi pour la campagne, objectif journalier propre à chaque membre de l'équipe |
| `migrations/2026-12-26b-grade-contrat.sql` | Grade de l'agent ONIP sur son ordre de mission |
| `migrations/2026-12-26c-remuneration-target.sql` | Rémunération « selon le target » (contraintes des modes retirées) |
| `migrations/2026-12-26d-notifications.sql` | Notifications (cloche) : état de paie soumis, prévient la DGA Finances et la Direction générale |
| `migrations/2026-12-29-categorie-membre.sql` | Paie par catégorie : catégorie choisie à l'affectation à une campagne, extra par catégorie dans la grille |
| `migrations/2026-12-29b-roles-dga.sql` | Rôles : les comptes Gestionnaire RH passent « DGA Finances et RH » ; rôle DGA Tech |
| `migrations/2026-12-29c-prime-speciale.sql` | Prime spéciale : montant saisi par le DGA Tech, personne par personne, sur un jour de présence |
| `migrations/2026-12-29d-date-arrivee.sql` | Arrivée différée dans une campagne (personne qui finit encore une autre campagne) |
| `migrations/2026-12-30-principaux-apk.sql` | Super admins principaux désignés ; APK importés depuis les Paramètres (volume `apk`, variable `APK_DIR`) |

```bash
cd deploy && ./backup.sh
docker compose -f docker-compose.prod.yml exec -T postgres \
  psql -U facm01 -d carto_onip_rdc -v ON_ERROR_STOP=1 < migrations/2026-12-24-rh-paie-campagnes.sql
docker compose -f docker-compose.prod.yml exec -T postgres \
  psql -U facm01 -d carto_onip_rdc -v ON_ERROR_STOP=1 < migrations/2026-12-24b-previsions-remuneration-journaliere.sql
docker compose -f docker-compose.prod.yml exec -T postgres \
  psql -U facm01 -d carto_onip_rdc -v ON_ERROR_STOP=1 < migrations/2026-12-26-objectifs-campagne.sql
docker compose -f docker-compose.prod.yml exec -T postgres \
  psql -U facm01 -d carto_onip_rdc -v ON_ERROR_STOP=1 < migrations/2026-12-26b-grade-contrat.sql
docker compose -f docker-compose.prod.yml exec -T postgres \
  psql -U facm01 -d carto_onip_rdc -v ON_ERROR_STOP=1 < migrations/2026-12-26c-remuneration-target.sql
docker compose -f docker-compose.prod.yml exec -T postgres \
  psql -U facm01 -d carto_onip_rdc -v ON_ERROR_STOP=1 < migrations/2026-12-26d-notifications.sql
docker compose -f docker-compose.prod.yml exec -T postgres \
  psql -U facm01 -d carto_onip_rdc -v ON_ERROR_STOP=1 < migrations/2026-12-29-categorie-membre.sql
docker compose -f docker-compose.prod.yml exec -T postgres \
  psql -U facm01 -d carto_onip_rdc -v ON_ERROR_STOP=1 < migrations/2026-12-29b-roles-dga.sql
docker compose -f docker-compose.prod.yml exec -T postgres \
  psql -U facm01 -d carto_onip_rdc -v ON_ERROR_STOP=1 < migrations/2026-12-29c-prime-speciale.sql
docker compose -f docker-compose.prod.yml exec -T postgres \
  psql -U facm01 -d carto_onip_rdc -v ON_ERROR_STOP=1 < migrations/2026-12-29d-date-arrivee.sql
docker compose -f docker-compose.prod.yml exec -T postgres \
  psql -U facm01 -d carto_onip_rdc -v ON_ERROR_STOP=1 < migrations/2026-12-30-principaux-apk.sql
docker compose -f docker-compose.prod.yml up -d --build
```

Le script tourne dans une transaction : en cas d'erreur, rien n'est modifié.

## Restaurer une sauvegarde

```bash
gunzip -c /var/backups/facm01/carto_onip_rdc-AAAAMMJJ-HHMMSS.sql.gz \
  | docker compose -f docker-compose.prod.yml exec -T postgres psql -U facm01 -d carto_onip_rdc
```

(dans une base vide : arrêter le backend, supprimer puis recréer la base avant.)

## Application Android

```bash
./android-release.sh
```

- Le premier lancement crée la clé de signature `android-app/keystore/` et
  `android-app/keystore.properties`. **Les sauvegarder hors du poste** (deux supports différents) :
  sans eux, plus aucune mise à jour de l'app ne peut s'installer sur les téléphones.
- Augmenter `versionCode` (et `versionName`) dans `android-app/app/build.gradle.kts` à chaque
  nouvelle version distribuée.
- Les agents saisissent `https://api.<domaine>` comme adresse du serveur à la connexion.

## Avant d'ouvrir au public : à vérifier

- [ ] Base de production vide : aucun compte de test (`admin@onip.local`, `agent1@`, `chef1@`,
      `admin.test@`…), mot de passe admin changé.
- [ ] `/download` renvoie 404 (bloqué par Caddy) : `curl -I https://api.<domaine>/download/`
- [ ] Bug corrigé : un mauvais mot de passe à l'envoi ne doit pas déconnecter l'agent
      (`android-app/.../data/network/NetworkModule.kt`, réponse 401 de `api/auth/login`).
- [x] Trafic HTTP en clair interdit dans l'app (version 1.1, sauf émulateur)
      (`android-app/app/src/main/res/xml/network_security_config.xml`).
      Pour un vrai domaine, retirer aussi `res/raw/onip_ca.crt` s'il n'est plus utile.
- [ ] Sauvegarde testée (lancer `backup.sh`, puis une restauration sur une base de test).
- [ ] Sauvegardes copiées hors du serveur.
