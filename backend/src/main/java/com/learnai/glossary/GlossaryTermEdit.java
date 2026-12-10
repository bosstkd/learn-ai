package com.learnai.glossary;

import com.learnai.i18n.LocalizedText;
import java.time.Instant;
import java.util.List;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Story #145 : terme du glossaire SAISI EN LIGNE par un administrateur (collection {@code glossary_terms},
 * {@code _id} = id du terme = slug de sa 1re forme anglaise). Même id qu'un terme livré => le remplace (la base fait
 * foi, le fichier reste la source des contrôles de traduction des leçons) ; sinon terme ajouté. Supprimer le
 * document = revenir au fichier (terme livré) ou retirer le terme (terme ajouté).
 */
@Document(collection = GlossaryTermEdit.COLLECTION)
public record GlossaryTermEdit(@Id String id, List<String> englishForms, List<String> frenchForms,
                               String definitionEn, String definitionFr, Instant updatedAt, String updatedBy) {

    public static final String COLLECTION = "glossary_terms";

    /** Entrée servie. */
    public Glossary.Entry entry() {
        return Glossary.Entry.of(englishForms, frenchForms, LocalizedText.of(definitionEn, definitionFr));
    }
}
