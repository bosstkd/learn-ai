# Recette de livraison

Ce document décrit les contrôles à faire après chaque livraison sur l'environnement de test : préparation du compte de recette, test automatique contre l'application déployée, puis vérification manuelle du bouton **Copy** avec de vrais lecteurs d'écran. Il s'adresse à l'opérateur (ou à DevPilot) qui fusionne et déploie.

## Vue d'ensemble

| Étape | Qui | Automatisée | Commande ou action |
| --- | --- | --- | --- |
| 1. Fusion sur `main` | DevPilot ou opérateur | Non (hors dépôt) | Fusion de la branche de la story |
| 2. Compte de recette | Opérateur, une seule fois | Oui, au démarrage du backend | `ACCEPTANCE_ACCOUNT_EMAIL` et `ACCEPTANCE_ACCOUNT_PASSWORD` dans `.env` |
| 3. Déploiement de test | DevPilot ou opérateur | Oui | `docker compose -f docker-compose.devpilot.yml up -d --build` |
| 4. Test de copie sur l'application déployée | DevPilot ou opérateur | Oui | `E2E_STACK=remote E2E_BASE_URL=... scripts/e2e.sh` |
| 5. Lecteurs d'écran | Personne qui teste l'accessibilité | Non | Procédure plus bas |

Le dépôt ne peut ni fusionner ni déployer lui-même : les étapes 1, 3, 4 et 5 restent à lancer à chaque livraison. Le mode remote du test (étape 4) est en revanche validé en continu : `./devpilot-verify.sh` et la CI le rejouent, avec le même script et un vrai navigateur, contre une vraie pile démarrée pour l'occasion (pile locale sans Docker, ou pile Docker en CI), avec un compte de recette créé par le backend exactement comme sur l'environnement déployé.

## Préparer le compte de recette

Le test de livraison se connecte avec un compte ACTIF. L'inscription publique exige de recevoir un email de confirmation ; pour ne pas dépendre d'une boîte aux lettres, le backend crée lui-même un compte de recette au démarrage.

1. Dans le fichier `.env` de l'environnement de test (jamais versionné), ajouter :

```bash
ACCEPTANCE_ACCOUNT_EMAIL=recette@exemple.org
ACCEPTANCE_ACCOUNT_PASSWORD=<mot de passe d'au moins 12 caractères, avec une lettre et un chiffre>
```

2. Redémarrer le backend (`docker compose -f docker-compose.devpilot.yml up -d`). Le journal du backend indique `Acceptance account recette@exemple.org: created`, puis `unchanged` aux démarrages suivants.
3. Comportement :
   - le compte est créé actif, sans email envoyé, et n'est jamais administrateur (un email listé dans `ADMIN_EMAILS` ou ayant reçu le rôle est refusé : le backend ne démarre pas) ;
   - changer le mot de passe dans `.env` puis redémarrer le remplace et ferme les sessions ouvertes du compte ;
   - chaque démarrage lève les blocages de connexion du compte (après des essais ratés) ;
   - si un apprenant possède déjà un compte avec cet email, ce compte n'est JAMAIS modifié : le journal affiche une erreur et il faut choisir un autre email ;
   - un mot de passe trop faible, ou absent alors que l'email est donné, empêche le démarrage (message explicite).
4. Variante : `ACCEPTANCE_ACCOUNT_PASSWORD_FILE` désigne un fichier contenant le mot de passe.

Le compte de recette est un compte apprenant normal : sa progression de lecture du cours `python-basics` est écrite par le test. Ne pas l'utiliser pour autre chose.

## Lancer le test de livraison

Depuis une machine qui a accès à l'application déployée (Linux x86_64 Debian ou Ubuntu, ou macOS, avec Node.js et Python 3), à la racine du dépôt, avec les mêmes variables que le `.env` :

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

Consigner le résultat dans le compte rendu de livraison, sous cette forme :

| Date | Version de l'application | Lecteur et version | Système et navigateur | Étapes 2 à 6 | Remarques |
| --- | --- | --- | --- | --- | --- |
| AAAA-MM-JJ | commit | NVDA 2026.x | Windows 11, Firefox | OK / KO (étape) | |

Un résultat KO à l'étape 4 signifie que ce lecteur ne réannonce pas le message : l'augmentation du délai entre l'effacement et la réécriture (`ANNOUNCE_RESET_MS` dans `CodeBlock.vue`, 100 ms) est la première piste.
