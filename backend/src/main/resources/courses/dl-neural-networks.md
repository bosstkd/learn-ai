# Neural Networks

### Lesson summary

- A neuron computes a weighted sum plus a bias, followed by an activation function.
- Non-linear activations such as ReLU let stacked layers learn complex functions.
- Training minimises a loss function with gradient descent.
- Backpropagation computes every gradient efficiently with the chain rule.

## The perceptron

A **neural network** is built from simple units called **neurons**. The oldest model, the
**perceptron** (Rosenblatt, 1958), takes an input vector $\mathbf{x}$, computes a weighted sum plus a
**bias**, and outputs 1 if the result is positive:

$$
\hat{y} = \begin{cases} 1 & \text{if } \mathbf{w} \cdot \mathbf{x} + b > 0 \\ 0 & \text{otherwise} \end{cases}
$$

The **weights** $\mathbf{w}$ say how much each input matters; the bias $b$ shifts the decision
boundary. Geometrically, a perceptron draws a straight line (a hyperplane in higher dimensions) and
classifies points by which side they fall on.

```python
import numpy as np

def perceptron(x: np.ndarray, w: np.ndarray, b: float) -> int:
    return int(w @ x + b > 0)

w, b = np.array([1.0, 1.0]), -1.5        # logical AND
print([perceptron(np.array(p), w, b) for p in [(0, 0), (0, 1), (1, 0), (1, 1)]])  # [0, 0, 0, 1]
```

A single perceptron can only solve **linearly separable** problems. The famous counter-example is
**XOR**: no straight line separates $(0,1)$ and $(1,0)$ from $(0,0)$ and $(1,1)$. The solution is to
stack neurons into **layers**: a **multi-layer perceptron (MLP)** has an input layer, one or more
**hidden layers** and an output layer. Each layer computes

$$
\mathbf{h} = f(W\mathbf{x} + \mathbf{b})
$$

where $W$ is a weight matrix and $f$ is an **activation function**. With enough hidden units, an MLP
can approximate any continuous function (the **universal approximation theorem**).

### Key takeaways

- A perceptron outputs 1 when $\mathbf{w} \cdot \mathbf{x} + b > 0$, which draws a straight line through the input space.
- A single perceptron only solves linearly separable problems, so it cannot learn XOR.
- A multi-layer perceptron stacks layers that each compute $\mathbf{h} = f(W\mathbf{x} + \mathbf{b})$.
- With enough hidden units, an MLP can approximate any continuous function.

## Activation functions

Without a non-linear activation, stacking layers is useless: a composition of linear maps is still a
single linear map. The activation function is what lets a network model curves, interactions and
complex decision boundaries.

Common choices:

- **Sigmoid** $\sigma(z) = \frac{1}{1 + e^{-z}}$ squashes values into $(0, 1)$. Useful for a binary
  output probability, but in hidden layers its gradient is tiny for large $|z|$, which causes the
  **vanishing gradient** problem in deep networks.
- **Tanh** maps to $(-1, 1)$ and is zero-centred, but saturates the same way.
- **ReLU** $\text{ReLU}(z) = \max(0, z)$ is the default for hidden layers: cheap, and its gradient is 1
  for positive inputs, so signals flow well through many layers. Units can "die" if they always receive
  negative inputs; **Leaky ReLU** (small slope for negatives) and **GELU** (a smooth variant used in
  Transformers) avoid this.
- **Softmax** turns a vector of scores (logits) into a probability distribution for multi-class output:

$$
\text{softmax}(\mathbf{z})_i = \frac{e^{z_i}}{\sum_j e^{z_j}}
$$

```python
def relu(z):
    return np.maximum(0, z)

def softmax(z):
    e = np.exp(z - z.max())      # subtract max for numerical stability
    return e / e.sum()

print(softmax(np.array([2.0, 1.0, 0.1])))   # [0.659 0.242 0.099]
```

Rule of thumb: ReLU (or GELU) in hidden layers; sigmoid for binary output, softmax for multi-class
output, and no activation for regression output.

### Key takeaways

- Without non-linear activations, stacked layers collapse into a single linear map.
- Sigmoid and tanh saturate, which causes vanishing gradients in deep networks.
- ReLU, $\max(0, z)$, is the default for hidden layers; Leaky ReLU and GELU avoid dead units.
- Use sigmoid for binary output, softmax for multi-class output and no activation for regression output.

## Loss functions and gradient descent

Training means finding weights that make predictions close to targets. A **loss function** measures
the error on one batch of data:

- **Mean squared error** for regression: $L = \frac{1}{n}\sum_i (y_i - \hat{y}_i)^2$.
- **Cross-entropy** for classification: $L = -\sum_k y_k \log \hat{y}_k$, where $\mathbf{y}$ is the
  one-hot target and $\hat{\mathbf{y}}$ the softmax output. It strongly punishes confident wrong
  answers.

The loss is a function of all the weights $\theta$. **Gradient descent** repeatedly moves the weights a
small step in the direction that decreases the loss fastest, the negative gradient:

$$
\theta \leftarrow \theta - \eta \, \nabla_\theta L
$$

The **learning rate** $\eta$ controls the step size. Too large and training diverges or oscillates;
too small and it crawls. In practice, we use **mini-batch stochastic gradient descent**: the gradient is
estimated on a small batch (32 to 512 examples) rather than the whole dataset, which is much faster and
adds helpful noise. One full pass over the training data is called an **epoch**.

The remaining question is how to compute $\nabla_\theta L$ efficiently for millions of weights. That is
the job of backpropagation.

### Key takeaways

- Use mean squared error for regression and cross-entropy for classification.
- Gradient descent updates the weights with $\theta \leftarrow \theta - \eta \, \nabla_\theta L$.
- A learning rate that is too large makes training diverge; one that is too small makes it crawl.
- Mini-batch stochastic gradient descent estimates the gradient on small batches; one epoch is a full pass over the data.

## Backpropagation

**Backpropagation** is the algorithm that computes the gradient of the loss with respect to every
weight in one backward sweep. It is simply the **chain rule** of calculus applied systematically.

Training a network alternates two passes:

1. **Forward pass**: compute each layer's output from the input up to the loss, storing intermediate
   values.
2. **Backward pass**: starting from $\frac{\partial L}{\partial L} = 1$, propagate gradients layer by
   layer towards the input.

For one layer $\mathbf{z} = W\mathbf{x} + \mathbf{b}$, $\mathbf{h} = f(\mathbf{z})$, if we already know
$\frac{\partial L}{\partial \mathbf{h}}$ from the layer above, then:

$$
\frac{\partial L}{\partial \mathbf{z}} = \frac{\partial L}{\partial \mathbf{h}} \odot f'(\mathbf{z}), \qquad
\frac{\partial L}{\partial W} = \frac{\partial L}{\partial \mathbf{z}} \, \mathbf{x}^\top, \qquad
\frac{\partial L}{\partial \mathbf{x}} = W^\top \frac{\partial L}{\partial \mathbf{z}}
$$

The last term is passed on to the previous layer, and the process repeats. Each gradient is reused, so
the whole backward pass costs only a small constant factor more than the forward pass (roughly twice).

```python
# One sigmoid neuron, squared error, single example
x, y = np.array([0.5, -1.0]), 1.0
w, b, lr = np.array([0.1, 0.2]), 0.0, 0.5

z = w @ x + b
y_hat = 1 / (1 + np.exp(-z))
dL_dyhat = 2 * (y_hat - y)
dL_dz = dL_dyhat * y_hat * (1 - y_hat)   # sigmoid derivative
w -= lr * dL_dz * x
b -= lr * dL_dz
```

This also explains vanishing gradients: multiplying many small derivatives $f'(z)$ makes early-layer
gradients shrink towards zero. ReLU, careful initialisation and normalisation layers fight this. You
will rarely write backpropagation by hand: frameworks such as PyTorch do it automatically (autograd).

### Self-check

1. Why is a deep network without activation functions no better than linear regression?
2. What happens if the learning rate is far too large?
3. Why do sigmoid hidden layers make deep networks hard to train?
4. Which output activation and loss would you use for a 10-class problem?

### Key takeaways

- Backpropagation is the chain rule applied backwards, layer by layer, to get every gradient.
- Training alternates a forward pass that stores intermediate values and a backward pass that propagates gradients.
- The backward pass costs only a small constant factor more than the forward pass.
- Multiplying many small derivatives causes vanishing gradients; ReLU, initialisation and normalisation help.
- Frameworks such as PyTorch compute gradients automatically with autograd.
