# US19 – Bestellung abschicken

Gäste schicken den gemeinsamen Warenkorb ihres Tisches mit „Place order“ ab. Danach öffnet sich die Bestätigung unter `/orders/<id>`. Sie zeigt Tisch, Uhrzeit, Positionen mit Extras und Notiz sowie die Summe. Die Seite lässt sich neu laden. Der Warenkorb ist danach leer.

Die Bestellung läuft in einer Transaktion:

1. Gastzugang und Sitzung prüfen (`GuestSessionAccess`).
2. Den Warenkorb des Tisches sperren (`CartService.lockCart`). Weitere Bestellungen desselben Tisches warten hier.
3. Gibt es zu diesem `submissionKey` schon eine Bestellung, wird sie unverändert zurückgegeben.
4. Warenkorb gegen das aktuelle Menü prüfen und leeren (`CartService.checkOut`). Bestellt wird nur der Stand, den der Gast gesehen hat (siehe unten).
5. Bestellung mit Namen und Preisen zum Zeitpunkt der Abgabe anlegen (`source = QR`). Dazu kommt der Startzeitpunkt des Warenkorbs als Schnappschuss (`cartStartedAt`, für die Auswertungen in US33).
6. Einmal `PreparationTicketService.createForOrder(orderId, tableName, items)` aufrufen. Küche und Schänke erhalten so ihre Aufträge. Die zuständige Station wird pro Position gespeichert.

Schlägt ein Schritt fehl, wird nichts gespeichert und der Warenkorb bleibt unverändert. Ist eine Station pausiert oder hat ein Produkt keine Zuordnung, nennt die Fehlermeldung die betroffenen Positionen. So kann der Gast sie entfernen.

Domänenmodell: [order_domain.mmd](order_domain.mmd)

## Geänderter Warenkorb

Jede Warenkorb-Antwort enthält eine `version`. Sie ändert sich, sobald sich etwas Sichtbares ändert, etwa Menge, Notiz, Extras oder ein Preis im Menü. Der Browser schickt beim Bestellen die Version mit, die der Gast gerade sieht. Hat ein anderer Gast am Tisch inzwischen etwas geändert, wird nichts bestellt. Der Server antwortet mit 409 und dem aktuellen Warenkorb (`cart`). Der Gast prüft ihn und bestellt erneut.

## Doppelte Bestellungen

Der Browser erzeugt pro Bestellversuch einen `submissionKey` (UUID) und schickt ihn bei einem erneuten Versuch nach einem Verbindungsfehler wieder mit. Der Server legt pro Sitzung und Schlüssel höchstens eine Bestellung an (`uk_order_submission`). Ein Schlüssel gilt nur für eine Warenkorb-Version: Der Browser erzeugt einen neuen, sobald sich die Version ändert, und der Server lehnt einen bekannten Schlüssel mit anderer Version ab (422), statt die alte Bestellung zurückzugeben. Bestellen zwei Gäste desselben Tisches gleichzeitig, gewinnt die erste Anfrage. Die zweite findet einen leeren Warenkorb und erhält 422.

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
| `POST /api/orders` | Warenkorb bestellen: `{ "submissionKey": "<uuid>", "cartVersion": "<version>" }`. `201` mit `Location` für eine neue Bestellung, `200` mit derselben Bestellung bei Wiederholung |
| `GET /api/orders` | Alle Bestellungen des eigenen Tisches, neueste zuerst |
| `GET /api/orders/{id}` | Bestätigte Bestellung des eigenen Tisches lesen |

Fehler kommen als Problem Details: 400 fehlender oder ungültiger Schlüssel bzw. Version, 401 ungültiger Zugang, 404 fremde oder unbekannte Bestellung, 409 geschlossene Sitzung, gleichzeitige Bestellung oder geänderter Warenkorb (dann mit `cart`), 422 leerer oder ungültiger Warenkorb, Station nimmt nichts an oder Schlüssel schon für einen anderen Warenkorb benutzt, 503 noch nicht angebunden.

## Offen

- Gast-Login (F03/T01): Sobald US41 auf `main` ist, müssen `/api/order-drafts/**` und `/api/orders/**` in `SecurityConfiguration` für Gäste mit Tisch-Token freigegeben werden.
- Status der Bestellungen für Gäste (US24). Die Liste aller Bestellungen des Tisches gibt es seit [US20](US20-service-order.md).

## Tests

- `OrderIntegrationTests`: Preis-Schnappschüsse, Aufträge pro Station, Wiederholung mit gleichem Schlüssel (auch parallel), Schlüssel mit anderem Warenkorb, geänderter Warenkorb und Preis, zwei Gäste gleichzeitig, pausierte Station, ausverkauftes Produkt, fremde Tische.
- `DemoMenuDataTests`: Das Profil `demo-data` lässt sich bestellen.
- `e2e/guest-order.spec.ts`: Bestellung über die Oberfläche, Bestätigung nach Neuladen, pausierte Schänke, Änderung durch einen anderen Gast, verlorene Antwort mit anschließender neuer Bestellung.
