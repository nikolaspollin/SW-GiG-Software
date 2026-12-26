# US33 – Auswertungen

Die Leitung legt unter `/admin/reports` gespeicherte Auswertungen an, bearbeitet sie, sucht sie und löscht sie. Eine Auswertung besteht aus Name, Zeitraum, Filterkriterien und der Person, die sie angelegt hat. Die Kennzahlen werden beim Öffnen aus den gespeicherten Bestellungen und Korrekturen berechnet.

## Kennzahlen

Der Zeitraum umfasst ganze Tage in `Europe/Berlin`: von einschließlich bis einschließlich. Die Filter wirken auf die Bestellungen und auf die Korrekturen ihrer Bestellungen.

| Kennzahl | Berechnung |
| --- | --- |
| Bestellungen | Anzahl der Bestellungen im Zeitraum, aufgeteilt nach `QR` und `SERVICE` (`CustomerOrder.source`) |
| QR-Anteil | Anteil der QR-Bestellungen an allen Bestellungen (0 bis 1; das Frontend zeigt Prozent) |
| Zeit bis zur Bestellung | Durchschnitt aus `submittedAt − cartStartedAt` in Sekunden. Bestellungen ohne `cartStartedAt` zählen nicht mit |
| Häufige Extras | Die fünf Extras mit der größten Gesamtmenge (`extra.quantity × item.quantity`), dazu die Anzahl der Bestellungen damit |
| Korrekturen | Anzahl der im Zeitraum angelegten `OrderAmendment`-Einträge, aufgeschlüsselt nach Status (`PENDING`, `APPLIED`, `REJECTED`, `CANCELLED`) |

Fehlende Daten sind `null` statt `0`: Ohne Bestellungen sind QR-Anteil und Zeit `null`, die Extra-Liste ist leer. Das Frontend zeigt dann „Keine Daten“ und bei einem komplett leeren Zeitraum zusätzlich „Keine Daten im gewählten Zeitraum.“ statt irreführender Null-Werte.

## Domänenmodell

Eine Auswertung (`SavedReport`) speichert ihre Kriterien, keine Ergebnisse:

- `id`: UUID
- `name`: maximal 120 Zeichen
- `fromDate`, `untilDate`: erster und letzter Tag des Zeitraums (`LocalDate`, inklusive)
- `owner`: Person (`Staff`), die die Auswertung angelegt hat; bleibt beim Bearbeiten gleich
- `filters`: Filterkriterien als 1:N-Beziehung in `saved_report_filters` (`field` = `TABLE` oder `SOURCE`, `value`). Erlaubt sind ein Tischfilter (Teiltext, ohne Groß-/Kleinschreibung) und ein Quellenfilter (`QR` oder `SERVICE`)
- `createdAt`, `updatedAt`: Serverzeit
- `version`: Optimistic-Locking für gleichzeitige Änderungen

Für die Zeit bis zur Bestellung merkt sich der Warenkorb seit US33, wann er begonnen wurde, und die Bestellung kopiert diesen Wert beim Bestellen:

- `OrderDraft.createdAt`: Beginn des aktuellen Warenkorbs (erste Änderung). Beim Bestellen wird der Wert für den nächsten Warenkorb zurückgesetzt. Bei älteren Warenkörben kann er noch `null` sein und wird bei der nächsten Änderung gesetzt.
- `CustomerOrder.cartStartedAt`: Schnappschuss beim Checkout. Bestellungen von vor US33 haben `null` und bleiben aus dem Durchschnitt heraus.

Alle anderen Kennzahlen kommen ohne neue Felder aus: `CustomerOrder` ist unveränderlich, `OrderItem.extras` speichert Extras als Schnappschuss, und `OrderAmendment` hält Status und Anlagezeit fest.

## API

Alle Routen liegen unter `/api/reports` und brauchen eine Anmeldung als `MANAGER`. Antworten und Fehler tragen `Cache-Control: no-store`. Fehler kommen als Problem Details.

| Route | Zweck |
| --- | --- |
| `GET /api/reports` | Auswertungen seitenweise suchen. Parameter: `name` (Teiltext, ohne Groß-/Kleinschreibung), `page`, `size` (max. 50), `sort` (`name`, `createdAt` oder `fromDate`, jeweils `,asc`/`,desc`; Standard `createdAt,desc`) |
| `GET /api/reports/{id}` | Auswertung mit Kriterien und berechneten Kennzahlen (`report`, `metrics`) |
| `POST /api/reports` | Auswertung anlegen: `{ "name": "Abendvergleich", "fromDate": "2026-12-01", "untilDate": "2026-12-07", "filters": [{ "field": "TABLE", "value": "Tisch 1" }] }`. Die Leitung wird als Owner gespeichert |
| `PUT /api/reports/{id}` | Kriterien bearbeiten; zusätzlich die zuletzt gesehene `version` im Body |
| `DELETE /api/reports/{id}` | Auswertung löschen (`204`); die Bestellungen bleiben erhalten |
| `POST /api/reports/{id}/send` | Auswertung per E-Mail senden, siehe [US34](US34-report-email.md) |

Fehlercodes:

- `400` ungültige Eingaben, Zeitraum mit Start nach Ende, doppelter Filter, falsche Quelle, unbekannte Sortierung, zu große Seite (`size > 50`)
- `401` nicht angemeldet, `403` falsche Rolle
- `404` unbekannte Auswertung
- `409` veraltete `version` oder gleichzeitige Änderung
- `502`/`503` beim E-Mail-Versand, siehe [US34](US34-report-email.md)

## Berechtigungen

- `ReportController` trägt `@PreAuthorize("hasRole('MANAGER')")` auf Klassenebene; Küche, Schänke und Service haben keinen Zugriff.
- Frontend: `/admin/reports` hat `roleGuard('MANAGER')`, der Menülink „Auswertungen“ erscheint nur für die Leitung.

## Frontend

Die Seite `/admin/reports` zeigt die gespeicherten Auswertungen als Karten mit Name, Zeitraum, Filtern und Owner. Gesucht wird nach Name, sortiert nach Erstellt-Datum, Name oder Zeitraum; die Liste ist seitenweise. „Anzeigen“ öffnet rechts (auf kleinen Bildschirmen oberhalb) die Kennzahlen: Bestellungen mit QR-/Service-Aufteilung, QR-Anteil, Zeit bis zur Bestellung, häufige Extras und Korrekturen mit Status. „Neue Auswertung“ und „Bearbeiten“ öffnen ein Formular mit Name, Von/Bis-Datum, optionalem Tisch und optionaler Quelle; „Löschen“ fragt in einem Dialog nach. „Per E-Mail senden“ öffnet den Versand-Dialog aus [US34](US34-report-email.md). Das Formular zeigt Feldfehler direkt am Feld und Serverfehler wie eine veraltete Version im Formular.

## Lokal testen

Backend mit Demo-Tischen, Demo-Menü und Demo-Konten starten:

```bash
cd backend
./mvnw spring-boot:run -Dspring-boot.run.profiles=cart-demo,demo-data,demo-accounts
```

```bash
cd frontend
npm start
```

1. Als Gast `http://localhost:4200/cart#access=demo-table-1` öffnen und bestellen, damit eine QR-Bestellung entsteht. Für eine Service-Bestellung als `service@gig.local` / `gig-demo` anmelden und unter `/service/tables` für einen Tisch bestellen.
2. Als `manager@gig.local` / `gig-demo` anmelden und `http://localhost:4200/admin/reports` öffnen.
3. Eine Auswertung mit dem heutigen Datum anlegen und „Anzeigen“ klicken. Für einen leeren Zeitraum z. B. Januar 2020 wählen.

Beispiel per `curl` (mit Session-Cookie und CSRF-Token der Anmeldung):

```bash
curl -X POST http://localhost:8080/api/reports \
  -H "Content-Type: application/json" \
  -d '{"name":"Heute","fromDate":"2026-12-25","untilDate":"2026-12-25","filters":[]}'
```

## Tests

- **Backend:** `ReportIntegrationTests` prüft CRUD, Suche/Sortierung/Paging, Versionskonflikt, Kennzahlen aus gespeicherten Bestellungen und Korrekturen (inklusive Zählung nach Status, Extras mit Menge und Bestellanzahl, Top 5, Filter, leerer Zeitraum), den echten Bestellablauf mit QR- und Service-Bestellung, Validierung und Rollen (`401`/`403`). `OrderTestData` legt dafür Bestellungen mit Extras und vergangenen Zeitstempeln an.
- **Frontend:** Unit-Tests für Liste, Suche/Sortierung/Paging, KPI-Anzeige, „Keine Daten“, Anlegen, Bearbeiten mit veralteter Version und Löschen mit Dialog.
- **E2E:** `reports.spec.ts` spielt den Ablauf im Browser durch (Anlegen, Anzeigen, Bearbeiten, Suchen, Löschen), prüft einen leeren Zeitraum, die Darstellung von 320 bis 1280 px, 44-px-Bedienflächen, Axe-Verstöße und den fehlenden Zugriff für den Service.

## Offen

- Extras lassen sich noch nicht über den Warenkorb bestellen (US13). Die Kennzahl ist auf die gespeicherten `OrderItem.extras` vorbereitet und zeigt sonst „Keine Extras bestellt“.
- Bestellungen von vor US33 haben keinen `cartStartedAt`-Schnappschuss und zählen nicht zur Zeit bis zur Bestellung.
- Versand per E-Mail: [US34](US34-report-email.md). KI-Zusammenfassungen und Maßnahmen: US39/US40.
