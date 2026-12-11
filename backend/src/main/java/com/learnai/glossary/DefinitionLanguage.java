package com.learnai.glossary;

import java.util.List;

/**
 * Story #148 : contrôle de l'ANGLAIS d'une définition saisie en ligne (même contrôle que les définitions livrées :
 * anglais britannique, pas de mot étranger ni de faute courante). Implémenté par {@code course/GlossaryDefinitionEnglish}
 * ({@code EnglishText}) : le glossaire ne dépend pas du package des cours (le cours dépend du glossaire).
 */
public interface DefinitionLanguage {

    /** Aucun contrôle (tests). */
    DefinitionLanguage NONE = (term, definition) -> List.of();

    /** Problèmes de la définition anglaise {@code definition} du terme {@code term} (vide = correcte). */
    List<String> issues(String term, String definition);
}
