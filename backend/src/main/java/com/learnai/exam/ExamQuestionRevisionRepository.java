package com.learnai.exam;

import java.util.List;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface ExamQuestionRevisionRepository extends MongoRepository<ExamQuestionRevision, String> {

    /** Versions d'une question, de la plus ancienne à la plus récente (index {@code ix_exam_question_revisions_question}). */
    List<ExamQuestionRevision> findByQuestionKeyOrderByRecordedAtAsc(String questionKey);

    /** Story #157 : versions de plusieurs questions (reconstitution d'une tentative antérieure à la copie figée). */
    List<ExamQuestionRevision> findByQuestionKeyIn(java.util.Collection<String> questionKeys);
}
