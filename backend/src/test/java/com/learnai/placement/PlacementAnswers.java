package com.learnai.placement;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.placement.PlacementDefinition.Domain;
import com.learnai.placement.PlacementDefinition.KnowledgeQuestion;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.core.io.ClassPathResource;

/** Jeux de réponses types construits à partir du vrai questionnaire. */
final class PlacementAnswers {

    static final PlacementDefinition DEFINITION =
            PlacementQuestionnaire.read(new ObjectMapper(), new ClassPathResource("placement/ai-engineer.json"));

    private PlacementAnswers() {
    }

    /**
     * @param correctByDomain par thème (programmation, maths, ML, deep learning) : nombre de bonnes réponses,
     *                        données aux premières questions ; les autres reçoivent « I don't know ».
     */
    static Map<String, String> answers(String goal, int... correctByDomain) {
        Map<String, String> answers = new LinkedHashMap<>();
        answers.put(DEFINITION.goalQuestion().id(), goal);
        for (int i = 0; i < DEFINITION.domains().size(); i++) {
            Domain d = DEFINITION.domains().get(i);
            int correct = i < correctByDomain.length ? correctByDomain[i] : 0;
            for (int k = 0; k < d.knowledge().size(); k++) {
                KnowledgeQuestion q = d.knowledge().get(k);
                answers.put(q.id(), k < correct ? q.correctOptionId() : "idk");
            }
        }
        return answers;
    }
}
