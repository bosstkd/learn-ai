package com.learnai.placement;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

/**
 * Versions du questionnaire de positionnement en base. Au démarrage (après les migrations), enregistre la
 * version courante si elle est nouvelle (insertion seule : une version existante n'est jamais réécrite, plusieurs
 * instances peuvent démarrer en même temps). Résout ensuite le questionnaire d'une version donnée.
 * <p>
 * Purge ({@link #purgeUnused()}, au démarrage, après l'enregistrement) : une version qui n'est plus courante est
 * marquée retirée ({@code retiredAt}) ; elle est supprimée quand elle l'est depuis plus de
 * {@code PLACEMENT_VERSION_RETENTION} (P30D par défaut ; délai laissé aux instances encore en service avec
 * l'ancien fichier lors d'un déploiement progressif) et qu'aucun résultat de positionnement ne la référence.
 * Une version redevenue courante perd sa marque.
 */
@Component
@Order(5)
public class PlacementQuestionnaireRegistry implements ApplicationRunner {

    private static final Logger LOG = LoggerFactory.getLogger(PlacementQuestionnaireRegistry.class);

    private final PlacementQuestionnaires questionnaires;
    private final PlacementQuestionnaireVersionRepository repository;
    private final MongoTemplate mongo;
    private final Clock clock;
    private final Duration retention;

    public PlacementQuestionnaireRegistry(PlacementQuestionnaires questionnaires,
                                          PlacementQuestionnaireVersionRepository repository, MongoTemplate mongo,
                                          Clock clock,
                                          @Value("${app.placement.version-retention:P30D}") Duration retention) {
        if (retention.isNegative()) {
            throw new IllegalStateException("PLACEMENT_VERSION_RETENTION must not be negative.");
        }
        this.questionnaires = questionnaires;
        this.repository = repository;
        this.mongo = mongo;
        this.clock = clock;
        this.retention = retention;
    }

    @Override
    public void run(ApplicationArguments args) {
        registerCurrent();
        purgeUnused();
    }

    /**
     * Marque retirées les versions qui ne sont plus courantes, puis supprime celles retirées depuis plus de la
     * durée de conservation et référencées par aucun résultat ({@code placement_results.questionnaireVersion}).
     *
     * @return nombre de versions supprimées
     */
    public int purgeUnused() {
        Instant now = clock.instant();
        List<String> current = questionnaires.all().stream().map(PlacementQuestionnaire::version).toList();
        mongo.updateMulti(Query.query(Criteria.where("_id").in(current).and("retiredAt").ne(null)),
                new Update().unset("retiredAt"), PlacementQuestionnaireVersion.class);
        mongo.updateMulti(Query.query(Criteria.where("_id").nin(current).and("retiredAt").is(null)),
                new Update().set("retiredAt", now), PlacementQuestionnaireVersion.class);
        Set<String> kept = new HashSet<>(current);
        kept.addAll(mongo.findDistinct(new Query(), "questionnaireVersion", PlacementResult.class, String.class));
        long removed = mongo.remove(Query.query(Criteria.where("_id").nin(kept)
                        .and("retiredAt").lte(now.minus(retention))), PlacementQuestionnaireVersion.class)
                .getDeletedCount();
        if (removed > 0) {
            LOG.info("{} unused placement questionnaire version(s) purged", removed);
        }
        return (int) removed;
    }

    /**
     * Enregistre la version courante de chaque questionnaire si elle est absente ; renvoie {@code true} si au
     * moins une vient d'être ajoutée.
     */
    public boolean registerCurrent() {
        boolean added = false;
        for (PlacementQuestionnaire questionnaire : questionnaires.all()) {
            added |= register(questionnaire);
        }
        return added;
    }

    private boolean register(PlacementQuestionnaire questionnaire) {
        return register(questionnaire.version(), questionnaire.definition());
    }

    /**
     * Enregistre une version (questionnaire courant, historique ou figé pour un ancien résultat) si elle est
     * absente ; une version existante n'est jamais réécrite. Renvoie {@code true} si elle vient d'être ajoutée.
     */
    public boolean register(String version, PlacementDefinition definition) {
        if (repository.existsById(version)) {
            return false;
        }
        try {
            repository.insert(new PlacementQuestionnaireVersion(version, definition, clock.instant()));
        } catch (DuplicateKeyException e) {
            return false; // autre instance plus rapide : même contenu
        }
        LOG.info("Placement questionnaire version {} registered", version);
        return true;
    }

    /**
     * Questionnaire d'une version : une version courante sans requête, sinon la copie en base ; vide si la
     * version est inconnue ou absente (résultats antérieurs au versionnement).
     */
    public Optional<PlacementDefinition> definition(String version) {
        if (version == null) {
            return Optional.empty();
        }
        for (PlacementQuestionnaire questionnaire : questionnaires.all()) {
            if (version.equals(questionnaire.version())) {
                return Optional.of(questionnaire.definition());
            }
        }
        return repository.findById(version).map(PlacementQuestionnaireVersion::definition);
    }
}
