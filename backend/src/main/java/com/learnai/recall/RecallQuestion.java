package com.learnai.recall;

import com.learnai.exam.ExamResponse;

/**
 * Question de rappel d'une section (sans la bonne réponse) : {@code question} = même vue qu'une question d'examen
 * ({@code type} CHOICE|TRUE_FALSE|SHORT_ANSWER). {@code answeredBefore} : l'apprenant a déjà répondu à une question
 * de rappel de cette section (l'interface ne bloque alors plus le passage à la section suivante) ;
 * {@code questionsInSection} : nombre de questions de rappel de la section (elles tournent d'une visite à l'autre).
 */
public record RecallQuestion(String courseId, int section, String sectionTitle, ExamResponse.QuestionView question,
                             boolean answeredBefore, int questionsInSection) {
}
