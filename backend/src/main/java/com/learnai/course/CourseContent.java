package com.learnai.course;

import java.util.List;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Contenu pédagogique d'un cours (identifiant = slug du cours), séparé du document {@code courses}
 * pour que le calcul de la roadmap ne charge pas le Markdown. {@code durationMinutes} (temps de lecture,
 * {@link CourseMarkdown#totalMinutes}) et {@code practiceMinutes} ({@link CourseMarkdown#practiceMinutes}) sont
 * stockés pour être lus par projection sans les sections.
 */
@Document(collection = "course_contents")
public class CourseContent {

    @Id
    private String id;

    /** Story #128 : sections stockées par langue ({@link StoredSection}) ; {@link #getSections()} les rend. */
    private List<StoredSection> sections;

    /** Absent ({@code null}) dans un document écrit avant son introduction : recalculé à la lecture. */
    private Integer durationMinutes;

    /** Absent ({@code null}) dans un document écrit avant son introduction : recalculé à la lecture. */
    private Integer practiceMinutes;

    /**
     * Story #30 : Markdown SOURCE du cours (tel que rédigé, points clés compris), relu par l'éditeur de
     * l'administration ; {@code null} dans un document écrit avant la story (reconstitué par {@link #source()}).
     */
    private com.learnai.i18n.LocalizedText markdown;

    /**
     * Story #41 : résumé de la leçon ({@link CourseMarkdown#lessonSummary}, 3 à 5 points) ; {@code null} dans un
     * document écrit avant la story (liste vide à la lecture).
     */
    private List<com.learnai.i18n.LocalizedText> lessonSummary;

    /** Story #30 : contenu modifié en ligne : le chargement des fichiers ne le remplace ni ne le supprime plus. */
    private boolean editedOnline;

    /** Story #114 : empreinte ({@code FileVersions.markdown}) du fichier écrit, ou base de la modification en ligne. */
    private String fileSha256;

    /** Story #114 : version plus récente du fichier, ignorée parce que le contenu est modifié en ligne. */
    private String pendingFileSha256;

    protected CourseContent() {
    }

    /**
     * Contenu d'un cours à partir de son Markdown source (découpé et validé par {@link CourseMarkdown#split} ; résumé
     * de leçon OBLIGATOIRE, {@link CourseMarkdown#lessonSummary}, story #41).
     */
    public static CourseContent of(String id, String markdown, boolean editedOnline) {
        CourseContent content = new CourseContent(id, CourseMarkdown.split(id, markdown));
        content.lessonSummary = CourseMarkdown.lessonSummary(id, markdown).stream()
                .map(com.learnai.i18n.LocalizedText::of).toList();
        content.markdown = com.learnai.i18n.LocalizedText.of(markdown);
        content.editedOnline = editedOnline;
        return content;
    }

    /** Contenu écrit par le seeder d'après son fichier Markdown (empreinte du fichier retenue). */
    public static CourseContent fromFile(String id, String markdown) {
        CourseContent content = of(id, markdown, false);
        content.fileSha256 = com.learnai.roadmap.FileVersions.markdown(markdown);
        return content;
    }

    /** Ce contenu (nouvellement construit) reprend le suivi de fichier de {@code previous} (story #114). */
    public CourseContent keepingFileVersions(CourseContent previous) {
        if (previous != null) {
            this.fileSha256 = previous.fileSha256;
            this.pendingFileSha256 = previous.pendingFileSha256;
        }
        return this;
    }

    /**
     * Section stockée (story #128) : textes par langue ({@code {en, fr}}), structure (numéro, compte de mots, temps
     * de lecture) commune. Une ancienne section (chaînes) est lue comme {@code {en}}.
     */
    public record StoredSection(int order, com.learnai.i18n.LocalizedText title,
                                com.learnai.i18n.LocalizedText markdown, int wordCount, int readingMinutes,
                                List<com.learnai.i18n.LocalizedText> keyTakeaways) {

        public StoredSection {
            keyTakeaways = keyTakeaways == null ? List.of() : List.copyOf(keyTakeaways);
        }

        static StoredSection of(CourseSection s) {
            return new StoredSection(s.order(), s.titleText(), s.markdownText(), s.wordCount(), s.readingMinutes(),
                    s.keyTakeawaysText());
        }

        CourseSection section() {
            List<String> english = keyTakeaways.stream().map(com.learnai.i18n.LocalizedText::en).toList();
            List<String> french = keyTakeaways.stream().map(t -> t == null ? null : t.fr()).toList();
            boolean anyFrench = (title != null && title.fr() != null) || (markdown != null && markdown.fr() != null)
                    || french.stream().anyMatch(java.util.Objects::nonNull);
            return new CourseSection(order, com.learnai.i18n.LocalizedText.englishOf(title),
                    com.learnai.i18n.LocalizedText.englishOf(markdown), wordCount, readingMinutes, english,
                    anyFrench ? new CourseSection.Translation(title == null ? null : title.fr(),
                            markdown == null ? null : markdown.fr(),
                            french.stream().allMatch(java.util.Objects::nonNull) ? french : List.of()) : null);
        }
    }

    /**
     * Story #128 : rattache la variante FRANÇAISE {@code frenchMarkdown} (même format, titres de blocs
     * {@code ### Lesson summary}/{@code ### Key takeaways} inchangés) après le contrôle de cohérence
     * ({@link CourseTranslations#check}) ; modifie l'objet.
     *
     * @throws com.learnai.i18n.TranslationConsistency.TranslationMismatchException structure divergente
     */
    public CourseContent withFrench(String frenchMarkdown) {
        CourseTranslations.French fr = CourseTranslations.parse(id, getSections(), getLessonSummary(), frenchMarkdown);
        fr.report().requireConsistent();
        List<CourseSection> english = getSections();
        List<StoredSection> stored = new java.util.ArrayList<>();
        for (int i = 0; i < english.size(); i++) {
            stored.add(StoredSection.of(english.get(i).withFr(fr.sections().get(i))));
        }
        this.sections = List.copyOf(stored);
        List<String> en = getLessonSummary();
        List<com.learnai.i18n.LocalizedText> summary = new java.util.ArrayList<>();
        for (int i = 0; i < en.size(); i++) {
            summary.add(com.learnai.i18n.LocalizedText.of(en.get(i), fr.lessonSummary().get(i)));
        }
        this.lessonSummary = List.copyOf(summary);
        this.markdown = com.learnai.i18n.LocalizedText.of(source(), frenchMarkdown);
        return this;
    }

    /**
     * Story #131 : variante française SAISIE EN LIGNE : rattachée section par section si elle est cohérente avec
     * l'anglais ({@link #withFrench}) ; sinon (divergence) gardée telle quelle dans {@code markdown.fr} sans être
     * servie (sections en anglais) : le validateur de la publication cite l'identifiant fautif. {@code null}/blanc
     * = pas de variante. Modifie l'objet.
     *
     * @return {@code true} si la variante est rattachée (ou absente), {@code false} si elle diverge
     */
    public boolean attachFrench(String frenchMarkdown) {
        if (frenchMarkdown == null || frenchMarkdown.isBlank()) {
            return true;
        }
        try {
            withFrench(frenchMarkdown);
            return true;
        } catch (com.learnai.i18n.TranslationConsistency.TranslationMismatchException e) {
            this.markdown = com.learnai.i18n.LocalizedText.of(source(), frenchMarkdown);
            return false;
        }
    }

    /** Story #131 : divergences de la variante française du Markdown (vide = cohérente ou absente ; pur). */
    public List<String> frenchDivergences() {
        String fr = getMarkdownText().fr();
        if (fr == null) {
            return List.of();
        }
        return CourseTranslations.parse(id, getSections(), getLessonSummary(), fr).report().errors();
    }

    /** Markdown source par langue (story #128). */
    public com.learnai.i18n.LocalizedText getMarkdownText() {
        return markdown == null ? com.learnai.i18n.LocalizedText.of(source()) : markdown;
    }

    /** Résumé de la leçon par langue (story #128). */
    public List<com.learnai.i18n.LocalizedText> getLessonSummaryText() {
        return lessonSummary == null ? List.of() : lessonSummary;
    }

    /** Résumé de la leçon SERVI (story #128). */
    public List<String> servedLessonSummary() {
        return com.learnai.i18n.ContentLocale.texts("course:" + id + ".lessonSummary", getLessonSummaryText());
    }

    /** Sections SERVIES (story #128). */
    public List<CourseSection> servedSections() {
        return getSections().stream().map(s -> s.served(id)).toList();
    }

    /** Story #115 : ce contenu avec ce suivi de fichier ({@code FileVersions.track}) ; modifie l'objet. */
    public CourseContent withFileTracking(com.learnai.roadmap.FileVersions.Tracking tracking) {
        this.fileSha256 = tracking.fileSha256();
        this.pendingFileSha256 = tracking.pendingFileSha256();
        return this;
    }

    /** Ce contenu, avec une version de fichier en attente ({@code null} = aucune) ; modifie l'objet. */
    public CourseContent withPendingFileVersion(String pending) {
        this.pendingFileSha256 = pending;
        return this;
    }

    public String getFileSha256() {
        return fileSha256;
    }

    public String getPendingFileSha256() {
        return pendingFileSha256;
    }

    /** Markdown source ; reconstitué à partir des sections pour un document ancien. */
    public String source() {
        if (markdown != null && markdown.en() != null) {
            return markdown.en();
        }
        StringBuilder md = new StringBuilder();
        if (!getLessonSummary().isEmpty()) {
            md.append("### ").append(CourseMarkdown.LESSON_SUMMARY_HEADING).append("\n\n");
            getLessonSummary().forEach(p -> md.append("- ").append(p).append('\n'));
            md.append('\n');
        }
        for (CourseSection section : getSections()) {
            md.append("## ").append(section.title()).append("\n\n").append(section.markdown().strip()).append("\n\n");
            if (!section.keyTakeaways().isEmpty()) {
                md.append("### ").append(CourseMarkdown.KEY_TAKEAWAYS_HEADING).append("\n\n");
                section.keyTakeaways().forEach(k -> md.append("- ").append(k).append('\n'));
                md.append('\n');
            }
        }
        return md.toString();
    }

    /** Résumé de la leçon (story #41) ; vide pour un document antérieur. */
    public List<String> getLessonSummary() {
        return lessonSummary == null ? List.of()
                : lessonSummary.stream().map(com.learnai.i18n.LocalizedText::en).toList();
    }

    public boolean isEditedOnline() {
        return editedOnline;
    }

    public CourseContent(String id, List<CourseSection> sections) {
        this.id = id;
        this.sections = sections.stream().map(StoredSection::of).toList();
        this.durationMinutes = CourseMarkdown.totalMinutes(sections);
        this.practiceMinutes = CourseMarkdown.practiceMinutes(sections);
    }

    public String getId() {
        return id;
    }

    /** Sections (anglais + variante française rattachée). */
    public List<CourseSection> getSections() {
        return sections == null ? List.of() : sections.stream().map(StoredSection::section).toList();
    }

    /** Temps de lecture (minutes). */
    public int getDurationMinutes() {
        return durationMinutes != null ? durationMinutes : CourseMarkdown.totalMinutes(getSections());
    }

    /** Temps de pratique des exemples de code (minutes). */
    public int getPracticeMinutes() {
        return practiceMinutes != null ? practiceMinutes : CourseMarkdown.practiceMinutes(getSections());
    }
}
