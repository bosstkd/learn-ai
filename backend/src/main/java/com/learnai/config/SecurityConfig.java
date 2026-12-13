package com.learnai.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.auth.JwtService;
import com.learnai.auth.SessionBoundCsrfTokens;
import com.learnai.auth.SessionCookies;
import com.learnai.auth.SessionService;
import com.learnai.user.AdminAccounts;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.expression.WebExpressionAuthorizationManager;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.authentication.session.NullAuthenticatedSessionStrategy;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

@Configuration
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, JwtService jwtService,
                                                   SessionService sessionService, SessionCookies cookies,
                                                   SessionBoundCsrfTokens csrfTokens, AdminAccounts admins,
                                                   ObjectMapper objectMapper) throws Exception {
        return http
                // Défense en profondeur, en plus du cookie de session SameSite=Strict (ignoré par de vieux
                // navigateurs) : jeton CSRF « double submit » signé et lié à la session (SessionBoundCsrfTokens),
                // exigé sur POST/PUT/PATCH/DELETE (routes publiques comprises, login inclus). Cookie lisible
                // XSRF-TOKEN, recopié par le front dans X-XSRF-TOKEN ; un autre site ne peut ni lire le cookie ni
                // poser l'en-tête, et un cookie écrit par un sous-domaine ne porte pas la signature de la session.
                .csrf(csrf -> csrf
                        .csrfTokenRepository(csrfTokens)
                        .csrfTokenRequestHandler(csrfRequestHandler())
                        // Story #122 : PAS de CsrfAuthenticationStrategy. Sans session serveur (STATELESS), Spring
                        // la rejouait à CHAQUE requête authentifiée (GET compris) : cookie XSRF-TOKEN effacé puis
                        // réécrit avec un nouveau jeton ; une écriture partie en parallèle (juste après la
                        // connexion : tableau de bord + langue du compte) envoyait alors l'en-tête lu avant ce
                        // remplacement et le nouveau cookie => 403 puis nouvelle tentative. Le jeton n'est renouvelé
                        // qu'à l'ouverture et à la fermeture de session (AuthController : rotate).
                        .sessionAuthenticationStrategy(new NullAuthenticatedSessionStrategy())
                        // Story #146 : désinscription en un clic (RFC 8058) : POST envoyé par la messagerie, sans
                        // cookie ni en-tête ; protégé par le jeton SIGNÉ de l'URL, n'agit que sur les rappels.
                        .ignoringRequestMatchers(PathPatternRequestMatcher.withDefaults()
                                .matcher(HttpMethod.POST, UNSUBSCRIBE_PATH)))
                .httpBasic(b -> b.disable())
                .formLogin(f -> f.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.POST, "/api/auth/register", "/api/auth/login",
                                "/api/auth/logout", "/api/auth/verify-email", "/api/auth/resend-verification",
                                "/api/auth/change-password", "/api/auth/forgot-password",
                                "/api/auth/reset-password").permitAll()
                        .requestMatchers("/actuator/health", "/error").permitAll()
                        .requestMatchers(HttpMethod.GET, UNSUBSCRIBE_PATH).permitAll()
                        .requestMatchers(HttpMethod.POST, UNSUBSCRIBE_PATH).permitAll()
                        // Métriques (emails abandonnés/refusés…) : depuis le conteneur backend seulement (non relayé
                        // par Nginx) ; ex. docker compose exec backend … /actuator/metrics/learnai.mail.abandoned.
                        // Story #101 : modifications de la banque d'examen faites en base (/actuator/examedits).
                        .requestMatchers("/actuator/metrics", "/actuator/metrics/**", "/actuator/examedits")
                        .access(new WebExpressionAuthorizationManager(LOOPBACK_ONLY))
                        .requestMatchers(HttpMethod.GET, com.learnai.health.HealthController.PATH, "/api/auth/csrf",
                                "/api/auth/register-challenge")
                        .permitAll()
                        // Images des cours : chargées par des balises <img>, qui n'envoient pas le jeton.
                        .requestMatchers(HttpMethod.GET, CourseAssetsConfig.URL_PATTERN).permitAll()
                        // Story #102 : administration (banque d'examen) réservée aux comptes ADMIN_EMAILS.
                        .requestMatchers("/api/admin/**").hasRole(AdminAccounts.ROLE)
                        .anyRequest().authenticated())
                .exceptionHandling(e -> e
                        .authenticationEntryPoint(new JsonAuthenticationEntryPoint(objectMapper))
                        .accessDeniedHandler(new JsonAccessDeniedHandler(objectMapper)))
                .addFilterBefore(new JwtAuthenticationFilter(jwtService, sessionService, cookies, admins), UsernamePasswordAuthenticationFilter.class)
                .build();
    }

    /**
     * Jeton brut (comparaison en-tête = cookie), chargé à chaque requête : le cookie est posé dès la première
     * réponse de l'API (sinon via {@code GET /api/auth/csrf}).
     */
    /** Story #146 : {@code reminder.ReviewReminderUnsubscribeController#PATH} (public, sans CSRF en POST). */
    static final String UNSUBSCRIBE_PATH = "/api/reminders/unsubscribe";

    static final String LOOPBACK_ONLY = "hasIpAddress('127.0.0.1') or hasIpAddress('::1')";

    static CsrfTokenRequestAttributeHandler csrfRequestHandler() {
        CsrfTokenRequestAttributeHandler handler = new CsrfTokenRequestAttributeHandler();
        handler.setCsrfRequestAttributeName(null);
        return handler;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
