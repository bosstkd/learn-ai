# CI/CD for ML

### Lesson summary

- ML systems change through code, data and models, so all three need automation.
- Test the code, validate the data and check model behaviour in the pipeline.
- Automate training and deployment so that every release is repeatable.
- Quality gates block a model that does not beat the current one.

## Why ML needs CI/CD

**Continuous integration (CI)** automatically builds and tests every change pushed to a repository.
**Continuous delivery or deployment (CD)** automatically ships changes that pass those checks to an
environment, from staging up to production. In classic software, the only thing that changes is code.
In machine learning, three things change: **code**, **data** and **models**. A pipeline that only tests
code misses most of the ways an ML system can break.

Manual processes do not scale. A data scientist who trains a model in a notebook, copies the file to a
server and restarts a service will eventually forget a step, use the wrong data or deploy an untested
model. Automation brings:

- **Consistency**: every model goes through the same checks.
- **Speed**: small changes reach production in hours, not weeks.
- **Safety**: problems are caught before users see them, and every deployment is traceable.

A mature ML system typically has three automated loops:

1. **CI**: test code, data contracts and model behaviour on every pull request.
2. **Continuous training (CT)**: retrain the model on a schedule or when new data arrives.
3. **CD**: package, validate and deploy a new model or service version.

You do not need all three on day one. Start with CI on the code, then automate training, then deployment.

### Key takeaways

- **CI** builds and tests every change; **CD** automatically ships changes that pass the checks.
- ML CI/CD must handle three moving parts: **code**, **data** and **models**.
- Automation brings consistency, speed and safety compared with manual deployments.
- A mature ML system has three loops: **CI**, **continuous training (CT)** and **CD**.
- Start with CI on the code, then automate training, then deployment.

## Testing ML code and data

An ML test suite has several layers, from fast to slow:

- **Unit tests** for feature engineering and preprocessing functions: given this input row, do we get these
  features?
- **Data validation**: check that incoming data matches expectations (schema, types, ranges, missing
  values, row counts). Tools such as Great Expectations or Pandera help, but plain assertions work too.
- **Model tests**: train on a tiny dataset to check the pipeline runs end to end, and verify behaviour on
  known examples.
- **Integration tests**: start the serving API and send real requests.

```python
def test_features_have_expected_shape():
    features = build_features(sample_rows())
    assert features.shape == (3, 5)

def test_no_missing_values_in_training_data():
    data = load_training_data()
    assert data["label"].notna().all()
    assert data["age"].between(0, 120).all()

def test_model_beats_baseline():
    model = train(small_config())
    assert evaluate(model) > 0.70
```

**Behavioural tests** are especially useful for models. **Invariance tests** check that irrelevant
changes (a customer's name) do not change the prediction. **Directional tests** check that a meaningful
change moves the prediction the right way (higher debt should not lower the default risk).

Keep CI fast: use small samples and fixed seeds on pull requests, and run expensive full training in a
separate, scheduled pipeline.

### Key takeaways

- Test in layers: unit tests, **data validation**, model tests and integration tests.
- **Data validation** checks schema, types, ranges, missing values and row counts of incoming data.
- **Invariance tests** check that irrelevant changes, such as a customer's name, do not change the prediction.
- **Directional tests** check that a meaningful change moves the prediction the right way.
- Keep CI fast with small samples and fixed seeds; run full training in a separate scheduled pipeline.

## Automating training and deployment

A CI system such as GitHub Actions, GitLab CI or Jenkins runs a **pipeline** of jobs defined in a file
committed with the code. Here is a simplified GitHub Actions example:

```yaml
name: ml-pipeline
on:
  push:
    branches: [main]
  pull_request:
jobs:
  test:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-python@v5
        with:
          python-version: "3.12"
      - run: pip install -r requirements.txt
      - run: pytest
  build-image:
    needs: test
    if: github.ref == 'refs/heads/main'
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - run: docker build -t churn-api:${{ github.sha }} .
```

**Continuous training** pipelines are usually orchestrated by workflow tools (Airflow, Kubeflow
Pipelines, Prefect, or the CI system itself). A typical training pipeline:

1. Pull and validate the latest data snapshot.
2. Train the model with versioned code and configuration.
3. Evaluate it on a fixed test set and log everything to the experiment tracker.
4. Register the candidate model in the model registry.

The CD part then takes over: build the serving image, deploy it to **staging**, run integration and smoke
tests, and promote it to **production**, often with a canary rollout. Every artefact is tagged with the
Git commit and model version so any deployment can be traced and rolled back.

### Key takeaways

- A CI pipeline is a set of jobs defined in a file committed with the code, such as a GitHub Actions workflow.
- **Continuous training** pulls and validates data, trains, evaluates, logs and registers a candidate model.
- CD builds the serving image, deploys to **staging**, runs tests, then promotes to **production**.
- Tag every artefact with the Git commit and model version so deployments can be traced and rolled back.

## Quality gates and governance

Automation is only safe if the pipeline knows when to stop. A **quality gate** is an automatic check that
blocks promotion when a condition fails. Common gates for ML:

- **Absolute threshold**: the candidate must reach a minimum score (for example AUC above 0.80).
- **Champion comparison**: the candidate must be at least as good as the current production model on the
  same test set (within a small tolerance), not just "good enough".
- **Slice checks**: performance must not drop for important segments (regions, device types, user groups),
  which also helps detect unfair behaviour.
- **Operational checks**: model size, latency and memory must stay within budget.

```python fragment
if candidate_auc < champion_auc - 0.005 or candidate_p95_ms > 150:
    raise SystemExit("Quality gate failed: candidate not promoted")
```

Some decisions still deserve a human. Many teams require a **manual approval** before production for
high-impact models, with the evaluation report attached to the request.

Good governance also means: secrets stored in the CI system's secret manager (never in the repository),
reproducible environments pinned in lock files or images, and an audit trail linking each production
model to its data, code, pipeline run and approver.

### Self-check

1. Give one example of a directional test for a loan default model.
2. Why compare a candidate with the champion instead of only using a fixed threshold?
3. Which steps would you run on every pull request, and which on a schedule?
4. What does an invariance test check?

### Key takeaways

- A **quality gate** automatically blocks promotion when a condition fails.
- Compare the candidate with the **champion** on the same test set, not only with a fixed threshold.
- Check important **slices** and operational budgets such as model size, latency and memory.
- High-impact models may require a **manual approval** with the evaluation report attached.
- Keep secrets in the CI secret manager and link each production model to its data, code, run and approver.
