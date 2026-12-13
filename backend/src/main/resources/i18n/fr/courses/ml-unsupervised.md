# Apprentissage non supervisé

### Lesson summary

- L'apprentissage non supervisé trouve une structure dans des données sans étiquettes.
- Le partitionnement, comme k-means, regroupe les exemples semblables.
- La réduction de dimension, comme l'ACP, conserve les directions les plus informatives des données.
- La détection d'anomalies signale les exemples rares qui ne suivent pas le schéma habituel.

## Apprendre sans étiquettes

En **apprentissage supervisé (supervised learning)**, chaque exemple est accompagné d'une cible $y$. En
**apprentissage non supervisé (unsupervised learning)**, nous n'avons que les entrées $X$ et nous y cherchons une
structure. Les étiquettes coûtent cher, alors que les données brutes (journaux, images, transactions, documents)
abondent : les méthodes (methods) non supervisées sont donc partout en pratique.

Trois familles de tâches couvrent la plupart des cas d'usage :

- **Partitionnement (clustering)** : regrouper les exemples semblables, par exemple pour segmenter une clientèle
  ou classer des tickets de support par sujet.
- **Réduction de dimension (dimensionality reduction)** : condenser de nombreuses **variables (features)** en
  quelques-unes, pour visualiser les données, éliminer du bruit ou accélérer les modèles (models) suivants.
- **Détection d'anomalies (anomaly detection)** : trouver les exemples rares qui ne ressemblent pas au reste,
  comme des paiements frauduleux ou des capteurs défaillants.

Les résultats non supervisés sont plus difficiles à évaluer, car il n'y a pas de **vérité terrain (ground truth)**.
Vous vous appuyez sur des scores internes (les clusters sont-ils compacts et bien séparés ?), sur l'inspection
visuelle et, surtout, sur des experts du domaine qui vérifient si la structure découverte est utile.

La plupart de ces méthodes reposent sur des **distances** entre points : la **mise à l'échelle des variables
(feature scaling)** est donc indispensable. Si une colonne est un revenu en euros et une autre un âge en années,
le revenu dominera chaque distance. Standardisez d'abord :

```python
from sklearn.datasets import make_blobs
from sklearn.preprocessing import StandardScaler

X, _ = make_blobs(n_samples=500, centers=4, n_features=5, random_state=0)  # labels ignored
X_scaled = StandardScaler().fit_transform(X)
```

### Key takeaways

- L'apprentissage non supervisé trouve une structure dans des entrées $X$ non étiquetées, sans cible $y$.
- Les trois grandes tâches sont le partitionnement, la réduction de dimension et la détection d'anomalies.
- Sans vérité terrain, validez les résultats par des scores internes, l'inspection visuelle et des experts du domaine.
- Mettez les variables à l'échelle avant toute méthode fondée sur des distances, sinon les colonnes aux grandes valeurs dominent chaque distance.

## Partitionnement

**k-means** est l'algorithme classique. Vous choisissez le nombre de clusters $k$, et l'algorithme alterne deux
étapes jusqu'à se stabiliser :

1. Affecter chaque point au **centroïde (centroid)** le plus proche.
2. Déplacer chaque centroïde à la moyenne des points qui lui sont affectés.

Il minimise l'**inertie (inertia)**, la somme des carrés des distances au centroïde le plus proche :

$$
J = \sum_{i=1}^{n} \min_{j} \lVert \mathbf{x}_i - \boldsymbol{\mu}_j \rVert^2
$$

```python
from sklearn.cluster import KMeans
from sklearn.metrics import silhouette_score

for k in range(2, 8):
    km = KMeans(n_clusters=k, n_init=10, random_state=0).fit(X_scaled)
    print(k, km.inertia_, silhouette_score(X_scaled, km.labels_))
```

Pour choisir $k$, tracez l'inertie en fonction de $k$ et cherchez un « coude », ou maximisez le **score de
silhouette (silhouette score)** (entre $-1$ et $1$ ; plus il est élevé, plus les clusters sont serrés et bien
séparés).

k-means suppose des clusters à peu près sphériques et de tailles semblables. Alternatives :

- **DBSCAN** regroupe les points des régions denses, trouve des clusters de toute forme, n'a pas besoin de $k$
  et étiquette les points isolés comme du bruit.
- Le **partitionnement hiérarchique (agglomératif)** fusionne pas à pas les groupes les plus proches et produit
  un dendrogramme que l'on peut couper à n'importe quel niveau.
- Les **modèles de mélange gaussien (Gaussian mixture models)** donnent des appartenances aux clusters souples et
  probabilistes.

### Key takeaways

- L'algorithme k-means alterne l'affectation des points au centroïde le plus proche et le déplacement de chaque centroïde à la moyenne de ses points.
- L'objectif de k-means est l'inertie, la somme des carrés des distances au centroïde le plus proche.
- Choisissez $k$ grâce au coude de la courbe d'inertie ou en maximisant le score de silhouette.
- L'algorithme k-means suppose des clusters à peu près sphériques et de tailles semblables.
- DBSCAN trouve des clusters de toute forme sans $k$ et étiquette les points isolés comme du bruit.

## Réduction de dimension

Les jeux de données réels peuvent compter des centaines ou des milliers de variables. En grande dimension, les
distances perdent de leur sens (la **malédiction de la dimension (curse of dimensionality)**), les modèles sont
plus lents et les graphiques deviennent impossibles.

L'**analyse en composantes principales (principal component analysis)** (ACP, ou PCA en anglais) trouve de
nouveaux axes, les **composantes principales (principal components)**, orthogonaux et ordonnés selon la variance
qu'ils capturent. Projeter sur les $d$ premières composantes conserve le plus d'information possible en $d$
dimensions. Mathématiquement, les composantes sont les **vecteurs propres (eigenvectors)** de la **matrice de
covariance (covariance matrix)**, et chaque valeur propre (eigenvalue) donne la variance le long de sa composante.

```python
from sklearn.decomposition import PCA

pca = PCA(n_components=0.95)          # keep 95% of the variance
X_reduced = pca.fit_transform(X_scaled)
print(X_reduced.shape, pca.explained_variance_ratio_[:3])
```

L'ACP est linéaire, rapide et réversible (approximativement), ce qui en fait un bon choix par défaut pour la
compression et le débruitage. Pour la **visualisation** de données complexes, des méthodes non linéaires comme
**t-SNE** et **UMAP** placent les points semblables près les uns des autres en 2D. Elles sont excellentes pour
explorer des plongements (embeddings), mais les distances entre clusters éloignés sur leurs graphiques ne sont
pas fiables, et il ne faut pas les utiliser comme étape générale de prétraitement.

Dans les systèmes d'IA modernes, les **plongements** produits par des réseaux de neurones (neural networks)
jouent un rôle semblable : ils associent du texte ou des images à des vecteurs denses dont la géométrie reflète
le sens. Le partitionnement et l'ACP sont souvent appliqués par-dessus ces plongements.

### Key takeaways

- En grande dimension, les distances perdent de leur sens : c'est la malédiction de la dimension.
- L'ACP projette sur des composantes orthogonales ordonnées selon la variance qu'elles capturent.
- Les composantes principales sont les vecteurs propres de la matrice de covariance.
- `PCA(n_components=0.95)` garde assez de composantes pour conserver 95 % de la variance.
- Les méthodes non linéaires comme t-SNE et UMAP servent à la visualisation, pas au prétraitement général.

## Détection d'anomalies

Une **anomalie** (ou valeur aberrante, outlier) est une observation qui s'écarte fortement du schéma normal.
Comme les anomalies sont rares et souvent non étiquetées, on pose généralement le problème de façon non
supervisée : apprendre à quoi ressemble la « normale », puis signaler ce qui n'y correspond pas.

Approche statistique simple : calculez un **z-score** $z = \frac{x - \mu}{\sigma}$ par variable et signalez les
valeurs telles que $|z| > 3$. Cela fonctionne pour une variable unique à distribution en cloche, mais pas pour des
données multivariées complexes.

**Isolation Forest** construit des arbres aléatoires qui découpent les données à des seuils pris au hasard. Les
anomalies sont peu nombreuses et différentes : elles se retrouvent isolées après très peu de découpages ; une
longueur moyenne de chemin courte signifie un score d'anomalie élevé.

```python
from sklearn.ensemble import IsolationForest

detector = IsolationForest(contamination=0.01, random_state=0)
labels = detector.fit_predict(X_scaled)   # -1 = anomaly, 1 = normal
print((labels == -1).sum(), "suspicious rows")
```

Parmi les autres options figurent le **Local Outlier Factor** (un point situé dans un voisinage beaucoup plus
clairsemé que celui de ses voisins est suspect), la distance au centroïde k-means le plus proche et les
**autoencodeurs (autoencoders)**, des réseaux de neurones dont l'erreur de reconstruction est élevée pour les
entrées inhabituelles.

Le paramètre `contamination` fixe la part attendue d'anomalies, et donc le seuil. Réglez-le avec des experts du
domaine, et évaluez sur un petit échantillon étiqueté quand vous le pouvez.

### Auto-évaluation

1. Pourquoi k-means donne-t-il de mauvais clusters sur des données non mises à l'échelle ?
2. Que conserve `PCA(n_components=0.95)` ?
3. Pourquoi les anomalies sont-elles isolées plus vite par des découpages aléatoires ?
4. Quand choisiriez-vous DBSCAN plutôt que k-means ?

### Key takeaways

- La détection d'anomalies apprend à quoi ressemblent les données normales et signale ce qui n'y correspond pas.
- Une règle de z-score signale les valeurs telles que $|z| > 3$, mais ne convient qu'à une variable unique en cloche.
- Isolation Forest signale comme anomalies les points isolés après très peu de découpages aléatoires.
- Le Local Outlier Factor, la distance au centroïde et l'erreur de reconstruction d'un autoencodeur sont d'autres options.
- Le paramètre `contamination` fixe la part attendue d'anomalies ; réglez-le avec des experts du domaine.
