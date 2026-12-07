# Statistics

### Lesson summary

- Descriptive statistics summarise data with its centre and its spread.
- A sample gives estimates of the population, with an error that shrinks as the sample grows.
- A confidence interval gives a range of plausible values for an unknown quantity.
- A hypothesis test asks whether an observed effect could plausibly be due to chance.

## Descriptive statistics

Probability starts from a known model and predicts data. **Statistics** goes the other way: it starts
from data and tries to learn about the process that produced it. Before training any model, an AI
engineer explores the data with **descriptive statistics**.

Measures of **central tendency** summarise a typical value:

- **Mean**: $\bar{x} = \frac{1}{n} \sum_{i=1}^{n} x_i$. Sensitive to extreme values.
- **Median**: the middle value once sorted. Robust to **outliers**.
- **Mode**: the most frequent value, useful for categories.

Measures of **spread** describe how values vary:

- **Variance** and **standard deviation**:
  $s^2 = \frac{1}{n-1} \sum_{i=1}^{n} (x_i - \bar{x})^2$. Dividing by $n - 1$ instead of $n$ makes it an
  unbiased estimate of the population variance.
- **Range** and **interquartile range** (IQR, the distance between the 25th and 75th percentiles). The
  IQR is robust and is often used to flag outliers.

To describe the relationship between two variables, use **correlation**. The Pearson coefficient $r$
lies between -1 and 1 and measures *linear* association only. Remember that **correlation is not
causation**: ice cream sales and drownings both rise in summer.

```python
import pandas as pd

df = pd.DataFrame({"salary": [32, 35, 38, 41, 250], "age": [25, 29, 33, 38, 45]})
print(df["salary"].mean(), df["salary"].median())  # 79.2 vs 38.0
print(df.describe())
print(df.corr())
```

The single outlier pulls the mean far above the median. A large gap between the two is a quick sign
of a **skewed** distribution, which often calls for a log transform before modelling.

### Key takeaways

- The mean $\bar{x}$ is sensitive to extreme values, while the median is robust to outliers.
- Standard deviation and IQR measure spread; the IQR is often used to flag outliers.
- The Pearson coefficient $r$ lies between -1 and 1 and measures linear association only.
- Correlation is not causation: two variables can rise together for a shared reason.
- A large gap between mean and median signals a skewed distribution, often fixed with a log transform.

## Sampling and estimation

We almost never observe a whole **population** (all customers, all possible images). We observe a
**sample** and use it to estimate population quantities, called **parameters**, such as the true mean
$\mu$. A quantity computed from the sample, such as $\bar{x}$, is a **statistic** or **estimator**.

A good sample must be **representative**. **Random sampling** gives every member the same chance of
being chosen. Common pitfalls:

- **Selection bias**: only surveying users who opened the app misses those who left.
- **Survivorship bias**: studying only successful companies hides why others failed.
- **Distribution shift**: training data collected last year may not match today's users.

These biases matter directly for machine learning: a model learns the distribution of its training
sample, not the distribution you wish you had.

An estimator varies from sample to sample. The **standard error** measures that variability. For the
mean:

$$
\mathrm{SE}(\bar{x}) = \frac{s}{\sqrt{n}}
$$

Two lessons follow. First, larger samples give more precise estimates. Second, precision grows only
with $\sqrt{n}$: to halve the error you need four times as much data. Thanks to the **central limit
theorem**, the sample mean is approximately normal for large $n$, which is what makes confidence
intervals and tests work.

```python
import numpy as np

rng = np.random.default_rng(1)
population = rng.exponential(scale=10, size=1_000_000)
sample = rng.choice(population, size=400)
print(sample.mean(), sample.std(ddof=1) / np.sqrt(len(sample)))
```

### Key takeaways

- A statistic computed on a sample estimates a population parameter such as the true mean $\mu$.
- A sample must be representative; selection bias, survivorship bias and distribution shift produce biased models.
- The standard error of the mean is $\mathrm{SE}(\bar{x}) = s / \sqrt{n}$.
- Precision grows with $\sqrt{n}$: four times the data halves the standard error.
- The central limit theorem makes the sample mean approximately normal for large $n$.

## Confidence intervals

A point estimate such as "the mean session length is 12.4 minutes" hides its uncertainty. A
**confidence interval** gives a range of plausible values. For a mean with a large sample, the 95%
interval is approximately:

$$
\bar{x} \pm 1.96 \times \frac{s}{\sqrt{n}}
$$

The correct interpretation is subtle: if we repeated the sampling many times and built an interval
each time, about 95% of those intervals would contain the true mean. It does *not* mean there is a 95%
probability that the true mean lies in this specific interval; the true mean is fixed, the interval
is random.

When the formula is hard to derive, for example for a median or an F1 score, use the **bootstrap**:
resample the data with replacement many times, recompute the statistic each time, and take
percentiles of the results.

```python
import numpy as np

rng = np.random.default_rng(0)
data = rng.normal(50, 12, size=200)

boot = [rng.choice(data, size=len(data), replace=True).mean() for _ in range(5000)]
low, high = np.percentile(boot, [2.5, 97.5])
print(f"95% CI for the mean: [{low:.2f}, {high:.2f}]")
```

Confidence intervals are very useful when comparing models: if model A scores 0.84 and model B scores
0.85 on a small test set, overlapping intervals warn you that the difference may be noise.

### Key takeaways

- A 95% interval for a mean with a large sample is approximately $\bar{x} \pm 1.96 \times s / \sqrt{n}$.
- A 95% interval comes from a procedure that captures the true value in about 95% of repeated samples.
- The true mean is fixed, and the interval is random, not the other way round.
- The bootstrap resamples the data with replacement and works for almost any statistic, such as a median or F1 score.
- Overlapping intervals on a small test set warn that a gap between two models may be noise.

## Hypothesis testing

**Hypothesis testing** decides whether an observed effect is likely to be real or due to chance. The
standard recipe:

1. State a **null hypothesis** $H_0$ (no effect, for example "the new model has the same click rate")
   and an **alternative hypothesis** $H_1$ (there is an effect).
2. Choose a **significance level** $\alpha$, usually 0.05.
3. Compute a **test statistic** from the data and its **p-value**: the probability of observing a
   result at least this extreme *if* $H_0$ were true.
4. If $p < \alpha$, reject $H_0$; otherwise you fail to reject it (which is not proof that $H_0$ is
   true).

Two kinds of mistakes are possible:

- **Type I error** (false positive): rejecting a true $H_0$. Its rate is $\alpha$.
- **Type II error** (false negative): missing a real effect. Its rate is written $\beta$, and the
  **power** of a test, $1 - \beta$, grows with sample size and effect size.

An **A/B test** comparing two variants is a typical use case:

```python
from scipy import stats

a = [12.1, 11.8, 12.5, 13.0, 12.2, 11.9, 12.7]
b = [12.9, 13.4, 12.8, 13.6, 13.1, 13.3, 12.6]
t_stat, p_value = stats.ttest_ind(a, b, equal_var=False)
print(round(p_value, 4))
```

Beware of **p-hacking**: testing many variants or metrics until one is significant. With 20 tests at
$\alpha = 0.05$, you expect one false positive by chance alone. Corrections such as **Bonferroni**
(divide $\alpha$ by the number of tests) help. Finally, statistical significance is not practical
significance: a tiny improvement can be significant with millions of users and still be worthless.

### Self-check

1. Why is the median preferred to the mean for describing salaries?
2. How many times more data do you need to divide the standard error by three?
3. Your A/B test gives $p = 0.03$. What exactly does that number mean?

### Key takeaways

- A p-value is the probability of data at least this extreme if $H_0$ were true, not the probability that $H_0$ is true.
- If $p < \alpha$, reject $H_0$; otherwise you fail to reject it, which does not prove it.
- A Type I error is a false positive with rate $\alpha$; a Type II error is a missed effect with rate $\beta$.
- Testing many variants invites p-hacking; Bonferroni divides $\alpha$ by the number of tests.
- A statistically significant effect can still be too small to matter in practice.
