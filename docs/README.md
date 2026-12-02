# Learn AI — documentation

Learn AI est une application web qui accompagne l'apprenant sur une roadmap pour devenir AI engineer. Les cours sont en anglais ; chaque cours est suivi d'un petit examen validant les compétences, et l'application s'appuie sur des méthodes d'ancrage rapide de l'information.

## État fonctionnel actuel

- Création d'un compte apprenant (email + mot de passe d'au moins 12 caractères, stocké haché avec BCrypt ; un email déjà utilisé reçoit la même réponse qu'une inscription, sans révéler l'existence du compte : seul son titulaire est prévenu par email). Le compte n'est actif qu'après confirmation de l'adresse email : un lien à usage unique (valable 24 heures, renvoyable) est envoyé par email ; son clic connecte l'apprenant et l'amène à l'évaluation initiale (questionnaire de positionnement). Le lien n'est jamais stocké en clair en attendant l'envoi ; le volume total d'emails est plafonné et l'exploitant est alerté des emails perdus.
- Connexion par email et mot de passe, avec redirection immédiate vers le tableau de bord (la page roadmap) ; la session reste ouverte tant que l'apprenant l'utilise et expire après 7 jours d'inactivité, et au plus 30 jours après la connexion ; compte bloqué 15 minutes après 5 échecs de connexion consécutifs depuis une même adresse (sans gêner le titulaire ailleurs), adresse bloquée après 20 échecs tous comptes confondus, compte bloqué pour les appareils inconnus après 20 échecs répartis sur plusieurs adresses ; les appareils déjà utilisés avec succès échappent à ces blocages partagés ; jeton CSRF signé et lié à la session sur toute action ; changement volontaire du mot de passe depuis le profil ; déconnexion sécurisée (session révoquée côté serveur, prise en compte par toutes les instances du backend en 1 seconde au plus), synchronisée entre les onglets, y compris de tous les appareils à la fois depuis le profil.
- Accès aux pages privées réservé aux apprenants connectés.
- Roadmap AI engineer : six étapes ordonnées (Python, Mathematics, Machine Learning, Deep Learning, Large Language Models, MLOps), chacune avec sa description et ses cours, le statut de chaque étape et de chaque cours (verrouillé, disponible, en cours, validé) et le pourcentage global de progression.
- Déblocage progressif : chaque étape (module) déclare ses étapes prérequises, éventuellement plusieurs ; elle ne se débloque que lorsque tous leurs cours sont validés, immédiatement après la réussite du dernier examen ; un clic sur une étape verrouillée affiche les cours qu'il reste à valider, et l'API refuse (403) l'accès à un cours verrouillé.
- Lecture d'un cours en anglais : depuis la roadmap, un clic sur un cours débloqué ouvre sa page, avec la durée estimée en en-tête et un contenu découpé en sections courtes (5 minutes de lecture au plus) que l'on parcourt avec un sommaire et des boutons précédent/suivant. Le contenu est rendu à partir de Markdown : titres, code coloré, formules mathématiques et images.
- Questionnaire de positionnement facultatif (21 questions, environ 7 minutes) sur Python, les maths, le machine learning, le deep learning et l'objectif de l'apprenant : chaque module dont le thème obtient un score d'au moins 80 % (4 bonnes réponses sur 5) est marqué « validé par positionnement » (il compte comme validé et reste consultable), et un niveau de départ est affiché. L'apprenant peut l'ignorer et commencer au premier module (ce choix est mémorisé : l'invitation disparaît de la roadmap) ; il se refait depuis la page profil.
- Déploiement en une commande (`docker compose up`) : interface, API et base de données, servis en HTTPS par Nginx en recette, avec un endpoint de santé (`/api/health`) et une intégration continue qui exécute tous les tests avant de construire les images ; le démarrage réel des conteneurs (santé, HTTPS, redirection, CSRF) se contrôle par un script, en local comme en CI (`scripts/docker-smoke-test.sh`).
- Le contenu des 25 cours de la roadmap est rédigé en anglais.
- Examen de fin de cours (4 questions par cours, en anglais) : réussi à 75 %, il valide le cours et débloque les modules qui en dépendent ; la correction affiche la bonne réponse et une explication pour chaque question (rappel actif) ; l'examen peut être repassé.
- Les comptes créés avant la règle des 12 caractères doivent choisir un nouveau mot de passe à leur prochaine connexion (leurs autres sessions sont alors fermées).
- Interface entièrement en anglais ; ses messages sont centralisés dans un catalogue de traduction.

## Sommaire

| Fichier | Contenu |
|---|---|
| [01-guide-utilisateur.md](01-guide-utilisateur.md) | Utilisation de l'application, pas à pas |
| [02-installation.md](02-installation.md) | Prérequis, configuration, démarrage, déploiement, sauvegarde |
| [03-architecture.md](03-architecture.md) | Composants, données, choix techniques |
| [04-api.md](04-api.md) | Référence de l'API REST |
| [05-redaction-des-cours.md](05-redaction-des-cours.md) | Rédaction, contrôle et relecture du contenu des cours |
