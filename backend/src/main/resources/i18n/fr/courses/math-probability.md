# Probabilités

### Lesson summary

- Les probabilités d'événements suivent des règles simples pour les compléments, les unions et les conditions.
- Une variable aléatoire a une loi, une espérance et une variance.
- Les lois de Bernoulli, binomiale, uniforme et normale modélisent la plupart des situations courantes.
- Le théorème de Bayes met à jour une croyance a priori avec des observations pour donner une croyance a posteriori.

## Événements et règles de base

L'apprentissage automatique (machine learning) consiste à faire des prédictions dans l'**incertitude**. Les
probabilités sont le langage qui sert à décrire cette incertitude : un **classifieur (classifier)** qui répond
« spam avec une probabilité de 0,92 » parle le langage des probabilités.

Une **expérience** (lancer un dé, observer un client) produit une **issue** (outcome). Un **événement** est un
ensemble d'issues, par exemple « le dé affiche un nombre pair ». La probabilité $P(A)$ d'un événement $A$ est un
nombre compris entre 0 et 1, et les probabilités de toutes les issues possibles ont pour somme 1.

Quelques règles suffisent pour la plupart des raisonnements :

- **Complément** : $P(\text{not } A) = 1 - P(A)$.
- **Union** : $P(A \cup B) = P(A) + P(B) - P(A \cap B)$.
- **Probabilité conditionnelle (conditional probability)** : la probabilité de $A$ sachant que $B$ s'est produit,

$$
P(A \mid B) = \frac{P(A \cap B)}{P(B)}
$$

- **Règle du produit** : $P(A \cap B) = P(A \mid B) \, P(B)$.
- **Indépendance** : $A$ et $B$ sont indépendants quand $P(A \cap B) = P(A) P(B)$, ce qui signifie que connaître
  $B$ ne vous apprend rien sur $A$.

Le conditionnement est au cœur de l'apprentissage automatique. Un modèle (model) supervisé estime une quantité
comme $P(y \mid \mathbf{x})$ : la probabilité d'une **étiquette (label)** sachant les **caractéristiques (features)**
d'entrée.

Vous pouvez développer votre intuition par simulation. Estimer une probabilité en comptant la fréquence d'un
événement sur de nombreux tirages aléatoires s'appelle une estimation de **Monte-Carlo** (Monte Carlo estimate) :

```python
import numpy as np

rng = np.random.default_rng(0)
rolls = rng.integers(1, 7, size=100_000)
print((rolls % 2 == 0).mean())  # close to 0.5
```

### Key takeaways

- Les probabilités sont comprises entre 0 et 1, et les probabilités de toutes les issues possibles ont pour somme 1.
- La probabilité conditionnelle $P(A \mid B) = \frac{P(A \cap B)}{P(B)}$ restreint l'attention aux cas où $B$ s'est produit.
- $A$ et $B$ sont indépendants quand $P(A \cap B) = P(A) P(B)$.
- Un modèle supervisé estime $P(y \mid \mathbf{x})$, la probabilité d'une étiquette sachant les caractéristiques d'entrée.
- Une estimation de Monte-Carlo approche une probabilité en comptant les issues sur de nombreux tirages aléatoires.

## Variables aléatoires et espérance

Une **variable aléatoire (random variable)** est une quantité dont la valeur dépend du hasard, par exemple le
nombre de clics sur une publicité demain. Elle peut être :

- **Discrète** : elle prend des valeurs dénombrables (0, 1, 2, ...). Elle est décrite par une **fonction de
  masse** (probability mass function, PMF), $P(X = x)$.
- **Continue** : elle prend ses valeurs dans un intervalle (une taille, un prix). Elle est décrite par une
  **densité de probabilité** (probability density function, PDF) $p(x)$. Les probabilités sont des aires sous la
  courbe : $P(a \le X \le b) = \int_a^b p(x)\,dx$. Une valeur de densité peut elle-même dépasser 1.

L'**espérance** (expected value), ou moyenne, est la moyenne à long terme de la variable :

$$
\mathbb{E}[X] = \sum_x x \, P(X = x) \qquad \text{or} \qquad \mathbb{E}[X] = \int x \, p(x)\,dx
$$

L'espérance est **linéaire** : $\mathbb{E}[aX + bY] = a\mathbb{E}[X] + b\mathbb{E}[Y]$, même quand $X$ et $Y$
sont dépendantes. Cette propriété simplifie de nombreux calculs.

La **variance** mesure la dispersion autour de la moyenne, et l'**écart type (standard deviation)** est sa racine
carrée, exprimée dans la même unité que $X$ :

$$
\mathrm{Var}(X) = \mathbb{E}\left[(X - \mathbb{E}[X])^2\right], \qquad \sigma = \sqrt{\mathrm{Var}(X)}
$$

En apprentissage automatique, la **perte (loss)** d'entraînement est elle-même une espérance : la perte moyenne sur
la loi des données, que l'on approche par la moyenne sur nos exemples d'entraînement.

### Key takeaways

- Une variable aléatoire est décrite par une PMF (discrète) ou une PDF (continue).
- Pour une variable continue, les probabilités sont des aires sous la courbe de densité.
- L'espérance est une moyenne à long terme, et elle est linéaire : $\mathbb{E}[aX + bY] = a\mathbb{E}[X] + b\mathbb{E}[Y]$.
- La variance mesure la dispersion autour de la moyenne ; l'écart type est sa racine carrée.
- La perte d'entraînement est une espérance, approchée par la moyenne sur les exemples d'entraînement.

## Lois usuelles

Une **loi de probabilité** (distribution) décrit comment la probabilité se répartit sur les valeurs d'une
variable aléatoire. Un petit nombre de lois reviennent sans cesse :

- **Bernoulli** : une seule épreuve oui/non, de probabilité de succès $p$. Les étiquettes de classification
  binaire la suivent ; la régression logistique (logistic regression) prédit son paramètre $p$.
- **Binomiale** : le nombre de succès en $n$ épreuves de Bernoulli indépendantes ; moyenne $np$.
- **Catégorielle** : une issue parmi $K$ catégories. Une couche de sortie softmax produit les **paramètres (parameters)** d'une
  **loi catégorielle (categorical distribution)**.
- **Uniforme** : toutes les valeurs d'un intervalle sont également probables ; souvent utilisée pour
  l'initialisation aléatoire.
- **Poisson** : des nombres d'événements sur un intervalle fixe (requêtes par seconde), de moyenne $\lambda$.
- **Normale (gaussienne)** : la courbe en cloche, de moyenne $\mu$ et d'écart type $\sigma$ :

$$
p(x) = \frac{1}{\sigma\sqrt{2\pi}} \exp\left(-\frac{(x - \mu)^2}{2\sigma^2}\right)
$$

La loi normale (normal distribution) est omniprésente à cause du **théorème central limite (central limit
theorem)** : la moyenne de nombreuses variables aléatoires indépendantes de variance finie tend à suivre une loi
normale, quelle que soit leur loi d'origine.
Environ 68 % des valeurs se situent à moins d'un écart type de la moyenne, et environ 95 % à moins de deux.

```python
import numpy as np

rng = np.random.default_rng(42)
samples = rng.normal(loc=170, scale=10, size=10_000)
print(samples.mean(), samples.std())          # about 170 and 10
print(np.mean(np.abs(samples - 170) < 20))    # about 0.95
```

Choisir une perte revient souvent à choisir une loi : l'erreur quadratique moyenne (mean squared error)
correspond à l'hypothèse d'un bruit gaussien, et l'**entropie croisée (cross-entropy)** à des étiquettes de
Bernoulli ou catégorielles.

### Key takeaways

- Les lois de Bernoulli, catégorielle et normale correspondent directement à des pertes et des sorties courantes.
- Une couche de sortie softmax produit les paramètres d'une loi catégorielle.
- D'après le théorème central limite, la moyenne de nombreuses variables indépendantes tend à suivre une loi normale.
- Environ 68 % des valeurs d'une loi normale se situent à moins d'un écart type de la moyenne, et environ 95 % à moins de deux.
- L'erreur quadratique moyenne suppose un bruit gaussien ; l'entropie croisée convient aux étiquettes de Bernoulli ou catégorielles.

## Le théorème de Bayes

Le **théorème de Bayes** (Bayes' theorem) indique comment mettre à jour une croyance quand de nouvelles
observations arrivent. Il découle directement de la règle du produit :

$$
P(H \mid E) = \frac{P(E \mid H) \, P(H)}{P(E)}
$$

- $P(H)$ est la probabilité **a priori** (prior) : ce que vous pensiez de l'hypothèse $H$ avant de voir les
  observations.
- $P(E \mid H)$ est la **vraisemblance (likelihood)** : la probabilité des observations si $H$ est vraie.
- $P(H \mid E)$ est la probabilité **a posteriori** (posterior) : votre croyance mise à jour.
- $P(E)$ est la probabilité totale des observations, souvent calculée comme
  $P(E \mid H)P(H) + P(E \mid \text{not } H)P(\text{not } H)$.

Exemple classique : une maladie touche 1 % de la population. Un test la détecte dans 99 % des cas, mais donne
aussi un **faux positif (false positive)** chez 5 % des personnes saines. Si votre test est positif, quelle est la
probabilité que vous soyez malade ?

```python
prior = 0.01
p_pos_given_sick = 0.99
p_pos_given_healthy = 0.05

p_pos = p_pos_given_sick * prior + p_pos_given_healthy * (1 - prior)
posterior = p_pos_given_sick * prior / p_pos
print(round(posterior, 3))  # 0.167
```

Environ 17 % seulement : comme la maladie est rare, la plupart des résultats positifs sont de fausses alertes.
Ignorer la probabilité a priori s'appelle l'**oubli du taux de base** (base rate fallacy), et c'est pour la même
raison que l'**exactitude (accuracy)** est trompeuse sur des **jeux de données déséquilibrés (imbalanced datasets)**.

Le théorème de Bayes est le moteur du classifieur **Bayes naïf** (Naive Bayes), utilisé pour filtrer le spam,
qui suppose les caractéristiques indépendantes sachant la classe (class), et il fonde tout le domaine de
l'apprentissage automatique **bayésien** (Bayesian).

### Auto-évaluation

1. Si $A$ et $B$ sont indépendants avec $P(A) = 0.3$ et $P(B) = 0.5$, que vaut $P(A \cap B)$ ?
2. De quelle loi une couche de sortie softmax fournit-elle les paramètres ?
3. Dans l'exemple de la maladie, que deviendrait la probabilité a posteriori si la maladie touchait 20 % de la population ?

### Key takeaways

- Théorème de Bayes : $P(H \mid E) = \frac{P(E \mid H) \, P(H)}{P(E)}$, donc la probabilité a posteriori est proportionnelle à la vraisemblance fois la probabilité a priori.
- La probabilité a priori est la croyance avant les observations, et la probabilité a posteriori la croyance mise à jour.
- Les événements rares exigent des preuves solides : tenez toujours compte du taux de base.
- Ignorer la probabilité a priori, c'est l'oubli du taux de base, qui rend aussi l'exactitude trompeuse sur des jeux de données déséquilibrés.
- Le classifieur Bayes naïf suppose les caractéristiques indépendantes sachant la classe.
