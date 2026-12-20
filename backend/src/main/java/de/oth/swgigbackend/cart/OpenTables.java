package de.oth.swgigbackend.cart;

import java.util.List;
import java.util.UUID;

/**
 * Tables with an open dining session, for service staff who order on behalf of guests.
 * Will be backed by the dining sessions (F03) once they exist.
 */
public interface OpenTables {
    List<OpenTable> findAll();

    record OpenTable(UUID sessionId, String tableName) {}
}
