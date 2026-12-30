# US17 – Warenkorb

Alle Gäste an einem Tisch teilen sich einen Warenkorb. Sie können bei einer Position Portionen, Extras und Notiz ändern oder die Position entfernen. Preise kommen immer vom Server und werden bei jeder Anfrage mit dem aktuellen Menü neu berechnet. Ist ein Produkt oder Extra nicht mehr verfügbar, zeigt die Position einen Fehler und der Warenkorb hat keine Summe, bis sie angepasst oder entfernt wird.

Positionen werden über die Menüseite (US10) hinzugefügt. Der Editor (`frontend/src/app/shared/order-item-editor/order-item-editor.ts`) funktioniert auch ohne bestehende Position und kann dort zum Hinzufügen eingebunden werden.

Domänenmodell: [cart_domain.mmd](cart_domain.mmd)

## Lokal starten

Benötigt Java 25 und Node/npm.

```bash
cd backend
./mvnw spring-boot:run -Dspring-boot.run.profiles=cart-demo
```

```bash
cd frontend
npm ci
npm start
```

Danach `http://localhost:4200/cart#access=demo-table-1` öffnen. `demo-table-2` ist ein zweiter Tisch, `demo-closed-table` eine geschlossene Sitzung. Diese Zugänge gibt es nur im Profil `cart-demo`. Ohne das Profil antworten alle Warenkorb-Routen mit 503, bis der Gast-Login angebunden ist.

Die Produkte kommen aus der Produktverwaltung (US11). Gäste können aktive, verfügbare Produkte aus den gerade sichtbaren Kategorien der aktuellen Speisekarte hinzufügen. Mit dem zusätzlichen Profil `demo-data` (`-Dspring-boot.run.profiles=cart-demo,demo-data`) gibt es Pasta und Mineralwasser samt Stationen, siehe [US19](US19-order.md).

Positionen lassen sich auch direkt über die API anlegen. Die Produkt-ID liefert `GET /api/guest/menu`:

```bash
curl -X POST http://localhost:8080/api/order-drafts/current/items \
  -H "Authorization: Bearer demo-table-1" -H "Content-Type: application/json" \
  -d '{"productId":"<Produkt-ID>","quantity":2,"note":"","extras":[]}'
```

## API

Alle Routen liegen unter `/api/order-drafts` und brauchen `Authorization: Bearer <token>`. Die Sitzung wird aus dem Token bestimmt, nie aus der Anfrage.

| Route | Zweck |
| --- | --- |
| `GET /current` | Warenkorb lesen (legt keinen an) |
| `POST /current/items` | Position hinzufügen: `{ productId, quantity, note, extras: [{ extraId, quantity }] }` |
| `PUT /current/items/{id}` | Position ändern |
| `DELETE /current/items/{id}` | Position entfernen |
| `POST /current/validate` | Warenkorb prüfen, bestellt nichts (bestellen: [US19](US19-order.md)) |
| `GET /products/{id}` | Aktueller Preis und Extras eines Produkts für den Editor |

Grenzen: 1–99 Portionen, Notiz bis 500 Zeichen, 100 Positionen pro Warenkorb, 50 Extras pro Position.

Der Positionseditor bietet die Extras des Produkts und seiner Kategorie an. Aufpreis und Maximalmenge gelten pro Portion. Je Extra sind höchstens 10 Stück pro Portion möglich.

Fehler kommen als Problem Details: 400 ungültige Eingabe, 401 ungültiger Zugang, 404 unbekannte Position, 409 geschlossene Sitzung oder gleichzeitige Änderung, 422 Produkt/Extra nicht verfügbar, 503 noch nicht angebunden.

## Offen

- Gast-Login (F03/T01): `guestSessionAccess` in `CartDependencies` ersetzen.

## Tests

```bash
cd backend && ./mvnw test
cd frontend && npm test -- --watch=false && npm run test:e2e
```

Die Browsertests starten Backend und Frontend auf den Ports 18080/4201 mit einer In-Memory-Datenbank und nutzen das installierte Chrome. `e2e/guest-cart.spec.ts` legt sich dafür eigene Produkte und Stationen an.
