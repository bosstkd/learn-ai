package com.learnai.mail;

/** Contenu (en anglais) de l'alerte envoyée à l'exploitant ({@code MAIL_ALERT_TO}). Pur, testable. */
public final class OperatorAlertEmail {

    public static final String SUBJECT = "[learn AI] Email delivery alert";

    private OperatorAlertEmail() {
    }

    public static String abandoned(EmailKind kind, String recipient, int attempts, String error) {
        return """
                An email could not be delivered and has been abandoned.

                Type: %s
                Recipient: %s
                Failed attempts: %d
                Last error: %s

                Check the SMTP settings (MAIL_HOST, MAIL_USERNAME, MAIL_PASSWORD) and the backend log. The metric \
                learnai.mail.abandoned counts every abandoned email; further alerts of this kind are grouped.
                """.formatted(kind, mask(recipient), attempts, error);
    }

    /** Webhook seulement : l'email d'alerte lui-même a été abandonné (serveur SMTP probablement en panne). */
    public static String alertAbandoned(int attempts, String error) {
        return """
                An operator alert email could not be delivered either (%d failed attempt(s), last error: %s): the SMTP \
                server is probably down, so verification and password reset emails are not delivered. Check \
                MAIL_HOST, MAIL_USERNAME, MAIL_PASSWORD and the backend log.
                """.formatted(attempts, error);
    }

    public static String volumeLimitReached(long max, String window) {
        return """
                The global email limit has been reached: %d emails per %s (MAIL_VOLUME_MAX, MAIL_VOLUME_WINDOW).

                New emails (verification links, account notices) are refused until the window ends. This usually \
                means a sign-up flood spread over many addresses. The metric learnai.mail.rejected counts the \
                refused emails; further alerts of this kind are grouped.
                """.formatted(max, window);
    }

    /** {@code ada@example.com} -> {@code a***@example.com} : l'alerte n'expose pas l'adresse complète. */
    static String mask(String email) {
        if (email == null) {
            return "?";
        }
        int at = email.indexOf('@');
        return at <= 0 ? "***" : email.charAt(0) + "***" + email.substring(at);
    }
}
