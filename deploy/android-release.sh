#!/usr/bin/env bash
# Construit l'APK release signé de l'app Android.
# Au premier lancement, crée la clé de signature (android-app/keystore/) et
# android-app/keystore.properties : ces deux éléments ne sont pas versionnés et DOIVENT être
# sauvegardés hors de ce poste. Sans eux, aucune mise à jour de l'app ne pourra être installée
# par-dessus la version déjà sur les téléphones.
set -euo pipefail
cd "$(dirname "$0")/../android-app"

if [ ! -f keystore.properties ]; then
  mkdir -p keystore
  umask 077
  pass="$(openssl rand -base64 36 | tr -dc 'A-Za-z0-9' | head -c 32)"
  keytool -genkeypair -v -keystore keystore/carto-onip-release.jks -alias carto-onip \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass "$pass" -keypass "$pass" \
    -dname "CN=ONIP, O=ONIP, C=CD"
  cat > keystore.properties <<EOF
storeFile=keystore/carto-onip-release.jks
storePassword=$pass
keyAlias=carto-onip
keyPassword=$pass
EOF
  echo "Clé créée : android-app/keystore/ + android-app/keystore.properties — À SAUVEGARDER."
fi

./gradlew assembleRelease
ls -l app/build/outputs/apk/release/
