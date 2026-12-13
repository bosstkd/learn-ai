package com.learnai.course;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.learnai.i18n.ContentLocale;
import com.learnai.i18n.LocalizedText;
import java.util.ArrayList;
import java.util.List;

/**
 * Section courte d'un cours : titre + contenu Markdown (sans le titre ni l'encadré final).
 * {@code readingMinutes} est estimé à {@value CourseMarkdown#WORDS_PER_MINUTE} mots par minute (points clés
 * compris). {@code keyTakeaways} (story #26) : les {@value CourseMarkdown#MIN_KEY_TAKEAWAYS} à
 * {@value CourseMarkdown#MAX_KEY_TAKEAWAYS} points clés qui terminent la section (Markdown en ligne), extraits du
 * bloc {@code ### Key takeaways} ; {@code null} (document ancien) = liste vide.
 * Story #128 : textes ANGLAIS (référence) + variante française facultative {@code fr} (jamais sérialisée : la
 * réponse API porte la section SERVIE, {@link #served}). Stockée par langue ({@link CourseContent.StoredSection}).
 */
public record CourseSection(int order, String title, String markdown, int wordCount, int readingMinutes,
                            List<String> keyTakeaways, @JsonIgnore Translation fr) {

    public CourseSection {
        keyTakeaways = keyTakeaways == null ? List.of() : List.copyOf(keyTakeaways);
    }

    public CourseSection(int order, String title, String markdown, int wordCount, int readingMinutes,
                         List<String> keyTakeaways) {
        this(order, title, markdown, wordCount, readingMinutes, keyTakeaways, null);
    }

    /** Section sans points clés (tests, documents antérieurs à la story #26). */
    public CourseSection(int order, String title, String markdown, int wordCount, int readingMinutes) {
        this(order, title, markdown, wordCount, readingMinutes, List.of());
    }

    /** Variante française d'une section (story #128) : titre, Markdown, points clés (même nombre que l'anglais). */
    public record Translation(String title, String markdown, List<String> keyTakeaways) {

        public Translation {
            keyTakeaways = keyTakeaways == null ? List.of() : List.copyOf(keyTakeaways);
        }
    }

    /** Même section avec la variante française {@code translation}. */
    public CourseSection withFr(Translation translation) {
        return new CourseSection(order, title, markdown, wordCount, readingMinutes, keyTakeaways, translation);
    }

    public LocalizedText titleText() {
        return LocalizedText.of(title, fr == null ? null : fr.title());
    }

    public LocalizedText markdownText() {
        return LocalizedText.of(markdown, fr == null ? null : fr.markdown());
    }

    /** Points clés par langue (variante française rattachée seulement si même nombre de points). */
    public List<LocalizedText> keyTakeawaysText() {
        List<LocalizedText> texts = new ArrayList<>();
        boolean french = fr != null && fr.keyTakeaways().size() == keyTakeaways.size();
        for (int i = 0; i < keyTakeaways.size(); i++) {
            texts.add(LocalizedText.of(keyTakeaways.get(i), french ? fr.keyTakeaways().get(i) : null));
        }
        return texts;
    }

    /** Titre servi (langue du contenu de la requête, repli noté) ; {@code courseId} = clé du champ. */
    public String servedTitle(String courseId) {
        return ContentLocale.text(key(courseId) + ".title", titleText());
    }

    /** Points clés servis. */
    public List<String> servedKeyTakeaways(String courseId) {
        return ContentLocale.texts(key(courseId) + ".keyTakeaways", keyTakeawaysText());
    }

    /** Section SERVIE (textes de la langue demandée, sinon anglais : jamais vide), sans variante. */
    public CourseSection served(String courseId) {
        return new CourseSection(order, servedTitle(courseId),
                ContentLocale.text(key(courseId) + ".markdown", markdownText()), wordCount, readingMinutes,
                servedKeyTakeaways(courseId), null);
    }

    private String key(String courseId) {
        return "course:" + courseId + ".section:" + order;
    }
}
