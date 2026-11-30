# À faire

## Sécurité du client Android

- [ ] **Passer le backend en HTTPS** (priorité haute) — aujourd'hui tout le trafic est en HTTP
      (`android-app/app/src/main/res/xml/network_security_config.xml` autorise le clair partout) :
      mots de passe et jetons JWT interceptables sur un Wi-Fi partagé.
  - [ ] Certificat TLS sur le serveur (Let's Encrypt si nom de domaine public, sinon AC interne ONIP),
        géré côté serveur / reverse proxy, jamais embarqué dans l'APK.
  - [ ] Retirer `cleartextTrafficPermitted="true"` de l'app.
  - [ ] Optionnel : épinglage du certificat (`<pin-set>`, avec une clé de secours et une date d'expiration).
- [ ] **Sortir la clé de signature du dossier du projet** — `android-app/keystore/carto-onip-release.jks`
      et `keystore.properties` ne sont pas versionnés (gitignore) mais restent en clair dans le projet.
  - [ ] Déplacer le `.jks` hors du projet (ex. `C:\secrets\onip\`).
  - [ ] Lire les mots de passe depuis des variables d'environnement dans `app/build.gradle.kts`.
  - [ ] Faire deux sauvegardes hors ligne de la clé : sans elle, plus aucune mise à jour possible
        de l'app installée chez les agents.
- [ ] **Enregistrement des appareils** — lier chaque compte agent à un identifiant d'appareil validé
      par un administrateur au premier login ; un identifiant volé ne fonctionne pas sur un autre téléphone.
- [ ] **Play Integrity API** — le serveur vérifie que les requêtes viennent de l'APK officielle non
      modifiée sur un appareil sain (nécessite une distribution via Google Play, canal privé possible).
- [ ] **Distribution gérée** (MDM / Google Play géré, application privée) — seule façon d'empêcher
      réellement l'installation hors de la flotte ONIP.

Rappel : la clé de signature n'empêche pas l'installation de l'APK ; la vraie barrière reste
l'authentification côté serveur (comptes créés par un administrateur, JWT, rôles).

## Déploiement

- [ ] Déployer le backend conteneurisé (Docker) sur un serveur local — voir `backend/DEPLOIEMENT.md`.
- [ ] Changer les secrets de production (`JWT_SECRET`, mots de passe bootstrap, base de données).
