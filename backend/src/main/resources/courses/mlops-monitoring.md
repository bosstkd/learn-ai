# Monitoring and Evaluation

## Why models degrade in production

Traditional software keeps working until someone changes the code. ML models are different: they can get
worse while nothing in the code changes, because **the world changes**. A model trained on last year's
data makes assumptions that slowly stop being true. This silent decay is why monitoring is a core part of
the job, not an afterthought.

The main causes of degradation are:

- **Data drift** (covariate shift): the distribution of inputs changes. A new marketing campaign brings
  younger users; a sensor is recalibrated; a new product category appears.
- **Concept drift**: the relationship between inputs and the target changes. Fraudsters adapt their
  tactics, so patterns that once signalled fraud no longer do.
- **Data quality issues**: an upstream pipeline breaks and starts sending nulls, wrong units or
  duplicated rows.
- **Training-serving skew**: features are computed differently in production than during training.

A useful mental model is to monitor in layers:

1. **System health**: is the service up, fast and error-free?
2. **Data**: do inputs look like the training data?
3. **Model outputs**: are predictions distributed as expected?
4. **Business and quality metrics**: is the model actually helping?

Problems usually appear in the lower layers first. Catching them there gives you time to act before users
or revenue are affected.

## Detecting drift

Drift detection compares a **reference** distribution (usually the training or validation data) with a
recent **production window** (for example the last day of requests).

For numerical features, common measures are:

- **Summary statistics**: mean, standard deviation, percentiles, share of missing values.
- **Kolmogorov-Smirnov test**: a statistical test that measures the largest gap between two cumulative
  distributions.
- **Population Stability Index (PSI)**: bins both distributions and sums $(c_i - r_i)\ln(c_i / r_i)$ over
  the bins, where $r_i$ and $c_i$ are the reference and current shares of bin $i$. A common rule
  of thumb: below 0.1 is stable, 0.1 to 0.25 is a moderate shift, above 0.25 is a significant shift.

For categorical features, compare category frequencies and watch for **new, unseen categories**.

```python
import numpy as np

def psi(reference, current, bins=10):
    edges = np.quantile(reference, np.linspace(0, 1, bins + 1))
    edges[0], edges[-1] = -np.inf, np.inf
    ref_share = np.histogram(reference, edges)[0] / len(reference)
    cur_share = np.histogram(current, edges)[0] / len(current)
    ref_share = np.clip(ref_share, 1e-6, None)
    cur_share = np.clip(cur_share, 1e-6, None)
    return float(np.sum((cur_share - ref_share) * np.log(cur_share / ref_share)))
```

Also monitor the **prediction distribution**. If a churn model that usually flags 8% of customers
suddenly flags 30%, something has changed, even before you know the true labels.

Remember that drift is a signal, not a verdict. Seasonal patterns are normal; set thresholds with
historical data and investigate before retraining automatically.

## Measuring quality in production

Drift tells you that inputs changed; it does not tell you whether the model is still correct. For that
you need **ground truth labels**, and they often arrive late. A churn label is known only after the
customer leaves; a loan default may take months.

Strategies to measure quality:

- **Delayed evaluation**: join predictions with labels when they arrive and compute the same metrics as
  in training (accuracy, AUC, error), tracked over time and per segment.
- **Proxy metrics**: use faster signals such as click-through rate, user corrections or complaint rates.
- **Human review**: sample predictions regularly and have experts label them.
- **Online experiments**: A/B tests measure the real business impact of a new model.

For **LLM applications**, there is rarely a single correct answer, so evaluation combines several tools:
a fixed **evaluation set** of representative prompts run after every change, automatic checks (format,
length, presence of citations), **LLM-as-a-judge** scoring against a rubric (calibrated against human
ratings), and user feedback such as thumbs up or down. Monitor safety too: refusals, toxic outputs and
prompt injection attempts.

To make all this possible, **log every prediction** with a request id, timestamp, model version, inputs
(or a privacy-safe summary) and output. Without these logs, you cannot debug, evaluate or retrain.

## Alerts, costs and the feedback loop

Monitoring only helps if someone acts on it. Turn key metrics into **dashboards** and **alerts** with
clear thresholds and owners:

- **Service**: p95 latency, error rate, throughput, saturation of CPU, GPU and memory.
- **Data and model**: drift scores per feature, missing value rate, prediction distribution.
- **Quality**: delayed accuracy or AUC, proxy metrics, user feedback.

Avoid alert fatigue: alert on what requires action, and send the rest to dashboards.

**Cost** is a production metric like any other, especially with large models. Track cost per request and
per user, GPU utilisation and, for LLMs, **input and output tokens**. Common levers to control costs:

- **Caching** identical or similar requests.
- **Routing** easy requests to a smaller, cheaper model and hard ones to a larger model.
- **Batching** requests and right-sizing hardware or autoscaling limits.
- **Shorter prompts** and capped output length.

Finally, close the **feedback loop**. When monitoring detects drift or a quality drop, the response may
be to fix a broken pipeline, retrain on recent data through the continuous training pipeline, or roll back
to the previous model version in the registry. Each incident should improve your tests and alerts so the
same problem is caught earlier next time.

## Key takeaways

- Models degrade because the world changes: **data drift**, **concept drift** and quality issues.
- **Monitor in layers**: system health, input data, predictions, then business quality.
- Compare production windows with a reference using statistics such as **PSI** or the **KS test**.
- Labels arrive late: combine **delayed evaluation**, **proxy metrics**, human review and A/B tests.
- **Log every prediction** with its model version; track cost per request and tokens for LLMs.
- **Alerts** must be actionable and close the **feedback loop**: retraining, fixes or rollback.

Self-check questions:

1. What is the difference between data drift and concept drift?
2. Why can the prediction distribution warn you before labels are available?
3. Name two ways to reduce the cost of an LLM feature without changing its quality much.
