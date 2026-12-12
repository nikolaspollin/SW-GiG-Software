package de.oth.swgigbackend.security;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithMockUser;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** Runs every MockMvc request of a test class as a signed-in manager with a valid CSRF token. */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@WithMockUser(username = "manager-test", roles = "MANAGER")
@Import(WithManagerSession.CsrfForEveryRequest.class)
public @interface WithManagerSession {

    @TestConfiguration
    class CsrfForEveryRequest {
        @Bean
        MockMvcBuilderCustomizer csrfForEveryRequest() {
            return builder -> builder.defaultRequest(get("/").with(csrf()));
        }
    }
}
