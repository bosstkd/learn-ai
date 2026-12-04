package com.learnai.exam;

/** Aucun conflit de fusion en attente pour cette question (déjà arbitré ou écarté) : 404. */
public class ExamMergeConflictNotFoundException extends RuntimeException {

    public ExamMergeConflictNotFoundException() {
        super("Merge conflict not found.");
    }
}
