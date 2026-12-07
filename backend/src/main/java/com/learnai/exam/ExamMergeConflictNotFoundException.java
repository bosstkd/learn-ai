package com.learnai.exam;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;

/** Aucun conflit de fusion en attente pour cette question (déjà arbitré ou écarté) : 404. */
public class ExamMergeConflictNotFoundException extends CodedException {

    public ExamMergeConflictNotFoundException() {
        super(ErrorCode.EXAM_MERGE_CONFLICT_NOT_FOUND);
    }
}
