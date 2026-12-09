# Structures de données en Python

### Lesson summary

- Les listes sont ordonnées et modifiables ; les tuples sont ordonnés et immuables, idéaux pour des enregistrements fixes.
- Les dictionnaires associent des clés à des valeurs et les ensembles gardent des éléments uniques, tous deux avec des tests d'appartenance rapides.
- Les compréhensions construisent des listes, des dictionnaires et des ensembles en une seule expression lisible.

## Listes et tuples

Une **liste** (list) est une collection ordonnée et **modifiable (mutable)**. C'est la bête de somme du Python de tous
les jours.

```python
scores = [0.71, 0.84, 0.92]
scores.append(0.88)       # add at the end
scores[0] = 0.75          # replace an item
best = max(scores)        # 0.92
print(len(scores))        # 4
```

L'indexation commence à `0`, et les indices négatifs comptent à partir de la fin (`scores[-1]` est le dernier élément).
Le **découpage** (slicing) extrait une sous-liste avec `start:stop:step`, où `stop` est exclu :

```python
scores[1:3]   # items 1 and 2
scores[::-1]  # reversed copy
```

Un **tuple** ressemble à une liste entre parenthèses, mais ne peut pas être modifié. Utilisez-le pour des groupes
fixes de valeurs, comme la forme d'une matrice :

```python
shape = (28, 28)
height, width = shape     # unpacking
```

> **À retenir :** liste = liste de courses que vous modifiez sans cesse ; tuple = coordonnées gravées dans la pierre.

### Key takeaways

- Une liste est une collection ordonnée et modifiable : `append` ajoute un élément et `scores[0] = x` en remplace un.
- L'indexation commence à `0`, et les indices négatifs comme `scores[-1]` comptent à partir de la fin.
- Le découpage utilise `start:stop:step` avec `stop` exclu ; `scores[::-1]` donne une copie inversée.
- Un tuple ne peut pas être modifié ; utilisez-le pour des groupes fixes de valeurs comme la forme d'une matrice.

## Dictionnaires et ensembles

Un **dictionnaire** (dictionary) associe des clés uniques à des valeurs. Les recherches par clé sont très rapides,
quelle que soit la taille.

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

Un **ensemble** (set) stocke des valeurs uniques sans ordre. Il est parfait pour la déduplication et les tests
d'appartenance :

```python
labels = ["cat", "dog", "cat", "bird"]
classes = set(labels)             # {'cat', 'dog', 'bird'}
print("dog" in classes)           # True
```

Les ensembles se prêtent à l'algèbre : `a | b` (union), `a & b` (intersection), `a - b` (différence).

### Choisir la bonne structure

| Besoin | Utilisez |
| --- | --- |
| Éléments ordonnés que vous allez modifier | `list` |
| Enregistrement fixe de valeurs | `tuple` |
| Retrouver une valeur par son nom | `dict` |
| Éléments uniques, test `in` rapide | `set` |

### Key takeaways

- Un dictionnaire associe des clés uniques à des valeurs, et les recherches par clé sont très rapides.
- `config.get("lr", 0.01)` renvoie une valeur par défaut quand la clé est absente.
- Un ensemble stocke des valeurs uniques sans ordre, idéal pour la déduplication et les tests d'appartenance.
- Les ensembles permettent l'union `a | b`, l'intersection `a & b` et la différence `a - b`.
- Utilisez des listes pour les éléments ordonnés, des dictionnaires pour les recherches par clé et des ensembles pour les valeurs uniques.

## Compréhensions

Une **compréhension** (comprehension) construit une nouvelle collection à partir d'une collection existante en une
seule expression lisible.

```python
squares = [x * x for x in range(5)]            # [0, 1, 4, 9, 16]
evens = [x for x in range(10) if x % 2 == 0]   # with a filter
```

La même syntaxe fonctionne pour les dictionnaires et les ensembles :

```python
words = ["token", "embedding", "attention"]
lengths = {w: len(w) for w in words}           # dict comprehension
initials = {w[0] for w in words}               # set comprehension
```

Lisez une compréhension à partir du milieu : *pour chaque `x` de la source, si la condition est vraie, gardez
l'expression de gauche*.

> **Règle empirique :** si une compréhension ne tient plus sur une ligne ou a besoin de conditions imbriquées,
> écrivez plutôt une boucle `for` classique. La clarté l'emporte sur l'astuce.

### Key takeaways

- Les compréhensions remplacent les boucles simples qui construisent des collections.
- Le motif `[x * x for x in range(5) if x % 2 == 0]` ajoute un filtre facultatif.
- La même syntaxe construit des dictionnaires `{w: len(w) for w in words}` et des ensembles.
- Si une compréhension ne tient plus sur une ligne, écrivez plutôt une boucle `for` classique.
