package com.learnai.exam;

/** Le cours existe et est accessible mais n'a pas (encore) d'examen : 404. */
public class ExamNotFoundException extends RuntimeException {

    public ExamNotFoundException() {
        super("Exam not found.");
    }
}
