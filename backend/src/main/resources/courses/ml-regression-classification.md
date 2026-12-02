# Regression and Classification

## Linear regression

**Linear regression** is the simplest supervised model and the foundation of many others. It
predicts a continuous target as a weighted sum of the features plus a bias:

$$
\hat{y} = w_1 x_1 + w_2 x_2 + \dots + w_d x_d + b = \mathbf{w}^\top \mathbf{x} + b
$$

Each **weight** $w_j$ tells you how much the prediction changes when feature $x_j$ increases by one
unit, all other features being fixed. This makes the model easy to **interpret**.

Training finds the weights that minimise the **mean squared error** (MSE):

$$
\text{MSE} = \frac{1}{n} \sum_{i=1}^{n} (y_i - \hat{y}_i)^2
$$

For linear regression there is a closed-form solution (the normal equation), but large problems use
gradient descent. Both reach the same answer because the MSE of a linear model is **convex**: every
local minimum is a global minimum.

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

Practical tips:

- **Scale** features (for example with `StandardScaler`) when you use regularisation or gradient
  descent, and when you want to compare weight magnitudes.
- Linear does not mean straight lines only: adding **polynomial** or interaction features lets the
  model fit curves while staying linear in its weights.
- Strongly correlated features (**multicollinearity**) make individual weights unstable; **Ridge**
  (L2) or **Lasso** (L1) regularisation helps.
- Look at the **residuals** $y_i - \hat{y}_i$: visible patterns mean the model misses structure.

## Logistic regression

For classification, we need probabilities, not unbounded numbers. **Logistic regression** takes the
same linear score $z = \mathbf{w}^\top \mathbf{x} + b$ and squashes it into the interval $(0, 1)$ with
the **sigmoid** function:

$$
P(y = 1 \mid \mathbf{x}) = \sigma(z) = \frac{1}{1 + e^{-z}}
$$

The model predicts class 1 when the probability exceeds a **threshold**, 0.5 by default. The set of
points where $z = 0$ is the **decision boundary**, which is a straight line (or a hyperplane) in
feature space. Despite its name, logistic regression is a classification model.

It is trained by minimising the **binary cross-entropy** (also called log loss), which heavily
penalises confident wrong predictions:

$$
L = -\frac{1}{n} \sum_{i=1}^{n} \Big[ y_i \log \hat{p}_i + (1 - y_i) \log (1 - \hat{p}_i) \Big]
$$

For more than two classes, **softmax regression** (multinomial logistic regression) produces one
probability per class, and the probabilities sum to 1.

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

Moving the threshold trades **precision** for **recall**: a fraud detector may accept more false
alarms to miss fewer frauds. Logistic regression is fast, usually well calibrated and interpretable, which
makes it the go-to **baseline** for classification. A logistic regression is also exactly a neural
network with a single neuron and a sigmoid activation.

## Decision trees

A **decision tree** predicts by asking a sequence of yes/no questions about the features: "is income
above 40k?", then "is age below 30?", until it reaches a **leaf** that holds the prediction. For
classification, the leaf predicts the majority class; for regression, the average target value.

The tree is built greedily from the top. At each node, the algorithm tries possible splits and picks
the one that makes the child nodes most **pure**. For classification, purity is often measured with
the **Gini impurity**:

$$
G = 1 - \sum_{k=1}^{K} p_k^2
$$

where $p_k$ is the share of class $k$ in the node. A pure node has $G = 0$. **Entropy** is a common
alternative. For regression, splits minimise the variance of the target in each child.

Strengths of trees:

- Easy to visualise and explain to non-experts.
- Handle numerical and categorical features (scikit-learn still expects categories encoded as
  numbers), with no need for scaling.
- Capture non-linear relationships and interactions automatically.

Their big weakness is **overfitting**: an unrestricted tree keeps splitting until each leaf contains
a single example, memorising the training set. Small changes in data can also produce a very
different tree (high variance). Control complexity with hyperparameters such as `max_depth`,
`min_samples_leaf` or pruning.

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

## Ensembles: bagging and boosting

An **ensemble** combines many models to get a stronger one. Trees are ideal building blocks because
they are fast and flexible. Two strategies dominate.

**Bagging** (bootstrap aggregating) trains many models independently, each on a random resample of
the data, and averages their predictions. Averaging cancels out individual errors, which mainly
reduces **variance**. A **random forest** is bagging of deep trees, with an extra twist: each split
only considers a random subset of features, so the trees are less correlated. Random forests are
robust, need little tuning and provide **feature importances**.

**Boosting** trains models sequentially, each new model focusing on the errors of the previous ones.
In **gradient boosting**, each small tree is fitted to the residuals (more precisely, the negative
gradient of the loss) of the current ensemble, and its contribution is scaled by a **learning rate**:

$$
F_m(\mathbf{x}) = F_{m-1}(\mathbf{x}) + \eta \, h_m(\mathbf{x})
$$

Boosting mainly reduces **bias** and often gives the best results on tabular data. Popular libraries
include **XGBoost**, **LightGBM** and **CatBoost**. Boosting needs more careful tuning (number of
trees, learning rate, depth) and can overfit if run too long, so use **early stopping** on a
validation set.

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

A good workflow: start with a linear or logistic baseline, then try a random forest, then gradient
boosting, and keep the more complex model only if it clearly wins on validation data.

## Key takeaways

- Linear regression predicts $\mathbf{w}^\top \mathbf{x} + b$ and minimises mean squared error.
- Logistic regression applies a sigmoid to a linear score, outputs probabilities and minimises
  cross-entropy; the threshold trades precision for recall.
- Decision trees split on features to create pure leaves; they are interpretable but overfit easily.
- Bagging (random forests) averages independent trees to reduce variance.
- Boosting (gradient boosting) adds trees sequentially to correct errors and reduce bias.
- Always start with a simple baseline before reaching for ensembles.

**Self-check:**

1. Why is logistic regression called a classification model despite its name?
2. What does a Gini impurity of 0 tell you about a node?
3. Which ensemble method mainly reduces variance, and which mainly reduces bias?
4. Why do tree-based models not need feature scaling?
