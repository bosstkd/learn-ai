# Mise en service des modèles

### Lesson summary

- Choisissez une mise en service en ligne, par lots ou en flux selon les besoins de latence.
- Exposez le modèle derrière une API qui valide ses entrées.
- Empaquetez le modèle et ses dépendances dans un conteneur pour des déploiements reproductibles.
- Déployez les nouvelles versions progressivement, en canari ou en mode fantôme.

## Schémas de mise en service

Un modèle (model) entraîné n'est utile que si d'autres systèmes peuvent en obtenir des prédictions. La **mise
en service des modèles (model serving)** est le travail d'ingénierie qui rend cela fiable. Il existe trois
grands schémas d'inférence (inference), et choisir le bon est la première décision de conception.

- **Inférence en ligne (temps réel)** : une application envoie une requête et attend une prédiction,
  généralement via une API HTTP. Exemples : contrôles antifraude pendant un paiement, assistants
  conversationnels, classement des résultats de recherche. La contrainte principale est la **latence**,
  souvent de quelques centaines de millisecondes ou moins.
- **Inférence par lots (batch inference)** : une tâche planifiée évalue d'un coup un grand jeu de données
  (dataset) et écrit les résultats dans une table ou un fichier. Exemples : scores d'**attrition (churn)** calculés
  chaque nuit, recommandations de produits hebdomadaires. La contrainte principale est le **débit
  (throughput)** et le coût, pas la latence.
- **Inférence en flux (streaming inference)** : les prédictions sont faites sur des événements à mesure qu'ils
  traversent une **file de messages (message queue)**, un compromis entre les deux.

Une question utile à se poser : *quelqu'un a-t-il besoin de la réponse en quelques secondes ?* Sinon, le
traitement par lots est plus simple, moins cher et plus facile à déboguer. Beaucoup d'équipes commencent par
les lots et ne passent à la mise en service en ligne que lorsque le produit l'exige.

Quel que soit le schéma, le code de mise en service doit appliquer **exactement le même prétraitement** que
l'entraînement. Un écart entre les deux, appelé **décalage entraînement-service (training-serving skew)**, est
l'une des causes les plus fréquentes de **perte (loss)** de qualité silencieuse. Empaquetez le prétraitement avec le
modèle (par exemple sous la forme d'un seul pipeline) au lieu de le réécrire dans le code de mise en service.

### Key takeaways

- Utilisez l'inférence **en ligne** pour une faible latence, **par lots** pour de gros calculs planifiés et **en flux** pour des événements.
- Si personne n'a besoin de la réponse en quelques secondes, le traitement par lots est plus simple, moins cher et plus facile à déboguer.
- Le **décalage entraînement-service** survient quand le prétraitement de la mise en service diffère de celui de l'entraînement.
- Empaquetez le prétraitement avec le modèle au lieu de le réécrire dans le code de mise en service.

## Exposer un modèle derrière une API

Pour l'inférence en ligne, l'approche classique consiste à envelopper le modèle dans un petit service web. En
Python, **FastAPI** est un choix populaire, car il valide les entrées grâce aux **annotations de type (type hints)**
et génère la documentation automatiquement.

```python
from fastapi import FastAPI
from pydantic import BaseModel
import joblib

app = FastAPI()
model = joblib.load("model.joblib")   # load once at startup, not per request

class Customer(BaseModel):
    tenure_months: int
    monthly_spend: float

@app.post("/predict")
def predict(customer: Customer):
    features = [[customer.tenure_months, customer.monthly_spend]]
    probability = model.predict_proba(features)[0][1]
    return {"churn_probability": float(probability), "model_version": "7"}

@app.get("/health")
def health():
    return {"status": "ok"}
```

Lancez-le avec `uvicorn main:app --port 8000`. Quelques habitudes de production sont visibles ici :

- **Chargez le modèle une seule fois** au démarrage du service ; le charger à chaque requête serait très lent.
- **Validez les entrées** avec un schéma, pour que les mauvaises requêtes échouent avec une erreur 422 claire
  au lieu d'un plantage.
- **Renvoyez la version du modèle** avec chaque prédiction pour rendre possibles le débogage et l'audit.
- **Exposez un point de terminaison (endpoint) de santé** pour que la plateforme puisse vérifier que le service
  est en vie.

Pour les gros modèles d'apprentissage profond (deep learning) et les LLM, des **serveurs d'inférence** dédiés
(comme Triton, TorchServe ou vLLM) ajoutent la gestion des GPU, le **regroupement dynamique (dynamic batching)**
des requêtes simultanées et des moteurs d'exécution optimisés. Le contrat de l'API reste le même : une requête
entre, une prédiction sort.

### Key takeaways

- **FastAPI** enveloppe un modèle dans un service web et valide les entrées grâce aux annotations de type.
- Chargez le modèle une seule fois au démarrage, jamais dans le gestionnaire de requête.
- Validez les entrées avec un schéma, renvoyez la **version du modèle** et exposez un **point de terminaison de santé**.
- Les serveurs d'inférence comme Triton, TorchServe ou vLLM ajoutent la gestion des GPU et le **regroupement dynamique**.

## Empaqueter avec des conteneurs

« Ça marche sur ma machine » n'est pas acceptable en production. Un **conteneur (container)** regroupe le code,
le modèle, la version de Python et chaque dépendance dans une seule image qui s'exécute de la même façon
partout. Docker est l'outil le plus courant.

```dockerfile
FROM python:3.12-slim
WORKDIR /app
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt
COPY main.py model.joblib ./
EXPOSE 8000
CMD ["uvicorn", "main:app", "--host", "0.0.0.0", "--port", "8000"]
```

```bash
docker build -t churn-api:7 .
docker run -p 8000:8000 churn-api:7
```

Quelques bonnes pratiques :

- Utilisez une **image de base allégée (slim base image)** et des versions de dépendances figées pour des images
  petites et reproductibles.
- Étiquetez les images avec la version du modèle ou de Git, jamais seulement avec `latest`.
- Copiez `requirements.txt` avant le code pour que Docker puisse **mettre en cache** la couche des dépendances.
- Exécutez le service avec un utilisateur non root et gardez les secrets hors de l'image (passez-les en
  variables d'environnement).
- Intégrez le modèle dans l'image ou téléchargez-le depuis le registre au démarrage ; la première option est
  plus simple, la seconde évite de reconstruire l'image pour chaque nouveau modèle.

Les conteneurs sont ensuite déployés sur un orchestrateur comme Kubernetes ou un service de conteneurs géré,
qui s'occupe de la **mise à l'échelle (scaling)** (plus de répliques quand le trafic augmente), des
redémarrages et des **mises à jour progressives (rolling updates)**.

### Key takeaways

- Un **conteneur** regroupe le code, le modèle, la version de Python et les dépendances dans une image reproductible.
- Utilisez une image de base allégée, des dépendances figées et des étiquettes d'image avec de vraies versions, jamais seulement `latest`.
- Copiez `requirements.txt` avant le code pour que Docker puisse mettre en cache la couche des dépendances.
- Exécutez le service avec un utilisateur non root et passez les secrets en variables d'environnement, pas dans l'image.
- Les orchestrateurs comme Kubernetes gèrent la mise à l'échelle, les redémarrages et les mises à jour progressives.

## Tâches par lots et déploiements sûrs

Une **tâche d'inférence par lots** n'est souvent qu'un script lancé selon un calendrier par un outil de
workflow (cron, Airflow, Dagster ou un planificateur cloud) :

```python
import pandas as pd
import joblib

model = joblib.load("model.joblib")
customers = pd.read_parquet("customers_2026_12_01.parquet")
features = customers[["tenure_months", "monthly_spend"]]
customers["churn_probability"] = model.predict_proba(features)[:, 1]
customers[["customer_id", "churn_probability"]].to_parquet("scores_2026_12_01.parquet")
```

Rendez les tâches par lots **idempotentes** : les lancer deux fois pour la même date doit produire la même
sortie et écraser les résultats, pas les dupliquer. Traitez les gros volumes de données par **morceaux (chunks)**
pour maîtriser la mémoire.

Pour les services en ligne, ne remplacez jamais un modèle à l'aveugle. Des **stratégies de déploiement
(rollout strategies)** plus sûres existent :

- **Déploiement fantôme (shadow deployment)** : le nouveau modèle reçoit une copie du trafic réel, mais ses
  réponses sont seulement journalisées et comparées, jamais renvoyées aux utilisateurs.
- **Déploiement canari (canary release)** : envoyez une petite part du trafic (disons 5 %) à la nouvelle
  version, surveillez les métriques, puis augmentez progressivement.
- **Test A/B (A/B testing)** : répartissez les utilisateurs entre les versions pour mesurer l'impact métier avec
  rigueur statistique.
- **Déploiement bleu-vert (blue-green deployment)** : gardez l'ancienne version en marche pour qu'un **retour
  arrière (rollback)** soit une bascule instantanée.

Enfin, mesurez ce qui compte pour la mise en service : les **centiles de latence (latency percentiles)** (p50,
p95, p99), le débit, le taux d'erreur et le coût pour mille prédictions.

### Auto-évaluation

1. Serviriez-vous des recommandations envoyées chaque nuit par email en ligne ou par lots ? Pourquoi ?
2. Qu'est-ce que le décalage entraînement-service, et comment l'éviter ?
3. Quelle est la différence entre un déploiement fantôme et un déploiement canari ?
4. Pourquoi le modèle doit-il être chargé au démarrage plutôt que dans le gestionnaire de requête ?

### Key takeaways

- Une tâche d'inférence par lots est souvent un script lancé selon un calendrier par un outil de workflow.
- Rendez les tâches par lots **idempotentes** : relancer la même date écrase les résultats au lieu de les dupliquer.
- Le **déploiement fantôme** journalise les réponses du nouveau modèle sur le trafic réel sans les renvoyer aux utilisateurs.
- Les déploiements **canari**, **A/B** et **bleu-vert** limitent les risques et accélèrent le retour arrière.
- Suivez les **centiles de latence** (p50, p95, p99), le débit, le taux d'erreur et le coût pour mille prédictions.
