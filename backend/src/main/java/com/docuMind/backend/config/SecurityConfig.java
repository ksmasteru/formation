/*
Wire Everything Together (Security Configuration)Create 
your configuration class to link the filters, encode passwords via BCrypt,
 and protect/permit specific API routes */


package com.docuMind.backend.config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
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

import com.docuMind.backend.security.JwtAuthenticationFilter;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthFilter;

    @Value("${app.cors.frontend-url:}")
    private String frontendUrl;

    public SecurityConfig(JwtAuthenticationFilter jwtAuthFilter) {
        this.jwtAuthFilter = jwtAuthFilter;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                        // 1. Tell Spring Security to use the corsConfigurationSource bean defined below
            .cors(cors -> cors.configurationSource(corsConfigurationSource()))
            .csrf(AbstractHttpConfigurer::disable) // Disable CSRF since JWT is stateless
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/error").permitAll()              // Allow Tomcat's internal error dispatch
                .requestMatchers("/api/auth/**").permitAll()        // Allow registration/login endpoints
                .requestMatchers("/api/admin/**").hasRole("SUPER_ADMIN")  // the platform owner only
                .requestMatchers("/actuator/**").permitAll() // should be Admin
                .anyRequest().authenticated()                       // Protect everything else
            )
            .sessionManagement(session -> session
                .sessionCreationPolicy(SessionCreationPolicy.STATELESS) // No HTTP sessions
            )
            // JwtAuthenticationFilter only sets the ThreadLocal SecurityContext; without this,
            // it isn't persisted anywhere, so streaming/async responses (e.g. AskController)
            // lose authentication on the async re-dispatch and get denied.
            .securityContext(securityContext -> securityContext.requireExplicitSave(false))
            .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class); // Hook up JWT Filter

        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        
        // Exact React origins (DO NOT use "*" if allowCredentials is true): the Vite dev server, and
        // `npm run demo` (the production build served by vite preview). Both proxy /api here with
        // the browser's Origin header, so an origin missing here gets a 403 with no body on login.
        List<String> allowedOrigins = new ArrayList<>(List.of(
            "http://localhost:5273",
            "http://localhost:4273"
        ));
        if (frontendUrl != null && !frontendUrl.isBlank()) {
            allowedOrigins.add(frontendUrl);
        }
        configuration.setAllowedOrigins(allowedOrigins);
        
        // Explicitly list all allowed HTTP methods
        configuration.setAllowedMethods(Arrays.asList("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        
        // Allow all standard headers (Authorization, Content-Type, etc.)
        configuration.setAllowedHeaders(List.of("*"));
        
        // Crucial for reading/writing tokens or session metadata
        configuration.setAllowCredentials(true); 

        // Apply this policy globally across all application paths
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration config) throws Exception {
        return config.getAuthenticationManager();
    }
}
