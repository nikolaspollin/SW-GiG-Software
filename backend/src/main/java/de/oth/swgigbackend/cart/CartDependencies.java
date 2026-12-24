package de.oth.swgigbackend.cart;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Placeholder until guest login and dining sessions (F03) are connected.
 * The cart-demo profile provides sample tables for local testing.
 */
@Configuration
class CartDependencies {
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
    Map<String, OpenTables.OpenTable> demoTables(@Value("${gig.demo.tables:2}") int count) {
        var tables = new LinkedHashMap<String, OpenTables.OpenTable>();
        for (int i = 1; i <= count; i++) {
            tables.put("demo-table-" + i, new OpenTables.OpenTable(new UUID(0, i), "Tisch " + i));
        }
        return tables;
    }

    @Bean
    @Profile("cart-demo")
    GuestSessionAccess demoGuestSessionAccess(Map<String, OpenTables.OpenTable> demoTables) {
        return token -> {
            if ("demo-closed-table".equals(token)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "The dining session is closed.");
            }
            var table = demoTables.get(token);
            if (table == null) {
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid or expired guest access.");
            }
            return new GuestSessionAccess.GuestSession(table.sessionId(), table.tableName());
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
    OpenTables demoOpenTables(Map<String, OpenTables.OpenTable> demoTables) {
        var tables = List.copyOf(demoTables.values());
        return () -> tables;
    }
}
