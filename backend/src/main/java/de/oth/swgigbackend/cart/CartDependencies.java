package de.oth.swgigbackend.cart;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

/**
 * Placeholder until guest login and dining sessions (F03) are connected.
 * The cart-demo profile provides sample tables for local testing.
 */
@Configuration
class CartDependencies {
    static final UUID SESSION_ONE = UUID.fromString("00000000-0000-0000-0000-000000000001");
    static final UUID SESSION_TWO = UUID.fromString("00000000-0000-0000-0000-000000000002");

    @Bean
    @Profile("!cart-demo")
    GuestSessionAccess guestSessionAccess() {
        return token -> {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Guest session access is not connected yet.");
        };
    }

    @Bean
    @Profile("cart-demo")
    GuestSessionAccess demoGuestSessionAccess() {
        return token -> switch (token) {
            case "demo-table-1" -> new GuestSessionAccess.GuestSession(SESSION_ONE, "Tisch 1");
            case "demo-table-2" -> new GuestSessionAccess.GuestSession(SESSION_TWO, "Tisch 2");
            case "demo-closed-table" ->
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "The dining session is closed.");
            default ->
                    throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid or expired guest access.");
        };
    }

    @Bean
    @Profile("!cart-demo")
    OpenTables openTables() {
        return () -> {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Dining sessions are not connected yet.");
        };
    }

    @Bean
    @Profile("cart-demo")
    OpenTables demoOpenTables() {
        return () -> List.of(new OpenTables.OpenTable(SESSION_ONE, "Tisch 1"),
                new OpenTables.OpenTable(SESSION_TWO, "Tisch 2"));
    }
}
