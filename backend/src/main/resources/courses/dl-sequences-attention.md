# Sequences and Attention

### Lesson summary

- Recurrent networks read a sequence step by step but struggle with long-range dependencies.
- Attention lets every token weigh every other token through queries, keys and values.
- The Transformer stacks attention and feed-forward layers with residual connections.
- Transformers won because they train in parallel and scale with data and compute.

## Sequential data and recurrent networks

Many kinds of data are **sequences**: words in a sentence, notes in a melody, sensor readings over time.
The order matters ("dog bites man" is not "man bites dog") and the length varies from one example to
the next. A plain feed-forward network expects a fixed-size input, so it cannot handle sequences well.

A **recurrent neural network (RNN)** processes a sequence one element at a time while carrying a
**hidden state** $\mathbf{h}_t$, a vector that summarises everything seen so far:

$$
\mathbf{h}_t = \tanh(W_h \mathbf{h}_{t-1} + W_x \mathbf{x}_t + \mathbf{b})
$$

The same weights $W_h$ and $W_x$ are reused at every step, so one small set of parameters handles
sequences of any length.

```python
import numpy as np

def rnn(xs, W_h, W_x, b):
    h = np.zeros(W_h.shape[0])
    for x in xs:                      # one step per token
        h = np.tanh(W_h @ h + W_x @ x + b)
    return h                          # final summary of the sequence
```

RNNs have two well-known weaknesses:

- **Vanishing (or exploding) gradients**: training multiplies many matrices together through time, so
  the signal from early tokens fades. Variants such as the **LSTM** and **GRU** add gates that decide
  what to keep or forget, which helps but does not fully solve the problem.
- **Sequential computation**: step $t$ needs step $t-1$, so the work cannot be parallelised across
  the sequence. Training on long texts with modern GPUs is slow.

In an encoder-decoder RNN (used for translation), the whole input is squeezed into a single final
vector. That **bottleneck** is exactly what attention was invented to remove.

### Key takeaways

- An RNN reads a sequence step by step, carrying a hidden state that summarises the past.
- RNNs reuse the same weights at every step, so they handle sequences of any length.
- RNNs suffer from vanishing gradients and cannot be parallelised across the sequence.
- Encoder-decoder RNNs squeeze the whole input into one vector, a bottleneck attention removes.

## The attention mechanism

**Attention** lets a model look back at every position of the input and decide, for the current step,
which positions are most relevant. Instead of one compressed summary, the model builds a **weighted
average** of all the input vectors, with weights computed on the fly.

The modern formulation uses three roles for each token, each obtained by a learned linear projection:

- a **query** $\mathbf{q}$: "what am I looking for?"
- a **key** $\mathbf{k}$: "what do I contain?"
- a **value** $\mathbf{v}$: "what do I pass on if selected?"

The relevance of token $j$ to token $i$ is the dot product $\mathbf{q}_i \cdot \mathbf{k}_j$. A
**softmax** turns the scores into weights that sum to 1, and the output is the weighted sum of values.
Stacking all tokens into matrices gives **scaled dot-product attention**:

$$
\text{Attention}(Q, K, V) = \text{softmax}\!\left(\frac{Q K^\top}{\sqrt{d_k}}\right) V
$$

Dividing by $\sqrt{d_k}$ (the key dimension) keeps the scores from growing too large, which would make
the softmax saturate and the gradients vanish.

```python
def softmax(z):
    z = z - z.max(axis=-1, keepdims=True)   # numerical stability
    e = np.exp(z)
    return e / e.sum(axis=-1, keepdims=True)

def attention(Q, K, V):
    scores = Q @ K.T / np.sqrt(K.shape[-1])  # (n, n) relevance matrix
    return softmax(scores) @ V               # (n, d_v)
```

When queries, keys and values all come from the same sequence, this is called **self-attention**:
every token can directly "see" every other token, whatever the distance between them. The path between
two distant words is one step long instead of up to $n$ steps in an RNN.

### Key takeaways

- Attention computes a weighted average of values, weighted by query-key similarity.
- Scaled dot-product attention: $\text{softmax}(QK^\top / \sqrt{d_k})\,V$.
- Dividing by $\sqrt{d_k}$ stops the softmax from saturating and the gradients from vanishing.
- Self-attention connects every token to every other token in a single step.

## The Transformer architecture

The **Transformer** (introduced in the 2017 paper "Attention Is All You Need") drops recurrence
entirely and builds a network from attention blocks. Each block contains:

1. **Multi-head self-attention**: several attention operations ("heads") run in parallel on smaller
   projections, so each head can specialise (syntax, coreference, nearby words...). Their outputs are
   concatenated and projected back.
2. A position-wise **feed-forward network**: two linear layers with a non-linearity, applied to each
   token independently.
3. **Residual connections** ($\mathbf{x} + f(\mathbf{x})$) and **layer normalisation** around both
   sub-layers, which keep training stable when dozens of blocks are stacked.

Because attention treats its input as a set, the model has no built-in notion of order. Transformers
therefore add **positional information** to the token embeddings, either fixed sinusoidal patterns or
learned/rotary position encodings.

Three families of Transformers exist:

- **Encoder-only** models read the whole text in both directions; good for classification and
  embeddings.
- **Decoder-only** models use a **causal mask** so that each token only attends to previous tokens;
  they generate text one token at a time. Most large language models belong to this family.
- **Encoder-decoder** models encode an input and then generate an output (translation,
  summarisation).

The causal mask simply sets the scores of future positions to $-\infty$ before the softmax:

```python fragment
n = scores.shape[0]
mask = np.triu(np.ones((n, n)), k=1).astype(bool)  # True above the diagonal
scores[mask] = -np.inf                              # future tokens get weight 0
```

### Key takeaways

- A Transformer block combines multi-head self-attention and a position-wise feed-forward network.
- Residual connections and layer normalisation keep deep stacks of blocks stable.
- Attention has no notion of order, so Transformers add positional information to embeddings.
- Decoder-only Transformers use a causal mask and power most large language models.

## Why Transformers won

Transformers replaced RNNs in most natural language processing tasks, and later in vision and audio, for
practical reasons:

- **Parallelism**: all positions of a sequence are processed at once during training, which fits GPUs
  perfectly. Training on billions of tokens became feasible.
- **Long-range dependencies**: any two tokens interact in a single attention step, so information does
  not have to survive a long chain of recurrent updates.
- **Scaling**: performance keeps improving predictably as you add parameters, data and compute. This
  observation drove the growth of large language models.

There is a price. Self-attention compares every token with every other token, so its time and memory
cost grow **quadratically** with the sequence length $n$: $O(n^2 d)$. Doubling the context length
roughly quadruples the attention cost. Much engineering work (efficient attention kernels, caching of
keys and values during generation, sparse or sliding-window attention) aims to reduce this cost.

As an AI engineer, you will rarely implement a Transformer from scratch, but understanding its parts
explains many practical behaviours: why context windows are limited, why long prompts are slower and
more expensive, and why models generate text token by token.

### Self-check

1. Why do we divide the attention scores by $\sqrt{d_k}$?
2. What does the causal mask prevent, and which model family needs it?
3. Name two reasons why Transformers train faster than RNNs on large datasets.

### Key takeaways

- Transformers process all positions at once during training, which fits GPUs perfectly.
- Any two tokens interact in one attention step, which helps with long-range dependencies.
- Transformer performance improves predictably as parameters, data and compute grow.
- The cost of attention grows quadratically with sequence length: $O(n^2 d)$.
