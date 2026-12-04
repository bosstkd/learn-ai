package com.learnai.content;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.languagetool.JLanguageTool;
import org.languagetool.Languages;
import org.languagetool.markup.AnnotatedText;
import org.languagetool.rules.RuleMatch;
import org.languagetool.rules.spelling.SpellingCheckRule;

/**
 * Relecteur automatique (LanguageTool, anglais britannique) : grammaire, style, ponctuation, typographie et
 * orthographe (dictionnaire en-GB complété par le vocabulaire technique du projet, {@link Vocabulary}).
 * <p>
 * Toutes les règles de LanguageTool sont actives, y compris les règles de style désactivées par défaut
 * (« picky »), SAUF celles de {@link #DISABLED_RULES}, désactivées pour tout le projet avec leur raison. Une
 * alerte légitime dans un seul cours se déclare dans {@code grammar-exceptions.txt} ({@link GrammarExceptions}).
 * <p>
 * LanguageTool laisse passer certains accords sujet-verbe (« The results was better ») : les règles du projet
 * {@link AgreementCheck} (identifiants {@code LEARNAI_*}) complètent ses alertes.
 */
public final class GrammarCheck {

    /** Règles désactivées pour tous les cours, et pourquoi. */
    public static final Map<String, String> DISABLED_RULES = Map.ofEntries(
            Map.entry("OXFORD_SPELLING_Z_NOT_S", "house style: British -ise spelling (normalise), kept consistent "
                    + "by EnglishText in the backend tests"),
            Map.entry("UPPERCASE_SENTENCE_START", "sentences, list items and exam options legitimately start with a "
                    + "lower-case identifier (pandas, k-means, df.mean()) or a placeholder for code or maths"));

    private static GrammarCheck instance;

    private final JLanguageTool tool;
    private final AgreementCheck agreement;

    private GrammarCheck() {
        tool = new JLanguageTool(Languages.getLanguageForShortCode("en-GB"));
        DISABLED_RULES.keySet().forEach(tool::disableRule);
        agreement = new AgreementCheck(tool);
    }

    /** Instance partagée (la création charge les dictionnaires : plusieurs secondes). */
    public static synchronized GrammarCheck get() {
        if (instance == null) {
            instance = new GrammarCheck();
        }
        return instance;
    }

    /** Alerte : règle, catégorie, texte visé, message, contexte (phrase autour), position dans le texte source. */
    public record Issue(String ruleId, String category, String covered, String message, String context,
                        boolean spelling) {

        @Override
        public String toString() {
            return ruleId + " \"" + covered + "\": " + message + " [" + context + "]";
        }
    }

    /** Alertes sur un texte annoté ({@link MarkdownProse}) ; {@code source} = texte d'origine (positions). */
    public List<Issue> check(AnnotatedText text, String source) {
        List<RuleMatch> matches;
        try {
            synchronized (tool) {
                matches = tool.check(text);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        List<Issue> issues = new ArrayList<>();
        for (RuleMatch match : matches) {
            int from = Math.max(0, Math.min(source.length(), match.getFromPos()));
            int to = Math.max(from, Math.min(source.length(), match.getToPos()));
            String context = source.substring(Math.max(0, from - 40), Math.min(source.length(), to + 40))
                    .replace('\n', ' ');
            issues.add(new Issue(match.getRule().getId(), match.getRule().getCategory().getId().toString(),
                    source.substring(from, to), match.getMessage().replaceAll("</?suggestion>", "\""), context,
                    match.getRule() instanceof SpellingCheckRule));
        }
        for (AgreementCheck.Mistake mistake : agreement.check(text.getPlainText())) {
            issues.add(new Issue(mistake.ruleId(), "GRAMMAR", mistake.covered(),
                    "Subject-verb agreement: " + AgreementCheck.RULES.get(mistake.ruleId()) + ".",
                    mistake.sentence(), false));
        }
        return issues;
    }

    /** Identifiants de toutes les règles connues (pour valider les exceptions déclarées). */
    public Set<String> ruleIds() {
        Set<String> ids = new java.util.HashSet<>();
        tool.getAllRules().forEach(r -> ids.add(r.getId()));
        ids.addAll(AgreementCheck.RULES.keySet());
        return ids;
    }
}
