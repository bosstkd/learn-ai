package com.learnai.roadmap;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/** Roadmap d'apprentissage. L'identifiant est un slug stable (ex. « ai-engineer »). */
@Document(collection = "roadmaps")
public class Roadmap {

    @Id
    private String id;

    private com.learnai.i18n.LocalizedText title;

    private com.learnai.i18n.LocalizedText description;

    protected Roadmap() {
    }

    public Roadmap(String id, String title, String description) {
        this.id = id;
        this.title = com.learnai.i18n.LocalizedText.of(title);
        this.description = com.learnai.i18n.LocalizedText.of(description);
    }

    /** Story #128 : roadmap aux textes par langue. */
    public static Roadmap localized(String id, com.learnai.i18n.LocalizedText title,
                                    com.learnai.i18n.LocalizedText description) {
        Roadmap roadmap = new Roadmap(id, null, null);
        roadmap.title = title;
        roadmap.description = description;
        return roadmap;
    }

    public String getId() {
        return id;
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

    /** Title SERVI dans la langue du contenu de la requête (story #128, repli noté). */
    public String servedTitle() {
        return com.learnai.i18n.ContentLocale.text("roadmap:" + id + ".title", title);
    }

    /** Description SERVI dans la langue du contenu de la requête (story #128, repli noté). */
    public String servedDescription() {
        return com.learnai.i18n.ContentLocale.text("roadmap:" + id + ".description", description);
    }
}
