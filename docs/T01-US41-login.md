# T01 / US41 – Anmeldung und Rollen

Personal meldet sich mit E-Mail-Adresse und Passwort an. Der Server merkt sich die Anmeldung in einer Session (Cookie `JSESSIONID`). Gäste melden sich nicht an. Sie erhalten später über den QR-Code der Tische ein eigenes Zugangs-Token (US05).

## Rollen und Demo-Zugänge

| Rolle | Demo-Zugang | Passwort |
|-------|-------------|----------|
| `MANAGER` | `manager@gig.local` | `gig-demo` |
| `SERVICE` | `service@gig.local` | `gig-demo` |
| `KITCHEN` | `kitchen@gig.local` | `gig-demo` |
| `BAR` | `bar@gig.local` | `gig-demo` |

`RoleSeeder` legt beim Start immer die vier Rollen an, falls sie fehlen. Die Demo-Zugänge legt `DemoStaffSeeder` nur im Spring-Profil `demo-accounts` an, damit es außerhalb der Demo keine Konten mit bekanntem Passwort gibt:

```powershell
cd backend
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=demo-accounts"
```

Ohne Profil startet das Backend ohne Konten, eine Anmeldung ist dann nicht möglich. Die E2E-Tests starten das Backend mit `cart-demo,demo-accounts`. Backend-Tests, die die Demo-Leitung brauchen, setzen `@ActiveProfiles("demo-accounts")`. Eine Person kann mehrere Rollen haben (`Staff` ↔ `Role`, `@ManyToMany` über die Tabelle `staff_roles`). Passwörter werden nur als BCrypt-Hash gespeichert.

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

Die Regeln sind zweistufig („mehrschichtige Absicherung“ aus der Security-Vorlesung):

1. **Grundregel** in `security/SecurityConfiguration.java`, gilt für alle Pfade:

   | Pfad | Regel |
   |------|-------|
   | `/auth/login`, `/error` | offen |
   | `/order-drafts/**`, `/orders/**` und `/feedback/**` | Gäste nutzen Warenkorb, Bestellung und Feedback mit dem Tisch-Token im Header `Authorization`. Der Browser schickt diesen Header nie von sich aus mit, deshalb ist CSRF hier nicht nötig. |
   | `/invitations/**` (Einladung annehmen) | offen, mit CSRF-Prüfung. Eingeladene Personen haben noch kein Passwort, der Controller prüft das Token aus der E-Mail (siehe [F01 / US02](F01-US02-invitation-account.md)). |
   | alles andere | angemeldet (sonst `401`) |

2. **Regel pro Endpunkt** mit `@PreAuthorize` direkt am eigenen Controller (`@EnableMethodSecurity` ist aktiv). Falsche Rolle → `403`. Die Annotation über der Klasse gilt für alle Methoden. Eine Annotation an einer Methode ersetzt die der Klasse.

**Jeder Endpunkt braucht eine Regel („deny by default“).** Der Test `security/EndpointRoleRuleTests` sucht alle Endpunkte unserer Controller und schlägt fehl, wenn einer weder an der Methode noch an der Klasse `@PreAuthorize` hat. Die Fehlermeldung listet die betroffenen Methoden. So fällt eine vergessene Regel in der CI auf und nicht erst, wenn die Küche Menüs ändert.

```java
@RestController
@RequestMapping("/examples")
@PreAuthorize("hasRole('MANAGER')")              // Standard für die Klasse: nur Leitung
public class ExampleController {
    @GetMapping
    @PreAuthorize("isAuthenticated()")           // lesen: jede angemeldete Person
    public List<ExampleResponse> list() { ... }

    @PostMapping                                 // ändern: Regel der Klasse (Leitung)
    public ExampleResponse create(@Valid @RequestBody ExampleRequest request) { ... }
}
```

Ein lauffähiges Beispiel mit Tests steht in `SecurityIntegrationTests` (`RoleProbeController`). Ein echter Controller mit Regel an der Klasse ist `staff/api/StaffController` (nur Leitung, siehe [F01 / US01](F01-US01-staff.md)).

| Regel | Bedeutung |
|-------|-----------|
| `@PreAuthorize("isAuthenticated()")` | jede angemeldete Person |
| `@PreAuthorize("hasRole('MANAGER')")` | nur Leitung |
| `@PreAuthorize("hasAnyRole('KITCHEN', 'BAR', 'MANAGER')")` | eine dieser Rollen |
| `@PreAuthorize("permitAll()")` | ohne Login, z. B. für Gäste. Der Pfad muss **zusätzlich** in `SecurityConfiguration` mit `permitAll()` freigegeben werden, weil die Grundregel vorher greift. |

**Übersicht der gesetzten Regeln** (neue Controller bitte ergänzen):

| Controller | Pfad | Regel |
|------------|------|-------|
| `AuthController` | `/auth/me` | angemeldet |
| `StaffController` | `/staff/**` | `MANAGER` |
| `RoomController`, `DiningTableController` | `/rooms/**`, `/tables` | `GET` angemeldet, Änderungen `MANAGER` |
| `MenuController` | `/menus/**` | `GET` angemeldet, Änderungen `MANAGER` |
| `CategoryController` | `/categories/**` | `GET` angemeldet, Änderungen `MANAGER` |
| `ProductController` | `/products/**` | `GET` angemeldet, Änderungen `MANAGER` |
| `AllergenController` | `/allergens/**` | `MANAGER` |
| `GuestMenuController` | `GET /guest/menu` | `permitAll()` (nur die aktuelle Speisekarte) |
| `CartController` | `/order-drafts/**` | `permitAll()` (Gäste, siehe Grundregel) |
| `OrderController` | `/orders/**` | `permitAll()` (Gäste, nur Bestellungen der eigenen Tischsitzung) |
| `FeedbackController` | `/feedback/**` | `permitAll()` (Gäste, nur Feedback der eigenen Tischsitzung) |
| `ServiceDraftController` | `/service/**` | `SERVICE` oder `MANAGER` |
| `FeedbackStaffController` | `/service/feedback/**`, `/service/follow-ups/**` | Suche, Anlegen, Bearbeiten, Stornieren und Servicekraft-Auswahl nur `MANAGER`; eigene zugewiesene Maßnahmen lesen `SERVICE` oder `MANAGER` |
| `PreparationStationController` | `/preparation-stations/**`, `/station-routing-rules/**` | Lesen für Personal, Personalauswahl und Änderungen nur für `MANAGER`. Zugewiesene Personen dürfen auch Annahme und Kapazität ihrer Station ändern. |
| `PreparationBatchController` | `/preparation-stations/{stationId}/batches/**` | Zugewiesene Personen aus Küche oder Schänke und `MANAGER`, Entnahme aus freigegebenen Plänen nur `MANAGER` |
| `ServiceOrderController`, `AmendmentController`, `ClarificationController` | `/service/**` | `SERVICE` oder `MANAGER` |
| `ReportController` | `/reports/**` | `MANAGER` |
| `StationAmendmentController` | `/preparation-tickets/**/amendments/**` | `KITCHEN` oder `BAR`, nur für die eigene Station |
| `PreparationTicketController` | `/preparation-tickets/**` | angemeldet (weitere Rollenprüfungen per `isUserInRole` im Code) |

`isUserInRole("MANAGER")` im Code (z. B. bei der Umbuchung von Tickets) funktioniert weiterhin. Die angemeldete Person lässt sich über `@AuthenticationPrincipal StaffUserDetails user` oder `request.getUserPrincipal()` lesen.

Im Frontend schützt `roleGuard('MANAGER', ...)` eine Route. Der Interceptor schickt bei `401` zur Login-Seite, außer bei Gast-Anfragen mit Header `Authorization` (ungültiges Tisch-Token ist kein abgelaufener Login). Nicht angemeldete Personen landen auf `/login` und kommen danach zur gewünschten Seite zurück. Ohne passende Rolle erscheint `/no-access`.

## Änderungen an Konten wirken sofort

Spring Security merkt sich Person und Rollen beim Login in der Session. Damit Änderungen nicht erst beim nächsten Login greifen, lädt `security/ActiveStaffFilter` bei jeder Anfrage die angemeldete Person neu aus der Datenbank. Der Filter sitzt in der Kette direkt vor den Rollenprüfungen.

- Konto deaktiviert oder gelöscht → Session wird beendet, Antwort `401`. Das Frontend schickt dann zur Login-Seite.
- Rollen geändert → die Anfrage läuft schon mit den neuen Rollen (`403` bzw. `200`).

Test-Benutzer aus `@WithManagerSession` oder `.with(user(...))` prüft der Filter nicht, sie gibt es in der Datenbank nicht. Bestehende Tests müssen deshalb nicht angepasst werden.

## Tests

- **Backend:** `@WithManagerSession` an einer Testklasse lässt alle MockMvc-Requests als angemeldete Leitung mit gültigem CSRF-Token laufen. Für einzelne Requests mit anderer Rolle: `.with(user("kitchen-staff").roles("KITCHEN"))`. Anonym: `.with(anonymous())`.
- **E2E:** `e2e/auth.setup.ts` meldet die Demo-Leitung einmal an und speichert die Session für alle anderen Tests. `e2e/login.spec.ts` prüft Anmeldung, Rückkehr zur angeforderten Seite, Abmeldung und fehlende Rollen.
