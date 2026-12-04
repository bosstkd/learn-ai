package com.learnai.exam;

/** Question inconnue de la banque d'examen (administration) : 404. */
public class ExamQuestionNotFoundException extends RuntimeException {

    public ExamQuestionNotFoundException() {
        super("Exam question not found.");
    }
}
