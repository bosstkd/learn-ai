# Réseaux de neurones

### Lesson summary

- Un neurone calcule une somme pondérée plus un biais, suivie d'une fonction d'activation.
- Les activations non linéaires comme ReLU permettent aux couches empilées d'apprendre des fonctions complexes.
- L'entraînement minimise une fonction de perte par descente de gradient.
- La rétropropagation calcule efficacement chaque gradient grâce à la règle de dérivation en chaîne.

## Le perceptron

Un **réseau de neurones (neural network)** est construit à partir d'unités simples appelées **neurones**. Le plus
ancien modèle (model), le **perceptron** (Rosenblatt, 1958), prend un vecteur d'entrée $\mathbf{x}$, calcule une
somme pondérée plus un **biais (bias)**, et renvoie 1 si le résultat est positif :

$$
\hat{y} = \begin{cases} 1 & \text{if } \mathbf{w} \cdot \mathbf{x} + b > 0 \\ 0 & \text{otherwise} \end{cases}
$$

Les **poids (weights)** $\mathbf{w}$ indiquent l'importance de chaque entrée ; le biais $b$ décale la **frontière
de décision (decision boundary)**. Géométriquement, un perceptron trace une droite (un hyperplan en dimension
supérieure) et répartit les points selon le côté où ils tombent.

```python
import numpy as np

def perceptron(x: np.ndarray, w: np.ndarray, b: float) -> int:
    return int(w @ x + b > 0)

w, b = np.array([1.0, 1.0]), -1.5        # logical AND
print([perceptron(np.array(p), w, b) for p in [(0, 0), (0, 1), (1, 0), (1, 1)]])  # [0, 0, 0, 1]
```

Un perceptron seul ne résout que des problèmes **linéairement séparables (linearly separable)**. Le
contre-exemple célèbre est le **XOR** : aucune droite ne sépare $(0,1)$ et $(1,0)$ de $(0,0)$ et $(1,1)$. La
solution consiste à empiler les neurones en **couches (layers)** : un **perceptron multicouche (multi-layer
perceptron)** (MLP) possède une couche d'entrée, une ou plusieurs **couches cachées (hidden layers)** et une
couche de sortie. Chaque couche calcule

$$
\mathbf{h} = f(W\mathbf{x} + \mathbf{b})
$$

où $W$ est une matrice de poids et $f$ une **fonction d'activation (activation function)**. Avec suffisamment
d'unités cachées, un MLP peut approcher n'importe quelle fonction continue (le **théorème d'approximation
universelle (universal approximation theorem)**).

### Key takeaways

- Un perceptron renvoie 1 quand $\mathbf{w} \cdot \mathbf{x} + b > 0$, ce qui trace une droite dans l'espace des entrées.
- Un perceptron seul ne résout que des problèmes linéairement séparables : il ne peut donc pas apprendre le XOR.
- Un perceptron multicouche empile des couches qui calculent chacune $\mathbf{h} = f(W\mathbf{x} + \mathbf{b})$.
- Avec suffisamment d'unités cachées, un MLP peut approcher n'importe quelle fonction continue.

## Fonctions d'activation

Sans activation non linéaire, empiler des couches ne sert à rien : une composition d'applications linéaires
reste une seule application linéaire. C'est la fonction d'activation qui permet à un réseau de modéliser des
courbes, des interactions et des frontières de décision complexes.

Choix courants :

- La **sigmoïde (sigmoid)** $\sigma(z) = \frac{1}{1 + e^{-z}}$ comprime les valeurs dans $(0, 1)$. Utile pour une
  probabilité de sortie binaire, mais dans les couches cachées son gradient est minuscule pour les grands $|z|$,
  ce qui provoque le problème de **disparition du gradient (vanishing gradient)** dans les réseaux profonds.
- **Tanh** envoie les valeurs dans $(-1, 1)$ et est centrée sur zéro, mais sature de la même façon.
- **ReLU** $\text{ReLU}(z) = \max(0, z)$ est le choix par défaut pour les couches cachées : peu coûteuse, et son
  gradient vaut 1 pour les entrées positives, si bien que les signaux traversent bien de nombreuses couches. Des
  unités peuvent « mourir » si elles reçoivent toujours des entrées négatives ; **Leaky ReLU** (faible pente pour
  les valeurs négatives) et **GELU** (une variante lisse utilisée dans les Transformers) l'évitent.
- **Softmax** transforme un vecteur de **scores bruts (logits)** en distribution de probabilité pour une sortie
  multiclasse :

$$
\text{softmax}(\mathbf{z})_i = \frac{e^{z_i}}{\sum_j e^{z_j}}
$$

```python
def relu(z):
    return np.maximum(0, z)

def softmax(z):
    e = np.exp(z - z.max())      # subtract max for numerical stability
    return e / e.sum()

print(softmax(np.array([2.0, 1.0, 0.1])))   # [0.659 0.242 0.099]
```

Règle empirique : ReLU (ou GELU) dans les couches cachées ; sigmoïde pour une sortie binaire, softmax pour une
sortie multiclasse, et aucune activation pour une sortie de régression.

### Key takeaways

- Sans activations non linéaires, des couches empilées se réduisent à une seule application linéaire.
- La sigmoïde et tanh saturent, ce qui provoque la disparition du gradient dans les réseaux profonds.
- ReLU, $\max(0, z)$, est le choix par défaut pour les couches cachées ; Leaky ReLU et GELU évitent les unités mortes.
- Utilisez la sigmoïde pour une sortie binaire, softmax pour une sortie multiclasse et aucune activation pour une sortie de régression.

## Fonctions de perte et descente de gradient

Entraîner, c'est trouver des poids qui rapprochent les prédictions des cibles. Une **fonction de **perte (loss)** (loss
function)** mesure l'erreur sur un batch de données :

- L'**erreur quadratique moyenne (mean squared error)** pour la régression :
  $L = \frac{1}{n}\sum_i (y_i - \hat{y}_i)^2$.
- L'**entropie croisée (cross-entropy)** pour la classification : $L = -\sum_k y_k \log \hat{y}_k$, où
  $\mathbf{y}$ est la cible encodée en one-hot et $\hat{\mathbf{y}}$ la sortie du softmax. Elle punit fortement
  les mauvaises réponses données avec assurance.

La perte est une fonction de tous les poids $\theta$. La **descente de gradient (gradient descent)** déplace
plusieurs fois les poids d'un petit pas dans la direction qui fait baisser la perte le plus vite, l'opposé du
gradient :

$$
\theta \leftarrow \theta - \eta \, \nabla_\theta L
$$

Le **taux d'apprentissage (learning rate)** $\eta$ règle la taille du pas. Trop grand, l'entraînement diverge ou
oscille ; trop petit, il se traîne. En pratique, on utilise la **descente de gradient stochastique par
mini-batch (mini-batch stochastic gradient descent)** : le gradient est estimé sur un petit batch (32 à 512
exemples) plutôt que sur tout le **jeu de données (dataset)**, ce qui est bien plus rapide et ajoute un bruit utile. Un
passage complet sur les données d'entraînement s'appelle une **époque (epoch)**.

Reste à savoir comment calculer $\nabla_\theta L$ efficacement pour des millions de poids. C'est le rôle de la
rétropropagation (backpropagation).

### Key takeaways

- Utilisez l'erreur quadratique moyenne pour la régression et l'entropie croisée pour la classification.
- La descente de gradient met à jour les poids par $\theta \leftarrow \theta - \eta \, \nabla_\theta L$.
- Un taux d'apprentissage trop grand fait diverger l'entraînement ; un taux trop petit le fait se traîner.
- La descente de gradient stochastique par mini-batch estime le gradient sur de petits batchs ; une époque est un passage complet sur les données.

## Rétropropagation

La **rétropropagation** est l'algorithme qui calcule le gradient de la perte par rapport à chaque poids en un
seul balayage arrière. C'est simplement la **règle de dérivation en chaîne (chain rule)** du calcul différentiel,
appliquée systématiquement.

Entraîner un réseau alterne deux passes :

1. **Passe avant (forward pass)** : calculer la sortie de chaque couche, de l'entrée jusqu'à la perte, en
   conservant les valeurs intermédiaires.
2. **Passe arrière (backward pass)** : en partant de $\frac{\partial L}{\partial L} = 1$, propager les gradients
   couche par couche vers l'entrée.

Pour une couche $\mathbf{z} = W\mathbf{x} + \mathbf{b}$, $\mathbf{h} = f(\mathbf{z})$, si l'on connaît déjà
$\frac{\partial L}{\partial \mathbf{h}}$ grâce à la couche du dessus, alors :

$$
\frac{\partial L}{\partial \mathbf{z}} = \frac{\partial L}{\partial \mathbf{h}} \odot f'(\mathbf{z}), \qquad
\frac{\partial L}{\partial W} = \frac{\partial L}{\partial \mathbf{z}} \, \mathbf{x}^\top, \qquad
\frac{\partial L}{\partial \mathbf{x}} = W^\top \frac{\partial L}{\partial \mathbf{z}}
$$

Le dernier terme est transmis à la couche précédente, et le processus se répète. Chaque gradient est réutilisé :
toute la passe arrière ne coûte qu'un petit facteur constant de plus que la passe avant (environ le double).

```python
# One sigmoid neuron, squared error, single example
x, y = np.array([0.5, -1.0]), 1.0
w, b, lr = np.array([0.1, 0.2]), 0.0, 0.5

z = w @ x + b
y_hat = 1 / (1 + np.exp(-z))
dL_dyhat = 2 * (y_hat - y)
dL_dz = dL_dyhat * y_hat * (1 - y_hat)   # sigmoid derivative
w -= lr * dL_dz * x
b -= lr * dL_dz
```

Cela explique aussi la disparition du gradient : multiplier de nombreuses petites dérivées (derivatives)
$f'(z)$ fait tendre vers zéro les gradients des premières couches. ReLU, une initialisation soignée et les
couches de normalisation combattent ce phénomène. Vous écrirez rarement la rétropropagation à la main : des
frameworks comme PyTorch la font automatiquement : c'est la **différentiation automatique (autograd)**.

### Auto-évaluation

1. Pourquoi un réseau profond sans fonctions d'activation ne vaut-il pas mieux qu'une régression linéaire (linear
   regression) ?
2. Que se passe-t-il si le taux d'apprentissage est beaucoup trop grand ?
3. Pourquoi des couches cachées à sigmoïde rendent-elles les réseaux profonds difficiles à entraîner ?
4. Quelle activation de sortie et quelle perte utiliseriez-vous pour une classification à 10 catégories ?

### Key takeaways

- La rétropropagation est la règle de dérivation en chaîne appliquée à rebours, couche par couche, pour obtenir chaque gradient.
- L'entraînement alterne une passe avant qui conserve les valeurs intermédiaires et une passe arrière qui propage les gradients.
- La passe arrière ne coûte qu'un petit facteur constant de plus que la passe avant.
- Multiplier de nombreuses petites dérivées provoque la disparition du gradient ; ReLU, l'initialisation et la normalisation aident.
- Des frameworks comme PyTorch calculent les gradients automatiquement avec autograd.
