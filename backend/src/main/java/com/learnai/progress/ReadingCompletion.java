package com.learnai.progress;

/**
 * Story #161 (pur) : temps de lecture ACTIF minimal pour qu'une section dont la fin a été vue soit TERMINÉE (série,
 * jours d'apprentissage). Avant, voir la fin suffisait : un défilement rapide jusqu'en bas terminait la section.
 * Minimum = nombre de mots lu à une vitesse de SURVOL ({@code skimWordsPerMinute}, défaut
 * {@link #DEFAULT_SKIM_WORDS_PER_MINUTE}, trois fois la vitesse de lecture de 200 mots/min des durées affichées),
 * borné à {@link #MIN_SECONDS}..{@link #MAX_SECONDS} : un lecteur réel l'atteint toujours, un défilement d'une
 * seconde jamais. Temps lu = secondes de lecture créditées par le serveur sur la section ({@code study_time},
 * source READING, tous jours confondus ; plafonnées au temps réel écoulé, story #157).
 */
public final class ReadingCompletion {

    /** Vitesse de survol par défaut (mots par minute). */
    public static final int DEFAULT_SKIM_WORDS_PER_MINUTE = 600;

    /** Plus petit temps exigé (section très courte). */
    public static final int MIN_SECONDS = 5;

    /** Plus grand temps exigé (section longue) : la règle ne doit jamais devenir un chronomètre. */
    public static final int MAX_SECONDS = 120;

    private ReadingCompletion() {
    }

    /** Secondes de lecture active exigées pour {@code wordCount} mots ; {@code skimWordsPerMinute <= 0} = aucune. */
    public static int requiredSeconds(int wordCount, int skimWordsPerMinute) {
        if (skimWordsPerMinute <= 0) {
            return 0;
        }
        long seconds = (Math.max(0L, wordCount) * 60 + skimWordsPerMinute - 1) / skimWordsPerMinute;
        return (int) Math.max(MIN_SECONDS, Math.min(MAX_SECONDS, seconds));
    }

    /** Secondes qui manquent encore (0 = assez lue). */
    public static int missingSeconds(int requiredSeconds, long readSeconds) {
        return (int) Math.max(0, requiredSeconds - Math.max(0, readSeconds));
    }
}
