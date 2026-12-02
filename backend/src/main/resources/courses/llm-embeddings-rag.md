# Embeddings and RAG

## Embeddings: meaning as vectors

An **embedding** is a dense vector of numbers that represents the meaning of a piece of content (a
word, a sentence, a paragraph, an image). An **embedding model** is trained so that texts with similar
meaning get vectors that point in similar directions, even when they share no words:

- "How do I reset my password?"
- "I forgot my login credentials."

These two sentences have almost no words in common, yet their embeddings are close. This is what makes
**semantic search** possible, as opposed to keyword search.

Embeddings typically have a few hundred to a few thousand dimensions. Similarity is usually measured
with **cosine similarity**:

$$
\cos(\mathbf{u}, \mathbf{v}) = \frac{\mathbf{u} \cdot \mathbf{v}}{\lVert \mathbf{u} \rVert \, \lVert \mathbf{v} \rVert}
$$

If vectors are **normalised** to length 1, cosine similarity is just the dot product, which is cheap
to compute.

```python
import numpy as np

def normalise(m: np.ndarray) -> np.ndarray:
    return m / np.linalg.norm(m, axis=-1, keepdims=True)

docs = normalise(embed(["Reset your password from the settings page.",
                        "Our office opens at 9 am."]))
query = normalise(embed(["I forgot my login credentials"]))[0]
scores = docs @ query          # one similarity score per document
print(scores.argmax())         # 0 -> the password document
```

Here `embed` stands for any embedding model call. Two rules: use the **same model** for documents
and queries (vectors from different models are not comparable), and re-embed everything if you change
model.

## Vector search

To search a collection, you embed every document once and store the vectors. At query time you embed
the query and return the **k nearest neighbours** (the most similar vectors).

A **brute-force** search compares the query with every vector. It is exact and perfectly fine for a
few tens of thousands of items with NumPy. For millions of vectors it becomes too slow, so systems
use **approximate nearest neighbour (ANN)** indexes, which trade a little accuracy (**recall**) for a
large speed-up:

- **HNSW** (Hierarchical Navigable Small World) builds a multi-layer graph and walks it greedily
  towards the closest vectors. Fast and accurate, but memory-hungry.
- **IVF** (inverted file) clusters vectors and only searches the clusters closest to the query.
- **Quantisation** compresses vectors to reduce memory, at some cost in precision.

A **vector database** (or a vector extension of a classic database) stores vectors together with the
original text and **metadata** (source, date, author, access rights). Metadata **filters** let you
restrict a search, for example to documents a user is allowed to read.

Pure vector search can miss exact matches such as product codes, error messages or rare names.
**Hybrid search** combines vector similarity with classic keyword scoring (such as BM25) and merges
the two rankings. A **reranker**, a slower but more precise model that scores each (query, document)
pair, can then reorder the top candidates.

## Retrieval-augmented generation

An LLM only knows its training data, which is frozen at a cutoff date and does not include your
private documents. **Retrieval-augmented generation (RAG)** solves this by fetching relevant
information at query time and putting it in the prompt.

A RAG system has two phases.

**Indexing** (offline):

1. Load documents (web pages, PDFs, tickets...) and clean them.
2. Split them into **chunks** of a few hundred tokens, often with some overlap, so that each chunk is
   focused and fits in the prompt.
3. Embed each chunk and store vector + text + metadata.

**Querying** (online):

1. Embed the user question and retrieve the top-k chunks.
2. Build a prompt containing the instructions, the retrieved chunks and the question.
3. Let the LLM generate an answer **grounded** in these chunks, ideally with **citations**.

```python
def answer(question: str, k: int = 4) -> str:
    chunks = index.search(embed([question])[0], k=k)
    context = "\n\n".join(f"[{i + 1}] {c.text}" for i, c in enumerate(chunks))
    prompt = ("Answer using only the sources below and cite them like [1]. "
              "If they do not contain the answer, say you do not know.\n\n"
              f"Sources:\n{context}\n\nQuestion: {question}")
    return llm(prompt)
```

RAG reduces **hallucinations**, keeps answers up to date without retraining, and makes them
verifiable through citations. Updating knowledge is as simple as re-indexing a document.

## Making RAG work in practice

Most RAG failures come from **retrieval**, not from the LLM: if the right chunk is not retrieved, the
model cannot answer correctly. Points to watch:

- **Chunking**: chunks that are too small lose context; chunks that are too large dilute the signal
  and waste tokens. Splitting on document structure (headings, paragraphs) usually beats fixed
  character counts. Adding the document title to each chunk helps.
- **Top-k**: too few chunks may miss the answer; too many add noise and cost.
- **Query quality**: user questions are often short or ambiguous. Rewriting the query with an LLM, or
  using the conversation history to make it self-contained, improves retrieval.
- **Access control**: filter by metadata so that users never retrieve documents they are not allowed
  to see. Retrieved text is also untrusted input (prompt injection risk).

**Evaluate** the two stages separately with a set of questions and known relevant documents:

- retrieval metrics such as **recall@k** (is a relevant chunk in the top $k$?);
- answer metrics: **faithfulness** (is every claim supported by the sources?) and **relevance** (does
  it answer the question?), graded by people or by an LLM judge.

## Key takeaways

- An **embedding** maps content to a vector; similar meaning = high **cosine similarity**.
- Use the **same embedding model** for documents and queries.
- **Vector search** returns the k nearest neighbours; **ANN** indexes such as HNSW make it fast at
  scale.
- **Hybrid search** and **reranking** improve on pure vector search.
- **RAG** = retrieve relevant chunks, put them in the prompt, generate a grounded answer with
  citations.
- Most RAG problems are **retrieval** problems: tune chunking, top-k and queries, and measure
  recall@k and faithfulness.

Self-check questions:

1. Why can semantic search find a document that shares no words with the query?
2. What is the trade-off made by approximate nearest neighbour indexes?
3. Your RAG assistant gives a wrong answer: what would you check first?
