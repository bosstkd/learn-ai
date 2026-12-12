package com.learnai.activity;

/**
 * Story #63 : origine d'un temps d'apprentissage enregistré dans {@code study_time}. {@code READING} = temps actif
 * sur une section de cours (mesuré par le navigateur, plafonné par le serveur) ; {@code EXAM} = du tirage à la
 * correction d'un examen (heure serveur) ; {@code REVIEW} = séance de flashcards enregistrée (heure serveur).
 */
public enum StudySource {
    READING, EXAM, REVIEW
}
