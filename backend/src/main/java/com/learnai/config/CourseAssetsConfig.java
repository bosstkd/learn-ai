package com.learnai.config;

import java.time.Duration;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Sert les images des cours ({@code classpath:/courses/assets/}) sous {@code /api/courses/assets/}.
 * Dans le Markdown, un chemin relatif {@code assets/x.svg} est résolu par l'interface vers cette URL.
 */
@Configuration
public class CourseAssetsConfig implements WebMvcConfigurer {

    public static final String URL_PATTERN = "/api/courses/assets/**";

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler(URL_PATTERN)
                .addResourceLocations("classpath:/courses/assets/")
                .setCacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePublic());
    }
}
