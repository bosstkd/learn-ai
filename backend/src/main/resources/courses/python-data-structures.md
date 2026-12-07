# Data Structures in Python

### Lesson summary

- Lists are ordered and mutable; tuples are ordered and immutable, ideal for fixed records.
- Dictionaries map keys to values and sets keep unique items, both with fast membership tests.
- Comprehensions build lists, dictionaries and sets in one readable expression.

## Lists and tuples

A **list** is an ordered, mutable collection. It is the workhorse of everyday Python.

```python
scores = [0.71, 0.84, 0.92]
scores.append(0.88)       # add at the end
scores[0] = 0.75          # replace an item
best = max(scores)        # 0.92
print(len(scores))        # 4
```

Indexing starts at `0`, and negative indexes count from the end (`scores[-1]` is the last item).
**Slicing** extracts a sub-list with `start:stop:step`, where `stop` is excluded:

```python
scores[1:3]   # items 1 and 2
scores[::-1]  # reversed copy
```

A **tuple** looks like a list with parentheses but cannot be modified. Use it for fixed groups of values, such
as the shape of a matrix:

```python
shape = (28, 28)
height, width = shape     # unpacking
```

> **Remember:** list = shopping list you keep editing; tuple = coordinates carved in stone.

### Key takeaways

- A list is an ordered, mutable collection: `append` adds an item and `scores[0] = x` replaces one.
- Indexing starts at `0`, and negative indexes such as `scores[-1]` count from the end.
- Slicing uses `start:stop:step` with `stop` excluded; `scores[::-1]` gives a reversed copy.
- A tuple cannot be modified; use it for fixed groups of values such as a matrix shape.

## Dictionaries and sets

A **dictionary** maps unique keys to values. Lookups by key are very fast, whatever the size.

```python
config = {"model": "resnet18", "epochs": 20, "lr": 0.001}
config["epochs"] = 30             # update
config["batch_size"] = 64         # insert
lr = config.get("lr", 0.01)       # default if missing

for key, value in config.items():
    print(key, "=", value)
```

```output
model = resnet18
epochs = 30
lr = 0.001
batch_size = 64
```

A **set** stores unique values without order. It is perfect for deduplication and membership tests:

```python
labels = ["cat", "dog", "cat", "bird"]
classes = set(labels)             # {'cat', 'dog', 'bird'}
print("dog" in classes)           # True
```

Sets support algebra: `a | b` (union), `a & b` (intersection), `a - b` (difference).

### Choosing the right structure

| Need | Use |
| --- | --- |
| Ordered items you will modify | `list` |
| Fixed record of values | `tuple` |
| Look up a value by name | `dict` |
| Unique items, fast `in` test | `set` |

### Key takeaways

- A dictionary maps unique keys to values, and lookups by key are very fast.
- `config.get("lr", 0.01)` returns a default value when the key is missing.
- A set stores unique values without order, ideal for deduplication and membership tests.
- Sets support union `a | b`, intersection `a & b` and difference `a - b`.
- Use lists for ordered items, dicts for lookups by key and sets for unique values.

## Comprehensions

A **comprehension** builds a new collection from an existing one in a single, readable expression.

```python
squares = [x * x for x in range(5)]            # [0, 1, 4, 9, 16]
evens = [x for x in range(10) if x % 2 == 0]   # with a filter
```

The same syntax works for dictionaries and sets:

```python
words = ["token", "embedding", "attention"]
lengths = {w: len(w) for w in words}           # dict comprehension
initials = {w[0] for w in words}               # set comprehension
```

Read a comprehension from the middle: *for each `x` in the source, if the condition holds, keep the
expression on the left*.

> **Rule of thumb:** if a comprehension no longer fits on one line or needs nested conditions, write a regular
> `for` loop instead. Clarity beats cleverness.

### Key takeaways

- Comprehensions replace simple loops that build collections.
- The pattern `[x * x for x in range(5) if x % 2 == 0]` adds an optional filter.
- The same syntax builds dictionaries `{w: len(w) for w in words}` and sets.
- If a comprehension no longer fits on one line, write a regular `for` loop instead.
