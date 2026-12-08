# Training with PyTorch

### Lesson summary

- Tensors are multidimensional arrays that can run on a GPU.
- Autograd records operations and computes gradients with `backward()`.
- Models subclass `nn.Module`, and optimisers update their parameters.
- The training loop repeats forward pass, loss, backward pass and optimiser step.

## Tensors

**PyTorch** is the most widely used deep learning framework in research and industry. Its core data
structure is the **tensor**: an n-dimensional array, very similar to a NumPy array, that can live on a
GPU and track gradients.

```python
import torch

a = torch.tensor([[1.0, 2.0], [3.0, 4.0]])
b = torch.randn(2, 3)            # random normal values
print(a.shape, a.dtype)          # torch.Size([2, 2]) torch.float32
print(a @ b)                     # matrix product, shape (2, 3)
print(a.mean(dim=0))             # column means: tensor([2., 3.])
```

Key attributes to check whenever something breaks:

- **shape**: most bugs are shape mismatches. Read shapes as (batch, features) or
  (batch, channels, height, width) for images.
- **dtype**: models usually use `float32`; class labels for classification are `int64` (`long`).
- **device**: tensors involved in one operation must be on the same device.

```python
device = "cuda" if torch.cuda.is_available() else "cpu"
x = torch.randn(64, 10).to(device)
```

Tensors support **broadcasting** like NumPy: a tensor of shape (64, 10) plus one of shape (10,) adds the
vector to every row. Conversion is cheap: `torch.from_numpy(arr)` and `tensor.numpy()` (for a CPU tensor
that does not require gradients) share memory.

### Key takeaways

- A PyTorch tensor is an n-dimensional array that can live on a GPU and track gradients.
- When something breaks, check the **shape**, **dtype** and **device** of each tensor.
- Classification labels are `int64`, while model inputs and weights usually use `float32`.
- Tensors in one operation must be on the same device, for example after `.to(device)`.

## Autograd

**Autograd** is PyTorch's automatic differentiation engine. When a tensor is created with
`requires_grad=True`, PyTorch records every operation applied to it in a **computational graph**.
Calling `.backward()` on a scalar result runs backpropagation through that graph and stores the
gradients in the `.grad` attribute of each leaf tensor.

```python
w = torch.tensor(3.0, requires_grad=True)
x = torch.tensor(2.0)
loss = (w * x - 10) ** 2        # L = (wx - 10)^2
loss.backward()
print(w.grad)                   # dL/dw = 2(wx - 10) * x = -16
```

You can check it by hand: $\frac{\partial L}{\partial w} = 2(wx - 10)\,x = 2(6 - 10)\cdot 2 = -16$.

Three rules to remember:

- **Gradients accumulate**: each `.backward()` adds to `.grad`. You must reset them before every
  training step (`optimizer.zero_grad()`).
- Wrap code that does not need gradients (evaluation, inference) in `with torch.no_grad():` to save
  memory and time.
- `.detach()` returns a tensor cut from the graph, useful for logging values or plotting.

Model weights are `torch.nn.Parameter` objects, which are tensors with `requires_grad=True` by default.
So in practice you never call autograd directly on weights: you compute a loss and call
`loss.backward()`, and every parameter receives its gradient.

### Key takeaways

- Autograd records operations on tensors with `requires_grad=True` in a computational graph.
- Calling `loss.backward()` fills the `.grad` attribute of every parameter.
- Gradients accumulate, so call `optimizer.zero_grad()` before every training step.
- Use `with torch.no_grad():` for evaluation and inference to save memory and time.

## Models and optimisers

Networks are written as subclasses of **`nn.Module`**. Layers are declared in `__init__` and the
computation is written in `forward`:

```python
from torch import nn

class MLP(nn.Module):
    def __init__(self, n_in: int, n_hidden: int, n_classes: int):
        super().__init__()
        self.net = nn.Sequential(
            nn.Linear(n_in, n_hidden),
            nn.ReLU(),
            nn.Linear(n_hidden, n_classes),   # raw logits, no softmax
        )

    def forward(self, x):
        return self.net(x)

model = MLP(20, 64, 3).to(device)
loss_fn = nn.CrossEntropyLoss()             # applies log-softmax internally
optimizer = torch.optim.AdamW(model.parameters(), lr=1e-3, weight_decay=1e-2)
```

An **optimiser** implements the update rule using the gradients stored in each parameter:

- **SGD** applies $\theta \leftarrow \theta - \eta \nabla_\theta L$, often with **momentum** to smooth
  the direction of travel.
- **Adam** keeps running averages of gradients and of their squares, giving each parameter its own
  adaptive step size. **AdamW** fixes how weight decay is applied and is the usual default for modern
  networks, including Transformers.

The learning rate remains the most important hyperparameter. A **learning rate scheduler**
(`torch.optim.lr_scheduler`) can lower it during training, for example with cosine decay or after a
warm-up phase.

To inspect a model, `print(model)` lists its layers, and
`sum(p.numel() for p in model.parameters())` counts its parameters. A quick sanity check before any
long run is to **overfit a single small batch**: if the loss does not drop close to zero after a few
hundred steps, there is a bug in the model, the loss or the data pipeline, and more training will not
fix it.

### Key takeaways

- Models subclass `nn.Module`: declare layers in `__init__` and the computation in `forward`.
- With `nn.CrossEntropyLoss`, the last layer outputs raw logits because the loss applies the softmax itself.
- AdamW is the usual default optimiser; the learning rate is the most important hyperparameter.
- Overfitting a single small batch is a quick sanity check before any long run.

## The training loop

Unlike higher-level libraries, PyTorch makes you write the **training loop** yourself. Data is served in
mini-batches by a **`DataLoader`**:

```python
from torch.utils.data import DataLoader, TensorDataset

train_loader = DataLoader(TensorDataset(X_train, y_train), batch_size=64, shuffle=True)
val_loader = DataLoader(TensorDataset(X_val, y_val), batch_size=256)

for epoch in range(20):
    model.train()
    for xb, yb in train_loader:
        xb, yb = xb.to(device), yb.to(device)
        logits = model(xb)               # 1. forward pass
        loss = loss_fn(logits, yb)       # 2. compute loss
        optimizer.zero_grad()            # 3. reset gradients
        loss.backward()                  # 4. backpropagation
        optimizer.step()                 # 5. update weights

    model.eval()
    correct = 0
    with torch.no_grad():
        for xb, yb in val_loader:
            preds = model(xb.to(device)).argmax(dim=1)
            correct += (preds == yb.to(device)).sum().item()
    print(epoch, loss.item(), correct / len(y_val))
```

Memorise the five steps: **forward, loss, zero_grad, backward, step**.

`model.train()` and `model.eval()` switch the behaviour of layers such as dropout and batch
normalisation; forgetting `eval()` gives noisy validation scores. Track validation metrics every epoch
and use **early stopping**: keep the weights from the best validation epoch, saved with
`torch.save(model.state_dict(), "best.pt")`, and stop when the score has not improved for a few epochs.

To reuse the model later, rebuild the same class, call `model.load_state_dict(torch.load("best.pt"))`
and switch to `model.eval()` before making predictions. For speed on modern GPUs, mixed precision
(`torch.autocast`) runs most operations in 16-bit floats and can nearly halve training time.

### Self-check

1. Why should the last layer output raw logits when using `nn.CrossEntropyLoss`?
2. What happens if you forget `optimizer.zero_grad()`?
3. During validation, which call switches dropout off, and which one saves memory by disabling
   gradient tracking?
4. How do you move a model and a batch of data onto the GPU?

### Key takeaways

- PyTorch makes you write the training loop yourself, with data served by a `DataLoader`.
- Training step: forward, loss, `zero_grad`, `backward`, `step`.
- Call `model.train()` for training and `model.eval()` for validation and prediction.
- Save the `state_dict()` of the best validation epoch and stop early when progress stalls.
