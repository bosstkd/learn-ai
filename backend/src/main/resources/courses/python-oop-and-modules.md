# Modules, Packages and OOP

## Modules and packages

As a project grows, you split it into **modules**: each `.py` file is a module. A folder of modules with an
`__init__.py` file is a **package**.

```text
my_project/
├── data/
│   ├── __init__.py
│   └── loaders.py
└── train.py
```

Import what you need:

```python
import math
from pathlib import Path
from data.loaders import load_csv

print(math.sqrt(16))
```

Code at the top level of a module runs on import. Protect "script-only" code with this guard:

```python
if __name__ == "__main__":
    main()
```

> **Remember:** module = file, package = folder, `import` = borrow someone else's code.

## Virtual environments and pip

Each project needs its own set of library versions. A **virtual environment** isolates them:

```bash
python -m venv .venv
source .venv/bin/activate      # Windows: .venv\Scripts\activate
pip install numpy pandas
pip freeze > requirements.txt
```

Commit `requirements.txt` (or `pyproject.toml`), never the `.venv` folder. A teammate recreates the same
environment with `pip install -r requirements.txt`.

### Why it matters in AI

Deep learning libraries pin precise versions of CUDA and NumPy. Mixing projects in one global environment is
the fastest way to break a working model. One project, one environment.

## Classes and objects

A **class** bundles data (attributes) and behaviour (methods). An **object** is one instance of a class.

```python
class Model:
    def __init__(self, name: str, layers: int):
        self.name = name
        self.layers = layers
        self.trained = False

    def train(self, epochs: int) -> None:
        print(f"Training {self.name} for {epochs} epochs")
        self.trained = True

model = Model("tiny-net", layers=4)
model.train(epochs=5)
```

`__init__` is the constructor; `self` is the object itself. **Inheritance** lets a class reuse and specialise
another one:

```python
class Classifier(Model):
    def predict(self, x: float) -> int:
        return int(x > 0.5)
```

PyTorch uses exactly this pattern: your networks inherit from `torch.nn.Module`.

> **Mnemonic — "class = cookie cutter, object = cookie".**

### Key takeaways

1. Organise code into modules and packages.
2. Use one virtual environment per project.
3. Classes group state and behaviour; inheritance specialises them.
