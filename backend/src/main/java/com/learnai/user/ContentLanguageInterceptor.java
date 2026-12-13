package com.learnai.user;

import com.learnai.i18n.ContentLocale;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Ouvre, pour chaque requête {@code /api/**}, le contexte de langue du contenu ({@link ContentLocale}, story #128)
 * avec un fournisseur PARESSEUX ({@link ContentLanguages#resolve}) : une requête qui ne sert aucun contenu ne lit
 * pas la langue du compte. Fermé à la fin de la requête.
 */
@Component
public class ContentLanguageInterceptor implements HandlerInterceptor, WebMvcConfigurer {

    private final ContentLanguages languages;

    public ContentLanguageInterceptor(ContentLanguages languages) {
        this.languages = languages;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this).addPathPatterns("/api/**");
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        String userId = auth != null && auth.isAuthenticated() && auth.getPrincipal() instanceof String id
                && !"anonymousUser".equals(id) ? id : null;
        String acceptLanguage = request.getHeader(HttpHeaders.ACCEPT_LANGUAGE);
        String explicit = request.getHeader(com.learnai.i18n.ContentLanguage.HEADER); // story #129
        ContentLocale.open(() -> languages.resolve(userId, explicit, acceptLanguage));
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler,
                                Exception ex) {
        ContentLocale.close();
    }
}
