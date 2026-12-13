#!/usr/bin/env bash
# Story #128 : test RÉEL de la migration 014-localized-content (textes -> {en}) sur une COPIE RESTAURÉE par
# mongorestore, avec Docker :
#   1. copie : l'archive mongodump donnée (--archive <fichier>, ex. sauvegarde de recette faite par scripts/deploy.sh),
#      sinon une copie fabriquée ici : base remplie par le backend, remise au FORMAT D'AVANT la story (chaque {en: x}
#      redevient x), avec des données d'apprenant (progression, tentative, jour, échéances), puis mongodump ;
#   2. mongorestore --drop de cette copie dans un mongo neuf ; relevé AVANT : nombres de progressions, tentatives,
#      cartes, jours d'apprentissage, et échéances (états de révision, examens) ;
#   3. backend lancé sur la copie : la migration est jouée (1er passage) ;
#   4. entrée 014 retirée du journal schema_migrations, backend relancé : la migration est REJOUÉE (2e passage) et
#      doit ne rien changer (0 document), sans WARN overwrittenEdits ni nouvelle révision au journal des questions ;
#   5. relevé APRÈS identique au relevé AVANT, sinon échec.
# Exige Docker (« --supported » : code 0 si possible, sinon la raison). Conteneurs, réseau et archive temporaire
# supprimés à la fin (succès comme échec). Variables : DOCKER (défaut docker), MONGO_IMAGE (défaut
# scripts/mongo-image.sh), BACKEND_IMAGE (image déjà construite ; sinon construite depuis backend/Dockerfile),
# LOCALIZED_MIGRATION_PROJECT (défaut learnai-l10n-migration), LOCALIZED_MIGRATION_WAIT_TRIES (défaut 180 s).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
DOCKER="${DOCKER:-docker}"
PROJECT="${LOCALIZED_MIGRATION_PROJECT:-learnai-l10n-migration}"
WAIT_TRIES="${LOCALIZED_MIGRATION_WAIT_TRIES:-180}"
NETWORK="${PROJECT}-net"
SOURCE="${PROJECT}-source"
RESTORED="${PROJECT}-restored"
BACKEND="${PROJECT}-backend"
DB="learnai"
ARCHIVE=""
WORK=""

log() { echo "localized-migration-test: $*"; }
die() { log "ÉCHEC : $*" >&2; exit 1; }

while [ $# -gt 0 ]; do
  case "$1" in
    --supported)
      command -v "$DOCKER" >/dev/null 2>&1 || die "Docker absent ($DOCKER)"
      "$DOCKER" info >/dev/null 2>&1 || die "Docker inaccessible (démon arrêté ou permission refusée sur le socket)"
      log "possible ici (Docker)"
      exit 0 ;;
    --archive)
      [ $# -ge 2 ] || die "--archive exige un fichier"
      ARCHIVE="$2"; shift ;;
    *) die "option inconnue : $1 (attendu : --archive <fichier>, --supported)" ;;
  esac
  shift
done
[ -z "$ARCHIVE" ] || [ -s "$ARCHIVE" ] || die "archive absente ou vide : $ARCHIVE"

MONGO_IMAGE="${MONGO_IMAGE:-$(sh "$ROOT/scripts/mongo-image.sh")}"

cleanup() {
  "$DOCKER" rm -f "$BACKEND" "$SOURCE" "$RESTORED" >/dev/null 2>&1 || true
  "$DOCKER" network rm "$NETWORK" >/dev/null 2>&1 || true
  if [ -n "$WORK" ]; then rm -rf "$WORK"; fi
}
trap cleanup EXIT
cleanup
WORK="$(mktemp -d)"

# shell_of conteneur : mongosh (MongoDB >= 6) ou mongo (4.4).
shell_of() {
  "$DOCKER" exec "$1" sh -c 'command -v mongosh || command -v mongo' | tail -n 1
}

# mongo_eval conteneur js : exécute js sur la base de l'application.
mongo_eval() {
  "$DOCKER" exec "$1" "$(shell_of "$1")" --quiet "$DB" --eval "$2"
}

wait_mongo() {
  for _ in $(seq 1 "$WAIT_TRIES"); do
    if "$DOCKER" exec "$1" sh -c '(command -v mongosh >/dev/null && mongosh --quiet --eval "db.adminCommand({ping: 1}).ok") || mongo --quiet --eval "db.adminCommand({ping: 1}).ok"' 2>/dev/null | grep -q 1; then
      return 0
    fi
    sleep 1
  done
  "$DOCKER" logs "$1" >&2 || true
  die "$1 ne répond pas"
}

# backend_pass base nom-du-journal : lance le backend sur la base, attend la fin du démarrage, garde son journal.
backend_pass() {
  "$DOCKER" rm -f "$BACKEND" >/dev/null 2>&1 || true
  "$DOCKER" run -d --name "$BACKEND" --network "$NETWORK" \
    -e MONGODB_HOST="$1" -e MONGODB_PORT=27017 -e MONGODB_DATABASE="$DB" \
    -e JWT_SECRET="$(head -c 48 /dev/urandom | base64 | tr -d '\n')" -e JWT_SECRET_FILE= \
    -e APP_PUBLIC_URL=http://localhost/ -e MAIL_HOST= "$BACKEND_IMAGE" >/dev/null
  for _ in $(seq 1 "$WAIT_TRIES"); do
    "$DOCKER" logs "$BACKEND" > "$WORK/$2.log" 2>&1 || true
    if grep -q "Started LearnAiApplication" "$WORK/$2.log"; then
      "$DOCKER" stop "$BACKEND" >/dev/null 2>&1 || true
      return 0
    fi
    if grep -q "APPLICATION FAILED TO START\|Application run failed" "$WORK/$2.log"; then
      cat "$WORK/$2.log" >&2
      die "le backend n'a pas démarré ($2)"
    fi
    sleep 1
  done
  cat "$WORK/$2.log" >&2
  die "le backend n'a pas fini de démarrer ($2)"
}

SNAPSHOT_JS='
  const due = (c) => db.getCollection(c).find({}, {dueAt: 1}).sort({_id: 1}).toArray()
      .map(d => String(d._id) + "=" + (d.dueAt ? d.dueAt.toISOString() : "none"));
  print("SNAPSHOT " + JSON.stringify({
    progress: db.course_progress.countDocuments({}),
    attempts: db.exam_attempts.countDocuments({}),
    flashcards: db.flashcards.countDocuments({}),
    learningDays: db.learning_days.countDocuments({}),
    reviewStates: due("flashcard_review_states"),
    examSchedules: due("exam_review_schedules")
  }));'
REVISIONS_JS='print("REVISIONS " + db.exam_question_revisions.countDocuments({}) + " CONFLICTS "
  + db.exam_merge_conflicts.countDocuments({}));'

# Remet le contenu au format d'avant la story (chaque {en: x} redevient x) et ajoute des données d'apprenant.
LEGACY_JS='
  function legacy(v) {
    if (Array.isArray(v)) { return v.map(legacy); }
    if (v !== null && typeof v === "object" && v.constructor === Object) {
      const keys = Object.keys(v);
      if (keys.length === 1 && keys[0] === "en") { return v.en; }
      const copy = {};
      keys.forEach(k => { copy[k] = legacy(v[k]); });
      return copy;
    }
    return v;
  }
  ["roadmaps", "steps", "courses", "course_contents", "exam_questions", "exam_question_revisions", "flashcards"]
    .forEach(c => db.getCollection(c).find().toArray().forEach(d => db.getCollection(c).replaceOne({_id: d._id}, legacy(d))));
  const due = new Date("2027-01-15T00:00:00Z");
  db.course_progress.insertOne({userId: "u1", courseId: "python-basics", status: "VALIDATED", updatedAt: new Date()});
  db.exam_attempts.insertOne({userId: "u1", courseId: "python-basics", attemptedAt: new Date(), correct: 5, total: 5,
    scorePercent: 100, passed: true, missedQuestionIds: []});
  db.learning_days.insertOne({_id: "u1|2026-12-01", userId: "u1", day: "2026-12-01", events: 1});
  db.flashcard_review_states.insertOne({_id: "u1|python-basics:types", userId: "u1", cardId: "python-basics:types",
    courseId: "python-basics", repetitions: 1, intervalDays: 1, easeFactor: 2.5, dueAt: due,
    lastReviewedAt: new Date("2027-01-14T08:00:00Z"), lastRating: "GOOD", reviews: 1});
  db.exam_review_schedules.insertOne({_id: "u1|python-basics", userId: "u1", courseId: "python-basics",
    reviewLevel: 1, dueAt: due, lastScorePercent: 100, lastAttemptAt: new Date(), attempts: 1});
  print("LEGACY " + typeof db.exam_questions.findOne().prompt);'

if [ -z "${BACKEND_IMAGE:-}" ]; then
  BACKEND_IMAGE="${PROJECT}-backend:test"
  log "construction de l'image backend ($BACKEND_IMAGE)"
  "$DOCKER" build -q -f "$ROOT/backend/Dockerfile" -t "$BACKEND_IMAGE" "$ROOT" >/dev/null || die "construction de l'image backend"
fi
"$DOCKER" network create "$NETWORK" >/dev/null

if [ -z "$ARCHIVE" ]; then
  log "1/5 copie fabriquée : base remplie par le backend puis remise au format d'avant la story ($MONGO_IMAGE)"
  "$DOCKER" run -d --name "$SOURCE" --network "$NETWORK" "$MONGO_IMAGE" >/dev/null
  wait_mongo "$SOURCE"
  backend_pass "$SOURCE" seed
  mongo_eval "$SOURCE" "$LEGACY_JS" | grep -q "LEGACY string" || die "remise au format d'avant la story"
  ARCHIVE="$WORK/copy.archive"
  "$DOCKER" exec "$SOURCE" mongodump --quiet --archive --db "$DB" > "$ARCHIVE" || die "mongodump"
  [ -s "$ARCHIVE" ] || die "archive mongodump vide"
else
  log "1/5 copie donnée : $ARCHIVE"
fi

log "2/5 mongorestore dans un mongo neuf et relevé AVANT"
"$DOCKER" run -d --name "$RESTORED" --network "$NETWORK" "$MONGO_IMAGE" >/dev/null
wait_mongo "$RESTORED"
"$DOCKER" exec -i "$RESTORED" mongorestore --quiet --drop --archive < "$ARCHIVE" || die "mongorestore"
before="$(mongo_eval "$RESTORED" "$SNAPSHOT_JS" | grep '^SNAPSHOT ')" || die "relevé avant"
log "avant : $before"

log "3/5 1er passage de la migration (démarrage du backend sur la copie)"
backend_pass "$RESTORED" pass1
grep -q "Data migration 014-localized-content applied" "$WORK/pass1.log" || die "la migration 014 n'a pas été jouée"
revisions1="$(mongo_eval "$RESTORED" "$REVISIONS_JS" | grep '^REVISIONS ')"

log "4/5 2e passage : entrée 014 retirée du journal, backend relancé"
mongo_eval "$RESTORED" 'db.schema_migrations.deleteOne({_id: "014-localized-content"}); print("RESET ok");' \
  | grep -q "RESET ok" || die "retrait de l'entrée 014 du journal"
backend_pass "$RESTORED" pass2
grep -q "Data migration 014-localized-content applied (0 document(s) changed)" "$WORK/pass2.log" \
  || { grep "014-localized-content" "$WORK/pass2.log" >&2 || true; die "le 2e passage a encore modifié des documents"; }
if grep -q "conflict with a new version of their exam file" "$WORK/pass1.log" "$WORK/pass2.log"; then
  die "WARN overwrittenEdits au démarrage après la migration"
fi
revisions2="$(mongo_eval "$RESTORED" "$REVISIONS_JS" | grep '^REVISIONS ')"
[ "$revisions1" = "$revisions2" ] || die "journal des révisions modifié par le redémarrage ($revisions1 -> $revisions2)"

log "5/5 relevé APRÈS"
after="$(mongo_eval "$RESTORED" "$SNAPSHOT_JS" | grep '^SNAPSHOT ')" || die "relevé après"
log "après : $after"
[ "$before" = "$after" ] || die "progressions, tentatives, cartes, jours ou échéances différents après les deux passages"
log "OK : migration jouée deux fois sur la copie restaurée, aucune donnée d'apprenant ni échéance changée"
