# Convolutional Networks

### Lesson summary

- Convolutions reuse small filters across the image, so they need few parameters.
- Each filter slides over the input and detects a local pattern such as an edge.
- Pooling shrinks feature maps, and stacked layers learn more and more abstract features.
- In practice, start from a pretrained network and use data augmentation.

## Why convolutions for images

An image is a grid of pixels: a 224 x 224 colour image is a tensor of shape (3, 224, 224), about
150,000 numbers. Feeding it to a fully connected layer with 1,000 units would already need 150 million
weights, and the model would ignore the spatial structure: a cat in the top-left corner would have to
be learned separately from a cat in the bottom-right corner.

**Convolutional Neural Networks (CNNs)** exploit two properties of images:

- **Locality**: useful patterns (edges, corners, textures) are formed by nearby pixels. Each neuron
  only needs to look at a small patch, its **receptive field**.
- **Translation equivariance**: a pattern means the same thing wherever it appears. The same small set
  of weights, a **filter** or **kernel**, can be reused at every position. This is called **weight
  sharing**.

These two ideas cut the number of parameters by orders of magnitude and give the model a strong,
sensible prior for visual data. As layers are stacked, the receptive field grows: early layers detect
edges, middle layers combine them into textures and parts (eyes, wheels), and deep layers respond to
whole objects. This **hierarchy of features** is learned automatically from data, rather than
hand-designed.

CNNs are also used beyond images: 1D convolutions for audio and time series, 3D convolutions for video
and medical scans.

### Key takeaways

- CNNs exploit locality: each neuron looks only at a small patch, its receptive field.
- Weight sharing reuses the same small kernel at every position of the image.
- Fully connected layers on raw images need huge numbers of weights and ignore spatial structure.
- Features are hierarchical: edges, then textures and parts, then whole objects.

## The convolution operation

A **convolution layer** slides a small kernel (for example 3 x 3) over the input. At each position it
computes the dot product between the kernel and the patch underneath, producing one value of the
output **feature map**:

$$
y_{i,j} = \sum_{m}\sum_{n} x_{i+m,\, j+n} \, k_{m,n} + b
$$

With several input channels (RGB), the kernel has the same depth as the input and sums over all
channels. A layer learns many kernels in parallel; each produces one output channel.

Three hyperparameters control the output size:

- **Kernel size** $k$: usually 3 x 3.
- **Stride** $s$: how many pixels the kernel moves at each step. Stride 2 halves the resolution.
- **Padding** $p$: zeros added around the border so the kernel can cover edge pixels.

For an input of width $W$, the output width is:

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

Only 448 parameters, whatever the image size: that is weight sharing at work. A ReLU activation
normally follows each convolution.

### Key takeaways

- A convolution slides a small kernel over the input and computes a dot product at each position.
- Each learned kernel produces one output channel and spans every input channel.
- Output width: $\lfloor (W - k + 2p)/s \rfloor + 1$; padding 1 with a 3 x 3 kernel keeps the size.
- `nn.Conv2d(3, 16, 3)` has 448 parameters, whatever the image size, thanks to weight sharing.

## Pooling and architecture

**Pooling** layers downsample feature maps, reducing computation and making the network more tolerant
to small shifts. **Max pooling** keeps the largest value in each window: a 2 x 2 max pool with stride 2
halves height and width while keeping the strongest activations. Pooling has no learnable parameters.
**Global average pooling** averages each whole channel into a single number, turning a feature map of
shape (C, H, W) into a vector of length C just before the classifier.

A classic CNN repeats a block of **convolution, activation, pooling**, doubling the number of channels
as the resolution shrinks, then ends with a classification head:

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

**Batch normalisation** stabilises training by normalising activations. Landmark architectures show the
evolution of these ideas: LeNet (1998, digits), AlexNet (2012, the ImageNet breakthrough on GPUs), VGG
(deep stacks of 3 x 3 convolutions) and **ResNet** (2015), whose **skip connections** $\mathbf{y} =
F(\mathbf{x}) + \mathbf{x}$ let gradients flow through networks with over 100 layers.

### Key takeaways

- Pooling downsamples feature maps and has no learnable parameters.
- A 2 x 2 max pool with stride 2 halves height and width.
- Classic CNNs repeat convolution, activation and pooling, with channels growing as resolution shrinks.
- ResNet skip connections $\mathbf{y} = F(\mathbf{x}) + \mathbf{x}$ let gradients flow through very deep networks.

## Image classification in practice

Image classification assigns one label to an image. The model outputs one logit per class and is
trained with cross-entropy, exactly like any other PyTorch classifier. A few practices make a large
difference:

- **Normalise inputs**: scale pixels to $[0, 1]$, then standardise each channel with the dataset mean
  and standard deviation.
- **Data augmentation**: random crops, horizontal flips, small rotations and colour jitter create new
  training variants of each image and reduce overfitting. Apply augmentation to the training set only.
- **Transfer learning**: instead of training from scratch, start from a network pretrained on ImageNet
  and replace its final layer. With a few thousand images this usually beats any model trained from
  zero.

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

Train the new head first, then optionally **fine-tune** the whole network with a small learning rate.
Evaluate with accuracy and a per-class confusion matrix to spot classes that get mixed up. Vision
Transformers now compete with CNNs on large datasets, but CNNs remain efficient, robust defaults.

### Self-check

1. How many parameters does `nn.Conv2d(3, 16, 3)` have, and why does it not depend on image size?
2. What is the output width of a 32-pixel input with $k=5$, $p=0$, $s=1$?
3. Why do skip connections help very deep networks?
4. Why should random data augmentation not be applied to the test set when measuring performance?

### Key takeaways

- Image classifiers output one logit per class and are trained with cross-entropy.
- Normalise inputs with the dataset mean and standard deviation of each channel.
- Apply data augmentation such as random crops and flips to the training set only.
- Transfer learning: start from a pretrained network, replace its final layer, then optionally fine-tune.
