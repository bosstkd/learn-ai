# How LLMs Work

### Lesson summary

- Text is split into tokens, and the model works on token IDs, not on words.
- Pre-training teaches the model to predict the next token on huge amounts of text.
- The context window limits how many tokens the model can see at once.
- Sampling settings such as temperature control how the next token is chosen.

## Tokenisation

A **large language model (LLM)** does not read characters or words directly. Text is first split into
**tokens**, small units from a fixed **vocabulary** (typically tens of thousands to a few hundred
thousand entries). Each token is mapped to an integer ID, and each ID to a learned **embedding**
vector that enters the Transformer.

Most LLMs use **subword tokenisation**, for example **Byte Pair Encoding (BPE)**. BPE starts from
single bytes and repeatedly merges the most frequent adjacent pair into a new token. Common words end
up as a single token, while rare words are split into pieces:

```python
# Illustrative output; the exact split depends on the tokenizer
tokens = ["Token", "isation", " is", " fun", "!"]
ids = [21503, 8082, 374, 2523, 0]
```

Subword tokenisation never fails on unknown words (it can always fall back to bytes) and keeps the
vocabulary compact. A useful rule of thumb for English is **about 4 characters or 0.75 words per
token**, but code, numbers and many non-English languages use more tokens per word.

Tokens matter in practice because almost everything is measured in tokens:

- **Pricing** of hosted models (input and output tokens are often billed separately).
- **Context window** limits.
- **Latency**: output is generated one token at a time.

Tokenisation also explains some odd behaviours. A model may struggle to count the letters in a word
or to reverse a string, because it never sees the individual characters, only token IDs.

### Key takeaways

- LLMs read tokens, subword units from a fixed vocabulary, each mapped to an embedding.
- Byte Pair Encoding repeatedly merges the most frequent adjacent pair into a new token.
- For English, one token is about 4 characters or 0.75 words.
- Prices, context limits and latency are all counted in tokens.

## Pre-training: predicting the next token

An LLM is a decoder-only Transformer trained on a simple objective: **next-token prediction**. Given
the tokens $x_1, \dots, x_{t-1}$, the model outputs a probability distribution over the vocabulary for
token $x_t$. Training minimises the **cross-entropy loss** over huge text corpora:

$$
\mathcal{L} = -\sum_{t} \log P_\theta(x_t \mid x_1, \dots, x_{t-1})
$$

This stage is called **pre-training**. It is **self-supervised**: the labels are just the next tokens of
the text itself, so no human annotation is needed and trillions of tokens can be used. To predict well,
the model must implicitly learn grammar, facts, reasoning patterns and coding conventions.

A pre-trained **base model** is a powerful text completer, but not yet a helpful assistant. Two further
stages are usually applied:

1. **Instruction tuning** (supervised fine-tuning): training on examples of instructions paired with
   good answers.
2. **Preference tuning**: methods such as **RLHF** (reinforcement learning from human feedback) or
   direct preference optimisation teach the model which answers people prefer (helpful, honest,
   harmless).

Remember that an LLM has a **knowledge cutoff**: it only knows what was in its training data. It does
not look things up unless you give it the information, which is the motivation for retrieval-augmented
generation (covered in a later lesson).

### Key takeaways

- Pre-training is next-token prediction on huge corpora with a cross-entropy loss.
- Pre-training is self-supervised: the labels are the next tokens of the text itself.
- Instruction tuning and preference tuning turn a base model into a helpful assistant.
- An LLM has a knowledge cutoff and only knows what was in its training data.

## Context windows

The **context window** is the maximum number of tokens the model can process in one call, including
both your input (system instructions, conversation history, documents) **and** the generated output.
Anything outside the window is simply invisible to the model: an LLM has no memory between calls
except what you send again.

Practical consequences for an AI engineer:

- **Chat history grows**: each turn resends previous messages. Long conversations must be truncated
  or summarised.
- **Cost and latency grow with length**: attention cost increases with the number of tokens, and you
  pay for every input token on every call.
- **Long context is not perfect recall**: models can miss details buried in the middle of a very long
  input. Putting key instructions at the beginning or the end, and sending only relevant content,
  usually works better than dumping everything.

```python
def fits(prompt_tokens: int, max_output: int, window: int) -> bool:
    return prompt_tokens + max_output <= window

print(fits(prompt_tokens=120_000, max_output=4_000, window=128_000))  # True
```

```output
True
```

During generation, the model reuses previously computed keys and values (the **KV cache**) so that
each new token only requires computing attention for one new position.

### Key takeaways

- The context window holds both the input and the generated output.
- An LLM remembers nothing between calls except what you send again.
- Long conversations cost more and run slower, so truncate or summarise the history.
- Long context is not perfect recall: put key instructions at the beginning or the end.

## Sampling: from probabilities to text

At each step the model produces **logits** $z_i$, one score per vocabulary token. Text is generated
**autoregressively**: choose a token, append it, run the model again, until a stop token or a length
limit is reached. How the next token is chosen is controlled by **sampling parameters**:

- **Greedy decoding** always picks the most likely token. Deterministic but often repetitive.
- **Temperature** $T$ rescales the logits before the softmax:

$$
P(i) = \frac{e^{z_i / T}}{\sum_j e^{z_j / T}}
$$

  $T < 1$ sharpens the distribution (more focused), $T > 1$ flattens it (more diverse, more errors).
  $T \to 0$ is equivalent to greedy decoding.
- **Top-k** keeps only the $k$ most likely tokens; **top-p** (nucleus sampling) keeps the smallest set
  of tokens whose cumulative probability reaches $p$.

```python
import numpy as np

def sample(logits, temperature=0.7, rng=np.random.default_rng()):
    z = logits / temperature
    p = np.exp(z - z.max())
    p /= p.sum()
    return rng.choice(len(p), p=p)
```

Use a low temperature for extraction, classification or code; a higher one for brainstorming. Because
outputs are sampled, the same prompt can give different answers: design your application and your
tests with this non-determinism in mind.

### Self-check

1. Why might a model fail to count the letters in a long word?
2. What happens to the output distribution when the temperature goes towards 0?
3. Why does a long chat conversation become slower and more expensive?

### Key takeaways

- Text is generated autoregressively, one token at a time, from the logits of each step.
- Temperature below 1 sharpens the distribution; above 1 flattens it; towards 0 it becomes greedy.
- Top-k keeps the $k$ most likely tokens; top-p keeps the smallest set reaching probability $p$.
- Use a low temperature for extraction and code, and design tests for non-deterministic outputs.
