# Guide utilisateur

L'interface de Learn AI est bilingue (français ou anglais, au choix) ; le contenu pédagogique (cours, examens, flashcards) est servi en français quand sa traduction existe, sinon en anglais avec une mention. Ce guide reprend les libellés de l'interface en anglais, tels qu'ils apparaissent quand l'anglais est choisi.

## Accéder à l'application

L'application s'ouvre dans un navigateur web récent, à l'adresse communiquée par l'équipe (en recette, une adresse commençant par `https://`). La connexion est chiffrée : le navigateur affiche un cadenas. Si vous saisissez l'adresse avec `http://`, vous êtes automatiquement redirigé vers la version sécurisée. En recette sans certificat officiel, le navigateur signale un certificat « non reconnu ». Pour ne plus voir cet avertissement :

1. Ouvrez l'adresse de recette suivie de `/learnai-local-ca.crt` (par exemple `https://localhost/learnai-local-ca.crt`) et enregistrez le fichier.
2. Vérifiez avec l'équipe que son « empreinte » est bien celle de votre installation.
3. Installez-le comme autorité de confiance (Windows : double-clic, « Installer le certificat », magasin « Autorités de certification racines de confiance » ; macOS : Trousseau, « Toujours approuver » ; Firefox : Paramètres, Certificats, Autorités, Importer).

Ce fichier ne permet de certifier que l'adresse de recette, aucun autre site. Sans l'installer, vous pouvez aussi accepter l'avertissement, uniquement sur l'adresse de recette indiquée par l'équipe.

## Choisir la langue de l'interface

En haut à droite de chaque écran, y compris les écrans de connexion et d'inscription et sur téléphone, le sélecteur **FR | EN** indique la langue active (en gras et soulignée).

1. À votre première visite, l'interface s'affiche en français si votre navigateur est réglé en français, sinon en anglais.
2. Cliquez sur **FR** ou **EN** (ou atteignez-les avec la touche Tab puis appuyez sur Entrée ou Espace) : l'interface change aussitôt de langue, sans recharger la page. Vous gardez votre place dans la leçon et les réponses déjà saisies dans un examen. Un lecteur d'écran annonce « Langue : Français » ou « Language: English », puis chaque bouton par son abréviation suivie du nom de la langue (« FR (Français) »).
3. Sans compte, votre choix est mémorisé dans ce navigateur et retrouvé à votre prochaine visite, même après l'avoir fermé.
4. Connecté, votre choix est aussi enregistré sur votre compte : vous le retrouvez en vous connectant depuis un autre navigateur ou un autre appareil. Si vous changez de langue sur un autre appareil, la page déjà ouverte ailleurs prend la nouvelle langue à son prochain chargement (actualisation de la page), sans nouvelle connexion.
5. À la connexion : si vous avez choisi une langue sur l'écran de connexion, elle devient celle de votre compte. Sinon, la langue de votre compte s'applique ; si elle diffère de celle que vous aviez à l'écran, un message l'indique dans la langue que vous lisiez (par exemple « Langue de votre compte appliquée : English. Changer ») : **Changer** revient à la langue précédente et l'enregistre sur votre compte. Un compte sans langue enregistrée prend celle de l'écran.
6. Si l'enregistrement sur le compte échoue (serveur indisponible), la langue choisie reste appliquée dans ce navigateur et le message « Langue non enregistrée sur votre compte. Réessayer » s'affiche : **Réessayer** relance l'enregistrement. Si vous rechargez la page ou revenez plus tard, votre choix reste prioritaire sur l'ancienne langue du compte : le message réapparaît et l'enregistrement est retenté automatiquement (il disparaît dès qu'il a réussi, ou à la déconnexion).

Les leçons et leurs sections, les points clés, les résumés de fin de leçon, les questions de rappel (quiz de fin de section), la roadmap (titres et descriptions des modules et des cours), le questionnaire de positionnement, les examens et les flashcards sont servis dans la langue affichée par l'interface (celle choisie avec **FR | EN**). L'anglais reste la langue de référence, celle de travail d'un AI engineer : un texte qui n'existe pas encore en français s'affiche en anglais, jamais vide, et la mention **Contenu disponible en anglais uniquement** s'affiche à l'endroit même du bloc concerné (section, encadré de points clés, résumé, question, description de module) ; le badge **Contenu en anglais** le rappelle à côté du titre (page du cours, points clés, examen). Le reste de la page, déjà traduit, reste en français. Dans une leçon traduite, chaque terme technique de l'IA est suivi du terme anglais entre parenthèses à sa première apparition, par exemple « réseau de neurones (neural network) », pour apprendre aussi le vocabulaire anglais du métier. Le code des exemples est identique dans les deux langues (seul le texte autour est traduit) : le bouton **Copier** copie exactement le même texte. Une page peut ainsi mélanger les deux : par exemple un titre de cours traduit et des sections encore en anglais. Votre progression (sections lues, examens, flashcards, série de jours) ne dépend pas de la langue : changer de langue ne fait rien perdre. Les consignes de l'interface (nombre de questions, seuil de réussite, boutons) sont toujours dans la langue choisie. Changer de langue au milieu d'une leçon recharge aussitôt son texte dans la nouvelle langue, à la même section et au même endroit de la section, sans revenir au début ; un quiz de rappel commencé garde vos réponses (seuls les textes changent, y compris la correction et l'explication des questions déjà répondues), le questionnaire de positionnement garde vos réponses et la question affichée, et un positionnement déjà rempli n'est pas relancé. La roadmap se recharge de même : progression et modules débloqués sont inchangés. Examens : les énoncés, les choix et les corrections expliquées s'affichent dans la langue choisie ; la langue n'a aucune influence sur le résultat (mêmes questions, même score, même seuil de 80 %, mêmes tentatives et même délai). Changer de langue pendant un examen remplace seulement les textes : vos réponses, la question affichée et les questions tirées sont conservées ; après la correction, les explications se relisent dans la nouvelle langue sans changer le score. Une réponse courte est acceptée en français comme en anglais, sans tenir compte des majuscules ni des accents (« réseau », « Reseau » et « network » sont équivalents quand ce sont les réponses attendues) ; une bonne réponse à une question ne compte jamais pour une autre. Un examen réussi en français débloque le module suivant, qui apparaît débloqué aussi en anglais. Une question ou une explication encore non traduite s'affiche en anglais avec la mention **Contenu disponible en anglais uniquement**. Tout le contenu livré est traduit en français : roadmap (titres et descriptions des modules), questionnaire de positionnement, leçons, sections, points clés, résumés, énoncés d'exercices, questions de rappel, examens et leurs corrections, flashcards ; la mention n'apparaît que pour un texte ajouté depuis l'écran d'administration sans sa traduction. Les dates s'affichent selon votre langue (« 3 décembre 2026 » / « 3 December 2026 ») et dans le fuseau horaire de votre compte (celui de votre navigateur lors de votre première visite du tableau de bord), les pourcentages au format de la langue (« 75 % » / « 75% »). Le bouton **Copier** des exemples de code est lui aussi traduit (« Copié ! » quand la copie a réussi). Les messages de l'application (erreurs et confirmations, par exemple « E-mail ou mot de passe incorrect. ») s'affichent dans la langue choisie ; un message que l'interface ne sait pas traduire est remplacé par « Une erreur est survenue. Réessayez. ».

## Choisir le thème clair ou sombre

En haut de chaque écran, à côté du sélecteur de langue, trois boutons d'icône choisissent le thème de l'interface : **Thème du système** (écran), **Thème clair** (soleil) et **Thème sombre** (lune). Le bouton actif est entouré.

1. Sans rien choisir, l'interface suit le réglage clair ou sombre de votre appareil, et change avec lui.
2. Cliquez sur un bouton (ou atteignez-le avec Tab puis appuyez sur Entrée ou Espace) : le thème change aussitôt, sans recharger la page. Un lecteur d'écran annonce « Thème : Thème sombre » (ou « Theme: Dark theme » en anglais), puis le nom de chaque bouton.
3. Sans compte, votre choix est mémorisé dans ce navigateur. Au rechargement, la page s'affiche directement dans le bon thème, sans éclair blanc.
4. Connecté, votre choix est enregistré sur votre compte et retrouvé sur tout autre appareil ; la préférence du compte l'emporte alors sur celle du navigateur (**Thème du système** = suivre l'appareil). Si vous aviez choisi un thème juste avant de vous connecter et que votre compte n'en a pas encore, ce choix devient celui du compte.
5. Si l'enregistrement échoue, le thème reste appliqué dans ce navigateur et le message « Thème non enregistré sur votre compte » propose de réessayer.

Si votre appareil demande de réduire les animations, les petites animations de l'interface (apparition, réussite, survol) sont supprimées. Elles ne durent jamais plus de 0,3 seconde.

## Consulter la charte graphique (environnement de test)

Dans l'environnement de test uniquement, la page **Style guide** (adresse de l'application suivie de `styleguide`, par exemple `…/test/learn-ai/styleguide`) présente, sans connexion, l'apparence de référence de l'application : couleurs, tailles de texte, espacements, et chaque élément de base (bouton, carte, champ, badge, barre de progression, alerte, en-tête, navigation) dans tous ses états (normal, survolé, sélectionné au clavier, désactivé, en erreur).

1. En haut de la page, choisissez **Français** ou **English** pour voir les textes dans cette langue.
2. **Pseudo-language (+40%)** allonge tous les textes d'au moins 40 % (lettres accentuées, mots « ẋẋẋẋẋ ») : utile pour vérifier qu'un libellé plus long passe à la ligne sans être coupé. En quittant la page, l'interface reprend votre langue.
3. **Clair**, **Sombre** et **Système** montrent la page dans le thème voulu (sans changer votre préférence) ; la partie « Les deux thèmes côte à côte » présente les mêmes éléments dans les deux thèmes à la fois. La page présente aussi les dégradés, les animations, les icônes et les trois illustrations (accueil, état vide, réussite d'examen).
4. Le sommaire mène directement à chaque partie.

Cette page n'existe pas dans la version de production.

Les écrans d'inscription, de connexion, de confirmation de l'email, le questionnaire de positionnement, la roadmap, la lecture des cours et les points clés suivent cette charte : mêmes cartes, champs (libellé toujours visible, message d'erreur sous le champ), boutons, alertes, badges d'état des modules (Verrouillé en gris, Disponible en bleu, En cours en orange, Validé en vert) et barres de progression. Ils sont lisibles sur un téléphone (375 px de large) comme sur un ordinateur, sans défilement horizontal, au clavier comme au toucher.

Sur la connexion et l'inscription (seules pages visibles sans compte), une présentation de l'application accompagne le formulaire : illustration d'accueil, nom **Learn AI** en dégradé, promesse et trois points (parcours de Python à l'IA en production, leçons suivies d'un court examen, révisions espacées) ; sur téléphone, elle se réduit à l'illustration, au nom et à la promesse, au-dessus du formulaire. Le tableau de bord affiche son illustration d'accueil ; un écran sans contenu (roadmap sans module, module sans cours, cours sans section, récapitulatif sans point clé) affiche l'illustration d'état vide avec son message. Les titres principaux (tableau de bord, roadmap, cours, points clés, connexion, inscription) sont écrits en dégradé, lisibles dans les deux thèmes. Le texte des leçons, des points clés et du résumé est en 17 px avec un interlignage aéré, et chaque paragraphe est limité à environ 70 caractères par ligne (au plus 75 sur un ordinateur), plus confortable à lire ; les exemples de code gardent toute la largeur et la police de code, avec le bouton **Copy** en haut à droite, en thème clair comme en thème sombre.

## Créer un compte

Créer un compte permet de sauvegarder sa progression dans la roadmap AI engineer.

1. Ouvrez l'application dans votre navigateur. Si vous n'êtes pas connecté, la page **Log in** s'affiche : cliquez sur le lien **Create an account** pour afficher la page **Create your account**.
2. Saisissez votre adresse email dans le champ **Email**.
3. Choisissez un mot de passe dans le champ **Password**. Il doit contenir :
   - au moins 12 caractères (72 au plus) ;
   - au moins une lettre ;
   - au moins un chiffre.
4. Cliquez sur **Create account**. Avant d'envoyer le formulaire, votre navigateur effectue automatiquement un court calcul de vérification (en général moins d'une seconde, quelques secondes sur un appareil lent ; pendant une affluence exceptionnelle d'inscriptions, ce calcul peut prendre quelques secondes de plus : laissez la page ouverte ; il s'allonge surtout si de nombreux comptes viennent d'être créés depuis la même connexion) : il protège l'application contre la création de comptes en masse, vous n'avez rien à faire. Si le message **The sign-up check failed or expired. Please try again.** s'affiche, cliquez simplement à nouveau sur **Create account**.
5. Votre compte est créé mais **pas encore actif** : la page affiche **Check your inbox** et un email intitulé **Confirm your email address - learn AI** (en français : **Confirmez votre adresse e-mail - learn AI**) est envoyé à l'adresse saisie. Les emails sont rédigés dans la langue choisie dans l'interface (sélecteur **FR | EN**) au moment de l'inscription, puis dans la langue de votre profil ; ils s'affichent aux couleurs de l'application (en-tête **learn AI** sur fond dégradé indigo, liens et encadrés de la charte, toujours en thème clair), avec une version texte pour les messageries qui n'affichent pas la mise en forme ; la date limite du lien y est écrite selon votre langue et votre fuseau horaire.
6. Ouvrez cet email et cliquez sur le lien qu'il contient (valable 24 heures par défaut — la durée exacte, réglée par l'exploitant, est écrite dans l'email —, utilisable une seule fois). La page **Email confirmation** s'ouvre, confirme votre adresse, vous connecte automatiquement et vous redirige vers l'évaluation initiale (questionnaire de positionnement, voir ci-dessous). Vous pouvez l'ignorer (bouton **Skip and start with the first module**) et la passer plus tard.
7. Si le lien ne s'ouvre pas (par exemple parce qu'il pointe vers une autre adresse que celle où vous utilisez l'application, cas d'un environnement de test), l'email contient aussi un **code**. Sur la page **Check your inbox**, cliquez sur **The link does not open? Enter the code from the email** : la page **Email confirmation** s'ouvre ; collez le code dans **Code from the email** puis cliquez sur **Confirm my email**. Le résultat est le même qu'avec le lien.

Si un compte existe déjà avec cette adresse, la page affiche le même écran **Check your inbox** (l'application ne révèle à personne quelles adresses ont un compte) : le titulaire de l'adresse reçoit soit un nouveau lien de confirmation (compte pas encore confirmé), soit un email **You already have a learn AI account** contenant le lien de connexion et le lien **mot de passe oublié** (page **Forgot your password?**, voir « Mot de passe oublié ») ; ces liens ouvrent l'application dans la langue de votre compte. Le compte existant et son mot de passe ne sont pas modifiés.

Tant que l'adresse n'est pas confirmée, la connexion est refusée. Vérifier l'adresse email garantit qu'elle vous appartient bien (personne ne peut créer de compte à votre nom) et qu'elle pourra servir à vous contacter.

### Email non reçu ou lien expiré

- L'email peut mettre quelques minutes à arriver : en cas de panne passagère du serveur d'envoi, l'application réessaie automatiquement pendant une trentaine de minutes.
- Regardez dans le dossier des courriers indésirables (spam).
- Cliquez sur **Resend the confirmation email** : ce bouton apparaît sur la page **Check your inbox**, sur la page **Log in** quand la connexion est refusée faute de confirmation, et sur la page **Email confirmation** si le lien est invalide ou expiré (saisissez alors votre email). Le message **If this account still needs to be confirmed, a new link is on its way.** s'affiche. Seul le dernier lien reçu est valable ; un nouvel envoi n'est possible qu'une fois par minute.
- Si la page indique **We could not send the email**, l'envoi n'a pas pu être préparé (incident ou trop d'emails envoyés par l'application en peu de temps) : votre compte est bien créé, réessayez avec **Resend the confirmation email** un peu plus tard.
- Inscriptions et renvois de lien sont limités à 10 par heure depuis un même réseau : au-delà, attendez le délai indiqué.
- Un compte jamais confirmé est supprimé automatiquement au bout de 7 jours (une fois le dernier lien expiré) : il suffit alors de vous inscrire à nouveau avec la même adresse.

## Trouver son niveau de départ (questionnaire de positionnement)

Le questionnaire de positionnement vous évite de refaire ce que vous maîtrisez déjà. Il compte 21 questions (une question sur votre objectif, puis 5 questions par thème) et prend environ 7 minutes, toujours moins de 10.

1. Ouvrez-le depuis la roadmap (lien **Take the 5-minute placement questionnaire**) ou depuis votre profil (**Profile** dans la barre du haut, puis **Take the placement questionnaire**).
2. Une page d'introduction rappelle le nombre de questions, la durée et la règle de validation (80 % de bonnes réponses sur un thème) : cliquez sur **Start**.
3. Une question s'affiche à la fois, avec la mention **Question 3 of 13**, le thème (votre objectif, Programming, Mathematics, Machine learning, Deep learning) et une barre de progression.
   - La première question porte sur votre objectif.
   - Pour chaque thème (Python, mathématiques, machine learning, deep learning), cinq questions courtes vérifient vos connaissances.
   - Si vous ne connaissez pas la réponse, choisissez **I don't know** plutôt que de répondre au hasard : le positionnement sera plus juste (cette réponse compte comme fausse).
4. Choisissez une réponse puis cliquez sur **Next** (le bouton reste grisé tant qu'aucune réponse n'est choisie). **Previous** permet de revenir modifier une réponse.
5. À la dernière question, cliquez sur **See my level**. Le résultat s'affiche :
   - votre **niveau de départ** (par exemple **Python programmer**) et sa description ;
   - le cours par lequel commencer (**Start with ...**), cliquable ;
   - pour chaque thème : **Mastered** (maîtrisé) ou **To learn** (à apprendre), avec votre score en pourcentage et votre nombre de bonnes réponses ;
   - la liste des cours marqués **Validated by placement** ;
   - un conseil lié à votre objectif.
6. Cliquez sur **Go to my roadmap** pour reprendre votre parcours.

Les niveaux possibles :

| Niveau | Point de départ |
|---|---|
| Beginner | Début de la roadmap (étape Python) |
| Python programmer | Étape Mathematics |
| Quantitative programmer | Étape Machine Learning |
| Machine learning practitioner | Étape Deep Learning |
| Deep learning practitioner | Étape Large Language Models |

Règle appliquée à chaque thème : votre score est le pourcentage de bonnes réponses aux questions du thème.

- **Mastered** : score d'au moins 80 %, ou une seule erreur dans le thème. Avec cinq questions par thème, 4 bonnes réponses suffisent (une erreur ou un « I don't know » est toléré ; 3 sur 5 = 60 % ne suffit pas). Si vous aviez passé l'ancien questionnaire (3 questions par thème), la même tolérance a été appliquée à votre résultat : 2 bonnes réponses sur 3 valident désormais le thème, et votre niveau a pu progresser. Tous les cours du module correspondant (Python, Mathematics, Machine Learning ou Deep Learning) sont validés par positionnement.
- **To learn** : score inférieur à 80 %. Rien n'est validé pour ce thème.

Le niveau correspond au nombre de thèmes maîtrisés à la suite depuis le début de la roadmap. Les cours validés par positionnement comptent comme validés (ils débloquent l'étape suivante et entrent dans le pourcentage de progression) et restent consultables à tout moment ; sur la roadmap, leur pastille indique **Validated by placement**.

### Ignorer le questionnaire

Le questionnaire est facultatif. Sur la page d'introduction, cliquez sur **Skip and start with the first module** (ou, pendant le questionnaire, sur **Skip the questionnaire and start with the first module**) : aucune réponse n'est enregistrée, aucun cours n'est validé et vous arrivez sur la roadmap, où le premier module (Python) est ouvert. Votre choix est mémorisé : la roadmap n'affiche plus l'invitation à passer le questionnaire, même après une reconnexion ou sur un autre appareil. Vous pourrez toujours le passer plus tard depuis votre profil (**Profile**, puis **Take the placement questionnaire**) ; votre niveau de départ s'affichera alors sur la roadmap.

### Refaire le questionnaire

1. Cliquez sur **Profile** dans la barre du haut. La page **My profile** affiche votre email puis, dans la section **Placement by roadmap**, une carte par roadmap proposant un questionnaire (la roadmap AI engineer d'abord) : votre dernier résultat sur cette roadmap avec sa date, ou l'invitation **Take the placement questionnaire** si vous ne l'avez jamais passé (avec la date à laquelle vous l'avez ignoré, le cas échéant).
2. Sur la carte de la roadmap voulue, cliquez sur **Retake the placement questionnaire** (ou **Take the placement questionnaire**) et répondez : c'est le questionnaire de cette roadmap qui s'ouvre.

Le nouveau résultat remplace l'ancien : les cours validés par le positionnement précédent sont d'abord annulés (un cours que vous aviez commencé redevient « en cours »), puis les nouvelles règles s'appliquent. Les cours validés par examen ne sont jamais retirés.

Cas rare : si vous refaites le questionnaire (par exemple dans un autre onglet) pendant que l'examen d'un cours est corrigé, et que ce nouveau résultat verrouille de nouveau ce cours, l'examen n'est pas validé : la page d'examen affiche alors les cours à valider d'abord.

Ce remplacement se fait d'un seul coup : en cas de panne pendant l'enregistrement, votre résultat précédent reste entièrement en place, sans état intermédiaire. Si vous envoyez vos réponses deux fois (double clic, deux onglets), les deux envois aboutissent et le dernier est retenu. Si le questionnaire est modifié par l'équipe pédagogique, votre résultat reste affiché avec les intitulés (niveau, objectif) de la version que vous avez passée.

## Suivre sa progression (tableau de bord)

Le tableau de bord **Your progress** est la page d'accueil : il s'affiche après la connexion et à tout moment par le lien **Dashboard** de la barre du haut. Il porte sur la roadmap choisie sur la page Roadmap (indiquée en haut : **Roadmap: …**, avec le lien **Open the roadmap**). Il s'ouvre sur le cadre **Your next step**, qui vous propose UNE action principale, avec son bouton :

- s'il vous reste des flashcards à réviser aujourd'hui, les **révisions du jour** passent en premier (**Start today's review**) : une révision espacée perd de son effet si on la repousse, et quelques minutes suffisent ;
- sinon, s'il est temps de repasser l'examen d'un cours validé (révision espacée), cet examen (**Review this exam**) ;
- sinon, la **prochaine leçon** : la leçon commencée la plus récemment, rouverte à la section où vous vous étiez arrêté (**Continue the lesson**), ou à défaut la première leçon disponible du parcours (**Start the lesson**).

Quand l'action principale est une révision, la prochaine leçon est rappelée juste en dessous (**Then, your next lesson:**), avec un lien direct. Si tous les cours de la roadmap sont validés, le cadre vous félicite ; si aucune leçon n'est ouverte (prérequis manquants), il vous renvoie vers la roadmap.

Viennent ensuite six cadres :

1. **Modules validated** : le nombre de modules (étapes de la roadmap) validés sur le nombre total de modules, une jauge et le pourcentage écrit en dessous ; la jauge est lue par les lecteurs d'écran avec sa valeur complète (« 1 module validé sur 6, 16 % » / « 1 of 6 modules validated, 16% »). Un module est validé quand tous ses cours le sont ; un module qui n'a encore aucun cours n'est pas compté.
2. **Courses validated** : le nombre de cours validés sur le nombre total de cours de la roadmap (par exemple **2 / 25**), une jauge (lue « 2 cours validés sur 25, 8 % ») et le pourcentage. Les cours validés par le questionnaire de positionnement comptent.
3. **Average exam score** : la moyenne des scores de toutes vos tentatives d'examen sur cette roadmap (réussies ou non), le nombre de tentatives et de réussites, et la moyenne de vos meilleurs scores par cours. Tant que vous n'avez passé aucun examen : **No exam taken yet.**
4. **Learning streak** : votre série de jours d'apprentissage consécutifs, la plus longue série atteinte et les 7 derniers jours : un jour actif est une pastille pleine **cochée**, un jour sans activité une pastille vide au contour en pointillés (la différence se voit sans les couleurs, et chaque jour est lu par les lecteurs d'écran, par exemple « 6 décembre 2026 : actif ») ; une flamme colorée accompagne la série dès qu'elle dépasse zéro. Une journée compte dès que vous **révisez** (flashcard notée, réponse au quiz de révision ou au quiz de fin de section, examen passé) ou **terminez une section** (première fois que vous lisez une section de cours jusqu'à la fin de ses points clés : la simple ouverture d'une section ne suffit pas, il faut faire défiler jusqu'en bas ET l'avoir réellement lue : un temps de lecture minimal, de 5 secondes à 2 minutes selon la longueur de la section (environ le temps de la parcourir trois fois plus vite qu'une lecture normale), est exigé ; si vous descendez trop vite jusqu'en bas, la section est terminée d'elle-même dès que ce temps de lecture est atteint, tant que vous restez actif sur la page ; une page laissée ouverte sans interaction ne compte pas) ; relire une section déjà terminée ou passer un quiz de fin de section sans répondre ne suffit pas. La série augmente de 1 chaque jour actif ; si vous n'avez encore rien fait aujourd'hui, la série d'hier reste en cours jusqu'à minuit (le message **Review or finish a section today to keep your streak going.** vous le rappelle) ; une journée entière sans activité la remet à zéro (la plus longue série reste affichée). Les jours suivent votre fuseau horaire (celui de votre navigateur) : une action faite à 23 h 50 puis une autre à 0 h 10 comptent pour deux jours ; si vous changez de fuseau, les jours déjà comptés sont gardés et « aujourd'hui » suit le nouveau fuseau. La règle est rappelée sous la série, avec le lien **Set a daily reminder** (**Programmer un rappel quotidien**) qui ouvre le profil directement sur la section du rappel par email. Si votre activité d'avant la mise en place de ce suivi a été reconstituée à partir d'informations incomplètes, le message **Your activity up to … was rebuilt from incomplete records: some earlier days may be missing.** vous prévient que vos anciennes séries peuvent paraître plus courtes qu'en réalité.
5. **Cards to review** : le nombre de flashcards à réviser aujourd'hui, avec le bouton **Start reviewing**, et le rappel des examens à repasser (révision espacée) s'il y en a.
6. **Weekly recall quiz** : le quiz de rappel de la semaine (voir « Le quiz de rappel de la semaine »). Tant que vous avez validé moins de 2 modules, l'encadré indique combien il en faut ; ensuite il propose **Take this week's quiz** (puis **Finish the quiz** si vous l'avez commencé), et une fois le quiz fait, votre score de la semaine, le nombre de modules remis en révision et la date du prochain quiz.

Sous ces cadres, deux graphiques mesurent votre avancement vers le métier d'AI engineer :

7. **Learning time this week** (**Temps d'apprentissage cette semaine**) : le temps total passé à apprendre depuis lundi (par exemple **1 h 30 min**), la période de la semaine, un graphique en barres avec une barre par jour du lundi au dimanche (la barre la plus haute correspond au jour le plus chargé ; survolez une barre pour lire sa durée), puis le détail par activité : **Lessons** (lecture des leçons), **Exams** (examens passés), **Flashcard reviews** (cartes de flashcards notées), et, dès que vous y avez passé du temps, **Quizzes** (quiz hebdomadaire et quiz de révision mixte), **Glossary** (écran du glossaire) et **Code exercises** (exercices de code). Seul le temps ACTIF compte : la page (leçon, quiz, glossaire, exercice) doit être affichée à l'écran et vous devez avoir fait défiler la page, cliqué ou tapé au clavier depuis moins de 2 minutes ; une page laissée ouverte dans un autre onglet ou sans activité ne compte pas, et deux onglets ouverts en même temps ne comptent pas double. Pour un examen, le temps va de son ouverture à l'envoi de vos réponses (30 minutes au plus) ; pour les flashcards, chaque carte notée compte le temps passé depuis la carte précédente (5 minutes au plus par carte), même si vous quittez la séance avant la fin. Si la connexion est coupée un moment, le temps mesuré pendant la coupure est gardé par le navigateur et envoyé dès qu'elle revient (dans les 15 minutes). La semaine commence le lundi, dans votre fuseau horaire.
8. **Average score per module** (**Score moyen par module**) : une ligne par module de la roadmap, avec son nom, une jauge proportionnelle au score moyen (moyenne de toutes vos tentatives d'examen dans les cours de ce module, réussies ou non), le score en pourcentage (ou **No exam yet** tant qu'aucun examen du module n'a été passé), un **badge de compétence** (icône + texte : **Mastered**/**Maîtrisé** coche pour un module validé, **In progress**/**En cours** pour un module commencé, **To start**/**À commencer** cible pour un module ouvert, **Locked**/**Verrouillé** cadenas sinon), le nombre de cours validés du module sur son total et le nombre de tentatives.

Les chiffres sont recalculés à chaque affichage de la page : ils tiennent compte immédiatement du dernier examen passé ou de la dernière carte révisée.

## Consulter la roadmap

La page **Your AI engineer roadmap** s'ouvre par le lien **Roadmap** de la barre du haut (ou **Open the roadmap** du tableau de bord). Elle présente le parcours complet pour devenir AI engineer.

Choisir une roadmap : lorsque l'application propose plusieurs roadmaps, une liste **Roadmap** apparaît sous le titre. Choisissez-y la roadmap à afficher : la page affiche alors son titre, sa progression et ses étapes. Votre choix est mémorisé dans ce navigateur (il est oublié à la déconnexion) ; la progression, le positionnement et le choix d'ignorer le questionnaire sont propres à chaque roadmap. L'invitation au questionnaire de positionnement ne s'affiche que pour une roadmap qui en possède un ; la page **Profile** présente le positionnement de chaque roadmap qui possède un questionnaire. Avec une seule roadmap, la liste n'est pas affichée.

1. En haut de la page, le bloc **Overall progress** indique le pourcentage de cours validés sur l'ensemble de la roadmap (par exemple **16%**), une barre de progression et le nombre de cours validés (**4 of 25 courses validated**).
2. En dessous, les étapes sont présentées dans l'ordre où il faut les suivre, sous forme de parcours visuel vertical (« Step 1 », « Step 2 »…), chaque étape reliée à la suivante par un trait :
   1. Python
   2. Mathematics
   3. Machine Learning
   4. Deep Learning
   5. Large Language Models
   6. MLOps
3. Chaque étape affiche son titre, une courte description, le nombre de cours validés dans l'étape sa durée estimée totale (**Estimated duration: 3 h 15 min**, suivie du temps restant, par exemple **· 1 h 30 min left**, dès qu'une partie de l'étape est validée) et la liste de ses cours (titre, résumé, durée estimée, par exemple **12 min** : lecture, pratique des exemples de code et examen ; le détail s'affiche au survol de la durée). Une étape qui ne contient encore aucun cours l'indique : **No course in this step yet** ; elle ne peut pas être validée, donc les étapes qui en dépendent restent verrouillées.
   Le jalon rond à gauche de chaque étape indique où vous en êtes, par une icône et un nom lu par les lecteurs d'écran, sans dépendre de la couleur : **coche** = **Passed** / **Réussi** (étape validée, trait plein vert), **lecture** (triangle dans un cercle) = **In progress** / **En cours** (étape ouverte, à suivre maintenant, avec un halo), **cadenas** = **Locked** / **Verrouillé** (jalon, carte et trait en pointillés). Le nom s'affiche aussi au survol du jalon.
4. Sous la progression, un encadré invite à passer le questionnaire de positionnement ; une fois celui-ci passé, il rappelle votre niveau de départ (**Starting level**).
5. Une pastille indique le statut de chaque étape et de chaque cours :

| Pastille | Signification |
|---|---|
| Locked | Verrouillé : il faut d'abord valider tous les cours des étapes requises. |
| Available | Disponible : vous pouvez commencer. |
| In progress | En cours : au moins un cours de l'étape est commencé ou validé. |
| Validated | Validé : tous les cours de l'étape (ou le cours) sont validés. Les étapes qui en dépendent se déverrouillent. |
| Validated by placement | Cours validé par le questionnaire de positionnement ; il compte comme validé et reste consultable. |

Chaque étape (ou « module ») peut dépendre d'une ou de plusieurs étapes précédentes, indiquées sous son titre par la ligne **Requires:** (une coche ✓ marque une étape requise déjà validée). Une étape ne se débloque que lorsque **tous** les cours de **toutes** ses étapes requises sont validés (un cours simplement commencé ne suffit pas). Une étape est validée lorsque l'examen de chacun de ses cours est réussi (au moins 70 % exigés par le parcours ; l'examen d'un cours, de 5 questions, demande 4 bonnes réponses, soit 80 %, ce qui revient au même) ou que ses cours ont été validés par le questionnaire de positionnement. Dès que vous réussissez l'examen du dernier cours d'une étape, les étapes qui en dépendent se débloquent immédiatement : la page de résultat les annonce et la roadmap est déjà à jour quand vous y revenez. Une étape verrouillée l'est pour tous ses cours, même un cours que vous auriez commencé auparavant (par exemple si vous avez refait le questionnaire de positionnement avec un moins bon résultat) : il redevient accessible, à la section où vous l'aviez laissé, dès que les prérequis sont de nouveau validés. Seuls les cours déjà validés restent consultables.

| Étape | Étapes requises |
|---|---|
| Python | aucune (toujours disponible) |
| Mathematics | Python |
| Machine Learning | Python et Mathematics |
| Deep Learning | Machine Learning et Mathematics |
| Large Language Models | Deep Learning |
| MLOps | Machine Learning |

Après Machine Learning, Deep Learning et MLOps se débloquent donc en même temps et peuvent être suivies dans l'ordre de votre choix.

### Voir ce qu'il manque pour débloquer une étape

1. Cliquez sur une étape marquée **Locked** (ou sur son bouton **Why is this step locked?**).
2. Un encadré **Validate the exams of these courses to unlock this step** s'ouvre : il liste les cours qu'il vous reste à valider, avec le nom de l'étape à laquelle chacun appartient, dans l'ordre du parcours.
3. Si une étape requise est elle-même verrouillée, la liste comprend aussi les cours qui la débloquent ; chaque cours n'apparaît qu'une fois.
4. Si une étape requise ne contient encore aucun cours, elle apparaît dans la liste sous la forme **<étape> has no course yet** (**This step cannot be validated until a course is added to it.**) : il n'y a rien à faire de votre côté, l'étape se débloquera quand des cours y seront ajoutés.
5. Cliquez de nouveau sur l'étape (ou sur **Hide prerequisites**) pour refermer l'encadré. Il disparaît de lui-même dès que l'étape est débloquée.

### Reprendre là où vous vous êtes arrêté

1. Dès que vous avez ouvert une section d'un cours, la roadmap affiche un encadré **Pick up where you left off** : il rappelle le dernier cours que vous lisiez (non encore validé) et la section où vous en étiez, par exemple **Calculus · Section 3 of 5**.
2. Cliquez sur **Continue** : le cours s'ouvre directement à cette section.
3. Dans la liste des cours, chaque cours déjà ouvert indique le nombre de sections lues (par exemple **3/5 sections read**) ; un cours en cours (**In progress**) propose aussi son propre bouton **Continue**, qui rouvre sa dernière section.

La position est enregistrée à chaque changement de section (boutons **Next →**, **← Previous**, sommaire) : elle est retrouvée sur tous vos appareils. Une section affichée est aussitôt marquée comme lue. Un cours validé n'est plus proposé dans l'encadré, mais son nombre de sections lues reste affiché.

Le titre d'un cours débloqué est un lien : cliquez dessus pour l'ouvrir (voir « Suivre un cours »).

Résumé d'une leçon depuis la fiche du module : chaque cours débloqué d'une étape porte un bouton **Summary**. Cliquez dessus pour afficher, sous le cours, son **Lesson summary** (les 3 à 5 idées essentielles de la leçon) sans ouvrir le cours, et le lien **All key takeaways →** vers la page récapitulative. **Hide the summary** le referme. Si le résumé ne peut pas être chargé, un message le signale : cliquez de nouveau pour réessayer. Le contenu d'un cours verrouillé n'est pas accessible, même en saisissant directement son adresse : le serveur refuse l'accès tant que les prérequis ne sont pas validés. La roadmap et le pourcentage sont rechargés à chaque ouverture de la page : ils tiennent compte des derniers cours validés.

Sur téléphone (dès 375 px de large), la page reste lisible sans défilement horizontal : la barre du haut passe sur deux lignes, le statut d'une étape se place sous son titre si la place manque, et la durée et le statut de chaque cours s'affichent sous son titre. Captures : `captures/roadmap-375.png`, `captures/roadmap-locked-375.png`, `captures/roadmap-1280.png`.

Si la roadmap ne peut pas être chargée, un message d'erreur s'affiche avec un bouton **Retry** pour réessayer. Si votre session a expiré, vous êtes renvoyé vers la page **Log in**.

## Suivre un cours

1. Sur la roadmap, cliquez sur le titre d'un cours dont la pastille n'est pas **Locked**.
2. La page du cours s'ouvre. Son en-tête rappelle l'étape, le titre et le résumé du cours, la **durée estimée** (**Estimated duration**, par exemple **12 min**) et le nombre de sections. La durée estimée additionne le temps de lecture, le temps de pratique des exemples de code à reproduire (selon leur longueur : environ 1 minute plus 1 minute par tranche de 5 lignes ; moitié moins pour du code linéaire simple à recopier, deux fois plus pour un exercice complexe : boucles et fonctions imbriquées, constructions avancées, ou notions délicates même en une ligne comme le produit matriciel ou la fonction softmax) et le temps de l'examen (environ 1 minute par question) ; son détail est affiché entre parenthèses, par exemple **(6 min reading · 2 min practice · 5 min exam)**. C'est la même valeur que dans la roadmap.
   Sous l'en-tête, une note peut indiquer l'état de relecture du cours : **This course was checked with AI assistance; a review by a human expert is still pending.** (le cours a été relu avec l'aide d'une IA mais pas encore par un expert) ou **This version of the course has not been reviewed yet.** (version modifiée depuis sa dernière relecture). Lisez-le avec un esprit critique et signalez tout passage qui vous semble faux. Aucune note n'apparaît pour un cours relu par un expert humain.
3. Le cours est rédigé en anglais et découpé en sections courtes, chacune lisible en 5 minutes au plus. La mention **Section 2 of 4 · 2 min read** indique où vous en êtes et le temps de lecture de la section ; une fine barre de progression la complète.
4. Pour avancer, cliquez sur **Next →** ; pour revenir en arrière, sur **← Previous**. Le sommaire (à gauche, ou au-dessus sur un petit écran) liste toutes les sections avec leur durée : cliquez sur l'une d'elles pour y aller directement. Les sections déjà parcourues y sont marquées en vert.
5. Les sections contiennent du texte mis en forme, des exemples de code colorés, des formules mathématiques, des schémas et des encadrés « Remember ». Chaque exemple de code porte un bouton **Copy**, toujours au même endroit : en haut à droite du bloc, dans une bande réservée au-dessus de la première ligne, de sorte qu'il ne cache jamais le code. Une ligne trop longue pour l'écran (sur téléphone notamment) défile horizontalement à l'intérieur du bloc, et le bouton reste en place et visible pendant ce défilement. Le même bloc, avec le même bouton, apparaît dans les points clés et dans les explications des corrections d'examen qui contiennent du code ; le code cité dans une phrase (par exemple `len()`) n'a pas de bouton. Un clic (ou, au clavier, Tab jusqu'au bouton, entouré d'un cadre bleu bien visible, puis Entrée) copie le code (sans mise en forme) dans le presse-papiers. Sur téléphone, le bouton est assez grand pour être touché facilement au doigt (au moins 44 × 44 pixels). Le message **Copied!** s'affiche à gauche du bouton pendant deux secondes ; si le navigateur refuse l'accès au presse-papiers, le message **Copy failed, select the code manually** vous invite à sélectionner le code à la main. Ces messages sont aussi lus par les lecteurs d'écran (le bouton y est annoncé « Copy code »). Cliquer plusieurs fois de suite n'affiche jamais qu'un seul message, dont le délai de deux secondes repart du dernier clic ; le message disparaît un court instant puis réapparaît, pour que le lecteur d'écran annonce aussi la nouvelle copie. Collez-le ensuite dans votre éditeur ou votre notebook pour le reproduire. Certains exemples sont suivis d'un bloc de texte brut montrant exactement ce qu'ils affichent : comparez-le à ce que vous obtenez (ces sorties sont vérifiées automatiquement en exécutant les exemples).
6. Chaque section se termine par un encadré bleu **Key takeaways** : 3 à 5 points clés, en anglais, qui résument l'essentiel de ce que vous venez de lire. Relisez-les avant de passer à la section suivante, en essayant d'abord de vous les rappeler de mémoire.
   Juste après, l'encadré jaune **Quick quiz** vous pose 2 ou 3 questions rapides sur la section (choix multiple ou vrai/faux). Ce mini-quiz ne compte pas dans votre note d'examen (c'est rappelé dans l'encadré) : il sert seulement à faire travailler votre mémoire. Ces questions sont propres au rappel : elles ne reviennent jamais à l'examen, qui reste une vérification sur des questions que vous n'avez pas encore vues. Comme à l'examen, l'ordre des réponses proposées change à chaque affichage. Le quiz se fait **de mémoire** : cliquez sur **Start the quiz** pour voir les questions ; la section (texte, points clés, lien vers tous les points clés et, à la dernière section, le résumé de la leçon) est alors masquée et le changement de section (sommaire, **← Previous**, **Next →**) est bloqué jusqu'à ce que vous ayez répondu à toutes les questions ou passé le quiz ; la section réapparaît ensuite pour que vous puissiez relire ce qui vous a échappé. Pour chaque question, répondez de mémoire puis cliquez sur **Check my answer** : vous voyez aussitôt si c'est juste (**Correct!** ou **Not quite.**), la bonne réponse et son explication. Le compteur (« 1 of 2 answered ») suit votre avancée et, quand toutes les questions ont une réponse, un bilan s'affiche (« You got 1 of 2 right. »). Vos réponses sont enregistrées : chaque question reviendra plus tard sous forme de flashcard (voir « Réviser chaque jour avec les flashcards », une fois le cours validé), d'autant plus tôt que vous vous êtes trompé ; le message sous la correction indique dans combien de jours. Le serveur vérifie que la section est restée masquée : si vous la rouvrez pendant le quiz (par exemple dans un autre onglet), une bonne réponse est bien corrigée mais ne compte pas comme un rappel de mémoire (message **Correct, but the section was visible again…**) et ne repousse pas la flashcard correspondante. Il en va de même si la section est déjà ouverte dans un autre onglet quand vous démarrez le quiz : le message **This section is still open in another tab…** vous le signale ; fermez cet onglet (ou passez-y à une autre section) avant votre prochain quiz. Pas le temps ? Cliquez sur **Skip this quiz** : le quiz est passé (ce choix est enregistré) et ses questions vous seront reposées à votre prochaine visite de la section. Tant que vous n'avez ni terminé ni passé le quiz d'une section, le bouton **Next →** vous ramène au quiz au lieu de passer à la section suivante (tant que le quiz n'est pas commencé, le sommaire reste libre).
7. À la dernière section, un encadré vert indique que vous avez terminé le cours. Il affiche le **Lesson summary** (résumé de la leçon) : les 3 à 5 idées essentielles du cours entier, en anglais. Relisez-les (en essayant d'abord de vous les rappeler), puis cliquez sur **Take the exam →** (ou **Retake the exam →** pour un cours déjà validé), placé juste en dessous.
8. Cliquez sur **← Back to the roadmap** pour revenir au parcours.

### Page récapitulative des points clés

Le lien **All key takeaways** de l'en-tête du cours (ou **Review the key takeaways of every section →** à la dernière section) ouvre une page qui commence par le **Lesson summary** du cours puis regroupe les points clés de toutes les sections du cours, section par section. C'est l'outil idéal pour réviser avant l'examen ou plusieurs jours après :

1. Lisez le titre d'une section et essayez de vous rappeler ce qu'elle enseigne avant de lire ses points.
2. Si un point vous surprend, cliquez sur le titre de la section (par exemple **2. Variables and types**) pour la rouvrir.
3. En bas de page, **Take the exam →** mène à l'examen si toutes les sections ont été lues ; sinon, un message indique combien de sections restent à lire. Consulter cette page ne marque aucune section comme lue.
4. **← Back to the course** ramène à la page du cours.

Chaque section affichée est enregistrée comme la dernière section ouverte du cours (bouton **Continue** de la roadmap) et marquée comme lue. Ouvrir un cours disponible le marque comme commencé : sur la roadmap, sa pastille et celle de son étape passent à **In progress**. Le cours n'est validé (pastille **Validated**) qu'après la réussite de son examen.

L'adresse de la page contient la section affichée (par exemple `?section=3`) : recharger la page ou l'enregistrer en favori vous ramène à la même section.

Votre position de lecture est conservée : si vous rouvrez un cours plus tard (depuis la roadmap, un autre appareil ou un autre navigateur), il reprend à la dernière section que vous avez ouverte. Un bandeau **Welcome back: you are where you left off, in section N of M.** le signale ; le bouton **Start from the beginning** ramène à la première section. L'endroit où vous vous étiez arrêté DANS la section est aussi conservé, au paragraphe près (même sur un écran d'une autre largeur, par exemple en passant de l'ordinateur au téléphone, et même si le cours a été légèrement modifié entre-temps) : la page y redescend d'elle-même et le message **We scrolled back to where you stopped reading in this section.** le signale. Il est enregistré environ une seconde après chaque arrêt du défilement, et quand vous quittez la page.

Cas particuliers :

- Cours verrouillé (adresse saisie directement) : le message **This course is locked. Validate its prerequisite modules first.** s'affiche avec la liste des cours à valider, chacun suivi de son étape entre parenthèses (par exemple **NumPy and pandas (Python)**).
- Cours inconnu : message **Course not found.**
- Cours dont le contenu n'est pas encore rédigé (cas d'un cours nouvellement ajouté ; tous les cours actuels sont rédigés) : message **The content of this course is being written. Please come back soon.** (la durée affichée ne compte alors que l'examen).
- Problème de connexion au serveur : un bouton **Retry** permet de réessayer. Si la session a expiré, vous êtes renvoyé vers **Log in**, puis ramené au cours après connexion.

## Passer l'examen d'un cours

Chaque cours se termine par un court examen de 5 questions en anglais, qui confirme vos compétences. Il mélange trois types de questions : des questions à choix unique (une réponse à cocher), des affirmations vrai/faux (**True or false?** : cochez **True** ou **False**) et des questions à réponse courte (quelques mots à taper, par exemple un mot-clé Python ou le nom d'une notion). Les 5 questions sont tirées au hasard d'une banque d'au moins 15 questions par cours, et chaque passage comporte une question à réponse courte, une affirmation vrai/faux et 3 questions à choix ; l'ordre des questions et celui des réponses changent à chaque tentative ; les bonnes réponses ne sont connues que du serveur jusqu'à l'envoi  : chaque nouveau passage vous pose des questions différentes de la tentative précédente (la banque le permet), en commençant par celles que vous aviez ratées lors d'un passage plus ancien, puis celles que vous n'avez pas encore vues. La page l'indique (**Questions are drawn from a bank of 15…**).

L'examen ne s'ouvre qu'une fois **toutes les sections du cours lues** : chaque section affichée est marquée **Read** dans le sommaire. Tant qu'il reste des sections à lire, la fin du cours affiche **The exam unlocks once every section has been read (3/5 read so far).** au lieu du lien vers l'examen. Si vous ouvrez l'adresse de l'examen trop tôt, la page affiche **Read every section of the course before taking the exam.** avec la liste des sections restantes (chacune est un lien vers la section). Un cours déjà validé reste toujours accessible pour ses révisions.

1. À la fin du cours (toutes les sections lues), cliquez sur **Take the exam →**.
2. La page **Exam** rappelle le titre du cours et la règle de réussite : au moins 80 % de bonnes réponses (4 sur 5). Essayez de répondre de mémoire avant de relire le cours : c'est l'effort de rappel qui ancre les connaissances.
3. Les questions s'affichent **une par une**. Le haut de la page indique où vous en êtes (**Question 2 of 5 · 1/5 answered**) et une rangée de pastilles numérotées permet d'aller directement à n'importe quelle question (les pastilles des questions déjà répondues sont colorées). Les boutons **← Previous question** et **Next question →** passent à la question précédente ou suivante ; vous pouvez revenir modifier une réponse tant que vous n'avez pas envoyé.
4. Cochez une réponse pour chaque question à choix ou vrai/faux (toute la ligne de la réponse est cliquable ; au clavier, Tab atteint la question puis les flèches haut/bas changent de réponse, la réponse active étant entourée d'un cadre bien visible dans les deux thèmes, et la réponse choisie est surlignée) ; pour une question à réponse courte, tapez votre réponse dans le champ **Type your answer (a few words)** (les majuscules, les guillemets et un point final ne comptent pas). Le bouton **Submit my answers** apparaît sur la dernière question, ou dès que toutes les questions ont une réponse. Si une question est restée sans réponse, le message **Please answer every question.** s'affiche et la page revient sur cette question.
5. Les réponses sont corrigées par le serveur et le résultat s'affiche aussitôt dans un encadré : le statut du cours en évidence (**Course validated** en vert ou **Course not validated** en orange), votre score (par exemple **Passed — 4/5 (80%)**), le seuil de réussite (**Pass mark: 80%.**) et le nombre de questions ratées (**You missed 1 question: its correction is below.** ou **Every answer is correct.**). Si vous avez fait des erreurs, l'encadré liste aussi les **sections du cours à relire** (avec le nombre d'erreurs de chacune) : cliquez sur une section pour l'ouvrir directement.
   Toutes les questions sont ensuite affichées les unes sous les autres avec leur correction : **Correct.** (précédé d'une coche) ou **Incorrect.** (précédé d'une croix ; en français **Réponse juste.** / **Réponse fausse.**), **Your answer:** (la réponse que vous avez donnée), **Correct answer:** (la bonne réponse) et **Why:** (une courte explication qui rappelle l'essentiel). La bonne option est aussi surlignée en vert, entourée d'un trait plein et marquée d'une coche et de la mention **Correct answer** ; la vôtre, si elle était fausse, est surlignée en rouge, entourée d'un trait en pointillés et marquée d'une croix et de la mention **Your answer, incorrect** : juste et faux se distinguent ainsi sans les couleurs, et un lecteur d'écran lit ces mentions. Le bouton **Copy** des exemples de code des explications reste utilisable après la correction. Sous chaque question ratée, le lien **Review this in the lesson: 3. Control flow** (par exemple) ouvre la section du cours qui explique la notion. Tant qu'un expert n'a pas confirmé ce lien, la mention **(suggested automatically, not yet confirmed by an expert)** l'accompagne : la section a été choisie par l'équipe et vérifiée par des contrôles automatiques, mais pas encore relue par un spécialiste.
   La correction n'apparaît qu'après l'envoi de l'examen. Quand vous ouvrez une section depuis la correction (lien sous une question ou liste des sections à relire), le lien **← Back to my exam correction** apparaît en haut de la page du cours : il vous ramène à votre correction, telle que vous l'avez laissée (réponses, explications et liens), sans tirer un nouvel examen. Votre dernière correction est aussi conservée par le serveur : le même lien ouvert dans un autre onglet, sur un autre appareil ou après avoir fermé le navigateur la réaffiche avec les questions et explications telles qu'elles étaient quand vous avez répondu. Pour une tentative très ancienne (passée avant que l'application n'enregistre les questions posées), elles sont reconstituées au plus près de leur version d'alors et la mention **This attempt predates the saving of the questions asked…** signale qu'elles peuvent légèrement différer. Un nouvel examen n'est tiré que si vous cliquez sur **Try again**.
6. Examen réussi : le résultat s'ouvre sur une illustration de médaille et le message **Well done, exam passed!** (**Bravo, examen réussi !**), avec une courte animation (moins d'une seconde), supprimée si votre système demande de réduire les animations ; un examen non réussi n'affiche ni illustration ni animation. Le cours passe à **Validated** sur la roadmap. Si c'était le dernier cours d'une étape, les étapes débloquées sont indiquées (**Unlocked: Mathematics**, par exemple).
7. Examen non réussi (**Not passed yet**, moins de 80 %) : lisez les explications et relisez les sections proposées. Une nouvelle tentative n'est possible qu'après un délai réglé par l'exploitant (**30 minutes** par défaut) : l'écran d'examen l'annonce avant même de commencer (**If you do not pass, you can try again after 30 minutes.**), puis le message **You can try again in 30 minutes (at 14:52).** indique le temps restant (mis à jour chaque minute) et le bouton **Try again** reste grisé jusque-là. Une fois le délai écoulé, cliquez sur **Try again** : un nouveau tirage de questions s'affiche. Vous pouvez repasser l'examen autant de fois que nécessaire.
   Si vous revenez sur l'examen pendant ce délai, la page **Take a short break before your next attempt** affiche le temps restant et l'historique de vos tentatives ; à la fin du délai, le bouton **Start the exam** apparaît. Après une réussite, aucun délai ne s'applique.
8. Si vous avez ouvert l'examen dans deux onglets, seul le dernier ouvert peut être corrigé : en envoyant l'autre, un nouveau tirage s'affiche avec le message **This exam was reloaded in another tab or already checked…** ; répondez simplement aux nouvelles questions.

À chaque passage, l'ordre des questions et celui des réponses changent : il faut se souvenir de la notion, pas de la position de la bonne réponse. Après une tentative, les questions que vous avez ratées reviennent tout de suite, en premier, à la tentative suivante (au plus 2 sur 5 ; message **2 questions you missed last time come back first: answer them from memory to fix them.**) : c'est le rappel actif, qui ancre ce qui vous a échappé. Les autres questions sont différentes de la tentative précédente, pour vérifier que vous maîtrisez la notion et pas seulement la question déjà vue (sans question ratée à reposer : message **This attempt asks different questions from your last one.**). Si la banque d'un cours était trop petite pour l'éviter, la page indique combien de questions réussies de la dernière tentative reviennent. L'historique de toutes vos tentatives (date, score, réussite) reste affiché sur la page d'examen.

### Historique et révisions espacées

Chaque tentative est conservée. Sous le titre de l'examen, une ligne résume vos passages (par exemple **3 attempts · best 100% · last 60%**) et la date de la prochaine révision (**Next review: 3 December 2026**, ou **Review due now** si elle est arrivée). La liste **Your attempts** détaille ensuite les 10 dernières tentatives, de la plus récente à la plus ancienne : date et heure, score (par exemple **80% (4/5)**) et résultat (**passed** ou **not passed**).

Après une réussite, l'application vous propose de repasser l'examen plus tard (**Retake this exam on …**) : c'est la répétition espacée, qui ancre durablement ce que vous avez appris. Chaque révision réussie à la date prévue espace la suivante : 1 jour, puis 3, 7, 14, 30, 60 et enfin 120 jours. Repasser l'examen avant la date prévue ne compte pas comme une révision. Une révision ratée vous fait repartir au début : nouvelle révision le lendemain (le cours reste validé).

Quand des révisions sont dues, la roadmap affiche en haut une section **Time to review** : chaque cours concerné y figure avec votre dernier score et un lien direct vers son examen.

Un cours verrouillé n'a pas d'examen accessible : la liste des cours à valider d'abord s'affiche.

## Réviser chaque jour avec les flashcards

Les flashcards (cartes de révision) ancrent durablement les notions grâce à la répétition espacée : une carte bien connue revient de moins en moins souvent, une carte oubliée revient dès le lendemain.

1. Validez un cours (par son examen ou par le questionnaire de positionnement) : ses cartes rejoignent aussitôt votre paquet. Chaque carte reprend une question de l'examen du cours, avec sa réponse et une explication ; certains cours ont en plus des cartes rédigées spécialement.
   Les **points clés** de chaque section du cours deviennent aussi automatiquement des cartes, marquées **Key takeaway** : le recto donne le titre de la section et le point clé à trous (le terme de code masqué par `_____`, ou seulement le début de la phrase suivi de « … ») ; le verso donne le point clé complet et rappelle sa place dans le cours (**Key takeaway 2 of 4 from section 3**). Quand l'équipe pédagogique corrige un point clé, la carte est mise à jour sans perdre votre historique.
   Les questions de rappel auxquelles vous avez répondu en lisant le cours (**Quick quiz**) sont déjà programmées : une réponse juste compte comme **Good**, une erreur comme **Again** ; ces cartes reviennent à leur date et ne comptent pas comme nouvelles. Il en va de même des questions qui vous ont été posées à l'examen du cours : les nouvelles cartes d'un cours validé sont donc les questions de l'examen que vous n'avez pas encore vues, les cartes rédigées et les cartes de ses points clés.
   Pour ne pas être submergé (par exemple après un positionnement qui valide plusieurs cours d'un coup), au plus 20 nouvelles cartes par jour vous sont présentées (valeur réglée par l'exploitant) : les autres attendent les jours suivants et la page l'indique (**16 more new cards will join your reviews in the next days**). Les cartes à revoir ne sont jamais limitées.
2. Le tableau de bord (tuile **Cards to review**) et la roadmap (section **Flashcards**) indiquent le nombre de cartes à réviser aujourd'hui (par exemple **12 cards to review today**). La section de la roadmap apparaît dès qu'un cours de la roadmap est validé.
3. Cliquez sur **Start reviewing** (tableau de bord) ou **Start today's review** (roadmap) : la page **Daily review** annonce le nombre de cartes du jour et la durée estimée de la séance (**20 cards to review: about 9 min.** : 25 secondes par carte au départ ; dès que suffisamment de séances réelles ont été mesurées, l'estimation utilise le temps médian réellement passé par carte), puis présente une carte à la fois (**Card 1 of 12**), avec le cours d'origine. Une carte jamais révisée porte la mention **New**.
4. Lisez la question (recto, **Question**) et cherchez la réponse de mémoire, puis cliquez sur **Show answer** ou sur la carte : la carte se retourne et son verso (**Answer**) rappelle la question, puis donne la réponse et son explication.
   Pour aller plus vite au clavier : **Espace** ou **Entrée** retourne la carte, puis les touches **1** (Again), **2** (Hard), **3** (Good) et **4** (Easy) la notent ; le rappel des raccourcis est affiché sous la carte.
5. Évaluez-vous honnêtement avec l'un des quatre boutons ; chacun indique quand la carte reviendra :
   - **Again** : vous aviez oublié ; la carte repart du début (prochaine révision demain) ;
   - **Hard** : retrouvée avec difficulté ; l'intervalle grandit moins vite ;
   - **Good** : retrouvée après réflexion ;
   - **Easy** : retrouvée sans effort ; l'intervalle grandit plus vite.
6. La carte suivante s'affiche. Une carte notée **Again** ou **Hard** revient aussi à la fin de la séance du jour, marquée **Again today**, jusqu'à ce que vous la notiez **Good** ou **Easy** (ses boutons **Again** et **Hard** indiquent alors **today**) : ces répétitions ne changent pas sa date de prochaine révision. À la fin, un message récapitule le nombre de cartes révisées et la durée de la séance (**Session time: 8 min 00 s.**) ; cette durée est enregistrée pour ajuster l'estimation de tous les apprenants. Le compteur de la roadmap est mis à jour ; **All caught up: come back tomorrow.** s'affiche quand il ne reste rien à réviser.

Les cartes et les questions du **Quick quiz** s'affichent dans la langue choisie (français ou anglais). Une carte dont la version française n'existe pas encore s'affiche en anglais avec la mention **Contenu disponible en anglais uniquement**. Vous pouvez changer de langue pendant une séance : la carte affichée reste la même (retournée ou non), seuls ses textes changent ; vos notes, les dates de prochaine révision et votre série de jours d'apprentissage ne sont jamais modifiées par un changement de langue. Les liens reçus par email (confirmation, nouveau mot de passe) ouvrent l'application dans la langue de votre compte, y compris la page de connexion.

Quand l'équipe pédagogique réorganise ses questions d'examen (identifiant interne d'une question renommé), la carte correspondante garde votre historique de révision ; une carte retirée du programme disparaît simplement de vos séances.

Les intervalles suivent l'algorithme SM-2 : 1 jour après la première bonne réponse, 6 jours après la deuxième, puis l'intervalle précédent multiplié par un facteur de facilité propre à chaque carte (2,5 au départ, augmenté par **Easy**, diminué par **Hard** et **Again**). Une carte devient à réviser à minuit le jour prévu, à l'heure de votre navigateur (son fuseau horaire est envoyé automatiquement ; tant qu'il n'est pas connu, le fuseau réglé par l'exploitant, UTC par défaut). Si vous changez de fuseau (voyage), le nouveau ne s'applique qu'à partir de minuit dans l'ancien : la journée en cours se termine normalement et le nombre de nouvelles cartes du jour n'est pas remis à zéro plus tôt. La page de révision vous en prévient : un message indique le fuseau de votre appareil, le fuseau encore suivi et la date et l'heure (à votre heure) à partir desquelles le nouveau s'appliquera. Seules les cartes du jour sont présentées : une carte déjà révisée aujourd'hui (par exemple dans un autre onglet) est simplement passée. Les cartes proposées sont celles de la roadmap affichée.

### Recevoir un rappel quotidien par email

Pour garder votre série de jours et une pratique régulière, l'application peut vous envoyer un email chaque jour à l'heure de votre choix.

1. Ouvrez votre profil (lien **Profile** de la barre du haut, ou **Set a daily reminder** sous la série du tableau de bord, qui fait défiler la page jusqu'à la section), section **Daily reminder** (**Rappel quotidien**).
2. Cochez **Send me a daily reminder by email** (**M'envoyer un rappel quotidien par e-mail**).
3. Choisissez l'heure à partir de laquelle le rappel peut partir (**Send the reminder from**, de 00:00 à 23:00). Elle s'entend dans votre fuseau horaire, rappelé sous la liste (celui de votre navigateur, retenu lors de vos révisions).
4. Cliquez sur **Save my reminders** : le message **Your reminder preferences are saved.** confirme l'enregistrement. Pour arrêter les rappels, décochez la case puis enregistrez.

L'email rappelle votre série en cours (**You have studied 3 days in a row** / **Vous avez appris 3 jours d'affilée**, si vous en avez une). Si des cartes sont à réviser, il en indique le nombre avec un lien vers la page de révision et, si vous avez une leçon commencée et non validée, un lien pour la reprendre là où vous l'avez laissée (**Your lesson in progress is waiting for you too** / **Votre leçon en cours vous attend aussi**). Sinon, il vous propose votre prochaine leçon (**Pick up your lesson here** / **Reprenez votre leçon ici** : leçon en cours, ou prochain cours à commencer). Il contient aussi un lien pour **arrêter les rappels en un clic** et un lien vers votre profil pour changer l'heure. Il est rédigé dans la langue de votre compte. Règles d'envoi :

- au plus **un email par jour** ;
- **aucun email** si l'activité du jour est déjà faite (au moins une carte notée, une réponse au quiz de révision, une réponse au quiz de fin de section **Quick quiz**, un examen passé ou une section terminée), ou s'il n'y a rien à vous proposer (aucune carte à réviser et aucune leçon à suivre : parcours terminé) ;
- l'email part dans les minutes qui suivent l'heure choisie (vérification toutes les 10 minutes par défaut) ; s'il n'a pas pu partir à l'heure, il part plus tard dans la journée, jamais le lendemain.

La date du dernier rappel envoyé est affichée dans la section du profil. Les rappels sont désactivés tant que vous ne les avez pas activés.

#### Arrêter les rappels depuis l'email, sans se connecter

1. Dans un email de rappel, cliquez sur le lien sous **To stop these reminders in one click, without signing in** (**Pour ne plus recevoir ces rappels en un clic, sans vous connecter**).
2. La page **Stop review reminders** (**Arrêter les rappels de révision**) s'ouvre ; rien n'est encore changé. Cliquez sur **Stop the reminders** (**Arrêter les rappels**).
3. Le message **You will no longer receive review reminders.** confirme l'arrêt. Votre heure de rappel est conservée : pour reprendre les rappels, recochez la case dans votre profil.

Votre messagerie peut aussi proposer son propre bouton **Se désabonner** à côté de l'expéditeur : il a le même effet, immédiatement. Un lien modifié ou incomplet affiche un message d'erreur : désactivez alors les rappels depuis votre profil.

## S'entraîner avec le quiz de révision mixte

L'encadré des flashcards de la roadmap propose le bouton **Practise with a mixed quiz** (« S'entraîner avec un quiz mixte »). Il reste grisé tant que vous n'avez pas validé au moins 2 cours (par examen ou par le questionnaire de positionnement) ; un message indique combien de cours sont déjà validés.

1. Cliquez sur le bouton : le quiz réunit 10 questions prises dans les examens des cours que vous avez validés. Les cours où vos scores d'examen sont les plus faibles, et ceux où vous vous êtes le plus trompé lors de vos 10 dernières réponses à ce quiz, reçoivent plus de questions (chaque cours en reçoit au moins une), et les cours sont entremêlés (passer d'un sujet à l'autre aide à retenir plus longtemps). Le nom du cours d'origine est indiqué au-dessus de chaque question.
2. Répondez à une question puis cliquez sur **Check my answer** : la correction s'affiche aussitôt (bonne réponse et explication).
3. Une fois toutes les questions répondues, votre score s'affiche avec le **résultat par thème** (un thème par cours) : nombre de bonnes réponses et pourcentage. Un thème sous 60 % de bonnes réponses est marqué **To work on** (« À retravailler ») et placé en tête, avec le lien **Reread the key takeaways** vers les points clés du cours ; les autres sont marqués **Solid** (« Acquis »). **New quiz** tire de nouvelles questions.

Ce quiz est un entraînement : il ne change jamais le statut de vos cours (un cours validé le reste, même avec de mauvaises réponses) et ne compte ni pour vos examens ni pour vos flashcards (vos réponses servent seulement à choisir les questions des quiz suivants), mais une réponse compte comme un jour d'apprentissage dans votre série. Si vous changez la langue de l'interface pendant le quiz, les questions et les corrections sont réaffichées dans la nouvelle langue sans perdre vos réponses. Avec moins de 2 cours validés, la page vous invite d'abord à en valider d'autres.

## Le quiz de rappel de la semaine

Une fois par semaine, le tableau de bord vous propose un court quiz qui mélange des notions des modules que vous avez déjà validés, pour ne pas oublier les bases en avançant dans la roadmap. Il apparaît dès que vous avez validé au moins 2 modules (un module est validé quand tous ses cours le sont, par examen ou par le questionnaire de positionnement).

1. Sur le tableau de bord, dans l'encadré **Weekly recall quiz**, cliquez sur **Take this week's quiz**.
2. Le quiz contient 5 questions prises dans les examens des cours de vos modules validés, toujours d'au moins 2 modules différents. Le module et le cours d'origine sont indiqués au-dessus de chaque question.
3. Répondez à chaque question puis cliquez sur **Check my answer** : la correction et l'explication s'affichent aussitôt. Chaque question ne se répond qu'une fois ; vous pouvez quitter la page et revenir plus tard dans la semaine, vos réponses sont conservées.
4. Après la dernière question, le bilan affiche votre score et le score de chaque module. Un module noté **sous 60 %** retourne dans vos révisions : ses flashcards déjà révisées redeviennent à réviser dès aujourd'hui (elles repartent du début de la répétition espacée), et le bouton **Review my flashcards** vous y emmène. Un module à 60 % ou plus porte la mention **Well remembered.**
5. Le quiz est le même toute la semaine. Un nouveau quiz est proposé chaque lundi (date affichée : **Next quiz from …**) ; un quiz non terminé à la fin de la semaine est simplement remplacé.

Les semaines commencent le lundi, dans le fuseau horaire de votre compte. Chaque réponse compte comme un jour d'apprentissage ; le quiz ne compte pas pour vos examens. Si vous changez la langue de l'interface, les questions et les corrections se réaffichent dans la nouvelle langue sans rien perdre.

## Consulter le glossaire

Le glossaire rassemble les termes techniques employés dans les cours.

1. Depuis le tableau de bord, cliquez sur « Ouvrir le glossaire ».
2. La liste complète s'affiche par ordre alphabétique : pour chaque terme, le terme anglais (celui que vous retrouverez dans la documentation technique), son équivalent français et une courte définition dans la langue de l'interface.
3. Tapez quelques lettres dans « Rechercher un terme », en anglais ou en français (« gradient », « réseau de neurones ») : la liste se réduit au fur et à mesure ; majuscules et accents n'ont pas d'importance.
4. Si vous changez de langue (FR | EN), les définitions sont rechargées dans la nouvelle langue et votre recherche est conservée. Une définition qui n'existe qu'en anglais porte la mention « Contenu disponible en anglais uniquement ».
5. Pour apprendre un terme, cliquez sur « Ajouter à mes flashcards » sous sa définition : la mention « Dans mes flashcards » le remplace. Le terme apparaît dès votre prochaine séance de révision (recto : le terme anglais ; verso : sa définition en anglais ; explication : l'équivalent français), même si vous n'avez encore validé aucun cours.
6. Pour ne plus réviser un terme, cliquez sur « Retirer » à côté de la mention « Dans mes flashcards » : la carte quitte vos prochaines séances et le bouton « Ajouter à mes flashcards » revient. Si vous l'ajoutez de nouveau plus tard, sa révision reprend où elle en était. En cas d'échec, un message s'affiche et le terme reste dans vos flashcards : il suffit de réessayer.

### Les termes du glossaire dans les cours

Dans le texte d'un cours, les termes du glossaire sont surlignés (fond bleu clair, soulignement en pointillés) à leur première apparition dans chaque section. Dans une leçon en français, c'est le terme français lui-même qui est surligné (« réseau de neurones »), avec ou sans accents et au pluriel comme au singulier ; dans une leçon en anglais, le terme anglais. Un mot du glossaire employé dans un autre sens dans une leçon (par exemple « classe » au sens de catégorie dans les cours d'apprentissage automatique) n'y est pas surligné.

1. Survolez un terme surligné avec la souris, ou touchez-le sur un téléphone ou une tablette : une bulle affiche aussitôt (sans attente ni chargement) le terme anglais, son équivalent français et une courte définition en anglais simple (niveau B1 : une ou deux phrases courtes, mots courants).
2. Dans la bulle, « Ajouter à mes flashcards » ajoute le terme à vos révisions en un clic (« Retirer » l'en retire) ; « Ouvrir dans le glossaire » ouvre la page du glossaire sur ce terme.
3. Au clavier : la touche Tab atteint les termes surlignés ; Entrée ouvre la bulle et place le curseur sur son bouton ; Échap la ferme et revient au terme.
4. La bulle se ferme quand la souris la quitte, quand vous touchez ailleurs ou avec Échap. Elle ne vous fait jamais quitter le cours.

## Résoudre l'exercice de code d'un examen

Certains examens (aujourd'hui : **Python basics**, **Python data structures**, **Python OOP and modules**) proposent en plus un **exercice de code** : vous écrivez un petit programme Python, puis le serveur l'exécute et le vérifie avec des tests. L'exercice apparaît en bas de la page de l'examen, sous l'intitulé **Code exercise** ; il est accessible dans les mêmes conditions que l'examen (toutes les sections du cours lues).

1. Lisez l'énoncé (en anglais, ou en français si l'interface est en français) et la liste des **Tests** : chaque test porte un nom qui dit ce qu'il vérifie (par exemple « ignores case »). Le code des tests reste sur le serveur.
2. Écrivez votre code dans l'éditeur **Your Python code**, qui contient au départ un modèle à compléter. L'éditeur aide à indenter : **Tab** ajoute 4 espaces (ou indente toutes les lignes sélectionnées), **Maj+Tab** retire un niveau, **Entrée** garde l'indentation de la ligne (un niveau de plus après « : »), **Retour arrière** dans une indentation revient au niveau précédent. Pour quitter l'éditeur au clavier, appuyez sur **Échap** puis **Tab**. Le nombre de lignes et de caractères (20 000 au plus) est affiché sous l'éditeur.
3. Cliquez sur **Run the tests**. Votre code est exécuté dans un bac à sable isolé du serveur, **10 secondes au plus**.
4. Le résultat indique le **nombre de tests réussis sur le total** (**Tests passed: 3 / 5**) et, pour chaque test, **Passed** ou **Failed** avec la raison de l'échec (par exemple « grade(50) should return 'pass' »). Une erreur dans votre code (faute de syntaxe, exception) est affichée telle quelle ; ce que votre code a affiché avec `print()` est consultable sous **What your code printed**.
5. Corrigez et relancez autant de fois que nécessaire : votre **meilleur score** est conservé et votre dernier code est repris quand vous revenez sur l'examen. **Start again from the template** remet le modèle de départ.

### Exécuter son code et lire la console

Pour expérimenter avant de lancer les tests, cliquez sur **Run** (**Exécuter**) : votre code est exécuté tel quel, sans note ni enregistrement, et ce qu'il produit s'affiche dans la **Console** sous l'éditeur.

1. Pendant l'exécution, le bouton affiche **Running your code…** (**Exécution de votre code…**) avec un indicateur de chargement et ne peut pas être cliqué une seconde fois : un double clic ne lance qu'une exécution.
2. La console indique le résultat en une phrase (par exemple **Your program ran without errors.**) puis montre deux onglets : **Output (stdout)** (**Sortie**), ce que `print()` affiche, et **Errors (stderr)** (**Erreurs**), les messages d'erreur. Les flèches gauche et droite du clavier passent d'un onglet à l'autre. Les accents et les emoji s'affichent tels quels.
3. Si votre code contient une erreur, la console l'explique sans quitter la page : le type de l'erreur Python (par exemple `SyntaxError` ou `ZeroDivisionError`), la **ligne** de votre code concernée et le message de Python ; l'onglet **Errors (stderr)** s'ouvre avec la trace complète.
4. Les autres cas ont chacun leur message, dans la langue choisie : programme arrêté au bout de **10 secondes** (boucle sans fin), mémoire dépassée, sortie trop longue (la sortie est **tronquée** : seul le début est montré, avec la mention **sortie tronquée** / **output truncated**), service d'exécution occupé (réessayez dans quelques secondes) ou indisponible (vous pouvez continuer à écrire votre code ; l'énoncé, l'éditeur et les boutons **Copier** restent utilisables).
5. Limites : un code vide ou de plus de **20 Ko** est refusé avec un message, sans être envoyé ; au-delà de **10 exécutions par minute**, le message indique combien de secondes attendre avant la suivante. Une exécution refusée parce que le service est occupé ou indisponible ne compte pas dans ces 10.

Bon à savoir :

- Un programme qui tourne trop longtemps (boucle sans fin) est arrêté au bout de 10 secondes : **Your program was stopped after 10 seconds**.
- Le bac à sable n'a ni réseau ni accès aux fichiers du serveur, et ne peut pas lancer d'autres programmes : une tentative est refusée (le test échoue avec un message « Blocked by the sandbox »). Seuls les modules courants de la bibliothèque standard sont disponibles (`math`, `collections`, `itertools`, `re`, `json`, `random`, `statistics`, `dataclasses`…) ; vous pouvez créer et lire des fichiers dans votre dossier de travail temporaire.
- Le score de **Run the tests** est un entraînement : il ne change pas la validation du cours. Seul le bouton **Validate** (ci-dessous) enregistre une réussite.
- Si le bac à sable est indisponible, la page l'indique (**Code cannot be run at the moment**) ; vous pouvez écrire votre code et réessayer plus tard. Une seule exécution à la fois par apprenant.
- Le bouton **Run** utilise le moteur d'exécution isolé (un conteneur neuf et jetable par exécution, avec numpy, pandas et scikit-learn) ; **Run the tests** passe encore par le bac à sable (voir `08-audit-exercice-pratique.md`).

### Valider son code avec les tests cachés

Quand l'administrateur a ajouté des **tests cachés** à l'exercice, un bouton **Validate** (**Valider**) apparaît à côté de **Run** ; il indique combien de tests cachés seront exécutés. Sans test caché, il n'y a pas de bouton **Validate**.

1. Cliquez sur **Validate** : votre code est exécuté avec les tests cachés dans le moteur d'exécution isolé (2 secondes au plus par test, 10 secondes en tout). Le bouton affiche **Validating your code…** et ne peut pas être cliqué une seconde fois.
2. Le résultat liste chaque test avec son intitulé (dans votre langue, ou en anglais avec la mention **Contenu disponible en anglais uniquement** s'il n'est pas traduit), une icône et le texte **Passed**/**Réussi** ou **Failed**/**Échoué**, et pour un échec le type d'erreur seulement (assertion non vérifiée, exception, délai dépassé, mémoire dépassée) : le contenu des tests et les valeurs attendues restent secrets.
3. Si tous les tests réussissent, votre réussite est enregistrée une seule fois et le cours est validé (il compte dans le tableau de bord et débloque les modules suivants, comme un examen réussi) ; la date de réussite s'affiche ensuite sous l'exercice. Valider de nouveau ne change rien.
4. Une erreur de syntaxe, une exception au chargement, une boucle sans fin ou un dépassement de mémoire font échouer les tests avec un message dans votre langue ; votre progression n'est pas modifiée. Un programme qui imprime lui-même un faux « réussi » n'est pas cru.
5. Si le service d'exécution est indisponible, **Validate** est désactivé avec un message ; l'énoncé reste lisible et **Check again** (**Vérifier à nouveau**) relit son état. **Validate** partage la limite de 10 exécutions par minute de **Run**.

## Administrer la banque d'examen (administrateurs)

Cette partie ne concerne que les administrateurs : les comptes désignés par l'exploitant (variable `ADMIN_EMAILS`) et ceux à qui un administrateur a accordé le rôle depuis cette page. Pour eux, un lien **Admin** apparaît dans la barre du haut (après une nouvelle connexion si le droit vient d'être accordé). La page comporte six parties.

1. **Edits to report in the reviewed exam files** : les questions d'examen qui diffèrent aujourd'hui de leur fichier relu (corrigées en base ou rétablies lors d'un arbitrage), avec les champs modifiés. **Open** charge la question dans l'éditeur. **Download the export** télécharge le fichier `exam-edits.json` à transmettre à l'équipe pédagogique, qui le reporte dans les fichiers relus avec la commande affichée (`course-review.py adopt`).
2. **Merge conflicts to settle** : quand une nouvelle version d'un fichier d'examen modifie le même champ qu'une correction faite en base, la version du fichier est appliquée et le conflit apparaît ici. Pour chaque champ, les deux versions sont affichées côte à côte : cochez celle à garder (**Reviewed file** par défaut, ou **Database edit**), puis cliquez sur **Apply my choices**. **Dismiss** écarte le conflit en gardant le fichier. Si la question a encore changé depuis, le conflit ne peut plus qu'être écarté (un message l'indique).
3. **Edit a question** : saisissez l'identifiant du cours et celui de la question, puis **Load**. La question s'affiche au format des fichiers d'examen ; modifiez-la puis **Save this version**. Une question incohérente (bonne réponse absente des options, explication vide…) est refusée avec la raison ; si quelqu'un l'a modifiée entre-temps, rechargez-la. Chaque version enregistrée est conservée : la liste **Journaled versions** les montre de la plus récente à la plus ancienne, et **Load this version in the editor** permet de revenir à l'une d'elles.

4. **Expert review: true/false statements, section links and recall questions** : la relecture que seul un expert humain peut faire. Saisissez éventuellement l'identifiant d'un cours (vide = tous), puis **Show the items to confirm**. Chaque élément en attente s'affiche avec ce qu'il faut vérifier : pour une affirmation vrai/faux, l'affirmation, la réponse donnée comme juste et l'explication ; pour un lien, la question et la section du cours vers laquelle l'apprenant est renvoyé ; pour une question de rappel de fin de section, la section, la question, ses choix, la réponse donnée comme juste et l'explication (à vérifier : on peut y répondre avec la seule section, une seule réponse juste, distincte des questions de l'examen, explication exacte, anglais britannique). Cochez la case d'un élément quand vous l'avez vérifié (décochez-la pour revenir en arrière) : votre confirmation est enregistrée aussitôt, à votre nom. Si l'élément a changé entre-temps, la liste se recharge et un message vous le signale. **Download my confirmations** télécharge la fiche `expert-confirmations.md` de vos confirmations, que l'équipe pédagogique inscrit dans le registre de relecture avec la commande affichée (`course-review.py confirm`) : ce n'est qu'à ce moment que les liens confirmés perdent la mention « suggested automatically » chez les apprenants. Les questions de rappel proposées sont celles que voient les apprenants : une question créée ou modifiée en ligne porte la mention « Created or edited online » ; **Download the online recall edits** télécharge `recall-edits.json` (banques de rappel modifiées en ligne et absentes des fichiers livrés ; le nombre de cours concernés s'affiche, rien n'est téléchargé s'il n'y en a aucun), que l'équipe pédagogique reporte dans les fichiers avec la commande affichée (`course-review.py adopt-recall`) avant d'inscrire les confirmations.
5. **Administrators** : **Show administrators** liste les administrateurs ; ceux désignés par l'exploitant portent la mention « set by the operator » et ne peuvent pas être retirés ici. Pour donner le rôle à un compte existant, saisissez son email puis **Make administrator** (le compte doit déjà exister ; la personne voit le lien **Admin** à sa prochaine connexion). **Remove the role** retire le rôle accordé (pas le vôtre).
6. **Public address of the email links** : **Show the address of the links** affiche l'adresse utilisée dans les liens des emails (vérification, nouveau mot de passe) et celle de la page que vous consultez. Si les liens désignent la machine du serveur (`localhost` : un message rouge le signale), ils ne s'ouvrent pas ailleurs et les apprenants doivent coller le code de l'email. Cliquez alors sur **Use the address of this page** : les emails suivants pointent vers l'adresse sous laquelle vous utilisez l'application. **Go back to APP_PUBLIC_URL** revient à l'adresse fixée par l'exploitant.
7. **Flashcard session times** : **Show the measured times** affiche le temps prévu par carte montré aux apprenants (mesuré sur de vraies séances, ou hypothèse par défaut de 25 secondes tant que les mesures sont trop peu nombreuses), le nombre de séances, d'apprenants et de cartes mesurées sur les 30 derniers jours, le temps médian par carte et la part des séances d'au moins 20 cartes terminées en moins de 10 minutes. Les durées sont mesurées par le serveur (du premier recto affiché à la dernière note enregistrée), pas par le navigateur. L'écran rappelle aussi les règles appliquées (nombre minimal de séances et d'apprenants, temps par carte au-delà duquel une séance est écartée : réglables par l'exploitant) et, dès qu'il y a assez de mesures, le plafond par carte que suggèrent les données, pour juger si ces règles doivent être revues. Tant que personne ne les a revues, un bandeau jaune le signale. Pour les revoir : comparez-les aux mesures, modifiez si besoin les trois champs (séances prouvées minimum, apprenants minimum, plafond par carte en secondes ; **Use the suggested ceiling** reprend le plafond suggéré), puis cliquez sur **Apply these rules** : elles s'appliquent aussitôt au temps prévu affiché aux apprenants et l'écran indique qui les a revues, quand, et sur combien de séances. **Back to the configured rules** revient aux valeurs de la configuration.

Une question corrigée depuis cette page met aussitôt à jour la flashcard correspondante des apprenants.

Un apprenant qui n'est pas administrateur ne voit pas ce lien et l'adresse `/admin` le ramène à la roadmap.

Sur téléphone, les pages d'administration restent lisibles sans défilement horizontal : le tableau d'un conflit devient une carte par champ, chaque valeur précédée du nom de sa colonne (**Field**, **Reviewed file (current)**, **Database edit**), et les listes passent à la ligne.

## Gérer le contenu pédagogique (administrateurs)

Depuis la page **Admin**, le lien **Manage steps, courses, exams and flashcards** ouvre l'écran **Learning content**. Il permet de faire évoluer la roadmap sans intervention technique. Il est réservé aux administrateurs : un apprenant qui saisit l'adresse `/admin/content` est ramené à la roadmap, et le serveur refuse ses demandes.

L'écran liste les étapes de la roadmap (un sélecteur apparaît s'il y a plusieurs roadmaps) et, pour chacune, ses cours avec leur état : **Published** (visible des apprenants) ou **Not published** (invisible). « No exam yet » signale un cours sans examen. Chaque étape (module) porte son propre état de publication : **Module published** ou **Module withdrawn**. Une étape sans aucun cours publié porte en plus la mention « Hidden from learners » : les apprenants ne la voient pas. Chaque cours porte aussi son indicateur de traduction : **Fully translated into French**, ou le nombre de textes français manquants (« 3 French texts missing ») ; il compte le titre, le résumé, le contenu, chaque texte de l'examen et des questions de rappel (énoncé, choix, explication, réponses acceptées) et les flashcards écrites.

Un cours s'enregistre d'abord en brouillon (**Not published**), se modifie autant que nécessaire, puis se publie avec **Publish** ; la publication est refusée tant que son examen compte moins de 15 questions. Modifier ensuite le cours ou son examen ne touche pas aux examens déjà passés : chaque apprenant retrouve son score et sa correction tels qu'ils étaient au moment où il a répondu.

### Saisir le contenu en anglais et en français

Chaque texte du contenu se saisit dans les deux langues, côte à côte : à gauche **English** (la référence, obligatoire), à droite **French (optional)** (sur un téléphone, le français passe sous l'anglais). Une mention **French missing** signale un texte dont le français est vide : l'anglais sera servi aux apprenants qui ont choisi le français, avec la mention « Contenu disponible en anglais uniquement ».

- Ce qui ne dépend pas de la langue se saisit **une seule fois** : identifiants, étape, prérequis, type de question, identifiants des choix, bonne réponse, section liée, et le code des exemples (le français reprend exactement les mêmes blocs de code).
- Le contenu français d'un cours garde la même structure que l'anglais : mêmes sections `## `, les titres `### Lesson summary` et `### Key takeaways` laissés en anglais, le même nombre de points et les mêmes blocs de code. Les termes techniques de l'IA sont suivis de leur nom anglais entre parenthèses à leur première apparition, par exemple « surapprentissage (overfitting) ».
- **La publication reste possible avec l'anglais seul** : un texte français manquant est signalé, jamais bloquant.
- **La publication est refusée si la version française ne correspond pas à l'anglais** (sections ou points en nombre différent, code différent, choix ou bonne réponse différents) : le message cite l'identifiant fautif, par exemple `course:python-basics: 4 sections in English, 3 in French` ou `exam:python-basics/types: 4 choices in English, 5 in French`. Une version française qui ne correspond pas est gardée dans l'éditeur pour être corrigée, mais n'est pas servie ; pour un cours déjà publié, elle est refusée à l'enregistrement.
- Modifier seulement le français (ou seulement l'anglais) garde l'autre langue telle quelle ; l'historique des questions n'enregistre qu'une nouvelle version, et une mise à jour de l'application qui change l'autre langue s'y ajoute sans conflit.

### Créer ou modifier une étape

1. Cliquez sur **New step** (ou **Edit the step** sur une étape existante).
2. Saisissez l'identifiant (lettres minuscules, chiffres et tirets ; il ne pourra plus changer), le titre et la description (en anglais et en français côte à côte).
3. Choisissez les étapes à valider d'abord : par défaut **The previous step** ; décochez-la pour cocher vous-même les étapes requises (seules les étapes antérieures sont proposées ; aucune case cochée = étape ouverte dès le départ).
4. Cliquez sur **Save**. Une nouvelle étape est ajoutée à la fin de la roadmap et reste masquée tant qu'elle n'a pas de cours publié. **Delete the step** supprime une étape créée ici, sans cours, qu'aucune autre étape ne requiert.

Publier ou retirer un module :

1. Sur la ligne de l'étape, cliquez sur **Withdraw the module** : l'étape et tous ses cours disparaissent pour les apprenants (leur progression, leurs tentatives et leurs flashcards sont conservées) ; les autres étapes qui l'exigeaient ne l'exigent plus tant qu'elle est retirée. Les cours gardent leur propre état (**Published** ou **Not published**).
2. Pour la remettre en ligne, cliquez sur **Publish the module**. Un module ne se publie qu'avec au moins un cours publié ; sinon le message « Publish at least one course of this module first. » s'affiche.
3. L'état du module est conservé au redémarrage de l'application.

### Créer, prévisualiser et publier un cours

1. Sur l'étape voulue, cliquez sur **New course in this step** (ou **Edit** sur un cours existant).
2. Saisissez l'identifiant, l'étape, puis le titre, le résumé et le contenu en Markdown, en anglais et (facultatif) en français côte à côte : le texte commence par `### Lesson summary` suivi de 3 à 5 points (résumé de la leçon, obligatoire), puis chaque section commence par `## Titre` et se termine par `### Key takeaways` suivi de 3 à 5 points (voir `05-redaction-des-cours.md`).
3. Cliquez sur **Preview** : les sections s'affichent comme les verront les apprenants (texte, code, formules, encadré des points clés), avec les durées de lecture et de pratique. Un contenu mal découpé (section trop longue, points clés ou résumé de leçon absents…) est signalé avec la raison.
4. Cliquez sur **Save**. Un nouveau cours (une leçon) est enregistré en **brouillon** (non publié) : les apprenants ne le voient pas, et vous pouvez le reprendre et l'enregistrer autant de fois que nécessaire avant de le publier.
5. Préparez l'examen (ci-dessous). Tant qu'il n'existe pas, le bouton **Publish** est désactivé et la raison est affichée dans la langue de l'interface (« A course cannot be published without an exam. » / « Un cours ne peut pas être publié sans examen. ») ; il l'est aussi tant que la banque compte moins de 15 questions (« A course cannot be published until its exam bank has at least 15 questions. »). Les raisons sont retraduites si vous changez de langue. Un module (étape) n'apparaît aux apprenants qu'avec au moins un cours publié : il compte donc toujours au moins 15 questions d'examen (règle « au moins 10 questions » respectée avec marge).
6. Cliquez sur **Publish** : le cours apparaît aussitôt dans la roadmap des apprenants. **Unpublish** le retire (la progression des apprenants est conservée et réapparaît s'il est republié). **Delete the course** supprime un cours créé ici et non publié, avec son examen et ses flashcards ; un cours livré avec l'application se dépublie seulement.

Un cours modifié ici n'est plus remplacé par la version livrée avec l'application lors des mises à jour : c'est la version de l'écran qui fait foi. Un cours ajouté ici se place après les cours livrés de son étape, même si une mise à jour en ajoute d'autres.

### Revenir à la version livrée

Quand une mise à jour de l'application apporte une nouvelle version d'une étape ou d'un cours que vous avez modifié ici, elle n'est pas appliquée : la mention **Newer file** apparaît à côté de l'élément, et l'éditeur l'explique. Un élément modifié dans une ancienne version de l'application (qui ne notait pas la version livrée de départ) prend la version livrée actuelle comme point de départ : il n'est pas signalé à tort, et seules les mises à jour suivantes le sont.

1. Ouvrez le cours (**Edit**) ou l'étape (**Edit the step**).
2. Cliquez sur **Go back to the delivered file**, puis confirmez.
3. Le cours reprend son titre, son résumé, son contenu et sa place livrés, il redevient publié, et son examen redevient exactement l'examen livré : les questions retirées reviennent, les questions modifiées reprennent leur texte livré, les questions ajoutées ici sont retirées (toutes ces versions restent consultables dans l'historique des questions de l'écran **Admin**). Les flashcards écrites ici pour ce cours sont supprimées. Une étape reprend son titre, sa description et ses prérequis livrés.

Une question d'examen livrée que vous retirez ici ne revient plus lors des mises à jour ; seule cette reprise (ou un nouvel ajout dans l'examen) la remet.

### Saisir les tests cachés d'un exercice pratique

Pour un cours qui a un exercice de code, l'éditeur du cours propose en bas la partie **Hidden tests** (**Tests cachés**). Ces tests prouvent qu'un apprenant maîtrise la compétence ; ils ne sont jamais montrés aux apprenants (ni leur nom, ni leur code).

1. Cliquez sur **Edit the hidden tests of the exercise**. Le titre de l'exercice et les tests déjà montrés aux apprenants sont rappelés. Pour un cours sans exercice, le message **This course has no practical exercise.** s'affiche.
2. **Add a hidden test** ajoute une carte à compléter :
   - **Technical name** : nom unique dans l'exercice, en lettres minuscules, chiffres et tirets bas (par exemple `empty_text`) ;
   - **Label** : libellé en anglais (obligatoire) et en français (facultatif : l'anglais est utilisé tant qu'il manque ; un badge compte les libellés sans français) ;
   - **Python code** : une fonction `test_…` qui utilise `assert`, en police à chasse fixe ; le code n'est jamais traduit.
3. **Move up** / **Move down** changent l'ordre, **Remove** supprime un test.
4. **Save** enregistre toute la liste. Un test sans nom, sans libellé anglais, sans code, dont le code ne définit pas de fonction `test_…` avec `assert`, ou qui reprend le nom ou le code d'un autre test est refusé : le message s'affiche sous le champ concerné, dans la langue de l'interface. Si un autre administrateur a modifié la liste entre-temps, l'enregistrement est refusé et la liste à jour est rechargée.

### Faire évoluer le glossaire

En bas de l'écran **Learning content**, la partie **Glossary** permet d'ajouter des termes au glossaire ou de modifier ceux qui sont livrés, sans nouvelle version de l'application.

1. Cliquez sur **Manage the glossary** : tous les termes s'affichent avec leur provenance : **Shipped** (livré, inchangé), **Edited online** (livré puis modifié ici) ou **Added online** (ajouté ici). Le champ de recherche filtre la liste en anglais ou en français ; un badge signale une définition française manquante.
2. **New term** ouvre le formulaire : formes anglaises, une par ligne (la première est le terme affiché ; les autres, par exemple le pluriel ou l'orthographe américaine, sont aussi reconnues dans les cours), formes françaises (même principe), définition anglaise (obligatoire) et définition française (facultative ; l'anglaise est montrée tant qu'elle manque). **Save** l'enregistre : le terme apparaît aussitôt dans le glossaire, dans les infobulles des cours qui l'emploient, et les apprenants peuvent l'ajouter à leurs flashcards.
3. **Edit** modifie un terme livré ou ajouté. La première forme anglaise identifie le terme et ne peut pas changer (pour renommer un terme, ajoutez-en un nouveau).
4. Un terme ajouté ici se retire avec **Remove** ; un terme livré modifié revient à sa version livrée avec **Back to the file**. Un terme livré inchangé ne peut pas être retiré.

5. Chaque terme ajouté ou modifié ici porte le badge **Review pending** tant qu'un expert ne l'a pas relu : **Review** ouvre la liste des quatre points (définition française correcte, même sens que l'anglaise, termes français consacrés, anglais britannique correct) ; cochez-les tous puis **Record my review** : le badge devient **Reviewed by …**. Toute nouvelle modification du terme demande une nouvelle relecture. En diffusion publique (`CONTENT_REQUIRE_HUMAN_REVIEW=true`), un terme non relu n'est pas montré aux apprenants (badge **Not served yet** ; la version livrée reste servie).

Les messages d'erreur s'affichent sous le champ concerné : forme déjà employée par un autre terme, terme déjà présent, forme répétée, texte trop long, définition anglaise incorrecte (le même contrôle que pour les définitions livrées : anglais britannique cohérent, pas de mot français ni d'accent, fautes courantes ; le message cite le problème), définition anglaise trop difficile (elle doit rester en anglais simple, niveau B1 : deux phrases au plus, 25 mots au plus par phrase, 30 en tout, deux mots longs au plus hors termes du glossaire, ni mot soutenu comme « thereby », ni abréviation « e.g. »/« i.e. », ni code). Les fichiers livrés ne sont jamais modifiés par cet écran, et le contrôle des termes techniques des leçons françaises (terme anglais entre parenthèses) ne porte que sur le glossaire livré.

### Relire un cours écrit ou modifié ici

Les cours livrés sont relus et contrôlés avant chaque version ; ceux dont le contenu est écrit ici doivent l'être depuis l'écran. Tant que ce n'est pas fait, les apprenants voient que le cours n'a pas encore été relu par un expert. La partie **Editorial review** de l'éditeur :

1. Le contrôle d'anglais des cours livrés s'applique automatiquement : l'éditeur liste sous le formulaire (et dans l'aperçu) les textes qui ne passent pas (lettres accentuées ou mots d'une autre langue, trop peu de mots anglais, fautes fréquentes, mot répété, « a/an », mélange d'orthographes britannique et américaine), pour le titre, le contenu, l'examen et les flashcards écrites ici. Tant qu'il en reste, **Publish** est désactivé ; un cours déjà publié refuse d'enregistrer un texte qui ne passe pas.
2. Pour la grammaire et le style, **Download for the language check** télécharge le cours ; l'exploitant lance `python3 scripts/online-content-check.py <cours>.export.json` (vérification de l'anglais britannique par LanguageTool) et corrige le cours ici si des alertes apparaissent.
3. Cochez les six points (anglais vérifié, exactitude technique, accord avec le résumé, points clés et rappel utiles, examen juste, texte original) puis **Record my review**.

La relecture ne vaut que pour la version relue : toute modification du contenu ou de l'examen la retire. Si l'exploitant exige une relecture humaine (`CONTENT_REQUIRE_HUMAN_REVIEW`), un cours écrit ici ne peut être publié qu'une fois relu, et un cours publié doit être dépublié avant de changer de contenu ou d'examen, y compris question par question depuis l'écran **Admin** (la modification est refusée, le cours reste publié).

### Préparer l'examen d'un cours

La partie **Exam** de l'éditeur montre chaque question avec, une seule fois, son identifiant, son type, sa bonne réponse et sa section, puis son énoncé, ses choix, ses réponses acceptées (une par ligne, la première est montrée comme réponse attendue) et son explication en anglais et en français côte à côte. Le compteur au-dessus des questions indique le nombre de textes français manquants. Pour ajouter ou retirer des questions ou des choix, ouvrez **Edit as JSON (add or remove questions and options)** : les questions y sont au format des fichiers d'examen (liste JSON, variante française dans `fr`). Pour un cours sans examen, **Use the template** remplit un modèle à compléter qui a exactement la taille minimale publiable fixée par le serveur (aujourd'hui quinze questions : treize questions à choix, une affirmation vrai/faux, une réponse courte). L'examen est servi dès 3 questions, mais le cours ne peut être publié qu'avec une banque d'au moins 15 questions ; chaque passage en tire 5. **Save** enregistre l'examen entier : une question incohérente (bonne réponse absente des options, explication vide…) est refusée avec la raison ; si quelqu'un a modifié l'examen entre-temps, il est rechargé. Un cours publié garde toujours un examen valide ; **Delete the exam** n'est proposé que pour un cours non publié.

### Modifier les questions de rappel d'un cours

Les questions de rappel sont posées juste après la lecture d'une section (jamais à l'examen). La partie **End-of-section recall questions** de l'éditeur les rend modifiables sans nouvelle version de l'application :

1. Cliquez sur **Edit the recall questions**. L'écran indique d'où vient la version servie (**Delivered file version** ou **Edited online**), le nombre de questions et les sections du cours (numéro et titre).
2. Modifiez les questions dans les deux langues côte à côte (comme pour l'examen), ou la liste JSON (**Edit as JSON**) pour en ajouter ou en retirer : chaque question a un identifiant (lettres minuscules, chiffres, tirets), le numéro de sa `section`, un énoncé, puis soit des options et l'identifiant de la bonne (`correctOptionId`), soit `"type": "TRUE_FALSE"` et `"correctOptionId": "true"` ou `"false"`, et une explication.
3. Cliquez sur **Save**. Une liste incohérente est refusée avec la raison : identifiant en double, section qui n'existe pas dans le cours, énoncé repris d'une question de l'examen, bonne réponse absente des options… Pour un cours publié, les textes doivent aussi passer le contrôle d'anglais. Si quelqu'un a modifié les questions entre-temps, elles sont rechargées. Une liste vide retire toutes les questions de rappel du cours.
4. Les apprenants voient aussitôt la nouvelle version, et les flashcards de rappel suivent.

Chaque version (livrée ou enregistrée ici, avec son auteur) est conservée : **Show the history** les liste de la plus récente à la plus ancienne et **Copy into the editor** recopie une ancienne version dans l'éditeur (à enregistrer ensuite). Une fois modifiées ici, les questions ne sont plus remplacées par une mise à jour de l'application ; si une mise à jour en apporte une nouvelle version, un message l'indique et **Revert to the delivered file** la reprend. **Go back to the delivered file** (reprise de tout le cours) reprend aussi les questions de rappel livrées.

### Gérer les flashcards d'un cours

Chaque question de l'examen est déjà une flashcard (« from the exam »), de même que chaque point clé des sections du cours (« from the key takeaways », mis à jour dès que le contenu du cours est enregistré). La partie **Flashcards** liste toutes les cartes du cours et permet d'en ajouter : recto (question), verso (réponse) et explication facultative, chacun en anglais et en français côte à côte, puis **Save** ; une carte sans recto ou verso français porte la mention **French missing**. Les cartes écrites ici (« written here ») se modifient (**Edit**) ou se suppriment (**Delete**) ; les apprenants les révisent une fois le cours validé. Une carte supprimée disparaît des révisions.

## Messages d'erreur possibles

| Message affiché | Signification | Que faire |
|---|---|---|
| Email is required. | Le champ email est vide. | Saisir votre adresse email. |
| Please enter a valid email address. | L'adresse n'a pas un format valide. | Vérifier l'adresse (ex. `nom@exemple.com`). |
| Password is required. | Le mot de passe est vide. | Saisir un mot de passe. |
| Password must contain at least 12 characters, including a letter and a digit. | Le mot de passe est trop faible. | Allonger le mot de passe et y ajouter une lettre et un chiffre. |
| Password must not exceed 72 characters. | Le mot de passe est trop long. | Choisir un mot de passe plus court. |
| Too many sign-up or email requests from your network. Please try again in N minutes. | Trop de créations de compte ou de renvois du lien de confirmation ont été demandés depuis votre réseau (10 par heure au plus, au total). | Attendre le délai indiqué, puis recommencer. |
| Please confirm your email address before signing in. Check your inbox for the verification link. | Le mot de passe est correct mais l'adresse email n'a pas encore été confirmée. | Cliquer sur le lien reçu par email, ou sur **Resend the confirmation email**. |
| This password reset link is invalid or has expired. | Le lien de réinitialisation a déjà servi, a expiré (1 heure) ou a été remplacé par un lien plus récent. | Redemander un lien avec **Request a new link** (page **Forgot your password?**). |
| This verification link is invalid or has expired. | Le lien de confirmation a déjà servi, a expiré (24 heures par défaut) ou a été remplacé par un lien plus récent. | Demander un nouveau lien avec **Resend the confirmation email**, ou se connecter si l'adresse est déjà confirmée. |
| Invalid email or password. | Connexion refusée : email inconnu ou mot de passe faux. | Vérifier l'email et le mot de passe. |
| Too many failed login attempts. Your account is locked, try again in 15 minutes. | 5 tentatives de connexion ont échoué d'affilée depuis ce réseau : le compte y est bloqué temporairement. | Attendre la durée indiquée, puis réessayer avec le bon mot de passe. |
| Too many failed login attempts from your network, try again in 15 minutes. | Trop de connexions ont échoué depuis ce réseau, tous comptes confondus. | Attendre la durée indiquée. |
| Invalid or missing CSRF token. | Le contrôle de sécurité d'une action a échoué (cookies du navigateur bloqués ou effacés). | Recharger la page ; autoriser les cookies pour l'application. |
| Your password no longer meets our security rules. Please choose a new one to continue. | Votre mot de passe date d'avant la règle actuelle (12 caractères minimum). | Choisir un nouveau mot de passe sur la page qui s'ouvre (voir « Se connecter »). |
| The two passwords do not match. | La confirmation du nouveau mot de passe diffère. | Saisir deux fois le même mot de passe. |
| The new password must be different from the current one. | Le nouveau mot de passe est identique à l'ancien. | Choisir un autre mot de passe. |
| Please answer every question. | Une question de l'examen est restée sans réponse. | Répondre à toutes les questions puis cliquer sur **Submit my answers**. |
| Please answer this question. | Une question du positionnement est restée sans réponse. | Répondre à la question affichée puis cliquer de nouveau sur **See my level**. |
| New sign-ups are temporarily paused. Please try again later. | Une vague massive de créations de comptes est en cours (protection contre les créations de comptes en masse). | Réessayer un peu plus tard (au plus une heure en général) ; les comptes déjà confirmés ne sont pas concernés. Si vous vous étiez inscrit sans confirmer votre email depuis plus d'une heure pendant une telle vague, votre inscription en attente a pu être annulée : inscrivez-vous de nouveau. |
| Unable to reach the server. Please try again later. | Le serveur ne répond pas. | Réessayer plus tard ou contacter l'administrateur. |

Les erreurs de saisie s'affichent sous le champ concerné dès que vous quittez le champ ou que vous validez le formulaire.

## Se connecter

1. Ouvrez l'application. Si vous n'êtes pas connecté, la page **Log in** s'affiche (toute page privée y renvoie automatiquement).
2. Saisissez votre adresse email dans **Email** et votre mot de passe dans **Password**.
3. Cliquez sur **Log in**.
4. Vous arrivez sur votre tableau de bord **Your progress** (ou sur la page que vous vouliez ouvrir). Votre adresse email et le bouton **Log out** apparaissent en haut à droite.

Si l'email ou le mot de passe est faux, le message **Invalid email or password.** s'affiche et le mot de passe est effacé. Pour des raisons de sécurité, l'application ne dit pas lequel des deux est incorrect : vérifiez les deux.

Si votre adresse email n'est pas encore confirmée, la connexion est refusée avec le message **Please confirm your email address before signing in.** et le bouton **Resend the confirmation email** permet de recevoir un nouveau lien (voir « Créer un compte »).

Si votre compte a été créé avec un mot de passe plus court que la règle actuelle (10 ou 11 caractères), la connexion vous amène sur la page **Choose a new password** :

1. Votre email est prérempli ; saisissez votre mot de passe actuel dans **Current password**.
2. Saisissez un nouveau mot de passe (au moins 12 caractères, dont une lettre et un chiffre) dans **New password**, puis de nouveau dans **Confirm the new password**.
3. Cliquez sur **Save and continue** : vous êtes connecté et arrivez sur votre tableau de bord. Par sécurité, vos autres sessions ouvertes (autres appareils) sont fermées.

Lors de la mise en place de ce contrôle, les sessions déjà ouvertes des comptes dont le mot de passe n'avait encore jamais été vérifié par une connexion ont été fermées une fois : leurs titulaires ont dû se reconnecter (et changer leur mot de passe s'il était trop court). Après une connexion réussie avec un mot de passe conforme, ce n'est plus nécessaire.

Après 5 tentatives échouées d'affilée depuis le même réseau, le compte est bloqué pendant 15 minutes **depuis ce réseau** : le message **Too many failed login attempts. Your account is locked, try again in 15 minutes.** s'affiche et même le bon mot de passe est refusé jusqu'à la fin du délai (le nombre de minutes restantes est indiqué). Une connexion réussie remet le compteur à zéro. Quelqu'un qui essaierait de deviner votre mot de passe depuis un autre réseau ne vous bloque pas : vous pouvez toujours vous connecter depuis chez vous.

Si de très nombreuses connexions échouent depuis un même réseau (plusieurs comptes essayés), les connexions depuis ce réseau sont suspendues 15 minutes avec le message **Too many failed login attempts from your network, try again in 15 minutes.**

Si quelqu'un essaie de deviner votre mot de passe depuis de nombreux réseaux différents, votre compte est suspendu 15 minutes pour les appareils inconnus, avec le message **Too many failed login attempts on this account, try again in 15 minutes. You can still log in from a device you have already used.**

Dans ces deux cas, les appareils (navigateurs) depuis lesquels vous vous êtes déjà connecté avec succès au cours des 90 derniers jours restent utilisables : l'application les reconnaît et vous laisse vous connecter normalement, même si vous partagez le réseau bloqué (réseau d'entreprise, proxy).

Pas encore de compte ? Cliquez sur **Create an account** sous le formulaire.

## Se déconnecter

Cliquez sur **Log out** en haut à droite. La session est fermée sur le serveur et effacée du navigateur, puis la page **Log in** s'affiche. Les autres onglets de l'application ouverts dans le même navigateur se déconnectent aussitôt eux aussi (ils affichent **Log in** sans attendre votre prochaine action) ; de même, une connexion faite dans un onglet est reprise par les autres. Le bouton **Retour** du navigateur ne réaffiche plus vos pages : il ramène à **Log in**. Vos sessions ouvertes sur d'autres appareils ne sont pas fermées. Pensez à vous déconnecter sur un ordinateur partagé.

Pour fermer **toutes** vos sessions (appareil perdu, ordinateur partagé oublié) : ouvrez **Profile**, section **Security**, puis cliquez sur **Sign out on all devices**. Toutes vos sessions, sur tous vos appareils, sont fermées et la page **Log in** s'affiche ; reconnectez-vous pour continuer. En cas d'erreur (serveur injoignable), un message l'indique et rien n'est fermé : réessayez.

## Mot de passe oublié

1. Sur la page **Log in**, cliquez sur **Forgot your password?** (l'email déjà saisi est repris).
2. Sur la page **Forgot your password?**, saisissez l'adresse email de votre compte puis cliquez sur **Send me a link**.
3. Le message **If an account exists for …, a link to choose a new password is on its way.** s'affiche, que l'adresse ait un compte ou non (l'application ne révèle à personne quelles adresses ont un compte). Si votre compte existe, vous recevez l'email **Reset your password - learn AI** ; si votre adresse n'a pas encore été confirmée, vous recevez à la place un nouveau lien de confirmation. Un seul email est envoyé par minute pour une même adresse.
4. Cliquez sur le lien de l'email (valable 1 heure, utilisable une seule fois). Si le lien ne s'ouvre pas, cliquez sur **The link does not open? Enter the code from the email** (sous le message de l'étape 3) et collez le code donné dans l'email dans **Code from the email**. La page **Choose a new password** s'ouvre : saisissez le nouveau mot de passe (au moins 12 caractères, dont une lettre et un chiffre) dans **New password**, puis dans **Confirm the new password**, et cliquez sur **Save my new password**.
5. Vous êtes connecté et arrivez sur votre tableau de bord. Toutes vos autres sessions (autres appareils, autres navigateurs) sont fermées, et un éventuel blocage de connexion de votre compte (trop de mots de passe faux) est levé.

Si le lien a déjà servi, a expiré ou a été remplacé par un lien plus récent, le message **This password reset link is invalid or has expired.** s'affiche avec **Request a new link** : redemandez un lien.

## Changer son mot de passe

1. Connectez-vous, puis ouvrez **Profile** (barre du haut).
2. Dans la section **Security**, bloc **Change my password**, saisissez votre mot de passe actuel dans **Current password**.
3. Saisissez le nouveau mot de passe (au moins 12 caractères, dont une lettre et un chiffre, différent de l'actuel) dans **New password**, puis de nouveau dans **Confirm the new password**.
4. Cliquez sur **Change my password**. Le message **Your password has been changed.** confirme l'opération : vous restez connecté sur cet appareil, mais toutes vos autres sessions (autres appareils, autres navigateurs) sont fermées.

Si le mot de passe actuel est faux, le message **Invalid email or password.** s'affiche et rien n'est changé. Les erreurs de saisie (mot de passe trop court, confirmation différente) s'affichent sous le champ concerné. Les échecs comptent comme des échecs de connexion (blocage après 5 essais).

## Rester connecté

Après connexion, vous arrivez sur votre tableau de bord, la page **Your AI engineer roadmap**, en moins de 2 secondes (après la confirmation de votre email, sur l'évaluation initiale). La session est conservée dans le navigateur et prolongée automatiquement à chaque utilisation de l'application : elle n'expire qu'après 7 jours sans aucune activité (durée par défaut). Par sécurité, une session dure au plus 30 jours après la connexion, même si vous utilisez l'application tous les jours : il faut alors vous reconnecter. Vous pouvez ainsi vous connecter depuis plusieurs appareils et retrouver la même progression sur chacun. Après 7 jours d'inactivité, ou si l'administrateur redémarre le serveur sans secret de session configuré, il faudra se reconnecter : l'application vous renvoie alors vers la page **Log in**.
