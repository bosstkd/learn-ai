package com.learnai.course;

import java.util.regex.Pattern;

/**
 * Story #126 : identifiant de VUE (onglet) envoyé par l'interface dans l'en-tête {@value #HEADER} (gardé par onglet
 * dans sessionStorage). Il permet au rappel « livre fermé » de savoir si la section est affichée dans un AUTRE
 * onglet. Valeur invalide ou absente => null (vue inconnue).
 */
public final class CourseViews {

    public static final String HEADER = "X-View-Id";
    private static final Pattern VALID = Pattern.compile("[A-Za-z0-9_-]{8,64}");

    private CourseViews() {
    }

    /** Identifiant de vue valide, sinon null (fonction pure). */
    public static String normalize(String raw) {
        return raw != null && VALID.matcher(raw).matches() ? raw : null;
    }
}
