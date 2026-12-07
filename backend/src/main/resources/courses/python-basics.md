# Python Basics

### Lesson summary

- Python is the glue of AI engineering: readable code on top of fast native libraries.
- Variables are names attached to values; the type belongs to the value, and type hints document intent.
- `if`/`elif`/`else`, `for` and `while` control the flow, and indentation defines each block.
- Functions package reusable logic with parameters, default values and a `return` value.

## Why Python for AI engineering

Python is the working language of AI engineering. Almost every library you will use on this roadmap —
NumPy, pandas, scikit-learn, PyTorch, Hugging Face Transformers, LangChain — exposes a Python API first.
Python is not the fastest language, but the heavy lifting is done by optimised C, C++ or CUDA code
underneath. Python is the *glue*: it lets you describe what you want in a few readable lines.

You run Python code in two main ways:

- **Scripts**: a file such as `train.py`, executed with `python train.py`.
- **Interactive sessions**: the REPL (`python` in a terminal) or a Jupyter notebook, ideal for exploring data.

Your first program prints a message:

```python
print("Hello, AI engineer!")
```

> **Remember:** Python reads top to bottom, one statement per line, and uses **indentation** (four spaces)
> instead of braces to group code.

### Key takeaways

- Python is the interface; fast native code does the maths.
- Use scripts for repeatable work and notebooks for exploration.
- Indentation is part of the syntax: four spaces group code instead of braces.

## Variables and types

A variable is a **name attached to a value**. You create it with `=`; there is no declaration keyword.

```python
model_name = "gpt-mini"   # str
layers = 12               # int
learning_rate = 3e-4      # float
is_trained = False        # bool
```

Python is **dynamically typed**: the type belongs to the value, not to the name. Use `type()` to inspect it
and convert explicitly when needed:

```python
epochs = int("10")        # "10" -> 10
ratio = float(layers) / 4 # 3.0
label = str(42)           # "42"
```

Type hints make your intent explicit and help editors catch mistakes. They are not enforced at runtime:

```python
batch_size: int = 32
```

Strings support **f-strings**, the clearest way to build messages:

```python
print(f"{model_name} has {layers} layers, lr={learning_rate}")
```

### Quick check

What does `type(3 / 2)` return? A `float` (`1.5`): the `/` operator always produces a float. Use `//`
for integer division (`3 // 2 == 1`) and `%` for the remainder.

### Key takeaways

- A variable is a name attached to a value, created with `=` and no declaration keyword.
- Python is dynamically typed: the type belongs to the value, inspected with `type()`.
- Convert explicitly with `int()`, `float()` and `str()`; type hints are not enforced at runtime.
- The `/` operator always returns a float; `//` divides to an integer and `%` gives the remainder.
- Build readable messages with f-strings such as `f"{name} has {layers} layers"`.

## Control flow

Programs make decisions with `if`, `elif` and `else`:

```python
accuracy = 0.87
if accuracy >= 0.9:
    print("Ship it")
elif accuracy >= 0.8:
    print("Good, keep tuning")
else:
    print("Back to the drawing board")
```

```output
Good, keep tuning
```

Loops repeat work. A `for` loop iterates over any sequence; `range(n)` produces `0 … n-1`:

```python
for epoch in range(3):
    print(f"epoch {epoch}")
```

```output
epoch 0
epoch 1
epoch 2
```

A `while` loop runs as long as a condition is true. Use `break` to leave a loop early and `continue` to skip
to the next iteration:

```python
loss = 1.0
while loss > 0.1:
    loss = loss * 0.5
    if loss < 0.2:
        break
```

Comparison operators are `==`, `!=`, `<`, `<=`, `>`, `>=`; combine conditions with `and`, `or`, `not`.

> **Mnemonic — "IF-FOR-WHILE":** *if* decides once, *for* walks a collection, *while* waits for a condition.

### Key takeaways

- Make decisions with `if`, `elif` and `else`, combining conditions with `and`, `or`, `not`.
- A `for` loop walks any sequence; `range(n)` produces the numbers from 0 to n-1.
- A `while` loop repeats as long as its condition is true.
- Use `break` to leave a loop early and `continue` to skip to the next iteration.

## Functions

A function packages reusable logic. Define it with `def`, give it parameters, and `return` a result:

```python
def accuracy(correct: int, total: int) -> float:
    """Return the share of correct predictions."""
    if total == 0:
        return 0.0
    return correct / total

print(accuracy(87, 100))  # 0.87
```

```output
0.87
```

Parameters can have **default values** and be passed **by name**, which keeps calls readable:

```python
def train(epochs: int = 10, lr: float = 1e-3) -> str:
    return f"training for {epochs} epochs at lr={lr}"

train()                 # defaults
train(lr=0.01)          # keyword argument
```

The text in triple quotes is a **docstring**: tools and `help()` display it. Write one for every function you
share with others.

You are now ready for the exam: variables, types, control flow and functions.

### Key takeaways

- Define a function with `def name(params) -> type:` followed by an indented body.
- `return` sends a value back; without it the function returns `None`.
- Default values and keyword arguments such as `train(lr=0.01)` make calls readable.
- Write a docstring in triple quotes for every function you share; `help()` displays it.
- Prefer small functions that do one thing — they are easier to test.
