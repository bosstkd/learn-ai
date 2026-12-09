# Fondamentaux de l'apprentissage automatique

### Lesson summary

- L'apprentissage automatique apprend des régularités à partir d'exemples plutôt que de règles écrites à la main.
- L'apprentissage supervisé utilise des exemples étiquetés ; l'apprentissage non supervisé trouve une structure sans étiquettes.
- Le surapprentissage mémorise le bruit, le sous-apprentissage rate la régularité : c'est le compromis biais-variance.
- Plus de données, la régularisation et des modèles plus simples ou plus riches sont les principaux leviers contre les deux.

## Qu'est-ce que l'apprentissage automatique ?

En programmation traditionnelle, un développeur écrit des règles explicites : « si l'email contient ces
mots, marque-le comme spam ». En **apprentissage automatique (machine learning)** (ML), on donne à
l'ordinateur des **exemples** et on laisse un algorithme en déduire les règles. Le résultat de
l'**entraînement (training)** est un **modèle (model)** : une fonction aux **paramètres (parameters)** appris qui fait correspondre
des entrées à des sorties.

Un peu de vocabulaire que vous utiliserez tous les jours :

- **Variables explicatives (features)** ($\mathbf{x}$) : les variables d'entrée, comme la surface,
  l'emplacement et l'âge d'une maison.
- **Étiquette (label)** ou **cible (target)** ($y$) : la valeur à prédire, comme le prix.
- **Jeu de données (dataset)** : un tableau d'exemples, une ligne par exemple et une colonne par variable.
- **Entraînement** : ajuster les paramètres pour minimiser une **fonction de **perte (loss)** (loss
  function)** qui mesure les erreurs de prédiction.
- **Inférence (inference)** : utiliser le modèle entraîné sur de nouvelles données.
- **Hyperparamètres (hyperparameters)** : réglages choisis *avant* l'entraînement (profondeur d'un arbre,
  taux d'apprentissage (learning rate)), par opposition aux paramètres appris *pendant* l'entraînement.

Formellement, on cherche une fonction $f_\theta$ de paramètres $\theta$ qui minimise la perte moyenne
sur le jeu d'entraînement (training set) :

$$
\theta^* = \arg\min_{\theta} \frac{1}{n} \sum_{i=1}^{n} \ell\big(f_\theta(\mathbf{x}_i), y_i\big)
$$

L'apprentissage automatique convient bien quand les règles sont trop complexes pour être écrites à la main
(reconnaître des visages), quand l'environnement change (schémas de fraude), ou quand vous avez beaucoup
de données et voulez y trouver des régularités. Il convient mal quand une règle simple fonctionne, quand
les erreurs sont inacceptables et inexplicables, ou quand vous n'avez aucune donnée pertinente.

### Key takeaways

- L'apprentissage automatique déduit des règles à partir d'exemples au lieu de les faire écrire à la main par un développeur.
- Un modèle est une fonction $f_\theta$ dont les paramètres sont appris en minimisant une perte sur le jeu d'entraînement.
- Les variables explicatives sont les entrées, l'étiquette est la valeur à prédire, et l'inférence applique le modèle entraîné à de nouvelles données.
- Les hyperparamètres sont choisis avant l'entraînement, alors que les paramètres sont appris pendant l'entraînement.
- L'apprentissage automatique convient mal quand une règle simple fonctionne ou quand vous n'avez aucune donnée pertinente.

## Apprentissage supervisé et non supervisé

Les grandes familles de l'apprentissage automatique se distinguent par le type de données dont elles
apprennent.

L'**apprentissage supervisé (supervised learning)** utilise des exemples étiquetés : chaque entrée est
accompagnée de la bonne réponse. Le modèle apprend à prédire $y$ à partir de $\mathbf{x}$. Deux types de tâches
dominent :

- **Régression (regression)** : prédire un nombre continu (prix d'une maison, délai de livraison).
- **Classification** : prédire une catégorie (spam ou non, quel chiffre figure sur l'image).

L'**apprentissage non supervisé (unsupervised learning)** utilise des données non étiquetées et cherche
une structure par lui-même :

- **Partitionnement (clustering)** : regrouper les exemples semblables (segments de clientèle).
- **Réduction de dimension (dimensionality reduction)** : compresser de nombreuses variables en quelques-unes
  (ACP, visualisation).
- **Détection d'anomalies (anomaly detection)** : trouver les exemples qui ne ressemblent pas aux autres.

D'autres paradigmes méritent d'être connus :

- **Apprentissage semi-supervisé (semi-supervised learning)** : quelques étiquettes et beaucoup d'exemples
  non étiquetés.
- **Apprentissage auto-supervisé (self-supervised learning)** : les étiquettes sont créées à partir des
  données elles-mêmes, par exemple en prédisant le mot suivant d'une phrase. C'est ainsi que les **grands
  modèles de langage (large language models)** sont pré-entraînés.
- **Apprentissage par renforcement (reinforcement learning)** : un agent apprend par essais et erreurs à
  partir de récompenses.

Dans le code, scikit-learn expose la même interface pour les deux familles : `fit` apprend, puis `predict`
ou `transform` applique.

```python
from sklearn.datasets import make_regression
from sklearn.linear_model import LinearRegression
from sklearn.cluster import KMeans

X, y = make_regression(n_samples=200, n_features=3, noise=5, random_state=0)
X_train, X_test, y_train = X[:150], X[150:], y[:150]

reg = LinearRegression().fit(X_train, y_train)   # supervised: needs y
predictions = reg.predict(X_test)

km = KMeans(n_clusters=3, n_init=10).fit(X_train)  # unsupervised: no y
segments = km.labels_
```

Les étiquettes sont souvent la partie la plus coûteuse d'un projet : le choix entre paradigmes est donc
autant une question de budget qu'une question technique.

### Key takeaways

- L'apprentissage supervisé utilise des exemples étiquetés : la régression prédit des nombres, la classification des catégories.
- L'apprentissage non supervisé trouve une structure sans étiquettes : partitionnement, réduction de dimension et détection d'anomalies.
- L'apprentissage auto-supervisé crée les étiquettes à partir des données elles-mêmes : c'est ainsi que les grands modèles de langage sont pré-entraînés.
- Dans scikit-learn, `fit` apprend, puis `predict` ou `transform` applique le modèle.
- Les étiquettes sont souvent la partie la plus coûteuse d'un projet : le choix du paradigme est aussi une question de budget.

## Biais, variance et surapprentissage

Le but du ML est la **généralisation (generalisation)** : bien fonctionner sur de nouvelles données, pas
seulement sur le jeu d'entraînement. Deux problèmes opposés se dressent en travers du chemin.

Le **sous-apprentissage (underfitting)** se produit quand le modèle est trop simple pour capter la vraie
régularité, par exemple une droite ajustée à une relation courbe. L'erreur d'entraînement et l'erreur de
test sont toutes deux élevées. C'est une situation de **biais élevé (high bias)** : les hypothèses du
modèle sont trop fortes.

Le **surapprentissage (overfitting)** se produit quand le modèle est si flexible qu'il mémorise les
données d'entraînement, bruit compris. L'erreur d'entraînement est très faible, mais l'erreur de test est
bien plus élevée. C'est une situation de **variance élevée (high variance)** : le modèle changerait
beaucoup s'il était entraîné sur un autre échantillon.

Pour l'erreur quadratique, l'erreur de test attendue se décompose en trois parties :

$$
\text{Expected error} = \text{Bias}^2 + \text{Variance} + \text{Irreducible noise}
$$

Augmenter la **complexité** du modèle (plus de variables, des arbres plus profonds, plus de termes
polynomiaux) réduit en général le **biais (bias)** mais augmente la variance. C'est le **compromis biais-variance
(bias-variance trade-off)** : le meilleur modèle se situe au point d'équilibre où la somme est la plus
basse. Le bruit irréductible ne peut être supprimé par aucun modèle.

```python
import numpy as np
from sklearn.preprocessing import PolynomialFeatures
from sklearn.linear_model import LinearRegression
from sklearn.pipeline import make_pipeline

rng = np.random.default_rng(0)
X = rng.uniform(-3, 3, size=(40, 1))
y = np.cos(X).ravel() + rng.normal(scale=0.2, size=40)  # curved relationship
X_train, X_test, y_train, y_test = X[:20], X[20:], y[:20], y[20:]

for degree in [1, 4, 15]:
    model = make_pipeline(PolynomialFeatures(degree), LinearRegression())
    model.fit(X_train, y_train)
    print(degree, model.score(X_train, y_train), model.score(X_test, y_test))
```

En général, le degré 1 obtient un mauvais score sur les deux jeux (sous-apprentissage), le degré 4 s'en
sort bien sur les deux, et le degré 15 obtient un score presque parfait sur les données d'entraînement
mais mauvais sur les données de test (surapprentissage).

### Key takeaways

- Le but est la généralisation : bien fonctionner sur de nouvelles données, pas seulement sur le jeu d'entraînement.
- Le sous-apprentissage correspond à un biais élevé : les erreurs d'entraînement et de test sont toutes deux élevées.
- Le surapprentissage correspond à une variance élevée : l'erreur d'entraînement est très faible, mais l'erreur de test bien plus élevée.
- Pour l'erreur quadratique, erreur attendue = biais au carré + variance + bruit irréductible.
- Plus de complexité abaisse en général le biais mais augmente la variance ; le meilleur modèle minimise leur somme.

## Combattre le surapprentissage et le sous-apprentissage

La première étape est le diagnostic : comparez les scores d'entraînement et de validation. Une **courbe
d'apprentissage (learning curve)**, qui trace les deux scores en fonction de la taille du jeu
d'entraînement, rend la situation visible.

Si le modèle est en **sous-apprentissage** (les deux scores sont mauvais) :

- Utilisez un modèle plus expressif (variables polynomiales, arbres, réseaux de neurones (neural networks)).
- Ajoutez de meilleures **variables** grâce à l'**ingénierie des variables (feature engineering)**.
- Réduisez la régularisation (regularization) et entraînez plus longtemps.

Si le modèle est en **surapprentissage** (grand écart entre entraînement et validation) :

- Obtenez **plus de données** : c'est le remède le plus fiable, car le bruit se compense.
- Simplifiez le modèle : moins de variables, des arbres moins profonds, moins de couches.
- Ajoutez de la **régularisation**, qui pénalise les **poids (weights)** élevés. La **régression ridge (ridge regression)**
  ajoute une pénalité L2 :

$$
L(\mathbf{w}) = \frac{1}{n} \sum_{i=1}^{n} (y_i - \hat{y}_i)^2 + \lambda \lVert \mathbf{w} \rVert_2^2
$$

  Un $\lambda$ plus grand donne un modèle plus simple et plus lisse. La pénalité L1 (Lasso) peut ramener
  des poids exactement à zéro, ce qui sélectionne aussi des variables.
- Utilisez l'**arrêt précoce (early stopping)**, le **dropout** ou l'**augmentation de données (data
  augmentation)** pour les réseaux de neurones.
- Utilisez des **ensembles** comme les forêts aléatoires (random forests), qui font la moyenne de
  nombreux modèles pour réduire la variance.

Les hyperparamètres comme $\lambda$ doivent être réglés sur un **jeu de validation (validation set)** ou
par **validation croisée (cross-validation)**, jamais sur le jeu de test (test set).

```python
from sklearn.datasets import make_regression
from sklearn.linear_model import Ridge
from sklearn.model_selection import cross_val_score

X_train, y_train = make_regression(n_samples=200, n_features=20, noise=10, random_state=0)

for alpha in [0.01, 1, 100]:
    scores = cross_val_score(Ridge(alpha=alpha), X_train, y_train, cv=5)
    print(alpha, scores.mean())
```

### Auto-évaluation

1. Prédire la température de demain est-il une tâche de régression ou de classification ?
2. L'**exactitude (accuracy)** d'entraînement est de 99 % et l'exactitude de validation de 70 %. Que se passe-t-il, et
   qu'essaieriez-vous ?
3. Que deviennent le biais et la variance quand vous augmentez la force de régularisation $\lambda$ ?
4. Pourquoi le jeu de test doit-il rester intact jusqu'à la toute fin d'un projet ?

### Key takeaways

- Comparez les scores d'entraînement et de validation, par exemple avec une courbe d'apprentissage, pour diagnostiquer le problème.
- Contre le sous-apprentissage, utilisez un modèle plus expressif, de meilleures variables et moins de régularisation.
- Contre le surapprentissage, obtenez plus de données, simplifiez le modèle, ajoutez de la régularisation ou utilisez des ensembles.
- La régression ridge ajoute une pénalité L2 $\lambda \lVert \mathbf{w} \rVert_2^2$ ; Lasso (L1) peut ramener des poids exactement à zéro.
- Réglez les hyperparamètres comme $\lambda$ sur des données de validation ou par validation croisée, jamais sur le jeu de test.
