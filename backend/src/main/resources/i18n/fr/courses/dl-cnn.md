# Réseaux convolutifs

### Lesson summary

- Les convolutions réutilisent de petits filtres sur toute l'image : elles demandent donc peu de paramètres.
- Chaque filtre glisse sur l'entrée et détecte un motif local, comme un contour.
- Le pooling réduit les cartes de caractéristiques, et les couches empilées apprennent des caractéristiques de plus en plus abstraites.
- En pratique, partez d'un réseau pré-entraîné et utilisez l'augmentation de données.

## Pourquoi des convolutions pour les images

Une image est une grille de pixels : une image couleur de 224 x 224 est un tenseur (tensor) de forme (3, 224, 224),
soit environ 150 000 nombres. La donner à une couche entièrement connectée de 1 000 unités demanderait déjà
150 millions de **poids (weights)**, et le modèle (model) ignorerait la structure spatiale : un chat dans le coin supérieur
gauche devrait être appris séparément d'un chat dans le coin inférieur droit.

Les **réseaux de neurones (neural networks) convolutifs (Convolutional Neural Networks, CNN)** exploitent deux
propriétés des images :

- **La localité (locality)** : les motifs utiles (contours, coins, textures) sont formés de pixels voisins. Chaque
  neurone n'a besoin de regarder qu'une petite zone, son **champ récepteur (receptive field)**.
- **L'équivariance par translation (translation equivariance)** : un motif signifie la même chose où qu'il
  apparaisse. Le même petit ensemble de poids, un **filtre (filter)** ou **noyau (kernel)**, peut être réutilisé à
  chaque position. C'est le **partage des poids (weight sharing)**.

Ces deux idées réduisent le nombre de **paramètres (parameters)** de plusieurs ordres de grandeur et donnent au modèle un a priori
fort et pertinent pour les données visuelles. À mesure que les couches s'empilent, le champ récepteur grandit : les
premières couches détectent des contours, les couches intermédiaires les combinent en textures et en parties (yeux,
roues), et les couches profondes réagissent à des objets (objects) entiers. Cette **hiérarchie de caractéristiques
(hierarchy of features)** est apprise automatiquement à partir des données, au lieu d'être conçue à la main.

Les CNN servent aussi au-delà des images : convolutions 1D pour l'audio et les séries temporelles, convolutions 3D
pour la vidéo et l'imagerie médicale.

### Key takeaways

- Les CNN exploitent la localité : chaque neurone ne regarde qu'une petite zone, son champ récepteur.
- Le partage des poids réutilise le même petit noyau à chaque position de l'image.
- Des couches entièrement connectées sur des images brutes demandent énormément de poids et ignorent la structure spatiale.
- Les caractéristiques sont hiérarchiques : contours, puis textures et parties, puis objets entiers.

## L'opération de convolution

Une **couche de convolution (convolution layer)** fait glisser un petit noyau (par exemple 3 x 3) sur l'entrée. À
chaque position, elle calcule le produit scalaire (dot product) entre le noyau et la zone située dessous, ce qui
donne une valeur de la **carte de caractéristiques (feature map)** de sortie :

$$
y_{i,j} = \sum_{m}\sum_{n} x_{i+m,\, j+n} \, k_{m,n} + b
$$

Avec plusieurs canaux d'entrée (RVB), le noyau a la même profondeur que l'entrée et somme sur tous les canaux. Une
couche apprend de nombreux noyaux en parallèle ; chacun produit un canal de sortie.

Trois hyperparamètres (hyperparameters) contrôlent la taille de la sortie :

- **Taille du noyau (kernel size)** $k$ : généralement 3 x 3.
- **Pas (stride)** $s$ : de combien de pixels le noyau se déplace à chaque étape. Un pas de 2 divise la résolution
  par deux.
- **Remplissage (padding)** $p$ : zéros ajoutés autour du bord pour que le noyau puisse couvrir les pixels du bord.

Pour une entrée de largeur $W$, la largeur de sortie vaut :

$$
W_{out} = \left\lfloor \frac{W - k + 2p}{s} \right\rfloor + 1
$$

```python
import torch
from torch import nn

conv = nn.Conv2d(in_channels=3, out_channels=16, kernel_size=3, stride=1, padding=1)
x = torch.randn(8, 3, 32, 32)          # (batch, channels, height, width)
print(conv(x).shape)                   # torch.Size([8, 16, 32, 32])
print(sum(p.numel() for p in conv.parameters()))   # 16 * 3 * 3 * 3 + 16 = 448
```

Seulement 448 paramètres, quelle que soit la taille de l'image : c'est le partage des poids à l'œuvre. Une
activation ReLU suit normalement chaque convolution.

### Key takeaways

- Une convolution fait glisser un petit noyau sur l'entrée et calcule un produit scalaire à chaque position.
- Chaque noyau appris produit un canal de sortie et couvre tous les canaux d'entrée.
- Largeur de sortie : $\lfloor (W - k + 2p)/s \rfloor + 1$ ; un remplissage de 1 avec un noyau 3 x 3 conserve la taille.
- `nn.Conv2d(3, 16, 3)` a 448 paramètres, quelle que soit la taille de l'image, grâce au partage des poids.

## Pooling et architecture

Les couches de **pooling** sous-échantillonnent les cartes de caractéristiques, ce qui réduit le calcul et rend le
réseau plus tolérant aux petits décalages. Le **max pooling** garde la plus grande valeur de chaque fenêtre : un max
pooling 2 x 2 de pas 2 divise la hauteur et la largeur par deux tout en gardant les activations les plus fortes. Le
pooling n'a aucun paramètre apprenable. Le **global average pooling** (moyenne globale) réduit chaque canal entier à
un seul nombre, transformant une carte de caractéristiques de forme (C, H, W) en un vecteur de longueur C juste avant
le classifieur.

Un CNN classique répète un bloc **convolution, activation, pooling**, en doublant le nombre de canaux à mesure que
la résolution diminue, puis se termine par une tête de classification :

```python
class SmallCNN(nn.Module):
    def __init__(self, n_classes: int = 10):
        super().__init__()
        self.features = nn.Sequential(
            nn.Conv2d(3, 32, 3, padding=1), nn.BatchNorm2d(32), nn.ReLU(), nn.MaxPool2d(2),   # 32 -> 16
            nn.Conv2d(32, 64, 3, padding=1), nn.BatchNorm2d(64), nn.ReLU(), nn.MaxPool2d(2),  # 16 -> 8
            nn.Conv2d(64, 128, 3, padding=1), nn.ReLU(), nn.AdaptiveAvgPool2d(1),            # 8 -> 1
        )
        self.head = nn.Linear(128, n_classes)

    def forward(self, x):
        return self.head(self.features(x).flatten(1))
```

La **normalisation par batch (batch normalisation)** stabilise l'entraînement en normalisant les activations. Les
architectures marquantes montrent l'évolution de ces idées : LeNet (1998, chiffres), AlexNet (2012, la percée sur
ImageNet grâce aux GPU), VGG (empilements profonds de convolutions 3 x 3) et **ResNet** (2015), dont les **connexions
résiduelles (skip connections)** $\mathbf{y} = F(\mathbf{x}) + \mathbf{x}$ laissent les gradients traverser des
réseaux de plus de 100 couches.

### Key takeaways

- Le pooling sous-échantillonne les cartes de caractéristiques et n'a aucun paramètre apprenable.
- Un max pooling 2 x 2 de pas 2 divise la hauteur et la largeur par deux.
- Les CNN classiques répètent convolution, activation et pooling, avec plus de canaux à mesure que la résolution diminue.
- Les connexions résiduelles de ResNet $\mathbf{y} = F(\mathbf{x}) + \mathbf{x}$ laissent les gradients traverser des réseaux très profonds.

## La classification d'images en pratique

La classification d'images attribue une **étiquette (label)** à une image. Le modèle produit un logit par classe (class) et
s'entraîne avec l'**entropie croisée (cross-entropy)**, exactement comme n'importe quel autre classifieur PyTorch.
Quelques pratiques font une grande différence :

- **Normaliser les entrées** : ramenez les pixels dans $[0, 1]$, puis standardisez chaque canal avec la moyenne et
  l'écart type (standard deviation) du **jeu de données (dataset)**.
- **Augmentation de données (data augmentation)** : recadrages aléatoires, retournements horizontaux, petites
  rotations et variations de couleur créent de nouvelles variantes d'entraînement de chaque image et réduisent le
  surapprentissage (overfitting). N'appliquez l'augmentation qu'au jeu d'entraînement (training set).
- **Apprentissage par transfert (transfer learning)** : au lieu d'entraîner à partir de zéro, partez d'un réseau
  pré-entraîné sur ImageNet et remplacez sa dernière couche. Avec quelques milliers d'images, cela bat généralement
  tout modèle entraîné de zéro.

```python
from torchvision import models, transforms

train_tf = transforms.Compose([
    transforms.RandomResizedCrop(224),
    transforms.RandomHorizontalFlip(),
    transforms.ToTensor(),
    transforms.Normalize([0.485, 0.456, 0.406], [0.229, 0.224, 0.225]),
])

model = models.resnet18(weights=models.ResNet18_Weights.DEFAULT)
for param in model.parameters():
    param.requires_grad = False                    # freeze the backbone
model.fc = nn.Linear(model.fc.in_features, 5)      # new head for 5 classes
```

Entraînez d'abord la nouvelle tête, puis faites éventuellement un **affinage (fine-tuning)** de tout le réseau avec
un faible taux d'apprentissage (learning rate). Évaluez avec l'**exactitude (accuracy)** et une matrice de confusion
(confusion matrix) par classe pour repérer les classes confondues. Les Vision Transformers rivalisent désormais avec
les CNN sur les grands jeux de données, mais les CNN restent des choix par défaut efficaces et robustes.

### Auto-évaluation

1. Combien de paramètres possède `nn.Conv2d(3, 16, 3)`, et pourquoi ce nombre ne dépend-il pas de la taille de
   l'image ?
2. Quelle est la largeur de sortie d'une entrée de 32 pixels avec $k=5$, $p=0$, $s=1$ ?
3. Pourquoi les connexions résiduelles aident-elles les réseaux très profonds ?
4. Pourquoi ne faut-il pas appliquer d'augmentation de données aléatoire au jeu de test (test set) quand on mesure
   les performances ?

### Key takeaways

- Les classifieurs d'images produisent un logit par classe et s'entraînent avec l'entropie croisée.
- Normalisez les entrées avec la moyenne et l'écart type de chaque canal du jeu de données.
- N'appliquez l'augmentation de données, comme les recadrages et retournements aléatoires, qu'au jeu d'entraînement.
- Apprentissage par transfert : partez d'un réseau pré-entraîné, remplacez sa dernière couche, puis affinez éventuellement.
