package com.learnai.course;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;

/** 404 : le cours n'a pas de section portant ce numéro. */
public class SectionNotFoundException extends CodedException {

    public SectionNotFoundException() {
        super(ErrorCode.SECTION_NOT_FOUND);
    }
}
