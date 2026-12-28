# US20 – Bestellung durch den Service und Bestätigung per E-Mail

Servicekräfte schicken den Entwurf eines Tisches ([US18](US18-service-draft.md)) unter `/service/tables/<sessionId>` mit „Bestellung abschicken“ ab. Möchte der Gast eine Bestätigung, wird „Bestätigung per E-Mail senden“ angehakt und seine Adresse eingetragen. Ohne gültige Adresse lässt sich die Bestellung dann nicht abschicken.

Die Bestellung läuft durch denselben `OrderService.submit` wie bei Gästen ([US19](US19-order.md)), nur mit `source = SERVICE`. Es gelten also dieselben Preise, Prüfungen und Stationen, und auch hier verhindern `submissionKey` und `cartVersion` doppelte und ungesehen geänderte Bestellungen.

Unter dem Entwurf stehen alle Bestellungen des Tisches mit dem Stand der Bestätigung. Gäste sehen dieselben Bestellungen unter `/orders` („Orders of your table“ im Warenkorb), auch die vom Service aufgenommenen. Die E-Mail-Adresse sehen sie dort nicht.

## Bestätigung per E-Mail

1. `OrderNotificationService.requestConfirmation` speichert in der Bestelltransaktion einen `OrderReceipt` mit Status `PENDING`.
2. Erst nach dem Commit verschickt `sendConfirmation` die E-Mail in einem eigenen Thread über `EmailClient`.
3. Das Ergebnis steht danach im `OrderReceipt`: `SENT` oder `FAILED` mit Grund (`failure`, z. B. `HTTP 401`).

Ein Fehler beim Versand ändert die Bestellung nicht. Wird dieselbe Bestellung wiederholt abgeschickt, geht keine zweite E-Mail raus.

`EmailClient` versendet Textmails über die [Resend-API](https://resend.com/docs/api-reference/emails/send-email) und kann auch für andere Benachrichtigungen verwendet werden.

Absender und API-Schlüssel stehen in der [Backend-Konfiguration](../backend/src/main/resources/application.properties) unter `gig.email.sender` und `gig.email.token`. Die folgenden Umgebungsvariablen können die Werte beim Start überschreiben.

| Einstellung | Umgebungsvariable | Bedeutung |
| --- | --- | --- |
| `gig.email.token` | `GIG_EMAIL_TOKEN` | Resend-API-Schlüssel mit Versandberechtigung |
| `gig.email.sender` | `GIG_EMAIL_SENDER` | Absenderadresse auf einer verifizierten Domain oder Resends Testadresse |
| `gig.email.url` | `GIG_EMAIL_URL` | Optionale URL, standardmäßig `https://api.resend.com/emails` |

Ohne Schlüssel oder Absender wird nichts verschickt und die Bestätigung als `FAILED` („Not configured“) gespeichert.

## Lokal starten

```bash
cd backend
./mvnw spring-boot:run -Dspring-boot.run.profiles=cart-demo,demo-data,demo-accounts
```

Danach `http://localhost:4200/service/tables` öffnen und als [Service oder Leitung](T01-US41-login.md) anmelden. Nur diese beiden Rollen dürfen für Tische bestellen. Die Gastansicht dazu ist `http://localhost:4200/cart#access=demo-table-1`.

Für den Versandtest ohne eigene Domain kann `onboarding@resend.dev` als Absender verwendet werden. Die Empfängeradresse muss dann die E-Mail-Adresse des Resend-Kontos sein. [Resend-Doku](https://resend.com/docs/guides/neon-integration)

## API

| Route | Zweck |
| --- | --- |
| `POST /api/service/tables/{sessionId}/orders` | Entwurf bestellen: `{ "submissionKey": "<uuid>", "cartVersion": "<version>", "receiptEmail": "<adresse>" }`. `receiptEmail` weglassen oder `null` heißt keine Bestätigung. `201` für eine neue Bestellung, `200` bei Wiederholung |
| `GET /api/service/tables/{sessionId}/orders` | Bestellungen des Tisches mit `receipt` (`email`, `status`) |
| `GET /api/orders` | Bestellungen des eigenen Tisches für Gäste, ohne `receipt` |

Fehler wie in US19. 409 bedeutet hier auch: Der Tisch hat keine offene Sitzung. Kann eine Station Positionen nicht annehmen, stehen deren Namen bei 422 in `unavailableItems`.

## Offen

- Wird der Server während des Versands beendet, bleibt die Bestätigung auf `PENDING`. Ein erneuter Versand ist nicht vorgesehen.
- E-Mail-Adressen werden noch nicht gelöscht. Das sollte mit dem Schließen der Tischsitzung (F03) passieren.

## Tests

- `ServiceOrderIntegrationTests`: `source = SERVICE`, richtige Stationen, Gastansicht, eine E-Mail trotz Wiederholung, gespeicherter Versandfehler, ungültige Adressen, fehlgeschlagene Bestellungen ohne Datensätze. Ein lokaler HTTP-Server prüft das Resend-Request-Format.
- `table-draft-page.spec.ts`, `table-orders.spec.ts`, `orders-page.spec.ts`: Oberfläche.
- `e2e/guest-service-draft.spec.ts`: Service bestellt auf dem Smartphone, die Bestätigung schlägt fehl, der Gast sieht die Bestellung.
