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
        return copy;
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
