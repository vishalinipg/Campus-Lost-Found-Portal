package com.example.campus_lost_and_found_backend.config;

import com.example.campus_lost_and_found_backend.security.JwtAuthenticationFilter;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.security.web.header.writers.StaticHeadersWriter;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtFilter;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Value("${app.cors.allowed-origins:http://localhost:8095,http://127.0.0.1:8095,https://localhost:8095}")
    private String allowedOriginsRaw;

    @Value("${app.security.force-https:false}")
    private boolean forceHttps;

    public SecurityConfig(JwtAuthenticationFilter jwtFilter) {
        this.jwtFilter = jwtFilter;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public UserDetailsService userDetailsService() {
        return username -> {
            throw new UsernameNotFoundException("Stateless JWT authentication only");
        };
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        List<String> origins = Arrays.stream(allowedOriginsRaw.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
        config.setAllowedOrigins(origins.isEmpty() ? List.of("http://localhost:8095") : origins);
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("Authorization", "Content-Type", "Accept", "Origin"));
        config.setAllowCredentials(false);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        if (forceHttps) {
            http.redirectToHttps(Customizer.withDefaults());
        }
        http
            .csrf(csrf -> csrf.disable())
            .cors(cors -> cors.configurationSource(corsConfigurationSource()))
            .headers(h -> h
                .contentTypeOptions(Customizer.withDefaults())
                .frameOptions(f -> f.deny())
                .referrerPolicy(r -> r.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
                .httpStrictTransportSecurity(hsts -> hsts.includeSubDomains(true).maxAgeInSeconds(31536000))
                .contentSecurityPolicy(csp -> csp.policyDirectives(
                    "default-src 'self'; " +
                    "script-src 'self' https://unpkg.com https://cdn.jsdelivr.net; " +
                    "style-src 'self' 'unsafe-inline' https://unpkg.com; " +
                    "img-src 'self' data: blob: https://*.tile.openstreetmap.org https:; " +
                    "connect-src 'self' ws: wss: https://*.tile.openstreetmap.org; " +
                    "font-src 'self' data:; " +
                    "object-src 'none'; " +
                    "base-uri 'self'; " +
                    "frame-ancestors 'none'; " +
                    "form-action 'self'"
                ))
                .addHeaderWriter(new StaticHeadersWriter(
                    "Permissions-Policy", "camera=(), microphone=(), payment=(), usb=(), geolocation=(self)"
                ))
            )
            .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .exceptionHandling(ex -> ex
                .authenticationEntryPoint((req, res, authEx) -> writeJsonError(res, 401, "Authentication required"))
                .accessDeniedHandler((req, res, deniedEx) -> writeJsonError(res, 403, "Admin or owner permission required"))
            )
            .authorizeHttpRequests(auth -> auth
                // Static assets & SPA entry points
                .requestMatchers(
                    "/", "/index.html", "/admin.html", "/favicon.ico",
                    "/css/**", "/js/**", "/images/**", "/assets/**", "/uploads/**",
                    "/ws-chat/**", "/actuator/health", "/actuator/info"
                ).permitAll()

                // Public auth endpoints (me, profile, change-password require authenticated JWT)
                .requestMatchers(HttpMethod.POST,
                    "/auth/signup", "/auth/login", "/auth/forgot-password", "/auth/reset-password",
                    "/api/auth/signup", "/api/auth/login", "/api/auth/forgot-password", "/api/auth/reset-password"
                ).permitAll()

                // Public read endpoints for discovery feed & campus zones
                .requestMatchers(HttpMethod.GET,
                    "/items", "/items/{id}", "/items/{id}/matches", "/items/stats", "/items/zones", "/items/leaderboard",
                    "/api/items", "/api/items/{id}", "/api/items/{id}/matches", "/api/items/stats", "/api/items/leaderboard",
                    "/api/campus/**"
                ).permitAll()

                // Admin endpoints strictly require ADMIN role
                .requestMatchers("/admin/**", "/api/admin/**").hasRole("ADMIN")

                // Everything else requires valid JWT
                .anyRequest().authenticated()
            )
            .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class)
            .formLogin(form -> form.disable())
            .httpBasic(basic -> basic.disable());

        return http.build();
    }

    private static void writeJsonError(HttpServletResponse res, int status, String message) throws java.io.IOException {
        res.setStatus(status);
        res.setContentType(MediaType.APPLICATION_JSON_VALUE);
        res.getWriter().write(MAPPER.writeValueAsString(Map.of(
                "error", message,
                "status", status,
                "timestamp", Instant.now().toString()
        )));
    }
}
