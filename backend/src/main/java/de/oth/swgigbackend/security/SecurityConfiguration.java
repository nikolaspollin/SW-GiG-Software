package de.oth.swgigbackend.security;

import de.oth.swgigbackend.staff.persistence.StaffRepository;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;

/** Requires a signed-in staff member for every API call except guest and invitation paths and defines how staff sign in and out with a server session. */
@Configuration
@EnableWebSecurity
// Role rules live next to the endpoints as @PreAuthorize, so each feature maintains its own.
@EnableMethodSecurity
public class SecurityConfiguration {
    // Guests are not signed in. Their endpoints check the table access token from the Authorization header themselves.
    private static final String[] GUEST_PATHS = {"/order-drafts/**", "/orders/**", "/feedback/**"};
    // Invited staff have no password yet; the endpoint checks the invitation token from the request body itself.
    private static final String INVITATION_PATHS = "/invitations/**";

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http, StaffRepository staffRepository) throws Exception {
        http
                // Angular reads the token from the XSRF-TOKEN cookie and sends it back as a header.
                // The cookie path is "/" because Angular pages live outside the /api context path.
                // Guest paths are exempt: browsers never attach the Authorization header on their own.
                .csrf(csrf -> csrf.spa().csrfTokenRepository(csrfCookieRepository()).ignoringRequestMatchers(GUEST_PATHS))
                .addFilterAfter(new CsrfCookieFilter(), BasicAuthenticationFilter.class)
                // Runs before the role checks, so they already see the current roles from the database.
                .addFilterBefore(new ActiveStaffFilter(staffRepository), AuthorizationFilter.class)
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/error").permitAll()
                        .requestMatchers(HttpMethod.GET, "/guest/menu").permitAll()
                        .requestMatchers(GUEST_PATHS).permitAll()
                        .requestMatchers(INVITATION_PATHS).permitAll()
                        // Safe default: an endpoint without @PreAuthorize is still closed to anonymous calls.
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
