package com.learnai.reminder;

import com.learnai.auth.PublicAddress;
import com.learnai.error.ApiMessage;
import com.learnai.error.SuccessCode;
import com.learnai.mail.EmailLinks;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Story #146 : désinscription des rappels SANS connexion, par le lien signé de l'email ({@link UnsubscribeTokens}).
 * <ul>
 *   <li>{@code POST /api/reminders/unsubscribe?token=} (PUBLIC, sans jeton CSRF : c'est aussi la cible de
 *   {@code List-Unsubscribe-Post: List-Unsubscribe=One-Click}, RFC 8058, envoyée par la messagerie sans cookie) =>
 *   200 {@code {code: REVIEW_REMINDERS_UNSUBSCRIBED}} (idempotent, compte disparu compris) ; jeton invalide => 400
 *   {@code REVIEW_REMINDER_UNSUBSCRIBE_INVALID} errors{token} ;</li>
 *   <li>{@code GET} même adresse (messagerie qui ouvre l'adresse de l'en-tête dans le navigateur) => 302 vers la page
 *   de confirmation {@code <base>unsubscribe?token=…[&lang=]} : un GET ne désinscrit JAMAIS (les analyseurs de liens
 *   ouvrent les URL).</li>
 * </ul>
 */
@RestController
@RequestMapping(ReviewReminderUnsubscribeController.PATH)
public class ReviewReminderUnsubscribeController {

    public static final String PATH = "/api/reminders/unsubscribe";

    private final UnsubscribeTokens tokens;
    private final ReviewReminderPreferences preferences;
    private final PublicAddress address;

    public ReviewReminderUnsubscribeController(UnsubscribeTokens tokens, ReviewReminderPreferences preferences,
                                               PublicAddress address) {
        this.tokens = tokens;
        this.preferences = preferences;
        this.address = address;
    }

    @PostMapping
    public ApiMessage unsubscribe(@RequestParam(name = "token", required = false) String token) {
        String userId = tokens.verify(token).orElseThrow(InvalidUnsubscribeTokenException::new);
        preferences.unsubscribe(userId);
        return ApiMessage.of(SuccessCode.REVIEW_REMINDERS_UNSUBSCRIBED);
    }

    @GetMapping
    public ResponseEntity<Void> confirmationPage(@RequestParam(name = "token", required = false) String token,
                                                 @RequestParam(name = EmailLinks.LANGUAGE_PARAM, required = false)
                                                 String lang) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("token", token);
        return ResponseEntity.status(HttpStatus.FOUND)
                .header(HttpHeaders.LOCATION,
                        URI.create(EmailLinks.of(address.current(), "unsubscribe", params, lang)).toString())
                .build();
    }
}
