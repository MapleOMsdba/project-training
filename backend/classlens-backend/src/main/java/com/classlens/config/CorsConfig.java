package com.classlens.config;

import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

/**
 * Allows the local Vue/React dev server to call /api/** with the session cookie.
 * Only /api/** is exposed to browsers; /internal/** and /receiver remain outside
 * this CORS policy. Production deployments should set explicit origin patterns.
 */
@Configuration
public class CorsConfig {

    @Bean
    public CorsConfigurationSource corsConfigurationSource(AppProperties properties) {
        CorsConfiguration configuration = new CorsConfiguration();
        String patterns = properties.getCors().getAllowedOriginPatterns();
        if (patterns != null) {
            for (String pattern : patterns.split(",")) {
                if (!pattern.isBlank()) {
                    configuration.addAllowedOriginPattern(pattern.trim());
                }
            }
        }
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("*"));
        configuration.setExposedHeaders(List.of("Set-Cookie"));
        configuration.setAllowCredentials(true);
        configuration.setMaxAge(3600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", configuration);
        return source;
    }
}
