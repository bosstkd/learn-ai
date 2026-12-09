# Modules, paquets et POO

### Lesson summary

- Les modules et les paquets découpent le code en fichiers et en dossiers importables.
- Un environnement virtuel isole les dépendances de chaque projet, installées avec pip.
- Les classes regroupent données et comportement ; `__init__` prépare chaque nouvel objet.

## Modules et paquets

Quand un projet grandit, on le découpe en **modules** : chaque fichier `.py` est un module. Un dossier de modules
contenant un fichier `__init__.py` est un **paquet (package)**.

```text
my_project/
├── data/
│   ├── __init__.py
│   └── loaders.py
└── train.py
```

Importez ce dont vous avez besoin :

```python
import math
from pathlib import Path
from data.loaders import load_csv

print(math.sqrt(16))
```

Le code placé au niveau principal d'un module s'exécute à l'import. Protégez le code réservé au script avec
cette garde :

```python
if __name__ == "__main__":
    main()
```

> **À retenir :** module = fichier, paquet = dossier, `import` = emprunter le code de quelqu'un d'autre.

### Key takeaways

- Organisez le code en modules et en paquets : un module est un fichier `.py`.
- Un paquet est un dossier de modules qui contient un fichier `__init__.py`.
- Le code placé au niveau principal d'un module s'exécute à l'import.
- Protégez le code réservé au script avec la garde `if __name__ == "__main__":`.

## Environnements virtuels et pip

Chaque projet a besoin de ses propres versions de bibliothèques (libraries). Un **environnement virtuel (virtual
environment)** les isole :

```bash
python -m venv .venv
source .venv/bin/activate      # Windows: .venv\Scripts\activate
pip install numpy pandas
pip freeze > requirements.txt
```

Versionnez `requirements.txt` (ou `pyproject.toml`), jamais le dossier `.venv`. Un collègue recrée le même
environnement avec `pip install -r requirements.txt`.

### Pourquoi c'est important en IA

Les bibliothèques d'apprentissage profond (deep learning) fixent des versions précises de CUDA et de NumPy.
Mélanger plusieurs projets dans un seul environnement global est le plus sûr moyen de casser un modèle (model)
qui fonctionnait. Un projet, un environnement.

### Key takeaways

- Utilisez un environnement virtuel par projet, créé avec `python -m venv .venv`.
- Installez les bibliothèques avec `pip install` et notez les versions avec `pip freeze > requirements.txt`.
- Versionnez `requirements.txt` ou `pyproject.toml`, jamais le dossier `.venv`.
- Un collègue recrée l'environnement avec `pip install -r requirements.txt`.

## Classes et objets

Une **classe (class)** regroupe des données, les attributs (attributes), et un comportement, les méthodes
(methods). Un **objet (object)** est une instance d'une classe.

```python
class Model:
    def __init__(self, name: str, layers: int):
        self.name = name
        self.layers = layers
        self.trained = False

    def train(self, epochs: int) -> None:
        print(f"Training {self.name} for {epochs} epochs")
        self.trained = True

model = Model("tiny-net", layers=4)
model.train(epochs=5)
```

`__init__` est le constructeur (constructor) ; `self` est l'objet lui-même. L'**héritage (inheritance)** permet
à une classe de réutiliser une autre classe et de la spécialiser :

```python
class Classifier(Model):
    def predict(self, x: float) -> int:
        return int(x > 0.5)
```

PyTorch utilise exactement ce schéma : vos réseaux de neurones (neural networks) héritent de `torch.nn.Module`.

> **Moyen mnémotechnique : « classe = emporte-pièce, objet = biscuit ».**

### Key takeaways

- Les classes regroupent un état et un comportement ; l'héritage les spécialise.
- Un objet est une instance d'une classe : classe = emporte-pièce, objet = biscuit.
- `__init__` est le constructeur et `self` est l'objet lui-même.
- Les réseaux de neurones de PyTorch héritent de `torch.nn.Module`, exactement selon ce schéma.
