# F01 / US02 – Einladung und eigenes Konto

Neues Personal bekommt kein Startpasswort mehr. Die Leitung legt die Person an ([F01 / US01](F01-US01-staff.md)), GIG schickt eine Einladung per E-Mail, und die Person legt ihr Passwort über den Link selbst fest. Danach pflegt sie Name und Passwort unter „Mein Konto“.

## Ablauf

```mermaid
sequenceDiagram
    actor M as Leitung
    actor P as Neue Person
    participant O as StaffOnboardingService
    participant N as AccountNotificationService
    participant B as Resend (externe REST-API)
    M->>O: POST /api/staff
    O->>O: Konto + Einladung speichern
    O->>N: sendInvitation
    N->>B: POST /emails
    B-->>P: E-Mail mit Link
    P->>P: Link öffnen, Passwort wählen
    P->>O: POST /api/invitations/acceptance
```

## REST-API

| Methode | Pfad | Zugriff | Ergebnis |
|---------|------|---------|----------|
| `POST` | `/api/staff` | `MANAGER` | Person anlegen und einladen → `201` |
| `POST` | `/api/staff/{id}/invitation` | `MANAGER` | neue Einladung senden, der alte Link gilt nicht mehr |
| `POST` | `/api/invitations/lookup` | ohne Login | Body `{ "token": "…" }` → `name` und `email` der eingeladenen Person |
| `POST` | `/api/invitations/acceptance` | ohne Login | Body `{ "token": "…", "password": "…" }` → `204` |
| `PUT` | `/api/account/name` | angemeldet | eigenen Namen ändern → `204` |
| `PUT` | `/api/account/password` | angemeldet | Body `{ "currentPassword": "…", "newPassword": "…" }` → `204` |

Personal-Antworten enthalten das Feld `invitation`: `SENT`, `NOT_SENT`, `EXPIRED` oder `null`, sobald die Person ein Passwort hat.

| Fall | Antwort |
|------|---------|
| Link unbekannt, schon benutzt, ersetzt oder abgelaufen, oder Konto deaktiviert | `404`, immer dieselbe Meldung |
| Passwort kürzer als 8 Zeichen oder länger als 72 Bytes (BCrypt-Grenze) | `400` |
| aktuelles Passwort falsch | `400` (nicht `401`, die Person ist ja noch angemeldet) |
| Leitung ändert oder deaktiviert das Konto im selben Moment | `409`, nichts wird gespeichert, einfach noch einmal versuchen |
| Einladung für eine Person, die schon ein Passwort hat oder deaktiviert ist | `409` |

## Regeln

- **Einmal-Link:** 32 Zufallsbytes aus `SecureRandom`, 48 Stunden gültig. In der Datenbank steht nur der SHA-256-Hash. Beim Annehmen wird er gelöscht, damit gilt der Link nur einmal. Zwei gleichzeitige Anfragen mit demselben Link sperren die Zeile (`PESSIMISTIC_WRITE`), nur die erste hat Erfolg.
- **Token nicht in Logs:** Im Link steht das Token hinter `#` (das schickt der Browser nie an einen Server), an die API geht es im Body.
- **Vor dem Annehmen kein Login:** Das Konto hat einen zufälligen, unbekannten Passwort-Hash. Der Login antwortet wie bei jedem falschen Passwort.
- **E-Mail-Adresse korrigiert:** Ändert die Leitung die Adresse einer eingeladenen Person, wird der alte Link sofort ungültig. Danach „Einladung senden“ klicken.
- **Letzte Leitung:** Eine eingeladene Leitung ohne Passwort zählt nicht als aktive Leitung, weil sie sich noch nicht anmelden kann.
- **Gleichzeitige Änderungen:** `Staff` hat `@Version`. Ohne sie würde ein Passwortwechsel die ganze Zeile mit alten Werten speichern und so z. B. ein gerade deaktiviertes Konto wieder aktivieren.
- **Eigenes Konto:** Die Person kommt immer aus der Session, nie aus dem Request. Rollen und E-Mail ändert nur die Leitung.

## E-Mail-Versand

- Verschickt wird über den gemeinsamen `EmailClient` aus dem Paket `email/`, der die REST-API von Resend aufruft (siehe [US20](US20-service-order.md)). Die Einladung ist eine reine Text-Mail.
- Kein Controller kennt den Anbieter: `StaffController` → `StaffOnboardingService` → `AccountNotificationService` (Text) → `EmailClient`.
- **Reihenfolge:** Erst wird das Konto gespeichert, dann die E-Mail geschickt, außerhalb der Transaktion. Ist Resend nicht erreichbar, bleibt das Konto erhalten, und die Personalseite zeigt „Einladung nicht gesendet“.
- **Ohne eingerichteten Versand** (`GIG_EMAIL_TOKEN`, siehe US20) geht keine E-Mail raus. Der Einladungslink steht dann im Backend-Log, und die Personalseite zeigt „Einladung nicht gesendet“. So lassen sich Einladungen auch ohne Resend-Konto ausprobieren.

`gig.invitation-url` in `application.properties` ist die Adresse der Seite im Link (für Docker anpassen).

## Frontend

- `/invitation` „Einladung annehmen“ (ohne Login), `/account` „Mein Konto“ (alle Rollen, Link in der Kopfzeile), beide in `frontend/src/app/account/`.
- Personalseite: Anlegen ohne Passwortfeld, Stand der Einladung auf der Karte, Button „Einladung senden“.

## Tests

- `InvitationControllerTests` (13): kompletter Ablauf, einmalig, gleichzeitig, Deaktivieren im selben Moment, abgelaufen, Mail-Ausfall, Link im Log ohne eingerichteten Versand, korrigierte Adresse, deaktiviert, Passwortregeln, Rechte.
- `AccountControllerTests` (6): Name, Passwort, Deaktivieren im selben Moment, keine Änderung an Rollen und E-Mail, nur mit Login.
- `invitation-page.spec.ts` (4), `account-page.spec.ts` (4).
- `e2e/staff.spec.ts`: Leitung lädt ein, Person nimmt an, meldet sich an und ändert ihr Konto. Das Test-Backend hat keinen E-Mail-Versand, `e2e/invitation-links.ts` liest den Link aus dem Backend-Log.
