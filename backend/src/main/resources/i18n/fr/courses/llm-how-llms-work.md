# Comment fonctionnent les LLM

### Lesson summary

- Le texte est découpé en jetons, et le modèle travaille sur des identifiants de jetons, pas sur des mots.
- Le pré-entraînement apprend au modèle à prédire le jeton suivant sur d'énormes quantités de texte.
- La fenêtre de contexte limite le nombre de jetons que le modèle peut voir à la fois.
- Les réglages d'échantillonnage comme la température déterminent la façon dont le jeton suivant est choisi.

## Découpage en jetons

Un **LLM** (large language model), c'est-à-dire un grand modèle (model) de langage, ne lit pas directement
des caractères ni des mots. Le texte est d'abord découpé en **jetons (tokens)**, de petites unités issues d'un
**vocabulaire (vocabulary)** fixe (généralement de quelques dizaines de milliers à quelques centaines de
milliers d'entrées). Chaque jeton est associé à un identifiant entier, et chaque identifiant à un vecteur de
**plongement (embedding)** appris qui entre dans le Transformer.

La plupart des LLM utilisent un **découpage en sous-mots (subword tokenisation)**, par exemple le **Byte Pair
Encoding (BPE)**. BPE part des octets isolés et fusionne de façon répétée la paire adjacente la plus fréquente
en un nouveau jeton. Les mots courants finissent par former un seul jeton, tandis que les mots rares sont
découpés en morceaux :

```python
# Illustrative output; the exact split depends on the tokenizer
tokens = ["Token", "isation", " is", " fun", "!"]
ids = [21503, 8082, 374, 2523, 0]
```

Le découpage en sous-mots n'échoue jamais sur un mot inconnu (il peut toujours se rabattre sur les octets) et
garde un vocabulaire compact. Une règle empirique utile pour l'anglais : **environ 4 caractères ou 0,75 mot par
jeton**, mais le code, les nombres et beaucoup de langues autres que l'anglais demandent plus de jetons par mot.

Les jetons comptent en pratique, car presque tout se mesure en jetons :

- La **tarification** des modèles hébergés (les jetons d'entrée et de sortie sont souvent facturés séparément).
- Les limites de la **fenêtre de contexte (context window)**.
- La **latence** : la sortie est générée un jeton à la fois.

Le découpage en jetons explique aussi certains comportements étranges. Un modèle peut avoir du mal à compter
les lettres d'un mot ou à inverser une chaîne, car il ne voit jamais les caractères individuels, seulement des
identifiants de jetons.

### Key takeaways

- Les LLM lisent des jetons, des unités de sous-mots issues d'un vocabulaire fixe, chacune associée à un plongement.
- Le Byte Pair Encoding fusionne de façon répétée la paire adjacente la plus fréquente en un nouveau jeton.
- Pour l'anglais, un jeton représente environ 4 caractères ou 0,75 mot.
- Les prix, les limites de contexte et la latence se comptent tous en jetons.

## Pré-entraînement : prédire le jeton suivant

Un LLM est un Transformer composé uniquement d'un décodeur (decoder), entraîné sur un objectif simple : la
**prédiction du jeton suivant (next-token prediction)**. Étant donné les jetons $x_1, \dots, x_{t-1}$, le modèle
produit une distribution de probabilité sur le vocabulaire pour le jeton $x_t$. L'entraînement minimise la
**perte d'entropie croisée (cross-entropy loss)** sur d'immenses corpus de textes :

$$
\mathcal{L} = -\sum_{t} \log P_\theta(x_t \mid x_1, \dots, x_{t-1})
$$

Cette étape s'appelle le **pré-entraînement (pre-training)**. Elle est **auto-supervisée (self-supervised)** :
les étiquettes sont simplement les jetons suivants du texte lui-même, donc aucune annotation humaine n'est
nécessaire et l'on peut utiliser des milliers de milliards de jetons. Pour bien prédire, le modèle doit
apprendre implicitement la grammaire, des faits, des schémas de raisonnement et des conventions de code.

Un **modèle de base (base model)** pré-entraîné est un puissant compléteur de texte, mais pas encore un
assistant utile. Deux étapes supplémentaires sont généralement appliquées :

1. L'**ajustement aux instructions (instruction tuning)** : un affinage (fine-tuning) supervisé sur des
   exemples d'instructions associées à de bonnes réponses.
2. L'**ajustement aux préférences (preference tuning)** : des techniques comme le **RLHF** (apprentissage par
   renforcement à partir de retours humains, reinforcement learning from human feedback) ou l'**optimisation
   directe des préférences (direct preference optimisation)** apprennent au modèle quelles réponses les gens
   préfèrent (utiles, honnêtes, inoffensives).

Retenez qu'un LLM a une **date limite de connaissances (knowledge cutoff)** : il ne sait que ce qui figurait
dans ses données d'entraînement. Il ne va rien chercher, sauf si vous lui donnez l'information, ce qui motive
la génération augmentée par récupération (retrieval-augmented generation), abordée dans une leçon ultérieure.

### Key takeaways

- Le pré-entraînement est une prédiction du jeton suivant sur d'immenses corpus, avec une perte d'entropie croisée.
- Le pré-entraînement est auto-supervisé : les étiquettes sont les jetons suivants du texte lui-même.
- L'ajustement aux instructions et l'ajustement aux préférences transforment un modèle de base en assistant utile.
- Un LLM a une date limite de connaissances et ne sait que ce qui figurait dans ses données d'entraînement.

## Fenêtres de contexte

La **fenêtre de contexte** est le nombre maximal de jetons que le modèle peut traiter en un appel, en comptant
à la fois votre entrée (instructions système, historique de conversation, documents) **et** la sortie générée.
Tout ce qui est hors de la fenêtre est tout simplement invisible pour le modèle : un LLM n'a aucune mémoire
entre deux appels, hormis ce que vous lui renvoyez.

Conséquences pratiques pour un AI engineer :

- **L'historique de conversation grandit** : chaque tour renvoie les messages précédents. Les longues
  conversations doivent être tronquées ou résumées.
- **Le coût et la latence augmentent avec la longueur** : le coût de l'attention croît avec le nombre de
  jetons, et vous payez chaque jeton d'entrée à chaque appel.
- **Un long contexte n'est pas un **rappel (recall)** parfait** : les modèles peuvent manquer des détails enfouis au milieu
  d'une très longue entrée. Placer les instructions clés au début ou à la fin, et n'envoyer que le contenu
  pertinent, fonctionne généralement mieux que de tout déverser.

```python
def fits(prompt_tokens: int, max_output: int, window: int) -> bool:
    return prompt_tokens + max_output <= window

print(fits(prompt_tokens=120_000, max_output=4_000, window=128_000))  # True
```

```output
True
```

Pendant la génération, le modèle réutilise les clés et les valeurs déjà calculées (le **cache KV**, KV cache)
afin que chaque nouveau jeton ne demande de calculer l'attention que pour une seule nouvelle position.

### Key takeaways

- La fenêtre de contexte contient à la fois l'entrée et la sortie générée.
- Un LLM ne se souvient de rien entre deux appels, hormis ce que vous lui renvoyez.
- Les longues conversations coûtent plus cher et sont plus lentes : tronquez ou résumez l'historique.
- Un long contexte n'est pas un rappel parfait : placez les instructions clés au début ou à la fin.

## Échantillonnage : des probabilités au texte

À chaque étape, le modèle produit des **logits** $z_i$, un score par jeton du vocabulaire. Le texte est généré
de façon **autorégressive (autoregressive)** : choisir un jeton, l'ajouter, relancer le modèle, jusqu'à
atteindre un jeton d'arrêt ou une limite de longueur. La façon dont le jeton suivant est choisi est contrôlée
par des **paramètres d'échantillonnage (sampling parameters)** :

- Le **décodage glouton (greedy decoding)** choisit toujours le jeton le plus probable. Déterministe, mais
  souvent répétitif.
- La **température (temperature)** $T$ remet les logits à l'échelle avant le softmax :

$$
P(i) = \frac{e^{z_i / T}}{\sum_j e^{z_j / T}}
$$

  $T < 1$ resserre la distribution (plus ciblée), $T > 1$ l'aplatit (plus variée, plus d'erreurs).
  $T \to 0$ équivaut au décodage glouton.
- Le **top-k** ne garde que les $k$ jetons les plus probables ; le **top-p** (échantillonnage par noyau,
  nucleus sampling) garde le plus petit ensemble de jetons dont la probabilité cumulée atteint $p$.

```python
import numpy as np

def sample(logits, temperature=0.7, rng=np.random.default_rng()):
    z = logits / temperature
    p = np.exp(z - z.max())
    p /= p.sum()
    return rng.choice(len(p), p=p)
```

Utilisez une température basse pour l'extraction, la classification ou le code ; une plus élevée pour le
brainstorming. Comme les sorties sont échantillonnées, le même prompt peut donner des réponses différentes :
concevez votre application et vos tests en tenant compte de ce non-déterminisme.

### Auto-évaluation

1. Pourquoi un modèle peut-il échouer à compter les lettres d'un mot long ?
2. Qu'arrive-t-il à la distribution de sortie quand la température tend vers 0 ?
3. Pourquoi une longue conversation devient-elle plus lente et plus coûteuse ?

### Key takeaways

- Le texte est généré de façon autorégressive, un jeton à la fois, à partir des logits de chaque étape.
- Une température inférieure à 1 resserre la distribution ; au-dessus de 1, elle l'aplatit ; vers 0, le décodage devient glouton.
- Le top-k garde les $k$ jetons les plus probables ; le top-p garde le plus petit ensemble atteignant la probabilité $p$.
- Utilisez une température basse pour l'extraction et le code, et concevez vos tests pour des sorties non déterministes.
