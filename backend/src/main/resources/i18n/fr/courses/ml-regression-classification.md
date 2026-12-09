# Régression et classification

### Lesson summary

- La régression linéaire prédit un nombre en ajustant une somme pondérée des variables.
- La régression logistique transforme une somme pondérée en probabilité pour la classification.
- Les arbres de décision découpent les données par des questions simples et s'expliquent facilement.
- Les ensembles comme les forêts aléatoires et le gradient boosting combinent de nombreux arbres pour gagner en précision.

## Régression linéaire

La **régression linéaire (linear regression)** est le modèle (model) supervisé le plus simple et le fondement de
nombreux autres. Elle prédit une cible continue comme une somme pondérée des **variables (features)** plus un **biais
(bias)** :

$$
\hat{y} = w_1 x_1 + w_2 x_2 + \dots + w_d x_d + b = \mathbf{w}^\top \mathbf{x} + b
$$

Chaque **poids (weight)** $w_j$ indique de combien la prédiction change quand la variable $x_j$ augmente d'une
unité, toutes les autres variables restant fixes. Le modèle est ainsi facile à **interpréter**.

L'entraînement cherche les poids qui minimisent l'**erreur quadratique moyenne (mean squared error)** (MSE) :

$$
\text{MSE} = \frac{1}{n} \sum_{i=1}^{n} (y_i - \hat{y}_i)^2
$$

La régression linéaire admet une solution analytique (l'**équation normale (normal equation)**), mais les grands
problèmes utilisent la descente de gradient (gradient descent). Les deux aboutissent à la même réponse, car la MSE
d'un modèle linéaire est **convexe** : tout minimum local est un minimum global.

```python
from sklearn.datasets import make_regression
from sklearn.linear_model import LinearRegression
from sklearn.metrics import mean_absolute_error
from sklearn.model_selection import train_test_split

X, y = make_regression(n_samples=500, n_features=4, noise=10, random_state=0)
X_train, X_test, y_train, y_test = train_test_split(X, y, random_state=0)

model = LinearRegression().fit(X_train, y_train)
print(model.coef_, model.intercept_)
print(mean_absolute_error(y_test, model.predict(X_test)))
```

Conseils pratiques :

- **Mettez à l'échelle** les variables (par exemple avec `StandardScaler`) quand vous utilisez la régularisation
  (regularization) ou la descente de gradient, et quand vous voulez comparer l'ampleur des poids.
- Linéaire ne veut pas dire uniquement des droites : ajouter des variables **polynomiales** ou d'interaction
  permet au modèle d'épouser des courbes tout en restant linéaire en ses poids.
- Des variables fortement corrélées (**multicolinéarité (multicollinearity)**) rendent les poids individuels
  instables ; la régularisation **Ridge** (L2) ou **Lasso** (L1) aide.
- Examinez les **résidus (residuals)** $y_i - \hat{y}_i$ : des motifs visibles signifient que le modèle passe à
  côté d'une structure.

### Key takeaways

- La régression linéaire prédit $\mathbf{w}^\top \mathbf{x} + b$ et minimise l'erreur quadratique moyenne.
- Chaque poids donne la variation de la prédiction quand sa variable augmente d'une unité, toutes les autres étant fixes.
- La MSE d'un modèle linéaire est convexe : l'équation normale et la descente de gradient aboutissent à la même réponse.
- Des variables polynomiales ou d'interaction permettent à un modèle linéaire d'épouser des courbes tout en restant linéaire en ses poids.
- Mettez les variables à l'échelle, utilisez Ridge ou Lasso contre la multicolinéarité et cherchez des motifs dans les résidus.

## Régression logistique

Pour la classification, il nous faut des probabilités, pas des nombres non bornés. La **régression logistique
(logistic regression)** prend le même score linéaire $z = \mathbf{w}^\top \mathbf{x} + b$ et le comprime dans
l'intervalle $(0, 1)$ avec la fonction **sigmoïde (sigmoid)** :

$$
P(y = 1 \mid \mathbf{x}) = \sigma(z) = \frac{1}{1 + e^{-z}}
$$

Le modèle prédit la classe (class) 1 quand la probabilité dépasse un **seuil (threshold)**, 0,5 par défaut.
L'ensemble des points où $z = 0$ est la **frontière de décision (decision boundary)**, qui est une droite (ou un
hyperplan) dans l'espace des variables. Malgré son nom, la régression logistique est un modèle de classification.

On l'entraîne en minimisant l'**entropie croisée binaire (binary cross-entropy)** (aussi appelée log loss), qui
pénalise lourdement les mauvaises prédictions faites avec assurance :

$$
L = -\frac{1}{n} \sum_{i=1}^{n} \Big[ y_i \log \hat{p}_i + (1 - y_i) \log (1 - \hat{p}_i) \Big]
$$

Pour plus de deux classes, la **régression softmax (softmax regression)** (régression logistique multinomiale)
produit une probabilité par classe, et ces probabilités ont pour somme 1.

```python
from sklearn.datasets import make_classification
from sklearn.linear_model import LogisticRegression
from sklearn.model_selection import train_test_split

X, y = make_classification(n_samples=1000, n_features=10, random_state=0)
X_train, X_test, y_train, y_test = train_test_split(X, y, random_state=0)

clf = LogisticRegression(max_iter=1000).fit(X_train, y_train)
probas = clf.predict_proba(X_test)[:, 1]
predictions = (probas >= 0.3).astype(int)  # lower threshold: more recall
```

Déplacer le seuil échange de la **précision (precision)** contre du **rappel (recall)** : un détecteur de fraude
peut accepter davantage de fausses alertes pour manquer moins de fraudes. La régression logistique est rapide,
généralement bien calibrée et interprétable, ce qui en fait la **référence (baseline)** par excellence en
classification. Une régression logistique est d'ailleurs exactement un réseau de neurones (neural network) à un
seul neurone avec une activation sigmoïde.

### Key takeaways

- La régression logistique applique la sigmoïde $\sigma(z) = 1 / (1 + e^{-z})$ à un score linéaire pour produire une probabilité.
- Malgré son nom, la régression logistique est un modèle de classification à frontière de décision linéaire.
- On l'entraîne en minimisant l'entropie croisée binaire, qui pénalise lourdement les mauvaises prédictions faites avec assurance.
- Éloigner le seuil de 0,5 échange de la précision contre du rappel.
- Rapide, interprétable et généralement bien calibrée, c'est la référence par excellence en classification.

## Arbres de décision

Un **arbre de décision (decision tree)** prédit en posant une suite de questions oui/non sur les variables :
« le revenu dépasse-t-il 40k ? », puis « l'âge est-il inférieur à 30 ? », jusqu'à atteindre une **feuille
(leaf)** qui contient la prédiction. En classification, la feuille prédit la classe majoritaire ; en régression,
la valeur moyenne de la cible.

L'arbre est construit de manière gloutonne, depuis le sommet. À chaque nœud, l'algorithme essaie des découpages
possibles et choisit celui qui rend les nœuds enfants les plus **purs**. En classification, la pureté se mesure
souvent avec l'**impureté de Gini (Gini impurity)** :

$$
G = 1 - \sum_{k=1}^{K} p_k^2
$$

où $p_k$ est la part de la classe $k$ dans le nœud. Un nœud pur a $G = 0$. L'**entropie** est une alternative
courante. En régression, les découpages minimisent la variance de la cible dans chaque enfant.

Points forts des arbres :

- Faciles à visualiser et à expliquer à des non-spécialistes.
- Ils gèrent les variables numériques et catégorielles (scikit-learn attend tout de même des catégories encodées
  en nombres), sans besoin de mise à l'échelle.
- Ils capturent automatiquement les relations non linéaires et les interactions.

Leur grande faiblesse est le **surapprentissage (overfitting)** : un arbre sans restriction continue de se
découper jusqu'à ce que chaque feuille ne contienne qu'un seul exemple, mémorisant ainsi le jeu d'entraînement
(training set). De petits changements dans les données peuvent aussi produire un arbre très différent (forte
variance). Contrôlez la complexité avec des hyperparamètres (hyperparameters) comme `max_depth`,
`min_samples_leaf` ou avec l'élagage.

```python
from sklearn.datasets import load_breast_cancer
from sklearn.model_selection import train_test_split
from sklearn.tree import DecisionTreeClassifier, export_text

data = load_breast_cancer()
feature_names = data.feature_names
X_train, X_test, y_train, y_test = train_test_split(data.data, data.target, random_state=0)

tree = DecisionTreeClassifier(max_depth=3, random_state=0).fit(X_train, y_train)
print(export_text(tree, feature_names=list(feature_names)))
print(tree.score(X_test, y_test))
```

### Key takeaways

- Un arbre de décision pose une suite de questions oui/non sur les variables jusqu'à atteindre une feuille.
- Les découpages sont choisis de façon gloutonne pour rendre les nœuds enfants purs ; un nœud pur a une impureté de Gini $G = 0$.
- Les arbres s'expliquent facilement, ne demandent aucune mise à l'échelle et capturent les interactions non linéaires.
- Un arbre sans restriction mémorise le jeu d'entraînement : limitez `max_depth` ou `min_samples_leaf`, ou élaguez-le.

## Ensembles : bagging et boosting

Un **ensemble** combine de nombreux modèles pour en obtenir un plus fort. Les arbres sont des briques idéales,
car ils sont rapides et flexibles. Deux stratégies dominent.

Le **bagging** (bootstrap aggregating) entraîne de nombreux modèles indépendamment, chacun sur un rééchantillonnage
aléatoire des données, et fait la moyenne de leurs prédictions. La moyenne compense les erreurs individuelles, ce
qui réduit surtout la **variance**. Une **forêt aléatoire (random forest)** est un bagging d'arbres profonds, avec
une subtilité en plus : chaque découpage ne considère qu'un sous-ensemble aléatoire de variables, si bien que les
arbres sont moins corrélés. Les forêts aléatoires sont robustes, demandent peu de réglages et fournissent
l'**importance des variables (feature importances)**.

Le **boosting** entraîne les modèles séquentiellement, chaque nouveau modèle se concentrant sur les erreurs des
précédents. Dans le **gradient boosting**, chaque petit arbre est ajusté aux résidus (plus précisément, à
l'opposé du gradient de la **perte (loss)**) de l'ensemble courant, et sa contribution est pondérée par un **taux
d'apprentissage (learning rate)** :

$$
F_m(\mathbf{x}) = F_{m-1}(\mathbf{x}) + \eta \, h_m(\mathbf{x})
$$

Le boosting réduit surtout le **biais** et donne souvent les meilleurs résultats sur les données tabulaires.
Parmi les bibliothèques (libraries) populaires figurent **XGBoost**, **LightGBM** et **CatBoost**. Le boosting
demande un réglage plus soigneux (nombre d'arbres, taux d'apprentissage, profondeur) et peut surapprendre s'il
tourne trop longtemps : utilisez l'**arrêt précoce (early stopping)** sur un jeu de validation (validation set).

```python
from sklearn.datasets import make_classification
from sklearn.ensemble import RandomForestClassifier, HistGradientBoostingClassifier
from sklearn.model_selection import train_test_split

X, y = make_classification(n_samples=2000, n_features=20, random_state=0)
X_train, X_test, y_train, y_test = train_test_split(X, y, random_state=0)

forest = RandomForestClassifier(n_estimators=300, random_state=0).fit(X_train, y_train)
boost = HistGradientBoostingClassifier(learning_rate=0.1, early_stopping=True).fit(X_train, y_train)
print(forest.score(X_test, y_test), boost.score(X_test, y_test))
```

Une bonne démarche : commencez par une référence linéaire ou logistique, essayez ensuite une forêt aléatoire, puis
le gradient boosting, et ne gardez le modèle plus complexe que s'il l'emporte nettement sur les données de
validation.

### Auto-évaluation

1. Pourquoi la régression logistique est-elle un modèle de classification malgré son nom ?
2. Que vous apprend une impureté de Gini de 0 sur un nœud ?
3. Quelle technique d'ensemble réduit surtout la variance, et laquelle réduit surtout le biais ?
4. Pourquoi les modèles à base d'arbres n'ont-ils pas besoin de mise à l'échelle des variables ?

### Key takeaways

- Le bagging entraîne des modèles indépendamment sur des rééchantillonnages et fait leur moyenne, ce qui réduit surtout la variance.
- Une forêt aléatoire est un bagging d'arbres profonds où chaque découpage considère un sous-ensemble aléatoire de variables.
- Le boosting ajoute séquentiellement de petits arbres qui corrigent les erreurs courantes, ce qui réduit surtout le biais.
- Le gradient boosting demande un réglage soigneux et un arrêt précoce sur un jeu de validation pour éviter le surapprentissage.
- Commencez par une référence linéaire ou logistique et ne gardez un modèle complexe que s'il l'emporte nettement sur les données de validation.
