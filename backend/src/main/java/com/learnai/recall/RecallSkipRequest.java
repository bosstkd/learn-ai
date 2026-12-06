package com.learnai.recall;

import java.util.List;

/** Quiz passé : questions affichées laissées sans réponse (au moins une, toutes de la section). */
public record RecallSkipRequest(List<String> questionIds) {
}
