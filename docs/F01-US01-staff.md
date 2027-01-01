# F01 / US01 – Personal und Rollen verwalten

Die Leitung legt Personal an, bearbeitet es, deaktiviert es und sucht danach. Jede Person hat eine E-Mail-Adresse, ein Aktiv-Flag und mindestens eine Rolle (`MANAGER`, `SERVICE`, `KITCHEN`, `BAR`). Grundlage sind die Entities `Staff` und `Role` aus T01 (siehe [Anmeldung und Rollen](T01-US41-login.md)).

## REST-API `/api/staff` (nur `MANAGER`)

Zugriff: `@PreAuthorize("hasRole('MANAGER')")` über `StaffController`, andere Rollen bekommen `403` (siehe Abschnitt „Freigaben“ in [Anmeldung und Rollen](T01-US41-login.md)).

| Methode | Pfad | Ergebnis |
|---------|------|----------|
| `GET` | `/api/staff?name=&role=&active=&page=&size=` | Seite (`PagedModel`), sortiert nach Name (ohne Groß-/Kleinschreibung) |
| `GET` | `/api/staff/{id}` | eine Person inkl. `version` |
| `POST` | `/api/staff` | anlegen und einladen → `201` |
| `POST` | `/api/staff/{id}/invitation` | Einladung erneut senden (siehe [F01 / US02](F01-US02-invitation-account.md)) |
| `PUT` | `/api/staff/{id}` | bearbeiten; `version` aus der zuletzt gelesenen Person ist Pflicht → `409` bei veralteter Version |
| `DELETE` | `/api/staff/{id}` | deaktivieren → `204` (es wird nichts gelöscht) |

Beispiel `POST /api/staff`:

```json
{
  "name": "Lena Leitung",
  "email": "lena@gig.local",
  "active": true,
  "roles": ["MANAGER", "SERVICE"]
}
```

`PUT` hat dieselben Felder und zusätzlich `version`. Die Antwort enthält zusätzlich `id`, `version` und `invitation` (Stand der Einladung, `null` sobald die Person ein Passwort hat), nie das Passwort oder den Hash.

Suchparameter: `name` (Teiltext), `role` (eine Rolle), `active` (`true`/`false`), `page` (ab 0), `size` (1 bis 50, Standard 20). Alle sind optional.

## Regeln

| Fall | Antwort |
|------|---------|
| E-Mail schon vergeben (Groß-/Kleinschreibung egal) | `409` |
| unbekannte Rolle, keine Rolle, ungültige E-Mail | `400` |
| Person nicht gefunden | `404` |
| bearbeiten ohne `version` | `400` |
| bearbeiten mit veralteter `version`, oder zwei Änderungen im selben Moment | `409` („Das Konto wurde gerade von jemand anderem geändert. Bitte neu laden.“) |
| letzte aktive Leitung deaktivieren oder ihr die Rolle `MANAGER` nehmen (eingeladene Personen ohne Passwort zählen nicht mit) | `409` |

Fehler kommen als `ProblemDetail`. Der Text in `detail` ist deutsch und kann direkt angezeigt werden.

**Deaktivieren statt löschen:** Deaktivierte Personen bleiben in der Datenbank, damit spätere Bestellungen und Protokolle weiter auf sie verweisen können. Wer bei Bestellungen oder Tickets auf `Staff` verweist, muss deshalb nicht mit gelöschten Personen rechnen.

**Sofort wirksam:** Wird eine Person deaktiviert, endet auch ihre laufende Session bei der nächsten Anfrage (`401`). Neue oder entzogene Rollen gelten ab der nächsten Anfrage. Details stehen in der Login-Doku unter „Änderungen an Konten wirken sofort“.

## Aufbau

```mermaid
flowchart LR
    UI["Angular: staff-page / staff-editor"] -->|"/api/staff"| C[StaffController]
    C --> S[StaffService]
    S --> SR[StaffRepository]
    S --> RR[RoleRepository]
    C -.Exceptions.-> E[StaffErrorHandler]
```

- **Backend** (`staff/`): `api/` (Controller, `StaffCreateRequest`, `StaffUpdateRequest`, `StaffResponse`, `StaffErrorHandler`), `application/` (`StaffService` und die Exceptions `StaffNotFoundException`, `DuplicateStaffEmailException`, `LastManagerException`), `persistence/` (Suche mit `exists`-Unterabfrage für die Rolle, damit Personen mit mehreren Rollen nicht doppelt erscheinen).
- **Gleichzeitige Änderungen:** Bevor eine aktive Leitung deaktiviert wird oder ihre Rolle verliert, sperrt der Service die Zeile der Rolle `MANAGER` (`PESSIMISTIC_WRITE`). Zwei Leitungen, die sich gleichzeitig gegenseitig deaktivieren, werden so nacheinander geprüft, und eine von beiden bleibt aktiv.
- **Frontend** (`frontend/src/app/staff/`): Seite `/admin/staff` (Link „Personal“), Suche nach Name, Rolle und Status mit Seitenwechsel, Formular für Anlegen und Bearbeiten, Rückfrage beim Deaktivieren über den gemeinsamen `DeleteDialog`.

## Tests

- `StaffControllerTests`: HTTP-Integrationstests (eigene In-Memory-DB): Anlegen, Duplikate, ungültige Eingaben, Bearbeiten, Deaktivieren, letzte Leitung, Suche und Pagination.
- `StaffServiceTests`: Unit-Tests der Regeln mit Mockito.
- `ActiveStaffSessionTests`: laufende Sessions nach Deaktivieren und Rollenänderung.
- `staff-page.spec.ts`, `staff-editor.spec.ts`: Angular-Unit-Tests.
- `e2e/staff.spec.ts`: kompletter Ablauf im Browser inkl. AXE-Prüfung und einer zweiten, parallel angemeldeten Leitung, die nach dem Deaktivieren sofort zum Login muss.

## Passwort und eigenes Konto

Die Leitung vergibt kein Passwort. Neues Personal bekommt eine Einladung per E-Mail und pflegt Name und Passwort danach selbst, siehe [F01 / US02](F01-US02-invitation-account.md).
