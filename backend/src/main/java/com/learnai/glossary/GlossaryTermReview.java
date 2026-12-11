package com.learnai.glossary;

import java.time.Instant;
import java.util.List;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Story #148 : RELECTURE HUMAINE d'un terme du glossaire saisi en ligne (collection {@code glossary_term_reviews},
 * {@code _id} = id du terme) : pendant en base de l'unité {@code glossary:definitions} du registre des traductions
 * (qui ne couvre que les fichiers). {@code sha256} = empreinte de la saisie relue ({@link GlossaryTermEdit#fingerprint()})
 * : la saisie modifiée depuis => relecture périmée ; {@code checked} = points de {@link GlossaryAdminService#CHECKLIST}.
 */
@Document(collection = GlossaryTermReview.COLLECTION)
public record GlossaryTermReview(@Id String id, String sha256, String reviewer, Instant reviewedAt,
                                 List<String> checked) {

    public static final String COLLECTION = "glossary_term_reviews";

    /** Relecture À JOUR de {@code edit}. */
    public boolean covers(GlossaryTermEdit edit) {
        return edit != null && edit.fingerprint().equals(sha256);
    }
}
