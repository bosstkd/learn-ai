package com.learnai.course;

import com.learnai.glossary.DefinitionLanguage;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Story #148 : contrôle d'anglais des définitions du glossaire saisies en ligne = {@link EnglishText} (texte court,
 * exceptions de la clé {@code glossary} de {@code english-exceptions.properties}), comme pour les définitions livrées
 * ({@code GlossaryTest}).
 */
@Component
public class GlossaryDefinitionEnglish implements DefinitionLanguage {

    /** Clé des exceptions ({@code english-exceptions.properties}) commune aux définitions livrées et saisies. */
    public static final String EXCEPTIONS_KEY = "glossary";

    @Override
    public List<String> issues(String term, String definition) {
        return EnglishText.issues(EXCEPTIONS_KEY, "definition of " + term, definition, true);
    }
}
