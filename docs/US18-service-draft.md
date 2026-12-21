# US18 – Bestellentwurf durch den Service

Servicekräfte wählen unter „Bestellaufnahme“ (`/service/tables`) einen offenen Tisch und pflegen dessen Bestellentwurf: Produkt suchen und hinzufügen, Portionen, Extras und Notiz ändern, Position entfernen.

Der Entwurf ist der gemeinsame Warenkorb des Tisches aus [US17](US17-cart.md). Gäste sehen die Positionen also sofort in ihrem Warenkorb und umgekehrt. Beide Wege laufen durch `CartService`, deshalb gelten dieselben Prüfungen, Grenzen und Preise. Das Abschicken ist in [US20](US20-service-order.md) beschrieben.

Die Tischliste lässt sich nach Tischname, nach dem Tag der letzten Änderung und nach „Nur mit Entwurf“ filtern. Sie ist seitenweise und nach Tisch oder letzter Änderung sortierbar. Dafür speichert `OrderDraft` jetzt `updatedAt`. Warenkörbe von vor dieser Änderung haben dort keinen Wert und erscheinen bei der Suche nach Datum erst nach der nächsten Änderung.

## Lokal starten

```bash
cd backend
./mvnw spring-boot:run -Dspring-boot.run.profiles=cart-demo,demo-data
```

Danach `http://localhost:4200/service/tables` öffnen. Das Profil `cart-demo` stellt „Tisch 1“ und „Tisch 2“ bereit. Ohne das Profil antworten die Tisch-Routen mit 503.

## API

| Route | Zweck |
| --- | --- |
| `GET /api/service/tables` | Offene Tische. Filter: `tableName`, `withDraft`, `from` (einschließlich) und `until` (ausschließlich) als Zeitpunkte. Dazu `page`, `size` und `sort` (`tableName` oder `updatedAt`, jeweils `,asc`/`,desc`) |
| `GET /api/service/tables/{sessionId}/draft` | Entwurf lesen |
| `POST /api/service/tables/{sessionId}/draft/items` | Position hinzufügen (Eingabe wie in US17) |
| `PUT /api/service/tables/{sessionId}/draft/items/{itemId}` | Position ändern |
| `DELETE /api/service/tables/{sessionId}/draft/items/{itemId}` | Position entfernen |
| `GET /api/service/products` | Bestellbare Produkte, Filter `name`, seitenweise |
| `GET /api/service/products/{id}` | Produkt mit Extras für den Editor |

Fehler wie in US17. 409 bedeutet hier auch: Der Tisch hat keine offene Sitzung.

## Offen

- Login (US41): Die Routen brauchen `@PreAuthorize` für Service und Manager, die Seiten den Routen-Schutz. Sie liegen bewusst nicht unter `/order-drafts`, weil dieser Pfad für Gäste ohne Login offen ist.
- Sitzungen (F03): `openTables` in `CartDependencies` durch die echten Tischsitzungen ersetzen.

## Tests

- `ServiceDraftIntegrationTests`: Positionen pflegen, gemeinsamer Entwurf mit Gästen, gleiche Prüfungen, geschlossene Tische, Seiten, Sortierung, Suche nach Tisch und Datum.
- `table-list-page.spec.ts`, `table-draft-page.spec.ts`: Oberfläche.
- `e2e/guest-service-draft.spec.ts`: Bestellung aufnehmen und beim Gast sehen, Suche auf dem Smartphone, Barrierefreiheit.
