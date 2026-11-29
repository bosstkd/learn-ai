# Learn AI — documentation

Learn AI est une application web qui accompagne l'apprenant sur une roadmap pour devenir AI engineer. Les cours sont en anglais ; chaque cours est suivi d'un petit examen validant les compétences, et l'application s'appuie sur des méthodes d'ancrage rapide de l'information.

## État fonctionnel actuel

- Création d'un compte apprenant (email + mot de passe), avec connexion automatique et redirection vers la roadmap.
- Connexion par email et mot de passe (session de 24 h) et déconnexion.
- Accès aux pages privées réservé aux apprenants connectés.
- Roadmap AI engineer : six étapes ordonnées (Python, Mathematics, Machine Learning, Deep Learning, Large Language Models, MLOps), chacune avec sa description et ses cours, le statut de chaque étape et de chaque cours (verrouillé, disponible, en cours, validé) et le pourcentage global de progression.
- Déblocage progressif : une étape ne se débloque que lorsque tous les cours de l'étape précédente sont validés ; un clic sur une étape verrouillée affiche les cours qu'il reste à valider, et l'API refuse (403) l'accès à un cours verrouillé.
- Le contenu des cours et les examens ne sont pas encore disponibles : la roadmap affiche la liste des cours et la progression enregistrée.

## Sommaire

| Fichier | Contenu |
|---|---|
| [01-guide-utilisateur.md](01-guide-utilisateur.md) | Utilisation de l'application, pas à pas |
| [02-installation.md](02-installation.md) | Prérequis, configuration, démarrage, déploiement, sauvegarde |
| [03-architecture.md](03-architecture.md) | Composants, données, choix techniques |
| [04-api.md](04-api.md) | Référence de l'API REST |
