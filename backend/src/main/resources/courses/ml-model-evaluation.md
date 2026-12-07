# Model Evaluation

### Lesson summary

- Evaluation estimates how well a model generalises to data it has never seen.
- Keep separate training, validation and test sets, and touch the test set only once.
- Cross-validation gives a more reliable estimate when data is scarce.
- Choose the metric that matches the cost of each error, not just accuracy.

## Why evaluation matters

A model that scores perfectly on the data it was trained on can still fail completely on new data.
The goal of machine learning is **generalisation**: good performance on examples the model has never
seen. Evaluation is how we estimate that performance honestly, before the model reaches real users.

Two failure modes dominate:

- **Underfitting**: the model is too simple to capture the pattern. Training error and test error are
  both high.
- **Overfitting**: the model memorises noise in the training set. Training error is low, but test error
  is much higher.

This trade-off is often described as **bias versus variance**. A high-bias model makes strong, wrong
assumptions (a straight line for a curved relationship). A high-variance model is overly sensitive to
the particular training sample (a very deep decision tree). Good evaluation lets you see which problem
you have, so you know whether to add capacity, add data or add regularisation.

The golden rule: **never judge a model on the data used to fit it**. Every decision you make while
looking at a dataset (choosing features, tuning hyperparameters, picking a threshold) leaks a little
information from it. Data that has influenced your choices can no longer give an unbiased score.

### Key takeaways

- Generalisation is the goal: a model must perform well on examples it has never seen.
- Underfitting gives high training and test error; overfitting gives low training error but high test error.
- High bias comes from wrong assumptions; high variance comes from sensitivity to the training sample.
- Never judge a model on the data used to fit it or to make choices about it.

## Train, validation and test splits

The simplest protocol splits the data into three disjoint parts:

- **Training set** (often 60 to 80%): used to fit model parameters.
- **Validation set**: used to compare models and tune hyperparameters.
- **Test set**: touched only once, at the very end, to report the final score.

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

The `stratify` argument keeps class proportions identical in every split, which matters when one class
is rare. Fixing `random_state` makes the split reproducible.

Watch out for **data leakage**, which silently inflates scores:

- Fitting a scaler or an encoder on the full dataset before splitting. Fit preprocessing on the
  training set only (a scikit-learn `Pipeline` does this for you).
- Time series: shuffling lets the model see the future. Split by time instead, training on the past and
  testing on later periods.
- Grouped data: several rows from the same patient or user must stay in the same split, otherwise the
  model recognises the person rather than learning the pattern (`GroupShuffleSplit`).

### Key takeaways

- Fit on the training set, compare and tune on the validation set, and use the test set only once at the end.
- Pass `stratify=y` to keep class proportions identical in every split.
- Fit preprocessing on the training set only, for example inside a scikit-learn `Pipeline`, to avoid leakage.
- Split time series by time, training on the past and testing on later periods.
- Keep rows from the same patient or user in the same split, for example with `GroupShuffleSplit`.

## Cross-validation

A single validation split is noisy, especially with small datasets: a lucky or unlucky split can change
the score by several points. **k-fold cross-validation** reduces this noise. The training data is cut
into $k$ folds; the model is trained $k$ times, each time holding out a different fold for validation.
The final estimate is the mean of the $k$ scores:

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

Reporting the standard deviation tells you how stable the model is. Common variants:

- **Stratified k-fold**: preserves class ratios in each fold (default for classifiers in scikit-learn).
- **TimeSeriesSplit**: each fold trains on earlier data and validates on later data.
- **GroupKFold**: keeps groups together.

Typical values are $k = 5$ or $k = 10$. Cross-validation costs $k$ trainings, so for large deep
learning models a single held-out validation set is usually preferred. Hyperparameter search tools such
as `GridSearchCV` run cross-validation internally; the test set still stays aside.

### Key takeaways

- In k-fold cross-validation, the model is trained $k$ times, holding out a different fold each time, and the final estimate is the mean score.
- Report the mean and the standard deviation of the fold scores to show how stable the model is.
- Use stratified k-fold for classes, `TimeSeriesSplit` for time and `GroupKFold` for groups.
- Cross-validation costs $k$ trainings, so large deep learning models usually use a single validation set.
- Tools such as `GridSearchCV` run cross-validation internally, but the test set still stays aside.

## Choosing the right metric

For **classification**, start from the **confusion matrix**: true positives (TP), false positives (FP),
true negatives (TN) and false negatives (FN).

- **Accuracy** $= \frac{TP + TN}{TP + TN + FP + FN}$ is misleading on imbalanced data: predicting
  "not fraud" every time gives 99% accuracy if fraud is 1% of cases.
- **Precision** $= \frac{TP}{TP + FP}$: of the items flagged positive, how many really are? Important
  when false alarms are costly (spam filter).
- **Recall** $= \frac{TP}{TP + FN}$: of the real positives, how many did we catch? Important when misses
  are costly (disease screening).
- **F1 score**: the harmonic mean $F_1 = 2 \cdot \frac{P \cdot R}{P + R}$, a single number balancing both.
- **ROC AUC**: probability that a random positive is ranked above a random negative; independent of
  the decision threshold. For heavy imbalance, the precision-recall curve is more informative.

For **regression**:

- **MAE** $= \frac{1}{n}\sum |y_i - \hat{y}_i|$, in the units of the target, less sensitive to outliers.
- **RMSE** $= \sqrt{\frac{1}{n}\sum (y_i - \hat{y}_i)^2}$, punishes large errors more.
- **$R^2$**: share of variance explained; 1 is perfect, 0 equals predicting the mean.

```python
from sklearn.metrics import classification_report

model.fit(X_train, y_train)  # cross_val_score trains copies and leaves the model unfitted
print(classification_report(y_val, model.predict(X_val)))
```

Always compare against a **baseline** (majority class, mean prediction): a metric means little alone.

### Self-check

1. Why is accuracy a poor metric for a fraud detector?
2. What goes wrong if you standardise features before splitting?
3. Which split strategy suits forecasting next month's sales?
4. When would you prefer recall over precision?

### Key takeaways

- Accuracy is misleading on imbalanced data: always predicting the majority class can score 99%.
- Precision $= TP / (TP + FP)$ matters when false alarms are costly; recall $= TP / (TP + FN)$ when misses are costly.
- F1 balances precision and recall; ROC AUC is independent of the decision threshold.
- MAE is in the units of the target, RMSE punishes large errors more, and $R^2$ is the share of variance explained.
- Always compare with a simple baseline, such as the majority class or the mean prediction.
