package com.pafpl.qc.config;

import com.pafpl.qc.security.JwtAuthFilter;
import com.pafpl.qc.security.UserDetailsServiceImpl;
import com.pafpl.qc.monitoring.ErrorMetrics;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

/**
 * Who may do what:
 * DEV_ADMIN — creates organizations (/api/dev/**) and works in any of them as its admin (X-Org-Id header);
 * SUPPORT — works in any organization (X-Org-Id header): resets passwords and records, edits, submits, reopens and deletes reports;
 * ADMIN — everything in their organization, including Settings and users (/api/admin/**) and reopening submitted reports;
 * QC_SUPERVISOR — record, edit and submit reports;
 * VIEWER — read reports, dashboards and exports only.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    private final JwtAuthFilter jwtAuthFilter;
    private final UserDetailsServiceImpl userDetailsService;
    private final ErrorMetrics errors;

    @Value("${app.cors.allowed-origins:http://localhost:5174}")
    private String allowedOrigins;

    public SecurityConfig(JwtAuthFilter jwtAuthFilter, UserDetailsServiceImpl userDetailsService, ErrorMetrics errors) {
        this.errors = errors;
        this.jwtAuthFilter = jwtAuthFilter;
        this.userDetailsService = userDetailsService;
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        String[] reportPaths = {"/api/rice-reports/**", "/api/dryer-reports/**"};
        http
            .csrf(AbstractHttpConfigurer::disable)
            .cors(cors -> cors.configurationSource(corsConfigurationSource()))
            .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            // Not signed in -> 401 (the UI then shows the sign-in page); signed in but not allowed -> 403.
            .exceptionHandling(ex -> ex
                .authenticationEntryPoint((req, res, e) -> {
                    errors.record(req, 401, "NotSignedIn", "Please sign in to continue");
                    json(res, 401, "Please sign in to continue");
                })
                .accessDeniedHandler((req, res, e) -> {
                    errors.record(req, 403, "AccessDenied", "Role not allowed");
                    json(res, 403, "You do not have permission to do this");
                }))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/api/auth/login").permitAll()
                .requestMatchers("/swagger-ui/**", "/swagger-ui.html", "/v3/api-docs/**").permitAll()
                // Health (incl. liveness/readiness), version and Prometheus metrics, for probes and monitoring; no other
                // actuator endpoint is exposed. Not public: nginx passes only /api to the backend.
                .requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/**", "/actuator/info", "/actuator/version",
                        "/actuator/prometheus", "/actuator/metrics", "/actuator/metrics/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/dev/orgs").hasAnyRole("DEV_ADMIN", "SUPPORT")
                .requestMatchers("/api/dev/**").hasRole("DEV_ADMIN")
                // Units, lines, varieties and sample sources: also the organization's own admins (Settings, since 25 Dec 2026). Processes: support only.
                .requestMatchers("/api/catalog/units", "/api/catalog/units/**", "/api/catalog/lines", "/api/catalog/lines/**",
                        "/api/catalog/varieties", "/api/catalog/varieties/**", "/api/catalog/sources", "/api/catalog/sources/**").hasAnyRole("ADMIN", "DEV_ADMIN", "SUPPORT")
                .requestMatchers("/api/catalog/**").hasAnyRole("DEV_ADMIN", "SUPPORT")
                // Users of an organization: its admins, support and dev admins (each only for the roles below their own).
                .requestMatchers("/api/admin/users", "/api/admin/users/**").hasAnyRole("ADMIN", "DEV_ADMIN", "SUPPORT")
                .requestMatchers("/api/admin/**").hasAnyRole("ADMIN", "DEV_ADMIN")
                .requestMatchers(HttpMethod.GET, "/api/samples", "/api/samples/**").authenticated()
                .requestMatchers("/api/samples", "/api/samples/**").hasAnyRole("DEV_ADMIN", "SUPPORT", "ADMIN", "QC_SUPERVISOR", "SAMPLE_COLLECTOR")
                .requestMatchers(HttpMethod.GET, reportPaths).authenticated()
                .requestMatchers(reportPaths).hasAnyRole("DEV_ADMIN", "SUPPORT", "ADMIN", "QC_SUPERVISOR")
                .anyRequest().authenticated()
            )
            .authenticationProvider(authenticationProvider())
            .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    private static void json(jakarta.servlet.http.HttpServletResponse res, int status, String message) throws java.io.IOException {
        res.setStatus(status);
        res.setContentType("application/json");
        res.getWriter().write("{\"error\":\"" + message + "\"}");
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(List.of(allowedOrigins.split(",")));
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("*"));
        config.setExposedHeaders(List.of("Content-Disposition"));
        config.setAllowCredentials(true);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }

    @Bean
    public AuthenticationProvider authenticationProvider() {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider();
        provider.setUserDetailsService(userDetailsService);
        provider.setPasswordEncoder(passwordEncoder());
        return provider;
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration config) throws Exception {
        return config.getAuthenticationManager();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
