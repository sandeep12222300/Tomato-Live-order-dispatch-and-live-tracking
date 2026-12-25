package com.tomatolive.auth.infrastructure.security;

import com.tomatolive.auth.application.port.PasswordHasher;
import com.tomatolive.auth.application.port.TokenPort;
import com.tomatolive.auth.application.port.UserRepository;
import com.tomatolive.auth.application.service.AuthService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * Stateless JWT security configuration enforcing role-based access control.
 * CSRF, form login, and HTTP Basic are disabled because the API uses Bearer JWTs.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    private static final String[] PUBLIC_PATHS = {
            "/api/v1/auth/register",
            "/api/v1/auth/login",
            "/api/payments/webhook",
            "/actuator/health",
            "/actuator/health/**",
            "/actuator/info",
            "/docs",
            "/docs/**",
            "/v3/api-docs/**",
            "/swagger-ui.html",
            "/swagger-ui/**"
    };

    private final TokenPort tokenPort;
    private final RestAuthenticationEntryPoint authenticationEntryPoint;
    private final RestAccessDeniedHandler accessDeniedHandler;
    private final boolean evalActorsEnabled;

    public SecurityConfig(TokenPort tokenPort,
                          RestAuthenticationEntryPoint authenticationEntryPoint,
                          RestAccessDeniedHandler accessDeniedHandler,
                          @Value("${tomatolive.eval.actors-enabled:false}") boolean evalActorsEnabled) {
        this.tokenPort = tokenPort;
        this.authenticationEntryPoint = authenticationEntryPoint;
        this.accessDeniedHandler = accessDeniedHandler;
        this.evalActorsEnabled = evalActorsEnabled;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        return http
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .authorizeHttpRequests(auth -> {
                    if (evalActorsEnabled) {
                        auth.requestMatchers(HttpMethod.POST, "/api/eval/actors").permitAll();
                    } else {
                        auth.requestMatchers("/api/eval/**").denyAll();
                    }
                    auth
                            .requestMatchers(PUBLIC_PATHS).permitAll()
                            .requestMatchers("/api/v1/auth/me").authenticated()
                            .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                            .requestMatchers(HttpMethod.POST, "/api/customers").hasRole("CUSTOMER")
                            .requestMatchers(HttpMethod.POST, "/api/restaurants").hasAnyRole("RESTAURANT", "ADMIN")
                            .requestMatchers(HttpMethod.POST, "/api/riders").hasRole("RIDER")
                            .requestMatchers("/api/v1/customers/**").hasAnyRole("CUSTOMER", "ADMIN")
                            .requestMatchers(HttpMethod.POST, "/api/riders/*/location").hasRole("RIDER")
                            .requestMatchers(HttpMethod.GET, "/api/riders/*/offers").hasRole("RIDER")
                            .requestMatchers(HttpMethod.POST, "/api/riders/*/offers/*/accept").hasRole("RIDER")
                            .requestMatchers("/api/v1/riders/**").hasAnyRole("RIDER", "ADMIN")
                            .requestMatchers("/api/v1/dispatch/**").hasAnyRole("RIDER", "ADMIN")
                            .requestMatchers(HttpMethod.GET, "/api/v1/restaurants")
                            .hasAnyRole("CUSTOMER", "RESTAURANT", "ADMIN")
                            .requestMatchers("/api/v1/restaurants/**").hasAnyRole("RESTAURANT", "ADMIN")
                            .requestMatchers(HttpMethod.POST, "/api/orders").hasRole("CUSTOMER")
                            .requestMatchers("/api/orders/**").hasAnyRole("CUSTOMER", "RESTAURANT", "RIDER", "ADMIN")
                            .requestMatchers("/api/v1/orders/**").hasAnyRole("CUSTOMER", "RESTAURANT", "ADMIN")
                            .requestMatchers("/api/v1/payments/**").hasAnyRole("CUSTOMER", "ADMIN")
                            .requestMatchers("/api/v1/tracking/**").hasAnyRole("CUSTOMER", "RIDER", "ADMIN")
                            .requestMatchers(HttpMethod.POST, "/api/support/ask").hasAnyRole("CUSTOMER", "ADMIN")
                            .requestMatchers("/api/v1/support/**")
                            .hasAnyRole("CUSTOMER", "RESTAURANT", "RIDER", "ADMIN")
                            .anyRequest().authenticated();
                })
                .addFilterBefore(new JwtAuthenticationFilter(tokenPort),
                        UsernamePasswordAuthenticationFilter.class)
                .build();
    }

    @Bean
    public static PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public AuthService authService(UserRepository userRepository,
                                   PasswordHasher passwordHasher,
                                   TokenPort tokenPort) {
        return new AuthService(userRepository, passwordHasher, tokenPort);
    }
}
