# Surveillance et évaluation

### Lesson summary

- Les modèles se dégradent en production, car le monde et les données changent.
- Détectez la dérive en comparant les données de production avec les données d'entraînement.
- Mesurez la qualité réelle avec des étiquettes tardives, des indicateurs indirects et les retours des utilisateurs.
- Alertez sur ce qui compte, surveillez les coûts et réinjectez les nouvelles données dans l'entraînement.

## Pourquoi les modèles se dégradent en production

Un logiciel traditionnel continue de fonctionner jusqu'à ce que quelqu'un modifie le code. Les modèles (models)
de ML sont différents : ils peuvent se dégrader alors que rien ne change dans le code, parce que **le monde
change**. Un modèle entraîné sur les données de l'an dernier repose sur des hypothèses qui cessent peu à peu
d'être vraies. Ce déclin silencieux explique pourquoi la surveillance est au cœur du métier, et non une
réflexion après coup.

Les principales causes de dégradation sont :

- **La dérive des données (data drift)** (glissement des covariables, covariate shift) : la distribution des
  entrées change. Une nouvelle campagne marketing attire des utilisateurs plus jeunes ; un capteur est
  recalibré ; une nouvelle catégorie de produits apparaît.
- **La dérive de concept (concept drift)** : la relation entre les entrées et la cible change. Les fraudeurs
  adaptent leurs tactiques, si bien que des motifs qui signalaient autrefois une fraude ne le font plus.
- **Les problèmes de qualité des données** : un pipeline en amont tombe en panne et se met à envoyer des
  valeurs nulles, de mauvaises unités ou des lignes dupliquées.
- **Le décalage entraînement-service (training-serving skew)** : les caractéristiques sont calculées
  différemment en production et pendant l'entraînement.

Une représentation utile consiste à surveiller par couches :

1. **La santé du système** : le service est-il disponible, rapide et sans erreur ?
2. **Les données** : les entrées ressemblent-elles aux données d'entraînement ?
3. **Les sorties du modèle** : les prédictions sont-elles distribuées comme prévu ?
4. **Les métriques métier et de qualité** : le modèle aide-t-il vraiment ?

Les problèmes apparaissent généralement d'abord dans les couches basses. Les y repérer vous laisse le temps
d'agir avant que les utilisateurs ou le chiffre d'affaires ne soient touchés.

### Key takeaways

- Les modèles peuvent se dégrader sans aucune modification du code, parce que **le monde change**.
- La **dérive des données** modifie la distribution des entrées ; la **dérive de concept** modifie le lien entre les entrées et la cible.
- Les problèmes de qualité des données et le **décalage entraînement-service** provoquent aussi une dégradation silencieuse.
- Surveillez par couches : santé du système, données d'entrée, sorties du modèle, puis métriques métier et de qualité.

## Détecter la dérive

La détection de dérive compare une distribution de **référence** (généralement les données d'entraînement ou
de validation) avec une **fenêtre de production** récente (par exemple les requêtes de la veille).

Pour les caractéristiques numériques, les mesures courantes sont :

- **Les statistiques descriptives** : moyenne, écart type (standard deviation), centiles, part de valeurs
  manquantes.
- **Le test de Kolmogorov-Smirnov** : un test statistique qui mesure le plus grand écart entre deux **fonctions
  de répartition (cumulative distributions)**.
- **L'indice de stabilité de la population (Population Stability Index, PSI)** : découpe les deux
  distributions en **tranches (bins)** et additionne $(c_i - r_i)\ln(c_i / r_i)$ sur les tranches, où $r_i$ et
  $c_i$ sont les parts de référence et actuelle de la tranche $i$. Règle empirique courante : en dessous de
  0,1, c'est stable ; de 0,1 à 0,25, c'est un glissement modéré ; au-dessus de 0,25, un glissement important.

Pour les caractéristiques catégorielles, comparez les fréquences des catégories et guettez les **nouvelles
catégories jamais vues**.

```python
import numpy as np

def psi(reference, current, bins=10):
    edges = np.quantile(reference, np.linspace(0, 1, bins + 1))
    edges[0], edges[-1] = -np.inf, np.inf
    ref_share = np.histogram(reference, edges)[0] / len(reference)
    cur_share = np.histogram(current, edges)[0] / len(current)
    ref_share = np.clip(ref_share, 1e-6, None)
    cur_share = np.clip(cur_share, 1e-6, None)
    return float(np.sum((cur_share - ref_share) * np.log(cur_share / ref_share)))
```

Surveillez aussi la **distribution des prédictions**. Si un modèle d'**attrition (churn)** qui signale
d'habitude 8 % des clients en signale soudain 30 %, quelque chose a changé, avant même que vous ne
connaissiez les vraies **étiquettes (label)**.

Souvenez-vous que la dérive est un signal, pas un verdict. Les variations saisonnières sont normales ; fixez
les seuils à partir des données historiques et enquêtez avant de réentraîner automatiquement.

### Key takeaways

- La détection de dérive compare une distribution de **référence** avec une **fenêtre de production** récente.
- Le **PSI** additionne $(c_i - r_i)\ln(c_i / r_i)$ sur les tranches : en dessous de 0,1, c'est stable ; au-dessus de 0,25, le glissement est important.
- Le **test de Kolmogorov-Smirnov** mesure le plus grand écart entre deux fonctions de répartition.
- Guettez les nouvelles catégories et la **distribution des prédictions**, qui peut vous alerter avant l'arrivée des étiquettes.
- La dérive est un signal, pas un verdict : fixez les seuils avec les données historiques et enquêtez avant de réentraîner.

## Mesurer la qualité en production

La dérive vous dit que les entrées ont changé ; elle ne vous dit pas si le modèle a encore raison. Pour cela,
il vous faut des **étiquettes de vérité terrain (ground truth labels)**, qui arrivent souvent tard. L'étiquette
d'attrition n'est connue qu'une fois le client parti ; un défaut de paiement sur un prêt peut prendre des mois.

Stratégies pour mesurer la qualité :

- **Évaluation différée (delayed evaluation)** : joindre les prédictions aux étiquettes quand elles arrivent
  et calculer les mêmes métriques qu'à l'entraînement (**exactitude (accuracy)**, AUC, erreur), suivies dans le temps et par
  segment.
- **Métriques indirectes (proxy metrics)** : utiliser des signaux plus rapides comme le **taux de clics
  (click-through rate)**, les corrections des utilisateurs ou le taux de réclamations.
- **Revue humaine** : échantillonner régulièrement des prédictions et les faire étiqueter par des experts.
- **Expériences en ligne** : les tests A/B mesurent l'impact métier réel d'un nouveau modèle.

Pour les **applications de LLM**, il existe rarement une seule bonne réponse, si bien que l'évaluation combine
plusieurs outils : un **jeu d'évaluation (evaluation set)** fixe de prompts représentatifs, lancé après chaque
modification, des contrôles automatiques (format, longueur, présence de citations), une notation par un **LLM
juge (LLM-as-a-judge)** selon une **grille d'évaluation (rubric)**, étalonnée sur des notes humaines, et les retours
des utilisateurs comme les pouces levés ou baissés. Surveillez aussi la sécurité : refus, sorties toxiques et
tentatives d'injection de prompt (prompt injection).

Pour rendre tout cela possible, **journalisez chaque prédiction** avec un identifiant de requête, un
horodatage, la version du modèle, les entrées (ou un résumé respectueux de la vie privée) et la sortie. Sans
ces journaux, vous ne pouvez ni déboguer, ni évaluer, ni réentraîner.

### Key takeaways

- La dérive ne prouve pas que le modèle se trompe : mesurer la qualité exige des **étiquettes de vérité terrain**, qui arrivent souvent tard.
- Combinez **évaluation différée**, **métriques indirectes**, revue humaine et expériences en ligne.
- Évaluez les applications de LLM avec un jeu d'évaluation fixe, des contrôles automatiques, un **LLM juge** et les retours des utilisateurs.
- **Journalisez chaque prédiction** avec un identifiant de requête, un horodatage, la version du modèle, les entrées et la sortie.

## Alertes, coûts et boucle de rétroaction

La surveillance n'aide que si quelqu'un agit en conséquence. Transformez les métriques clés en **tableaux de
bord (dashboards)** et en **alertes** avec des seuils et des responsables clairs :

- **Service** : latence p95, taux d'erreur, débit, saturation du CPU, du GPU et de la mémoire.
- **Données et modèle** : scores de dérive par caractéristique, taux de valeurs manquantes, distribution des
  prédictions.
- **Qualité** : exactitude ou AUC différées, métriques indirectes, retours des utilisateurs.

Évitez la **lassitude face aux alertes (alert fatigue)** : alertez sur ce qui exige une action et envoyez le reste
vers les tableaux de bord.

Le **coût** est une métrique de production comme une autre, surtout avec de gros modèles. Suivez le coût par
requête et par utilisateur, le taux d'utilisation des GPU et, pour les LLM, les **jetons (tokens) d'entrée et
de sortie**. Leviers courants pour maîtriser les coûts :

- **La mise en cache (caching)** des requêtes identiques ou similaires.
- **Le routage (routing)** des requêtes faciles vers un modèle plus petit et moins cher, et des requêtes
  difficiles vers un modèle plus grand.
- **Le regroupement** des requêtes **par lots (batching)** et un matériel ou des limites de **mise à l'échelle
  automatique (autoscaling)** dimensionnés au plus juste.
- **Des prompts plus courts** et une longueur de sortie plafonnée.

Enfin, bouclez la **boucle de rétroaction (feedback loop)**. Quand la surveillance détecte une dérive ou une
baisse de qualité, la réponse peut être de réparer un pipeline cassé, de réentraîner sur des données récentes
via le pipeline d'entraînement continu, ou de revenir à la version précédente du modèle dans le registre.
Chaque incident doit améliorer vos tests et vos alertes, pour que le même problème soit détecté plus tôt la
fois suivante.

### Auto-évaluation

1. Quelle est la différence entre la dérive des données et la dérive de concept ?
2. Pourquoi la distribution des prédictions peut-elle vous alerter avant que les étiquettes ne soient disponibles ?
3. Citez deux façons de réduire le coût d'une fonctionnalité de LLM sans trop modifier sa qualité.

### Key takeaways

- Transformez les métriques clés en tableaux de bord et en **alertes** avec des seuils et des responsables clairs.
- N'alertez que sur ce qui exige une action, pour éviter la **lassitude face aux alertes**.
- Suivez le coût par requête, le taux d'utilisation des GPU et, pour les LLM, les jetons d'entrée et de sortie.
- Réduisez les coûts avec la mise en cache, le routage vers des modèles plus petits, le regroupement par lots et des prompts plus courts.
- Bouclez la **boucle de rétroaction** : réparez les pipelines, réentraînez ou revenez en arrière, puis améliorez les tests et les alertes.
