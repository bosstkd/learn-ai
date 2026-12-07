# Model Serving

### Lesson summary

- Choose online, batch or streaming serving according to latency needs.
- Expose the model behind an API that validates its inputs.
- Package the model and its dependencies in a container for repeatable deployments.
- Roll out new versions gradually, with canary or shadow releases.

## Serving patterns

A trained model is only useful when other systems can get predictions from it. **Model serving** is the
engineering work of making that happen reliably. There are three main patterns, and choosing the right one
is the first design decision.

- **Online (real-time) inference**: an application sends a request and waits for a prediction, usually
  through an HTTP API. Examples: fraud checks during payment, chat assistants, search ranking. The key
  constraint is **latency**, often a few hundred milliseconds or less.
- **Batch inference**: a scheduled job scores a large dataset at once and writes the results to a table
  or file. Examples: nightly churn scores, weekly product recommendations. The key constraint is
  **throughput** and cost, not latency.
- **Streaming inference**: predictions are made on events as they flow through a message queue, a middle
  ground between the two.

A useful question to ask: *does anyone need the answer within seconds?* If not, batch is simpler, cheaper
and easier to debug. Many teams start with batch and move to online serving only when the product requires
it.

Whatever the pattern, the serving code must apply **exactly the same preprocessing** as training. A
mismatch between the two, called **training-serving skew**, is one of the most common causes of silent
quality loss. Package the preprocessing with the model (for example as a single pipeline object) instead of
rewriting it in the serving code.

### Key takeaways

- Use **online** inference for low latency, **batch** for large scheduled scoring and **streaming** for events.
- If nobody needs the answer within seconds, batch is simpler, cheaper and easier to debug.
- **Training-serving skew** happens when serving preprocessing differs from training preprocessing.
- Package the preprocessing with the model instead of rewriting it in the serving code.

## Exposing a model behind an API

For online inference, the classic approach is to wrap the model in a small web service. In Python,
**FastAPI** is a popular choice because it validates inputs with type hints and generates documentation
automatically.

```python
from fastapi import FastAPI
from pydantic import BaseModel
import joblib

app = FastAPI()
model = joblib.load("model.joblib")   # load once at startup, not per request

class Customer(BaseModel):
    tenure_months: int
    monthly_spend: float

@app.post("/predict")
def predict(customer: Customer):
    features = [[customer.tenure_months, customer.monthly_spend]]
    probability = model.predict_proba(features)[0][1]
    return {"churn_probability": float(probability), "model_version": "7"}

@app.get("/health")
def health():
    return {"status": "ok"}
```

Run it with `uvicorn main:app --port 8000`. A few production habits are visible here:

- **Load the model once** when the service starts; loading per request would be very slow.
- **Validate inputs** with a schema so bad requests fail with a clear 422 error instead of a crash.
- **Return the model version** with each prediction to make debugging and auditing possible.
- **Expose a health endpoint** so the platform can check that the service is alive.

For large deep learning models and LLMs, dedicated **inference servers** (such as Triton, TorchServe or
vLLM) add GPU management, **dynamic batching** of concurrent requests and optimised runtimes. The API
contract stays the same: request in, prediction out.

### Key takeaways

- **FastAPI** wraps a model in a web service and validates inputs with type hints.
- Load the model once at startup, never inside the request handler.
- Validate inputs with a schema, return the **model version** and expose a **health endpoint**.
- Inference servers such as Triton, TorchServe or vLLM add GPU management and **dynamic batching**.

## Packaging with containers

"It works on my machine" is not acceptable in production. A **container** packages the code, the model,
the Python version and every dependency into a single image that runs the same way everywhere. Docker is
the most common tool.

```dockerfile
FROM python:3.12-slim
WORKDIR /app
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt
COPY main.py model.joblib ./
EXPOSE 8000
CMD ["uvicorn", "main:app", "--host", "0.0.0.0", "--port", "8000"]
```

```bash
docker build -t churn-api:7 .
docker run -p 8000:8000 churn-api:7
```

Some good practices:

- Use a **slim base image** and pinned dependency versions for small, reproducible images.
- Tag images with the model or Git version, never only `latest`.
- Copy `requirements.txt` before the code so Docker can **cache** the dependency layer.
- Run as a non-root user and keep secrets out of the image (pass them as environment variables).
- Either bake the model into the image or download it from the registry at startup; the first is simpler,
  the second avoids rebuilding the image for every new model.

Containers are then deployed on an orchestrator such as Kubernetes or a managed container service, which
handles **scaling** (more replicas when traffic grows), restarts and rolling updates.

### Key takeaways

- A **container** packages code, model, Python version and dependencies into one reproducible image.
- Use a slim base image, pinned dependencies and image tags with real versions, never only `latest`.
- Copy `requirements.txt` before the code so Docker can cache the dependency layer.
- Run as a non-root user and pass secrets as environment variables, not inside the image.
- Orchestrators such as Kubernetes handle scaling, restarts and rolling updates.

## Batch jobs and safe rollouts

A **batch inference job** is often just a script run on a schedule by a workflow tool (cron, Airflow,
Dagster, or a cloud scheduler):

```python
import pandas as pd
import joblib

model = joblib.load("model.joblib")
customers = pd.read_parquet("customers_2026_12_01.parquet")
features = customers[["tenure_months", "monthly_spend"]]
customers["churn_probability"] = model.predict_proba(features)[:, 1]
customers[["customer_id", "churn_probability"]].to_parquet("scores_2026_12_01.parquet")
```

Make batch jobs **idempotent**: running them twice for the same date should produce the same output and
overwrite, not duplicate, results. Process large data in chunks to control memory.

For online services, never replace a model blindly. Safer **rollout strategies** include:

- **Shadow deployment**: the new model receives a copy of live traffic, but its answers are only logged
  and compared, not returned to users.
- **Canary release**: send a small share of traffic (say 5%) to the new version, watch metrics, then
  increase gradually.
- **A/B testing**: split users between versions to measure business impact with statistical rigour.
- **Blue-green deployment**: keep the old version running so a rollback is an instant switch.

Finally, measure what matters for serving: **latency percentiles** (p50, p95, p99), throughput, error
rate and cost per thousand predictions.

### Self-check

1. Would you serve nightly email recommendations online or in batch? Why?
2. What is training-serving skew, and how do you prevent it?
3. What is the difference between a shadow deployment and a canary release?
4. Why should the model be loaded at startup rather than inside the request handler?

### Key takeaways

- A batch inference job is often a script run on a schedule by a workflow tool.
- Make batch jobs **idempotent**: rerunning the same date overwrites results instead of duplicating them.
- **Shadow deployment** logs the new model's answers on live traffic without returning them to users.
- **Canary**, **A/B** and **blue-green** rollouts limit risk and make rollback fast.
- Track **latency percentiles** (p50, p95, p99), throughput, error rate and cost per thousand predictions.
