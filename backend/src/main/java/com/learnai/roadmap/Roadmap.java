package com.learnai.roadmap;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/** Roadmap d'apprentissage. L'identifiant est un slug stable (ex. « ai-engineer »). */
@Document(collection = "roadmaps")
public class Roadmap {

    @Id
    private String id;

    private String title;

    private String description;

    protected Roadmap() {
    }

    public Roadmap(String id, String title, String description) {
        this.id = id;
        this.title = title;
        this.description = description;
    }

    public String getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    public String getDescription() {
        return description;
    }
}
