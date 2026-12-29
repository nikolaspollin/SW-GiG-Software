# F02 / US03 – Räume und Tische verwalten

Die Leitung pflegt die Räume des Restaurants (z. B. Saal, Terrasse) und die Tische darin. Jeder Tisch gehört zu genau einem Raum und hat eine Bezeichnung, eine Anzahl Plätze und einen Aktiv-Status. Die Tische sind die Grundlage für die QR-Zugänge (US05), die Tischsitzungen (US06) und die Belegungsansicht (US04).

## Datenmodell

```mermaid
classDiagram
    Room "1" <-- "0..*" DiningTable : room
    class Room {
        UUID id
        String name
        String description
        boolean active
    }
    class DiningTable {
        UUID id
        String label
        int capacity
        boolean active
    }
```

`DiningTable` besitzt die Beziehung (Spalte `room_id`, `@ManyToOne`), `Room` liest sie nur (`@OneToMany(mappedBy = "room")`). Die Entity heißt nicht `Table`, weil `TABLE` in SQL ein reserviertes Wort ist. Beide Entities haben `@Version` für optimistisches Locking.

## REST-API

Lesen dürfen alle Angemeldeten (der Service braucht die Tische später für die Belegung), ändern nur `MANAGER` (`@PreAuthorize` an der Klasse, lesende Methoden mit `isAuthenticated()`).

**Räume** `/api/rooms`

| Methode | Pfad | Ergebnis |
|---------|------|----------|
| `GET` | `/api/rooms?active=` | alle Räume, sortiert nach Name, mit Anzahl aktiver Tische (`activeTables`) |
| `GET` | `/api/rooms/{roomId}` | ein Raum |
| `POST` | `/api/rooms` | anlegen → `201` mit `Location`-Header |
| `PUT` | `/api/rooms/{roomId}` | bearbeiten |
| `DELETE` | `/api/rooms/{roomId}` | stilllegen → `204` (es wird nichts gelöscht) |

**Tische eines Raums** `/api/rooms/{roomId}/tables` (die 1:N-Beziehung steht in der URL)

| Methode | Pfad | Ergebnis |
|---------|------|----------|
| `GET` | `/api/rooms/{roomId}/tables` | alle Tische des Raums, sortiert nach Bezeichnung |
| `GET` | `/api/rooms/{roomId}/tables/{tableId}` | ein Tisch (`404`, wenn er zu einem anderen Raum gehört) |
| `POST` | `/api/rooms/{roomId}/tables` | anlegen → `201` mit `Location`-Header |
| `PUT` | `/api/rooms/{roomId}/tables/{tableId}` | bearbeiten (der Raum bleibt) |
| `DELETE` | `/api/rooms/{roomId}/tables/{tableId}` | stilllegen → `204` |

**Suche über alle Tische** `GET /api/tables?roomId=&minCapacity=&active=&page=&size=`: Seite (`PagedModel`), sortiert nach Bezeichnung. Alle Parameter sind optional, `minCapacity` ab 1, `size` 1 bis 50 (Standard 20).

Beispiele:

```json
POST /api/rooms
{ "name": "Terrasse", "description": "Draußen, nur im Sommer", "active": true }

POST /api/rooms/{roomId}/tables
{ "label": "T1", "capacity": 4, "active": true }
```

Antwort eines Tisches: `id`, `roomId`, `roomName`, `label`, `capacity`, `active`.

## Regeln

| Fall | Antwort |
|------|---------|
| Raumname schon vergeben (Groß-/Kleinschreibung egal) | `409` |
| Bezeichnung im selben Raum schon vergeben (Groß-/Kleinschreibung egal); in einem anderen Raum ist sie erlaubt | `409` |
| leerer Name / leere Bezeichnung, Name über 80, Bezeichnung über 20 Zeichen, Plätze nicht zwischen 1 und 20 | `400` |
| Raum stilllegen, solange er aktive Tische hat | `409` |
| neuen Tisch in einem stillgelegten Raum anlegen oder dort einen Tisch reaktivieren | `409` |
| Tisch mit offener Sitzung stilllegen | `409` (Prüfung kommt mit US06, siehe unten) |
| Raum oder Tisch nicht gefunden | `404` |

Fehler kommen als `ProblemDetail` mit deutschem `detail`-Text.

**Stilllegen statt löschen:** Später hängen Sitzungen, Bestellungen und Rechnungen an einem Tisch. Ein stillgelegter Tisch bleibt deshalb in der Datenbank und kann über `PUT` mit `"active": true` wieder aktiviert werden. Ein Raum lässt sich erst stilllegen, wenn keiner seiner Tische mehr aktiv ist, damit kein Gast an einem Tisch in einem geschlossenen Raum landet.

**Gleichzeitige Änderungen:** Anlegen, Reaktivieren und Stilllegen sperren vorher die Zeile des Raums (`PESSIMISTIC_WRITE`). „Raum stilllegen“ und „Tisch im selben Raum anlegen“ laufen dadurch nacheinander, und es entsteht kein aktiver Tisch in einem stillgelegten Raum. Das gilt auch für zwei gleiche Bezeichnungen im selben Raum: Die zweite Anfrage wartet und bekommt dann `409`.

Beim Anlegen eines Raums gibt es noch keine Zeile zum Sperren. Deshalb speichert `Room` den Namen zusätzlich in Kleinbuchstaben (`name_key`), und darauf liegt der Unique-Constraint `uk_room_name`. So lehnt die Datenbank auch „saal“ neben „Saal“ ab, wenn beide Anfragen gleichzeitig kommen (`409`).

**Für US06 (Sitzungen):** `DiningTableService.hasOpenSession` gibt im Moment immer `false` zurück. Dort wird die Prüfung „Tisch hat eine offene Sitzung“ ergänzt, dann greift die Regel beim Stilllegen automatisch.

## Aufbau

```mermaid
flowchart LR
    UI["Angular: floor-page, room-editor, table-editor"] -->|"/api/rooms, /api/rooms/{id}/tables, /api/tables"| C[RoomController / DiningTableController]
    C --> RS[RoomService]
    C --> TS[DiningTableService]
    RS --> RR[RoomRepository]
    RS --> TR[DiningTableRepository]
    TS --> TR
    TS --> RR
    C -.Exceptions.-> E[FloorErrorHandler]
```

- **Backend** (`floor/`): `domain/` (`Room`, `DiningTable`), `persistence/` (Suche mit optionalen Filtern, Raum-Sperre), `application/` (`RoomService`, `DiningTableService`, Exceptions), `api/` (zwei Controller, Request-/Response-Records, `FloorErrorHandler`).
- **Frontend** (`frontend/src/app/floor/`): Seite `/admin/floor` (Link „Räume“, nur Leitung). Oben die Räume als Karten mit Anzahl aktiver Tische, darunter die Tischsuche (Raum, Mindestzahl Plätze, Status) mit Seitenwechsel. „Tische“ auf einer Raumkarte filtert die Suche auf diesen Raum. Formulare für Raum und Tisch, Rückfrage beim Stilllegen über den gemeinsamen `DeleteDialog`.

## Tests

- `FloorControllerTests`: HTTP-Integrationstests (eigene In-Memory-DB): Anlegen mit `Location`, Duplikate, Validierung, Tische nur über den eigenen Raum, Suche mit Pagination, Stilllegen und Reaktivieren, Rechte (Service liest, ändert nicht; anonym `401`).
- `floor-page.spec.ts`, `table-editor.spec.ts`: Angular-Unit-Tests.
- `e2e/floor.spec.ts`: kompletter Ablauf im Browser inkl. AXE-Prüfung und Handy-Breite.
