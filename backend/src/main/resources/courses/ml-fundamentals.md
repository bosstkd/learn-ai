# Machine Learning Fundamentals

### Lesson summary

- Machine learning learns patterns from examples instead of handwritten rules.
- Supervised learning uses labelled examples; unsupervised learning finds structure without labels.
- Overfitting memorises noise, underfitting misses the pattern: the bias-variance trade-off.
- More data, regularisation and simpler or richer models are the main levers against both.

## What is machine learning?

In traditional programming, a developer writes explicit rules: "if the email contains these words,
mark it as spam". In **machine learning** (ML), we give the computer **examples** and let an algorithm
infer the rules. The result of training is a **model**: a function with learned **parameters** that
maps inputs to outputs.

Some vocabulary you will use every day:

- **Features** ($\mathbf{x}$): the input variables, such as the size, location and age of a house.
- **Label** or **target** ($y$): the value we want to predict, such as the price.
- **Dataset**: a table of examples, one row per example and one column per feature.
- **Training**: adjusting the parameters to minimise a **loss function** that measures prediction
  errors.
- **Inference**: using the trained model on new data.
- **Hyperparameters**: settings chosen *before* training (tree depth, learning rate), as opposed to
  parameters learned *during* training.

Formally, we look for a function $f_\theta$ with parameters $\theta$ that minimises the average loss
over the training set:

$$
\theta^* = \arg\min_{\theta} \frac{1}{n} \sum_{i=1}^{n} \ell\big(f_\theta(\mathbf{x}_i), y_i\big)
$$

Machine learning is a good fit when rules are too complex to write by hand (recognising faces), when
the environment changes (fraud patterns), or when you have lots of data and want to find patterns in
it. It is a poor fit when a simple rule works, when errors are unacceptable and unexplainable, or when
you have no relevant data.

### Key takeaways

- Machine learning infers rules from examples instead of having a developer write them by hand.
- A model is a function $f_\theta$ whose parameters are learned by minimising a loss over the training set.
- Features are the inputs, the label is the value to predict, and inference applies the trained model to new data.
- Hyperparameters are chosen before training, whereas parameters are learned during training.
- Machine learning is a poor fit when a simple rule works or when you have no relevant data.

## Supervised vs unsupervised learning

The main families of machine learning differ by the kind of data they learn from.

**Supervised learning** uses labelled examples: each input comes with the correct answer. The model
learns to map $\mathbf{x}$ to $y$. Two task types dominate:

- **Regression**: predict a continuous number (house price, delivery time).
- **Classification**: predict a category (spam or not, which digit is in the image).

**Unsupervised learning** uses unlabelled data and looks for structure on its own:

- **Clustering**: group similar examples (customer segments).
- **Dimensionality reduction**: compress many features into a few (PCA, visualisation).
- **Anomaly detection**: find examples that look unlike the rest.

Other paradigms are worth knowing:

- **Semi-supervised learning**: a few labels and many unlabelled examples.
- **Self-supervised learning**: labels are created from the data itself, for example predicting the
  next word in a sentence. This is how large language models are pre-trained.
- **Reinforcement learning**: an agent learns by trial and error from rewards.

In code, scikit-learn exposes the same interface for both families: `fit` learns, then `predict` or
`transform` applies.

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

Labels are often the most expensive part of a project, so the choice between paradigms is as much a
budget question as a technical one.

### Key takeaways

- Supervised learning uses labelled examples: regression predicts numbers, classification predicts categories.
- Unsupervised learning finds structure without labels: clustering, dimensionality reduction and anomaly detection.
- Self-supervised learning creates labels from the data itself, which is how large language models are pre-trained.
- In scikit-learn, `fit` learns, then `predict` or `transform` applies the model.
- Labels are often the most expensive part of a project, so the choice of paradigm is also a budget question.

## Bias, variance and overfitting

The goal of ML is **generalisation**: performing well on new data, not just on the training set. Two
opposite problems get in the way.

**Underfitting** happens when the model is too simple to capture the real pattern, for example a
straight line fitted to a curved relationship. Both training error and test error are high. This is a
**high-bias** situation: the model's assumptions are too strong.

**Overfitting** happens when the model is so flexible that it memorises the training data, including
its noise. Training error is very low, but test error is much higher. This is a **high-variance**
situation: the model would change a lot if trained on a different sample.

For squared error, the expected test error decomposes into three parts:

$$
\text{Expected error} = \text{Bias}^2 + \text{Variance} + \text{Irreducible noise}
$$

Increasing model **complexity** (more features, deeper trees, more polynomial terms) usually reduces
bias but increases variance. This is the **bias-variance trade-off**: the best model sits at the
sweet spot where the sum is lowest. The irreducible noise cannot be removed by any model.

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

Typically, degree 1 scores poorly on both sets (underfitting), degree 4 does well on both, and degree
15 scores almost perfectly on training data but badly on test data (overfitting).

### Key takeaways

- The goal is generalisation: performing well on new data, not just on the training set.
- Underfitting means high bias: training and test errors are both high.
- Overfitting means high variance: training error is very low, but test error is much higher.
- For squared error, expected error = bias squared + variance + irreducible noise.
- More complexity usually lowers bias but raises variance; the best model minimises their sum.

## Fighting overfitting and underfitting

The first step is diagnosis: compare training and validation scores. A **learning curve**, which
plots both scores against the training set size, makes the situation visible.

If the model **underfits** (both scores poor):

- Use a more expressive model (polynomial features, trees, neural networks).
- Add better **features** through feature engineering.
- Reduce regularisation and train longer.

If the model **overfits** (large gap between training and validation):

- Get **more data**: the most reliable cure, as noise averages out.
- Simplify the model: fewer features, shallower trees, fewer layers.
- Add **regularisation**, which penalises large weights. Ridge regression adds an L2 penalty:

$$
L(\mathbf{w}) = \frac{1}{n} \sum_{i=1}^{n} (y_i - \hat{y}_i)^2 + \lambda \lVert \mathbf{w} \rVert_2^2
$$

  Larger $\lambda$ means a simpler, smoother model. L1 (Lasso) can push weights to exactly zero, which
  also selects features.
- Use **early stopping**, **dropout** or **data augmentation** for neural networks.
- Use **ensembles** such as random forests, which average many models to reduce variance.

Hyperparameters like $\lambda$ must be tuned on a **validation set** or with cross-validation, never
on the test set.

```python
from sklearn.datasets import make_regression
from sklearn.linear_model import Ridge
from sklearn.model_selection import cross_val_score

X_train, y_train = make_regression(n_samples=200, n_features=20, noise=10, random_state=0)

for alpha in [0.01, 1, 100]:
    scores = cross_val_score(Ridge(alpha=alpha), X_train, y_train, cv=5)
    print(alpha, scores.mean())
```

### Self-check

1. Is predicting tomorrow's temperature a regression or a classification task?
2. Training accuracy is 99% and validation accuracy is 70%. What is happening, and what would you try?
3. What happens to bias and variance when you increase the regularisation strength $\lambda$?
4. Why must the test set stay untouched until the very end of a project?

### Key takeaways

- Compare training and validation scores, for example with a learning curve, to diagnose the problem.
- Against underfitting, use a more expressive model, better features and less regularisation.
- Against overfitting, get more data, simplify the model, add regularisation or use ensembles.
- Ridge adds an L2 penalty $\lambda \lVert \mathbf{w} \rVert_2^2$; Lasso (L1) can push weights to exactly zero.
- Tune hyperparameters such as $\lambda$ on validation data or with cross-validation, never on the test set.
