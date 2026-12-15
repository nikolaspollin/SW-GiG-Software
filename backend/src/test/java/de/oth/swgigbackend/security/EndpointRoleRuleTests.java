package de.oth.swgigbackend.security;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import static org.assertj.core.api.Assertions.assertThat;

/** Enforces deny by default: every endpoint of the application must declare its role rule with @PreAuthorize. */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:endpoint-role-rules;DB_CLOSE_DELAY=-1")
class EndpointRoleRuleTests {
    private static final String APPLICATION_PACKAGE = "de.oth.swgigbackend";

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    RequestMappingHandlerMapping handlerMapping;

    @Test
    void everyEndpointDeclaresPreAuthorize() {
        var missing = handlerMapping.getHandlerMethods().entrySet().stream()
                // Framework endpoints such as Spring Boot's /error are not ours to annotate.
                .filter(entry -> entry.getValue().getBeanType().getPackageName().startsWith(APPLICATION_PACKAGE))
                .filter(entry -> !declaresRoleRule(entry.getValue()))
                .map(entry -> entry.getValue().getBeanType().getSimpleName() + "."
                        + entry.getValue().getMethod().getName() + " " + entry.getKey())
                .sorted()
                .toList();

        assertThat(missing)
                .as("Endpoints without @PreAuthorize on the method or the class (see docs/T01-US41-login.md)")
                .isEmpty();
    }

    private static boolean declaresRoleRule(HandlerMethod endpoint) {
        return AnnotatedElementUtils.hasAnnotation(endpoint.getMethod(), PreAuthorize.class)
                || AnnotatedElementUtils.hasAnnotation(endpoint.getBeanType(), PreAuthorize.class);
    }
}
