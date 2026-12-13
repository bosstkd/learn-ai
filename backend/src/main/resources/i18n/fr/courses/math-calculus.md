# Calcul différentiel pour le ML

### Lesson summary

- Une dérivée mesure à quelle vitesse une sortie varie quand son entrée varie.
- Le gradient rassemble les dérivées partielles et pointe vers la plus forte augmentation.
- La règle de dérivation en chaîne dérive les fonctions composées : c'est ce qu'applique la rétropropagation.
- La descente de gradient avance à l'opposé du gradient, d'un pas réglé par le taux d'apprentissage, pour réduire une perte.

## Dérivées : mesurer le changement

Entraîner un modèle (model) d'apprentissage automatique (machine learning), c'est ajuster des nombres (les
**paramètres (parameters)**) pour qu'une mesure d'erreur (la **perte (loss)**) diminue. Pour savoir dans quel sens déplacer
chaque paramètre, il faut savoir comment la perte varie quand ce paramètre change un peu. C'est exactement ce
que nous indique une **dérivée (derivative)**.

Pour une fonction $f(x)$, la dérivée en un point $x$ est la pente de la tangente en ce point :

$$
f'(x) = \lim_{h \to 0} \frac{f(x + h) - f(x)}{h}
$$

Une dérivée positive signifie que $f$ augmente quand $x$ augmente ; une dérivée négative, qu'elle diminue ;
une dérivée nulle, que la fonction est localement plate, ce qui arrive en un **minimum**, en un **maximum** ou
en un **point selle (saddle point)**.

Quelques règles couvrent l'essentiel de ce que vous rencontrerez :

- **Règle de la puissance** : $\frac{d}{dx} x^n = n x^{n-1}$, donc la dérivée de $x^2$ est $2x$.
- **Multiplication par une constante** : $\frac{d}{dx} c f(x) = c f'(x)$.
- **Règle de la somme** : la dérivée d'une somme est la somme des dérivées.
- **Exponentielle et logarithme** : $\frac{d}{dx} e^x = e^x$ et $\frac{d}{dx} \ln x = \frac{1}{x}$.

Vous pouvez vérifier une dérivée numériquement avec un pas $h$ minuscule. Cette astuce, appelée **différence
finie (finite difference)**, sert aussi à tester du code de gradient écrit à la main :

```python
def f(x):
    return x ** 2 + 3 * x

def numerical_derivative(f, x, h=1e-6):
    return (f(x + h) - f(x - h)) / (2 * h)

print(numerical_derivative(f, 2.0))  # about 7.0, since f'(x) = 2x + 3
```

### Key takeaways

- Une dérivée est une pente : la vitesse à laquelle une fonction varie quand son entrée varie.
- Positive signifie croissante, négative signifie décroissante, et nulle signifie localement plate.
- Règle de la puissance : $\frac{d}{dx} x^n = n x^{n-1}$ ; de plus $\frac{d}{dx} e^x = e^x$ et $\frac{d}{dx} \ln x = \frac{1}{x}$.
- Une différence finie $\frac{f(x + h) - f(x - h)}{2h}$ vérifie numériquement une dérivée ou du code de gradient écrit à la main.

## Dérivées partielles et gradient

Les vrais modèles ont de nombreux paramètres : la perte est donc une fonction de plusieurs variables, par
exemple $L(w_1, w_2)$. Une **dérivée partielle (partial derivative)** mesure comment la fonction varie quand une
seule variable bouge et que toutes les autres restent fixes. Elle s'écrit avec un d arrondi :

$$
f(x, y) = x^2 y + 3y \quad\Rightarrow\quad
\frac{\partial f}{\partial x} = 2xy, \qquad
\frac{\partial f}{\partial y} = x^2 + 3
$$

Pour calculer $\partial f / \partial x$, il suffit de traiter $y$ comme une constante et d'appliquer les règles
habituelles.

Empiler toutes les dérivées partielles dans un vecteur donne le **gradient** :

$$
\nabla f(\mathbf{x}) = \left( \frac{\partial f}{\partial x_1}, \frac{\partial f}{\partial x_2},
\dots, \frac{\partial f}{\partial x_n} \right)
$$

Le gradient a une signification géométrique très utile : il pointe dans la direction de la **plus forte
montée** (steepest ascent), et sa longueur indique à quel point la pente est raide. Par conséquent, $-\nabla f$
pointe dans la direction de la plus forte descente. En un minimum d'une fonction lisse, le gradient est le
vecteur nul.

Pour un modèle à un million de **poids (weights)**, le gradient de la perte est un vecteur d'un million de nombres,
un par poids. Chaque nombre répond à la question : « si j'augmente très légèrement ce poids, la perte
monte-t-elle ou descend-elle, et de combien ? »

### Key takeaways

- Une dérivée partielle fait varier une seule variable et garde les autres fixes, traitées comme des constantes.
- Le gradient $\nabla f$ empile toutes les dérivées partielles dans un vecteur.
- Le gradient pointe vers la plus forte montée, donc $-\nabla f$ pointe vers la plus forte descente.
- En un minimum d'une fonction lisse, le gradient est le vecteur nul.
- Un modèle à un million de poids a un gradient d'un million de nombres, un par poids.

## La règle de dérivation en chaîne

Les réseaux de neurones (neural networks) sont construits en composant des fonctions simples : une couche
linéaire, puis une activation, puis une autre couche, puis une perte. Pour dériver une composition, on utilise
la **règle de dérivation en chaîne (chain rule)**. Si $y = f(g(x))$, alors :

$$
\frac{dy}{dx} = f'(g(x)) \cdot g'(x)
$$

Avec une variable intermédiaire $u = g(x)$, on obtient la forme facile à retenir
$\frac{dy}{dx} = \frac{dy}{du} \cdot \frac{du}{dx}$ : on multiplie les dérivées locales le long du chemin.

Exemple : $y = (3x + 1)^2$. Posez $u = 3x + 1$, de sorte que $y = u^2$. Alors $\frac{dy}{du} = 2u$ et
$\frac{du}{dx} = 3$, ce qui donne $\frac{dy}{dx} = 6(3x + 1)$.

Un cas classique en apprentissage automatique est la fonction **sigmoïde (sigmoid)**
$\sigma(z) = \frac{1}{1 + e^{-z}}$, dont la dérivée a une forme élégante :
$\sigma'(z) = \sigma(z)(1 - \sigma(z))$. Quand la sigmoïde suit une étape linéaire $z = wx + b$, la règle de
dérivation en chaîne donne $\frac{\partial \sigma}{\partial w} = \sigma(z)(1 - \sigma(z)) \cdot x$.

La **rétropropagation (backpropagation)** n'est rien d'autre que la règle de dérivation en chaîne appliquée
systématiquement de la perte jusqu'à chaque poids, en réutilisant les résultats intermédiaires pour que le
gradient complet coûte à peu près autant qu'une **passe avant (forward pass)**. Les frameworks comme PyTorch le font
automatiquement grâce à la **différentiation automatique (automatic differentiation)** :

```python
import torch

x = torch.tensor(2.0, requires_grad=True)
y = (3 * x + 1) ** 2
y.backward()
print(x.grad)  # tensor(42.) = 6 * (3 * 2 + 1)
```

### Key takeaways

- La règle de dérivation en chaîne multiplie les dérivées locales le long d'une composition : $\frac{dy}{dx} = \frac{dy}{du} \cdot \frac{du}{dx}$.
- La sigmoïde $\sigma(z) = \frac{1}{1 + e^{-z}}$ a pour dérivée $\sigma(z)(1 - \sigma(z))$.
- La rétropropagation est la règle de dérivation en chaîne appliquée systématiquement de la perte jusqu'à chaque poids.
- Les frameworks comme PyTorch calculent les gradients par différentiation automatique, par exemple `y.backward()`.

## Descente de gradient

Une fois que l'on sait calculer le gradient, on peut minimiser la perte par **descente de gradient (gradient
descent)** : on fait, encore et encore, un petit pas dans la direction opposée au gradient.

$$
\mathbf{w} \leftarrow \mathbf{w} - \eta \, \nabla L(\mathbf{w})
$$

Ici, $\eta$ est le **taux d'apprentissage (learning rate)**, un hyperparamètre (hyperparameter) qui règle la
taille du pas. Bien le choisir est une compétence pratique importante :

- Trop petit : l'entraînement est très lent et peut stagner.
- Trop grand : les pas dépassent le minimum et la perte oscille ou explose.
- Bien réglé : la perte diminue régulièrement, puis se stabilise.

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

En pratique, calculer le gradient sur tout le **jeu de données (dataset)** coûte cher : on utilise donc la **descente de
gradient stochastique** (stochastic gradient descent, SGD), où chaque pas utilise un petit **mini-batch**
d'exemples tirés au hasard. Le gradient est plus bruité mais bien moins coûteux, et le bruit peut même aider à
sortir de régions médiocres. Des **optimiseurs (optimisers)** comme **momentum** et **Adam** affinent cette règle
de base en lissant les pas et en adaptant le taux d'apprentissage à chaque paramètre.

Les **surfaces de perte (loss surfaces)** des réseaux profonds ne sont pas convexes : la descente de gradient trouve
donc un bon **minimum local (local minimum)** plutôt qu'un minimum global garanti. En pratique, ces solutions
fonctionnent très bien.

### Auto-évaluation

1. Quel est le gradient de $f(x, y) = x^2 + 2xy$ ?
2. Pourquoi se déplace-t-on dans la direction de $-\nabla L$ plutôt que de $+\nabla L$ ?
3. Quel symptôme suggère que le taux d'apprentissage est trop grand ?
4. Comment vérifieriez-vous numériquement une fonction de gradient écrite à la main ?

### Key takeaways

- La descente de gradient met à jour les paramètres avec $\mathbf{w} \leftarrow \mathbf{w} - \eta \nabla L$.
- Le taux d'apprentissage règle la taille du pas : trop petit, c'est lent ; trop grand, ça diverge.
- La descente de gradient stochastique utilise un petit mini-batch aléatoire à chaque pas : plus bruitée mais bien moins coûteuse.
- Des optimiseurs comme momentum et Adam lissent les pas et adaptent le taux d'apprentissage à chaque paramètre.
- Sur des surfaces de perte non convexes, la descente de gradient trouve un bon minimum local, pas un minimum global garanti.
