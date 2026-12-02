#!/usr/bin/env sh
# Affiche l'image MongoDB à utiliser sur CETTE machine :
#   MONGO_IMAGE défini  -> cette valeur (choix explicite) ;
#   processeur avec AVX -> mongo:7 (cible, testée en CI) ;
#   sinon               -> mongo:4.4 (MongoDB >= 5 exige AVX et s'arrêterait au démarrage).
# CPUINFO : fichier lu (défaut /proc/cpuinfo ; tests).
set -eu
if [ -n "${MONGO_IMAGE:-}" ]; then
  echo "$MONGO_IMAGE"
elif grep -qw avx "${CPUINFO:-/proc/cpuinfo}" 2>/dev/null; then
  echo "mongo:7"
else
  echo "mongo:4.4"
fi
