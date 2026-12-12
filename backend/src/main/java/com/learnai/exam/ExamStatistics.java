package com.learnai.exam;

import java.util.Collection;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.aggregation.ConditionalOperators;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.stereotype.Component;

/**
 * Statistiques d'examens d'un apprenant (story #29, tableau de bord), calculées PAR AGRÉGATION MongoDB sur
 * {@code exam_attempts} (1 requête, index {@code ix_exam_attempts_user_course_date}) : {@code $match} apprenant +
 * cours, {@code $group} par cours (tentatives, réussites, somme et meilleur score), puis {@code $group} global.
 * Score moyen = moyenne des scores de TOUTES les tentatives corrigées (réussies ou non), arrondie à l'entier le
 * plus proche ; {@code null} sans tentative.
 */
@Component
public class ExamStatistics {

    private final MongoTemplate mongo;

    public ExamStatistics(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    /** Résumé des tentatives ; {@code averageScorePercent}/{@code averageBestScorePercent} null sans tentative. */
    public record Summary(int attempts, int passedAttempts, int coursesAttempted, Integer averageScorePercent,
                          Integer averageBestScorePercent) {

        public static final Summary NONE = new Summary(0, 0, 0, null, null);

        /** Résumé à partir des totaux agrégés (pur). */
        public static Summary of(long attempts, long passed, long courses, long scoreSum, long bestSum) {
            if (attempts <= 0) {
                return NONE;
            }
            return new Summary((int) attempts, (int) passed, (int) courses, roundedRatio(scoreSum, attempts),
                    courses <= 0 ? null : roundedRatio(bestSum, courses));
        }

        private static int roundedRatio(long sum, long count) {
            return (int) Math.round((double) sum / count);
        }
    }

    /** Story #63 : tentatives d'UN cours (agrégées) : nombre, réussites, somme et meilleur score. */
    public record CourseScores(String courseId, int attempts, int passedAttempts, long scoreSum, int bestScorePercent) {

        /** Score moyen arrondi des tentatives du cours. */
        public int averageScorePercent() {
            return attempts <= 0 ? 0 : (int) Math.round((double) scoreSum / attempts);
        }
    }

    /** Résumé global déduit des agrégats par cours (pur ; mêmes règles que {@link #summary}). */
    public static Summary summaryOf(Collection<CourseScores> perCourse) {
        long attempts = 0;
        long passed = 0;
        long scoreSum = 0;
        long bestSum = 0;
        long courses = 0;
        for (CourseScores c : perCourse) {
            if (c.attempts() <= 0) {
                continue;
            }
            attempts += c.attempts();
            passed += c.passedAttempts();
            scoreSum += c.scoreSum();
            bestSum += c.bestScorePercent();
            courses++;
        }
        return Summary.of(attempts, passed, courses, scoreSum, bestSum);
    }

    /**
     * Story #63 : PIPELINE D'AGRÉGATION par cours ({@code $match} apprenant + cours, {@code $group} par cours) ;
     * cours sans tentative absents ; aucune requête si la liste est vide.
     */
    public java.util.List<CourseScores> byCourse(String userId, Collection<String> courseIds) {
        if (courseIds.isEmpty()) {
            return java.util.List.of();
        }
        Aggregation pipeline = Aggregation.newAggregation(
                Aggregation.match(Criteria.where("userId").is(userId).and("courseId").in(courseIds)),
                Aggregation.group("courseId")
                        .count().as("attempts")
                        .sum(ConditionalOperators.when(Criteria.where("passed").is(true)).then(1).otherwise(0))
                        .as("passed")
                        .sum("scorePercent").as("scoreSum")
                        .max("scorePercent").as("best"),
                Aggregation.sort(org.springframework.data.domain.Sort.Direction.ASC, "_id"));
        return mongo.aggregate(pipeline, "exam_attempts", Document.class).getMappedResults().stream()
                .map(d -> new CourseScores(String.valueOf(d.get("_id")), (int) number(d, "attempts"),
                        (int) number(d, "passed"), number(d, "scoreSum"), (int) number(d, "best")))
                .toList();
    }

    /** Tentatives de l'apprenant sur les cours {@code courseIds} ; aucune requête si la liste est vide. */
    public Summary summary(String userId, Collection<String> courseIds) {
        if (courseIds.isEmpty()) {
            return Summary.NONE;
        }
        Aggregation pipeline = Aggregation.newAggregation(
                Aggregation.match(Criteria.where("userId").is(userId).and("courseId").in(courseIds)),
                Aggregation.group("courseId")
                        .count().as("attempts")
                        .sum(ConditionalOperators.when(Criteria.where("passed").is(true)).then(1).otherwise(0))
                        .as("passed")
                        .sum("scorePercent").as("scoreSum")
                        .max("scorePercent").as("best"),
                Aggregation.group()
                        .sum("attempts").as("attempts")
                        .sum("passed").as("passed")
                        .count().as("courses")
                        .sum("scoreSum").as("scoreSum")
                        .sum("best").as("bestSum"));
        Document totals = mongo.aggregate(pipeline, "exam_attempts", Document.class).getUniqueMappedResult();
        if (totals == null) {
            return Summary.NONE;
        }
        return Summary.of(number(totals, "attempts"), number(totals, "passed"), number(totals, "courses"),
                number(totals, "scoreSum"), number(totals, "bestSum"));
    }

    private static long number(Document doc, String field) {
        Object value = doc.get(field);
        return value instanceof Number n ? n.longValue() : 0;
    }
}
