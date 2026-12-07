# NumPy and pandas

### Lesson summary

- NumPy arrays store numbers of one type and compute on whole arrays without Python loops.
- Broadcasting stretches compatible shapes, and aggregations such as `mean` work along an axis.
- pandas DataFrames are labelled tables for loading, filtering, grouping and cleaning data.

## NumPy arrays

NumPy provides the **ndarray**: a grid of numbers of a single type, stored contiguously in memory. Operations
on whole arrays run in optimised C code, often 100 times faster than Python loops.

```python
import numpy as np

x = np.array([1.0, 2.0, 3.0])
w = np.array([0.5, -1.0, 2.0])

print(x * 2)          # element-wise: [2. 4. 6.]
print(x @ w)          # dot product: 4.5
print(x.shape)        # (3,)
```

```output
[2. 4. 6.]
4.5
(3,)
```

The dot product you just computed is the core of every neural network layer:

$$
x \cdot w = \sum_{i=1}^{n} x_i w_i
$$

Create arrays quickly with `np.zeros((2, 3))`, `np.ones(5)`, `np.arange(10)` or
`np.random.default_rng(0).normal(size=(3, 3))`.

> **Remember:** if you write a `for` loop over numbers, there is probably a vectorised NumPy function for it.

### Key takeaways

- A NumPy `ndarray` is a grid of numbers of a single type, stored contiguously in memory.
- Vectorise: operate on whole arrays in optimised C code, not element by element.
- `x * 2` works element-wise, while `x @ w` computes the dot product.
- The dot product $x \cdot w = \sum_i x_i w_i$ is the core of every neural network layer.
- Create arrays with `np.zeros`, `np.ones`, `np.arange` or `np.random.default_rng(0).normal`.

## Broadcasting and aggregation

**Broadcasting** lets NumPy combine arrays of different shapes by virtually stretching the smaller one:

```python
X = np.array([[1, 2, 3],
              [4, 5, 6]])         # shape (2, 3)
X - X.mean(axis=0)               # centre each column
```

Aggregations summarise data along an **axis**: `axis=0` goes down the rows (one result per column),
`axis=1` goes across the columns (one result per row).

```python
X.sum()          # 21
X.mean(axis=0)   # [2.5 3.5 4.5]
X.max(axis=1)    # [3 6]
```

Standardising a feature uses the mean $\mu$ and the standard deviation $\sigma$:
$z = \frac{x - \mu}{\sigma}$. You will apply this before training many models.

### Key takeaways

- Broadcasting combines arrays of different shapes by virtually stretching the smaller one.
- `X - X.mean(axis=0)` centres each column of a matrix.
- Know your axes: `axis=0` gives one result per column, `axis=1` one result per row.
- Standardise a feature with $z = \frac{x - \mu}{\sigma}$ before training many models.

## pandas DataFrames

**pandas** adds labelled, tabular data on top of NumPy. A `DataFrame` is a table; each column is a `Series`.

```python
import pandas as pd

df = pd.DataFrame({
    "model": ["a", "b", "c"],
    "accuracy": [0.81, 0.92, 0.88],
    "params_m": [11, 25, 60],
})

df.head()                               # first rows
df[df["accuracy"] > 0.85]               # filter rows
df.sort_values("params_m")              # sort
df["acc_per_m"] = df["accuracy"] / df["params_m"]
```

Load real data with `pd.read_csv("data.csv")` and summarise it with `df.describe()` or
`df.groupby("column").mean()`.

### Key takeaways

- NumPy = fast numeric arrays; pandas = labelled tables built on top of NumPy.
- A `DataFrame` is a table and each of its columns is a `Series`.
- Filter rows with `df[df["accuracy"] > 0.85]` and sort them with `df.sort_values`.
- Load data with `pd.read_csv` and summarise it with `df.describe()` or `df.groupby(...).mean()`.
