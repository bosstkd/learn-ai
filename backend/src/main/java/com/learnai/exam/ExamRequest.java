package com.learnai.exam;

import java.util.Map;

/** Réponses de l'apprenant : {questionId: optionId}. */
public record ExamRequest(Map<String, String> answers) {
}
