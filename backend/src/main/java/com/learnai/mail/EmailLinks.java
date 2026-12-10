package com.learnai.mail;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Story #132 : générateur UNIQUE des liens d'email vers l'application (vérification, réinitialisation, et futurs
 * rappels de révision #32/#62). Le lien porte la LANGUE DU COMPTE ({@code lang=fr|en}, {@link #LANGUAGE_PARAM}) :
 * l'interface l'applique à l'arrivée (avant connexion comprise) et demande le contenu dans cette langue. Compte
 * sans langue (ou langue non prise en charge) : pas de paramètre, la résolution habituelle du navigateur s'applique.
 * Le paramètre est placé APRÈS les autres ({@code ?token=…&lang=fr}) : un jeton reste lisible jusqu'au {@code &}.
 * Fonctions pures.
 */
public final class EmailLinks {

    /** Paramètre de requête lu par le front ({@code router/index.js}). */
    public static final String LANGUAGE_PARAM = "lang";

    private EmailLinks() {
    }

    /** Langue de lien d'un compte : {@code fr} ou {@code en}, sinon null (pas de paramètre). */
    public static String language(String accountLocale) {
        if (accountLocale == null) {
            return null;
        }
        String l = accountLocale.trim().toLowerCase(Locale.ROOT);
        return l.equals("fr") || l.equals("en") ? l : null;
    }

    /**
     * Lien absolu {@code base + path ? params & lang=<langue du compte>}. {@code base} = adresse publique terminée
     * par « / » ; {@code path} relatif (sans « / » initial) ; valeurs encodées.
     */
    public static String of(String base, String path, Map<String, String> params, String accountLocale) {
        Map<String, String> all = new LinkedHashMap<>(params == null ? Map.of() : params);
        String language = language(accountLocale);
        if (language != null) {
            all.put(LANGUAGE_PARAM, language);
        }
        StringBuilder link = new StringBuilder(base == null ? "/" : base).append(path == null ? "" : path);
        String separator = link.indexOf("?") >= 0 ? "&" : "?";
        for (Map.Entry<String, String> e : all.entrySet()) {
            if (e.getValue() == null) {
                continue;
            }
            link.append(separator).append(encode(e.getKey())).append('=').append(encode(e.getValue()));
            separator = "&";
        }
        return link.toString();
    }

    /** Lien de rappel de révision des flashcards (#32/#62) : {@code reviews}, roadmap facultative. */
    public static String reviews(String base, String roadmapId, String accountLocale) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("roadmap", roadmapId);
        return of(base, "reviews", params, accountLocale);
    }

    /** Chemin de la page de désinscription (front) et préfixe de l'API qui la traite (story #146). */
    public static final String UNSUBSCRIBE_PAGE = "unsubscribe";
    public static final String UNSUBSCRIBE_API = "api/reminders/unsubscribe";

    /**
     * Story #146 : page de désinscription en un clic des rappels : {@code unsubscribe?token=<jeton signé>[&lang=]}
     * (confirmation par un bouton : un GET ne désinscrit jamais).
     */
    public static String unsubscribe(String base, String token, String accountLocale) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("token", token);
        return of(base, UNSUBSCRIBE_PAGE, params, accountLocale);
    }

    /**
     * Story #146 : adresse de l'en-tête {@code List-Unsubscribe} déduite de la page ({@link #unsubscribe}) : même
     * base et mêmes paramètres, chemin de l'API ({@code POST} = désinscription RFC 8058, {@code GET} = redirection
     * vers la page). Null si le lien est null ou n'est pas une page de désinscription. Pur.
     */
    public static String oneClickUnsubscribe(String unsubscribeLink) {
        if (unsubscribeLink == null) {
            return null;
        }
        int q = unsubscribeLink.indexOf('?');
        String path = q >= 0 ? unsubscribeLink.substring(0, q) : unsubscribeLink;
        if (!path.endsWith("/" + UNSUBSCRIBE_PAGE)) {
            return null;
        }
        return path.substring(0, path.length() - UNSUBSCRIBE_PAGE.length()) + UNSUBSCRIBE_API
                + (q >= 0 ? unsubscribeLink.substring(q) : "");
    }

    /** Lien de rappel vers un cours (#32/#62) : {@code courses/<id>}, section facultative. */
    public static String course(String base, String courseId, Integer section, String accountLocale) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("section", section == null ? null : section.toString());
        return of(base, "courses/" + encode(courseId), params, accountLocale);
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
