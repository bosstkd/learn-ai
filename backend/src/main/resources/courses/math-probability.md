# Probability

### Lesson summary

- Probabilities of events follow simple rules for complements, unions and conditions.
- A random variable has a distribution, an expectation and a variance.
- Bernoulli, binomial, uniform and normal distributions model most everyday situations.
- Bayes' theorem updates a prior belief with evidence to give a posterior.

## Events and basic rules

Machine learning is about making predictions under **uncertainty**. Probability is the language we
use to describe that uncertainty: a classifier that outputs "spam with probability 0.92" is speaking
probability.

An **experiment** (rolling a die, observing a customer) produces an **outcome**. An **event** is a set
of outcomes, such as "the die shows an even number". The probability $P(A)$ of an event $A$ is a
number between 0 and 1, and the probabilities of all possible outcomes sum to 1.

A few rules are enough for most reasoning:

- **Complement**: $P(\text{not } A) = 1 - P(A)$.
- **Union**: $P(A \cup B) = P(A) + P(B) - P(A \cap B)$.
- **Conditional probability**: the probability of $A$ given that $B$ happened,

$$
P(A \mid B) = \frac{P(A \cap B)}{P(B)}
$$

- **Product rule**: $P(A \cap B) = P(A \mid B) \, P(B)$.
- **Independence**: $A$ and $B$ are independent when $P(A \cap B) = P(A) P(B)$, which means knowing
  $B$ tells you nothing about $A$.

Conditioning is central to machine learning. A supervised model estimates something like
$P(y \mid \mathbf{x})$: the probability of a label given the input features.

You can build intuition by simulation. Estimating a probability by counting how often an event occurs
in many random trials is called a **Monte Carlo** estimate:

```python
import numpy as np

rng = np.random.default_rng(0)
rolls = rng.integers(1, 7, size=100_000)
print((rolls % 2 == 0).mean())  # close to 0.5
```

### Key takeaways

- Probabilities lie between 0 and 1, and the probabilities of all possible outcomes sum to 1.
- Conditional probability $P(A \mid B) = \frac{P(A \cap B)}{P(B)}$ restricts attention to cases where $B$ happened.
- $A$ and $B$ are independent when $P(A \cap B) = P(A) P(B)$.
- A supervised model estimates $P(y \mid \mathbf{x})$, the probability of a label given the input features.
- A Monte Carlo estimate approximates a probability by counting outcomes over many random trials.

## Random variables and expectation

A **random variable** is a quantity whose value depends on chance, for example the number of clicks
on an ad tomorrow. It can be:

- **Discrete**: takes countable values (0, 1, 2, ...). It is described by a **probability mass
  function** (PMF), $P(X = x)$.
- **Continuous**: takes values in a range (a height, a price). It is described by a **probability
  density function** (PDF) $p(x)$. Probabilities are areas under the curve:
  $P(a \le X \le b) = \int_a^b p(x)\,dx$. A density value itself can be larger than 1.

The **expected value** (or mean) is the long-run average of the variable:

$$
\mathbb{E}[X] = \sum_x x \, P(X = x) \qquad \text{or} \qquad \mathbb{E}[X] = \int x \, p(x)\,dx
$$

Expectation is **linear**: $\mathbb{E}[aX + bY] = a\mathbb{E}[X] + b\mathbb{E}[Y]$, even when $X$ and
$Y$ are dependent. This property simplifies many derivations.

The **variance** measures spread around the mean, and the **standard deviation** is its square root,
expressed in the same unit as $X$:

$$
\mathrm{Var}(X) = \mathbb{E}\left[(X - \mathbb{E}[X])^2\right], \qquad \sigma = \sqrt{\mathrm{Var}(X)}
$$

In machine learning, the training loss is itself an expectation: the average loss over the data
distribution, which we approximate with the average over our training examples.

### Key takeaways

- A random variable is described by a PMF (discrete) or a PDF (continuous).
- For a continuous variable, probabilities are areas under the density curve.
- Expectation is a long-run average and is linear: $\mathbb{E}[aX + bY] = a\mathbb{E}[X] + b\mathbb{E}[Y]$.
- Variance measures spread around the mean; the standard deviation is its square root.
- The training loss is an expectation, approximated by the average over the training examples.

## Common distributions

A **distribution** describes how probability is spread over the values of a random variable. A small
set of distributions appears again and again:

- **Bernoulli**: a single yes/no trial with success probability $p$. Binary classification labels
  follow it; logistic regression predicts its parameter $p$.
- **Binomial**: the number of successes in $n$ independent Bernoulli trials; mean $np$.
- **Categorical**: one outcome among $K$ classes. A softmax output layer produces the parameters of a
  categorical distribution.
- **Uniform**: every value in a range is equally likely; often used for random initialisation.
- **Poisson**: counts of events in a fixed interval (requests per second), with mean $\lambda$.
- **Normal (Gaussian)**: the bell curve, with mean $\mu$ and standard deviation $\sigma$:

$$
p(x) = \frac{1}{\sigma\sqrt{2\pi}} \exp\left(-\frac{(x - \mu)^2}{2\sigma^2}\right)
$$

The normal distribution is everywhere because of the **central limit theorem**: the average of many
independent random variables with finite variance tends to be normally distributed, whatever their
original distribution.
About 68% of the values lie within one standard deviation of the mean, and about 95% within two.

```python
import numpy as np

rng = np.random.default_rng(42)
samples = rng.normal(loc=170, scale=10, size=10_000)
print(samples.mean(), samples.std())          # about 170 and 10
print(np.mean(np.abs(samples - 170) < 20))    # about 0.95
```

Choosing a loss often amounts to choosing a distribution: mean squared error corresponds to assuming
Gaussian noise, and cross-entropy corresponds to Bernoulli or categorical labels.

### Key takeaways

- Bernoulli, categorical and normal distributions map directly to common losses and outputs.
- A softmax output layer produces the parameters of a categorical distribution.
- By the central limit theorem, the average of many independent variables tends to be normal.
- About 68% of normal values lie within one standard deviation of the mean, and about 95% within two.
- Mean squared error assumes Gaussian noise; cross-entropy suits Bernoulli or categorical labels.

## Bayes' theorem

**Bayes' theorem** tells you how to update a belief when new evidence arrives. It follows directly
from the product rule:

$$
P(H \mid E) = \frac{P(E \mid H) \, P(H)}{P(E)}
$$

- $P(H)$ is the **prior**: what you believed about hypothesis $H$ before seeing evidence.
- $P(E \mid H)$ is the **likelihood**: how probable the evidence is if $H$ is true.
- $P(H \mid E)$ is the **posterior**: your updated belief.
- $P(E)$ is the total probability of the evidence, often computed as
  $P(E \mid H)P(H) + P(E \mid \text{not } H)P(\text{not } H)$.

Classic example: a disease affects 1% of people. A test detects it 99% of the time, but also gives a
false positive for 5% of healthy people. If you test positive, what is the chance you are sick?

```python
prior = 0.01
p_pos_given_sick = 0.99
p_pos_given_healthy = 0.05

p_pos = p_pos_given_sick * prior + p_pos_given_healthy * (1 - prior)
posterior = p_pos_given_sick * prior / p_pos
print(round(posterior, 3))  # 0.167
```

Only about 17%: because the disease is rare, most positives are false alarms. Ignoring the prior is
called the **base rate fallacy**, and it is the same reason why accuracy is misleading on imbalanced
datasets.

Bayes' theorem powers the **Naive Bayes** classifier (used for spam filtering), which assumes features
are independent given the class, and it underlies the whole field of **Bayesian** machine learning.

### Self-check

1. If $A$ and $B$ are independent with $P(A) = 0.3$ and $P(B) = 0.5$, what is $P(A \cap B)$?
2. Which distribution does a softmax output layer parameterise?
3. In the disease example, what would happen to the posterior if the disease affected 20% of people?

### Key takeaways

- Bayes' theorem: $P(H \mid E) = \frac{P(E \mid H) \, P(H)}{P(E)}$, so the posterior is proportional to likelihood times prior.
- The prior is the belief before the evidence, and the posterior is the updated belief.
- Rare events need strong evidence: always account for the base rate.
- Ignoring the prior is the base rate fallacy, which also makes accuracy misleading on imbalanced datasets.
- The Naive Bayes classifier assumes features are independent given the class.
