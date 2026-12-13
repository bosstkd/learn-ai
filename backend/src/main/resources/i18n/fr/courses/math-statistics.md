# Statistiques

### Lesson summary

- Les statistiques descriptives résument les données par leur centre et leur dispersion.
- Un échantillon fournit des estimations de la population, avec une erreur qui diminue quand l'échantillon grandit.
- Un intervalle de confiance donne une plage de valeurs plausibles pour une quantité inconnue.
- Un test d'hypothèse se demande si un effet observé pourrait plausiblement être dû au hasard.

## Statistiques descriptives

Les probabilités partent d'un modèle (model) connu et prédisent des données. Les **statistiques** font le chemin
inverse : elles partent des données et cherchent à comprendre le processus qui les a produites. Avant
d'entraîner le moindre modèle, un AI engineer explore les données avec des **statistiques descriptives**.

Les mesures de **tendance centrale (central tendency)** résument une valeur typique :

- **Moyenne (mean)** : $\bar{x} = \frac{1}{n} \sum_{i=1}^{n} x_i$. Sensible aux valeurs extrêmes.
- **Médiane (median)** : la valeur du milieu une fois les données triées. Robuste aux **valeurs aberrantes (outliers)**.
- **Mode** : la valeur la plus fréquente, utile pour les catégories.

Les mesures de **dispersion (spread)** décrivent la façon dont les valeurs varient :

- **Variance** et **écart type (standard deviation)** :
  $s^2 = \frac{1}{n-1} \sum_{i=1}^{n} (x_i - \bar{x})^2$. Diviser par $n - 1$ au lieu de $n$ en fait une
  estimation sans **biais (bias)** de la variance de la population.
- **Étendue (range)** et **écart interquartile (interquartile range)** (IQR, la distance entre les 25e et
  75e centiles). L'IQR est robuste et sert souvent à repérer les valeurs aberrantes.

Pour décrire la relation entre deux variables, utilisez la **corrélation (correlation)**. Le coefficient de
Pearson $r$ est compris entre -1 et 1 et ne mesure que l'association *linéaire*. Retenez que **corrélation
n'est pas causalité** : les ventes de glaces et les noyades augmentent toutes deux en été.

```python
import pandas as pd

df = pd.DataFrame({"salary": [32, 35, 38, 41, 250], "age": [25, 29, 33, 38, 45]})
print(df["salary"].mean(), df["salary"].median())  # 79.2 vs 38.0
print(df.describe())
print(df.corr())
```

L'unique valeur aberrante tire la moyenne bien au-dessus de la médiane. Un grand écart entre les deux
signale rapidement une distribution **asymétrique (skewed)**, qui appelle souvent une transformation
logarithmique avant la modélisation.

### Key takeaways

- La moyenne $\bar{x}$ est sensible aux valeurs extrêmes, tandis que la médiane est robuste aux valeurs aberrantes.
- L'écart type et l'IQR mesurent la dispersion ; l'IQR sert souvent à repérer les valeurs aberrantes.
- Le coefficient de Pearson $r$ est compris entre -1 et 1 et ne mesure que l'association linéaire.
- Corrélation n'est pas causalité : deux variables peuvent augmenter ensemble pour une raison commune.
- Un grand écart entre moyenne et médiane signale une distribution asymétrique, souvent corrigée par une transformation logarithmique.

## Échantillonnage et estimation

On n'observe presque jamais une **population** entière (tous les clients, toutes les images
possibles). On observe un **échantillon (sample)** et on s'en sert pour estimer des quantités de la
population, appelées **paramètres (parameters)**, comme la vraie moyenne $\mu$. Une quantité calculée sur
l'échantillon, comme $\bar{x}$, est une **statistique (statistic)** ou un **estimateur (estimator)**.

Un bon échantillon doit être **représentatif**. L'**échantillonnage aléatoire (random sampling)** donne à
chaque membre la même chance d'être choisi. Pièges fréquents :

- **Biais de sélection (selection bias)** : n'interroger que les utilisateurs qui ont ouvert l'application
  oublie ceux qui sont partis.
- **Biais du survivant (survivorship bias)** : n'étudier que les entreprises qui ont réussi cache pourquoi
  les autres ont échoué.
- **Décalage de distribution (distribution shift)** : des données d'entraînement collectées l'an dernier
  peuvent ne plus correspondre aux utilisateurs d'aujourd'hui.

Ces biais comptent directement en apprentissage automatique (machine learning) : un modèle apprend la
distribution de son échantillon d'entraînement, pas celle que vous auriez aimé avoir.

Un estimateur varie d'un échantillon à l'autre. L'**erreur type (standard error)** mesure cette
variabilité. Pour la moyenne :

$$
\mathrm{SE}(\bar{x}) = \frac{s}{\sqrt{n}}
$$

Deux leçons en découlent. D'abord, des échantillons plus grands donnent des estimations plus précises.
Ensuite, la **précision (precision)** ne croît qu'avec $\sqrt{n}$ : pour diviser l'erreur par deux, il faut quatre fois
plus de données. Grâce au **théorème central limite (central limit theorem)**, la moyenne de l'échantillon
suit approximativement une loi normale (normal distribution) pour $n$ grand, ce qui fait fonctionner les
intervalles de confiance (confidence intervals) et les tests.

```python
import numpy as np

rng = np.random.default_rng(1)
population = rng.exponential(scale=10, size=1_000_000)
sample = rng.choice(population, size=400)
print(sample.mean(), sample.std(ddof=1) / np.sqrt(len(sample)))
```

### Key takeaways

- Une statistique calculée sur un échantillon estime un paramètre de la population, comme la vraie moyenne $\mu$.
- Un échantillon doit être représentatif ; biais de sélection, biais du survivant et décalage de distribution produisent des modèles biaisés.
- L'erreur type de la moyenne vaut $\mathrm{SE}(\bar{x}) = s / \sqrt{n}$.
- La précision croît avec $\sqrt{n}$ : quatre fois plus de données divisent l'erreur type par deux.
- Le théorème central limite rend la moyenne de l'échantillon approximativement normale pour $n$ grand.

## Intervalles de confiance

Une estimation ponctuelle comme « la durée moyenne d'une session est de 12,4 minutes » cache son
incertitude. Un **intervalle de confiance** donne une plage de valeurs plausibles. Pour une moyenne avec
un grand échantillon, l'intervalle à 95 % vaut approximativement :

$$
\bar{x} \pm 1.96 \times \frac{s}{\sqrt{n}}
$$

La bonne interprétation est subtile : si l'on répétait l'échantillonnage de nombreuses fois en
construisant un intervalle à chaque fois, environ 95 % de ces intervalles contiendraient la vraie
moyenne. Cela ne veut *pas* dire qu'il y a 95 % de probabilité que la vraie moyenne se trouve dans cet
intervalle précis ; la vraie moyenne est fixe, c'est l'intervalle qui est aléatoire.

Quand la formule est difficile à établir, par exemple pour une médiane ou un score F1, utilisez le
**bootstrap** : rééchantillonnez les données avec remise de nombreuses fois, recalculez la statistique à
chaque fois et prenez des centiles des résultats.

```python
import numpy as np

rng = np.random.default_rng(0)
data = rng.normal(50, 12, size=200)

boot = [rng.choice(data, size=len(data), replace=True).mean() for _ in range(5000)]
low, high = np.percentile(boot, [2.5, 97.5])
print(f"95% CI for the mean: [{low:.2f}, {high:.2f}]")
```

Les intervalles de confiance sont très utiles pour comparer des modèles : si le modèle A obtient 0,84 et
le modèle B 0,85 sur un petit jeu de test (test set), des intervalles qui se chevauchent vous avertissent
que la différence n'est peut-être que du bruit.

### Key takeaways

- Un intervalle à 95 % pour une moyenne avec un grand échantillon vaut approximativement $\bar{x} \pm 1.96 \times s / \sqrt{n}$.
- Un intervalle à 95 % vient d'une procédure qui capture la vraie valeur dans environ 95 % des échantillons répétés.
- La vraie moyenne est fixe et l'intervalle est aléatoire, et non l'inverse.
- Le bootstrap rééchantillonne les données avec remise et fonctionne pour presque toute statistique, comme une médiane ou un score F1.
- Des intervalles qui se chevauchent sur un petit jeu de test avertissent qu'un écart entre deux modèles n'est peut-être que du bruit.

## Tests d'hypothèse

Un **test d'hypothèse (hypothesis testing)** détermine si un effet observé est probablement réel ou dû au
hasard. La recette classique :

1. Énoncez une **hypothèse nulle (null hypothesis)** $H_0$ (pas d'effet, par exemple « le nouveau modèle a
   le même taux de clic ») et une **hypothèse alternative (alternative hypothesis)** $H_1$ (il y a un effet).
2. Choisissez un **seuil de signification (significance level)** $\alpha$, en général 0,05.
3. Calculez à partir des données une **statistique de test (test statistic)** et sa **p-value** : la
   probabilité d'observer un résultat au moins aussi extrême *si* $H_0$ était vraie.
4. Si $p < \alpha$, rejetez $H_0$ ; sinon, vous ne la rejetez pas (ce qui ne prouve pas que $H_0$ est
   vraie).

Deux types d'erreurs sont possibles :

- **Erreur de type I (Type I error)** (faux positif) : rejeter une $H_0$ vraie. Son taux est $\alpha$.
- **Erreur de type II (Type II error)** (faux négatif) : passer à côté d'un effet réel. Son taux se note
  $\beta$, et la **puissance (power)** d'un test, $1 - \beta$, augmente avec la taille de l'échantillon et
  la taille de l'effet.

Un **test A/B (A/B test)** qui compare deux variantes est un cas d'usage typique :

```python
from scipy import stats

a = [12.1, 11.8, 12.5, 13.0, 12.2, 11.9, 12.7]
b = [12.9, 13.4, 12.8, 13.6, 13.1, 13.3, 12.6]
t_stat, p_value = stats.ttest_ind(a, b, equal_var=False)
print(round(p_value, 4))
```

Méfiez-vous du **p-hacking** : tester de nombreuses variantes ou métriques jusqu'à ce que l'une soit
significative. Avec 20 tests à $\alpha = 0.05$, on attend un faux positif par le seul effet du hasard.
Des corrections comme celle de **Bonferroni** (diviser $\alpha$ par le nombre de tests) aident. Enfin,
la significativité statistique n'est pas la significativité pratique : une amélioration minuscule peut
être significative avec des millions d'utilisateurs et ne rien valoir pour autant.

### Auto-évaluation

1. Pourquoi préfère-t-on la médiane à la moyenne pour décrire des salaires ?
2. Combien de fois plus de données faut-il pour diviser l'erreur type par trois ?
3. Votre test A/B donne $p = 0.03$. Que signifie exactement ce nombre ?

### Key takeaways

- Une p-value est la probabilité de données au moins aussi extrêmes si $H_0$ était vraie, pas la probabilité que $H_0$ soit vraie.
- Si $p < \alpha$, rejetez $H_0$ ; sinon vous ne la rejetez pas, ce qui ne la prouve pas.
- Une erreur de type I est un faux positif de taux $\alpha$ ; une erreur de type II est un effet manqué de taux $\beta$.
- Tester de nombreuses variantes ouvre la porte au p-hacking ; Bonferroni divise $\alpha$ par le nombre de tests.
- Un effet statistiquement significatif peut rester trop petit pour compter en pratique.
