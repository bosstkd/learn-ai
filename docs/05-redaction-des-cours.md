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
- Mise en forme autorisée : listes, tableaux, gras, blocs de code (une trentaine de langages colorés, dont python, bash, sql, java, typescript, yaml, dockerfile, toml : liste dans `02-installation.md`), formules LaTeX (`$...$`, `$$...$$`), images. Pas de HTML (il est échappé).
- Ancrage rapide : termes clés en gras, exemples courts, et une dernière section « Key takeaways » (points clés et quelques questions d'auto-évaluation).

## Contrôles automatiques

Exécutés par `mvn verify` (donc par `devpilot-verify.sh` et la CI) :

| Contrôle | Test |
|---|---|
| Chaque cours de la roadmap a un fichier, et chaque fichier correspond à un cours | `CourseContentIntegrationTest.everyCourseOfTheRoadmapHasWrittenContent` |
| Au moins 3 sections par cours, aucune section vide ni de plus de 800 mots | `CourseContentIntegrationTest`, `CourseMarkdown` (au démarrage) |
| Langue de la prose (hors code, formules et liens) : aucune lettre accentuée, aucun mot-outil français, espagnol, italien, portugais ou allemand, au moins 15 % de mots-outils anglais | `EnglishText`, appliqué à chaque cours et aux textes de la roadmap |

Ces contrôles détectent un passage rédigé dans une autre langue ou un cours manquant ; ils ne jugent ni la qualité de l'anglais ni l'exactitude technique.

## Relecture éditoriale

Avant d'intégrer un cours nouveau ou modifié, un relecteur vérifie :

1. L'anglais : orthographe, grammaire, ton clair et homogène (anglais britannique ou américain, sans mélange au sein d'un cours).
2. L'exactitude technique : définitions, formules, code exécutable tel quel avec les bibliothèques citées.
3. L'adéquation au résumé et à la durée estimée du cours dans la roadmap.
4. La présence des éléments d'ancrage (termes en gras, « Key takeaways », questions d'auto-évaluation).
5. L'absence de contenu protégé copié depuis une autre source.

La relecture est tracée dans la demande de fusion (pull request) qui modifie le fichier : un relecteur autre que l'auteur l'approuve.
