package com.learnai.course;

/**
 * Ancre de lecture dans une section (story #112) : position de défilement rattachée à un BLOC du contenu rendu
 * (paragraphe, titre, liste, bloc de code… = enfant direct du contenu de la section) plutôt qu'à un pourcentage de
 * la hauteur de la section, qui varie avec la largeur d'écran et le contenu.
 * {@code block} : index du bloc en haut de la fenêtre (0 = premier) ; {@code key} : empreinte de son texte
 * (8 hexadécimaux, calculée par l'interface ; null = inconnue) qui permet de retrouver le bloc s'il a été déplacé
 * par une modification du contenu ; {@code offset} : partie du bloc déjà passée (0..100 % de SA hauteur).
 */
public record ReadingAnchor(int block, String key, int offset) {

    public ReadingAnchor {
        if (block < 0) {
            throw new IllegalArgumentException("block must be >= 0");
        }
        offset = Math.max(0, Math.min(100, offset));
    }

    /** Ancre d'une requête : null si {@code block} est absent ; décalage absent = haut du bloc. */
    public static ReadingAnchor of(Integer block, String key, Integer offset) {
        return block == null ? null : new ReadingAnchor(block, key, offset == null ? 0 : offset);
    }
}
