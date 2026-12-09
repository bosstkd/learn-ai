# Entraîner avec PyTorch

### Lesson summary

- Les tenseurs sont des tableaux multidimensionnels qui peuvent s'exécuter sur un GPU.
- Autograd enregistre les opérations et calcule les gradients avec `backward()`.
- Les modèles héritent de `nn.Module`, et les optimiseurs mettent à jour leurs paramètres.
- La boucle d'entraînement répète passe avant, perte, passe arrière et étape de l'optimiseur.

## Tenseurs

**PyTorch** est le framework d'apprentissage profond (deep learning) le plus utilisé en recherche et dans
l'industrie. Sa structure de données centrale est le **tenseur (tensor)** : un tableau à n dimensions, très proche
d'un tableau NumPy, qui peut résider sur un GPU et suivre les gradients.

```python
import torch

a = torch.tensor([[1.0, 2.0], [3.0, 4.0]])
b = torch.randn(2, 3)            # random normal values
print(a.shape, a.dtype)          # torch.Size([2, 2]) torch.float32
print(a @ b)                     # matrix product, shape (2, 3)
print(a.mean(dim=0))             # column means: tensor([2., 3.])
```

Attributs (attributes) clés à vérifier dès que quelque chose casse :

- **shape** : la plupart des bugs sont des formes incompatibles. Lisez les formes comme (batch, features), ou
  (batch, channels, height, width) pour les images.
- **dtype** : les modèles (models) utilisent généralement `float32` ; les étiquettes de classe (class) pour la
  classification sont en `int64` (`long`).
- **device** : les tenseurs impliqués dans une même opération doivent être sur le même périphérique.

```python
device = "cuda" if torch.cuda.is_available() else "cpu"
x = torch.randn(64, 10).to(device)
```

Les tenseurs prennent en charge la **diffusion (broadcasting)** comme NumPy : un tenseur de forme (64, 10) plus un
tenseur de forme (10,) ajoute le vecteur à chaque ligne. La conversion ne coûte presque rien : `torch.from_numpy(arr)`
et `tensor.numpy()` (pour un tenseur sur CPU qui n'exige pas de gradients) partagent la mémoire.

### Key takeaways

- Un tenseur PyTorch est un tableau à n dimensions qui peut résider sur un GPU et suivre les gradients.
- Quand quelque chose casse, vérifiez la **shape**, le **dtype** et le **device** de chaque tenseur.
- Les étiquettes de classification sont en `int64`, alors que les entrées et les **poids (weights)** du modèle sont généralement en `float32`.
- Les tenseurs d'une même opération doivent être sur le même périphérique, par exemple après `.to(device)`.

## Autograd

**Autograd** est le moteur de **différentiation automatique (automatic differentiation)** de PyTorch. Quand un tenseur
est créé avec `requires_grad=True`, PyTorch enregistre chaque opération qui lui est appliquée dans un **graphe de
calcul (computational graph)**. Appeler `.backward()` sur un résultat scalaire exécute la rétropropagation
(backpropagation) à travers ce graphe et range les gradients dans l'attribut `.grad` de chaque tenseur feuille.

```python
w = torch.tensor(3.0, requires_grad=True)
x = torch.tensor(2.0)
loss = (w * x - 10) ** 2        # L = (wx - 10)^2
loss.backward()
print(w.grad)                   # dL/dw = 2(wx - 10) * x = -16
```

Vous pouvez le vérifier à la main : $\frac{\partial L}{\partial w} = 2(wx - 10)\,x = 2(6 - 10)\cdot 2 = -16$.

Trois règles à retenir :

- **Les gradients s'accumulent** : chaque `.backward()` s'ajoute à `.grad`. Vous devez les remettre à zéro avant
  chaque étape d'entraînement (`optimizer.zero_grad()`).
- Placez le code qui n'a pas besoin de gradients (évaluation ou inférence (inference)) dans
  `with torch.no_grad():` pour économiser mémoire et temps.
- `.detach()` renvoie un tenseur détaché du graphe, utile pour journaliser des valeurs ou tracer des courbes.

Les poids d'un modèle sont des objets (objects) `torch.nn.Parameter`, c'est-à-dire des tenseurs avec
`requires_grad=True` par défaut. En pratique, vous n'appelez donc jamais autograd directement sur les poids : vous
calculez une **perte (loss)** et appelez `loss.backward()`, et chaque paramètre reçoit son gradient.

### Key takeaways

- Autograd enregistre dans un graphe de calcul les opérations sur les tenseurs créés avec `requires_grad=True`.
- Appeler `loss.backward()` remplit l'attribut `.grad` de chaque paramètre.
- Les gradients s'accumulent : appelez `optimizer.zero_grad()` avant chaque étape d'entraînement.
- Utilisez `with torch.no_grad():` pour l'évaluation et l'inférence afin d'économiser mémoire et temps.

## Modèles et optimiseurs

Les réseaux s'écrivent comme des sous-classes de **`nn.Module`**. Les couches sont déclarées dans `__init__` et le
calcul est écrit dans `forward` :

```python
from torch import nn

class MLP(nn.Module):
    def __init__(self, n_in: int, n_hidden: int, n_classes: int):
        super().__init__()
        self.net = nn.Sequential(
            nn.Linear(n_in, n_hidden),
            nn.ReLU(),
            nn.Linear(n_hidden, n_classes),   # raw logits, no softmax
        )

    def forward(self, x):
        return self.net(x)

model = MLP(20, 64, 3).to(device)
loss_fn = nn.CrossEntropyLoss()             # applies log-softmax internally
optimizer = torch.optim.AdamW(model.parameters(), lr=1e-3, weight_decay=1e-2)
```

Un **optimiseur (optimiser)** applique la règle de mise à jour à l'aide des gradients rangés dans chaque paramètre :

- **SGD** applique $\theta \leftarrow \theta - \eta \nabla_\theta L$, souvent avec un **momentum** pour lisser la
  direction du déplacement.
- **Adam** tient des moyennes mobiles des gradients et de leurs carrés, ce qui donne à chaque paramètre son propre
  pas adaptatif. **AdamW** corrige la façon dont la **décroissance des poids (weight decay)** est appliquée et c'est le
  choix par défaut habituel des réseaux modernes, Transformers compris.

Le taux d'apprentissage (learning rate) reste l'hyperparamètre (hyperparameter) le plus important. Un
**planificateur du taux d'apprentissage (learning rate scheduler)** (`torch.optim.lr_scheduler`) peut le diminuer
pendant l'entraînement, par exemple avec une décroissance cosinus ou après une phase d'**échauffement (warm-up)**.

Pour inspecter un modèle, `print(model)` liste ses couches, et `sum(p.numel() for p in model.parameters())` compte
ses **paramètres (parameters)**. Un contrôle rapide avant tout long entraînement consiste à provoquer volontairement le
**surapprentissage (overfitting) d'un seul petit batch** : si la perte ne descend pas près de zéro après quelques
centaines d'étapes, il y a un bug dans le modèle, la perte ou le pipeline de données, et entraîner plus longtemps ne
le corrigera pas.

### Key takeaways

- Les modèles héritent de `nn.Module` : déclarez les couches dans `__init__` et le calcul dans `forward`.
- Avec `nn.CrossEntropyLoss`, la dernière couche produit des logits bruts, car la perte applique elle-même le softmax.
- AdamW est l'optimiseur par défaut habituel ; le taux d'apprentissage est l'hyperparamètre le plus important.
- Provoquer le surapprentissage d'un seul petit batch est un contrôle rapide avant tout long entraînement.

## La boucle d'entraînement

Contrairement aux bibliothèques (libraries) de plus haut niveau, PyTorch vous fait écrire vous-même la **boucle
d'entraînement (training loop)**. Les données sont servies par mini-batchs par un **`DataLoader`** :

```python
from torch.utils.data import DataLoader, TensorDataset

train_loader = DataLoader(TensorDataset(X_train, y_train), batch_size=64, shuffle=True)
val_loader = DataLoader(TensorDataset(X_val, y_val), batch_size=256)

for epoch in range(20):
    model.train()
    for xb, yb in train_loader:
        xb, yb = xb.to(device), yb.to(device)
        logits = model(xb)               # 1. forward pass
        loss = loss_fn(logits, yb)       # 2. compute loss
        optimizer.zero_grad()            # 3. reset gradients
        loss.backward()                  # 4. backpropagation
        optimizer.step()                 # 5. update weights

    model.eval()
    correct = 0
    with torch.no_grad():
        for xb, yb in val_loader:
            preds = model(xb.to(device)).argmax(dim=1)
            correct += (preds == yb.to(device)).sum().item()
    print(epoch, loss.item(), correct / len(y_val))
```

Mémorisez les cinq étapes : **forward, loss, zero_grad, backward, step**.

`model.train()` et `model.eval()` changent le comportement de couches comme le dropout et la **normalisation par batch
(batch normalisation)** ; oublier `eval()` donne des scores de validation bruités. Suivez les métriques de validation
à chaque époque (epoch) et utilisez l'**arrêt précoce (early stopping)** : gardez les poids de la meilleure époque de
validation, enregistrés avec `torch.save(model.state_dict(), "best.pt")`, et arrêtez quand le score ne s'est pas
amélioré depuis quelques époques.

Pour réutiliser le modèle plus tard, reconstruisez la même classe, appelez
`model.load_state_dict(torch.load("best.pt"))` et passez en `model.eval()` avant de faire des prédictions. Pour
gagner en vitesse sur les GPU modernes, la **précision (precision)** mixte (mixed precision, `torch.autocast`) exécute la plupart des
opérations en flottants 16 bits et peut presque diviser par deux le temps d'entraînement.

### Auto-évaluation

1. Pourquoi la dernière couche doit-elle produire des logits bruts quand on utilise `nn.CrossEntropyLoss` ?
2. Que se passe-t-il si vous oubliez `optimizer.zero_grad()` ?
3. Pendant la validation, quel appel désactive le dropout, et lequel économise de la mémoire en désactivant le suivi
   des gradients ?
4. Comment déplacer un modèle et un batch de données sur le GPU ?

### Key takeaways

- PyTorch vous fait écrire vous-même la boucle d'entraînement, avec des données servies par un `DataLoader`.
- Étape d'entraînement : forward, loss, `zero_grad`, `backward`, `step`.
- Appelez `model.train()` pour l'entraînement et `model.eval()` pour la validation et la prédiction.
- Enregistrez le `state_dict()` de la meilleure époque de validation et arrêtez tôt quand la progression stagne.
