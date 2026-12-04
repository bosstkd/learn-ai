package com.learnai.flashcard;

import java.util.Collection;
import java.util.List;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface FlashcardRepository extends MongoRepository<Flashcard, String> {

    /** Cartes EN SERVICE des cours (les cartes retirées sont exclues des paquets). */
    List<Flashcard> findByCourseIdInAndRetiredAtIsNull(Collection<String> courseIds);

    /** Toutes les cartes des cours, retirées comprises. */
    List<Flashcard> findByCourseIdIn(Collection<String> courseIds);
}
