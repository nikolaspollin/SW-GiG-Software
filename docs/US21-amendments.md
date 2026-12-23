# US21 – Bestellungen korrigieren

Servicekräfte korrigieren eine abgeschickte Bestellung unter `/service/tables/<sessionId>` mit „Bestellung korrigieren“: Menge oder Notiz ändern oder eine Position mit Menge 0 entfernen. Ein Grund ist Pflicht. Unter „Korrekturen“ (`/service/amendments`) lassen sich alle Korrekturen nach Tisch, Status und Tag suchen.

Die ursprüngliche Bestellung (`CustomerOrder`) bleibt unverändert. Angezeigt wird sie mit allen übernommenen Korrekturen, auch in der Gastansicht. Es gelten weiter die Preise vom Zeitpunkt der Bestellung.

## Ablauf

| Status | Bedeutung |
| --- | --- |
| `APPLIED` | Keine betroffene Station hatte begonnen. Auftrag und Summe sind sofort geändert. Ohne verbleibende Positionen wird der Auftrag der Station storniert |
| `PENDING` | Mindestens eine Station hat begonnen. Es ändert sich nichts, bis sie zustimmt ([US22](US22-amendment-approval.md)). Bis dahin kann der Service die Korrektur bearbeiten oder zurückziehen |
| `REJECTED` | Von einer Station abgelehnt, die Bestellung bleibt unverändert |
| `CANCELLED` | Zurückgezogen, bleibt für den Verlauf gespeichert |

- Eine Korrektur gilt immer als Ganzes. Stationen beginnen ganze Aufträge, deshalb zählt der Status des Auftrags und nicht der einzelnen Position.
- Während einer Korrektur sind die Aufträge der Bestellung gesperrt. Eine Station kann also nicht gleichzeitig beginnen.
- Pro Position gibt es höchstens eine offene Korrektur. Ausgelieferte und stornierte Positionen lassen sich nicht korrigieren.
- Eine höhere Menge geht nur, wenn das Produkt verfügbar ist und die Station Bestellungen annimmt.
- Jeder Schritt steht mit Person, Zeit, Grund und Änderungen im Verlauf (`history`).

## API

| Route | Zweck |
| --- | --- |
| `POST /api/service/orders/{orderId}/amendments` | Korrektur anlegen: `{ "reason": "…", "changes": [{ "itemId": "<uuid>", "quantity": 2, "note": "…" }] }`. Ohne `note` bleibt die Notiz gleich |
| `PUT /api/service/amendments/{id}` | Offene Korrektur ersetzen, zusätzlich mit der zuletzt gesehenen `version` |
| `DELETE /api/service/amendments/{id}` | Offene Korrektur zurückziehen |
| `GET /api/service/amendments` | Suche mit `tableName`, `status`, `from` (einschließlich), `until` (ausschließlich), `page`, `size` und `sort` (`createdAt` oder `updatedAt`) |

`GET /api/service/tables/{sessionId}/orders` liefert die Korrekturen jeder Bestellung in `amendments`.

Fehler: 409 bei geschlossenem Tisch, veralteter `version`, schon offener oder abgeschlossener Korrektur und ausgelieferten Positionen. 422 bei unveränderten oder unbekannten Positionen und nicht möglichen höheren Mengen. Der Grund steht in `detail`.

## Offen

- Login (US41): `AmendmentController` braucht `@PreAuthorize("hasAnyRole('SERVICE', 'MANAGER')")`, die Route `service/amendments` den `roleGuard` und `AmendmentIntegrationTests` `@WithManagerSession`. Bis dahin steht als Person „Service“ im Verlauf.
- Extras lassen sich erst ändern, wenn Produkte welche haben (US13).
- Offene Korrekturen geschlossener Tische kann man nur über die API zurückziehen.
