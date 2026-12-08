# Linear Algebra

### Lesson summary

- Vectors represent data points, features and embeddings as lists of numbers.
- The dot product measures alignment, and cosine similarity compares directions regardless of length.
- Matrices transform vectors, and a neural network layer is a matrix multiplication.

## Vectors

A **vector** is an ordered list of numbers. In machine learning, a data point (an image, a sentence
embedding, a customer) is represented as a vector of features:

$$
\mathbf{v} = \begin{bmatrix} v_1 \\ v_2 \\ \vdots \\ v_n \end{bmatrix} \in \mathbb{R}^n
$$

Vectors add component by component and can be scaled by a number:

$$
\mathbf{u} + \mathbf{v} = \begin{bmatrix} u_1 + v_1 \\ u_2 + v_2 \end{bmatrix}, \qquad
c\,\mathbf{v} = \begin{bmatrix} c v_1 \\ c v_2 \end{bmatrix}
$$

Geometrically, adding two vectors means placing them tip to tail:

![Vector addition: u + v drawn tip to tail](assets/vector-addition.svg)

The **length** (or norm) of a vector is $\lVert \mathbf{v} \rVert = \sqrt{v_1^2 + \dots + v_n^2}$.

### Key takeaways

- A vector is an ordered list of numbers; in machine learning, each data point is a feature vector.
- Vectors add component by component and can be scaled by a number.
- Geometrically, adding two vectors means placing them tip to tail.
- The norm of a vector is $\lVert \mathbf{v} \rVert = \sqrt{v_1^2 + \dots + v_n^2}$.

## Dot product and similarity

The **dot product** multiplies matching components and sums the results:

$$
\mathbf{u} \cdot \mathbf{v} = \sum_{i=1}^{n} u_i v_i = \lVert \mathbf{u} \rVert \, \lVert \mathbf{v} \rVert \cos\theta
$$

Dividing by the norms gives the **cosine similarity**, which ranges from $-1$ (opposite) to $1$ (same
direction). It is how retrieval systems compare text embeddings:

```python
import numpy as np

def cosine_similarity(u: np.ndarray, v: np.ndarray) -> float:
    return float(u @ v / (np.linalg.norm(u) * np.linalg.norm(v)))

print(cosine_similarity(np.array([1, 0]), np.array([1, 1])))  # 0.707...
```

> **Remember:** dot product large and positive = vectors point the same way.

### Key takeaways

- The dot product multiplies matching components and sums them: $\mathbf{u} \cdot \mathbf{v} = \sum_i u_i v_i$.
- The dot product measures alignment; cosine similarity normalises it by dividing by the norms.
- Cosine similarity ranges from $-1$ (opposite) to $1$ (same direction).
- Retrieval systems compare text embeddings with cosine similarity.

## Matrices

A **matrix** is a rectangular grid of numbers with $m$ rows and $n$ columns: $A \in \mathbb{R}^{m \times n}$.
Multiplying a matrix by a vector transforms it — this is exactly what a neural network layer does:

$$
\mathbf{y} = W\mathbf{x} + \mathbf{b}
$$

The product $AB$ is defined when the number of columns of $A$ equals the number of rows of $B$; entry
$(i, j)$ is the dot product of row $i$ of $A$ with column $j$ of $B$.

```python
W = np.array([[1, 2],
              [0, 1]])
x = np.array([3, 4])
print(W @ x)        # [11  4]
print(W.T)          # transpose: rows become columns
```

Key properties to memorise:

- $AB \neq BA$ in general (order matters).
- $(AB)^\top = B^\top A^\top$.
- The identity matrix $I$ leaves vectors unchanged: $I\mathbf{x} = \mathbf{x}$.

### Key takeaways

- Data points are vectors; layers are matrices, as in $\mathbf{y} = W\mathbf{x} + \mathbf{b}$.
- Check shapes before multiplying: $(m \times n)(n \times p) = (m \times p)$.
- Entry $(i, j)$ of $AB$ is the dot product of row $i$ of $A$ with column $j$ of $B$.
- Order matters: $AB \neq BA$ in general, and $(AB)^\top = B^\top A^\top$.
- The identity matrix leaves vectors unchanged: $I\mathbf{x} = \mathbf{x}$.
