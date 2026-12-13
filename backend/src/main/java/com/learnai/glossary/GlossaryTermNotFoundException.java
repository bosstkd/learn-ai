package com.learnai.glossary;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;

/** 404 : aucun terme du glossaire ne correspond au terme anglais demandé. */
public class GlossaryTermNotFoundException extends CodedException {

    public GlossaryTermNotFoundException() {
        super(ErrorCode.GLOSSARY_TERM_NOT_FOUND);
    }
}
