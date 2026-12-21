package com.example.app.security;

import com.example.app.common.Problems;
import com.example.app.common.RequestIdFilter;
import com.example.app.config.AppProperties;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.Arrays;
import java.util.List;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.LoggerFactory;
import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidationException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

/**
 * Stateless bearer-token security. Every route needs a valid access token except the ones listed in
 * {@code PUBLIC}; roles are checked with {@code @PreAuthorize("hasRole('admin')")} on the handler.
 */
@Configuration(proxyBeanMethods = false)
@EnableMethodSecurity
public class SecurityConfig {

    private static final String[] PUBLIC = {"/v1/auth/**", "/health/**", "/docs", "/docs/**", "/swagger-ui/**", "/error"
    };

    /**
     * Ignores the Authorization header on public routes. Without this, a client that always sends its
     * (possibly expired) access token would get 401 from /v1/auth/refresh, the one call meant to fix that.
     */
    private static BearerTokenResolver bearerTokenResolver() {
        RequestMatcher publicRoutes = new OrRequestMatcher(Arrays.stream(PUBLIC)
                .map(PathPatternRequestMatcher.withDefaults()::matcher)
                .toArray(RequestMatcher[]::new));
        DefaultBearerTokenResolver header = new DefaultBearerTokenResolver();
        return request -> publicRoutes.matches(request) ? null : header.resolve(request);
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, Problems problems) throws Exception {
        AuthenticationEntryPoint unauthorized = (request, response, ex) -> {
            response.setHeader("WWW-Authenticate", "Bearer");
            problems.write(request, response, HttpStatus.UNAUTHORIZED, codeFor(ex), detailFor(ex));
        };
        AccessDeniedHandler forbidden = (request, response, ex) ->
                problems.write(request, response, HttpStatus.FORBIDDEN, "AUTH_FORBIDDEN", "Insufficient role");

        http.csrf(AbstractHttpConfigurer::disable) // no cookies, so nothing for CSRF to protect
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth.requestMatchers(PUBLIC)
                        .permitAll()
                        // health and prometheus, served on MANAGEMENT_PORT only
                        .requestMatchers(EndpointRequest.toAnyEndpoint())
                        .permitAll()
                        .anyRequest()
                        .authenticated())
                .oauth2ResourceServer(oauth -> oauth.jwt(jwt -> jwt.jwtAuthenticationConverter(roleClaimConverter()))
                        .bearerTokenResolver(bearerTokenResolver())
                        .authenticationEntryPoint(unauthorized)
                        .accessDeniedHandler(forbidden))
                .exceptionHandling(e -> e.authenticationEntryPoint(unauthorized).accessDeniedHandler(forbidden));
        return http.build();
    }

    private static String codeFor(AuthenticationException ex) {
        if (!(ex instanceof OAuth2AuthenticationException)) { // malformed headers land here too
            return "AUTH_TOKEN_MISSING";
        }
        return isExpired(ex) ? "AUTH_TOKEN_EXPIRED" : "AUTH_TOKEN_INVALID";
    }

    private static String detailFor(AuthenticationException ex) {
        return switch (codeFor(ex)) {
            case "AUTH_TOKEN_MISSING" -> "Missing bearer token";
            case "AUTH_TOKEN_EXPIRED" -> "Access token expired";
            default -> "Invalid access token";
        };
    }

    private static boolean isExpired(Throwable ex) {
        for (Throwable t = ex; t != null; t = t.getCause()) {
            if (t instanceof JwtValidationException invalid) {
                return invalid.getErrors().stream()
                        .anyMatch(e ->
                                e.getDescription() != null && e.getDescription().contains("expired"));
            }
        }
        return false;
    }

    /** The {@code role} claim becomes the single authority ROLE_&lt;role&gt;. */
    private static JwtAuthenticationConverter roleClaimConverter() {
        JwtGrantedAuthoritiesConverter authorities = new JwtGrantedAuthoritiesConverter();
        authorities.setAuthoritiesClaimName("role");
        authorities.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(authorities);
        return converter;
    }

    /** CORS runs before the body and rate limits, so a browser can read their 413 and 429 too. */
    @Bean
    FilterRegistrationBean<CorsFilter> corsFilterRegistration(CorsConfigurationSource cors) {
        FilterRegistrationBean<CorsFilter> registration = new FilterRegistrationBean<>(new CorsFilter(cors));
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 3);
        return registration;
    }

    @Bean
    JwtEncoder jwtEncoder(AppProperties props) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(signingKey(props)));
    }

    @Bean
    JwtDecoder jwtDecoder(AppProperties props) {
        if (props.jwt().usingDevSecret()) {
            LoggerFactory.getLogger(SecurityConfig.class)
                    .warn("JWT_SECRET is not set, using the development default. Set it before deploying.");
        }
        return NimbusJwtDecoder.withSecretKey(signingKey(props))
                .macAlgorithm(MacAlgorithm.HS256)
                .build();
    }

    private static SecretKey signingKey(AppProperties props) {
        return new SecretKeySpec(props.jwt().secret().getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    /**
     * Argon2id with the OWASP minimum (19 MiB, 2 iterations, 1 lane). Parameters are stored in each
     * hash, so raising them later only affects new hashes. Input is NFKC-normalised so a Thai password
     * typed with a composed or decomposed sara am still matches.
     */
    @Bean
    PasswordEncoder passwordEncoder() {
        Argon2PasswordEncoder argon2 = new Argon2PasswordEncoder(16, 32, 1, 19 * 1024, 2);
        return new PasswordEncoder() {
            @Override
            public String encode(CharSequence raw) {
                return argon2.encode(nfkc(raw));
            }

            @Override
            public boolean matches(CharSequence raw, String encoded) {
                try {
                    return argon2.matches(nfkc(raw), encoded);
                } catch (IllegalArgumentException malformedHash) {
                    return false;
                }
            }

            @Override
            public boolean upgradeEncoding(String encoded) {
                return argon2.upgradeEncoding(encoded);
            }
        };
    }

    private static String nfkc(CharSequence raw) {
        return Normalizer.normalize(raw, Normalizer.Form.NFKC);
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource(AppProperties props) {
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        if (!props.corsOrigins().isEmpty()) {
            CorsConfiguration cors = new CorsConfiguration();
            cors.setAllowedOriginPatterns(props.corsOrigins());
            cors.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
            cors.setAllowedHeaders(List.of("*"));
            cors.setExposedHeaders(List.of(RequestIdFilter.HEADER, "Retry-After"));
            source.registerCorsConfiguration("/**", cors);
        }
        return source;
    }
}
