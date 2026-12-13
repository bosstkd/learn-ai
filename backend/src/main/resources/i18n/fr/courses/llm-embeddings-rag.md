# Plongements et RAG

### Lesson summary

- Les plongements transforment le texte en vecteurs qui sont proches quand les sens sont proches.
- La recherche vectorielle trouve les plongements les plus proches d'une requête.
- La génération augmentée par récupération ajoute des passages récupérés au prompt pour ancrer la réponse.
- Le découpage en fragments, la qualité de la récupération et l'évaluation décident si le RAG fonctionne en pratique.

## Plongements : le sens sous forme de vecteurs

Un **plongement (embedding)** est un vecteur dense de nombres qui représente le sens d'un contenu (un mot, une
phrase, un paragraphe, une image). Un **modèle (model) de plongement** est entraîné pour que des textes de sens
voisin obtiennent des vecteurs qui pointent dans des directions voisines, même quand ils n'ont aucun mot en
commun :

- « Comment réinitialiser mon mot de passe ? »
- « J'ai oublié mes identifiants de connexion. »

Ces deux phrases n'ont presque aucun mot en commun, et pourtant leurs plongements sont proches. C'est ce qui
rend possible la **recherche sémantique (semantic search)**, par opposition à la recherche par mots-clés.

Les plongements ont généralement de quelques centaines à quelques milliers de dimensions. La similarité se
mesure le plus souvent avec la **similarité cosinus (cosine similarity)** :

$$
\cos(\mathbf{u}, \mathbf{v}) = \frac{\mathbf{u} \cdot \mathbf{v}}{\lVert \mathbf{u} \rVert \, \lVert \mathbf{v} \rVert}
$$

Si les vecteurs sont **normalisés** à une longueur de 1, la similarité cosinus est simplement le produit
scalaire (dot product), peu coûteux à calculer.

```python fragment
import numpy as np

def normalise(m: np.ndarray) -> np.ndarray:
    return m / np.linalg.norm(m, axis=-1, keepdims=True)

docs = normalise(embed(["Reset your password from the settings page.",
                        "Our office opens at 9 am."]))
query = normalise(embed(["I forgot my login credentials"]))[0]
scores = docs @ query          # one similarity score per document
print(scores.argmax())         # 0 -> the password document
```

Ici, `embed` désigne n'importe quel appel à un modèle de plongement. Deux règles : utilisez le **même modèle**
pour les documents et les requêtes (des vecteurs issus de modèles différents ne sont pas comparables), et
recalculez tous les plongements si vous changez de modèle.

### Key takeaways

- Un plongement est un vecteur dense qui représente le sens d'un contenu.
- Des textes de sens voisin obtiennent des plongements proches, même sans aucun mot en commun.
- La similarité est généralement la similarité cosinus, égale au produit scalaire pour des vecteurs normalisés.
- Utilisez le même modèle de plongement pour les documents et les requêtes, et recalculez tout s'il change.

## Recherche vectorielle

Pour interroger une collection, vous calculez une fois le plongement de chaque document et vous stockez les
vecteurs. Au moment de la requête, vous calculez le plongement de la requête et renvoyez les **k plus proches
voisins (k nearest neighbours)**, c'est-à-dire les vecteurs les plus similaires.

Une recherche **exhaustive (brute-force)** compare la requête à chaque vecteur. Elle est exacte et convient
parfaitement à quelques dizaines de milliers d'éléments avec NumPy. Pour des millions de vecteurs, elle devient
trop lente : les systèmes utilisent alors des index de **plus proches voisins approchés (approximate nearest
neighbour, ANN)**, qui sacrifient un peu de justesse (le **rappel (recall)**, recall) en échange d'une forte
accélération :

- **HNSW** (Hierarchical Navigable Small World) construit un graphe à plusieurs niveaux et le parcourt de façon
  gloutonne vers les vecteurs les plus proches. Rapide et précis, mais gourmand en mémoire.
- **IVF** (inverted file, fichier inversé) regroupe les vecteurs en **groupes (clusters)** et ne cherche que dans
  les groupes les plus proches de la requête.
- La **quantification (quantisation)** compresse les vecteurs pour réduire la mémoire, au prix d'une certaine
  perte de **précision (precision)**.

Une **base de données vectorielle (vector database)**, ou une extension vectorielle d'une base de données
classique, stocke les vecteurs avec le texte d'origine et des **métadonnées (metadata)** : source, date, auteur,
droits d'accès. Les **filtres** sur les métadonnées permettent de restreindre une recherche, par exemple aux
documents qu'un utilisateur a le droit de lire.

Une recherche purement vectorielle peut manquer des correspondances exactes comme des codes produits, des
messages d'erreur ou des noms rares. La **recherche hybride (hybrid search)** combine la similarité vectorielle
avec un score classique par mots-clés (comme BM25) et fusionne les deux classements. Un **modèle de
reclassement (reranker)**, plus lent mais plus précis, qui note chaque paire (requête, document), peut ensuite
réordonner les meilleurs candidats.

### Key takeaways

- La recherche vectorielle calcule le plongement de la requête et renvoie les k plus proches voisins.
- Les index de plus proches voisins approchés comme HNSW sacrifient un peu de rappel pour de fortes accélérations.
- Les bases de données vectorielles stockent les vecteurs avec le texte et les métadonnées, et des filtres restreignent chaque recherche.
- La **recherche hybride** ajoute un score par mots-clés, et le **reclassement** réordonne les meilleurs candidats.

## Génération augmentée par récupération

Un LLM ne connaît que ses données d'entraînement, figées à une date limite et qui n'incluent pas vos documents
privés. La **génération augmentée par récupération (retrieval-augmented generation)**, ou **RAG**, résout ce
problème en allant chercher les informations pertinentes au moment de la requête et en les plaçant dans le
prompt.

Un système RAG comporte deux phases.

L'**indexation** (hors ligne) :

1. Charger les documents (pages web, PDF, tickets...) et les nettoyer.
2. Les découper en **fragments (chunks)** de quelques centaines de jetons (tokens), souvent avec un certain
   chevauchement, pour que chaque fragment soit ciblé et tienne dans le prompt.
3. Calculer le plongement de chaque fragment et stocker vecteur + texte + métadonnées.

L'**interrogation** (en ligne) :

1. Calculer le plongement de la question de l'utilisateur et récupérer les k meilleurs fragments.
2. Construire un prompt contenant les instructions, les fragments récupérés et la question.
3. Laisser le LLM générer une réponse **ancrée (grounded)** dans ces fragments, idéalement avec des
   **citations**.

```python
def answer(question: str, k: int = 4) -> str:
    chunks = index.search(embed([question])[0], k=k)
    context = "\n\n".join(f"[{i + 1}] {c.text}" for i, c in enumerate(chunks))
    prompt = ("Answer using only the sources below and cite them like [1]. "
              "If they do not contain the answer, say you do not know.\n\n"
              f"Sources:\n{context}\n\nQuestion: {question}")
    return llm(prompt)
```

Le RAG réduit les **hallucinations**, garde les réponses à jour sans réentraînement et les rend vérifiables
grâce aux citations. Mettre à jour les connaissances revient simplement à réindexer un document.

### Key takeaways

- Le RAG va chercher les informations pertinentes au moment de la requête et les place dans le prompt.
- Indexation : charger et nettoyer les documents, les découper en fragments, calculer leurs plongements et les stocker.
- Interrogation : récupérer les k meilleurs fragments, construire le prompt, générer une réponse ancrée avec des citations.
- Le RAG réduit les hallucinations et garde les réponses à jour sans réentraînement.

## Faire fonctionner le RAG en pratique

La plupart des échecs d'un RAG viennent de la **récupération (retrieval)**, pas du LLM : si le bon fragment
n'est pas récupéré, le modèle ne peut pas répondre correctement. Points de vigilance :

- **Découpage en fragments (chunking)** : des fragments trop petits perdent le contexte ; des fragments trop
  grands diluent le signal et gaspillent des jetons. Découper selon la structure du document (titres,
  paragraphes) fait généralement mieux qu'un nombre fixe de caractères. Ajouter le titre du document à chaque
  fragment aide.
- **Top-k** : trop peu de fragments risquent de manquer la réponse ; trop nombreux, ils ajoutent du bruit et du
  coût.
- **Qualité de la requête** : les questions des utilisateurs sont souvent courtes ou ambiguës. Réécrire la
  requête avec un LLM, ou utiliser l'historique de la conversation pour la rendre autonome, améliore la
  récupération.
- **Contrôle d'accès** : filtrez sur les métadonnées pour que les utilisateurs ne récupèrent jamais des
  documents qu'ils n'ont pas le droit de voir. Le texte récupéré est aussi une entrée non fiable (risque
  d'**injection de prompt (prompt injection)**).

**Évaluez** les deux étapes séparément avec un ensemble de questions et de documents pertinents connus :

- des métriques de récupération comme le **recall@k** (un fragment pertinent figure-t-il parmi les $k$
  premiers ?) ;
- des métriques de réponse : la **fidélité (faithfulness)** (chaque affirmation est-elle étayée par les
  sources ?) et la **pertinence (relevance)** (la réponse répond-elle à la question ?), notées par des personnes
  ou par un LLM juge.

### Auto-évaluation

1. Pourquoi la recherche sémantique peut-elle trouver un document qui n'a aucun mot en commun avec la requête ?
2. Quel compromis font les index de plus proches voisins approchés ?
3. Votre assistant RAG donne une mauvaise réponse : que vérifieriez-vous en premier ?

### Key takeaways

- La plupart des échecs d'un RAG viennent de la récupération, pas du LLM.
- Ajustez la taille des fragments, le top-k et la réécriture des requêtes pour améliorer la récupération.
- Filtrez sur les métadonnées pour que les utilisateurs ne récupèrent jamais des documents qu'ils n'ont pas le droit de voir.
- Évaluez la récupération avec le recall@k et les réponses avec la fidélité et la pertinence.
