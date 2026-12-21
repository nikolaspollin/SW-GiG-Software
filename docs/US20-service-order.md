# US20 – Bestellung durch den Service und Bestätigung per E-Mail

Servicekräfte schicken den Entwurf eines Tisches ([US18](US18-service-draft.md)) unter `/service/tables/<sessionId>` mit „Bestellung abschicken“ ab. Möchte der Gast eine Bestätigung, wird „Bestätigung per E-Mail senden“ angehakt und seine Adresse eingetragen. Ohne gültige Adresse lässt sich die Bestellung dann nicht abschicken.

Die Bestellung läuft durch denselben `OrderService.submit` wie bei Gästen ([US19](US19-order.md)), nur mit `source = SERVICE`. Es gelten also dieselben Preise, Prüfungen und Stationen, und auch hier verhindern `submissionKey` und `cartVersion` doppelte und ungesehen geänderte Bestellungen.

Unter dem Entwurf stehen alle Bestellungen des Tisches mit dem Stand der Bestätigung. Gäste sehen dieselben Bestellungen unter `/orders` („Orders of your table“ im Warenkorb), auch die vom Service aufgenommenen. Die E-Mail-Adresse sehen sie dort nicht.

## Bestätigung per E-Mail

1. `OrderNotificationService.requestConfirmation` speichert in der Bestelltransaktion einen `OrderReceipt` mit Status `PENDING`.
2. Erst nach dem Commit verschickt `sendConfirmation` die E-Mail in einem eigenen Thread über `EmailClient`.
3. Das Ergebnis steht danach im `OrderReceipt`: `SENT` oder `FAILED` mit Grund (`failure`, z. B. `HTTP 401`).

Ein Fehler beim Versand ändert die Bestellung nicht. Wird dieselbe Bestellung wiederholt abgeschickt, geht keine zweite E-Mail raus.

`EmailClient` nutzt die REST-API von [Brevo](https://developers.brevo.com/reference/sendtransacemail) und ist nicht an Bestellungen gebunden, kann also auch für Einladungen (US02) und Berichte (US34) verwendet werden.

| Einstellung | Umgebungsvariable | Bedeutung |
| --- | --- | --- |
| `gig.email.token` | `GIG_EMAIL_TOKEN` | API-Schlüssel. Nicht einchecken |
| `gig.email.sender` | `GIG_EMAIL_SENDER` | Bei Brevo bestätigte Absenderadresse |
| `gig.email.url` | `GIG_EMAIL_URL` | Nur für einen anderen Endpunkt, Standard ist Brevo |

Ohne Schlüssel oder Absender wird nichts verschickt und die Bestätigung als `FAILED` („Not configured“) gespeichert.

## Lokal starten

```bash
cd backend
GIG_EMAIL_TOKEN=<schlüssel> GIG_EMAIL_SENDER=<absender> ./mvnw spring-boot:run -Dspring-boot.run.profiles=cart-demo,demo-data
```

Danach `http://localhost:4200/service/tables` öffnen. Die Gastansicht dazu ist `http://localhost:4200/cart#access=demo-table-1`.

## API

| Route | Zweck |
| --- | --- |
| `POST /api/service/tables/{sessionId}/orders` | Entwurf bestellen: `{ "submissionKey": "<uuid>", "cartVersion": "<version>", "receiptEmail": "<adresse>" }`. `receiptEmail` weglassen oder `null` heißt keine Bestätigung. `201` für eine neue Bestellung, `200` bei Wiederholung |
| `GET /api/service/tables/{sessionId}/orders` | Bestellungen des Tisches mit `receipt` (`email`, `status`) |
| `GET /api/orders` | Bestellungen des eigenen Tisches für Gäste, ohne `receipt` |

Fehler wie in US19. 409 bedeutet hier auch: Der Tisch hat keine offene Sitzung. Kann eine Station Positionen nicht annehmen, stehen deren Namen bei 422 in `unavailableItems`.

## Offen

- Login (US41): `ServiceOrderController` braucht wie `ServiceDraftController` `@PreAuthorize("hasAnyRole('SERVICE', 'MANAGER')")`. `/orders` ist im Vorschlag für #8 schon für Gäste freigegeben.
- Echter Versand: Es fehlt noch ein Brevo-Konto mit Schlüssel und bestätigtem Absender. Getestet ist bisher gegen einen lokalen HTTP-Server.
- Wird der Server während des Versands beendet, bleibt die Bestätigung auf `PENDING`. Ein erneuter Versand ist nicht vorgesehen.
- E-Mail-Adressen werden noch nicht gelöscht. Das sollte mit dem Schließen der Tischsitzung (F03) passieren.

## Tests

- `ServiceOrderIntegrationTests`: `source = SERVICE`, richtige Stationen, Gastansicht, eine E-Mail trotz Wiederholung, gespeicherter Versandfehler, ungültige Adressen, fehlgeschlagene Bestellungen ohne Datensätze.
- `table-draft-page.spec.ts`, `table-orders.spec.ts`, `orders-page.spec.ts`: Oberfläche.
- `e2e/guest-service-draft.spec.ts`: Service bestellt auf dem Smartphone, die Bestätigung schlägt fehl, der Gast sieht die Bestellung.
