# F03 / US05 + US06 – QR-Zugang und Tischsitzungen

Der Service platziert Gäste an einem Tisch und eröffnet damit eine **Tischsitzung** (US06). Dabei entsteht automatisch ein **QR-Code nur für diesen Besuch** (US05). Der Service zeigt ihn den Gästen (gedacht: Bildschirm am Tisch; im Projekt: auf dem Gerät des Service oder als Zettel). Gäste scannen ihn und bestellen damit für ihren Tisch. Endet die Sitzung, gilt der Code nicht mehr. Ein abfotografierter Code eines früheren Besuchs kann deshalb nie auf die Rechnung der nächsten Gäste bestellen. Tische und Räume kommen aus F02 / US03.

## Datenmodell

```mermaid
classDiagram
    Room "1" <-- "0..*" DiningTable : room
    DiningTable "1" <-- "0..*" DiningSession : table
    DiningSession "1" <-- "1..*" TableAccessToken : session
    class DiningSession {
        UUID id
        int guestCount
        Instant openedAt
        Instant endedAt
        Status status
    }
    class TableAccessToken {
        UUID id
        String value
        Instant createdAt
        Instant revokedAt
    }
```

- `DiningSession` besitzt die Beziehung zum Tisch (`@ManyToOne`, Spalte `table_id`), `TableAccessToken` die Beziehung zur Sitzung (Spalte `session_id`). Tisch und Sitzung kennen sie nicht, damit F02 nicht von F03 abhängt. Über die Sitzung gehört jeder Code zu genau einem Tisch (Tisch → Sitzungen → Codes, jeweils 1:N).
- Status einer Sitzung: `OPEN`, `CLOSED` (normaler Besuch) oder `CANCELLED` (versehentlich eröffnet).
- Der Zustand eines Tokens wird nicht gespeichert, sondern berechnet: `REVOKED`, wenn `revokedAt` gesetzt ist, `EXPIRED`, wenn seine Sitzung nicht mehr offen ist, sonst `ACTIVE`. Ein Code läuft so mit dem Ende des Besuchs ab, ohne dass jemand etwas ändern muss.
- Beide Entities haben `@Version` für optimistisches Locking.

## REST-API Tischsitzungen (US06)

Nur `SERVICE` und `MANAGER` (`@PreAuthorize("hasAnyRole('SERVICE', 'MANAGER')")` an der Klasse).

| Methode | Pfad | Ergebnis |
|---------|------|----------|
| `GET` | `/api/dining-sessions?roomId=&tableId=&status=&date=&page=&size=` | Seite (`PagedModel`), neueste zuerst. `date` (`yyyy-mm-dd`) = an diesem Tag geöffnet |
| `GET` | `/api/dining-sessions/{id}` | eine Sitzung |
| `POST` | `/api/dining-sessions` | eröffnen → `201` mit `Location`-Header, legt den ersten QR-Code des Besuchs an. Body `{ "tableId": "…", "guestCount": 3 }` |
| `PUT` | `/api/dining-sessions/{id}` | Gästezahl ändern. Body `{ "version": 0, "guestCount": 4 }`, `version` aus der zuletzt gelesenen Sitzung ist Pflicht |
| `PUT` | `/api/dining-sessions/{id}/status` | beenden. Body `{ "status": "CLOSED" }` oder `{ "status": "CANCELLED" }`. Der QR-Code läuft damit ab |
| `GET` | `/api/dining-sessions/{id}/access-token` | gültiger QR-Code des Besuchs (mit `link`). `404`, wenn er widerrufen wurde, `409` bei beendeter Sitzung |
| `POST` | `/api/dining-sessions/{id}/access-tokens` | neuer QR-Code für den Besuch, der bisherige wird sofort widerrufen → `201`, `Location` `/api/access-tokens/{id}` |

Antwort: `id`, `tableId`, `tableLabel`, `roomId`, `roomName`, `tableCapacity`, `guestCount`, `status`, `openedAt`, `endedAt`, `version`.

| Fall | Antwort |
|------|---------|
| Tisch stillgelegt oder Raum stillgelegt | `409` |
| am Tisch ist schon eine Sitzung offen (auch bei zwei gleichzeitigen Anfragen) | `409` „Am Tisch läuft schon eine Sitzung.“ |
| mehr Gäste als Plätze, Gäste nicht zwischen 1 und 20 | `400` |
| Sitzung schon beendet und soll geändert oder beendet werden | `409` |
| Gästezahl ändern ohne `version` | `400` |
| Gästezahl ändern mit veralteter `version` | `409` „Die Sitzung wurde gerade von jemand anderem geändert. Bitte neu laden.“ |
| Status `OPEN` beim Beenden | `400` |
| Tisch oder Sitzung nicht gefunden | `404` |
| Tisch mit offener Sitzung stilllegen (F02) | `409` |
| Plätze eines Tisches unter die Zahl der Gäste senken, die gerade dort sitzen (F02) | `409` |

**Gleichzeitiges Öffnen:** Beim Eröffnen sperrt der Service die Zeile des Tisches (`PESSIMISTIC_WRITE`, `DiningTableRepository.findByIdForUpdate`). Eine zweite, gleichzeitige Anfrage wartet, sieht danach die erste Sitzung und bekommt `409`. Der Test `twoSimultaneousOpeningsGiveOneSessionAndOneConflict` schickt zwei Anfragen parallel. Das Stilllegen eines Tisches, das Verringern seiner Plätze und das Ändern der Gästezahl sperren dieselbe Zeile, deshalb können sich diese Änderungen nicht überholen. Die Abfrage sperrt bewusst nur den Tisch und nicht seinen Raum: Beim Bearbeiten eines Tisches wird zuerst der Raum und dann der Tisch gesperrt, die umgekehrte Reihenfolge könnte zu einem Deadlock führen.

**Noch offen:** „Sessions cannot close while work or an unsettled bill remains“ und „Cancel unused sessions, retain submitted-order history“. Die Prüfungen sind in `DiningSessionService.hasOpenWork` und `hasSubmittedOrders` vorbereitet und geben `false` zurück, bis sie an die Bestellungen (US19) und die Rechnungen angeschlossen sind. Die Fehlermeldungen (`SessionHasOpenWorkException`, `SessionHasOrdersException`) gibt es schon.

## REST-API QR-Codes (US05)

Liste und Verwaltung nur für `MANAGER` (`@PreAuthorize` an der Klasse). Anlegen passiert beim Eröffnen einer Sitzung, also gibt es kein eigenes „Erstellen“. Das QR-Bild dürfen auch `SERVICE`-Mitarbeitende laden, weil sie es den Gästen zeigen (eigene `@PreAuthorize` an der Methode).

| Methode | Pfad | Ergebnis |
|---------|------|----------|
| `GET` | `/api/access-tokens?roomId=&tableId=&sessionId=&active=&page=&size=` | Seite, neueste zuerst. `active=true` = gültig, `false` = Besuch beendet oder widerrufen |
| `GET` | `/api/access-tokens/{id}` | ein Token |
| `POST` | `/api/access-tokens/{id}/rotation` | erneuern: neuer Code für denselben Besuch, die bisherigen werden sofort widerrufen → `201` |
| `DELETE` | `/api/access-tokens/{id}` | widerrufen → `204` (wiederholbar) |
| `GET` | `/api/access-tokens/{id}/qr` | QR-Code als PNG (320 × 320, `Cache-Control: no-store`), `SERVICE` und `MANAGER` |

Antwort: `id`, `sessionId`, `tableId`, `tableLabel`, `roomId`, `roomName`, `state`, `link`, `createdAt`, `revokedAt`. `link` gibt es nur bei gültigen Tokens.

| Fall | Antwort |
|------|---------|
| Code eines beendeten Besuchs erneuern | `409` „Die Sitzung ist schon beendet.“ |
| abgelaufenen oder widerrufenen Code als QR anzeigen | `409` |

Pro Besuch ist höchstens ein Code gültig. Erneuern sperrt die Zeile des Tisches, damit zwei gleichzeitige Erneuerungen nicht zwei gültige Codes erzeugen.

**Token:** 32 Zufallsbytes aus `SecureRandom`, URL-sicher Base64-kodiert (43 Zeichen). Gespeichert im Klartext, damit der Service den Code während des Besuchs jederzeit wieder anzeigen kann. Der Link ist `gig.guest-url` + `#access=<token>` (Standard `http://localhost:4200/menu`, die Speisekarte, in `application.properties` änderbar, z. B. für Docker). Der Token steht im Fragment (`#…`), das der Browser nie an einen Server oder Proxy schickt. Die Speisekarte liest ihn von dort, merkt ihn sich im `sessionStorage` und entfernt ihn aus der Adresszeile. Warenkorb, Bestellungen und Feedback nutzen denselben Eintrag.

**QR-Bild:** Bibliothek ZXing (`com.google.zxing:javase`), Klasse `QrCodeRenderer`. Das Frontend zeigt es mit `<img src="/api/access-tokens/{id}/qr">`. Das Session-Cookie geht mit, weil Seite und API denselben Ursprung haben.

## Gastzugang für andere Features

`GuestTableAccess.requireOpenSession(token)` prüft den Token eines Gastes und liefert `GuestTable(sessionId, tableId, tableLabel, roomName)`:

| Fall | Ausnahme |
|------|----------|
| Token unbekannt, widerrufen oder Besuch beendet | `InvalidGuestAccessException` → `401` „Der QR-Code gilt nicht mehr. Bitte wende dich an den Service.“ |

Die Sitzung kommt direkt aus dem Token, nicht aus „der offenen Sitzung am Tisch“. Die Ausnahme ist eine `ResponseStatusException` und bringt ihren Statuscode mit, damit die Controller anderer Features keinen eigenen Handler brauchen. Ein stillgelegter Tisch braucht keine eigene Prüfung: Er kann keine offene Sitzung haben (F02 lehnt das Stilllegen dann ab).

**Anschluss an Warenkorb und Bestellungen (US17/US19):** Diese erkennen den Gast schon am Header `Authorization: Bearer <token>` und fragen `cart.GuestSessionAccess`. Als nächster Schritt ersetzt ein kleiner Adapter den Platzhalter in `CartDependencies` (Profil `!cart-demo`) und ruft `GuestTableAccess` auf. Bis dahin antworten die Gast-Seiten ohne das Profil `cart-demo` mit `503`. Das Tisch-Token ist kein Login: Alle Personal-APIs antworten mit `401` (getestet).

## Frontend

- **`/sessions` „Tischsitzungen“** (Service und Leitung, Link „Sitzungen“): offene Sitzungen als Karten, Suche nach Raum, Status und Tag mit Seitenwechsel. „Gäste platzieren“ öffnet das Formular (Tisch + Gäste, höchstens so viele wie Plätze). Nach dem Eröffnen erscheint sofort der QR-Code des Besuchs. Dafür springt die Liste auf die erste Seite der offenen Sitzungen, falls Filter die neue Sitzung verdecken würden. „QR-Code anzeigen“ zeigt ihn später wieder (immer nur einen, er ist für einen Tisch gedacht), „Neuer QR-Code“ ersetzt ihn. Dazu „Gäste ändern“, „Schließen“ und „Stornieren“ (beides mit Rückfrage).
- **`/admin/qr-codes` „QR-Codes der Besuche“** (nur Leitung, Link „QR-Codes“): Übersicht aller Codes, Suche nach Raum und Gültigkeit. „QR-Code anzeigen“, „Erneuern“ und „Widerrufen“ (mit Rückfrage).
- **Automatische Aktualisierung:** Beide Seiten laden ihre Liste alle 5 Sekunden im Hintergrund neu (`REFRESH_INTERVAL_MS`), die Sitzungsseite auch den angezeigten QR-Code. Erneuert oder widerruft die Leitung einen Code, sieht der Service das ohne Neuladen. Gültig ist immer der zuletzt erstellte Code. Antworten, die vor einer Aktion der Person angefragt wurden, werden verworfen (`actionCount`).
- Aufbau wie die Raum- und Personalseite: `dining-api.ts`, Seiten mit Formular rechts, `DeleteDialog` für Rückfragen, Fehlertexte des Backends.

## Tests

- `DiningSessionControllerTests` (11): Öffnen mit `Location`, Konflikte, Gästezahl, veraltete/fehlende Version, Beenden, Tisch mit offener Sitzung nicht stilllegbar, Plätze nicht unter die sitzenden Gäste, Suche, Rechte, zwei gleichzeitige Öffnungen, Platzieren während die Leitung den Tisch bearbeitet.
- `TableAccessTokenControllerTests` (7): Eröffnen legt Code an, jeder Besuch bekommt einen anderen Code und der alte läuft ab, Erneuern, Widerrufen, PNG, Suche, Rechte (Service darf anzeigen und erneuern, nicht verwalten; Tisch-Token öffnet keine Personal-API).
- `GuestTableAccessTests` (4): Code führt zu seiner Sitzung, abfotografierter Code eines früheren Besuchs gilt nicht für die nächsten Gäste, unbekannt/erneuert/widerrufen, stornierter Besuch.
- Frontend: `session-page.spec.ts` (15), `access-token-page.spec.ts` (5).
- E2E `e2e/dining.spec.ts` (3): Leitung sieht, erneuert und widerruft den Code eines Besuchs; Service platziert Gäste, sieht sofort ihren QR-Code, erneuert ihn, ändert die Zahl und schließt die Sitzung. Mit AXE-Prüfungen. Alle Seiten passen bei sechs Bildschirmbreiten, auch mit langem Raumnamen.
