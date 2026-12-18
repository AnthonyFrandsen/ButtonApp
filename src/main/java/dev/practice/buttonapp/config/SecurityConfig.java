package dev.practice.buttonapp.config;

import dev.practice.buttonapp.repository.AccountRepository;
import dev.practice.buttonapp.security.JwtAuthFilter;
import dev.practice.buttonapp.security.JwtService;
import dev.practice.buttonapp.security.MaintenanceFilter;
import dev.practice.buttonapp.security.ProblemAccessDeniedHandler;
import dev.practice.buttonapp.security.ProblemAuthenticationEntryPoint;
import dev.practice.buttonapp.service.MaintenanceMode;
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
            AppProperties props,
            MaintenanceMode maintenance
    ) throws Exception {
        // Both filters are created with `new` rather than declared as @Bean/@Component on purpose: Spring Boot
        // automatically registers every Filter bean with the servlet container, so a filter bean would run a
        // second time, outside and before Spring Security, with no SecurityContext. (If a filter must be a bean,
        // turn that off with a FilterRegistrationBean whose setEnabled(false).)
        JwtAuthFilter jwtFilter = new JwtAuthFilter(jwt, accounts, store, props);
        MaintenanceFilter maintenanceFilter = new MaintenanceFilter(maintenance, props);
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
                // Rules are checked in order, so this must sit before the /api/v1/** catch-all.
                .requestMatchers("/api/v1/admin/**").hasRole("SUPERADMIN")
                .requestMatchers("/api/v1/**").hasRole("USER")
                .anyRequest().denyAll()
            ).addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class)
            // After authentication, so the filter can see whether the caller is a Superadmin.
            .addFilterAfter(maintenanceFilter, JwtAuthFilter.class);
        return http.build();
    }
}
