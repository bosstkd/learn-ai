#!/usr/bin/env bash
# Compile le projet et lance tous les tests automatisés (sans Docker ni service externe).
# DOCKER_SMOKE=1 : ajoute le contrôle de démarrage réel de la pile Docker (scripts/docker-smoke-test.sh).
# IMAGE_TESTS=1 : ajoute la construction Docker RÉELLE des images avec leurs tests (RUN_TESTS=true, sans cache ;
#                  scripts/image-tests-build.sh, ~15 min) ; 0 (défaut) : sautée (toujours exécutée par la CI).
# DEPLOY_REAL_TOOLS=0 : saute les tests avec le vrai nginx / certbot / Pebble (sinon téléchargés une fois et exigés).
# REAL_MONGO=auto (défaut) : tests sur un vrai MongoDB sans Docker (scripts/real-mongo-tests.sh : 7.0 si le
#                  processeur le permet (AVX), sinon 4.4 ; REAL_MONGO_VERSION pour imposer ; Linux x86_64/aarch64 et
#                  macOS ; télécharge mongod une fois dans .cache/mongodb), exécutés dès que la plate-forme le permet,
#                  sinon sautés avec la raison. REAL_MONGO=1 : exigés ; REAL_MONGO=0 : sautés.
# MONGO_UPGRADE_TEST=auto (défaut) : montée de version RÉELLE des données 4.4 -> 7.0 (scripts/mongo-upgrade-test.sh),
#                  exécutée dès que la machine le permet (Docker accessible + AVX), sinon sautée avec la raison ;
#                  1 : exigée ; 0 : sautée. Toujours exécutée par la CI.
# LOCALIZED_MIGRATION_TEST=auto (défaut) : story #128, migration 014-localized-content jouée DEUX FOIS sur une copie
#                  restaurée par mongorestore (scripts/localized-migration-test.sh, Docker), nombres et échéances
#                  comparés ; exécutée si Docker est accessible, sinon sautée avec la raison ; 1 : exigée ; 0 : sautée.
# LEARNAI_RELEASE=1 : diffusion publique : exige en plus que chaque cours ait été relu par un expert humain dans sa
#                  version actuelle (registre backend/src/main/resources/course-reviews.json, scripts/course-review.py)
#                  et que chaque traduction française l'ait été aussi (translation-reviews.json, translation-review.py).
# E2E=auto (défaut) : test navigateur Playwright (scripts/e2e.sh) : connexion + tableau de bord de 100 modules en
#                  moins de 2 s (médiane, client distant simulé), parcours bilingue, page de référence /styleguide
#                  (axe-core WCAG AA, pseudo-langue +40 %, focus, cibles 44 px ; story #119), SANS Docker (vrai MongoDB 4.4 local, backend,
#                  vite preview) ; télécharge une fois Chromium, mongod et (Debian/Ubuntu, sans sudo) les bibliothèques
#                  de Chromium. Exécuté dès que la machine le permet (« scripts/e2e.sh --supported » : Linux x86_64
#                  Debian/Ubuntu ou macOS), sinon sauté avec la raison. E2E=1 : exigé (échec si impossible) ;
#                  E2E=0 : sauté. E2E_STACK=docker : même scénario sur la pile Docker complète (comme la CI).
# RUNNER_DOCKER_TESTS=auto (défaut) : story #248, tests d'isolation du moteur d'exécution Python sur le VRAI Docker
#                  (scripts/python-runner-isolation-tests.sh : image construite, vrai proxy, 50 exécutions, réseau, fork
#                  bomb, boucle, 1 Go, /etc/passwd, environnement, exec/volume/privileged refusés, aucun orphelin) si
#                  Docker est accessible, sinon sautés avec la raison ; 1 : exigés ; 0 : sautés. Toujours dans la CI.
# BROWSER_TESTS=auto (défaut) : tests de mise en page du front dans un vrai Chromium (mode navigateur de Vitest,
#                  scripts/browser-tests.sh : bouton « Copy » et roadmap (story #53) à 1280 et 375 px ; ~10 s) dès que
#                  la plate-forme le permet (« scripts/browser-tests.sh --supported »), sinon sautés avec la raison ;
#                  1 : exigés ; 0 : sautés. Toujours exécutés par la CI (image Playwright).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"

# Agrégateur Maven racine (pom.xml) : la bibliothèque partagée prose-markdown est construite dans le MÊME réacteur
# que ses consommateurs (aucun « mvn install » préalable, toujours la version actuelle de ses sources).
echo "== Bibliothèque partagée prose-markdown + backend + service d'exécution Python (runner-service) : compilation + tests (réacteur Maven racine) =="
# Story #157 : en cas d'échec, diagnostic COURT en fin de journal (mémoire, rapports surefire de CETTE exécution,
# JVM de test tué) : un journal tronqué suffit alors à confirmer ou écarter la piste mémoire. Écrit aussi dans
# backend/target/test-failure-report.txt.
JAVA_TESTS_STARTED=$(date +%s)
python3 "$ROOT/scripts/test-failure-report.py" --root "$ROOT" --modules "" | sed -n '2,3p' || true
if ! (cd "$ROOT" && mvn -B -q -pl prose-markdown,backend,runner-service verify); then
  python3 "$ROOT/scripts/test-failure-report.py" --root "$ROOT" --since "$JAVA_TESTS_STARTED" \
    --out "$ROOT/backend/target/test-failure-report.txt" || true
  exit 1
fi

echo "== Cours : grammaire, style et orthographe en anglais britannique (LanguageTool, projet content-check) =="
(cd "$ROOT" && mvn -B -q -pl content-check -am verify)
echo "== Cours : syntaxe des exemples de code (python, shell, json) =="
python3 -I "$ROOT/scripts/check-code-blocks.py"
if [ "${LEARNAI_RELEASE:-0}" = "1" ]; then
  echo "== Diffusion publique : relecture humaine de chaque cours exigée (LEARNAI_RELEASE=1) =="
  python3 "$ROOT/scripts/course-review.py" check --require-human
  echo "== Diffusion publique : relecture humaine de chaque traduction française exigée (story #139) =="
  python3 -I "$ROOT/scripts/translation-review.py" check --require-human
  echo "== Diffusion publique : vérification manuelle par lecteurs d'écran du bouton Copy exigée =="
  python3 "$ROOT/scripts/screen-reader-check.py" check --strict
  echo "== Diffusion publique : jeu de captures de référence de la CI committé (job e2e) =="
  python3 -I "$ROOT/scripts/ci-screenshots.py" check --strict
  echo "== Diffusion publique : preuve réelle de docker compose up --wait enregistrée et à jour (job CI images) =="
  python3 -I "$ROOT/scripts/compose-wait-check.py" evidence --strict
  echo "== Diffusion publique : preuve réelle de l'isolation du moteur d'exécution enregistrée et à jour (job CI python-runner) =="
  python3 -I "$ROOT/scripts/runner-isolation-report.py" evidence --strict
else
  python3 "$ROOT/scripts/course-review.py" check
  # Story #139 : chaque traduction française (et sa source anglaise) tracée par une relecture à jour.
  python3 -I "$ROOT/scripts/translation-review.py" check
  # Story #111 : simple avertissement hors diffusion publique (vérification manuelle à consigner).
  python3 "$ROOT/scripts/screen-reader-check.py" check
  # Story #126 : avertit tant que l'artefact e2e-screenshot-references-ci n'est pas relu et committé.
  python3 -I "$ROOT/scripts/ci-screenshots.py" check
  # Story #302 : avertit tant que la preuve réelle de « up --wait » (job CI images) n'est pas enregistrée et à jour.
  python3 -I "$ROOT/scripts/compose-wait-check.py" evidence
  # Story #324 : avertit tant que la preuve réelle d'isolation (vrais conteneurs, job CI python-runner) manque.
  python3 -I "$ROOT/scripts/runner-isolation-report.py" evidence
fi
# Story #164 : tableau unique des relectures humaines restantes (traductions, glossaire, jeu CI) et commande suivante ;
# --strict (code 1 s'il en reste) seulement pour une diffusion publique.
if [ "${LEARNAI_RELEASE:-0}" = "1" ]; then
  python3 -I "$ROOT/scripts/human-reviews.py" --strict
else
  python3 -I "$ROOT/scripts/human-reviews.py"
fi

echo "== Bac à sable des exercices de code : notation, délai, sécurité (réseau, fichiers système, processus) =="
# Story #61 : mêmes tests que dans l'image sandbox (RUN_TESTS=true) + exercices livrés exécutés pour de vrai.
python3 -m unittest discover -s "$ROOT/sandbox/tests"

echo "== Moteur d'exécution Python (story #248) : point d'entrée de l'image, proxy restreint du socket Docker =="
python3 -m unittest discover -s "$ROOT/python-runner/tests"
python3 -m unittest discover -s "$ROOT/docker-proxy/tests" 2>&1 | tail -n 4
case "${RUNNER_DOCKER_TESTS:-auto}" in
  1) echo "== Moteur d'exécution Python : isolation sur le VRAI Docker (RUNNER_DOCKER_TESTS=1) =="
    bash "$ROOT/scripts/python-runner-isolation-tests.sh" ;;
  auto)
    if RUNNER_REASON="$(bash "$ROOT/scripts/python-runner-isolation-tests.sh" --supported 2>&1)"; then
      echo "== Moteur d'exécution Python : isolation sur le VRAI Docker (RUNNER_DOCKER_TESTS=auto) =="
      bash "$ROOT/scripts/python-runner-isolation-tests.sh"
    else
      echo "(tests d'isolation du moteur d'exécution sur le vrai Docker SAUTÉS : $RUNNER_REASON ; ils tournent dans la CI)"
    fi ;;
  0) echo "(RUNNER_DOCKER_TESTS=0 : tests d'isolation sur le vrai Docker SAUTÉS)" ;;
  *) echo "RUNNER_DOCKER_TESTS doit valoir auto, 1 ou 0 (reçu : $RUNNER_DOCKER_TESTS)" >&2; exit 2 ;;
esac

echo "== Configuration de déploiement : compose (YAML), Dockerfiles, vrai Nginx, TLS/HSTS, vrai certbot + Pebble (node:test) =="
npm ci --prefix "$ROOT/deploy-tests" --no-audit --no-fund
if [ "${DEPLOY_REAL_TOOLS:-1}" = "1" ]; then
  # nginx (version de l'image web), certbot (version de l'image acme), Pebble : téléchargés une fois (SHA-256
  # épinglés) dans .cache/deploy-tools, sans root. Absents => échec (REQUIRE_REAL_TOOLS=1).
  eval "$(python3 "$ROOT/scripts/deploy-test-tools.py" --acme)"
  REQUIRE_REAL_TOOLS=1 node --test "$ROOT"/deploy-tests/*.test.mjs
else
  echo "(DEPLOY_REAL_TOOLS=0 : tests avec le vrai nginx et le vrai certbot SAUTÉS)"
  node --test "$ROOT"/deploy-tests/*.test.mjs
fi

echo "== Frontend : installation, tests (Vitest) et build (Vite) =="
cd "$ROOT/frontend"
npm ci --no-audit --no-fund
npm run check:locales
# story #118 : ESLint @intlify/vue-i18n (no-raw-text + no-missing-keys) sur les écrans
npm run lint:i18n
# story #120 : stylelint, aucune couleur ni taille en dur sur les écrans migrés vers la charte
# story #149 : couleurs littérales interdites hors de src/styles/tokens.css (thème sombre compris)
npm run lint:style
# story #149 : fichier de jetons partagé avec le serveur (emails) à jour
node scripts/export-tokens.mjs --check
npm test
# build de PRODUCTION (sans STYLEGUIDE) : check:bundle vérifie aussi que la page /styleguide en est absente (story #119)
BASE_HREF=/test/learn-ai/ npm run build
# story #149 : + budget CSS (<= 60 Ko gzip), polices (<= 120 Ko), aucune ressource externe, script anti-flash
npm run check:bundle

case "${BROWSER_TESTS:-auto}" in
  1)
    echo "== Frontend : mise en page dans un vrai navigateur (Vitest browser, Chromium) (BROWSER_TESTS=1) =="
    bash "$ROOT/scripts/browser-tests.sh" ;;
  auto)
    if BROWSER_REASON="$(bash "$ROOT/scripts/browser-tests.sh" --supported 2>&1)"; then
      echo "== Frontend : mise en page dans un vrai navigateur (Vitest browser, Chromium) (BROWSER_TESTS=auto) =="
      bash "$ROOT/scripts/browser-tests.sh"
    else
      echo "(tests navigateur du front SAUTÉS, plate-forme non prise en charge : $BROWSER_REASON ; ils tournent dans la CI)"
    fi ;;
  0) echo "(BROWSER_TESTS=0 : tests navigateur du front SAUTÉS)" ;;
  *) echo "BROWSER_TESTS doit valoir auto, 1 ou 0 (reçu : $BROWSER_TESTS)" >&2; exit 2 ;;
esac

case "${REAL_MONGO:-auto}" in
  1)
    echo "== Tests sur vrai MongoDB (mongod local 7.0 ou 4.4 selon le processeur, sans Docker) (REAL_MONGO=1) =="
    bash "$ROOT/scripts/real-mongo-tests.sh" ;;
  auto)
    if REAL_MONGO_REASON="$(REAL_MONGO_DRY_RUN=1 bash "$ROOT/scripts/real-mongo-tests.sh" 2>&1)"; then
      echo "== Tests sur vrai MongoDB (mongod local 7.0 ou 4.4 selon le processeur, sans Docker) (REAL_MONGO=auto) =="
      bash "$ROOT/scripts/real-mongo-tests.sh"
    else
      echo "(tests vrai MongoDB SAUTÉS, plate-forme non prise en charge : $REAL_MONGO_REASON ; ils tournent dans la CI)"
    fi ;;
  0) echo "(REAL_MONGO=0 : tests vrai MongoDB SAUTÉS)" ;;
  *) echo "REAL_MONGO doit valoir auto, 1 ou 0 (reçu : $REAL_MONGO)" >&2; exit 2 ;;
esac

case "${MONGO_UPGRADE_TEST:-auto}" in
  1) echo "== Montée de version réelle des données MongoDB 4.4 -> 7.0 (Docker, AVX) (MONGO_UPGRADE_TEST=1) =="
    bash "$ROOT/scripts/mongo-upgrade-test.sh" ;;
  auto)
    if UPGRADE_REASON="$(bash "$ROOT/scripts/mongo-upgrade-test.sh" --supported 2>&1)"; then
      echo "== Montée de version réelle des données MongoDB 4.4 -> 7.0 (Docker, AVX) (MONGO_UPGRADE_TEST=auto) =="
      bash "$ROOT/scripts/mongo-upgrade-test.sh"
    else
      echo "(montée de version MongoDB réelle SAUTÉE : $UPGRADE_REASON ; elle tourne dans la CI)"
    fi ;;
  0) echo "(MONGO_UPGRADE_TEST=0 : montée de version MongoDB réelle SAUTÉE)" ;;
  *) echo "MONGO_UPGRADE_TEST doit valoir auto, 1 ou 0 (reçu : $MONGO_UPGRADE_TEST)" >&2; exit 2 ;;
esac

case "${LOCALIZED_MIGRATION_TEST:-auto}" in
  1) echo "== Migration des contenus localisés sur une copie restaurée (Docker) (LOCALIZED_MIGRATION_TEST=1) =="
    bash "$ROOT/scripts/localized-migration-test.sh" ;;
  auto)
    if L10N_REASON="$(bash "$ROOT/scripts/localized-migration-test.sh" --supported 2>&1)"; then
      echo "== Migration des contenus localisés sur une copie restaurée (Docker) (LOCALIZED_MIGRATION_TEST=auto) =="
      bash "$ROOT/scripts/localized-migration-test.sh"
    else
      echo "(migration sur copie restaurée SAUTÉE : $L10N_REASON ; elle tourne dans la CI)"
    fi ;;
  0) echo "(LOCALIZED_MIGRATION_TEST=0 : migration sur copie restaurée SAUTÉE)" ;;
  *) echo "LOCALIZED_MIGRATION_TEST doit valoir auto, 1 ou 0 (reçu : $LOCALIZED_MIGRATION_TEST)" >&2; exit 2 ;;
esac

case "${E2E:-auto}" in
  1)
    echo "== Test navigateur de bout en bout : 100 modules < 2 s, client distant simulé (E2E=1) =="
    bash "$ROOT/scripts/e2e.sh" ;;
  auto)
    if E2E_REASON="$(bash "$ROOT/scripts/e2e.sh" --supported 2>&1)"; then
      echo "== Test navigateur de bout en bout : 100 modules < 2 s, client distant simulé (E2E=auto) =="
      bash "$ROOT/scripts/e2e.sh"
    else
      echo "(test navigateur SAUTÉ, plate-forme non prise en charge : $E2E_REASON ; il tourne dans la CI)"
    fi ;;
  0) echo "(E2E=0 : test navigateur SAUTÉ)" ;;
  *) echo "E2E doit valoir auto, 1 ou 0 (reçu : $E2E)" >&2; exit 2 ;;
esac

if [ "${DOCKER_SMOKE:-0}" = "1" ]; then
  echo "== Démarrage Docker réel : HTTPS, redirection, CSRF, devpilot (DOCKER_SMOKE=1) =="
  bash "$ROOT/scripts/docker-smoke-test.sh"
fi

case "${IMAGE_TESTS:-0}" in
  1) echo "== Construction Docker réelle des images avec leurs tests (RUN_TESTS=true) (IMAGE_TESTS=1) =="
    bash "$ROOT/scripts/image-tests-build.sh" ;;
  0) echo "(IMAGE_TESTS=0 : construction réelle des images avec tests SAUTÉE ; elle tourne dans la CI)" ;;
  *) echo "IMAGE_TESTS doit valoir 1 ou 0 (reçu : $IMAGE_TESTS)" >&2; exit 2 ;;
esac

echo "== OK : compilation et tests réussis =="
