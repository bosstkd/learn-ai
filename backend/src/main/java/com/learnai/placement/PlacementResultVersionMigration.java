package com.learnai.placement;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.migration.DataMigration;
import com.learnai.placement.PlacementDefinition.GoalOption;
import com.learnai.placement.PlacementDefinition.GoalQuestion;
import com.learnai.placement.PlacementDefinition.Level;
import com.learnai.roadmap.RoadmapService;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Updates;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

/**
 * Versionne les résultats de positionnement enregistrés avant le versionnement (story #74, champ
 * {@code questionnaireVersion} absent) : chacun reçoit la version du questionnaire qu'il a réellement passé,
 * retrouvée par son contenu parmi les versions passées ({@link PlacementQuestionnaireHistory}) et la version
 * courante (mêmes questions que les réponses, objectif, niveau (titre compris) et thèmes connus ; à égalité,
 * la plus récente mise en service avant le passage). Si aucune ne correspond, une version FIGÉE est créée :
 * questionnaire courant complété du niveau (titre stocké) et de l'objectif du résultat, soit exactement
 * l'affichage d'avant, mais désormais résolu comme toute version. Depuis la story #88, l'historique contient
 * TOUTES les versions servies avant le versionnement (premier format de la story #34 compris) : une version figée
 * ne concerne plus qu'un résultat qu'aucun questionnaire livré n'a pu produire (donnée modifiée à la main), et
 * {@link PlacementResultExactVersionMigration} a remplacé les versions figées déjà attribuées. Les versions utilisées sont enregistrées dans
 * {@code placement_questionnaires} ; une écriture par résultat, conditionnée par {@code completedAt} et par
 * l'absence de version (un résultat remplacé entre-temps n'est pas écrasé). Idempotente, exécutée une fois.
 */
@Component
public class PlacementResultVersionMigration implements DataMigration {

    public static final String ID = "003-placement-result-questionnaire-versions";
    static final String VERSION = "questionnaireVersion";

    private static final Logger LOG = LoggerFactory.getLogger(PlacementResultVersionMigration.class);

    /** Version candidate : {@code since} = date de mise en service ({@code null} = courante). */
    record Candidate(String version, PlacementDefinition definition, LocalDate since) {
    }

    /** Ce qu'un ancien résultat dit du questionnaire passé. */
    record LegacyResult(Set<String> answeredQuestions, String goalId, String levelId, String levelTitle,
                        Set<String> domainIds, LocalDate completedOn) {
    }

    private final MongoTemplate mongoTemplate;
    private final PlacementQuestionnaires questionnaires;
    private final PlacementQuestionnaireHistory history;
    private final PlacementQuestionnaireRegistry registry;
    private final ObjectMapper objectMapper;

    public PlacementResultVersionMigration(MongoTemplate mongoTemplate, PlacementQuestionnaires questionnaires,
                                           PlacementQuestionnaireHistory history,
                                           PlacementQuestionnaireRegistry registry, ObjectMapper objectMapper) {
        this.mongoTemplate = mongoTemplate;
        this.questionnaires = questionnaires;
        this.history = history;
        this.registry = registry;
        this.objectMapper = objectMapper;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public int migrate() {
        MongoCollection<Document> results = mongoTemplate.getCollection(
                mongoTemplate.getCollectionName(PlacementResult.class));
        int changed = 0;
        int frozen = 0;
        for (Document result : results.find(Filters.eq(VERSION, null))) {
            String roadmapId = RoadmapService.roadmapIdOrDefault(result.getString("roadmapId"));
            Optional<PlacementQuestionnaire> current = questionnaires.find(roadmapId);
            if (current.isEmpty()) {
                LOG.warn("Placement result {} left unversioned: roadmap {} has no questionnaire any more.",
                        result.get("_id"), roadmapId);
                continue;
            }
            LegacyResult legacy = legacyResult(result);
            Candidate chosen = choose(candidates(history, roadmapId, current.get()), legacy).orElse(null);
            if (chosen == null) {
                PlacementDefinition definition = frozen(current.get().definition(), legacy);
                chosen = new Candidate(PlacementQuestionnaire.versionOf(objectMapper, definition), definition, null);
                frozen++;
            }
            registry.register(chosen.version(), chosen.definition());
            if (results.updateOne(Filters.and(Filters.eq("_id", result.get("_id")),
                            Filters.eq("completedAt", result.get("completedAt")), Filters.eq(VERSION, null)),
                    Updates.set(VERSION, chosen.version())).getModifiedCount() > 0) {
                changed++;
            }
        }
        if (changed > 0) {
            LOG.info("Versioned {} placement result(s) ({} with a frozen version).", changed, frozen);
        }
        return changed;
    }

    static List<Candidate> candidates(PlacementQuestionnaireHistory history, String roadmapId,
                                      PlacementQuestionnaire current) {
        List<Candidate> candidates = new ArrayList<>();
        for (PlacementQuestionnaireHistory.Entry entry : history.of(roadmapId)) {
            candidates.add(new Candidate(entry.version(), entry.definition(), entry.since()));
        }
        candidates.add(new Candidate(current.version(), current.definition(), null));
        return candidates;
    }

    static LegacyResult legacyResult(Document result) {
        Document answers = result.get("answers", Document.class);
        List<Document> domains = result.getList("domains", Document.class);
        Date completedAt = result.getDate("completedAt");
        return new LegacyResult(answers == null ? Set.of() : Set.copyOf(answers.keySet()),
                result.getString("goalId"), result.getString("levelId"), result.getString("levelTitle"),
                domains == null ? Set.of() : domains.stream().map(d -> Objects.toString(d.get("_id"), null))
                        .filter(Objects::nonNull).collect(Collectors.toSet()),
                completedAt == null ? null : completedAt.toInstant().atZone(ZoneOffset.UTC).toLocalDate());
    }

    /** Vrai si le résultat a pu être produit par ce questionnaire. */
    static boolean matches(PlacementDefinition d, LegacyResult r) {
        if (!r.answeredQuestions().isEmpty() && !new HashSet<>(d.questionIds()).equals(r.answeredQuestions())) {
            return false;
        }
        boolean goal = d.goalQuestion().options().stream().anyMatch(o -> o.id().equals(r.goalId()));
        boolean level = d.levels().stream().anyMatch(l -> l.id().equals(r.levelId())
                && (r.levelTitle() == null || l.title().equals(r.levelTitle())));
        Set<String> domains = d.domains().stream().map(PlacementDefinition.Domain::id).collect(Collectors.toSet());
        return goal && level && domains.containsAll(r.domainIds());
    }

    /**
     * Version passée par le résultat : parmi les candidates qui correspondent, la plus récente mise en service
     * au plus tard le jour du passage (la courante n'a pas de date : retenue si aucune version datée ne
     * convient) ; vide si aucune ne correspond.
     */
    static Optional<Candidate> choose(Collection<Candidate> candidates, LegacyResult r) {
        List<Candidate> matching = candidates.stream().filter(c -> matches(c.definition(), r)).toList();
        Candidate best = null;
        for (Candidate c : matching) {
            boolean inService = c.since() != null && (r.completedOn() == null || !c.since().isAfter(r.completedOn()));
            if (inService && (best == null || c.since().isAfter(best.since()))) {
                best = c;
            }
        }
        if (best != null) {
            return Optional.of(best);
        }
        return matching.stream().filter(c -> c.since() == null).findFirst()
                .or(() -> matching.stream().findFirst());
    }

    /**
     * Version figée d'un résultat qu'aucun questionnaire connu n'explique : le questionnaire courant, complété
     * de son niveau (titre stocké, sinon l'identifiant) et de son objectif (identifiant comme libellé) s'ils en
     * sont absents — exactement ce qui s'affichait pour lui avant le versionnement.
     */
    static PlacementDefinition frozen(PlacementDefinition current, LegacyResult r) {
        List<Level> levels = new ArrayList<>(current.levels());
        if (r.levelId() != null && levels.stream().noneMatch(l -> l.id().equals(r.levelId()))) {
            levels.add(new Level(r.levelId(), r.levelTitle() == null ? r.levelId() : r.levelTitle(), ""));
        }
        GoalQuestion goal = current.goalQuestion();
        List<GoalOption> options = new ArrayList<>(goal.options());
        if (r.goalId() != null && options.stream().noneMatch(o -> o.id().equals(r.goalId()))) {
            options.add(new GoalOption(r.goalId(), r.goalId(), ""));
        }
        return new PlacementDefinition(current.id(), current.title(),
                new GoalQuestion(goal.id(), goal.prompt(), goal.estimatedSeconds(), List.copyOf(options)),
                current.domains(), List.copyOf(levels));
    }
}
