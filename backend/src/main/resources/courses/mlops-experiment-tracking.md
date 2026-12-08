# Experiment Tracking and Versioning

### Lesson summary

- Reproducibility means being able to rebuild any model from its inputs.
- Version the code, the data and the configuration of every run.
- Track parameters, metrics and artefacts of each experiment to compare them.
- A model registry records which model version is approved for each stage.

## Why reproducibility matters

A machine learning model is the product of three things: **code**, **data** and **configuration**
(hyperparameters, random seeds, library versions). Change any one of them and you may get a different
model. Without discipline, teams quickly lose track: "Which dataset did we use for the model in
production? Why was last week's run better?"

**Reproducibility** means that anyone on the team can rebuild a given model, or at least explain exactly
how it was built. It brings concrete benefits:

- **Debugging**: when quality drops, you can compare the current run with a known good one.
- **Collaboration**: colleagues can rerun and extend your work without guessing.
- **Auditability**: regulated domains often require proof of which data trained which model.
- **Speed**: you stop repeating experiments you already ran.

The goal of this course is to put every ingredient of a model under version control and to record each
training run as a searchable **experiment**. Think of it as applying the habits of software engineering
(Git, reviews, releases) to the whole ML lifecycle, not just to the code.

### Key takeaways

- A model is the product of **code**, **data** and **configuration**; changing any of them can change the model.
- **Reproducibility** means anyone on the team can rebuild a model or explain exactly how it was built.
- Reproducibility helps debugging, collaboration, auditability and speed.
- Apply software engineering habits such as Git, reviews and releases to the whole ML lifecycle.

## Versioning code, data and configuration

**Code** is the easy part: use Git, commit often, and record the commit hash with every training run.
Never train from uncommitted changes if the result might matter.

**Data** is harder, because datasets are large and Git is not built for big binary files. Common
approaches:

- **Immutable snapshots**: store each dataset version in object storage under a unique path
  (`s3://datasets/churn/v3/`) and never overwrite it.
- **Content hashes**: compute a hash of the files and log it; if the hash changes, the data changed.
- **Data versioning tools** (for example DVC or lakeFS) keep small pointer files in Git while the actual
  data lives in remote storage.

```bash
dvc add data/train.csv          # creates data/train.csv.dvc, a small pointer file
git add data/train.csv.dvc data/.gitignore
git commit -m "Track training data v3"
dvc push                        # uploads the data to remote storage
```

**Configuration** should live in files, not in someone's memory. Keep hyperparameters in a YAML file
committed next to the code, pin dependencies (`requirements.txt` with exact versions, or a lock file), and
set **random seeds** explicitly.

```yaml
model: gradient_boosting
learning_rate: 0.05
max_depth: 6
seed: 42
train_data: s3://datasets/churn/v3/
```

With code, data and configuration versioned, a model becomes the output of a well-defined recipe.

### Key takeaways

- Version code with Git and record the **commit hash** with every training run.
- Version data with **immutable snapshots**, **content hashes** or tools such as DVC or lakeFS.
- DVC keeps small pointer files in Git while the data itself lives in remote storage.
- Keep hyperparameters in committed files, pin dependencies and set **random seeds** explicitly.

## Tracking experiments

An **experiment tracker** records every training run: its parameters, metrics, artefacts and context.
Popular open-source and hosted options include MLflow, Weights & Biases and Neptune; the concepts are the
same across tools.

For each **run** you typically log:

- **Parameters**: learning rate, model type, dataset version, Git commit.
- **Metrics**: loss and accuracy per epoch, final validation scores.
- **Artefacts**: the trained model file, plots, confusion matrices, sample predictions.
- **Environment**: library versions, hardware, duration.

Here is a minimal example with MLflow:

```python
import mlflow

mlflow.set_experiment("churn-prediction")
with mlflow.start_run():
    mlflow.log_params({"learning_rate": 0.05, "max_depth": 6, "data": "v3"})
    model = train(config)
    auc = evaluate(model, validation_set)
    mlflow.log_metric("val_auc", auc)
    mlflow.sklearn.log_model(model, "model")
```

The tracker's interface then lets you sort runs by metric, compare parameter sets side by side and plot
learning curves. This turns a pile of notebooks into a searchable history. Most trackers can run locally with a simple
file-based store, then move to a shared server when the team grows, so there is no reason to wait before
adopting one.

Good habits make tracking valuable: log automatically from the training script (not by hand), give
experiments meaningful names, record failed runs too, and always evaluate on the same fixed validation
set so that runs are comparable.

### Key takeaways

- An **experiment tracker** records each run's parameters, metrics, artefacts and environment.
- Log from the training script automatically, for example with `mlflow.log_params` and `mlflow.log_metric`.
- Compare runs on the same **fixed validation set** so that their metrics are comparable.
- Give experiments meaningful names and record failed runs too.

## The model registry

Once a run produces a good model, it needs a home. A **model registry** is a catalogue of trained models
with versions, metadata and lifecycle stages. Each registered version links back to the run that created
it, and therefore to its code, data and parameters. This link is called **lineage**.

A typical lifecycle looks like this:

1. **Registered**: a new version is added from a training run (`churn-model` version 7).
2. **Staging**: it is validated on fresh data, checked for bias and tested with the serving code.
3. **Production**: it is promoted and served to users.
4. **Archived**: it is replaced by a better version but kept for audit and rollback.

Many registries let you attach **aliases** such as `champion` and `challenger` instead of hard-coding
version numbers. The serving system loads "the champion model", and promotion becomes a single, reviewed
operation. Rolling back is just moving the alias to the previous version.

Store alongside each version a short **model card**: intended use, training data, evaluation results,
known limitations. This documentation helps reviewers, future teammates and auditors understand what the
model can and cannot do.

### Self-check

1. Why is Git alone not enough to version a 50 GB dataset?
2. What four kinds of information should you log for each training run?
3. How does a registry alias simplify rolling back a bad model?
4. What is lineage, and why do auditors care about it?

### Key takeaways

- A **model registry** catalogues trained models with versions, metadata and lifecycle stages.
- **Lineage** links each registered version to its run, and therefore to its code, data and parameters.
- A typical lifecycle goes from registered to staging, production and finally archived.
- **Aliases** such as `champion` make promotion a single operation and rollback a simple alias move.
- Attach a **model card** describing intended use, training data, evaluation results and known limitations.
