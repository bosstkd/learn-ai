package com.learnai.recall;

import com.learnai.exam.ExamResponse;
import java.util.List;

/**
 * Mini-quiz de rappel actif d'une section (story #28) : 2 à 3 questions ({@link SectionRecallService#QUIZ_MIN_QUESTIONS}
 * à {@link SectionRecallService#QUIZ_MAX_QUESTIONS}, toutes celles de la section si elle en a moins), sans les bonnes
 * réponses ; même vue qu'une question d'examen ({@code type} CHOICE|TRUE_FALSE|SHORT_ANSWER). Le quiz n'entre
 * JAMAIS dans le score de l'examen ({@code countsTowardsExam} toujours false, affiché par l'interface).
 * {@code answeredBefore} : l'apprenant a déjà répondu à une question de rappel de cette section ;
 * {@code skippedBefore} : il a déjà passé le quiz de cette section (l'interface ne bloque alors plus le passage à
 * la section suivante) ; {@code questionsInSection} : taille de la banque de la section (le quiz tourne d'une
 * visite à l'autre).
 */
public record RecallQuiz(String courseId, int section, String sectionTitle, List<ExamResponse.QuestionView> questions,
                         boolean answeredBefore, boolean skippedBefore, int questionsInSection,
                         boolean countsTowardsExam) {
}
