package com.learnai.roadmap;

import java.util.List;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

/** Étape d'une roadmap (ex. Python, Mathematics...). Identifiant = slug stable. */
@Document(collection = "steps")
@CompoundIndex(name = "ix_steps_roadmap_order", def = "{'roadmapId': 1, 'order': 1}")
public class Step {

    @Id
    private String id;

    private String roadmapId;

    /** Position de l'étape dans la roadmap (1, 2, 3...). */
    private int order;

    private com.learnai.i18n.LocalizedText title;

    private com.learnai.i18n.LocalizedText description;

    /**
     * Identifiants des étapes à valider pour débloquer celle-ci ({@code null} = étape précédente).
     * Voir {@link PrerequisiteGraph}.
     */
    private List<String> prerequisites;

    /** Story #30 : étape créée depuis l'administration (absente des fichiers de roadmap). */
    private boolean createdOnline;

    /** Story #30 : étape créée ou modifiée en ligne : le chargement des fichiers ne la remplace ni ne la supprime. */
    private boolean editedOnline;

    /** Story #114 : empreinte ({@link FileVersions#step}) de la version du fichier écrite ou modifiée en ligne. */
    private String fileSha256;

    /** Story #114 : version plus récente du fichier, ignorée parce que l'étape est gérée en ligne. */
    private String pendingFileSha256;

    /**
     * Story #153 : publication PROPRE au module ({@code null} = publié, valeur des fichiers et des documents
     * antérieurs). {@code false} = retiré par un admin : masqué des apprenants même s'il a des cours publiés.
     * Visible des apprenants = publié ET ({@link RoadmapCatalog#visibleSteps}) au moins un cours publié s'il en a.
     */
    private Boolean published;

    protected Step() {
    }

    public Step(String id, String roadmapId, int order, String title, String description) {
        this.id = id;
        this.roadmapId = roadmapId;
        this.order = order;
        this.title = com.learnai.i18n.LocalizedText.of(title);
        this.description = com.learnai.i18n.LocalizedText.of(description);
    }

    public Step(String id, String roadmapId, int order, String title, String description,
                List<String> prerequisites) {
        this(id, roadmapId, order, title, description);
        this.prerequisites = prerequisites == null ? null : List.copyOf(prerequisites);
    }

    /** Étape gérée depuis l'administration (story #30). */
    public static Step online(String id, String roadmapId, int order, String title, String description,
                              List<String> prerequisites, boolean createdOnline) {
        Step step = new Step(id, roadmapId, order, title, description, prerequisites);
        step.createdOnline = createdOnline;
        step.editedOnline = true;
        return step;
    }

    /** Même étape avec d'autres prérequis ({@code null} = étape précédente) et un autre rang. */
    public Step with(int newOrder, List<String> newPrerequisites) {
        Step copy = new Step(id, roadmapId, newOrder, null, null, newPrerequisites);
        copy.title = title;
        copy.description = description;
        copy.createdOnline = createdOnline;
        copy.editedOnline = editedOnline;
        copy.fileSha256 = fileSha256;
        copy.pendingFileSha256 = pendingFileSha256;
        copy.published = published;
        return copy;
    }

    /**
     * Story #153 : même étape publiée ou retirée par l'administration (gérée en ligne : le chargement des fichiers ne
     * la remplace plus, la base fait foi).
     */
    public Step withPublished(boolean value) {
        Step copy = with(order, prerequisites);
        copy.published = value ? null : Boolean.FALSE;
        copy.editedOnline = true;
        return copy;
    }

    /** Story #153 : même étape avec la publication de {@code previous} (reconstruction par l'administration). */
    public Step keepingPublication(Step previous) {
        if (previous != null) {
            this.published = previous.published;
        }
        return this;
    }

    /** Story #153 : module publié (absent = publié). */
    public boolean isPublished() {
        return published == null || published;
    }

    /** Étape écrite par le seeder d'après son fichier. */
    public static Step fromFile(String id, String roadmapId, int order, String title, String description,
                                List<String> prerequisites, String fileSha256) {
        Step step = new Step(id, roadmapId, order, title, description, prerequisites);
        step.fileSha256 = fileSha256;
        return step;
    }

    /** Cette étape (nouvellement construite) reprend le suivi de fichier de {@code previous} (story #114). */
    public Step keepingFileVersions(Step previous) {
        if (previous != null) {
            this.fileSha256 = previous.fileSha256;
            this.pendingFileSha256 = previous.pendingFileSha256;
            this.title = Course.keepFrench(title, previous.title); // story #128 : traduction gardée
            this.description = Course.keepFrench(description, previous.description);
        }
        return this;
    }

    /** Story #128 : même étape avec les variantes françaises ({@code null} = absente). */
    public Step withFrench(String frTitle, String frDescription) {
        Step copy = with(order, prerequisites);
        copy.title = title == null ? null : title.withFr(frTitle);
        copy.description = description == null ? null : description.withFr(frDescription);
        return copy;
    }

    /** Story #115 : même étape avec ce suivi de fichier ({@link FileVersions#track}). */
    public Step withFileTracking(FileVersions.Tracking tracking) {
        Step copy = with(order, prerequisites);
        copy.fileSha256 = tracking.fileSha256();
        copy.pendingFileSha256 = tracking.pendingFileSha256();
        return copy;
    }

    /** Même étape avec une version de fichier en attente ({@code null} = aucune). */
    public Step withPendingFileVersion(String pending) {
        Step copy = with(order, prerequisites);
        copy.pendingFileSha256 = pending;
        return copy;
    }

    /** Story #114 : rendue aux fichiers livrés (le seeder la réécrit ensuite d'après son fichier). */
    public Step revertedToFile() {
        Step copy = with(order, prerequisites);
        copy.editedOnline = false;
        copy.pendingFileSha256 = null;
        return copy;
    }

    public String getFileSha256() {
        return fileSha256;
    }

    public String getPendingFileSha256() {
        return pendingFileSha256;
    }

    public boolean isCreatedOnline() {
        return createdOnline;
    }

    public boolean isEditedOnline() {
        return editedOnline;
    }

    public String getId() {
        return id;
    }

    public String getRoadmapId() {
        return roadmapId;
    }

    public int getOrder() {
        return order;
    }

    public String getTitle() {
        return com.learnai.i18n.LocalizedText.englishOf(title);
    }

    /** Title par langue (story #128). */
    public com.learnai.i18n.LocalizedText getTitleText() {
        return title;
    }

    public String getDescription() {
        return com.learnai.i18n.LocalizedText.englishOf(description);
    }

    /** Description par langue (story #128). */
    public com.learnai.i18n.LocalizedText getDescriptionText() {
        return description;
    }

    public List<String> getPrerequisites() {
        return prerequisites;
    }

    /** Title SERVI dans la langue du contenu de la requête (story #128, repli noté). */
    public String servedTitle() {
        return com.learnai.i18n.ContentLocale.text("step:" + id + ".title", title);
    }

    /** Description SERVI dans la langue du contenu de la requête (story #128, repli noté). */
    public String servedDescription() {
        return com.learnai.i18n.ContentLocale.text("step:" + id + ".description", description);
    }
}
