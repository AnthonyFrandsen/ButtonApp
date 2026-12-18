package dev.practice.buttonapp.config;

import dev.practice.buttonapp.repository.AccountRepository;
import dev.practice.buttonapp.security.JwtAuthFilter;
import dev.practice.buttonapp.security.JwtService;
import dev.practice.buttonapp.security.ProblemAccessDeniedHandler;
import dev.practice.buttonapp.security.ProblemAuthenticationEntryPoint;
import dev.practice.buttonapp.store.RedisStore;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.transaction.support.TransactionTemplate;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    /**
     * Authentication is token-based and accounts are looked up by the JWT filter, so no UserDetailsService is
     * used. Declaring one stops Spring Boot from creating a default in-memory user with a generated password.
     */
    @Bean
    UserDetailsService userDetailsService() {
        return username -> {
            throw new UsernameNotFoundException("Password authentication is handled by AuthService");
        };
    }

    @Bean
    SecurityFilterChain filterChain(
            HttpSecurity http,
            JwtService jwt,
            AccountRepository accounts,
            RedisStore store,
            TransactionTemplate tx,
            AppProperties props
    ) throws Exception {
        JwtAuthFilter jwtFilter = new JwtAuthFilter(jwt, accounts, store, tx, props);
        http.csrf(AbstractHttpConfigurer::disable)
            .httpBasic(AbstractHttpConfigurer::disable)
            .formLogin(AbstractHttpConfigurer::disable)
            .logout(AbstractHttpConfigurer::disable)
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .exceptionHandling(e -> e.authenticationEntryPoint(new ProblemAuthenticationEntryPoint())
                .accessDeniedHandler(new ProblemAccessDeniedHandler())
            ).authorizeHttpRequests(a -> a
                .requestMatchers(
                    "/error",
                    "/v3/api-docs",
                    "/v3/api-docs/**",
                    "/swagger-ui.html",
                    "/swagger-ui/**"
                ).permitAll()
                .requestMatchers(HttpMethod.POST,
                    "/api/v1/auth/register",
                    "/api/v1/auth/login"
                ).permitAll()
                .requestMatchers(HttpMethod.GET,
                    "/api/v1/registrations",
                    "/api/v1/users"
                ).hasRole("ADMIN")
                .requestMatchers(HttpMethod.POST,
                    "/api/v1/registrations/*/approve",
                    "/api/v1/registrations/*/reject",
                    "/api/v1/users/*/freeze",
                    "/api/v1/users/*/unfreeze",
                    "/api/v1/me/demote"
                ).hasRole("ADMIN")
                .requestMatchers(HttpMethod.PUT,
                    "/api/v1/users/*/role",
                    "/api/v1/users/*/password"
                ).hasRole("SUPERADMIN")
                .requestMatchers("/api/v1/**").hasRole("USER")
                .anyRequest().denyAll()
            ).addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }
}
