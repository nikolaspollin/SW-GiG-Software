# US36 – Feedback-Suche und Maßnahmen

Die Leitung durchsucht Gäste-Feedback unter `/admin/feedback` und legt daraus Maßnahmen (Follow-ups) für den Service an. Eine Maßnahme wird einer aktiven Servicekraft zugewiesen, hat eine Aufgabe, einen Status und ein Fälligkeitsdatum. Service-Mitarbeiter sehen unter `/service/follow-ups` nur die Maßnahmen, die ihnen selbst zugewiesen sind.

Gelöschtes Gäste-Feedback bleibt wie in [US35](US35-feedback.md) als Soft-Delete gespeichert, ist aber in der Managersuche ausgeblendet. Stornierte Maßnahmen bleiben am Feedback erhalten und sind für die Leitung weiter sichtbar; der Service sieht sie nicht mehr.

## Status einer Maßnahme

| Status | Bedeutung |
| --- | --- |
| `OPEN` | Neu angelegt und noch nicht begonnen |
| `IN_PROGRESS` | Der Service arbeitet daran |
| `DONE` | Erledigt; die Maßnahme bleibt mit dem ursprünglichen Feedback verknüpft |
| `CANCELLED` | Von der Leitung storniert; bleibt für die Nachvollziehbarkeit gespeichert |

- Die Leitung legt Maßnahmen an, bearbeitet sie und storniert sie.
- Stornieren ist kein Löschen: Die Zeile bleibt bestehen und verweist weiter auf das Feedback.
- Eine stornierte Maßnahme lässt sich nicht mehr bearbeiten oder erneut stornieren.
- Ein Statuswechsel auf `CANCELLED` ist nur über „Stornieren“ möglich, nicht über das Bearbeiten-Formular.
- Zugewiesen werden können nur aktive Personen mit der Rolle `SERVICE`.
- Damit sich zwei Bearbeiter nicht gegenseitig überschreiben, trägt jede Maßnahme eine `version`. Ein Bearbeiten mit veralteter Version ergibt `409`.

## Domänenmodell

Ein Feedback gehört zu genau einer Session (`sessionId`); die Session-Entity aus F03 gibt es noch nicht. Für die Managersuche speichert `Feedback` zusätzlich den Tischnamen (`tableName`) als Schnappschuss aus der Gast-Session. Ältere Einträge aus der Zeit vor US36 können dort noch leer sein und erscheinen dann als „Unbekannter Tisch“.

Eine Maßnahme (`FeedbackFollowUp`) gehört zu genau einem Feedback und ist einer Person (`Staff`) zugewiesen:

- `id`: UUID
- `feedback`: Verweis auf das Feedback (bleibt auch nach Stornierung erhalten)
- `assignee`: aktive Person mit Rolle `SERVICE`
- `note`: Aufgabe, maximal 500 Zeichen, wird getrimmt
- `status`: `OPEN`, `IN_PROGRESS`, `DONE` oder `CANCELLED`
- `dueDate`: Fälligkeitsdatum (`LocalDate`)
- `createdBy`: Name der Leitung, die die Maßnahme angelegt hat
- `createdAt`, `updatedAt`: Serverzeit
- `version`: Optimistic-Locking für gleichzeitige Änderungen

## API

Die Staff-Endpunkte liegen bewusst **nicht** unter `/feedback/**`, weil dieser Pfad für Gäste ohne Anmeldung freigegeben ist. Alle Routen unter `/service/**` brauchen eine Anmeldung; Schreibzugriffe zusätzlich ein gültiges CSRF-Token.

| Route | Rolle | Zweck |
| --- | --- | --- |
| `GET /api/service/feedback` | `MANAGER` | Feedback durchsuchen. Filter: `rating` (1–5), `tableName` (Teiltext, ohne Groß-/Kleinschreibung), `from` (einschließlich), `until` (ausschließlich), `page`, `size` (max. 50), `sort` (`createdAt` oder `rating`, jeweils `,asc`/`,desc`). Liefert die Maßnahmen jedes Eintrags in `followUps` mit |
| `GET /api/service/follow-ups` | `SERVICE`, `MANAGER` | Maßnahmen seitenweise, sortiert nach Fälligkeitsdatum aufsteigend. Filter: `status`, `assigneeId`, `feedbackId`. Die Leitung sieht alle; Service sieht nur eigene zugewiesene und keine stornierten Maßnahmen |
| `GET /api/service/follow-ups/assignees` | `MANAGER` | Aktive Personen mit Rolle `SERVICE` für die Auswahl im Formular |
| `POST /api/service/feedback/{feedbackId}/follow-ups` | `MANAGER` | Maßnahme anlegen: `{ "assigneeId": "<uuid>", "note": "…", "status": "OPEN", "dueDate": "2026-12-30" }` |
| `PUT /api/service/follow-ups/{id}` | `MANAGER` | Maßnahme bearbeiten; zusätzlich die zuletzt gesehene `version` im Body |
| `DELETE /api/service/follow-ups/{id}` | `MANAGER` | Maßnahme stornieren; liefert die Maßnahme mit Status `CANCELLED` |

Fehler kommen als Problem Details mit `Cache-Control: no-store`:

- `400` ungültige Filter, Sortierung, Eingaben oder Seitengröße
- `401` nicht angemeldet, `403` falsche Rolle
- `404` unbekanntes oder gelöschtes Feedback bzw. unbekannte Maßnahme
- `409` veraltete `version`, bereits stornierte Maßnahme oder gleichzeitige Änderung
- `422` Person ist nicht aktiv oder keine Servicekraft, oder `CANCELLED` wurde direkt als Status geschickt

## Berechtigungen

- `FeedbackStaffController` hat an jeder Methode ein eigenes `@PreAuthorize`:
  - Suche, Anlegen, Bearbeiten, Stornieren und die Servicekraft-Auswahl: `hasRole('MANAGER')`
  - eigene Maßnahmen lesen: `hasAnyRole('SERVICE', 'MANAGER')`
- Der Service-Parameter `assigneeId` wird für Service-Mitarbeiter ignoriert; der Server setzt immer deren eigene ID ein. Auch der Filter `status=CANCELLED` liefert für Service eine leere Liste.
- Küche und Schänke haben keinen Zugriff auf die Feedback-Verwaltung.
- Frontend: `/admin/feedback` hat `roleGuard('MANAGER')`, `/service/follow-ups` hat `roleGuard('SERVICE', 'MANAGER')`. Der Menülink „Feedback“ erscheint nur für die Leitung, „Maßnahmen“ für Service und Leitung.

## Frontend

- **`/admin/feedback` (Leitung):** Filter nach Tisch, Bewertung, Von-/Bis-Datum und Sortierung; paginierte Feedback-Karten mit Bewertung, Kommentar, Datum und den zugehörigen Maßnahmen. Über „Maßnahme anlegen“ bzw. „Bearbeiten“ öffnet sich das Formular seitlich (auf kleinen Bildschirmen oberhalb der Liste); „Stornieren“ fragt in einem Dialog nach. Das Formular zeigt Feldfehler direkt am Feld und meldet Serverfehler wie eine veraltete Version im Formular.
- **`/service/follow-ups` (Service und Leitung):** Liste der Maßnahmen mit Statusfilter und Seitenwechsel. Jede Karte zeigt Aufgabe, Status, Fälligkeitsdatum, zugewiesene Person und den Feedback-Kontext (Tisch, Bewertung, Kommentar). Für Service ist die Ansicht read-only.

## Lokal testen

Backend mit Demo-Tischen und Demo-Konten starten, Frontend wie gewohnt:

```bash
cd backend
./mvnw spring-boot:run -Dspring-boot.run.profiles=cart-demo,demo-accounts
```

```bash
cd frontend
npm start
```

1. Als Gast Feedback anlegen: `http://localhost:4200/feedback#access=demo-table-1`.
2. Als `manager@gig.local` / `gig-demo` anmelden und `http://localhost:4200/admin/feedback` öffnen. Dort nach „Tisch 1“ filtern und eine Maßnahme für „Demo Service“ anlegen, bearbeiten und stornieren.
3. In einem zweiten Browserprofil als `service@gig.local` / `gig-demo` anmelden und `http://localhost:4200/service/follow-ups` öffnen. Dort erscheint nur die eigene, nicht stornierte Maßnahme; `/admin/feedback` führt zu „Keine Berechtigung“.

## Tests

- **Backend:** `FeedbackStaffIntegrationTests` prüft Suche nach Bewertung/Tisch/Zeit und Sortierung/Paging, Anlegen/Bearbeiten/Stornieren inklusive Versionskonflikt und Feedback-Referenz, Validierung (nur aktive Servicekräfte, Notizgrenzen, unbekannte oder gelöschte Referenzen), Sichtbarkeit für Service (nur eigene, keine stornierten, Filter nicht umgehbar) sowie Rollen und `401`/`403`. `EndpointRoleRuleTests` prüft die `@PreAuthorize`-Regeln.
- **Frontend:** Unit-Tests für Suche/Filter/Paging, Anlegen mit Validierung, Bearbeiten mit veralteter Version, Stornieren mit Dialog, Service-/Leitungsansicht und Fehlermeldungen.
- **E2E:** `feedback-follow-ups.spec.ts` spielt den kompletten Ablauf im Browser durch (Manager filtert, legt an, bearbeitet, storniert; Service sieht nur die zugewiesene Maßnahme und wird von `/admin/feedback` ferngehalten). Zusätzlich prüft der Test die Seiten in 320–1280 px Breite auf horizontalen Überlauf, 44-px-Bedienflächen, lange ungebrochene Texte und Axe-Verstöße.

## Offen

- Echte Tischsitzungen (F03): Der Tischname kommt weiterhin aus `GuestSessionAccess`; alte Feedback-Einträge ohne `tableName` werden als „Unbekannter Tisch“ angezeigt.
- Service-Mitarbeiter können Maßnahmen bisher nur lesen. Status und Notiz durch den Service zu ändern gehört zu US40.
- Erinnerungen oder Benachrichtigungen bei Fälligkeit sind nicht Teil von US36.
