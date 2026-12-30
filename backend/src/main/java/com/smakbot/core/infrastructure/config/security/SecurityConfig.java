package com.smakbot.core.infrastructure.config.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.List;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    private final ChatRateLimitFilter chatRateLimitFilter;
    private final String adminOrigins;

    public SecurityConfig(
            JwtAuthenticationFilter jwtAuthenticationFilter,
            ChatRateLimitFilter chatRateLimitFilter,
            @Value("${smakbot.cors.admin-origins:*}") String adminOrigins) {
        this.jwtAuthenticationFilter = jwtAuthenticationFilter;
        this.chatRateLimitFilter = chatRateLimitFilter;
        this.adminOrigins = adminOrigins;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .csrf(AbstractHttpConfigurer::disable)
                .headers(headers -> headers
                        .contentTypeOptions(org.springframework.security.config.Customizer.withDefaults())
                        .frameOptions(HeadersConfigurer.FrameOptionsConfig::deny)
                )
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        // Autenticación: login y sonda de sesión /me son públicos; logout y change-password requieren JWT válido
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/login").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/auth/me").permitAll()
                        .requestMatchers("/api/v1/auth/**").authenticated()
                        // Widget público, storefront público (Cloudflare Pages) y webhook de WhatsApp Meta
                        .requestMatchers("/api/v1/chat/**").permitAll()
                        .requestMatchers("/api/v1/public/**").permitAll()
                        .requestMatchers("/api/v1/whatsapp/**").permitAll()
                        // Imágenes: lectura pública para WhatsApp/Web, subida protegida por JWT
                        .requestMatchers(HttpMethod.GET, "/api/v1/images/file/**").permitAll()
                        .requestMatchers("/api/v1/images/**").authenticated()
                        // Healthcheck público; resto de Actuator protegido a SUPER_ADMIN
                        .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                        .requestMatchers("/actuator/**").hasRole("SUPER_ADMIN")
                        // Documentación OpenAPI / Swagger: restringida exclusivamente a Super Admin
                        .requestMatchers("/swagger-ui/**", "/swagger-ui.html", "/v3/api-docs/**").hasRole("SUPER_ADMIN")
                        // Consola Super Admin: exclusiva para ROLE_SUPER_ADMIN
                        .requestMatchers("/api/v1/admin/super/**").hasRole("SUPER_ADMIN")
                        // Panel administrativo general: cualquier usuario autenticado (aislado por TenantSecurityContext)
                        .requestMatchers("/api/v1/admin/**").authenticated()
                        .anyRequest().authenticated()
                )
                .addFilterBefore(chatRateLimitFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration authConfig) throws Exception {
        return authConfig.getAuthenticationManager();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();

        // 1. Widget web embebido y webhooks públicos: permite cualquier origen
        CorsConfiguration publicConfig = new CorsConfiguration();
        publicConfig.setAllowedOriginPatterns(List.of("*"));
        publicConfig.setAllowedMethods(Arrays.asList("GET", "POST", "OPTIONS"));
        publicConfig.setAllowedHeaders(Arrays.asList("Content-Type", "X-Tenant-ID", "X-Session-ID", "Accept", "Origin"));
        publicConfig.setExposedHeaders(List.of("X-Session-ID"));
        publicConfig.setAllowCredentials(false);
        source.registerCorsConfiguration("/api/v1/chat/**", publicConfig);
        source.registerCorsConfiguration("/api/v1/public/**", publicConfig);
        source.registerCorsConfiguration("/api/v1/images/file/**", publicConfig);

        // 2. Panel administrativo y Auth: respeta ADMIN_ORIGINS configurado (o * si explícitamente se indica)
        CorsConfiguration adminConfig = new CorsConfiguration();
        List<String> origins = Arrays.stream(adminOrigins.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
        adminConfig.setAllowedOriginPatterns(origins.isEmpty() ? List.of("*") : origins);
        adminConfig.setAllowedMethods(Arrays.asList("GET", "POST", "PUT", "DELETE", "PATCH", "OPTIONS"));
        adminConfig.setAllowedHeaders(Arrays.asList("Authorization", "Content-Type", "X-Tenant-ID", "X-Session-ID", "Accept", "Origin"));
        adminConfig.setExposedHeaders(List.of("Authorization"));
        adminConfig.setAllowCredentials(true);
        source.registerCorsConfiguration("/**", adminConfig);

        return source;
    }
}
