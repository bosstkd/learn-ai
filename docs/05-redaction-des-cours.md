# Rédaction et relecture des cours

Ce document décrit comment le contenu pédagogique est rédigé, contrôlé automatiquement et relu. Il s'adresse aux auteurs et relecteurs des cours.

## Où se trouvent les cours

- Un fichier Markdown par cours : `backend/src/main/resources/courses/<courseId>.md`, où `<courseId>` est l'identifiant du cours dans `backend/src/main/resources/roadmap/ai-engineer.json`.
- Les images vont dans `backend/src/main/resources/courses/assets/` et sont référencées par un chemin relatif (`assets/schema.svg`).
- Le contenu est chargé dans MongoDB à chaque démarrage du backend (collection `course_contents`) : modifier un fichier puis redémarrer suffit.

## Examens : choix unique, vrai/faux et réponses courtes

Chaque cours a un examen `backend/src/main/resources/exams/<courseId>.json` : une banque d'au moins 15 questions (`ExamDefinition.MIN_BANK_SIZE` ; 5 sont tirées à chaque passage), dont au moins une à choix unique, une vrai/faux et une à réponse courte (vérifié par `ExamQualityTest` ; banques livrées : 9 + 3 + 3). Une question sans `type` est à choix unique (`options`, `correctOptionId`, `explanation`). Chaque question indique aussi `section` : le numéro (à partir de 1, dans l'ordre des titres `## ` du cours) de la section qui enseigne la notion évaluée ; après la correction, une question ratée renvoie vers cette section (**Review this in the lesson: …**). `ExamQualityTest` exige une section existante pour chaque question livrée, et vérifie qu'elle est pertinente (`everyQuestionSharesItsKeyTermsWithItsLinkedSection`) : les termes de la question (énoncé, bonne réponse, explication ; mots d'au moins 4 lettres hors mots-outils, ramenés à une racine grossière) doivent figurer dans la section liée (titre, texte, points clés), au moins une fois et au moins pour le tiers de ceux de la section la plus proche. Un second test prouve que ce contrôle détecte, pour chaque cours, un décalage des numéros de section : **si vous déplacez, insérez, supprimez ou renumérotez des sections d'un cours, revoyez le champ `section` de son examen** (le test échoue sinon en indiquant, pour chaque question, le nombre de termes partagés avec chaque section). Ce contrôle lexical ne juge pas le sens : choisissez la section où la notion est expliquée, pas seulement citée ; la fiche de relecture affiche la section liée avec une case à cocher que l'expert humain doit confirmer. Une question à réponse courte s'écrit ainsi :

```json
{
  "id": "continue",
  "type": "SHORT_ANSWER",
  "prompt": "Which Python keyword skips the rest of the current loop iteration and jumps to the next one?",
  "acceptedAnswers": ["continue"],
  "explanation": "`continue` jumps to the next iteration, whereas `break` leaves the loop.",
  "section": 3
}
```

Une question vrai/faux est une **affirmation** (terminée par un point, jamais par « ? ») sans `options` (le modèle ajoute `True` et `False`) :

```json
{
  "id": "tf-curly-braces",
  "type": "TRUE_FALSE",
  "prompt": "Python decides which lines belong to an `if` block by looking for curly braces.",
  "correctOptionId": "false",
  "explanation": "Python uses indentation: the lines indented under the `if` line form its block.",
  "section": 3
}
```

Règles vrai/faux : affirmation sans ambiguïté ni piège de formulation, qui ne donne pas la réponse d'une autre question de la banque (elles peuvent être tirées ensemble) ; dans chaque examen, au moins une affirmation vraie et une fausse si la banque en a deux ou plus (contrôlé par `ExamQualityTest`) ; l'explication dit pourquoi, surtout pour une affirmation fausse.

Règles réponse courte : la réponse attendue tient en 1 à 3 mots et est enseignée par le cours ; l'énoncé n'admet qu'une réponse et ne la contient pas (contrôlé) ; la première réponse acceptée est celle montrée après la correction ; les variantes réelles (abréviation, forme longue, pluriel) sont listées, au plus 40 caractères chacune. Inutile de lister les variantes de casse, d'accents (« réseau » = « reseau »), de guillemets, d'accents graves, de point final, de `()` final ou de trait d'union entre lettres : la comparaison les ignore (`ExamDefinition.normalizeAnswer`). Les réponses acceptées ne sont pas contrôlées par LanguageTool (ce sont des termes) ; l'énoncé et l'explication le sont.

## Questions de rappel de fin de section

Après chaque section, l'application pose un mini-quiz de 2 à 3 questions de rappel (encadré **Quick quiz**, hors score d'examen ; au plus 3 par visite, les autres tournent d'une visite à l'autre). Ces questions forment une banque SÉPARÉE de l'examen : `backend/src/main/resources/recall/<courseId>.json`, jamais tirées à l'examen (l'apprenant ne voit donc avant l'examen aucune de ses questions). Format : celui d'une question d'examen, avec `section` obligatoire :

```json
{
  "courseId": "python-basics",
  "questions": [
    { "id": "s1-ecosystem", "section": 1, "prompt": "What makes Python the usual choice for AI work?",
      "options": [{ "id": "a", "label": "..." }, { "id": "b", "label": "..." }, { "id": "c", "label": "..." }, { "id": "d", "label": "..." }],
      "correctOptionId": "c", "explanation": "..." },
    { "id": "s1-speed", "section": 1, "type": "TRUE_FALSE", "prompt": "Python is chosen for AI because it is the fastest language.",
      "correctOptionId": "false", "explanation": "..." }
  ]
}
```

Règles : chaque section a au moins une question à choix ET une affirmation vrai/faux (banques livrées : exactement 2 par section), auxquelles on répond avec la seule section qui vient d'être lue ; identifiants en minuscules, chiffres et tirets (préfixe conseillé `s<section>-`), uniques ; aucun énoncé identique à une question de l'examen du cours ni PARAPHRASE d'une question d'examen (refusés au démarrage et par l'administration en ligne, `exam/PromptSimilarity` : mêmes termes dans un autre ordre (70 % de termes communs), ou termes proches (30 %) avec la même réponse attendue ; contrôle lexical : reformuler avec d'autres mots ET une autre réponse attendue n'est pas vu, à surveiller en relecture) ; options plausibles, de longueur comparable, sans option positionnelle (l'ordre est mélangé à chaque affichage) ; anglais britannique (mêmes contrôles `EnglishText` et `content-check` que les examens). Chaque question devient aussi une flashcard (`<courseId>:recall-<id>`), programmée par la réponse de rappel. Contrôles : `SectionRecallCoverageTest`, `RecallBankTest`, démarrage. La banque fait partie de la version relue du cours (registre : `recallSha256`, `recallQuestionsReviewed` ; fiche de relecture : partie « End-of-section recall questions », trois cases par question) : toute modification impose `course-review.py record`. Chaque question de rappel est aussi confirmable UNE PAR UNE par l'expert (`sheet --items`, écran Admin). Les administrateurs peuvent modifier la banque EN LIGNE (écran **Learning content**, partie « End-of-section recall questions ») : la version modifiée est servie aussitôt et fait foi ensuite (les fichiers livrés ne la remplacent plus) ; elle n'est pas couverte par le registre de relecture : pour l'intégrer à la version relue, recopier la liste affichée (déjà au format du fichier) dans `recall/<courseId>.json`, puis `record` ; au démarrage suivant, la banque redevient « version du fichier ».

## Flashcards rédigées (facultatives)

Chaque question d'examen devient automatiquement une flashcard (recto = énoncé, verso = bonne réponse). Pour ajouter des cartes qui ne sont pas des questions d'examen (définition, formule, piège fréquent), créez `backend/src/main/resources/flashcards/<courseId>.json` :

```json
{
  "courseId": "python-basics",
  "cards": [
    { "id": "slicing", "front": "What does `values[1:3]` return for a list?",
      "back": "A new list with the items at index 1 and 2",
      "explanation": "The stop index of a slice is excluded." }
  ]
}
```

Règles (contrôlées au démarrage, sinon refus de démarrer) : `courseId` = nom du fichier et cours existant (qui a un examen) ; `id` en minuscules, chiffres et tirets, unique dans le fichier ; recto et verso non vides (500 caractères au plus), rectos distincts ; `explanation` facultative. L'identifiant de la carte (`<courseId>:card-<id>`) est indépendant des questions de l'examen : le garder stable conserve la progression des apprenants. Une carte supprimée (ou une question d'examen retirée) est d'abord retirée des paquets, puis effacée avec ses états de révision après 30 jours (`FLASHCARDS_RETIRED_RETENTION`). Les textes sont en anglais britannique et passent les mêmes contrôles que les cours (`content-check`, `EnglishText`).

Les flashcards rédigées font partie de la version relue du cours : ajouter, modifier ou retirer une carte rend la relecture du cours périmée (`flashcardsSha256` et `flashcardsReviewed` du registre, voir « Registre de relecture ») ; inscrivez-la de nouveau avec `scripts/course-review.py record`. Cartes livrées aujourd'hui : 4 cartes pour chacun des cours `math-linear-algebra`, `ml-model-evaluation` et `llm-embeddings-rag` (relecture assistée par IA, en attente de l'expert humain).

Renommer une question d'examen : la flashcard tirée de la question garde l'historique de révision des apprenants si son recto (énoncé) ne change pas (renommage détecté automatiquement). Si l'énoncé change aussi, déclarez l'ancien identifiant dans la question : `"formerIds": ["ancien-id"]` (jamais l'identifiant d'une autre question de l'examen, contrôlé au démarrage). Sans cela, la carte renommée repart de zéro pour chaque apprenant : `scripts/course-review.py record` refuse donc d'inscrire un examen dont une question relue a disparu sans déclaration (ajoutez `formerIds`, ou `--retire <ids>` pour une question vraiment supprimée, inscrite dans `retiredQuestionIds`), `check` le signale, et le serveur écrit une ERREUR dans son journal s'il détecte un tel renommage. `formerIds` conserve aussi l'historique d'examen : une question ratée à la dernière tentative reste reposée en priorité sous son nouvel identifiant.

## Règles de forme

- Langue : **anglais uniquement**, y compris les commentaires et identifiants des exemples de code.
- Le fichier commence par un titre `# Titre du cours` (ignoré à l'affichage), puis le **résumé de la leçon** (obligatoire), suivi de sections ouvertes par `## Titre de section`.
- Résumé de la leçon : un bloc `### Lesson summary` placé AVANT la première section, suivi uniquement d'une liste (`- ` ou `1.`) de 3 à 5 points distincts (une ligne indentée prolonge le point précédent). Ce sont les idées essentielles du cours ENTIER (pas une copie des points clés d'une section) ; ils sont affichés à la fin du cours avant l'accès à l'examen, en tête de la page récapitulative et dans la fiche du module (bouton **Summary** de la roadmap).

```markdown
# Python Basics

### Lesson summary

- Python is the glue of AI engineering: readable code on top of fast native libraries.
- Variables are names attached to values; the type belongs to the value.
- Functions package reusable logic with parameters and a `return` value.

## Why Python for AI engineering
```
- Chaque section se lit en 5 minutes au plus : 800 mots maximum (code compris). Une section vide est refusée.
- Mise en forme autorisée : listes, tableaux, gras, blocs de code (tous les langages de highlight.js sont colorés, avec leurs alias : voir `02-installation.md`), formules LaTeX (`$...$`, `$$...$$` ; un prix s'écrit « $5 » ou `\$5`, pas « $5$ »), images. Pas de HTML (il est échappé).
- Ancrage rapide : termes clés en gras, exemples courts, et **chaque section se termine par un bloc `### Key takeaways`** : une liste (`- ` ou `1.`) de 3 à 5 points, un point par ligne (une ligne indentée prolonge le point précédent), rien d'autre après jusqu'à la section suivante. Chaque point doit se comprendre seul (il est aussi affiché sur la page récapitulative du cours) et ne reprendre que ce que la section enseigne. Le bloc est retiré du Markdown de la section et affiché dans un encadré dédié ; il compte dans les 800 mots. Pas de section `## Key takeaways` de fin de cours : les questions d'auto-évaluation vont dans un sous-titre `### Self-check` de la dernière section, avant son bloc de points clés.

```markdown
## Variables and types

...texte de la section...

### Key takeaways

- A variable is a name attached to a value, created with `=`.
- Python is dynamically typed: the type belongs to the value.
- Convert explicitly with `int()`, `float()` and `str()`.
```
- Durée de pratique : chaque exemple de code (hors blocs `text`, `txt`, `plaintext`, `output` ou sans langage) compte 1 minute + 1 minute par tranche de 5 lignes non vides, plafonné à 15 minutes, multiplié par sa difficulté. Sans annotation, la difficulté est **déduite du code** (`CourseMarkdown.inferDifficulty`, commentaires ignorés) : un point par critère présent (structure de contrôle `if`/`for`/`while`/`try`/`with`… ; définition de fonction ou de classe, `lambda` ; imbrication d'au moins 2 niveaux ; décorateur, `yield`, `async`/`await` ou compréhension ; au moins 6 structures et définitions) ; s'y ajoutent les **notions** difficiles même en une ligne : algèbre linéaire (`@`, `einsum`, `.T`, `[:, None]`), différentiation automatique (`.backward()`, `no_grad`, `requires_grad`), probabilités (`softmax`, `logsumexp`, `cross_entropy`), programmation fonctionnelle (`reduce`, `functools`, `partial`) ou récursion : une famille = 1 point, deux familles ou plus = 3 points. Total : 0 point = `easy` (x0,5, code linéaire), 1-2 = `normal` (x1), 3 et plus = `hard` (x2). Exemple : `weights = softmax(q @ k.T)` est `hard`. La déduction reste une heuristique (liste de notions faite à la main) : ses raisons sont publiées pour chaque exemple dans le rapport versionné `backend/src/test/resources/practice-difficulty.json` (régénéré par les tests du backend comme le rapport de tri, échec en CI s'il est périmé) et la fiche de relecture de chaque cours demande à l'expert de confirmer chaque difficulté DÉDUITE (partie « Code examples: practice difficulty ») ; si elle se trompe, imposez la difficulté dans la ligne d'ouverture du bloc : ```` ```python difficulty=hard ````, `difficulty=normal` ou `difficulty=easy` ; ou fixez la durée vous-même : `practice=20` (minutes, 0 à 120 ; `practice=0` = exemple à lire seulement). Le langage reste le premier mot (coloration inchangée) ; une valeur invalide est refusée au chargement.

## Traductions françaises (facultatives)

Le contenu de référence est l'anglais. Une variante française se dépose sous `backend/src/main/resources/i18n/fr/` (ou le dossier `CONTENT_TRANSLATIONS_DIR`), un fichier par élément, au MÊME format et sous le MÊME nom que le fichier anglais :

- `roadmap/<roadmapId>.json` : `{id, title, description, steps: [{id, title, description, courses: [{id, title, summary}]}]}` (seuls les textes sont lus ; les identifiants doivent exister en anglais, un élément absent reste en anglais) ;
- `courses/<courseId>.md` : le cours entier traduit, avec les MÊMES titres de blocs `### Lesson summary` et `### Key takeaways` (reconnus par le découpage), le même nombre de sections, de points clés par section et de points du résumé, et les MÊMES blocs de code ;
- `exams/<courseId>.json`, `recall/<courseId>.json` : toutes les questions, mêmes identifiants, mêmes types, mêmes identifiants de choix et même `correctOptionId` ; textes traduits (`prompt`, `options[].label`, `explanation`), `acceptedAnswers` non vide pour une réponse courte (réponses françaises acceptées en plus des anglaises, inutile de lister les variantes sans accents : la comparaison ignore casse et accents) ; un texte omis reste en anglais ; un bloc de code d'un énoncé ou d'une explication est STRICTEMENT identique à l'anglais (sinon démarrage refusé) ;
- `flashcards/<courseId>.json` : mêmes identifiants de cartes ;
- `placement/<roadmapId>.json` : mêmes questions, choix et bonnes réponses, mêmes thèmes et niveaux.

Au démarrage, une traduction incohérente avec l'anglais arrête le démarrage avec l'identifiant fautif ; un texte manquant est seulement signalé au journal (et, pour un cours, dans **Admin > Learning content**). Un cours publié en ligne est contrôlé de même à la publication. Ajouter une traduction à un examen en change la version (empreinte) : les questions sont réimportées comme pour toute correction du fichier.

Règles de rédaction d'une leçon française (`courses/<courseId>.md`) :

- le code des blocs (commentaires compris) reste STRICTEMENT identique à l'anglais : seul le texte autour est traduit, et le bouton Copier copie le même texte dans les deux langues ;
- chaque terme technique de l'IA est suivi du terme anglais entre parenthèses à sa PREMIÈRE occurrence dans le corps de la leçon, et seulement là : « un réseau de neurones (neural network) … les réseaux de neurones ». Les termes contrôlés sont, d'une part, ceux du glossaire `backend/src/main/resources/i18n/glossary-fr.txt` (une ligne `forme française|autre forme = terme anglais|autre forme`, pluriel régulier en s/x accepté), vérifiés dans TOUTES les leçons, et, d'autre part, AUTOMATIQUEMENT, chaque terme que vous annotez en gras `**terme français (english term)**` dans une leçon, si le terme anglais figure dans la leçon anglaise : la règle s'applique alors à ce terme dans cette leçon (annotation à la première occurrence, et seulement là). La forme `**terme français** (english term)` est acceptée aussi. Une annotation SANS gras (`terme (english term)`) d'un terme absent du glossaire est REFUSÉE : mettez le terme en gras (ou ajoutez-le au glossaire), sinon l'étendue du terme français est inconnue et la règle ne pourrait pas s'y appliquer (formules « (x - h) », sigles et parenthèses précédées de code ne sont pas des annotations). Un terme annoté en gras dans AU MOINS DEUX leçons est un terme du domaine : il est vérifié dans toute leçon dont la version anglaise emploie le terme anglais (si une leçon annote le même terme anglais avec une autre forme française, la sienne l'emporte). Si une leçon emploie ce terme anglais dans un AUTRE sens (« weights » au sens d'haltères), le contrôle le DÉTECTE le plus souvent tout seul : il compare les mots qui entourent le terme dans la leçon anglaise (12 mots de part et d'autre, mots-outils retirés) à ceux des leçons qui l'annotent ; si ces contextes n'ont presque rien en commun (similarité inférieure à 0,03, avec au moins 8 mots de contexte de chaque côté) et que la leçon française ne cite pas elle-même le terme anglais entre parenthèses, le terme est PRÉSUMÉ employé dans un autre sens. Cette présomption ne décide jamais seule : tant que le glossaire ne porte pas la décision écrite, le test échoue et le message propose les deux lignes possibles, `!<id du cours>: forme française = forme anglaise` (autre sens : terme non imposé à cette leçon) ou `=<id du cours>: forme française = forme anglaise` (même sens confirmé : le terme est imposé malgré l'heuristique) ; une confirmation `=` qui ne confirme aucun terme partagé de la leçon est refusée, et une ligne `=` sans identifiant de cours rend le glossaire invalide. Décisions livrées : « sampling parameters » (réglages de génération, `llm-how-llms-work`) et « feature scaling » (`ml-regression-classification`, `ml-unsupervised`) sont exclus. Quand la détection présume à tort le même sens, le message d'erreur (qui indique la similarité mesurée) nomme les leçons qui l'annotent et donne la ligne à ajouter au glossaire, `!<id du cours>: forme française = forme anglaise` : le terme partagé n'est alors plus imposé à CETTE leçon seulement (les autres leçons et la récolte ne changent pas) ; une telle exclusion qui ne retire plus rien (leçon inconnue, terme plus partagé, forme française différente) est refusée et doit être supprimée. Dans les deux cas, vous n'avez plus à recopier la ligne : le test écrit la liste des décisions en attente dans `backend/target/shared-term-decisions.json`, `python3 scripts/term-senses.py list` les affiche (leçon, terme, présomption, similarité, lignes possibles) et `python3 scripts/term-senses.py decide <id du cours> "<terme anglais>" other|same --reason "<pourquoi>"` écrit la ligne choisie dans le glossaire, précédée d'un commentaire portant la raison (`same` n'existe que pour un autre sens présumé : pour un même sens présumé, annotez la leçon française) ; le rapport doit être celui des fichiers actuels (sinon relancer `mvn -pl backend -am test -Dtest=TechnicalTermsTest -Dsurefire.failIfNoSpecifiedTests=false`), puis relancez le test et inscrivez la relecture du glossaire (`translation-review.py record glossary:definitions …`) : chaque décision de sens y est une case à confirmer par l'expert. Il n'est donc plus nécessaire de compléter le glossaire à chaque leçon ; on n'y ajoute que les termes communs à toutes les leçons. Une annotation de moins de 4 lettres sans espace (sigle : « (CT) ») n'est pas récoltée ; une occurrence comprise dans un terme plus long (« composantes principales » dans « analyse en composantes principales ») ne compte pas ; une ligne `!forme française = forme anglaise` du glossaire exclut une annotation de la récolte quand le mot apparaît plus tôt dans un autre sens (« statistiques » la discipline, avant « statistique (statistic) »). Le contrôle (`TechnicalTermsTest`) ignore les titres, le code, le code en ligne et le résumé de leçon du préambule ; une parenthèse peut passer à la ligne ;
- un terme identique dans les deux langues (module, instance, script) n'a pas besoin de parenthèse.

Variantes livrées : TOUT le contenu (roadmap et questionnaire de positionnement `ai-engineer`, les 25 leçons avec leurs examens et questions de rappel, les cartes rédigées). Toute modification d'un fichier anglais doit être reportée dans sa variante française (même structure, mêmes blocs de code), sinon le démarrage est refusé ; chaque traduction est tracée par le registre de relecture des traductions (voir ci-dessous).

### Registre de relecture des traductions

Le registre des cours (`course-reviews.json`) ne suit que les fichiers anglais. Les traductions ont le leur : `backend/src/main/resources/translation-reviews.json`, tenu par `scripts/translation-review.py`. Une UNITÉ = `course:<id>` (leçon, examen, rappel et cartes rédigées en français), `roadmap:<id>`, `placement:<id>` ou `glossary:definitions` (les 61 définitions anglaises ET françaises de `glossary/definitions.json` + les équivalences de `i18n/glossary-fr.txt` : ajouter ou modifier une définition ou une équivalence exige donc `record glossary:definitions`) ; son empreinte couvre les fichiers français ET leurs sources anglaises : modifier l'un ou l'autre rend l'unité « à relire ».

- `python3 scripts/translation-review.py status` : état de chaque unité et nombre d'éléments à confirmer ;
- `python3 scripts/translation-review.py record <unité>… --kind ai-assisted|human --reviewer NOM --notes TEXTE` (`all` = toutes) : inscrit la relecture de la version actuelle (cinq points : français, sens, termes techniques, réponses acceptées, code inchangé) ;
- `python3 scripts/translation-review.py sheet [<unité>…] [--pending]` : fiche de l'expert (`review-sheets/translations/`, ignoré par git) avec une case par point, par terme technique annoté « français (english) » et par liste de réponses acceptées des questions à réponse courte (français à côté de l'anglais) ; pour le glossaire, quatre points (français, sens, équivalents français, anglais britannique) et une case `{definition:<id>}` par définition (terme anglais = terme français, définitions anglaise et française) ; `record --kind human --sheet FICHE` exige la fiche de la version actuelle entièrement cochée (confirmations inscrites dans `humanConfirmations`) ;
- `python3 scripts/translation-review.py check [--require-human]` : appelé par `devpilot-verify.sh` et la CI ; `--require-human` en diffusion publique (`LEARNAI_RELEASE=1`, aussi `TranslationReviewRegisterTest`).

Aujourd'hui, les 27 unités sont inscrites en relecture `ai-assisted` : la relecture par un expert humain reste à faire.

Glossaire : le terme anglais reste la RÉFÉRENCE (c'est lui qui est cité entre parenthèses) ; seule la forme française est saisie. Il couvre les termes de l'IA, des mathématiques et du MLOps des leçons (apprentissage automatique, surapprentissage, fonction de perte, produit scalaire, validation… ; voir le fichier). Pièges relevés à la traduction : un mot courant du glossaire (« modèle », « méthode », « classe », « objet », « époque »…) compte dès sa première apparition, même dans un autre sens (« classe » verbe) : reformulez ou annotez ; pour le SURLIGNAGE dans les cours, un terme employé dans un autre sens dans une leçon s'exclut de cette leçon dans `backend/src/main/resources/glossary/highlight-exclusions.txt` (ligne `<id du cours> | fr|en|all | <terme anglais> | <raison>` ; terme inconnu = démarrage refusé ; exclusion qui ne retire rien = refusée par `HighlightExclusionsTest`) ; un terme précédé d'un trait d'union (« encodeur-décodeur ») n'est pas reconnu.

## Définitions du glossaire

Les définitions anglaises de `glossary/definitions.json` (et celles saisies en ligne) s'affichent dans l'infobulle des cours : elles restent en anglais simple, niveau B1, contrôlé par `PlainEnglish` (`PlainEnglishTest` pour les fichiers livrés) :

- une ou deux phrases, 25 mots au plus par phrase, 30 mots en tout ;
- deux mots longs (4 syllabes ou plus) au plus, sans compter les termes du glossaire ni les mots B1 courants (`PlainEnglish.COMMON_LONG_WORDS`) ;
- aucun mot soutenu (« thereby », « whereby », « furthermore »…), aucune abréviation « i.e. », « e.g. », « etc. », ni code ni formule.

Le contrôle est approché : en cas de doute, préférer le mot courant (« use » plutôt que « utilise »). Toute modification d'une définition exige `python3 scripts/translation-review.py record glossary:definitions`.

## Contrôles automatiques

Exécutés par `mvn verify` (donc par `devpilot-verify.sh` et la CI) :

| Contrôle | Test |
|---|---|
| Chaque cours de la roadmap a un fichier, et chaque fichier correspond à un cours | `CourseContentIntegrationTest.everyCourseOfTheRoadmapHasWrittenContent` |
| Au moins 3 sections par cours, aucune section vide ni de plus de 800 mots | `CourseContentIntegrationTest`, `CourseMarkdown` (au démarrage) |
| Chaque cours commence par un bloc `### Lesson summary` de 3 à 5 points distincts, avant la première section, sans rien d'autre qu'une liste | `CourseMarkdown.lessonSummary` (au démarrage et à l'enregistrement en ligne), `CourseMarkdownTest`, `CourseContentIntegrationTest` |
| Chaque section se termine par un bloc `### Key takeaways` de 3 à 5 points, sans rien après ; pas de section « Key takeaways » | `CourseMarkdown` (au démarrage : un cours invalide empêche le démarrage), `CourseMarkdownTest`, `CourseContentIntegrationTest` |
| Langue de la prose (hors code, formules et liens) des cours, des examens et de la roadmap : aucune lettre accentuée, aucun mot-outil français, espagnol, italien, portugais ou allemand, au moins 15 % de mots-outils anglais | `EnglishText` |
| Fautes d'anglais fréquentes : faute d'orthographe connue (« recieve », « seperate »…), mot répété (« the the »), article incohérent (« a example », « an model » ; les sigles comme « an LLM » sont ignorés), mélange d'orthographes britannique et américaine dans un même texte (« normalise » et « normalize », « colour » et « color ») | `EnglishText` |
| Chaque cours et son examen ont été relus dans leur version actuelle, chaque question de l'examen figurant dans le registre | `CourseReviewRegisterTest` (registre ci-dessous) |
| Examens : une banque d'au moins 15 questions par cours (5 sont tirées à chaque passage : trois passages successifs peuvent n'avoir aucune question commune) | `ExamQualityTest.everyExamIsABankLargerThanOneAttempt` |
| Examens : la section liée à chaque question existe et partage les termes de la question (au moins le tiers de la section la plus proche) ; elle est aussi proche par le SENS (analyse sémantique latente sur tous les cours : au moins la moitié de la proximité de la section la plus proche ; une section qui cite la notion en passant sans l'enseigner est écartée) ; un décalage des numéros de section de n'importe quel cours est détecté par les deux contrôles. Ces deux contrôles sont des APPROXIMATIONS (fréquences de mots dans un petit corpus de sections, pas une compréhension du texte) : un lien confirmé par un expert humain pour son contenu actuel n'est jamais refusé par eux (`aLinkConfirmedByAnExpertIsNeverOverruledByTheHeuristics`) ; ils servent aussi à classer les liens à relire (rapport versionné `backend/src/test/resources/section-link-triage.json`, identique au contenu actuel : `theShippedTriageReportMatchesTheCurrentContent`) | `ExamQualityTest`, `SectionRelevanceTest`, `SectionSemanticsTest` |
| Examens : la bonne réponse n'est pas la plus longue option dans plus de 25 % des questions (ni dans plus de la moitié d'un examen) ; aucune option ne dépend de sa position (« all of the above », « option b »…), car l'ordre est mélangé à l'affichage ; intitulés de questions distincts et sans paraphrase entre eux (`PromptSimilarity`, mêmes seuils que pour la banque de rappel), explication différente de la question ; options d'une question distinctes (aussi au démarrage) | `ExamQualityTest`, `ExamDefinition.validate` |
| Tout langage de bloc de code employé par un cours est coloré dans l'interface | `frontend/tests/markdown.test.js` |
| Tout bloc de code est copiable en un clic (bouton **Copy**), qu'il soit délimité (```` ``` ````, coloré) ou indenté de 4 espaces (sans coloration : préférez les blocs délimités, seuls à porter un langage) | `frontend/tests/codeCopy.test.js`, `frontend/tests/CodeBlock.test.js`, mise en page (bouton en haut à droite, hors du code, même avec une ligne longue) `frontend/tests-browser/CodeBlockLayout.browser.test.js`, et dans un vrai navigateur `e2e/tests/dashboard.spec.mjs` |
| Grammaire (accords, confusions de mots, articles, temps), style, ponctuation et orthographe (dictionnaire anglais britannique) de la prose des cours et de chaque énoncé, option et explication des examens, par LanguageTool, complété par les règles d'accord sujet-verbe du projet (`AgreementCheck`, règles `LEARNAI_*` : « The results was », « Each model have », « They has », sujets coordonnés « The encoder and the decoder is », à travers une incise « The weights, after training, is ») | `content-check` : `CourseGrammarTest` (`mvn -pl content-check -am verify` depuis la racine) |
| Syntaxe de chaque exemple de code (Python, shell, JSON) ; un contre-exemple volontairement faux se déclare `invalid` dans la ligne d'ouverture (```` ```python invalid ````). Résultat d'un exemple Python suivi directement d'un bloc ```` ```output ```` : il est exécuté et doit afficher exactement ce bloc (module tiers absent = non exécutable ici ; `norun` = sortie aléatoire, pas d'exécution). Tout AUTRE exemple Python est aussi exécuté et doit se terminer sans exception, au besoin à la suite des blocs Python précédents du cours (comme un notebook) ; un extrait qui dépend de code non montré (`model.predict(x)` sans `model`) se déclare ```` ```python fragment ```` (annotation refusée si l'extrait s'exécute) | `python3 scripts/check-code-blocks.py` (devpilot-verify, CI) |

Ces contrôles détectent un passage rédigé dans une autre langue, des fautes de grammaire, d'orthographe ou de style, ou un cours non relu ; ils ne remplacent pas la relecture : les règles d'accord voient le sujet suivi du verbe, éventuellement séparé par des adverbes, un complément en « of » ou une incise (entre parenthèses, ou entre virgules ouverte par une préposition, un adverbe ou « which/who »), et deux sujets reliés par « and », mais pas une relative sans virgules (« The model that we trained are ») ni des sujets reliés par « or » ; seul le résultat des exemples suivis d'un bloc `output` est comparé, les autres exemples Python sont seulement exécutés sans erreur, et ceux qui exigent un module absent de la machine (numpy, torch, sklearn…) ne sont pas exécutés ; aucun contrôle automatique ne juge l'exactitude d'une explication ni la qualité pédagogique : c'est le rôle de la relecture humaine.

Montrer la sortie d'un exemple : placez juste après le bloc Python (lignes vides seulement entre les deux) un bloc ```` ```output ```` contenant exactement ce qu'il affiche ; il est rendu comme du texte brut et ne compte pas dans la durée de pratique. Pour un exemple qui dépend de numpy ou torch, la vérification se fait sur une machine où ces modules sont installés.

### Alerte de grammaire ou d'orthographe

`CourseGrammarTest` liste chaque alerte (cours, origine : `course` ou `exam <question>/<prompt|option|explanation>`, règle, texte visé, message, contexte). Corrigez le texte en priorité. Sinon :

- terme technique ou nom propre inconnu du dictionnaire (bibliothèque, algorithme) : ajoutez-le à `content-check/src/test/resources/vocabulary.txt` (vaut pour tous les cours) ;
- faux positif de grammaire ou de style : ajoutez une ligne `courseId | RULE_ID | texte visé | raison` à `content-check/src/test/resources/grammar-exceptions.txt` (vaut pour ce cours et son examen ; la raison est obligatoire).

Une entrée qui ne sert plus fait échouer le test : supprimez-la. Les règles désactivées pour tout le projet sont listées, avec leur raison, dans `GrammarCheck.DISABLED_RULES`.

### Mot signalé à tort

Si un cours emploie légitimement un mot signalé (nom propre, citation, terme technique qui ressemble à un mot étranger ou à une faute connue), ne modifiez pas les listes du contrôle, qui valent pour tous les cours : déclarez une exception pour ce cours seulement dans `backend/src/test/resources/english-exceptions.properties` :

```properties
ml-fundamentals=cours
```

Le mot est alors ignoré pour ce cours et son examen. Une exception qui ne sert plus (mot absent du cours) fait échouer `CourseContentIntegrationTest.everyEnglishExceptionIsStillUsed` : supprimez-la. Les locutions latines usuelles en anglais (« et al. », « vice versa », « per se », « a priori », « de facto », « ad hoc ») sont acceptées sans exception.

### Cours écrits dans l'administration

Un cours créé ou modifié dans l'écran **Learning content** n'est pas dans les fichiers livrés : `content-check` et le registre de relecture ne le voient pas. Le contrôle léger `EnglishText` (mêmes règles et mêmes exceptions `english-exceptions.properties` que pour les fichiers) s'applique en ligne : titre et résumé, contenu, examen et flashcards écrites en ligne ; les problèmes sont listés dans l'éditeur et l'aperçu, bloquent la publication, et un cours publié refuse un texte qui ne passe pas (400). Grammaire et style (LanguageTool) : dans l'éditeur, **Download for the language check** télécharge `<courseId>.export.json`, puis, depuis la racine du dépôt :

```bash
python3 scripts/online-content-check.py vector-db.export.json
```

Le script écrit le cours et son examen au format des fichiers livrés dans un dossier temporaire (`--out` pour le garder, `--write-only` pour ne pas lancer Maven) et lance le test `OnlineContentGrammarTest` de `content-check` sur ce dossier (LanguageTool, vocabulaire technique commun ; pas d'exception par cours). Corrigez le cours en ligne jusqu'à ce qu'il ne signale plus rien, puis enregistrez la relecture dans l'éditeur (six points, dont `english`).

## Relecture éditoriale

Avant d'intégrer un cours nouveau ou modifié (fichier `.md` ou examen `.json`), un relecteur vérifie :

1. L'anglais (`english`) : orthographe, grammaire, ton clair et homogène. Les cours actuels sont en **anglais britannique** (« behaviour », « normalise », « modelling », « artefact ») ; les identifiants de code et noms d'API gardent leur orthographe (`normalize`, `tokenizer`).
2. L'exactitude technique (`technical-accuracy`) : définitions, formules, code exécutable avec les bibliothèques citées (imports, signatures, résultats indiqués en commentaire) ; les exemples créent leurs données (par exemple `make_classification`) ou utilisent des variables d'un exemple précédent du même cours.
3. L'adéquation (`fit-with-summary`) au titre et au résumé du cours dans la roadmap.
4. Les éléments d'ancrage (`anchoring`) : termes clés en gras, encadré « Key takeaways » de 3 à 5 points exacts et autonomes à la fin de chaque section, questions d'auto-évaluation (`### Self-check`) dans la dernière section.
5. L'examen (`exam`), **question par question** : la bonne réponse est la seule correcte ; les autres options sont fausses mais plausibles (erreurs ou confusions réelles d'un apprenant, pas de réponse absurde ou humoristique qui se devine) et de longueur comparable à la bonne réponse ; aucune option ne dépend de sa position (questions et options sont mélangées à chaque passage) ; l'explication est exacte et cohérente avec le cours.
6. L'originalité (`originality`) : aucun contenu protégé copié depuis une autre source.

### Registre de relecture

Chaque relecture est inscrite dans `backend/src/main/resources/course-reviews.json`, une entrée par cours :

```json
{
  "courses": {
    "python-basics": {
      "courseSha256": "<empreinte du fichier .md>",
      "examSha256": "<empreinte du fichier d'examen>",
      "reviewedAt": "2026-12-02",
      "reviewer": "Nom du relecteur",
      "reviewerKind": "human",
      "checked": ["english", "technical-accuracy", "fit-with-summary", "anchoring", "exam", "originality"],
      "notes": "Corrections faites ou points restant à surveiller.",
      "examQuestionsReviewed": ["types", "range", "return", "why"]
    }
  }
}
```

`examQuestionsReviewed` liste les identifiants des questions relues une à une : il doit correspondre exactement aux questions de l'examen actuel. Si le cours a des flashcards rédigées, `flashcardsSha256` (empreinte du fichier `flashcards/<courseId>.json`) et `flashcardsReviewed` (identifiants des cartes relues une à une) doivent correspondre au fichier actuel ; un cours sans flashcards rédigées n'a pas ces champs. `reviewerKind` vaut `human` (relecture par un expert humain, qui est nommé dans `reviewer` sans mention d'IA) ou `ai-assisted` (relecture assistée par IA, à confirmer). `CourseReviewRegisterTest` échoue si un cours n'a pas d'entrée, si `reviewerKind` est absent ou inconnu, si l'un des six points manque, si une question de l'examen n'est pas listée, ou si le cours ou son examen a changé depuis sa relecture (empreinte SHA-256 différente, fins de ligne normalisées) : le message d'échec donne la nouvelle empreinte à recopier une fois la relecture faite. La relecture est aussi visible dans la demande de fusion (pull request) qui modifie le fichier : un relecteur autre que l'auteur l'approuve.

Inscrire une relecture : plutôt que d'éditer le JSON à la main, utilisez le script (il recalcule les empreintes et la liste des questions de la version actuelle) :

```bash
python3 scripts/course-review.py status
python3 scripts/course-review.py record ml-fundamentals --kind human --reviewer "Nom Prénom" --notes "Corrections faites, points vérifiés." --sheet review-sheets/ml-fundamentals.md [--append-notes]
python3 scripts/course-review.py check                 # registre à jour (CI, devpilot-verify.sh)
python3 scripts/course-review.py check --require-human # diffusion publique
python3 scripts/course-review.py sheet --pending       # fiches de relecture pour l'expert (review-sheets/)
python3 scripts/course-review.py sheet --items [--limit 30]  # une fiche des vrai/faux, liens, points clés, flashcards rédigées et questions de rappel à confirmer, liens douteux d'abord (review-sheets/items.md)
python3 scripts/course-review.py confirm --sheet review-sheets/items.md --reviewer "<nom>"  # inscrit les cases cochées
python3 scripts/course-review.py confirm --sheet expert-confirmations.md --reviewer "<nom>"  # fiche téléchargée depuis l'écran Admin
python3 scripts/course-review.py adopt --edits exam-edits.json   # reporte dans les fichiers les questions corrigées en base
python3 scripts/course-review.py adopt-recall --edits recall-edits.json  # reporte dans recall/ les banques de rappel modifiées en ligne
```

Fiche de relecture : `sheet [<courseId>...] [--out DOSSIER] [--pending]` écrit un fichier Markdown par cours (par défaut dans `review-sheets/`, ignoré par git ; `--pending` : seulement les cours sans relecture humaine à jour). Elle donne les empreintes de la version à relire, les six points à cocher, une case par point du résumé de la leçon (partie « Lesson summary »), puis **chaque question de l'examen** avec ses options (bonne réponse signalée), son explication et quatre cases (seule bonne réponse, distracteurs plausibles, pas d'option positionnelle, explication exacte) ; pour une affirmation vrai/faux, la réponse attendue et trois cases (affirmation sans ambiguïté, réponse juste, explication exacte) ; pour une réponse courte, les réponses acceptées et trois cases (une seule réponse possible et non donnée par l'énoncé, réponses acceptées correctes avec leurs variantes, explication exacte) ; une partie **Key takeaways** liste aussi CHAQUE point clé de chaque section avec sa case (exact, cohérent avec la section, utile seul), soit 425 points pour les 25 cours ; une partie **Authored flashcards** liste chaque flashcard rédigée (recto, verso, explication) avec sa case ; une partie **Code examples: practice difficulty** liste chaque exemple de code avec sa difficulté et, si elle est déduite, ses raisons et une case (difficulté juste, sinon annoter `difficulty=`) ; `record --kind human` est refusé si le rapport des difficultés ne couvre pas un exemple du cours (lancer les tests du backend puis régénérer la fiche) ; son en-tête indique combien d'affirmations vrai/faux, de liens question → section, de points clés et de flashcards rédigées sont à confirmer un par un ; la fiche se termine par la commande `record --kind human` à lancer une fois la relecture faite. C'est le document à remettre à l'expert humain : il coche chaque case en `- [x]` (il peut ajouter des commentaires).

Une relecture humaine ne s'inscrit qu'avec la fiche remplie : `record --kind human` exige `--sheet <fiche>` (un dossier de fiches `<courseId>.md` si plusieurs cours) et refuse une fiche d'une autre version du cours ou de l'examen (empreintes), une case non cochée ou une case retirée. Le registre garde alors, dans `humanConfirmations`, la liste des affirmations vrai/faux (`trueFalseStatements`), des liens question → section (`sectionLinks`), des points clés (`keyTakeaways`, identifiants `s<section>.<rang>`), des flashcards rédigées (`authoredFlashcards`) et des questions de rappel (`recallQuestions`) confirmés. `status` affiche le nombre de chacun encore en attente de confirmation humaine ; `check --require-human` et le test de diffusion publique (`CourseReviewRegisterTest`) exigent que tous ceux de la version actuelle soient confirmés ; une relecture assistée par IA n'en porte jamais. Les affirmations vrai/faux, les liens question → section, les points clés, les flashcards rédigées et les questions de rappel peuvent aussi être confirmés UN PAR UN, sans relire tout le cours : `sheet --items` écrit une seule fiche des éléments encore en attente (liens, puis vrai/faux, puis points clés, puis flashcards, puis questions de rappel ; chaque case porte l'empreinte de l'élément : énoncé, réponse et explication pour un vrai/faux ; énoncé, numéro et titre de la section pour un lien ; titre de la section et texte pour un point clé ; recto, verso et explication pour une flashcard ; section, type, énoncé, options, réponse et explication pour une question de rappel) ; l'expert coche ce qu'il a vérifié, même partiellement, puis `confirm --sheet … --reviewer "<nom>"` inscrit les cases cochées dans `itemConfirmations` (relecteur nommé sans mention d'IA, date, empreinte). L'expert peut aussi les confirmer sans dépôt ni ligne de commande, sur l'écran **Admin** de l'application (partie « Expert review ») : chaque élément en attente y est présenté avec ce qu'il faut vérifier, une case à cocher l'enregistre en base à son nom (avec l'empreinte de l'élément), et **Download my confirmations** produit la fiche cochée `expert-confirmations.md` à inscrire avec `confirm`. (L'écran Admin propose les vrai/faux, les liens et les questions de rappel SERVIES, y compris celles créées ou modifiées en ligne, signalées comme telles ; points clés et flashcards se confirment par la fiche.) Le code ne remplace pas ce jugement : 300 liens, 50 affirmations, 425 points clés, 12 flashcards et 192 questions de rappel attendent un expert. Une confirmation reste valable tant que l'élément ne change pas, même si le reste du cours est modifié et relu ; un élément modifié revient dans la fiche, et une fiche plus ancienne que l'élément est refusée.

Ordre de relecture des liens question → section : le rapport de tri (pour chaque lien : proximité de sens rapportée à la section la plus proche, part de termes communs, section la plus proche, empreinte) est VERSIONNÉ dans `backend/src/test/resources/section-link-triage.json` : `sheet --items` le lit sans aucun build (ainsi que `backend/target/section-link-triage.json`, écrit par les tests du backend, s'il existe ; option `--triage` pour un autre fichier ; une entrée dont l'empreinte n'est plus celle du lien est ignorée). Un lien que le rapport ne couvre pas (ajouté ou modifié depuis) n'est plus relégué en fin de fiche : le script l'ESTIME par la part de termes communs (même calcul que le test Java `SectionRelevance`) et le classe avec les autres, en le signalant (« rough estimate »). Ce rapport se tient à jour tout seul : toute exécution des tests du backend (`mvn -pl backend -am test`, `./devpilot-verify.sh`) le régénère s'il ne correspond plus au contenu (avertissement dans la sortie) ; il suffit de le committer avec la modification du cours ou de l'examen. En CI (variable `CI`), en diffusion (`LEARNAI_RELEASE=1`) ou avec `LEARNAI_TRIAGE_STRICT=1`, un rapport périmé (oublié au commit) fait échouer `ExamQualityTest.theShippedTriageReportMatchesTheCurrentContent` ; `course-review.py check` ne fait qu'avertir (échec avec `--strict-triage`, utilisé par la CI). Pour forcer l'écriture : `LEARNAI_UPDATE_TRIAGE=1`.

`sheet --items` : les liens les plus douteux viennent en premier, avec ces mesures et la section la plus proche quand elle diffère ; `--limit N` produit un lot des N éléments prioritaires, à confirmer petit à petit. Ces mesures ne font qu'ordonner le travail : l'expert tranche. Tant qu'un lien n'est pas confirmé, l'apprenant voit la mention « suggested automatically, not yet confirmed by an expert » à côté du lien de révision.

Questions corrigées en base : un administrateur télécharge l'export depuis l'écran **Admin** (ou l'exploitant exporte `/actuator/examedits`, voir `02-installation.md`) ; les conflits entre une correction faite en base et une nouvelle version du fichier relu y sont arbitrés champ par champ avant l'export puis lance `adopt --edits <export>` : chaque question corrigée remplace sa version dans le fichier d'examen si celui-ci contient encore la version de base de la correction (sinon refus global, à fusionner à la main), une question saisie en base est ajoutée à la fin ; chaque report est tracé dans l'entrée du cours (`databaseEdits` : question, empreinte, champs modifiés, date, vérifiés par `CourseReviewRegisterTest`) ; le fichier ayant changé, le cours doit être relu et inscrit à nouveau (`record`).

Banques de rappel modifiées en ligne : une banque modifiée sur l'écran **Learning content** n'est plus celle que couvre le registre. Sur l'écran **Admin** (partie « Expert review »), **Download the online recall edits** télécharge `recall-edits.json` (`GET /api/admin/recall/edits` : chaque banque modifiée en ligne dont la version n'est pas dans son fichier, au format des fichiers, avec la version du fichier dont la modification est partie) ; `adopt-recall --edits recall-edits.json` écrit cette version dans `recall/<courseId>.json` si le fichier contient encore la version de départ (fichier créé si le cours n'en avait pas ; sinon refus global, rien n'est écrit, à fusionner à la main ; banque vidée en ligne ou cours créé en ligne sans fichier de cours : refusés), trace le report dans l'entrée du cours (`recallDatabaseEdits` : empreinte en ligne, questions, date, vérifiés par `CourseReviewRegisterTest`) puis rappelle de relancer les tests du backend (règles des banques de rappel) et d'inscrire de nouveau la relecture (`record`). Une fois le fichier livré identique à la base, la banque suit de nouveau le fichier. Une question de rappel créée ou modifiée en ligne et confirmée sur l'écran Admin porte l'empreinte de sa version en ligne : `confirm --sheet` ne l'accepte qu'après `adopt-recall` (la fiche téléchargée le rappelle).

### Relecture humaine avant une diffusion publique

Une diffusion publique exige que **chaque** cours ait été relu par un expert humain dans sa version actuelle : `LEARNAI_RELEASE=1 ./devpilot-verify.sh` (ou `cd backend && mvn verify -Dlearnai.release=true`) échoue sinon, en listant les cours en attente. L'expert relit le cours et son examen selon les six points ci-dessus, puis inscrit sa relecture avec `record --kind human` (son nom, ses notes) ; toute modification ultérieure du cours ou de l'examen rend la relecture périmée et exige une nouvelle relecture.

Le registre (`backend/src/main/resources/course-reviews.json`) est livré avec l'application : au démarrage, le backend compare ses empreintes aux fichiers livrés. Tant qu'un cours n'est pas relu par un expert humain dans sa version actuelle, sa page l'indique à l'apprenant (relecture assistée par IA, ou version non relue). Pour un déploiement public, utilisez `scripts/deploy.sh --public` : il refuse de déployer (rien n'est démarré) tant que `course-review.py check --require-human` échoue, puis démarre le backend avec `CONTENT_REQUIRE_HUMAN_REVIEW=true`, qui refuse lui aussi de démarrer tant qu'un cours n'a pas de relecture humaine à jour (la liste des cours en attente est écrite dans le journal). Aujourd'hui, aucun des 25 cours n'est relu par un humain : la diffusion publique attend ce travail d'expert.

État actuel : les 25 cours et leurs examens ont été relus le 2 décembre 2026 (relecture assistée par IA, `reviewerKind: ai-assisted`, consignée dans le registre avec ses corrections : par exemple formule du PSI explicitée, données ajoutées aux exemples scikit-learn pour qu'ils s'exécutent, commande DVC corrigée, Leaky ReLU qui n'est pas « lisse », orthographe britannique homogénéisée, puis corrections signalées par LanguageTool). Aucune erreur n'a été trouvée dans les bonnes réponses des examens. Les 100 questions ont ensuite été relues une à une (même jour) : les distracteurs absurdes ou trop faciles à écarter ont été réécrits en erreurs plausibles, et la bonne réponse, qui était l'option la plus longue dans 69 questions sur 100, ne l'est plus que dans 1 (code de même forme). Chaque examen est ensuite devenu une banque de 8 questions (4 questions ajoutées par cours, soit 200 questions au total) : les 100 nouvelles questions ont été rédigées et relues une à une avec la même assistance IA, contrôlées par `ExamQualityTest`, `EnglishText` et LanguageTool, et inscrites au registre (`examQuestionsReviewed`). Le 3 décembre 2026, 2 questions à réponse courte ont été ajoutées à chaque examen (banques de 10, 50 nouvelles questions), puis 2 affirmations vrai/faux (une vraie, une fausse ; banques de 12, 50 nouvelles questions), relues une à une avec la même assistance IA, contrôlées de la même façon et inscrites au registre. Le 8 décembre 2026, chaque banque est passée à 15 questions (une à choix unique, une vrai/faux et une à réponse courte ajoutées par cours, 75 nouvelles questions), rédigées et relues de la même façon. Le même jour, chaque question a été rattachée à la section du cours qui enseigne sa notion (champ `section`) : rattachements proposés par similarité lexicale entre la question et les sections, les cas ambigus (environ 60 sur 300) vérifiés un à un dans le texte du cours, puis inscrits au registre. **Aucun cours ni aucune question n'a encore été relu par un expert humain** : en particulier les 75 affirmations vrai/faux, les 375 liens question → section, les 425 points clés, les 12 flashcards rédigées et les 192 questions de rappel de fin de section (banque séparée de l'examen, rédigée le 6 décembre 2026 avec l'assistance de l'IA) attendent sa confirmation (`python3 scripts/course-review.py status`). La diffusion publique reste bloquée tant que cette relecture n'est pas inscrite avec les fiches cochées ; `python3 scripts/course-review.py sheet --pending` prépare les fiches à lui remettre.
