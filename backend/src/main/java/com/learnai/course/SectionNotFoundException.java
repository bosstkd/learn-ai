package com.learnai.course;

/** 404 : le cours n'a pas de section portant ce numéro. */
public class SectionNotFoundException extends RuntimeException {

    public SectionNotFoundException() {
        super("Section not found.");
    }
}
