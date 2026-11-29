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
     * @param profile par domaine (programmation, maths, ML) : {niveau auto-déclaré 0..3, nombre de bonnes réponses}.
     *                Les autres questions de connaissance reçoivent « I don't know ».
     */
    static Map<String, String> answers(String goal, int[]... profile) {
        Map<String, String> answers = new LinkedHashMap<>();
        answers.put(DEFINITION.goalQuestion().id(), goal);
        for (int i = 0; i < DEFINITION.domains().size(); i++) {
            Domain d = DEFINITION.domains().get(i);
            int self = profile[i][0];
            int correct = profile[i][1];
            answers.put(d.selfAssessment().id(), d.selfAssessment().options().stream()
                    .filter(o -> o.level() == self).findFirst().orElseThrow().id());
            for (int k = 0; k < d.knowledge().size(); k++) {
                KnowledgeQuestion q = d.knowledge().get(k);
                answers.put(q.id(), k < correct ? q.correctOptionId() : "idk");
            }
        }
        return answers;
    }

    static int[] p(int self, int correct) {
        return new int[] {self, correct};
    }
}
