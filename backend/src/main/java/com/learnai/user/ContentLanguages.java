package com.learnai.user;

import com.learnai.i18n.ContentLanguage;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Component;

/**
 * Langue du CONTENU servi à un apprenant (story #128) : langue du COMPTE ({@link User#getLocale()}, story #116),
 * puis {@code Accept-Language}, puis anglais ({@link ContentLanguage#resolve}). La langue du compte est lue par
 * projection et gardée {@code CONTENT_LOCALE_CACHE_TTL} (PT30S, PT0S = lecture à chaque fois) ; une modification par
 * {@link UserLocales#update} sur cette instance vide l'entrée.
 */
@Component
public class ContentLanguages {

    private static final int MAX_CACHED = 10_000;

    private final MongoTemplate mongo;
    private final Clock clock;
    private final Duration cacheTtl;
    private final Map<String, Cached> cache = new ConcurrentHashMap<>();

    private record Cached(String locale, Instant loadedAt) {
    }

    public ContentLanguages(MongoTemplate mongo, Clock clock,
                            @Value("${app.content.locale-cache-ttl:PT30S}") Duration cacheTtl) {
        if (cacheTtl == null || cacheTtl.isNegative()) {
            throw new IllegalArgumentException("app.content.locale-cache-ttl must be zero or positive");
        }
        this.mongo = mongo;
        this.clock = clock;
        this.cacheTtl = cacheTtl;
    }

    /** Langue du contenu pour {@code userId} ({@code null} = visiteur) et l'en-tête {@code Accept-Language}. */
    public ContentLanguage resolve(String userId, String acceptLanguage) {
        return resolve(userId, null, acceptLanguage);
    }

    /**
     * Story #129 : langue explicite de l'interface ({@code X-Content-Language}) prioritaire : le compte n'est pas
     * lu quand elle est prise en charge (changement de langue suivi immédiatement, sans attendre l'enregistrement du
     * profil ni le cache).
     */
    public ContentLanguage resolve(String userId, String explicit, String acceptLanguage) {
        if (ContentLanguage.parse(explicit).isPresent()) {
            return ContentLanguage.resolve(explicit, null, acceptLanguage);
        }
        return ContentLanguage.resolve(null, userId == null ? null : accountLocale(userId), acceptLanguage);
    }

    /** Langue enregistrée du compte ({@code null} : aucune, ou compte inconnu). */
    public String accountLocale(String userId) {
        Instant now = clock.instant();
        Cached cached = cache.get(userId);
        if (cached != null && !cacheTtl.isZero() && cached.loadedAt().plus(cacheTtl).isAfter(now)) {
            return cached.locale();
        }
        Query query = Query.query(Criteria.where("_id").is(userId));
        query.fields().include("locale");
        User user = mongo.findOne(query, User.class);
        String locale = user == null ? null : user.getLocale();
        if (!cacheTtl.isZero()) {
            if (cache.size() >= MAX_CACHED) {
                cache.clear();
            }
            cache.put(userId, new Cached(locale, now));
        }
        return locale;
    }

    /** Oublie la langue gardée de {@code userId} (modifiée). */
    public void forget(String userId) {
        cache.remove(userId);
    }

    public void clearCache() {
        cache.clear();
    }
}
