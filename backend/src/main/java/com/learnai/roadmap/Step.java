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

    private String title;

    private String description;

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

    protected Step() {
    }

    public Step(String id, String roadmapId, int order, String title, String description) {
        this.id = id;
        this.roadmapId = roadmapId;
        this.order = order;
        this.title = title;
        this.description = description;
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
        Step copy = new Step(id, roadmapId, newOrder, title, description, newPrerequisites);
        copy.createdOnline = createdOnline;
        copy.editedOnline = editedOnline;
        copy.fileSha256 = fileSha256;
        copy.pendingFileSha256 = pendingFileSha256;
        return copy;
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
        }
        return this;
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
        return title;
    }

    public String getDescription() {
        return description;
    }

    public List<String> getPrerequisites() {
        return prerequisites;
    }
}
