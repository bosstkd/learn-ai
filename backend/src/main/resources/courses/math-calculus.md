# Calculus for ML

### Lesson summary

- A derivative measures how fast an output changes when its input changes.
- The gradient collects the partial derivatives and points towards the steepest increase.
- The chain rule differentiates composed functions, which is what backpropagation applies.
- Gradient descent steps against the gradient, scaled by the learning rate, to reduce a loss.

## Derivatives: measuring change

Training a machine learning model means adjusting numbers (the **parameters**) so that an error
measure (the **loss**) gets smaller. To know which direction to move each parameter, we need to know
how the loss changes when that parameter changes a little. This is exactly what a **derivative** tells
us.

For a function $f(x)$, the derivative at a point $x$ is the slope of the tangent line at that point:

$$
f'(x) = \lim_{h \to 0} \frac{f(x + h) - f(x)}{h}
$$

A positive derivative means $f$ increases when $x$ increases; a negative derivative means it
decreases; a derivative of zero means the function is locally flat, which happens at a **minimum**, a
**maximum** or a saddle point.

A few rules cover most of what you will meet:

- **Power rule**: $\frac{d}{dx} x^n = n x^{n-1}$, so the derivative of $x^2$ is $2x$.
- **Constant multiple**: $\frac{d}{dx} c f(x) = c f'(x)$.
- **Sum rule**: the derivative of a sum is the sum of the derivatives.
- **Exponential and log**: $\frac{d}{dx} e^x = e^x$ and $\frac{d}{dx} \ln x = \frac{1}{x}$.

You can check a derivative numerically with a tiny step $h$. This trick, called a **finite
difference**, is also used to test handwritten gradient code:

```python
def f(x):
    return x ** 2 + 3 * x

def numerical_derivative(f, x, h=1e-6):
    return (f(x + h) - f(x - h)) / (2 * h)

print(numerical_derivative(f, 2.0))  # about 7.0, since f'(x) = 2x + 3
```

### Key takeaways

- A derivative is a slope: how fast a function changes when its input changes.
- Positive means increasing, negative means decreasing, and zero means locally flat.
- Power rule: $\frac{d}{dx} x^n = n x^{n-1}$; also $\frac{d}{dx} e^x = e^x$ and $\frac{d}{dx} \ln x = \frac{1}{x}$.
- A finite difference $\frac{f(x + h) - f(x - h)}{2h}$ checks a derivative or handwritten gradient code numerically.

## Partial derivatives and the gradient

Real models have many parameters, so the loss is a function of many variables, for example
$L(w_1, w_2)$. A **partial derivative** measures how the function changes when one variable moves and
all the others stay fixed. It is written with a curly d:

$$
f(x, y) = x^2 y + 3y \quad\Rightarrow\quad
\frac{\partial f}{\partial x} = 2xy, \qquad
\frac{\partial f}{\partial y} = x^2 + 3
$$

To compute $\partial f / \partial x$ you simply treat $y$ as a constant and apply the usual rules.

Stacking all partial derivatives into a vector gives the **gradient**:

$$
\nabla f(\mathbf{x}) = \left( \frac{\partial f}{\partial x_1}, \frac{\partial f}{\partial x_2},
\dots, \frac{\partial f}{\partial x_n} \right)
$$

The gradient has a very useful geometric meaning: it points in the direction of **steepest ascent**,
and its length tells you how steep the slope is. Consequently, $-\nabla f$ points in the direction of
steepest descent. At a minimum of a smooth function, the gradient is the zero vector.

For a model with a million weights, the gradient of the loss is a vector of a million numbers, one per
weight. Each number answers the question: "if I nudge this weight up slightly, does the loss go up or
down, and by how much?"

### Key takeaways

- A partial derivative changes one variable and keeps the others fixed, treated as constants.
- The gradient $\nabla f$ stacks all partial derivatives into a vector.
- The gradient points towards steepest ascent, so $-\nabla f$ points towards steepest descent.
- At a minimum of a smooth function, the gradient is the zero vector.
- A model with a million weights has a gradient of a million numbers, one per weight.

## The chain rule

Neural networks are built by composing simple functions: a linear layer, then an activation, then
another layer, then a loss. To differentiate a composition, we use the **chain rule**. If
$y = f(g(x))$, then:

$$
\frac{dy}{dx} = f'(g(x)) \cdot g'(x)
$$

Written with an intermediate variable $u = g(x)$, this becomes the easy-to-remember form
$\frac{dy}{dx} = \frac{dy}{du} \cdot \frac{du}{dx}$: you multiply the local derivatives along the
path.

Example: $y = (3x + 1)^2$. Set $u = 3x + 1$, so $y = u^2$. Then $\frac{dy}{du} = 2u$ and
$\frac{du}{dx} = 3$, giving $\frac{dy}{dx} = 6(3x + 1)$.

A classic case in machine learning is the **sigmoid** function
$\sigma(z) = \frac{1}{1 + e^{-z}}$, whose derivative has the neat form
$\sigma'(z) = \sigma(z)(1 - \sigma(z))$. When the sigmoid follows a linear step $z = wx + b$, the chain
rule gives $\frac{\partial \sigma}{\partial w} = \sigma(z)(1 - \sigma(z)) \cdot x$.

**Backpropagation** is nothing more than the chain rule applied systematically from the loss back to
every weight, reusing intermediate results so that the whole gradient costs about as much as one
forward pass. Frameworks such as PyTorch do this automatically with **automatic differentiation**:

```python
import torch

x = torch.tensor(2.0, requires_grad=True)
y = (3 * x + 1) ** 2
y.backward()
print(x.grad)  # tensor(42.) = 6 * (3 * 2 + 1)
```

### Key takeaways

- The chain rule multiplies local derivatives along a composition: $\frac{dy}{dx} = \frac{dy}{du} \cdot \frac{du}{dx}$.
- The sigmoid $\sigma(z) = \frac{1}{1 + e^{-z}}$ has the derivative $\sigma(z)(1 - \sigma(z))$.
- Backpropagation is the chain rule applied systematically from the loss back to every weight.
- Frameworks such as PyTorch compute gradients with automatic differentiation, for example `y.backward()`.

## Gradient descent

Once we can compute the gradient, we can minimise the loss with **gradient descent**: repeatedly take
a small step in the direction opposite to the gradient.

$$
\mathbf{w} \leftarrow \mathbf{w} - \eta \, \nabla L(\mathbf{w})
$$

Here $\eta$ is the **learning rate**, a hyperparameter that controls the step size. Choosing it is an
important practical skill:

- Too small: training is very slow and may stall.
- Too large: the steps overshoot the minimum and the loss oscillates or explodes.
- Just right: the loss decreases steadily and then levels off.

```python
def loss(w):
    return (w - 4) ** 2

def grad(w):
    return 2 * (w - 4)

w, lr = 0.0, 0.1
for step in range(50):
    w = w - lr * grad(w)
print(round(w, 3))  # close to 4.0, the minimum
```

In practice, computing the gradient over the whole dataset is expensive, so we use **stochastic
gradient descent** (SGD): each step uses a small random **mini-batch** of examples. The gradient is
noisier but much cheaper, and the noise can even help escape poor regions. Optimisers such as
**momentum** and **Adam** refine this basic rule by smoothing the steps and adapting the learning rate
per parameter.

Loss surfaces of deep networks are not convex, so gradient descent finds a good **local minimum**
rather than a guaranteed global one. In practice, these solutions work very well.

### Self-check

1. What is the gradient of $f(x, y) = x^2 + 2xy$?
2. Why do we move in the direction of $-\nabla L$ rather than $+\nabla L$?
3. What symptom suggests the learning rate is too large?
4. How would you check a handwritten gradient function numerically?

### Key takeaways

- Gradient descent updates parameters with $\mathbf{w} \leftarrow \mathbf{w} - \eta \nabla L$.
- The learning rate controls the step size: too small is slow, too large diverges.
- Stochastic gradient descent uses a small random mini-batch per step: noisier but much cheaper.
- Optimisers such as momentum and Adam smooth the steps and adapt the learning rate per parameter.
- On non-convex loss surfaces, gradient descent finds a good local minimum, not a guaranteed global one.
