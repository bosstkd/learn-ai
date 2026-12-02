# Rédaction et relecture des cours

Ce document décrit comment le contenu pédagogique est rédigé, contrôlé automatiquement et relu. Il s'adresse aux auteurs et relecteurs des cours.

## Où se trouvent les cours

- Un fichier Markdown par cours : `backend/src/main/resources/courses/<courseId>.md`, où `<courseId>` est l'identifiant du cours dans `backend/src/main/resources/roadmap/ai-engineer.json`.
- Les images vont dans `backend/src/main/resources/courses/assets/` et sont référencées par un chemin relatif (`assets/schema.svg`).
- Le contenu est chargé dans MongoDB à chaque démarrage du backend (collection `course_contents`) : modifier un fichier puis redémarrer suffit.

## Règles de forme

- Langue : **anglais uniquement**, y compris les commentaires et identifiants des exemples de code.
- Le fichier commence par un titre `# Titre du cours` (ignoré à l'affichage), suivi de sections ouvertes par `## Titre de section`.
- Chaque section se lit en 5 minutes au plus : 800 mots maximum (code compris). Une section vide est refusée.
- Mise en forme autorisée : listes, tableaux, gras, blocs de code (tous les langages de highlight.js sont colorés, avec leurs alias : voir `02-installation.md`), formules LaTeX (`$...$`, `$$...$$` ; un prix s'écrit « $5 » ou `\$5`, pas « $5$ »), images. Pas de HTML (il est échappé).
- Ancrage rapide : termes clés en gras, exemples courts, et une dernière section « Key takeaways » (points clés et quelques questions d'auto-évaluation).

## Contrôles automatiques

Exécutés par `mvn verify` (donc par `devpilot-verify.sh` et la CI) :

| Contrôle | Test |
|---|---|
| Chaque cours de la roadmap a un fichier, et chaque fichier correspond à un cours | `CourseContentIntegrationTest.everyCourseOfTheRoadmapHasWrittenContent` |
| Au moins 3 sections par cours, aucune section vide ni de plus de 800 mots | `CourseContentIntegrationTest`, `CourseMarkdown` (au démarrage) |
| Langue de la prose (hors code, formules et liens) des cours, des examens et de la roadmap : aucune lettre accentuée, aucun mot-outil français, espagnol, italien, portugais ou allemand, au moins 15 % de mots-outils anglais | `EnglishText` |
| Fautes d'anglais fréquentes : faute d'orthographe connue (« recieve », « seperate »…), mot répété (« the the »), article incohérent (« a example », « an model » ; les sigles comme « an LLM » sont ignorés), mélange d'orthographes britannique et américaine dans un même texte (« normalise » et « normalize », « colour » et « color ») | `EnglishText` |
| Chaque cours et son examen ont été relus dans leur version actuelle, chaque question de l'examen figurant dans le registre | `CourseReviewRegisterTest` (registre ci-dessous) |
| Examens : la bonne réponse n'est pas la plus longue option dans plus de 25 % des questions (ni dans plus de la moitié d'un examen) ; aucune option ne dépend de sa position (« all of the above », « option b »…), car l'ordre est mélangé à l'affichage ; intitulés de questions distincts, explication différente de la question ; options d'une question distinctes (aussi au démarrage) | `ExamQualityTest`, `ExamDefinition.validate` |
| Tout langage de bloc de code employé par un cours est coloré dans l'interface | `frontend/tests/markdown.test.js` |

Ces contrôles détectent un passage rédigé dans une autre langue, des fautes courantes ou un cours non relu ; ils ne remplacent pas la relecture (ils ne jugent ni le style ni l'exactitude technique).

### Mot signalé à tort

Si un cours emploie légitimement un mot signalé (nom propre, citation, terme technique qui ressemble à un mot étranger ou à une faute connue), ne modifiez pas les listes du contrôle, qui valent pour tous les cours : déclarez une exception pour ce cours seulement dans `backend/src/test/resources/english-exceptions.properties` :

```properties
ml-fundamentals=cours
```

Le mot est alors ignoré pour ce cours et son examen. Une exception qui ne sert plus (mot absent du cours) fait échouer `CourseContentIntegrationTest.everyEnglishExceptionIsStillUsed` : supprimez-la. Les locutions latines usuelles en anglais (« et al. », « vice versa », « per se », « a priori », « de facto », « ad hoc ») sont acceptées sans exception.

## Relecture éditoriale

Avant d'intégrer un cours nouveau ou modifié (fichier `.md` ou examen `.json`), un relecteur vérifie :

1. L'anglais (`english`) : orthographe, grammaire, ton clair et homogène. Les cours actuels sont en **anglais britannique** (« behaviour », « normalise », « modelling », « artefact ») ; les identifiants de code et noms d'API gardent leur orthographe (`normalize`, `tokenizer`).
2. L'exactitude technique (`technical-accuracy`) : définitions, formules, code exécutable avec les bibliothèques citées (imports, signatures, résultats indiqués en commentaire) ; les exemples créent leurs données (par exemple `make_classification`) ou utilisent des variables d'un exemple précédent du même cours.
3. L'adéquation (`fit-with-summary`) au titre et au résumé du cours dans la roadmap.
4. Les éléments d'ancrage (`anchoring`) : termes clés en gras, section « Key takeaways » avec des questions d'auto-évaluation (« Self-check questions »).
5. L'examen (`exam`), **question par question** : la bonne réponse est la seule correcte ; les autres options sont fausses mais plausibles (erreurs ou confusions réelles d'un apprenant, pas de réponse absurde ou humoristique qui se devine) et de longueur comparable à la bonne réponse ; aucune option ne dépend de sa position (questions et options sont mélangées à chaque passage) ; l'explication est exacte et cohérente avec le cours.
6. L'originalité (`originality`) : aucun contenu protégé copié depuis une autre source.

### Registre de relecture

Chaque relecture est inscrite dans `backend/src/test/resources/course-reviews.json`, une entrée par cours :

```json
{
  "courses": {
    "python-basics": {
      "courseSha256": "<empreinte du fichier .md>",
      "examSha256": "<empreinte du fichier d'examen>",
      "reviewedAt": "2026-12-02",
      "reviewer": "Nom du relecteur",
      "checked": ["english", "technical-accuracy", "fit-with-summary", "anchoring", "exam", "originality"],
      "notes": "Corrections faites ou points restant à surveiller.",
      "examQuestionsReviewed": ["types", "range", "return", "why"]
    }
  }
}
```

`examQuestionsReviewed` liste les identifiants des questions relues une à une : il doit correspondre exactement aux questions de l'examen actuel. `CourseReviewRegisterTest` échoue si un cours n'a pas d'entrée, si l'un des six points manque, si une question de l'examen n'est pas listée, ou si le cours ou son examen a changé depuis sa relecture (empreinte SHA-256 différente, fins de ligne normalisées) : le message d'échec donne la nouvelle empreinte à recopier une fois la relecture faite. La relecture est aussi visible dans la demande de fusion (pull request) qui modifie le fichier : un relecteur autre que l'auteur l'approuve.

État actuel : les 25 cours et leurs examens ont été relus le 2 décembre 2026 (relecture assistée par IA, consignée dans le registre avec ses corrections : par exemple formule du PSI explicitée, données ajoutées aux exemples scikit-learn pour qu'ils s'exécutent, commande DVC corrigée, Leaky ReLU qui n'est pas « lisse », orthographe britannique homogénéisée). Aucune erreur n'a été trouvée dans les bonnes réponses des examens. Les 100 questions ont ensuite été relues une à une (même jour) : les distracteurs absurdes ou trop faciles à écarter ont été réécrits en erreurs plausibles, et la bonne réponse, qui était l'option la plus longue dans 69 questions sur 100, ne l'est plus que dans 1 (code de même forme). Une relecture par un expert humain reste recommandée avant une diffusion publique ; elle se trace de la même façon (mettre à jour `reviewer`, `reviewedAt` et `notes`).
