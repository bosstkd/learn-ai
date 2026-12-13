# Évaluation des modèles

### Lesson summary

- L'évaluation estime dans quelle mesure un modèle généralise à des données qu'il n'a jamais vues.
- Gardez des jeux d'entraînement, de validation et de test séparés, et ne touchez au jeu de test qu'une seule fois.
- La validation croisée donne une estimation plus fiable quand les données sont rares.
- Choisissez la métrique qui correspond au coût de chaque erreur, pas seulement l'exactitude.

## Pourquoi l'évaluation compte

Un modèle (model) qui obtient un score parfait sur les données ayant servi à l'entraîner peut quand même
échouer complètement sur de nouvelles données. Le but de l'apprentissage automatique (machine learning)
est la **généralisation (generalisation)** : de bonnes performances sur des exemples que le modèle n'a
jamais vus. L'évaluation permet d'estimer honnêtement ces performances, avant que le modèle n'atteigne de
vrais utilisateurs.

Deux modes d'échec dominent :

- **Sous-apprentissage (underfitting)** : le modèle est trop simple pour capter la régularité. L'erreur
  d'entraînement et l'erreur de test sont toutes deux élevées.
- **Surapprentissage (overfitting)** : le modèle mémorise le bruit des données d'entraînement. L'erreur
  d'entraînement est faible, mais l'erreur de test est bien plus élevée.

Ce compromis est souvent décrit comme **biais contre variance (bias versus variance)**. Un modèle à **biais (bias)**
élevé fait des hypothèses fortes et fausses (une droite pour une relation courbe). Un modèle à variance
élevée est trop sensible à l'échantillon d'entraînement particulier (un arbre de décision (decision tree)
très profond). Une bonne évaluation vous montre quel problème vous avez, pour savoir s'il faut ajouter de
la capacité, des données ou de la régularisation (regularization).

La règle d'or : **ne jugez jamais un modèle sur les données utilisées pour l'ajuster**. Chaque décision
prise en regardant un **jeu de données (dataset)** (choisir des variables, régler des hyperparamètres (hyperparameters),
fixer un seuil) en laisse fuiter un peu d'information. Des données qui ont influencé vos choix ne peuvent
plus fournir un score sans biais.

### Key takeaways

- La généralisation est le but : un modèle doit bien fonctionner sur des exemples qu'il n'a jamais vus.
- Le sous-apprentissage donne des erreurs d'entraînement et de test élevées ; le surapprentissage donne une erreur d'entraînement faible mais une erreur de test élevée.
- Un biais élevé vient d'hypothèses fausses ; une variance élevée vient de la sensibilité à l'échantillon d'entraînement.
- Ne jugez jamais un modèle sur les données utilisées pour l'ajuster ou pour faire des choix à son sujet.

## Découpage entraînement, validation et test

Le protocole le plus simple découpe les données en trois parties disjointes :

- **Jeu d'entraînement (training set)** (souvent de 60 à 80 %) : sert à ajuster les **paramètres (parameters)** du modèle.
- **Jeu de validation (validation set)** : sert à comparer des modèles et à régler les hyperparamètres.
- **Jeu de test (test set)** : utilisé une seule fois, tout à la fin, pour annoncer le score final.

```python
from sklearn.datasets import make_classification
from sklearn.model_selection import train_test_split

X, y = make_classification(n_samples=2000, weights=[0.9], random_state=0)  # 10% positives
X_train, X_test, y_train, y_test = train_test_split(
    X, y, test_size=0.2, random_state=42, stratify=y
)
X_train, X_val, y_train, y_val = train_test_split(
    X_train, y_train, test_size=0.25, random_state=42, stratify=y_train
)
```

L'argument `stratify` garde des proportions de classes (classes) identiques dans chaque découpage, ce qui compte
quand une classe est rare. Fixer `random_state` rend le découpage reproductible.

Méfiez-vous de la **fuite de données (data leakage)**, qui gonfle les scores en silence :

- Ajuster un normaliseur ou un encodeur (encoder) sur tout le jeu de données avant le découpage. Ajustez le
  prétraitement sur le jeu d'entraînement seulement (un `Pipeline` scikit-learn le fait pour vous).
- **Séries temporelles (time series)** : mélanger les données laisse le modèle voir le futur. Découpez plutôt
  selon le temps, en entraînant sur le passé et en testant sur des périodes ultérieures.
- Données groupées : plusieurs lignes d'un même patient ou utilisateur doivent rester dans le même
  découpage, sinon le modèle reconnaît la personne au lieu d'apprendre la régularité (`GroupShuffleSplit`).

### Key takeaways

- Ajustez sur le jeu d'entraînement, comparez et réglez sur le jeu de validation, et n'utilisez le jeu de test qu'une seule fois, à la fin.
- Passez `stratify=y` pour garder des proportions de classes identiques dans chaque découpage.
- Ajustez le prétraitement sur le jeu d'entraînement seulement, par exemple dans un `Pipeline` scikit-learn, pour éviter les fuites.
- Découpez les séries temporelles selon le temps, en entraînant sur le passé et en testant sur des périodes ultérieures.
- Gardez les lignes d'un même patient ou utilisateur dans le même découpage, par exemple avec `GroupShuffleSplit`.

## Validation croisée

Un découpage de validation unique est bruité, surtout avec de petits jeux de données : un découpage
chanceux ou malchanceux peut faire varier le score de plusieurs points. La **validation croisée à k blocs
(k-fold cross-validation)** réduit ce bruit. Les données d'entraînement sont découpées en $k$ blocs ; le
modèle est entraîné $k$ fois, en mettant de côté à chaque fois un bloc différent pour la validation.
L'estimation finale est la moyenne des $k$ scores :

$$
\text{CV score} = \frac{1}{k} \sum_{i=1}^{k} \text{score}_i
$$

```python
from sklearn.model_selection import cross_val_score
from sklearn.ensemble import RandomForestClassifier

model = RandomForestClassifier(n_estimators=200, random_state=0)
scores = cross_val_score(model, X_train, y_train, cv=5, scoring="f1")
print(scores.mean(), scores.std())
```

Indiquer l'écart type (standard deviation) vous dit à quel point le modèle est stable. Variantes
courantes :

- **k blocs stratifiés (stratified k-fold)** : préserve les proportions de classes dans chaque bloc
  (par défaut pour les classifieurs dans scikit-learn).
- **TimeSeriesSplit** : chaque bloc s'entraîne sur des données antérieures et valide sur des données
  ultérieures.
- **GroupKFold** : garde les groupes ensemble.

Les valeurs typiques sont $k = 5$ ou $k = 10$. La validation croisée coûte $k$ entraînements : pour les
grands modèles d'apprentissage profond (deep learning), on préfère donc en général un seul jeu de
validation mis de côté. Les outils de recherche d'hyperparamètres comme `GridSearchCV` effectuent la
validation croisée en interne ; le jeu de test reste toujours à l'écart.

### Key takeaways

- En validation croisée à k blocs, le modèle est entraîné $k$ fois en mettant de côté un bloc différent à chaque fois, et l'estimation finale est le score moyen.
- Indiquez la moyenne et l'écart type des scores des blocs pour montrer à quel point le modèle est stable.
- Utilisez les k blocs stratifiés pour les classes, `TimeSeriesSplit` pour le temps et `GroupKFold` pour les groupes.
- La validation croisée coûte $k$ entraînements : les grands modèles d'apprentissage profond utilisent donc en général un seul jeu de validation.
- Des outils comme `GridSearchCV` effectuent la validation croisée en interne, mais le jeu de test reste toujours à l'écart.

## Choisir la bonne métrique

En **classification**, partez de la **matrice de confusion (confusion matrix)** : vrais positifs (TP),
faux positifs (FP), vrais négatifs (TN) et faux négatifs (FN).

- L'**exactitude (accuracy)** $= \frac{TP + TN}{TP + TN + FP + FN}$ est trompeuse sur des données
  déséquilibrées : prédire « pas de fraude » à chaque fois donne 99 % d'exactitude si la fraude
  représente 1 % des cas.
- **Précision (precision)** $= \frac{TP}{TP + FP}$ : parmi les éléments signalés positifs, combien le
  sont vraiment ? Importante quand les fausses alertes coûtent cher (filtre antispam).
- **Rappel (recall)** $= \frac{TP}{TP + FN}$ : parmi les vrais positifs, combien en avons-nous détecté ?
  Important quand les oublis coûtent cher (dépistage d'une maladie).
- **Score F1 (F1 score)** : la moyenne harmonique $F_1 = 2 \cdot \frac{P \cdot R}{P + R}$, un nombre
  unique qui équilibre les deux.
- **ROC AUC** : probabilité qu'un positif tiré au hasard soit classé au-dessus d'un négatif tiré au
  hasard ; indépendante du seuil de décision. En cas de fort déséquilibre, la **courbe précision-rappel
  (precision-recall curve)** est plus informative.

En **régression** :

- **MAE** $= \frac{1}{n}\sum |y_i - \hat{y}_i|$, dans les unités de la cible, moins sensible aux valeurs
  aberrantes.
- **RMSE** $= \sqrt{\frac{1}{n}\sum (y_i - \hat{y}_i)^2}$, pénalise davantage les grandes erreurs.
- **$R^2$** : part de la variance expliquée ; 1 est parfait, 0 équivaut à prédire la moyenne.

```python
from sklearn.metrics import classification_report

model.fit(X_train, y_train)  # cross_val_score trains copies and leaves the model unfitted
print(classification_report(y_val, model.predict(X_val)))
```

Comparez toujours à une **référence (baseline)** (classe majoritaire, prédiction de la moyenne) : une
métrique seule ne veut pas dire grand-chose.

### Auto-évaluation

1. Pourquoi l'exactitude est-elle une mauvaise métrique pour un détecteur de fraude ?
2. Que se passe-t-il si vous standardisez les variables avant le découpage ?
3. Quelle stratégie de découpage convient pour prévoir les ventes du mois prochain ?
4. Quand préféreriez-vous le rappel à la précision ?

### Key takeaways

- L'exactitude est trompeuse sur des données déséquilibrées : toujours prédire la classe majoritaire peut atteindre 99 %.
- La précision $= TP / (TP + FP)$ compte quand les fausses alertes coûtent cher ; le rappel $= TP / (TP + FN)$ quand les oublis coûtent cher.
- F1 équilibre précision et rappel ; ROC AUC est indépendante du seuil de décision.
- La MAE est dans les unités de la cible, la RMSE pénalise davantage les grandes erreurs, et $R^2$ est la part de la variance expliquée.
- Comparez toujours à une référence simple, comme la classe majoritaire ou la prédiction de la moyenne.
