# US19 – Bestellung abschicken

Gäste schicken den gemeinsamen Warenkorb ihres Tisches mit „Place order“ ab. Danach öffnet sich die Bestätigung unter `/orders/<id>`. Sie zeigt Tisch, Uhrzeit, Positionen mit Extras und Notiz sowie die Summe. Die Seite lässt sich neu laden. Der Warenkorb ist danach leer.

Die Bestellung läuft in einer Transaktion:

1. Gastzugang und Sitzung prüfen (`GuestSessionAccess`).
2. Den Warenkorb des Tisches sperren (`CartService.lockCart`). Weitere Bestellungen desselben Tisches warten hier.
3. Gibt es zu diesem `submissionKey` schon eine Bestellung, wird sie unverändert zurückgegeben.
4. Warenkorb gegen das aktuelle Menü prüfen und leeren (`CartService.checkOut`).
5. Bestellung mit Namen und Preisen zum Zeitpunkt der Abgabe anlegen (`source = QR`).
6. Einmal `PreparationTicketService.createForOrder(orderId, tableName, items)` aufrufen. Küche und Schänke erhalten so ihre Aufträge. Die zuständige Station wird pro Position gespeichert.

Schlägt ein Schritt fehl, wird nichts gespeichert und der Warenkorb bleibt unverändert. Ist eine Station pausiert oder hat ein Produkt keine Zuordnung, nennt die Fehlermeldung die betroffenen Positionen. So kann der Gast sie entfernen.

Domänenmodell: [order_domain.mmd](order_domain.mmd)

## Doppelte Bestellungen

Der Browser erzeugt pro Bestellversuch einen `submissionKey` (UUID) und schickt ihn bei einem erneuten Versuch nach einem Verbindungsfehler wieder mit. Der Server legt pro Sitzung und Schlüssel höchstens eine Bestellung an (`uk_order_submission`). Ändert sich der Warenkorb, gibt es einen neuen Schlüssel. Bestellen zwei Gäste desselben Tisches gleichzeitig, gewinnt die erste Anfrage. Die zweite findet einen leeren Warenkorb und erhält 422.

## Lokal starten

```bash
cd backend
./mvnw spring-boot:run -Dspring-boot.run.profiles=cart-demo,demo-data
```

`demo-data` legt einmalig die Kategorien „Hauptgerichte“ und „Getränke“ mit Pasta und Mineralwasser an. Dazu kommen die Stationen „Küche“ und „Schänke“ mit passenden Zuordnungen. Danach wie in [US17](US17-cart.md) beschrieben Positionen hinzufügen und unter `http://localhost:4200/cart#access=demo-table-1` bestellen.

## API

Alle Routen brauchen `Authorization: Bearer <token>`. Die Sitzung wird aus dem Token bestimmt.

| Route | Zweck |
| --- | --- |
| `POST /api/orders` | Warenkorb bestellen: `{ "submissionKey": "<uuid>" }`. `201` mit `Location` für eine neue Bestellung, `200` mit derselben Bestellung bei Wiederholung |
| `GET /api/orders/{id}` | Bestätigte Bestellung des eigenen Tisches lesen |

Fehler kommen als Problem Details: 400 fehlender oder ungültiger Schlüssel, 401 ungültiger Zugang, 404 fremde oder unbekannte Bestellung, 409 geschlossene Sitzung oder gleichzeitige Bestellung, 422 leerer oder ungültiger Warenkorb bzw. Station nimmt nichts an, 503 noch nicht angebunden.

## Offen

- Gast-Login (F03/T01): Sobald US41 auf `main` ist, müssen `/api/order-drafts/**` und `/api/orders/**` in `SecurityConfiguration` für Gäste mit Tisch-Token freigegeben werden.
- Service-Bestellungen mit `source = SERVICE` und Bestätigungsnachricht (US20).
- Bestellverlauf und Status für Gäste (US24). Bis dahin ist die Bestätigung nur über ihre Adresse erreichbar.

## Tests

- `OrderIntegrationTests`: Preis-Schnappschüsse, Aufträge pro Station, Wiederholung mit gleichem Schlüssel (auch parallel), zwei Gäste gleichzeitig, pausierte Station, ausverkauftes Produkt, fremde Tische.
- `DemoMenuDataTests`: Das Profil `demo-data` lässt sich bestellen.
- `e2e/guest-order.spec.ts`: Bestellung über die Oberfläche, Bestätigung nach Neuladen, pausierte Schänke.
