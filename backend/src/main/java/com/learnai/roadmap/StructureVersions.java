package com.learnai.roadmap;

/**
 * Numéro de version de la structure des roadmaps, partagé par toutes les instances du backend (stocké en base) :
 * il est incrémenté après chaque écriture de structure ; une instance qui voit un numéro différent de celui
 * qu'elle connaît vide son cache ({@link RoadmapCatalog}).
 */
public interface StructureVersions {

    /** Version actuelle (0 si elle n'a jamais été incrémentée). */
    long current();

    /** Incrémente atomiquement la version et renvoie la nouvelle valeur. */
    long bump();
}
