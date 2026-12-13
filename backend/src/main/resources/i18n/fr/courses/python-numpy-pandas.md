# NumPy et pandas

### Lesson summary

- Les tableaux NumPy stockent des nombres d'un seul type et calculent sur des tableaux entiers sans boucles Python.
- Le broadcasting étire les formes compatibles, et les agrégations comme `mean` s'appliquent le long d'un axe.
- Les DataFrames pandas sont des tables étiquetées pour charger, filtrer, regrouper et nettoyer des données.

## Tableaux NumPy

NumPy fournit le **ndarray** : une grille de nombres d'un seul type, stockée de façon contiguë en mémoire. Les
opérations sur des **tableaux (arrays)** entiers s'exécutent en code C optimisé, souvent 100 fois plus vite que des
boucles Python.

```python
import numpy as np

x = np.array([1.0, 2.0, 3.0])
w = np.array([0.5, -1.0, 2.0])

print(x * 2)          # element-wise: [2. 4. 6.]
print(x @ w)          # dot product: 4.5
print(x.shape)        # (3,)
```

```output
[2. 4. 6.]
4.5
(3,)
```

Le produit scalaire (dot product) que vous venez de calculer est au cœur de chaque couche d'un réseau de neurones
(neural network) :

$$
x \cdot w = \sum_{i=1}^{n} x_i w_i
$$

Créez rapidement des tableaux avec `np.zeros((2, 3))`, `np.ones(5)`, `np.arange(10)` ou
`np.random.default_rng(0).normal(size=(3, 3))`.

> **À retenir :** si vous écrivez une boucle `for` sur des nombres, il existe probablement une fonction NumPy
> vectorisée pour cela.

### Key takeaways

- Un `ndarray` NumPy est une grille de nombres d'un seul type, stockée de façon contiguë en mémoire.
- Vectorisez : opérez sur des tableaux entiers en code C optimisé, pas élément par élément.
- `x * 2` agit élément par élément, tandis que `x @ w` calcule le produit scalaire.
- Le produit scalaire $x \cdot w = \sum_i x_i w_i$ est au cœur de chaque couche d'un réseau de neurones.
- Créez des tableaux avec `np.zeros`, `np.ones`, `np.arange` ou `np.random.default_rng(0).normal`.

## Broadcasting et agrégation

Le **broadcasting** permet à NumPy de combiner des tableaux de formes différentes en étirant virtuellement le plus
petit :

```python
X = np.array([[1, 2, 3],
              [4, 5, 6]])         # shape (2, 3)
X - X.mean(axis=0)               # centre each column
```

Les agrégations résument les données le long d'un **axe** (axis) : `axis=0` descend le long des lignes (un résultat
par colonne), `axis=1` parcourt les colonnes (un résultat par ligne).

```python
X.sum()          # 21
X.mean(axis=0)   # [2.5 3.5 4.5]
X.max(axis=1)    # [3 6]
```

Standardiser une variable utilise la moyenne $\mu$ et l'écart type (standard deviation) $\sigma$ :
$z = \frac{x - \mu}{\sigma}$. Vous l'appliquerez avant d'entraîner de nombreux modèles (models).

### Key takeaways

- Le broadcasting combine des tableaux de formes différentes en étirant virtuellement le plus petit.
- `X - X.mean(axis=0)` centre chaque colonne d'une matrice.
- Connaissez vos axes : `axis=0` donne un résultat par colonne, `axis=1` un résultat par ligne.
- Standardisez une variable avec $z = \frac{x - \mu}{\sigma}$ avant d'entraîner de nombreux modèles.

## DataFrames pandas

**pandas** ajoute des données tabulaires étiquetées au-dessus de NumPy. Un `DataFrame` est une table ; chaque
colonne est une `Series`.

```python
import pandas as pd

df = pd.DataFrame({
    "model": ["a", "b", "c"],
    "accuracy": [0.81, 0.92, 0.88],
    "params_m": [11, 25, 60],
})

df.head()                               # first rows
df[df["accuracy"] > 0.85]               # filter rows
df.sort_values("params_m")              # sort
df["acc_per_m"] = df["accuracy"] / df["params_m"]
```

Chargez de vraies données avec `pd.read_csv("data.csv")` et résumez-les avec `df.describe()` ou
`df.groupby("column").mean()`.

### Key takeaways

- NumPy = tableaux numériques rapides ; pandas = tables étiquetées construites au-dessus de NumPy.
- Un `DataFrame` est une table et chacune de ses colonnes est une `Series`.
- Filtrez les lignes avec `df[df["accuracy"] > 0.85]` et triez-les avec `df.sort_values`.
- Chargez des données avec `pd.read_csv` et résumez-les avec `df.describe()` ou `df.groupby(...).mean()`.
