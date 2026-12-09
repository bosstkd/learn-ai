# CI/CD pour le ML

### Lesson summary

- Un système de ML évolue par son code, ses données et ses modèles : les trois doivent être automatisés.
- Testez le code, validez les données et vérifiez le comportement du modèle dans le pipeline.
- Automatisez l'entraînement et le déploiement pour que chaque livraison soit reproductible.
- Les portails qualité bloquent un modèle qui ne fait pas mieux que le modèle actuel.

## Pourquoi le ML a besoin de CI/CD

L'**intégration continue (continuous integration)** (CI) construit et teste automatiquement chaque modification
poussée dans un dépôt. La **livraison ou le déploiement continus (continuous delivery or deployment)** (CD)
envoient automatiquement les modifications qui passent ces contrôles vers un environnement, de la **préproduction
(staging)** jusqu'à la production. Dans un logiciel classique, seul le code change. En apprentissage automatique
(machine learning), trois choses changent : le **code**, les **données** et les **modèles (models)**. Un
pipeline qui ne teste que le code passe à côté de la plupart des façons dont un système de ML peut tomber en panne.

Les processus manuels ne passent pas à l'échelle. Un data scientist qui entraîne un modèle dans un notebook,
copie le fichier sur un serveur et redémarre un service finira par oublier une étape, utiliser les mauvaises
données ou déployer un modèle non testé. L'automatisation apporte :

- **La cohérence** : chaque modèle passe par les mêmes contrôles.
- **La rapidité** : les petites modifications arrivent en production en quelques heures, pas en quelques semaines.
- **La sécurité** : les problèmes sont détectés avant que les utilisateurs ne les voient, et chaque déploiement
  est traçable.

Un système de ML mature comporte en général trois boucles automatisées :

1. **CI** : tester le code, les contrats de données et le comportement du modèle à chaque pull request.
2. **Entraînement continu (continuous training, CT)** : réentraîner le modèle selon un calendrier ou à
   l'arrivée de nouvelles données.
3. **CD** : empaqueter, valider et déployer une nouvelle version du modèle ou du service.

Inutile d'avoir les trois dès le premier jour. Commencez par la CI sur le code, puis automatisez
l'entraînement, puis le déploiement.

### Key takeaways

- La **CI** construit et teste chaque modification ; la **CD** livre automatiquement celles qui passent les contrôles.
- La CI/CD du ML doit gérer trois éléments mouvants : le **code**, les **données** et les **modèles**.
- L'automatisation apporte cohérence, rapidité et sécurité par rapport aux déploiements manuels.
- Un système de ML mature comporte trois boucles : la **CI**, l'**entraînement continu (CT)** et la **CD**.
- Commencez par la CI sur le code, puis automatisez l'entraînement, puis le déploiement.

## Tester le code et les données du ML

Une suite de tests de ML comporte plusieurs couches, des plus rapides aux plus lentes :

- **Tests unitaires (unit tests)** des fonctions d'**ingénierie des caractéristiques (feature engineering)** et de
  prétraitement : pour cette ligne d'entrée, obtient-on ces caractéristiques ?
- **Validation des données (data validation)** : vérifier que les données entrantes correspondent aux attentes
  (schéma, types, plages de valeurs, valeurs manquantes, nombre de lignes). Des outils comme Great Expectations
  ou Pandera aident, mais de simples assertions fonctionnent aussi.
- **Tests du modèle** : entraîner sur un minuscule **jeu de données (dataset)** pour vérifier que le pipeline
  s'exécute de bout en bout, et contrôler le comportement sur des exemples connus.
- **Tests d'intégration (integration tests)** : démarrer l'API de service et lui envoyer de vraies requêtes.

```python
def test_features_have_expected_shape():
    features = build_features(sample_rows())
    assert features.shape == (3, 5)

def test_no_missing_values_in_training_data():
    data = load_training_data()
    assert data["label"].notna().all()
    assert data["age"].between(0, 120).all()

def test_model_beats_baseline():
    model = train(small_config())
    assert evaluate(model) > 0.70
```

Les **tests comportementaux (behavioural tests)** sont particulièrement utiles pour les modèles. Les **tests
d'invariance (invariance tests)** vérifient que des changements sans rapport (le nom d'un client) ne modifient
pas la prédiction. Les **tests directionnels (directional tests)** vérifient qu'un changement significatif fait
évoluer la prédiction dans le bon sens (une dette plus élevée ne doit pas réduire le risque de défaut).

Gardez la CI rapide : utilisez de petits échantillons et des **graines aléatoires fixes (fixed seeds)** sur les pull
requests, et lancez l'entraînement complet, coûteux, dans un pipeline séparé et planifié.

### Key takeaways

- Testez par couches : tests unitaires, **validation des données**, tests du modèle et tests d'intégration.
- La **validation des données** contrôle le schéma, les types, les plages, les valeurs manquantes et le nombre de lignes des données entrantes.
- Les **tests d'invariance** vérifient que des changements sans rapport, comme le nom d'un client, ne modifient pas la prédiction.
- Les **tests directionnels** vérifient qu'un changement significatif fait évoluer la prédiction dans le bon sens.
- Gardez la CI rapide avec de petits échantillons et des graines fixes ; lancez l'entraînement complet dans un pipeline planifié séparé.

## Automatiser l'entraînement et le déploiement

Un système de CI comme GitHub Actions, GitLab CI ou Jenkins exécute un **pipeline** de **tâches (jobs)** définies
dans un fichier versionné avec le code. Voici un exemple simplifié pour GitHub Actions :

```yaml
name: ml-pipeline
on:
  push:
    branches: [main]
  pull_request:
jobs:
  test:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-python@v5
        with:
          python-version: "3.12"
      - run: pip install -r requirements.txt
      - run: pytest
  build-image:
    needs: test
    if: github.ref == 'refs/heads/main'
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - run: docker build -t churn-api:${{ github.sha }} .
```

Les pipelines d'**entraînement continu** sont généralement orchestrés par des outils de workflow (Airflow,
Kubeflow Pipelines, Prefect, ou le système de CI lui-même). Un pipeline d'entraînement type :

1. Récupérer et valider le dernier instantané des données.
2. Entraîner le modèle avec un code et une configuration versionnés.
3. L'évaluer sur un jeu de test (test set) fixe et tout consigner dans l'outil de suivi des expériences
   (experiment tracking).
4. Inscrire le modèle candidat dans le **registre de modèles (model registry)**.

La partie CD prend alors le relais : construire l'image de service, la déployer en **préproduction**, lancer
les tests d'intégration et les **tests de fumée (smoke tests)**, puis la promouvoir en **production**, souvent avec
un **déploiement canari (canary rollout)**. Chaque artefact est étiqueté avec le commit Git et la version du modèle,
pour que tout déploiement puisse être retracé et annulé.

### Key takeaways

- Un pipeline de CI est un ensemble de tâches définies dans un fichier versionné avec le code, comme un workflow GitHub Actions.
- L'**entraînement continu** récupère et valide les données, entraîne, évalue, consigne et inscrit un modèle candidat.
- La CD construit l'image de service, la déploie en **préproduction**, lance les tests, puis la promeut en **production**.
- Étiquetez chaque artefact avec le commit Git et la version du modèle pour pouvoir retracer et annuler les déploiements.

## Portails qualité et gouvernance

L'automatisation n'est sûre que si le pipeline sait quand s'arrêter. Un **portail qualité (quality gate)** est
un contrôle automatique qui bloque la promotion lorsqu'une condition échoue. Portails courants en ML :

- **Seuil absolu** : le candidat doit atteindre un score minimal (par exemple une AUC supérieure à 0,80).
- **Comparaison avec le champion** : le candidat doit être au moins aussi bon que le modèle actuellement en
  production sur le même jeu de test (à une petite tolérance près), pas seulement « assez bon ».
- **Contrôles par segment (slice checks)** : les performances ne doivent pas baisser pour les segments
  importants (régions, types d'appareils, groupes d'utilisateurs), ce qui aide aussi à détecter un comportement
  inéquitable.
- **Contrôles opérationnels** : la taille du modèle, la latence et la mémoire doivent rester dans le budget.

```python fragment
if candidate_auc < champion_auc - 0.005 or candidate_p95_ms > 150:
    raise SystemExit("Quality gate failed: candidate not promoted")
```

Certaines décisions méritent encore un humain. Beaucoup d'équipes exigent une **approbation manuelle (manual
approval)** avant la production pour les modèles à fort impact, avec le rapport d'évaluation joint à la demande.

Une bonne gouvernance, c'est aussi : des secrets stockés dans le **gestionnaire de secrets (secret manager)** du
système de CI (jamais dans le dépôt), des environnements reproductibles figés dans des **fichiers de verrouillage
(lock files)** ou des images, et une **piste d'audit (audit trail)** qui relie chaque modèle en production à ses
données, à son code, à son exécution de pipeline et à la personne qui l'a approuvé.

### Auto-évaluation

1. Donnez un exemple de test directionnel pour un modèle de défaut de paiement sur un prêt.
2. Pourquoi comparer un candidat au champion plutôt que d'utiliser seulement un seuil fixe ?
3. Quelles étapes lanceriez-vous à chaque pull request, et lesquelles selon un calendrier ?
4. Que vérifie un test d'invariance ?

### Key takeaways

- Un **portail qualité** bloque automatiquement la promotion lorsqu'une condition échoue.
- Comparez le candidat au **champion** sur le même jeu de test, pas seulement à un seuil fixe.
- Contrôlez les **segments** importants et les budgets opérationnels comme la taille du modèle, la latence et la mémoire.
- Les modèles à fort impact peuvent exiger une **approbation manuelle** avec le rapport d'évaluation joint.
- Gardez les secrets dans le gestionnaire de secrets de la CI et reliez chaque modèle en production à ses données, son code, son exécution et son approbateur.
