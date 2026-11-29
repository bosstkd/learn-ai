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
