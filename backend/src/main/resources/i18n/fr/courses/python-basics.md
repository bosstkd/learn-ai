# Les bases de Python

### Lesson summary

- Python est la colle de l'ingénierie de l'IA : du code lisible au-dessus de bibliothèques natives rapides.
- Les variables sont des noms attachés à des valeurs ; le type appartient à la valeur, et les annotations de type documentent l'intention.
- `if`/`elif`/`else`, `for` et `while` contrôlent le déroulement, et l'indentation définit chaque bloc.
- Les fonctions regroupent une logique réutilisable avec des paramètres, des valeurs par défaut et une valeur de `return`.

## Pourquoi Python pour l'ingénierie de l'IA

Python est la langue de travail de l'ingénierie de l'IA. Presque toutes les bibliothèques (libraries) que vous
utiliserez sur cette roadmap — NumPy, pandas, scikit-learn, PyTorch, Hugging Face Transformers, LangChain — proposent
d'abord une API Python. Python n'est pas le langage le plus rapide, mais le gros du travail est fait en dessous par
du code C, C++ ou CUDA optimisé. Python est la *colle* : il vous permet de décrire ce que vous voulez en quelques
lignes lisibles.

Vous exécutez du code Python de deux façons principales :

- **Scripts** : un fichier comme `train.py`, exécuté avec `python train.py`.
- **Sessions interactives** : le REPL (`python` dans un terminal) ou un notebook Jupyter, idéal pour explorer des données.

Votre premier programme affiche un message :

```python
print("Hello, AI engineer!")
```

> **À retenir :** Python se lit de haut en bas, une instruction par ligne, et utilise l'**indentation** (quatre
> espaces) au lieu d'accolades pour regrouper le code.

### Key takeaways

- Python est l'interface ; du code natif rapide fait les calculs.
- Utilisez des scripts pour le travail répétable et des notebooks pour l'exploration.
- L'indentation fait partie de la syntaxe : quatre espaces regroupent le code au lieu d'accolades.

## Variables et types

Une variable est un **nom attaché à une valeur**. Vous la créez avec `=` ; il n'y a pas de mot-clé de déclaration.

```python
model_name = "gpt-mini"   # str
layers = 12               # int
learning_rate = 3e-4      # float
is_trained = False        # bool
```

Python est **typé dynamiquement** (dynamically typed) : le type appartient à la valeur, pas au nom. Utilisez
`type()` pour l'inspecter et convertissez explicitement si besoin :

```python
epochs = int("10")        # "10" -> 10
ratio = float(layers) / 4 # 3.0
label = str(42)           # "42"
```

Les **annotations de type (type hints)** rendent votre intention explicite et aident les éditeurs à repérer les erreurs.
Elles ne sont pas imposées à l'exécution :

```python
batch_size: int = 32
```

Les chaînes de caractères acceptent les **f-strings**, la façon la plus claire de construire des messages :

```python
print(f"{model_name} has {layers} layers, lr={learning_rate}")
```

### Vérification rapide

Que renvoie `type(3 / 2)` ? Un `float` (`1.5`) : l'opérateur `/` produit toujours un nombre à virgule flottante.
Utilisez `//` pour la division entière (`3 // 2 == 1`) et `%` pour le reste.

### Key takeaways

- Une variable est un nom attaché à une valeur, créée avec `=` et sans mot-clé de déclaration.
- Python est typé dynamiquement : le type appartient à la valeur, qu'on inspecte avec `type()`.
- Convertissez explicitement avec `int()`, `float()` et `str()` ; les annotations de type ne sont pas imposées à l'exécution.
- L'opérateur `/` renvoie toujours un float ; `//` donne une division entière et `%` le reste.
- Construisez des messages lisibles avec des f-strings comme `f"{name} has {layers} layers"`.

## Structures de contrôle

Les programmes prennent des décisions avec `if`, `elif` et `else` :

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

Les boucles répètent un travail. Une boucle `for` parcourt n'importe quelle séquence ; `range(n)` produit `0 … n-1` :

```python
for epoch in range(3):
    print(f"epoch {epoch}")
```

```output
epoch 0
epoch 1
epoch 2
```

Une boucle `while` s'exécute tant qu'une condition est vraie. Utilisez `break` pour quitter une boucle plus tôt et
`continue` pour passer directement à l'itération suivante :

```python
loss = 1.0
while loss > 0.1:
    loss = loss * 0.5
    if loss < 0.2:
        break
```

Les opérateurs de comparaison sont `==`, `!=`, `<`, `<=`, `>`, `>=` ; combinez des conditions avec `and`, `or`, `not`.

> **Moyen mnémotechnique — « IF-FOR-WHILE » :** *if* décide une fois, *for* parcourt une collection, *while*
> attend une condition.

### Key takeaways

- Prenez des décisions avec `if`, `elif` et `else`, en combinant les conditions avec `and`, `or`, `not`.
- Une boucle `for` parcourt n'importe quelle séquence ; `range(n)` produit les nombres de 0 à n-1.
- Une boucle `while` se répète tant que sa condition est vraie.
- Utilisez `break` pour quitter une boucle plus tôt et `continue` pour passer à l'itération suivante.

## Fonctions

Une fonction regroupe une logique réutilisable. Définissez-la avec `def`, donnez-lui des **paramètres (parameters)** et renvoyez un
résultat avec `return` :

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

Les paramètres peuvent avoir des **valeurs par défaut** et être passés **par nom**, ce qui garde les appels lisibles :

```python
def train(epochs: int = 10, lr: float = 1e-3) -> str:
    return f"training for {epochs} epochs at lr={lr}"

train()                 # defaults
train(lr=0.01)          # keyword argument
```

Le texte entre triples guillemets est une **docstring** : les outils et `help()` l'affichent. Écrivez-en une pour
chaque fonction que vous partagez avec d'autres.

Vous êtes maintenant prêt pour l'examen : variables, types, structures de contrôle et fonctions.

### Key takeaways

- Définissez une fonction avec `def name(params) -> type:` suivi d'un corps indenté.
- `return` renvoie une valeur ; sans lui, la fonction renvoie `None`.
- Les valeurs par défaut et les arguments nommés comme `train(lr=0.01)` rendent les appels lisibles.
- Écrivez une docstring entre triples guillemets pour chaque fonction que vous partagez ; `help()` l'affiche.
- Préférez de petites fonctions qui font une seule chose — elles sont plus faciles à tester.
