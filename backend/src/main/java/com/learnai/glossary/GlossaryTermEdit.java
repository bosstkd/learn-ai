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

    /**
     * Story #148 : empreinte SHA-256 (hex) de la saisie (formes et définitions ; ni date ni auteur) : identifie la
     * version relue ({@link GlossaryTermReview}).
     */
    public String fingerprint() {
        StringBuilder text = new StringBuilder("glossary-term\n");
        text.append(String.join("|", englishForms == null ? List.of() : englishForms)).append('\n');
        text.append(String.join("|", frenchForms == null ? List.of() : frenchForms)).append('\n');
        text.append(definitionEn == null ? "" : definitionEn).append('\n');
        text.append(definitionFr == null ? "" : definitionFr);
        try {
            byte[] hash = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(text.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(hash);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Entrée servie. */
    public Glossary.Entry entry() {
        return Glossary.Entry.of(englishForms, frenchForms, LocalizedText.of(definitionEn, definitionFr));
    }
}
