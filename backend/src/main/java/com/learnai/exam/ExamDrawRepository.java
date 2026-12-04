package com.learnai.exam;

import java.time.Instant;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface ExamDrawRepository extends MongoRepository<ExamDraw, String> {

    /** Suppression conditionnelle : seulement le tirage corrigé (pas un tirage plus récent d'un autre onglet). */
    long deleteByIdAndDrawnAt(String id, Instant drawnAt);
}
