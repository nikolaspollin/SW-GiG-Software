package de.oth.swgigbackend.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;

/** Defines who may call which API paths and how staff sign in and out with a server session. */
@Configuration
@EnableWebSecurity
public class SecurityConfiguration {
    private static final String[] MANAGEMENT_PATHS = {
            "/menus/**", "/categories/**", "/preparation-stations/**", "/station-routing-rules/**"
    };

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
                // Angular reads the token from the XSRF-TOKEN cookie and sends it back as a header.
                // The cookie path is "/" because Angular pages live outside the /api context path.
                .csrf(csrf -> csrf.spa().csrfTokenRepository(csrfCookieRepository()))
                .addFilterAfter(new CsrfCookieFilter(), BasicAuthenticationFilter.class)
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/error").permitAll()
                        .requestMatchers("/staff/**").hasRole("MANAGER")
                        .requestMatchers(HttpMethod.GET, MANAGEMENT_PATHS).authenticated()
                        .requestMatchers(MANAGEMENT_PATHS).hasRole("MANAGER")
                        .anyRequest().authenticated())
                .formLogin(form -> form
                        .loginProcessingUrl("/auth/login")
                        .usernameParameter("email")
                        .successHandler((request, response, authentication) ->
                                response.setStatus(HttpStatus.NO_CONTENT.value()))
                        // The same answer for unknown emails, wrong passwords and inactive accounts.
                        .failureHandler((request, response, exception) ->
                                response.setStatus(HttpStatus.UNAUTHORIZED.value()))
                        .permitAll())
                .logout(logout -> logout
                        .logoutUrl("/auth/logout")
                        .logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT))
                        .invalidateHttpSession(true)
                        .deleteCookies("JSESSIONID"))
                // The SPA shows its own login screen, so the API answers 401 instead of redirecting.
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                // Without redirects there is nothing to remember, so anonymous calls need no session.
                .requestCache(cache -> cache.disable());
        return http.build();
    }

    private CookieCsrfTokenRepository csrfCookieRepository() {
        var repository = CookieCsrfTokenRepository.withHttpOnlyFalse();
        repository.setCookieCustomizer(cookie -> cookie.path("/"));
        return repository;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
