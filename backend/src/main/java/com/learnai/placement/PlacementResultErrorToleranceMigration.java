package com.learnai.placement;

import com.learnai.migration.DataMigration;
import com.learnai.placement.PlacementAssessment.DomainAssessment;
import com.learnai.placement.PlacementResult.CourseRef;
import com.learnai.progress.CourseProgress;
import com.learnai.progress.CourseProgressRepository;
import com.learnai.roadmap.ProgressStatus;
import com.learnai.roadmap.RoadmapNotFoundException;
import com.learnai.roadmap.RoadmapResponse;
import com.learnai.roadmap.RoadmapResponse.CourseView;
import com.learnai.roadmap.RoadmapResponse.StepView;
import com.learnai.roadmap.RoadmapService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

/**
 * Applique la tolérance d'une erreur par thème ({@link PlacementRules#isMastered}) aux résultats enregistrés
 * avec l'ancienne règle (questionnaire à 3 questions par thème : 3/3 exigé). Pour chaque résultat, un thème NONE
 * désormais maîtrisé passe MASTERED (jamais l'inverse ; score inchangé) ; les cours actuels de son étape (hors cours
 * déjà validés par examen) rejoignent {@code placementCourses} (ordre de la roadmap) ; niveau (thèmes MASTERED
 * consécutifs, libellés de la version du questionnaire du résultat, sinon du questionnaire courant de la roadmap)
 * et point de départ sont recalculés. Une écriture par résultat modifié, conditionnée par son
 * {@code completedAt} (un résultat remplacé entre-temps n'est pas écrasé) ; idempotente, exécutée une fois.
 */
@Component
public class PlacementResultErrorToleranceMigration implements DataMigration {

    public static final String ID = "007-placement-result-error-tolerance";

    private static final Logger LOG = LoggerFactory.getLogger(PlacementResultErrorToleranceMigration.class);

    private final MongoTemplate mongoTemplate;
    private final PlacementResultRepository results;
    private final PlacementQuestionnaires questionnaires;
    private final PlacementQuestionnaireRegistry versions;
    private final CourseProgressRepository progress;
    private final RoadmapService roadmapService;

    public PlacementResultErrorToleranceMigration(MongoTemplate mongoTemplate, PlacementResultRepository results,
                                                  PlacementQuestionnaires questionnaires,
                                                  PlacementQuestionnaireRegistry versions,
                                                  CourseProgressRepository progress, RoadmapService roadmapService) {
        this.mongoTemplate = mongoTemplate;
        this.results = results;
        this.questionnaires = questionnaires;
        this.versions = versions;
        this.progress = progress;
        this.roadmapService = roadmapService;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public int migrate() {
        int changed = 0;
        for (PlacementResult result : results.findAll()) {
            List<DomainAssessment> domains = withTolerance(result.domains());
            if (domains == null) {
                continue;
            }
            if (rewrite(result, domains)) {
                changed++;
            }
        }
        if (changed > 0) {
            LOG.info("Applied the one-mistake tolerance to {} placement result(s).", changed);
        }
        return changed;
    }

    private boolean rewrite(PlacementResult result, List<DomainAssessment> domains) {
        String roadmapId = RoadmapService.roadmapIdOrDefault(result.roadmapId());
        String userId = userIdOf(result.key(), roadmapId);
        RoadmapResponse roadmap;
        try {
            roadmap = roadmapService.roadmapFor(userId, roadmapId, Set.of());
        } catch (RoadmapNotFoundException e) {
            LOG.warn("Placement result {}: roadmap {} not found, left unchanged.", result.key(), roadmapId);
            return false;
        }
        Set<String> validatedByExam = progress.findByUserId(userId).stream()
                .filter(p -> p.getStatus() == ProgressStatus.VALIDATED)
                .map(CourseProgress::getCourseId).collect(Collectors.toSet());
        List<CourseRef> courses = placementCourses(result.placementCourses(), domains, roadmap, validatedByExam);
        Set<String> courseIds = courses.stream().map(CourseRef::id).collect(Collectors.toSet());

        PlacementDefinition definition = versions.definition(result.questionnaireVersion())
                .or(() -> questionnaires.find(roadmapId).map(PlacementQuestionnaire::definition))
                .orElse(null);
        String levelId = result.levelId();
        String levelTitle = result.levelTitle();
        int leading = leadingMastered(domains);
        if (definition != null && leading < definition.levels().size()) {
            levelId = definition.levels().get(leading).id();
            levelTitle = definition.levels().get(leading).title();
        }
        PlacementResult.StartingPoint start = PlacementService.startingPoint(
                roadmapService.roadmapFor(userId, roadmapId, courseIds));

        Query unchanged = Query.query(Criteria.where("_id").is(result.key())
                .and("completedAt").is(result.completedAt()));
        Update update = new Update().set("domains", domains).set("placementCourses", courses)
                .set("levelId", levelId).set("levelTitle", levelTitle).set("startingPoint", start);
        return mongoTemplate.updateFirst(unchanged, update, PlacementResult.class).getModifiedCount() > 0;
    }

    /** Thèmes avec la tolérance appliquée ; {@code null} si aucun ne change (résultat déjà conforme). */
    static List<DomainAssessment> withTolerance(List<DomainAssessment> domains) {
        if (domains == null) {
            return null;
        }
        boolean changed = false;
        List<DomainAssessment> upgraded = new ArrayList<>(domains.size());
        for (DomainAssessment d : domains) {
            if (d.mastery() != Mastery.MASTERED
                    && PlacementRules.isMastered(d.correctAnswers(), d.knowledgeQuestions())) {
                upgraded.add(new DomainAssessment(d.id(), d.label(), d.stepId(), d.correctAnswers(),
                        d.knowledgeQuestions(), d.scorePercent(), Mastery.MASTERED));
                changed = true;
            } else {
                upgraded.add(d);
            }
        }
        return changed ? upgraded : null;
    }

    static int leadingMastered(List<DomainAssessment> domains) {
        int n = 0;
        for (DomainAssessment d : domains) {
            if (d.mastery() != Mastery.MASTERED) {
                break;
            }
            n++;
        }
        return n;
    }

    /**
     * Cours validés par positionnement : ceux déjà enregistrés + ceux des étapes maîtrisées (hors validés par
     * examen), dans l'ordre de la roadmap ; un ancien cours absent de la roadmap reste à la fin.
     */
    static List<CourseRef> placementCourses(List<CourseRef> existing, List<DomainAssessment> domains,
                                            RoadmapResponse roadmap, Set<String> validatedByExam) {
        Map<String, CourseRef> kept = new LinkedHashMap<>();
        Optional.ofNullable(existing).orElse(List.of()).forEach(c -> kept.put(c.id(), c));
        Set<String> masteredSteps = domains.stream().filter(d -> d.mastery() == Mastery.MASTERED)
                .map(DomainAssessment::stepId).collect(Collectors.toSet());
        Set<String> added = new LinkedHashSet<>();
        List<CourseRef> ordered = new ArrayList<>();
        for (StepView step : roadmap.steps()) {
            for (CourseView course : step.courses()) {
                if (kept.containsKey(course.id())) {
                    ordered.add(kept.remove(course.id()));
                } else if (masteredSteps.contains(step.id()) && !validatedByExam.contains(course.id())
                        && added.add(course.id())) {
                    ordered.add(new CourseRef(course.id(), course.title()));
                }
            }
        }
        ordered.addAll(kept.values());
        return ordered;
    }

    private static String userIdOf(String key, String roadmapId) {
        String suffix = "|" + roadmapId;
        return key.endsWith(suffix) ? key.substring(0, key.length() - suffix.length()) : key;
    }
}
