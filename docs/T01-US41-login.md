# T01 / US41 – Anmeldung und Rollen

Personal meldet sich mit E-Mail-Adresse und Passwort an. Der Server merkt sich die Anmeldung in einer Session (Cookie `JSESSIONID`). Gäste melden sich nicht an. Sie erhalten später über den QR-Code der Tische ein eigenes Zugangs-Token (US05).

## Rollen und Demo-Zugänge

| Rolle | Demo-Zugang | Passwort |
|-------|-------------|----------|
| `MANAGER` | `manager@gig.local` | `gig-demo` |
| `SERVICE` | `service@gig.local` | `gig-demo` |
| `KITCHEN` | `kitchen@gig.local` | `gig-demo` |
| `BAR` | `bar@gig.local` | `gig-demo` |

`DemoStaffSeeder` legt beim Start die vier Rollen und je einen Demo-Zugang an, falls sie fehlen. Eine Person kann mehrere Rollen haben (`Staff` ↔ `Role`, `@ManyToMany` über die Tabelle `staff_roles`). Passwörter werden nur als BCrypt-Hash gespeichert.

## Geschäftsmodell

```mermaid
classDiagram
    Staff "0..*" --> "1..*" Role : roles
    class Staff {
        UUID id
        String name
        String email
        String passwordHash
        boolean active
    }
    class Role {
        UUID id
        Name name
    }
```

## Ablauf

```mermaid
sequenceDiagram
    participant A as Angular
    participant S as Spring Security
    A->>S: GET /api/auth/me
    S-->>A: 401 + Cookie XSRF-TOKEN
    A->>S: POST /api/auth/login (email, password, Header X-XSRF-TOKEN)
    S-->>A: 204 + neue Session
    A->>S: GET /api/auth/me
    S-->>A: 200 {id, name, email, roles}
```

- `POST /api/auth/login` erwartet Formularfelder (`application/x-www-form-urlencoded`) `email` und `password`. Erfolg: `204`. Fehler: immer `401` ohne Hinweis, ob die E-Mail existiert oder das Konto deaktiviert ist.
- `POST /api/auth/logout` beendet die Session (`204`).
- `GET /api/auth/me` liefert die angemeldete Person mit ihren Rollen.
- Nicht angemeldet → `401`. Angemeldet, aber falsche Rolle → `403`.

## CSRF-Schutz

CSRF ist aktiv (nicht abschalten). Der Server legt das Token in das Cookie `XSRF-TOKEN` (Pfad `/`, für JavaScript lesbar). Angulars `HttpClient` liest es und schickt es bei `POST`, `PUT` und `DELETE` automatisch als Header `X-XSRF-TOKEN` zurück. Für eigene Angular-Services ist deshalb nichts zu tun, solange sie relative URLs wie `/api/...` verwenden.

## Freigaben

Alle Regeln stehen an einer Stelle in `security/SecurityConfiguration.java`:

| Pfad | Regel |
|------|-------|
| `/auth/login` | offen |
| `/staff/**` | `MANAGER` |
| `GET` auf `/menus/**`, `/categories/**`, `/preparation-stations/**`, `/station-routing-rules/**` | angemeldet |
| Änderungen auf diesen Pfaden | `MANAGER` |
| alles andere | angemeldet |

Neue Features tragen ihre Pfade dort ein. Im Code kann die angemeldete Person über `@AuthenticationPrincipal StaffUserDetails user` oder wie bisher über `request.getUserPrincipal()` und `request.isUserInRole("MANAGER")` gelesen werden.

Im Frontend schützt `roleGuard('MANAGER', ...)` eine Route. Nicht angemeldete Personen landen auf `/login` und kommen danach zur gewünschten Seite zurück. Ohne passende Rolle erscheint `/no-access`.

## Tests

- **Backend:** `@WithManagerSession` an einer Testklasse lässt alle MockMvc-Requests als angemeldete Leitung mit gültigem CSRF-Token laufen. Für einzelne Requests mit anderer Rolle: `.with(user("kitchen-staff").roles("KITCHEN"))`. Anonym: `.with(anonymous())`.
- **E2E:** `e2e/auth.setup.ts` meldet die Demo-Leitung einmal an und speichert die Session für alle anderen Tests. `e2e/login.spec.ts` prüft Anmeldung, Rückkehr zur angeforderten Seite, Abmeldung und fehlende Rollen.
