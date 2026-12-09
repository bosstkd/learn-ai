# Affinage

### Lesson summary

- L'affinage adapte un modèle pré-entraîné à une tâche ; essayez d'abord le prompting et le RAG.
- La qualité et la cohérence des exemples d'entraînement comptent plus que leur quantité.
- Les méthodes économes en paramètres comme LoRA entraînent de petits adaptateurs au lieu de chaque poids.
- Évaluez le modèle affiné face au modèle de base avant de le déployer.

## Ce qu'est l'affinage, et quand l'utiliser

L'**affinage (fine-tuning)** consiste à poursuivre l'entraînement d'un modèle (model) pré-entraîné sur votre propre **jeu de
données (dataset)**, plus petit, pour que ses **poids (weights)** s'adaptent à une tâche, un style ou un domaine précis. Contrairement au prompting
ou au RAG, le changement est stocké **dans le modèle lui-même**.

L'affinage est puissant mais coûteux : il faut des données, de la puissance de calcul, une évaluation et un moyen de
servir le nouveau modèle. Une bonne règle consiste à gravir cette échelle et à s'arrêter dès que la qualité suffit :

1. **Prompt engineering** : des instructions claires et quelques exemples. Bon marché et rapide à itérer.
2. **RAG** : quand le modèle manque de **connaissances** (documents privés, faits récents).
3. **Affinage** : quand le modèle a les connaissances mais pas le **comportement** dont vous avez besoin.

Bonnes raisons d'affiner :

- Un **format ou un style** constant que les prompts ne parviennent pas à imposer de façon fiable (la voix d'une marque,
  une structure de sortie stricte).
- Une **tâche étroite et répétitive** (classification, extraction) où un petit modèle affiné peut égaler un grand modèle
  généraliste pour une fraction du coût et de la latence.
- Des **prompts plus courts** : un comportement appris dans les poids n'a plus besoin de longues instructions ni de
  nombreux exemples à chaque appel.

Mauvaises raisons : apprendre au modèle des faits qui changent souvent (utilisez le RAG ; les faits appris par affinage
sont difficiles à mettre à jour et restent sujets aux hallucinations), ou corriger un problème que vous n'avez pas
d'abord essayé de résoudre avec un meilleur prompt.

### Key takeaways

- L'**affinage** poursuit l'entraînement d'un modèle pré-entraîné sur vos propres données : le changement est stocké dans ses poids.
- Gravissez l'échelle : essayez d'abord le **prompt engineering**, puis le **RAG** pour les connaissances manquantes, puis l'affinage.
- Affinez pour le **comportement** : un format ou un style constant, une tâche étroite et répétitive, ou des prompts plus courts.
- N'affinez pas pour enseigner des faits qui changent souvent : ils sont difficiles à mettre à jour, utilisez plutôt le RAG.

## Préparer les données

La qualité des données compte plus que leur quantité. Pour l'**affinage supervisé (supervised fine-tuning, SFT)**, chaque
exemple associe une entrée et la sortie idéale, généralement dans le même format de conversation que celui du modèle :

```python
example = {
    "messages": [
        {"role": "system", "content": "You answer support tickets in two sentences."},
        {"role": "user", "content": "My invoice shows the wrong address."},
        {"role": "assistant", "content": "Sorry about that! You can update the billing "
                                         "address in Settings and download a new invoice."},
    ]
}
```

Les jeux de données sont couramment stockés dans des fichiers **JSONL** (un objet (object) JSON par ligne). Recommandations :

- Commencez par quelques centaines d'exemples **variés et de grande qualité** qui ressemblent aux vraies entrées de
  production, cas limites compris. Quelques centaines d'exemples propres battent souvent des milliers d'exemples bruités.
- Faites des sorties **exactement** ce que vous voulez : le modèle imitera leurs erreurs, leur longueur et leur ton.
- Supprimez les doublons, les données personnelles et tout ce sur quoi vous n'avez pas le droit d'entraîner.
- Gardez un **jeu de test (test set) mis de côté**, jamais utilisé pour l'entraînement, afin de mesurer le vrai progrès.

Des données synthétiques produites par un modèle plus grand peuvent amorcer un jeu de données, mais relisez-en un
échantillon à la main : elles héritent des erreurs et des biais de leur générateur.

### Key takeaways

- La qualité des données compte plus que leur quantité : quelques centaines d'exemples propres battent souvent des milliers d'exemples bruités.
- Les exemples de **SFT** associent une entrée à la sortie idéale, dans le format de conversation du modèle, généralement stockés en **JSONL**.
- Le modèle imite exactement ses sorties d'entraînement, y compris leurs erreurs, leur longueur et leur ton.
- Supprimez les doublons et les données personnelles, et gardez un **jeu de test mis de côté** jamais utilisé pour l'entraînement.
- Les données synthétiques d'un modèle plus grand héritent de ses erreurs et de ses biais : relisez-en un échantillon à la main.

## Comment fonctionne l'affinage : complet ou économe en paramètres

L'entraînement utilise la même **perte d'entropie croisée (cross-entropy loss)** sur le jeton (token) suivant que le
pré-entraînement, mais elle n'est généralement calculée que sur les jetons de la réponse de l'assistant. Les principaux
hyperparamètres (hyperparameters) sont le **taux d'apprentissage (learning rate)** (bien plus petit qu'en
pré-entraînement), le nombre d'**époques (epochs)** (souvent 1 à 3) et la taille du batch.

L'**affinage complet (full fine-tuning)** met à jour chaque poids. Pour un modèle de plusieurs milliards de **paramètres (parameters)**,
cela exige beaucoup de mémoire GPU (poids, gradients et états de l'optimiseur) et produit une copie complète du modèle
par tâche.

L'**affinage économe en paramètres (parameter-efficient fine-tuning, PEFT)** gèle les poids d'origine et entraîne un petit
ensemble de nouveaux paramètres. La méthode (method) la plus répandue est **LoRA** (Low-Rank Adaptation). Pour une
matrice de poids $W \in \mathbb{R}^{d \times k}$, LoRA apprend une mise à jour de faible rang :

$$
W' = W + \Delta W = W + B A, \qquad B \in \mathbb{R}^{d \times r},\ A \in \mathbb{R}^{r \times k},\ r \ll \min(d, k)
$$

Avec $d = k = 4096$ et $r = 8$, la mise à jour compte $2 \times 4096 \times 8 \approx 65{,}000$ paramètres au lieu
d'environ 16,8 millions pour la matrice complète.

```python
d, k, r = 4096, 4096, 8
full = d * k
lora = d * r + r * k
print(f"LoRA trains {lora / full:.2%} of the matrix")  # ~0.39%
```

Avantages : beaucoup moins de mémoire, un entraînement rapide, et de minuscules fichiers d'**adaptateur (adapter)** que
l'on peut interchanger au-dessus d'un même modèle de base partagé. **QLoRA** va plus loin en chargeant le modèle de base
gelé en **précision (precision)** 4 bits.

### Key takeaways

- L'affinage utilise la **perte d'entropie croisée** sur le jeton suivant, un petit taux d'apprentissage et souvent 1 à 3 époques.
- L'**affinage complet** met à jour chaque poids et demande de la mémoire pour les poids, les gradients et les états de l'optimiseur.
- **LoRA** gèle $W$ et apprend une mise à jour de faible rang : $W' = W + BA$ avec $r \ll \min(d, k)$.
- Avec $d = k = 4096$ et $r = 8$, LoRA entraîne environ 0,39 % des paramètres de la matrice complète.
- Les adaptateurs LoRA sont de minuscules fichiers interchangeables sur un même modèle de base ; **QLoRA** charge ce modèle de base en précision 4 bits.

## Évaluer et déployer

Un modèle affiné doit prouver qu'il fait mieux que la **référence (baseline)** (le modèle de base avec un bon prompt) sur votre **jeu de
test mis de côté**. Suivez des métriques de tâche (**exactitude (accuracy)**, correspondance exacte, validité du format) et, pour la
génération ouverte, des notes données par des humains ou par un LLM juge.

Méfiez-vous des problèmes classiques :

- **Surapprentissage (overfitting)** : la **perte (loss)** d'entraînement continue de baisser tandis que la perte de validation
  remonte ; le modèle mémorise les exemples. Réduisez le nombre d'époques, ajoutez des données ou baissez le taux
  d'apprentissage.
- **Oubli catastrophique (catastrophic forgetting)** : le modèle s'améliore sur votre tâche mais se dégrade sur ses
  capacités générales ou son comportement de sécurité. Testez aussi quelques prompts généraux.
- **Fuite de données (data leakage)** : des exemples de test qui figurent aussi dans les données d'entraînement donnent
  des scores faussement optimistes.

Au-delà du SFT, les méthodes d'**ajustement par préférences (preference tuning)** (comme l'optimisation directe des
préférences, direct preference optimisation) s'entraînent sur des paires formées d'une réponse préférée et d'une
réponse rejetée, pour affiner le ton ou la sécurité.

En production, traitez un modèle affiné comme n'importe quel autre artefact : versionnez le jeu de données, la
configuration d'entraînement et les poids ou l'adaptateur obtenus ; comparez avec la version précédente avant de
basculer ; et prévoyez de réentraîner quand le modèle de base ou la tâche change.

### Auto-évaluation

1. Une entreprise veut que son assistant connaisse les produits lancés la semaine dernière. Affinage ou RAG ? Pourquoi ?
2. Pourquoi LoRA demande-t-il beaucoup moins de mémoire que l'affinage complet ?
3. Quel signe dans les courbes d'entraînement suggère un surapprentissage ?

### Key takeaways

- Un modèle affiné doit battre le **modèle de base avec un bon prompt** sur le jeu de test mis de côté.
- Le **surapprentissage** se voit quand la perte d'entraînement baisse tandis que la perte de validation remonte.
- L'**oubli catastrophique** améliore votre tâche mais dégrade les capacités générales ou le comportement de sécurité.
- Une **fuite de données** entre les données d'entraînement et de test donne des scores faussement optimistes.
- Versionnez le jeu de données, la configuration d'entraînement et les poids ou l'adaptateur, et prévoyez de réentraîner quand les choses changent.
