package com.learnai.exam;

import java.util.List;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface ExamQuestionRepository extends MongoRepository<ExamQuestion, String> {

    /** Banque d'un cours, dans l'ordre du fichier (index {@code ix_exam_questions_course_position}). */
    List<ExamQuestion> findByCourseIdOrderByPositionAsc(String courseId);
}
