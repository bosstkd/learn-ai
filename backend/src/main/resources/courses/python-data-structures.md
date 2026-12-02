# Data Structures in Python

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

A **set** stores unique values without order. It is perfect for de-duplication and membership tests:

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

1. Lists and dicts cover 90% of your needs.
2. Use sets for uniqueness and fast membership.
3. Comprehensions replace simple loops that build collections.
