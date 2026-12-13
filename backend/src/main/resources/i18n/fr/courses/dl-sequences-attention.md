# Séquences et attention

### Lesson summary

- Les réseaux récurrents lisent une séquence pas à pas, mais peinent avec les dépendances à longue distance.
- L'attention permet à chaque jeton de pondérer tous les autres grâce aux requêtes, aux clés et aux valeurs.
- Le Transformer empile des couches d'attention et des couches feed-forward avec des connexions résiduelles.
- Les Transformers l'ont emporté parce qu'ils s'entraînent en parallèle et progressent avec les données et le calcul.

## Données séquentielles et réseaux récurrents

De nombreux types de données sont des **séquences** : les mots d'une phrase, les notes d'une mélodie, les mesures
d'un capteur au fil du temps. L'ordre compte (« le chien mord l'homme » n'est pas « l'homme mord le chien ») et la
longueur varie d'un exemple à l'autre. Un simple réseau feed-forward attend une entrée de taille fixe : il gère donc
mal les séquences.

Un **réseau de neurones (neural network) récurrent (recurrent neural network, RNN)** traite une séquence un élément
à la fois en transportant un **état caché (hidden state)** $\mathbf{h}_t$, un vecteur qui résume tout ce qui a été
vu jusque-là :

$$
\mathbf{h}_t = \tanh(W_h \mathbf{h}_{t-1} + W_x \mathbf{x}_t + \mathbf{b})
$$

Les mêmes **poids (weights)** $W_h$ et $W_x$ sont réutilisés à chaque pas : un seul petit ensemble de **paramètres (parameters)** gère ainsi des
séquences de n'importe quelle longueur.

```python
import numpy as np

def rnn(xs, W_h, W_x, b):
    h = np.zeros(W_h.shape[0])
    for x in xs:                      # one step per token
        h = np.tanh(W_h @ h + W_x @ x + b)
    return h                          # final summary of the sequence
```

Les RNN ont deux faiblesses bien connues :

- **L'évanouissement (ou l'explosion) des gradients (vanishing or exploding gradients)** : l'entraînement multiplie
  de nombreuses matrices entre elles au fil du temps, si bien que le signal des premiers jetons (tokens) s'estompe.
  Des variantes comme le **LSTM** et le **GRU** ajoutent des portes qui décident quoi garder ou oublier, ce qui aide
  sans régler complètement le problème.
- **Le calcul séquentiel** : le pas $t$ a besoin du pas $t-1$, donc le travail ne peut pas être parallélisé le long
  de la séquence. Entraîner sur de longs textes avec des GPU modernes est lent.

Dans une architecture RNN à encodeur (encoder) et décodeur (decoder) (utilisée pour la traduction), toute l'entrée
est comprimée dans un seul vecteur final. Ce **goulot d'étranglement (bottleneck)** est exactement ce que l'attention
a été inventée pour supprimer.

### Key takeaways

- Un RNN lit une séquence pas à pas, en transportant un état caché qui résume le passé.
- Les RNN réutilisent les mêmes poids à chaque pas : ils gèrent donc des séquences de n'importe quelle longueur.
- Les RNN souffrent de l'évanouissement des gradients et ne peuvent pas être parallélisés le long de la séquence.
- Les RNN **encodeur-décodeur (encoder-decoder)** compriment toute l'entrée dans un seul vecteur, un goulot d'étranglement que l'attention supprime.

## Le mécanisme d'attention

Le **mécanisme d'attention (attention mechanism)** permet à un modèle (model) de regarder chaque position de
l'entrée et de décider, pour le pas courant, quelles positions sont les plus pertinentes. Au lieu d'un seul résumé
compressé, le modèle construit une **moyenne pondérée** de tous les vecteurs d'entrée, avec des poids calculés à la
volée.

La formulation moderne donne trois rôles à chaque jeton, chacun obtenu par une projection linéaire apprise :

- une **requête (query)** $\mathbf{q}$ : « qu'est-ce que je cherche ? »
- une **clé (key)** $\mathbf{k}$ : « qu'est-ce que je contiens ? »
- une **valeur (value)** $\mathbf{v}$ : « que dois-je transmettre si je suis sélectionné ? »

La pertinence du jeton $j$ pour le jeton $i$ est le produit scalaire (dot product) $\mathbf{q}_i \cdot \mathbf{k}_j$.
Un **softmax** transforme les scores en poids dont la somme vaut 1, et la sortie est la somme des valeurs pondérée
par ces poids. Empiler tous les jetons dans des matrices donne l'**attention par produit scalaire normalisé (scaled
dot-product attention)** :

$$
\text{Attention}(Q, K, V) = \text{softmax}\!\left(\frac{Q K^\top}{\sqrt{d_k}}\right) V
$$

Diviser par $\sqrt{d_k}$ (la dimension des clés) empêche les scores de devenir trop grands, ce qui saturerait le
softmax et ferait s'évanouir les gradients.

```python
def softmax(z):
    z = z - z.max(axis=-1, keepdims=True)   # numerical stability
    e = np.exp(z)
    return e / e.sum(axis=-1, keepdims=True)

def attention(Q, K, V):
    scores = Q @ K.T / np.sqrt(K.shape[-1])  # (n, n) relevance matrix
    return softmax(scores) @ V               # (n, d_v)
```

Quand les requêtes, les clés et les valeurs viennent toutes de la même séquence, on parle d'**auto-attention
(self-attention)** : chaque jeton peut directement « voir » tous les autres, quelle que soit la distance qui les
sépare. Le chemin entre deux mots éloignés fait un seul pas, au lieu de jusqu'à $n$ pas dans un RNN.

### Key takeaways

- L'attention calcule une moyenne pondérée des valeurs, pondérée par la similarité entre requête et clé.
- Attention par produit scalaire normalisé : $\text{softmax}(QK^\top / \sqrt{d_k})\,V$.
- Diviser par $\sqrt{d_k}$ empêche le softmax de saturer et les gradients de s'évanouir.
- L'auto-attention relie chaque jeton à tous les autres en un seul pas.

## L'architecture Transformer

Le **Transformer** (présenté en 2017 dans l'article « Attention Is All You Need ») abandonne complètement la
récurrence et construit un réseau à partir de blocs d'attention. Chaque bloc contient :

1. Une **auto-attention multi-têtes (multi-head self-attention)** : plusieurs opérations d'attention (« têtes »,
   heads) s'exécutent en parallèle sur des projections plus petites, si bien que chaque tête peut se spécialiser
   (syntaxe, coréférence, mots voisins…). Leurs sorties sont concaténées puis reprojetées.
2. Un **réseau feed-forward position par position (position-wise feed-forward network)** : deux couches linéaires
   avec une non-linéarité, appliquées à chaque jeton indépendamment.
3. Des **connexions résiduelles (residual connections)** ($\mathbf{x} + f(\mathbf{x})$) et une **normalisation de
   couche (layer normalisation)** autour des deux sous-couches, qui gardent l'entraînement stable quand des dizaines
   de blocs sont empilés.

Comme l'attention traite son entrée comme un ensemble, le modèle n'a aucune notion intégrée de l'ordre. Les
Transformers ajoutent donc une **information de position (positional information)** aux plongements (embeddings)
des jetons, soit des motifs sinusoïdaux fixes, soit des encodages de position appris ou **rotatifs (rotary)**.

Il existe trois familles de Transformers :

- Les modèles **à encodeur seul** (encoder-only) lisent tout le texte dans les deux sens ; ils conviennent à la
  classification et aux plongements.
- Les modèles **à décodeur seul** (decoder-only) utilisent un **masque causal (causal mask)** pour que chaque jeton
  ne prête attention qu'aux jetons précédents ; ils génèrent le texte un jeton à la fois. La plupart des **grands
  modèles de langage (large language models)** appartiennent à cette famille.
- Les modèles **encodeur-décodeur** encodent une entrée puis génèrent une sortie (traduction,
  résumé).

Le masque causal fixe simplement à $-\infty$ les scores des positions futures avant le softmax :

```python fragment
n = scores.shape[0]
mask = np.triu(np.ones((n, n)), k=1).astype(bool)  # True above the diagonal
scores[mask] = -np.inf                              # future tokens get weight 0
```

### Key takeaways

- Un bloc Transformer combine une auto-attention multi-têtes et un réseau feed-forward position par position.
- Les connexions résiduelles et la normalisation de couche gardent stables les empilements profonds de blocs.
- L'attention n'a aucune notion de l'ordre : les Transformers ajoutent donc une information de position aux plongements.
- Les Transformers à décodeur seul utilisent un masque causal et animent la plupart des grands modèles de langage.

## Pourquoi les Transformers l'ont emporté

Les Transformers ont remplacé les RNN dans la plupart des tâches de **traitement automatique du langage naturel
(natural language processing)**, puis en vision et en audio, pour des raisons pratiques :

- **Le parallélisme** : toutes les positions d'une séquence sont traitées en même temps pendant l'entraînement, ce
  qui convient parfaitement aux GPU. Entraîner sur des milliards de jetons est devenu possible.
- **Les dépendances à longue distance (long-range dependencies)** : deux jetons quelconques interagissent en un seul
  pas d'attention, donc l'information n'a pas à survivre à une longue chaîne de mises à jour récurrentes.
- **Le passage à l'échelle (scaling)** : les performances continuent de s'améliorer de façon prévisible quand on
  ajoute des paramètres, des données et du calcul. Cette observation a porté la croissance des grands modèles de
  langage.

Il y a un prix. L'auto-attention compare chaque jeton à tous les autres : son coût en temps et en mémoire croît
donc **quadratiquement** avec la longueur de séquence $n$ : $O(n^2 d)$. Doubler la longueur du contexte multiplie à
peu près par quatre le coût de l'attention. Beaucoup de travail d'ingénierie (noyaux d'attention efficaces, mise en
cache des clés et des valeurs pendant la génération, attention creuse ou à fenêtre glissante) vise à réduire ce
coût.

En tant qu'AI engineer, vous implémenterez rarement un Transformer à partir de zéro, mais comprendre ses éléments
explique de nombreux comportements pratiques : pourquoi la fenêtre de contexte (context window) est limitée,
pourquoi les longs prompts sont plus lents et plus coûteux, et pourquoi les modèles génèrent le texte jeton par
jeton.

### Auto-évaluation

1. Pourquoi divise-t-on les scores d'attention par $\sqrt{d_k}$ ?
2. Qu'empêche le masque causal, et quelle famille de modèles en a besoin ?
3. Citez deux raisons pour lesquelles les Transformers s'entraînent plus vite que les RNN sur de grands jeux de
   données.

### Key takeaways

- Les Transformers traitent toutes les positions en même temps pendant l'entraînement, ce qui convient parfaitement aux GPU.
- Deux jetons quelconques interagissent en un seul pas d'attention, ce qui aide pour les dépendances à longue distance.
- Les performances d'un Transformer s'améliorent de façon prévisible quand les paramètres, les données et le calcul augmentent.
- Le coût de l'attention croît quadratiquement avec la longueur de séquence : $O(n^2 d)$.
