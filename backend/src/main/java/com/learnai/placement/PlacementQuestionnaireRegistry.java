package com.learnai.placement;

import java.time.Clock;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;

/**
 * Versions du questionnaire de positionnement en base. Au démarrage (après les migrations), enregistre la
 * version courante si elle est nouvelle (insertion seule : une version existante n'est jamais réécrite, plusieurs
 * instances peuvent démarrer en même temps). Résout ensuite le questionnaire d'une version donnée.
 */
@Component
@Order(5)
public class PlacementQuestionnaireRegistry implements ApplicationRunner {

    private static final Logger LOG = LoggerFactory.getLogger(PlacementQuestionnaireRegistry.class);

    private final PlacementQuestionnaires questionnaires;
    private final PlacementQuestionnaireVersionRepository repository;
    private final Clock clock;

    public PlacementQuestionnaireRegistry(PlacementQuestionnaires questionnaires,
                                          PlacementQuestionnaireVersionRepository repository, Clock clock) {
        this.questionnaires = questionnaires;
        this.repository = repository;
        this.clock = clock;
    }

    @Override
    public void run(ApplicationArguments args) {
        registerCurrent();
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
