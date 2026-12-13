package com.learnai.flashcard;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Story #60 : terme du glossaire ajouté par un apprenant à SES flashcards (collection {@code glossary_flashcards},
 * {@code _id} = {@link #key} {@code userId|termId}, un document par apprenant et terme, jamais dupliqué).
 */
@Document(collection = "glossary_flashcards")
public record GlossaryFlashcard(@Id String id, @Indexed(name = "ix_glossary_flashcards_user") String userId,
                                String termId, Instant addedAt) {

    public static String key(String userId, String termId) {
        return userId + "|" + termId;
    }
}
