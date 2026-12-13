# Algèbre linéaire

### Lesson summary

- Les vecteurs représentent les points de données, les caractéristiques et les plongements sous forme de listes de nombres.
- Le produit scalaire mesure l'alignement, et la similarité cosinus compare des directions quelle que soit la longueur.
- Les matrices transforment les vecteurs, et une couche de réseau de neurones est une multiplication matricielle.

## Vecteurs

Un **vecteur (vector)** est une liste ordonnée de nombres. En apprentissage automatique (machine learning), un point
de données (une image, le plongement (embedding) d'une phrase, un client) est représenté par un **vecteur de
caractéristiques (features)** :

$$
\mathbf{v} = \begin{bmatrix} v_1 \\ v_2 \\ \vdots \\ v_n \end{bmatrix} \in \mathbb{R}^n
$$

Les vecteurs s'additionnent composante par composante et peuvent être multipliés par un nombre :

$$
\mathbf{u} + \mathbf{v} = \begin{bmatrix} u_1 + v_1 \\ u_2 + v_2 \end{bmatrix}, \qquad
c\,\mathbf{v} = \begin{bmatrix} c v_1 \\ c v_2 \end{bmatrix}
$$

Géométriquement, additionner deux vecteurs revient à les placer bout à bout :

![Vector addition: u + v drawn tip to tail](assets/vector-addition.svg)

La **longueur** (ou **norme (norm)**) d'un vecteur est $\lVert \mathbf{v} \rVert = \sqrt{v_1^2 + \dots + v_n^2}$.

### Key takeaways

- Un vecteur est une liste ordonnée de nombres ; en apprentissage automatique, chaque point de données est un vecteur de caractéristiques.
- Les vecteurs s'additionnent composante par composante et peuvent être multipliés par un nombre.
- Géométriquement, additionner deux vecteurs revient à les placer bout à bout.
- La norme d'un vecteur est $\lVert \mathbf{v} \rVert = \sqrt{v_1^2 + \dots + v_n^2}$.

## Produit scalaire et similarité

Le **produit scalaire (dot product)** multiplie les composantes correspondantes et additionne les résultats :

$$
\mathbf{u} \cdot \mathbf{v} = \sum_{i=1}^{n} u_i v_i = \lVert \mathbf{u} \rVert \, \lVert \mathbf{v} \rVert \cos\theta
$$

En divisant par les normes, on obtient la **similarité cosinus (cosine similarity)**, qui va de $-1$ (sens opposés)
à $1$ (même direction). C'est ainsi que les systèmes de recherche comparent les plongements de textes :

```python
import numpy as np

def cosine_similarity(u: np.ndarray, v: np.ndarray) -> float:
    return float(u @ v / (np.linalg.norm(u) * np.linalg.norm(v)))

print(cosine_similarity(np.array([1, 0]), np.array([1, 1])))  # 0.707...
```

> **À retenir :** produit scalaire grand et positif = les vecteurs pointent dans le même sens.

### Key takeaways

- Le produit scalaire multiplie les composantes correspondantes et les additionne : $\mathbf{u} \cdot \mathbf{v} = \sum_i u_i v_i$.
- Le produit scalaire mesure l'alignement ; la similarité cosinus le normalise en divisant par les normes.
- La similarité cosinus va de $-1$ (sens opposés) à $1$ (même direction).
- Les systèmes de recherche comparent les plongements de textes avec la similarité cosinus.

## Matrices

Une **matrice (matrix)** est une grille rectangulaire de nombres à $m$ lignes et $n$ colonnes : $A \in \mathbb{R}^{m \times n}$.
Multiplier une matrice par un vecteur transforme ce vecteur : c'est exactement ce que fait une **couche (layer)** de
réseau de neurones (neural network) :

$$
\mathbf{y} = W\mathbf{x} + \mathbf{b}
$$

Le produit $AB$ est défini quand le nombre de colonnes de $A$ est égal au nombre de lignes de $B$ ; le coefficient
$(i, j)$ est le produit scalaire de la ligne $i$ de $A$ par la colonne $j$ de $B$.

```python
W = np.array([[1, 2],
              [0, 1]])
x = np.array([3, 4])
print(W @ x)        # [11  4]
print(W.T)          # transpose: rows become columns
```

Propriétés clés à retenir :

- $AB \neq BA$ en général (l'ordre compte).
- $(AB)^\top = B^\top A^\top$.
- La matrice identité $I$ laisse les vecteurs inchangés : $I\mathbf{x} = \mathbf{x}$.

### Key takeaways

- Les points de données sont des vecteurs ; les couches sont des matrices, comme dans $\mathbf{y} = W\mathbf{x} + \mathbf{b}$.
- Vérifiez les dimensions avant de multiplier : $(m \times n)(n \times p) = (m \times p)$.
- Le coefficient $(i, j)$ de $AB$ est le produit scalaire de la ligne $i$ de $A$ par la colonne $j$ de $B$.
- L'ordre compte : $AB \neq BA$ en général, et $(AB)^\top = B^\top A^\top$.
- La matrice identité laisse les vecteurs inchangés : $I\mathbf{x} = \mathbf{x}$.
