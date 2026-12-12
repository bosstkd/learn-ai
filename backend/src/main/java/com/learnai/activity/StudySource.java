package com.learnai.activity;

/**
 * Story #63 : origine d'un temps d'apprentissage enregistré dans {@code study_time}. {@code READING} = temps actif
 * sur une section de cours (mesuré par le navigateur, plafonné par le serveur) ; {@code EXAM} = du tirage à la
 * correction d'un examen (heure serveur) ; {@code REVIEW} = notes de flashcards (heure serveur) ; story #157 :
 * {@code QUIZ} (quiz hebdomadaire, quiz de révision mixte), {@code GLOSSARY} (écran du glossaire), {@code PRACTICE}
 * (exercice de code) = temps actif déclaré par le navigateur, plafonné comme la lecture.
 */
public enum StudySource {
    READING, EXAM, REVIEW, QUIZ, GLOSSARY, PRACTICE
}
