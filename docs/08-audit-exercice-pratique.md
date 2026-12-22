# Audit de l'exercice pratique et moteur d'exécution Python

Ce document fait l'état des lieux de l'exercice de code noté (story #61) et relie chaque exigence du moteur
d'exécution Python isolé (story #248) à un test automatisé. Il est contrôlé par
`deploy-tests/python-runner.test.mjs` : chaque fichier de test cité ici doit exister dans le dépôt.

## État des lieux de l'exercice pratique

| Domaine | Livré | Manquant | À réutiliser | Tests existants |
| --- | --- | --- | --- | --- |
| Modèle d'exercice | Fichiers `exercises/<courseId>.json` (titre, énoncé, code de départ, solution jamais servie, 1 à 20 tests nommés), validés au démarrage par `CodeExerciseCatalog` ; 3 exercices livrés ; résultat `code_exercise_results` (meilleur score, dernier code) | Saisie en ligne par l'administrateur (édition d'exercice) ; exercices des autres cours | `CodeExercise`, `CodeExerciseCatalog`, `CodeExerciseResult.next` | `backend/src/test/java/com/learnai/exercise/CodeExerciseCatalogTest.java`, `sandbox/tests/test_shipped_exercises.py` |
| Évaluation actuelle | Bac à sable Python sans réseau (service `sandbox`, file de fichiers partagée, `harness.py` : setrlimit, crochet d'audit, Landlock) ; tests nommés, score « réussis / total », délai 10 s | Conteneur jetable PAR exécution (un seul conteneur partagé aujourd'hui) ; bibliothèques scientifiques (numpy, pandas, scikit-learn) absentes ; codes de sortie détaillés (mémoire, sortie tronquée) | Notation par tests et messages (`harness.py`), statuts `CodeRunResult` (OK, TIMEOUT, ERROR) ; le NOUVEAU moteur `runner-service` fournira l'isolation par conteneur | `sandbox/tests/test_sandbox.py`, `backend/src/test/java/com/learnai/exercise/SandboxQueueRunnerTest.java`, `backend/src/test/java/com/learnai/exercise/CodeExerciseIntegrationTest.java` |
| Rendu de l'éditeur | `CodeExercise.vue` (énoncé, noms des tests, résultat test par test, sortie), `CodeEditor.vue` + `codeEditing.js` (Tab, Entrée, Échap puis Tab) | Coloration syntaxique dans l'éditeur (la console du bouton « Run », story #250, affiche les nouveaux codes) | `CodeEditor`, `codeEditing.js`, `UiField` multiligne | `frontend/tests/CodeExercise.test.js`, `frontend/tests/codeEditing.test.js` |
| Énoncé bilingue (#130) | Variante `fr {title, prompt}` du fichier, servie via `ContentLocale.text("exercise:<c>.title|prompt")` ; rechargement des textes au changement de langue, code en cours gardé | Messages d'erreur du moteur d'exécution traduits (les sorties Python restent en anglais) | `ContentLocale`, `watchContentLanguage` | `backend/src/test/java/com/learnai/exercise/CodeExerciseCatalogTest.java`, `frontend/tests/CodeExercise.test.js`, `frontend/tests/bilingualExam.test.js` |
| Bouton Copier (#106/#107) | `CodeBlock.vue` unique (copie exacte, région `aria-live`, 44 px, focus visible) dans les leçons, points clés et corrections | Bouton Copier dans l'éditeur d'exercice et sur la sortie d'exécution | `CodeBlock.vue`, `clipboard.js` | `frontend/tests/CodeBlock.test.js`, `frontend/tests/codeCopy.test.js` |
| Codes d'erreur (#117) | `ErrorCode` stables : `CODE_EXERCISE_NOT_FOUND`, `CODE_EXERCISE_INVALID`, `CODE_EXERCISE_CODE_REQUIRED`, `CODE_EXERCISE_CODE_TOO_LONG`, `CODE_EXERCISE_RUN_IN_PROGRESS`, `CODE_SANDBOX_UNAVAILABLE`, `CODE_SANDBOX_BUSY`, traduits en/fr | Livrés par #250 pour le bouton « Run » : `CODE_RUN_*`, `CODE_RUNNER_BUSY`, `CODE_RUNNER_UNAVAILABLE` ; reste la notation par tests dans le nouveau moteur | `ErrorCode`, `ApiError`, `codeText` (front) | `frontend/tests/apiMessages.test.js`, `backend/src/test/java/com/learnai/exercise/CodeExerciseIntegrationTest.java` |
| CourseProgress | Aucun lien : le score de l'exercice ne valide RIEN (ni cours, ni module) ; la progression reste `CourseProgress {userId, courseId, status}` validée par l'examen | Décision produit : l'exercice doit-il compter dans la validation du cours ? | `ProgressService.validateByExam` inchangé | `backend/src/test/java/com/learnai/progress/ProgressServiceTest.java`, `backend/src/test/java/com/learnai/exercise/CodeExerciseIntegrationTest.java` |

## Moteur d'exécution Python isolé : exigences et tests

Légende : « Docker réel » = test exécuté par `scripts/python-runner-isolation-tests.sh` (CI, job « Moteur
d'exécution Python », ou poste avec Docker) ; les autres tournent dans `devpilot-verify.sh` sans Docker.

| Exigence | Test(s) |
| --- | --- |
| Tableau d'audit versionné, relié aux tests | `deploy-tests/python-runner.test.mjs` |
| Conteneur neuf par exécution, supprimé à la fin ; 50 exécutions dont des échecs sans orphelin | `runner-service/src/test/java/com/learnai/runner/PythonRunnerTest.java` ; Docker réel : `runner-service/src/test/java/com/learnai/runner/RealDockerIsolationTest.java` (`docker ps -a` vide) |
| Suppression garantie (finally) et nettoyage périodique des orphelins | `runner-service/src/test/java/com/learnai/runner/PythonRunnerTest.java` |
| Réseau désactivé, lecture seule, /tmp tmpfs 64 Mo, UID 65534, 64 processus, 256 Mo sans swap, 0,5 CPU | `runner-service/src/test/java/com/learnai/runner/ContainerSpecTest.java` ; Docker réel (`docker inspect`) : `runner-service/src/test/java/com/learnai/runner/RealDockerIsolationTest.java` |
| Au-delà de 10 s : conteneur tué, TIMEOUT | `runner-service/src/test/java/com/learnai/runner/HttpDockerEngineTest.java`, `runner-service/src/test/java/com/learnai/runner/PythonRunnerTest.java` ; Docker réel : `runner-service/src/test/java/com/learnai/runner/RealDockerIsolationTest.java` |
| Dépassement de mémoire : MEMORY_LIMIT | `runner-service/src/test/java/com/learnai/runner/RunStatusTest.java`, `python-runner/tests/test_run.py` ; Docker réel (1 Go) : `runner-service/src/test/java/com/learnai/runner/RealDockerIsolationTest.java` |
| Sortie > 64 Ko tronquée : OUTPUT_TRUNCATED | `runner-service/src/test/java/com/learnai/runner/DockerLogsTest.java`, `runner-service/src/test/java/com/learnai/runner/PythonRunnerTest.java` ; Docker réel : `runner-service/src/test/java/com/learnai/runner/RealDockerIsolationTest.java` |
| Codes stables OK, SYNTAX_ERROR, RUNTIME_ERROR, TIMEOUT, MEMORY_LIMIT, OUTPUT_TRUNCATED, RUNNER_BUSY | `runner-service/src/test/java/com/learnai/runner/RunStatusTest.java`, `python-runner/tests/test_run.py` |
| Isolation : appel réseau, fork bomb, while True, 1 Go, /etc/passwd, variables d'environnement | Docker réel : `runner-service/src/test/java/com/learnai/runner/RealDockerIsolationTest.java` ; environnement fixé : `runner-service/src/test/java/com/learnai/runner/ContainerSpecTest.java` |
| Proxy du socket : seulement create, start, wait, logs, delete ; exec, volume, privileged refusés | `docker-proxy/tests/test_proxy.py` (faux moteur Docker ; vrai moteur avec `DOCKER_PROXY_REAL_URL`) |
| Ni le backend ni Nginx n'ont le socket ; service joignable seulement sur le réseau interne | `deploy-tests/python-runner.test.mjs` |
| 4 exécutions simultanées au plus, attente 5 s puis RUNNER_BUSY | `runner-service/src/test/java/com/learnai/runner/PythonRunnerTest.java`, `runner-service/src/test/java/com/learnai/runner/RunControllerTest.java` |
| Image Python 3.12, numpy/pandas/scikit-learn figés, tag learnai-python-runner:1.8.0 | `python-runner/tests/test_run.py`, `deploy-tests/python-runner.test.mjs` ; Docker réel (versions importées) : `runner-service/src/test/java/com/learnai/runner/RealDockerIsolationTest.java` |
| Déploiement via docker-compose, santé verte, print('ok') réussit | `deploy-tests/python-runner.test.mjs` (`scripts/python-runner-smoke.sh` contre un faux service), `runner-service/src/test/java/com/learnai/runner/RunControllerTest.java` ; Docker réel : `scripts/docker-smoke-test.sh` (SMOKE_RUNNER) |
| Bouton « Run » (#250) : Appel du service, stdout/stderr séparés, Unicode, erreur Python (type, ligne, message) | `backend/src/test/java/com/learnai/exercise/PythonRunIntegrationTest.java`, `backend/src/test/java/com/learnai/exercise/PythonErrorTest.java`, `frontend/tests/CodeConsole.test.js` |
| Bouton « Run » (#250) : Délai client 15 s, service arrêté ou réponse illisible => indisponible, UTF-8 | `backend/src/test/java/com/learnai/exercise/HttpPythonRunClientTest.java` |
| Bouton « Run » (#250) : Codes TIMEOUT, MEMORY_LIMIT, OUTPUT_TRUNCATED, RUNNER_BUSY, RUNNER_UNAVAILABLE traduits FR/EN | `backend/src/test/java/com/learnai/exercise/PythonRunIntegrationTest.java`, `frontend/tests/CodeConsole.test.js` |
| Bouton « Run » (#250) : 10 exécutions par minute et par apprenant, 429 avec le délai | `backend/src/test/java/com/learnai/exercise/PythonRunIntegrationTest.java`, `frontend/tests/CodeConsole.test.js` |
| Bouton « Run » (#250) : Code vide ou > 20 Ko refusé sans appel ; double clic = une exécution | `backend/src/test/java/com/learnai/exercise/PythonRunIntegrationTest.java`, `frontend/tests/CodeConsole.test.js` |
| Bouton « Run » (#250) : Navigateur réel 1280 et 390 px : réussite (clair, sombre, contraste >= 4,5:1), erreur de syntaxe, délai dépassé, service coupé (Copier intact) | `e2e/tests/exercise-run.spec.mjs` (pile locale : `e2e/fake-runner.py`) |

## Bouton « Run » de l'apprenant (story #250)

Le bouton **Run** de l'exercice appelle `POST /api/exercises/{id}/run`, qui transmet le code au service
d'exécution (sans notation) ; la console de `CodeExercise.vue` (`CodeConsole.vue`) montre stdout et stderr séparés.
Ses exigences figurent dans le tableau ci-dessus (lignes « Bouton « Run » (#250) »).

## Bouton « Validate » : tests cachés et réussite enregistrée (story #251)

| Exigence | Test(s) |
| --- | --- |
| Harnais : jeton lu sur l'entrée standard avant le code, une seule ligne signée, rien de secret (code, valeurs attendues) | `python-runner/tests/test_validate.py` |
| Harnais : faux succès imprimé, sortie anticipée, tentative d'atteindre le jeton, builtins modifiés => aucun succès | `python-runner/tests/test_validate.py` |
| Harnais : délai par test et global, mémoire, syntaxe, exception au chargement | `python-runner/tests/test_validate.py` |
| Ligne de résultat : jeton exact, une seule ligne, statuts connus, bon nombre | `backend/src/test/java/com/learnai/exercise/ValidationReportTest.java` |
| Proxy : `attach` limité à l'entrée standard, seul point d'entrée de validation admis, pas de TTY | `docker-proxy/tests/test_proxy.py` |
| Service : `POST /api/validations`, conteneur attaché avant `start`, jeton sur l'entrée standard | `runner-service/src/test/java/com/learnai/runner/RunControllerTest.java`, `runner-service/src/test/java/com/learnai/runner/ContainerSpecTest.java`, `runner-service/src/test/java/com/learnai/runner/HttpDockerEngineTest.java` ; Docker réel : `runner-service/src/test/java/com/learnai/runner/RealDockerIsolationTest.java` |
| Réussite enregistrée une fois, tableau de bord et déblocage ; libellés FR avec repli anglais ; faux succès et succès forgé côté client refusés ; erreurs et service indisponible sans changer la progression ; quota partagé | `backend/src/test/java/com/learnai/exercise/ExerciseValidationIntegrationTest.java` |
| Interface : bouton absent sans test caché, résultats icône + texte, FR/EN, désactivé si service indisponible, 429, double clic | `frontend/tests/ExerciseValidation.test.js` |
| Navigateur réel 1280 et 390 px : réussite (clair, sombre) avec progression, partielle, faux succès refusé, service coupé | `e2e/tests/exercise-validate.spec.mjs` (pile locale : `e2e/fake-runner.py`) |
| Charte de l'écran de résultats (vrai Chromium) : réussite, échec partiel, erreur de syntaxe, service indisponible en clair/sombre x FR/EN x 375/1280 px, zéro violation axe-core, rien de coupé, débordant ou hors écran, réussi/échoué = icône + texte contrastés, « Validate » au clavier avec focus visible | `frontend/tests-browser/ExerciseValidationCharter.browser.test.js` |
| Environnement DevPilot sans socket Docker (`CODE_ENGINE=auto`) : « Validate » ACTIF, tests cachés vraiment exécutés par le vrai bac à sable, réussite enregistrée, échec non enregistré, « Run » exécuté aussi | `backend/src/test/java/com/learnai/exercise/DevPilotSandboxValidationIntegrationTest.java` |
| Chaîne de validation de runner-service exécutée sans Docker : vraies requêtes HTTP avec le jeton du backend, vrai contrôleur et vrai `PythonRunner`, ordre attach -> start -> jeton -> wait -> logs -> delete, vrais `validate.py`/`run.py` de l'image (PASSED/ASSERTION/EXCEPTION/TIMEOUT, faux succès imprimé ignoré, erreur de syntaxe, conteneur toujours supprimé) ; seule l'isolation du conteneur reste au job CI | `runner-service/src/test/java/com/learnai/runner/LocalValidationChainTest.java` |

## Ce que le moteur ne fait pas encore

- Story #254 : l'exercice NOTÉ (« Run the tests ») passe par `runner-service` (validation détaillée : messages,
  sortie) ; le bac à sable `sandbox` n'est plus qu'un repli quand le service est absent ou sans Docker.
- Dans le conteneur jetable comme dans le repli bac à sable, le jeton est détenu par un superviseur qui n'exécute
  jamais le code de l'apprenant, et les tests tournent dans un processus JUGE séparé qui ne charge jamais ce code et
  n'en reçoit que des valeurs simples, des références, des mandataires de ses propres fonctions ou des classes
  d'exception miroirs (story #302 pour `python-runner/validate.py`). Story #325 : un objet créé par un test (instance
  ou classe du test, itérateur) est passé à l'apprenant par mandataire (attributs publics seulement, opérations
  exécutées dans le juge) ; numpy (et les autres bibliothèques de l'image) nommé par le code est vu par le juge sous
  SA propre copie, un tableau numpy passe par valeur ; la sortie détaillée garde celle de chaque apprenant relancé.
  Story #327 : une DataFrame ou une Series pandas aux valeurs simples passe aussi par valeur et devient une table du
  pandas DU JUGE ; les bibliothèques tierces nommées par le code sont chargées une seule fois par l'hôte des
  apprenants, hors du délai d'un test (`python-runner/tests/test_story_327.py` ; mesure sous les vraies limites :
  `RealDockerIsolationTest`, contrôle exigé par le rapport d'isolation). Story #339 : les tables de dates/durées sans
  fuseau et de catégories passent aussi par valeur, et le chargement des bibliothèques a son propre budget (5 s au
  plus) au lieu de consommer l'échéance des tests (`python-runner/tests/test_story_339.py`, mesure réelle
  `libraryLoadMs` dans le rapport d'isolation). Story #351 : les dates avec fuseau nommé et les colonnes nullables
  (Int64, boolean, Float64...) passent aussi par valeur (`python-runner/tests/test_story_351.py`, vrai pandas :
  `RealDockerIsolationTest.storyThreeHundredFiftyOneZonedDatesAndNullableColumnsCrossByValue`) ; la durée de
  chargement est mesurée à chaque validation (`libraryLoadMs` de la ligne signée, santé `preload` du runner-service,
  `PreloadMeasurementsTest`). Restent des références : les autres objets de l'apprenant (modèle scikit-learn,
  instance d'une classe de l'apprenant, fuseau à décalage fixe...), dont chaque opération est un appel à
  l'apprenant : sans effet sur le score, plus lent.
- Repli bac à sable (DevPilot) : des processus neufs par exécution (Landlock, limites du noyau, crochet d'audit,
  dossier de travail neuf supprimé ensuite), pas un conteneur neuf : sans socket Docker, et sans `CAP_SYS_ADMIN`
  (refusé par DevPilot), ni conteneur ni espace de noms neuf ne peut être créé ; la frontière reste le conteneur
  `sandbox` partagé. Qu'aucune trace d'une exécution ne soit visible de la suivante est vérifié par
  `sandbox/tests/test_story_302.py`.
- L'environnement de test DevPilot n'autorise aucun montage de l'hôte : le proxy n'y a pas le socket Docker, le
  service y est sain et le backend se replie sur le bac à sable `sandbox` : « Validate » y est ACTIF et exécute
  vraiment les tests cachés (vérifié avec le vrai serveur du bac à sable par `DevPilotSandboxValidationIntegrationTest`). La chaîne de validation de runner-service elle-même (HTTP, harnais `validate.py`, signature par jeton) est exécutée à chaque vérification par `LocalValidationChainTest`, avec des processus locaux à la place des conteneurs. Les conteneurs jetables se vérifient en
  recette (`docker-compose.yml`) et par `scripts/python-runner-isolation-tests.sh` (rapport de passage vérifié,
  joint par le job CI `python-runner`) ; aucun passage sous Docker n'a encore eu lieu dans cet environnement.
| Un seul moteur en recette (`CODE_ENGINE=runner` : exercice noté, Run, Validate par runner-service, sans repli) | `backend/src/test/java/com/learnai/exercise/CodeEngineTest.java`, `deploy-tests/python-runner.test.mjs` |
| Exécution refusée par un service occupé ou indisponible non décomptée de la limite | `backend/src/test/java/com/learnai/exercise/PythonRunIntegrationTest.java`, `backend/src/test/java/com/learnai/exercise/ExerciseValidationIntegrationTest.java` |
| Jeton hors du processus de l'apprenant (superviseur + exécutant), échéance imposée par le superviseur | `python-runner/tests/test_validate.py`, `runner-service/src/test/java/com/learnai/runner/RealDockerIsolationTest.java` |
| Jeton transmis par l'attachement de l'entrée standard au travers du vrai proxy jusqu'au vrai harnais | `docker-proxy/tests/test_attach_chain.py` |
| Emoji rendu en couleur dans la console (police installée, rendu mesuré) ; exercice noté exécuté par le moteur attendu | `e2e/tests/exercise-run.spec.mjs` |
| Repli bac à sable en deux processus : jeton jamais reçu par le processus de l'apprenant, lignes non signées par son nonce ignorées, échéance imposée par le superviseur, code de sortie transmis | `sandbox/tests/test_story_265.py` |
| Ligne d'une erreur d'exécution levée dans une fonction = ligne de la fonction (repli bac à sable comme moteur Docker) | `sandbox/tests/test_story_265.py`, `backend/src/test/java/com/learnai/exercise/DevPilotSandboxValidationIntegrationTest.java`, `backend/src/test/java/com/learnai/exercise/PythonErrorTest.java` |
| État réel des services après `docker compose up --wait` (image du moteur saine) consigné et vérifié | `deploy-tests/compose-wait.test.mjs`, `deploy-tests/docker-smoke.test.mjs` ; Docker réel : job CI « images » (rapport `compose-wait-report.jsonl`) |
| Preuve du démarrage relevée sur un VRAI moteur Docker (version du serveur et de Compose, identifiant de chaque conteneur ; relevé simulé refusé) | `deploy-tests/compose-wait.test.mjs`, `deploy-tests/docker-smoke.test.mjs` |
| Moteur Docker : tests exécutés par un JUGE séparé du code de l'apprenant (module, `sorted`, objet « égal à tout » modifiés : sans effet ; l'apprenant ne reçoit ni les tests ni le jeton ; apprenant neuf après un délai, aucun processus survivant) | `python-runner/tests/test_story_302.py` ; Docker réel : `runner-service/src/test/java/com/learnai/runner/RealDockerIsolationTest.java` |
| Limites du protocole levées : globales relues à chaque accès, fonctions d'un test passées à l'apprenant (rappels exécutés dans le juge), exceptions de l'apprenant vues sous une classe miroir de sa hiérarchie | `sandbox/tests/test_story_302.py`, `python-runner/tests/test_story_302.py` |
| Objets d'un test (instance, classe, itérateur) passés à l'apprenant par mandataire, attributs privés, modules et cadres du juge inaccessibles ; numpy du JUGE (modifier numpy depuis le code ne fausse rien), tableaux par valeur ; sortie détaillée de tous les apprenants relancés après un délai | `sandbox/tests/test_story_325.py`, `python-runner/tests/test_story_325.py` ; Docker réel : `runner-service/src/test/java/com/learnai/runner/RealDockerIsolationTest.java` |
| Repli bac à sable : rien d'une exécution visible de la suivante (dossier, processus, modules, fichiers hors dossier) | `sandbox/tests/test_story_302.py` |
| Preuve CI de `docker compose up --wait` consignée dans un registre versionné, périmée dès qu'un fichier compose change | `deploy-tests/compose-wait.test.mjs` |
| Repli bac à sable : tests exécutés par un processus JUGE qui ne charge jamais le code de l'apprenant (module modifié, objet « égal à tout », sous-classe d'`int` menteuse : sans effet ; le processus apprenant ne reçoit ni les tests ni le jeton) | `sandbox/tests/test_story_281.py` |
