package com.learnai.exam;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Component;

/**
 * Banque de questions d'examen lue EN BASE (collection {@code exam_questions}), SEULE source à l'exécution
 * (story #99) : routes {@code /api/exams/**} ({@link ExamService}, 1 requête indexée), durée des examens
 * ({@link ExamCourseDurations}) et flashcards ({@code FlashcardSeeder}). Un cours sans question en base n'a pas
 * d'examen (404). Une banque rendue INCOHÉRENTE par une modification directe en base ({@link ExamDefinition#validate})
 * n'est pas servie (ERROR au journal, 404) plutôt que de proposer un examen impossible à réussir.
 */
@Component
public class ExamBank {

    private static final Logger log = LoggerFactory.getLogger(ExamBank.class);

    private final ExamQuestionRepository questions;
    private final MongoTemplate mongo;

    public ExamBank(ExamQuestionRepository questions, MongoTemplate mongo) {
        this.questions = questions;
        this.mongo = mongo;
    }

    /** Examen du cours reconstitué depuis la base, ou vide si aucune question (valide) n'y est enregistrée. */
    public Optional<ExamDefinition> find(String courseId) {
        return valid(courseId, questions.findByCourseIdOrderByPositionAsc(courseId));
    }

    /** Tous les examens valides de la base, par cours (tri alphabétique) ; 1 requête. */
    public Map<String, ExamDefinition> all() {
        Map<String, List<ExamQuestion>> byCourse = questions.findAll(Sort.by("courseId", "position")).stream()
                .collect(Collectors.groupingBy(ExamQuestion::courseId, TreeMap::new, Collectors.toList()));
        Map<String, ExamDefinition> exams = new LinkedHashMap<>();
        byCourse.forEach((courseId, bank) -> valid(courseId, bank).ifPresent(e -> exams.put(courseId, e)));
        return exams;
    }

    /** Nombre de questions en base par cours (projection sur {@code courseId}, 1 requête). */
    public Map<String, Integer> sizes(java.util.Collection<String> courseIds) {
        Map<String, Integer> sizes = new HashMap<>();
        if (courseIds.isEmpty()) {
            return sizes;
        }
        Query query = Query.query(Criteria.where("courseId").in(courseIds));
        query.fields().include("courseId");
        mongo.find(query, org.bson.Document.class, mongo.getCollectionName(ExamQuestion.class))
                .forEach(q -> sizes.merge(q.getString("courseId"), 1, Integer::sum));
        return sizes;
    }

    private static Optional<ExamDefinition> valid(String courseId, List<ExamQuestion> bank) {
        if (bank.isEmpty()) {
            return Optional.empty();
        }
        ExamDefinition exam = new ExamDefinition(courseId, bank.stream().map(ExamQuestion::toQuestion).toList());
        try {
            exam.validate(courseId);
        } catch (IllegalArgumentException e) {
            log.error("Exam bank of {} in the database is invalid and is not served: {}", courseId, e.getMessage());
            return Optional.empty();
        }
        return Optional.of(exam);
    }
}
