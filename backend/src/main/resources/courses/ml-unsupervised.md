# Unsupervised Learning

### Lesson summary

- Unsupervised learning finds structure in data that has no labels.
- Clustering, such as k-means, groups similar examples together.
- Dimensionality reduction, such as PCA, keeps the most informative directions of the data.
- Anomaly detection flags the rare examples that do not fit the usual pattern.

## Learning without labels

In **supervised learning** every example comes with a target $y$. In **unsupervised learning** we only
have the inputs $X$ and look for structure in them. Labels are expensive, while raw data (logs, images,
transactions, documents) is abundant, so unsupervised methods are everywhere in practice.

Three families of tasks cover most use cases:

- **Clustering**: group similar examples together, for example customer segmentation or grouping
  support tickets by topic.
- **Dimensionality reduction**: compress many features into a few, to visualise data, remove noise or
  speed up later models.
- **Anomaly detection**: find rare examples that do not look like the rest, such as fraudulent
  payments or failing sensors.

Unsupervised results are harder to evaluate because there is no ground truth. You rely on internal
scores (how compact and separated are the clusters?), on visual inspection and, above all, on domain
experts who check whether the discovered structure is useful.

Most of these methods depend on **distances** between points, so **feature scaling** is essential.
If one column is income in euros and another is age in years, income will dominate every distance.
Standardise first:

```python
from sklearn.datasets import make_blobs
from sklearn.preprocessing import StandardScaler

X, _ = make_blobs(n_samples=500, centers=4, n_features=5, random_state=0)  # labels ignored
X_scaled = StandardScaler().fit_transform(X)
```

### Key takeaways

- Unsupervised learning finds structure in unlabelled inputs $X$, with no target $y$.
- The three main tasks are clustering, dimensionality reduction and anomaly detection.
- With no ground truth, validate results with internal scores, visual inspection and domain experts.
- Scale features before any distance-based method, otherwise large-valued columns dominate every distance.

## Clustering

**k-means** is the classic algorithm. You choose the number of clusters $k$, and the algorithm
alternates two steps until it stabilises:

1. Assign each point to the nearest **centroid**.
2. Move each centroid to the mean of the points assigned to it.

It minimises the **inertia**, the sum of squared distances to the closest centroid:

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

To choose $k$, plot inertia against $k$ and look for an "elbow", or maximise the **silhouette score**
(between $-1$ and $1$; higher means tight, well-separated clusters).

k-means assumes roughly spherical clusters of similar size. Alternatives:

- **DBSCAN** groups points in dense regions, finds clusters of any shape, does not need $k$ and labels
  isolated points as noise.
- **Hierarchical (agglomerative) clustering** merges the closest groups step by step and produces a
  dendrogram you can cut at any level.
- **Gaussian mixture models** give soft, probabilistic cluster memberships.

### Key takeaways

- The k-means algorithm alternates assigning points to the nearest centroid and moving each centroid to the mean of its points.
- The k-means objective is inertia, the sum of squared distances to the closest centroid.
- Choose $k$ with the elbow of the inertia curve or by maximising the silhouette score.
- The k-means algorithm assumes roughly spherical clusters of similar size.
- DBSCAN finds clusters of any shape without $k$ and labels isolated points as noise.

## Dimensionality reduction

Real datasets can have hundreds or thousands of features. In high dimensions distances become less
meaningful (the **curse of dimensionality**), models are slower and plots are impossible.

**Principal Component Analysis (PCA)** finds new axes, the **principal components**, that are
orthogonal and ordered by how much variance they capture. Projecting onto the first $d$ components
keeps as much information as possible in $d$ dimensions. Mathematically, the components are the
eigenvectors of the covariance matrix, and each eigenvalue gives the variance along its component.

```python
from sklearn.decomposition import PCA

pca = PCA(n_components=0.95)          # keep 95% of the variance
X_reduced = pca.fit_transform(X_scaled)
print(X_reduced.shape, pca.explained_variance_ratio_[:3])
```

PCA is linear, fast and reversible (approximately), which makes it a good default for compression and
denoising. For **visualisation** of complex data, non-linear methods such as **t-SNE** and **UMAP**
place similar points close together in 2D. They are great for exploring embeddings, but distances
between far-apart clusters in their plots are not reliable, and they should not be used as a general
preprocessing step.

In modern AI systems, **embeddings** produced by neural networks play a similar role: they map text or
images to dense vectors where geometry reflects meaning. Clustering and PCA are often applied on top of
those embeddings.

### Key takeaways

- In high dimensions, distances become less meaningful: this is the curse of dimensionality.
- PCA projects onto orthogonal components ordered by the variance they capture.
- The principal components are the eigenvectors of the covariance matrix.
- `PCA(n_components=0.95)` keeps enough components to retain 95% of the variance.
- Non-linear methods such as t-SNE and UMAP are for visualisation, not for general preprocessing.

## Anomaly detection

An **anomaly** (or outlier) is an observation that deviates strongly from the normal pattern. Because
anomalies are rare and often unlabelled, this is usually framed as an unsupervised problem: learn what
"normal" looks like, then flag what does not fit.

Simple statistical approach: compute a **z-score** $z = \frac{x - \mu}{\sigma}$ per feature and flag
values with $|z| > 3$. This works for one feature with a bell-shaped distribution, but not for complex
multivariate data.

**Isolation Forest** builds random trees that split the data at random thresholds. Anomalies are few and
different, so they get isolated after very few splits; a short average path length means a high anomaly
score.

```python
from sklearn.ensemble import IsolationForest

detector = IsolationForest(contamination=0.01, random_state=0)
labels = detector.fit_predict(X_scaled)   # -1 = anomaly, 1 = normal
print((labels == -1).sum(), "suspicious rows")
```

Other options include **Local Outlier Factor** (a point in a much sparser neighbourhood than its
neighbours is suspicious), distance to the nearest k-means centroid, and **autoencoders**, neural
networks whose reconstruction error is high for unusual inputs.

The `contamination` parameter sets the expected share of anomalies and therefore the threshold. Tune it
with domain experts, and evaluate on a small labelled sample when you can.

### Self-check

1. Why does k-means give poor clusters on unscaled data?
2. What does `PCA(n_components=0.95)` keep?
3. Why are anomalies isolated faster by random splits?
4. When would you choose DBSCAN rather than k-means?

### Key takeaways

- Anomaly detection learns what normal data looks like and flags what does not fit.
- A z-score rule flags values with $|z| > 3$, but only suits a single bell-shaped feature.
- Isolation Forest flags points isolated after very few random splits as anomalies.
- Local Outlier Factor, centroid distance and autoencoder reconstruction error are other options.
- The `contamination` parameter sets the expected share of anomalies; tune it with domain experts.
