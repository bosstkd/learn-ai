# Recette de livraison

Ce document décrit les contrôles à faire après chaque livraison sur l'environnement de test : préparation du compte de recette, test automatique contre l'application déployée, puis vérification manuelle du bouton **Copy** avec de vrais lecteurs d'écran. Il s'adresse à l'opérateur (ou à DevPilot) qui fusionne et déploie.

## Vue d'ensemble

| Étape | Qui | Automatisée | Commande ou action |
| --- | --- | --- | --- |
| 1. Fusion sur `main` | DevPilot ou opérateur | Non (hors dépôt) | Fusion de la branche de la story |
| 2. Compte de recette | Opérateur, une seule fois | Oui, au démarrage du backend | `ACCEPTANCE_ACCOUNT_EMAIL` et `ACCEPTANCE_ACCOUNT_PASSWORD` dans `.env` |
| 3. Déploiement de test | DevPilot ou opérateur | Oui | `docker compose -f docker-compose.devpilot.yml up -d --build` |
| 4. Test de copie sur l'application déployée | DevPilot ou opérateur | Oui | `scripts/delivery-acceptance.sh https://hote/test/learn-ai/` |
| 5. Lecteurs d'écran | Personne qui teste l'accessibilité | Non (résultat consigné) | Procédure plus bas, puis `scripts/screen-reader-check.py record` |

Le dépôt ne peut ni fusionner ni déployer lui-même : les étapes 1, 3, 4 et 5 restent à lancer à chaque livraison. Le mode remote du test (étape 4) est en revanche validé en continu : `./devpilot-verify.sh` et la CI le rejouent, avec le même script et un vrai navigateur, contre une vraie pile démarrée pour l'occasion (pile locale sans Docker, ou pile Docker en CI), avec un compte de recette créé par le backend exactement comme sur l'environnement déployé.

## Préparer le compte de recette

Le test de livraison se connecte avec un compte ACTIF. L'inscription publique exige de recevoir un email de confirmation ; pour ne pas dépendre d'une boîte aux lettres, le backend crée lui-même un compte de recette au démarrage.

1. Dans le fichier `.env` de l'environnement de test (jamais versionné), ajouter :

```bash
ACCEPTANCE_ACCOUNT_EMAIL=recette@exemple.org
ACCEPTANCE_ACCOUNT_PASSWORD=<mot de passe d'au moins 12 caractères, avec une lettre et un chiffre>
```

2. Redémarrer le backend (`docker compose -f docker-compose.devpilot.yml up -d`). Le journal du backend indique `Acceptance account recette@exemple.org: created`, puis `unchanged` aux démarrages suivants. Tant que le compte n'est pas déclaré, la pile de test (`ACCEPTANCE_ACCOUNT_EXPECTED=true` dans `docker-compose.devpilot.yml`) écrit au démarrage l'avertissement `No acceptance account is declared…`, et `scripts/deploy.sh` affiche une ATTENTION (`--require-acceptance-account` : refus, code 4).
3. Comportement :
   - le compte est créé actif, sans email envoyé, et n'est jamais administrateur (un email listé dans `ADMIN_EMAILS` ou ayant reçu le rôle est refusé : le backend ne démarre pas) ;
   - changer le mot de passe dans `.env` puis redémarrer le remplace et ferme les sessions ouvertes du compte ;
   - chaque démarrage lève les blocages de connexion du compte (après des essais ratés) ;
   - si un apprenant possède déjà un compte avec cet email, ce compte n'est JAMAIS modifié : le journal affiche une erreur et il faut choisir un autre email ;
   - un mot de passe trop faible, ou absent alors que l'email est donné, empêche le démarrage (message explicite).
4. Variante : `ACCEPTANCE_ACCOUNT_PASSWORD_FILE` désigne un fichier contenant le mot de passe.

Le compte de recette est un compte apprenant normal : sa progression de lecture du cours `python-basics` est écrite par le test. Ne pas l'utiliser pour autre chose.

## Lancer le test de livraison

Depuis une machine qui a accès à l'application déployée (Linux x86_64 Debian ou Ubuntu, ou macOS, avec Node.js et Python 3), à la racine du dépôt, avec le même `.env` que l'environnement déployé :

```bash
scripts/delivery-acceptance.sh https://hote/test/learn-ai/
```

Le script lit `.env` (autre fichier : `ENV_FILE`), vérifie que le compte de recette est déclaré (sinon code 4 et la marche à suivre) puis que l'application répond (`api/health` = UP, sinon code 3, rien n'est testé), rejoue le test de copie (`E2E_STACK=remote scripts/e2e.sh`), rappelle l'état des vérifications par lecteurs d'écran et écrit un compte rendu JSON daté dans `delivery-reports/` (adresse, commit, compte utilisé, résultat ; jamais le mot de passe ; dossier ignoré par git, à joindre au compte rendu de livraison). Code de sortie 0 = recette automatique réussie. Équivalent manuel :

```bash
set -a; . ./.env; set +a
E2E_STACK=remote E2E_BASE_URL=https://hote/test/learn-ai/ scripts/e2e.sh
```

`E2E_EMAIL` et `E2E_PASSWORD` peuvent remplacer le compte de recette (ils sont prioritaires). Le mot de passe n'est jamais affiché ni passé en argument. Rien n'est construit ni démarré : seul le test de copie est rejoué dans Chromium :

- connexion avec le compte de recette, ouverture de la première section du cours `python-basics` ;
- clic sur **Copy** et relecture du vrai presse-papiers (le code copié est exactement celui du bloc) ;
- seconde copie d'affilée : la région annoncée aux lecteurs d'écran est vidée puis réécrite. Ce contrôle porte sur le DOM ET sur l'arbre d'accessibilité de Chromium (celui que le navigateur transmet aux lecteurs d'écran) : rôle `status`, annonce `polite`, région atomique, aucun texte exposé pendant 100 ms, puis **Copied!** de nouveau exposé. L'horloge de la page est contrôlée par le test, ce qui rend la vérification indépendante de la vitesse du réseau ;
- le message disparaît après 2 secondes et le bouton garde son libellé **Copy**.

Code de sortie 0 = recette réussie. En cas d'échec, Playwright affiche l'étape fautive ; la trace est conservée dans `e2e/test-results/`.

## Vérification manuelle avec des lecteurs d'écran

Les tests automatiques prouvent que la région est vidée puis réécrite, et que le navigateur l'expose correctement. Ils ne peuvent pas prouver qu'un lecteur d'écran prononce bien le message : cela dépend du lecteur, de sa version et du navigateur. Cette vérification est à faire à la main, au moins à chaque modification du composant de bloc de code (`frontend/src/components/CodeBlock.vue`) et une fois par an.

Combinaisons à couvrir (les plus répandues) :

| Lecteur d'écran | Système | Navigateur |
| --- | --- | --- |
| NVDA (dernière version) | Windows | Firefox, puis Chrome |
| JAWS (dernière version) | Windows | Chrome |
| VoiceOver | macOS | Safari |
| VoiceOver | iOS | Safari |

Procédure, pour chaque combinaison :

1. Se connecter à l'application de test avec le compte de recette et ouvrir le cours **Python basics**, section 1.
2. Avec le clavier seulement (touche Tab), atteindre le bouton **Copy** du premier exemple de code. Attendu : le lecteur annonce « Copy code, bouton » (ou l'équivalent dans sa langue).
3. Appuyer sur Entrée. Attendu : le lecteur annonce **Copied!**, sans que le focus quitte le bouton.
4. Appuyer de nouveau sur Entrée moins de 2 secondes après. Attendu : **Copied!** est annoncé une seconde fois.
5. Coller dans un éditeur de texte. Attendu : le code exact du bloc.
6. Sur un navigateur qui refuse l'accès au presse-papiers (ou en refusant la permission), appuyer sur Entrée. Attendu : le lecteur annonce **Copy failed, select the code manually**.

Consigner le résultat de chaque combinaison dans le registre versionné `acceptance/screen-reader-checks.json`, puis le committer :

```bash
python3 scripts/screen-reader-check.py record --reader NVDA --reader-version 2026.1 --platform Windows \
  --browser Firefox --tester "Prénom Nom" --result ok --app-version <commit>
python3 scripts/screen-reader-check.py record --reader JAWS --reader-version 2026 --platform Windows \
  --browser Chrome --tester "Prénom Nom" --result ko --failed-step 4 --notes "Copied! annoncé une seule fois"
python3 scripts/screen-reader-check.py status
```

Chaque vérification garde l'empreinte du composant vérifié (`frontend/src/components/CodeBlock.vue`) : si le composant change, ou après un an, elle est périmée et `status` la redemande (avec la commande à lancer). `--tester` nomme la personne qui a écouté le lecteur (jamais une IA) ; un KO exige l'étape ratée. `./devpilot-verify.sh` affiche un avertissement tant que les cinq combinaisons ne sont pas vérifiées OK ; en diffusion publique (`LEARNAI_RELEASE=1`), `check --strict` le refuse.

Un résultat KO à l'étape 4 signifie que ce lecteur ne réannonce pas le message : l'augmentation du délai entre l'effacement et la réécriture (`ANNOUNCE_RESET_MS` dans `CodeBlock.vue`, 100 ms) est la première piste.

## Vérification manuelle des emails dans de vrais clients de messagerie

Les tests automatiques vérifient le HTML des emails, les contrastes et une SIMULATION des principaux clients (Outlook pour Windows, Gmail, clients sans dégradé, Apple Mail). Ils ne remplacent pas un essai dans les vrais clients, à faire avant une diffusion publique et après toute modification de l'apparence des emails.

1. Lancer les tests du backend (`mvn -pl backend -am test` depuis la racine, ou seulement `-Dtest=EmailPreviewsTest`) : les aperçus sont écrits dans `backend/target/email-previews/` (un `.eml` par modèle et par langue, le HTML seul, et le HTML tel que chaque client simulé l'afficherait ; voir `README.txt`).
2. Ouvrir chaque `.eml` dans les clients à couvrir : Outlook pour Windows, Outlook sur le web, Gmail (web et application mobile), Apple Mail (macOS et iOS), Thunderbird ; ou les importer dans un service d'aperçu multi-clients.
3. Pour chaque client, vérifier :
   - l'en-tête : marque **learn AI** en blanc sur fond indigo (dégradé, ou couleur pleine indigo si le client ne gère pas les dégradés) et sous-titre lisible ;
   - la carte centrée de 600 px au plus sur ordinateur, pleine largeur sur mobile, sans défilement horizontal ;
   - le texte lisible, dans une police sans empattement (jamais Times New Roman), le code de secours en police à chasse fixe ;
   - chaque lien souligné et cliquable, menant à l'adresse indiquée ;
   - en mode sombre du client, le texte reste lisible (certains clients inversent les couleurs malgré `color-scheme: light only`).
4. Noter le client, sa version, le système, le résultat et l'éventuelle anomalie dans le compte rendu de livraison.

## Vérification visuelle du bouton « Run » des exercices

Le scénario `e2e/tests/exercise-run.spec.mjs` enregistre, si on le lui demande, la zone de l'exercice après une
exécution (console ouverte sur l'onglet des erreurs) en thème clair et sombre, à 1280 et 390 px :

```bash
mkdir -p /tmp/captures-run
E2E_EXERCISE_CAPTURES=/tmp/captures-run E2E_GREP="Run a Python" scripts/e2e.sh
```

Relire les 4 images : bouton **Run** à côté de **Run the tests**, console lisible (texte clair sur fond sombre en
thème sombre), onglets **Output (stdout)** / **Errors (stderr)** distincts, rien de coupé à 390 px. Le scénario
compare le texte caractère par caractère ET vérifie le RENDU de l'emoji (dessiné en couleur, pas en carré) : la pile
locale extrait au besoin une police d'emoji en couleur (`scripts/e2e-browser-libs.py --emoji-font`, paquet
`fonts-noto-color-emoji` de la distribution, `FONTCONFIG_FILE`), la CI l'installe avec Playwright. Sur la pile Docker
(CI), l'exercice noté doit être exécuté par le VRAI runner-service (`E2E_EXPECT_ENGINE=runner-service`,
`CODE_ENGINE=runner`) et le scénario « service coupé » arrête réellement le service (`E2E_RUNNER_DOWN_CMD`). Le bouton **Copier** des leçons est contrôlé par le même scénario
(service coupé : ancré en haut à droite, 44 x 44 px).

## Actions humaines avant la diffusion publique

Certaines vérifications ne peuvent pas être faites par l'outillage du dépôt : elles exigent un expert, un passage réel de la CI ou un vrai lecteur d'écran. Leur état est affiché par `./devpilot-verify.sh` (avertissements) et bloque la diffusion publique (`LEARNAI_RELEASE=1`, `scripts/deploy.sh --public`) tant qu'elles ne sont pas faites.

| Élément | État actuel | Commande d'état | Comment le solder |
| --- | --- | --- | --- |
| Relecture des cours anglais (25) | relecture assistée par IA | `python3 scripts/course-review.py check --require-human` | `course-review.py sheet --pending`, cocher, puis `record <ids> --kind human --sheet FICHE` |
| Traductions françaises (27 unités cours, roadmap, positionnement) | relecture assistée par IA | `python3 scripts/translation-review.py check --require-human` | `translation-review.py sheet --pending` (fiches dans `review-sheets/translations/`), cocher au fil de l'eau, suivre l'avancement avec `translation-review.py progress`, puis inscrire d'un coup toutes les fiches entièrement cochées : `record --ready --kind human --sheet review-sheets/translations --reviewer NOM --notes TEXTE` (ou une unité : `record <unité> --kind human … --sheet FICHE`) |
| Définitions du glossaire (`glossary:definitions`, 61 définitions et 3 décisions de sens par leçon) | relecture assistée par IA | même commande | `translation-review.py sheet glossary:definitions`, cocher chaque définition et chaque décision de sens (`{sense:…}`), vérifier avec `progress` (état `ready`), puis `record glossary:definitions --kind human … --sheet FICHE` (ou `record --ready`) |
| Jeu de captures de la CI (`e2e/tests/__screenshots__/ci/charter/`) | absent | `python3 scripts/ci-screenshots.py check --strict` | lancer le job e2e de la CI (`update_screenshots`), `ci-screenshots.py fetch` (ou `import --zip`) qui écrit aussi la fiche `review-sheets/ci-screenshots.md`, relire en cochant, suivre avec `ci-screenshots.py progress` (état `ready`), `review --sheet --reviewer --notes`, committer |
| Lecteurs d'écran (bouton Copier) | 0/5 combinaisons | `python3 scripts/screen-reader-check.py check --strict` | voir « Vérification manuelle avec des lecteurs d'écran » |
| Bac à sable lancé sous Docker (uid 1001, isolation Landlock ou gVisor) | jamais lancé sous Docker par l'outillage du dépôt (contrôles exécutés seulement contre un serveur local) | `python3 scripts/sandbox-host-check.py --probe` sur l'hôte de recette | `DOCKER_SMOKE=1 ./devpilot-verify.sh` sur une machine avec Docker ou job CI « images » : vérifier dans `sandbox-smoke-report.jsonl` (artefact `smoke-report-*`) une ligne par pile avec `uid` 1001 et `isolation` `landlock-v…` en recette ; sous gVisor (`SANDBOX_RUNTIME=runsc`), même contrôle avec `isolation` `gvisor (…)` |
| `docker compose up --wait` sur un vrai Docker (image du moteur d'exécution démarrée et saine) | éprouvé sans Docker : configuration compose, commande et contrôle de santé de `python-runner-image` exécutés localement, `scripts/compose-wait-check.py` sur des sorties enregistrées | `python3 scripts/compose-wait-check.py check compose-wait-report.jsonl --expect recette,recette-restart,devpilot --require-real-engine` (refuse un relevé simulé, sans version du moteur Docker ni identifiant de conteneur) | job CI « images » (`scripts/docker-smoke-test.sh`, rapport `compose-wait-report.jsonl` dans l'artefact `smoke-report-*`, résumé du job) ; en local : `DOCKER_SMOKE=1 ./devpilot-verify.sh` sur un hôte avec Docker ; puis committer `compose-wait-evidence.json` de l'artefact sous `acceptance/compose-wait-evidence.json` (`python3 scripts/compose-wait-check.py evidence --strict` doit répondre `valid`) |
| Moteur d'exécution Python sous vrai Docker (attachement de l'entrée standard, harnais en deux processus, exercice noté et « service coupé » dans le navigateur) | éprouvé sans Docker : chaîne proxy -> simulateur du protocole Docker -> vrai `validate.py` (`docker-proxy/tests/test_attach_chain.py`), chaîne HTTP runner-service -> vrais `validate.py`/`run.py` en processus locaux (`LocalValidationChainTest`), Playwright avec le faux service | `python3 scripts/runner-isolation-report.py check runner-isolation-report.json` | job CI `python-runner` (rapport `runner-isolation-report`, contrôles exigés dont la validation par stdin, le superviseur et (story #327) le chargement de pandas + scikit-learn sous 0,5 CPU dans les délais du backend, durée MESURÉE `libraryLoadMs` dans le rapport, son résumé et le registre (story #339) ; committer `runner-isolation-evidence.json` de l'artefact sous `acceptance/runner-isolation-evidence.json`, `python3 scripts/runner-isolation-report.py evidence --strict` doit répondre `valid`) puis job CI `e2e` (pile Docker : `E2E_EXPECT_ENGINE=runner-service`, arrêt réel par `E2E_RUNNER_DOWN_CMD`) ; en local : `scripts/python-runner-isolation-tests.sh` puis `E2E_STACK=docker scripts/e2e.sh` sur un hôte avec Docker |

Le nom inscrit pour une relecture humaine ne doit pas mentionner d'outil d'IA : les scripts refusent sinon l'inscription.

À noter : l'environnement de test DevPilot n'a pas de socket Docker ; « Validate » et « Run » y restent actifs et passent par le bac à sable `sandbox` (`CODE_ENGINE=auto`), ce que `DevPilotSandboxValidationIntegrationTest` vérifie avec le vrai serveur du bac à sable. La chaîne de validation de runner-service (HTTP, harnais `validate.py`, jeton) est, elle, exécutée sans Docker par `LocalValidationChainTest` (processus locaux à la place des conteneurs). Les conteneurs jetables de runner-service ne se vérifient qu'en recette ou dans le job CI `python-runner` (ligne « Moteur d'exécution Python sous vrai Docker » ci-dessus).

### Suivi des trois relectures (traductions, glossaire, jeu CI)

`python3 scripts/human-reviews.py` réunit en un seul tableau les trois relectures humaines outillées par `translation-review.py` et `ci-screenshots.py`, et donne pour chacune la prochaine commande à lancer :

| Action | États possibles | Exemple de commande proposée |
| --- | --- | --- |
| `translations` (unités cours, roadmap, positionnement) | `not-started`, `in-progress`, `ready`, `done` | `translation-review.py sheet --pending`, puis `record --ready --kind human --sheet review-sheets/translations` |
| `glossary` (`glossary:definitions`) | idem | `translation-review.py record glossary:definitions --kind human --sheet …` |
| `ci-screenshots` (jeu `ci/charter/`) | idem | job e2e `update_screenshots`, `ci-screenshots.py fetch`, puis `review --sheet …` et commit |

`ready` signifie que toutes les cases sont cochées et qu'il ne reste qu'à inscrire la relecture ; `done` que la relecture humaine est inscrite et à jour (pour le jeu CI, `ci-screenshots.py progress` affiche alors `reviewed` ; penser à committer `e2e/tests/__screenshots__/ci/`). Options : `--json`, `--sheets DIR`, `--ci-sheet FICHE`, `--strict` (code 1 s'il reste une relecture : utilisé par `./devpilot-verify.sh` quand `LEARNAI_RELEASE=1`). Le script ne modifie rien ; il est aussi affiché dans le résumé du passage de la CI.

Le même tableau rappelle les deux PREUVES CI conservées dans le dépôt, que seul un vrai passage de la CI peut produire (DevPilot n'a ni Docker ni socket) : `compose-wait` (job « images », registre `acceptance/compose-wait-evidence.json`) et `runner-isolation` (job `python-runner` : vrais conteneurs jetables du service d'exécution et vrai proxy, registre `acceptance/runner-isolation-evidence.json`). Une troisième ligne, `runner-containers`, est DÉDUITE de `runner-isolation` : les conteneurs jetables du service d'exécution (un conteneur neuf, limité puis supprimé par exécution) ne peuvent pas être vus en DevPilot (pas de socket Docker) ; elle n'est `valid` que si la preuve d'isolation l'est ET a prouvé les contrôles de conteneur (`CONTAINER_CHECKS` de `runner-isolation-report.py` : aucun orphelin après 50 exécutions, limites du conteneur en cours), sinon elle renvoie vers la même commande `ci-evidence.py fetch --proof runner-isolation` ou vers la recette (`scripts/python-runner-smoke.sh`). Chacune est `missing`, `stale` ou `valid`, avec la commande suivante ; elles figurent aussi dans le dossier de relecture écrit par `--prepare` (« Preuves CI conservées dans le dépôt ») et dans la sortie `--json` (`ciProofs`). Elles n'entrent pas dans `--strict`, qui ne porte que sur les relectures humaines : `./devpilot-verify.sh` exige chacune séparément quand `LEARNAI_RELEASE=1`.

Une fois le job CI concerné passé, les deux preuves s'inscrivent en UNE commande, sans télécharger l'artefact à la main : `GITHUB_TOKEN=<jeton actions: read> python3 scripts/ci-evidence.py fetch [--run-id N] [--proof runner-isolation|compose-wait|all]` (dépôt `GITHUB_REPOSITORY`, sinon le remote `origin`). Le script prend l'artefact du passage demandé (par défaut le plus récent : `runner-isolation-report` du job `python-runner`, `smoke-report-*` du job « images »), rejoue le rapport avec l'outil de la preuve (`record` : passage complet sur un vrai moteur), vérifie que le registre produit par la CI est bien celui de CE passage et de CE rapport, et que les sources surveillées (fichiers compose, image du moteur, proxy, runner-service, test d'isolation) sont identiques à celles du dépôt local, puis le recopie tel quel dans `acceptance/` et contrôle `evidence --strict`. Sinon rien n'est écrit (code 1 ; code 2 pour un jeton, un dépôt ou une URL invalides). Variante hors ligne, avec l'archive téléchargée depuis la page du passage : `python3 scripts/ci-evidence.py import --proof <preuve> --zip <archive> --run-url <URL du passage>`. Il reste à relire et committer `acceptance/` (commit humain). Le jeton n'est jamais écrit ni affiché.

Pour remettre le travail à l'expert, `python3 scripts/human-reviews.py --prepare` écrit d'un coup tout ce qui peut être préparé sans lui : les fiches des traductions et du glossaire (`review-sheets/translations/`), la fiche du jeu CI s'il a déjà été importé (`review-sheets/ci-screenshots.md`), puis un dossier de relecture `review-sheets/human-reviews.md` (option `--handoff FICHIER`) qui donne, pour chaque action, son état, la prochaine commande et la procédure complète. Rien n'est inscrit dans les registres. Une fiche de la version actuelle déjà en partie cochée n'est jamais réécrite, ni par `--prepare`, ni par `translation-review.py sheet`, ni par `ci-screenshots.py sheet` (l'option `--force` de ces deux commandes la réécrit vierge) : l'expert peut relancer la préparation sans perdre ses coches. Une fiche périmée (contenu modifié depuis) est réécrite.

Une fois les fiches cochées, l'expert inscrit tout en une seule commande : `python3 scripts/human-reviews.py --record --reviewer "<nom>" --notes "<notes>" [--date AAAA-MM-JJ]`. Elle inscrit les fiches de traduction entièrement cochées, glossaire compris (`translation-review.py record --ready --kind human`), puis le jeu de captures de la CI s'il est entièrement coché (`ci-screenshots.py review`). Le script ne coche jamais rien. Un nom qui mentionne une IA est refusé avant toute inscription (code 2), et s'il n'y a rien de prêt, le code de sortie est 1. Il reste ensuite à committer `e2e/tests/__screenshots__/ci/` (commit humain).

Ce que seuls de vrais passages de la CI produisent se récupère aussi en une commande, après avoir lancé le job e2e avec « update_screenshots » et les jobs « images » et « python-runner » : `GITHUB_TOKEN=<jeton actions: read> python3 scripts/human-reviews.py --fetch-ci` télécharge le jeu de captures de la CI s'il n'a pas encore été importé (un jeu déjà importé, en cours de relecture ou relu n'est jamais remplacé) puis chaque preuve CI non valide (`compose-wait`, `runner-isolation`, contrôlées par `ci-evidence.py`). Sans jeton, rien n'est appelé (code 2) ; une étape refusée n'empêche pas les suivantes (code 1). Rien n'est coché ni committé : relire, cocher la fiche du jeu CI, `--record`, puis committer `e2e/tests/__screenshots__/ci/` et `acceptance/`. L'option se combine avec `--prepare` (la fiche du jeu importé est alors écrite dans le dossier de relecture).

