# Suivi des expériences et versionnage

### Lesson summary

- La reproductibilité, c'est pouvoir reconstruire n'importe quel modèle à partir de ses entrées.
- Versionnez le code, les données et la configuration de chaque exécution.
- Suivez les paramètres, les métriques et les artefacts de chaque expérience pour les comparer.
- Un registre de modèles indique quelle version de modèle est approuvée pour chaque étape.

## Pourquoi la reproductibilité compte

Un modèle (model) d'apprentissage automatique (machine learning) est le produit de trois choses : le **code**, les
**données** et la **configuration** (hyperparamètres (hyperparameters), **graines aléatoires (random seeds)**, versions des bibliothèques
(libraries)). Changez l'une d'elles et vous risquez d'obtenir un modèle différent. Sans discipline, les équipes s'y
perdent vite : « Quel **jeu de données (dataset)** avons-nous utilisé pour le modèle en production ? Pourquoi l'exécution (run) de la semaine
dernière était-elle meilleure ? »

La **reproductibilité (reproducibility)** signifie que n'importe qui dans l'équipe peut reconstruire un modèle donné, ou du
moins expliquer exactement comment il a été construit. Elle apporte des bénéfices concrets :

- **Débogage** : quand la qualité baisse, vous pouvez comparer l'exécution actuelle avec une exécution connue comme bonne.
- **Collaboration** : vos collègues peuvent relancer et prolonger votre travail sans deviner.
- **Auditabilité** : les domaines réglementés exigent souvent de prouver quelles données ont entraîné quel modèle.
- **Rapidité** : vous cessez de refaire des **expériences (experiments)** déjà menées.

L'objectif de ce cours est de placer chaque ingrédient d'un modèle sous gestion de versions et d'enregistrer chaque
exécution d'entraînement comme une **expérience** consultable. Voyez-le comme l'application des habitudes du
génie logiciel (Git, relectures, livraisons) à tout le cycle de vie du ML, et pas seulement au code.

### Key takeaways

- Un modèle est le produit du **code**, des **données** et de la **configuration** ; changer l'un d'eux peut changer le modèle.
- La **reproductibilité** signifie que n'importe qui dans l'équipe peut reconstruire un modèle ou expliquer exactement comment il a été construit.
- La reproductibilité aide le débogage, la collaboration, l'auditabilité et la rapidité.
- Appliquez les habitudes du génie logiciel comme Git, les relectures et les livraisons à tout le cycle de vie du ML.

## Versionner le code, les données et la configuration

Le **code** est la partie facile : utilisez Git, faites des commits souvent et enregistrez le hash du commit avec chaque
exécution d'entraînement. N'entraînez jamais à partir de modifications non commitées si le résultat peut compter.

Les **données** sont plus difficiles, car les jeux de données sont volumineux et Git n'est pas conçu pour les gros
fichiers binaires. Approches courantes :

- **Instantanés immuables (immutable snapshots)** : stockez chaque version du jeu de données dans un **stockage cloud
  (object storage)** sous un chemin unique (`s3://datasets/churn/v3/`) et ne l'écrasez jamais.
- **Empreintes du contenu (content hashes)** : calculez une empreinte des fichiers et journalisez-la ; si l'empreinte
  change, les données ont changé.
- **Les outils de versionnage des données** (par exemple DVC ou lakeFS) gardent de petits fichiers pointeurs dans Git
  tandis que les données elles-mêmes résident dans un stockage distant.

```bash
dvc add data/train.csv          # creates data/train.csv.dvc, a small pointer file
git add data/train.csv.dvc data/.gitignore
git commit -m "Track training data v3"
dvc push                        # uploads the data to remote storage
```

La **configuration** doit vivre dans des fichiers, pas dans la mémoire de quelqu'un. Gardez les hyperparamètres dans un
fichier YAML commité à côté du code, figez les dépendances (`requirements.txt` avec des versions exactes, ou un fichier
de verrouillage) et fixez explicitement les **graines aléatoires**.

```yaml
model: gradient_boosting
learning_rate: 0.05
max_depth: 6
seed: 42
train_data: s3://datasets/churn/v3/
```

Une fois le code, les données et la configuration versionnés, un modèle devient le résultat d'une recette bien définie.

### Key takeaways

- Versionnez le code avec Git et enregistrez le **hash du commit** avec chaque exécution d'entraînement.
- Versionnez les données avec des **instantanés immuables**, des **empreintes du contenu** ou des outils comme DVC ou lakeFS.
- DVC garde de petits fichiers pointeurs dans Git tandis que les données elles-mêmes résident dans un stockage distant.
- Gardez les hyperparamètres dans des fichiers commités, figez les dépendances et fixez explicitement les **graines aléatoires**.

## Suivre les expériences

Un **outil de suivi des expériences (experiment tracking)** enregistre chaque exécution d'entraînement : ses **paramètres (parameters)**,
ses métriques, ses artefacts et son contexte. Parmi les options open source et hébergées les plus répandues figurent
MLflow, Weights & Biases et Neptune ; les concepts sont les mêmes d'un outil à l'autre.

Pour chaque **exécution**, on journalise généralement :

- **Les paramètres** : taux d'apprentissage (learning rate), type de modèle, version du jeu de données, commit Git.
- **Les métriques** : **perte (loss)** et **exactitude (accuracy)** par époque (epoch), scores de validation finaux.
- **Les artefacts** : le fichier du modèle entraîné, des graphiques, une matrice de confusion (confusion matrix), des
  exemples de prédictions.
- **L'environnement** : versions des bibliothèques, matériel, durée.

Voici un exemple minimal avec MLflow :

```python
import mlflow

mlflow.set_experiment("churn-prediction")
with mlflow.start_run():
    mlflow.log_params({"learning_rate": 0.05, "max_depth": 6, "data": "v3"})
    model = train(config)
    auc = evaluate(model, validation_set)
    mlflow.log_metric("val_auc", auc)
    mlflow.sklearn.log_model(model, "model")
```

L'interface de l'outil permet ensuite de trier les exécutions par métrique, de comparer des jeux de paramètres côte à
côte et de tracer des courbes d'apprentissage. Une pile de notebooks devient ainsi un historique consultable. La plupart
des outils de suivi peuvent fonctionner en local avec un simple stockage dans des fichiers, puis passer à un serveur
partagé quand l'équipe grandit : il n'y a donc aucune raison d'attendre pour en adopter un.

De bonnes habitudes donnent toute sa valeur au suivi : journalisez automatiquement depuis le script d'entraînement (pas à
la main), donnez aux expériences des noms parlants, enregistrez aussi les exécutions en échec et évaluez toujours sur le
même jeu de validation (validation set) fixe pour que les exécutions soient comparables.

### Key takeaways

- Un **outil de suivi des expériences** enregistre les paramètres, les métriques, les artefacts et l'environnement de chaque exécution.
- Journalisez automatiquement depuis le script d'entraînement, par exemple avec `mlflow.log_params` et `mlflow.log_metric`.
- Comparez les exécutions sur le même **jeu de validation fixe** pour que leurs métriques soient comparables.
- Donnez aux expériences des noms parlants et enregistrez aussi les exécutions en échec.

## Le registre de modèles

Quand une exécution produit un bon modèle, il lui faut un domicile. Un **registre de modèles (model registry)** est un
catalogue de modèles entraînés avec leurs versions, leurs métadonnées et leurs étapes de cycle de vie. Chaque version
enregistrée renvoie à l'exécution qui l'a créée, et donc à son code, à ses données et à ses paramètres. Ce lien s'appelle
la **traçabilité (lineage)**.

Un cycle de vie typique ressemble à ceci :

1. **Enregistrée (registered)** : une nouvelle version est ajoutée à partir d'une exécution d'entraînement (`churn-model`
   version 7).
2. **Préproduction (staging)** : elle est validée sur des données fraîches, contrôlée pour les **biais (bias)** et testée avec le code
   de mise en service.
3. **Production** : elle est promue et servie aux utilisateurs.
4. **Archivée (archived)** : elle est remplacée par une meilleure version mais conservée pour l'audit et le retour
   arrière.

De nombreux registres permettent d'attacher des **alias** comme `champion` et `challenger` au lieu d'écrire en dur des
numéros de version. Le système de mise en service charge « le modèle champion », et la promotion devient une opération
unique et relue. Revenir en arrière consiste simplement à déplacer l'alias vers la version précédente.

Rangez à côté de chaque version une courte **fiche de modèle (model card)** : usage prévu, données d'entraînement,
résultats d'évaluation, limites connues. Cette documentation aide les relecteurs, les futurs coéquipiers et les auditeurs
à comprendre ce que le modèle sait faire et ne sait pas faire.

### Auto-évaluation

1. Pourquoi Git seul ne suffit-il pas pour versionner un jeu de données de 50 Go ?
2. Quels quatre types d'informations faut-il journaliser pour chaque exécution d'entraînement ?
3. Comment un alias de registre simplifie-t-il le retour arrière après un mauvais modèle ?
4. Qu'est-ce que la traçabilité, et pourquoi intéresse-t-elle les auditeurs ?

### Key takeaways

- Un **registre de modèles** catalogue les modèles entraînés avec leurs versions, leurs métadonnées et leurs étapes de cycle de vie.
- La **traçabilité** relie chaque version enregistrée à son exécution, et donc à son code, à ses données et à ses paramètres.
- Un cycle de vie typique va d'enregistrée à préproduction, puis production et enfin archivée.
- Des **alias** comme `champion` font de la promotion une opération unique et du retour arrière un simple déplacement d'alias.
- Joignez une **fiche de modèle** décrivant l'usage prévu, les données d'entraînement, les résultats d'évaluation et les limites connues.
