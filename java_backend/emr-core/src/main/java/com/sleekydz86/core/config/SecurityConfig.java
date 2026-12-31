package com.sleekydz86.core.config;

import com.sleekydz86.core.security.jwt.JwtAccessDeniedHandler;
import com.sleekydz86.core.security.jwt.JwtAuthenticationEntryPoint;
import com.sleekydz86.core.security.jwt.JwtAuthenticationFilter;
import lombok.RequiredArgsConstructor;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.util.matcher.RequestMatcher;
import java.util.Set;

import static org.springframework.security.config.Customizer.withDefaults;

@Configuration
@EnableWebSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    private final JwtAccessDeniedHandler jwtAccessDeniedHandler;
    private final JwtAuthenticationEntryPoint jwtAuthenticationEntryPoint;

    private final Environment environment;

    private static final Set<String> MANAGEMENT_PUBLIC_PATHS = Set.of("/actuator/health", "/actuator/prometheus");

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .cors(withDefaults())
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(authorize -> authorize
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers("/swagger", "/swagger-ui.html", "/swagger-ui/**",
                                "/api-docs", "/api-docs/**", "/v3/api-docs/**", "/v3/api-docs.yaml").permitAll()
                        .requestMatchers("/api/auth/register", "/api/auth/login").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/refresh", "/api/auth/password/reset-request",
                                "/api/auth/password/reset", "/api/auth/invite/check", "/api/auth/invite/email-code").permitAll()
                        .requestMatchers("/api/departments/all").permitAll()
                        .requestMatchers("/callback/**").permitAll()
                        .requestMatchers(managementEndpointMatcher(environment)).permitAll()
                        .anyRequest().authenticated()
                )
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
                .exceptionHandling(except -> except
                        .authenticationEntryPoint(jwtAuthenticationEntryPoint)
                        .accessDeniedHandler(jwtAccessDeniedHandler)
                )
                .sessionManagement(sessionManagement -> sessionManagement
                        .sessionCreationPolicy(SessionCreationPolicy.STATELESS)
                )
                .headers(headers -> headers
                        .contentSecurityPolicy(csp -> csp
                                .policyDirectives("default-src 'self'; script-src 'self' 'unsafe-inline'")
                        )
                        .frameOptions(frame -> frame.deny())
                        .httpStrictTransportSecurity(hsts -> hsts
                                .maxAgeInSeconds(31536000)
                        )
                        .xssProtection(xss -> {})
                        .contentTypeOptions(contentType -> {})
                );

        return http.build();
    }

    static RequestMatcher managementEndpointMatcher(Environment environment) {
        return request -> isManagementEndpoint(request, managementPort(environment));
    }

    private static int managementPort(Environment environment) {
        Integer actual = environment.getProperty("local.management.port", Integer.class);
        int port = actual != null && actual > 0 ? actual
                : environment.getProperty("management.server.port", Integer.class, -1);
        if (port <= 0 || port == applicationPort(environment)) {
            return -1;
        }
        return port;
    }

    private static int applicationPort(Environment environment) {
        Integer actual = environment.getProperty("local.server.port", Integer.class);
        if (actual != null && actual > 0) {
            return actual;
        }
        return environment.getProperty("server.port", Integer.class, 8080);
    }

    private static boolean isManagementEndpoint(HttpServletRequest request, int managementPort) {
        return managementPort > 0
                && request.getLocalPort() == managementPort
                && "GET".equals(request.getMethod())
                && MANAGEMENT_PUBLIC_PATHS.contains(request.getRequestURI());
    }
}

