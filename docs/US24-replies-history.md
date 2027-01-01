# US24 – Antworten auf Rückfragen und Bestellverlauf

Gäste sehen unter `/orders` alle Bestellungen ihres Tisches mit Status und einem Hinweis auf offene Fragen. Unter `/orders/<id>` beantworten sie Rückfragen des Personals ([US23](US23-clarifications.md)) und sehen Korrekturen ([US21](US21-amendments.md)). Mit „Refresh order“ laden sie den aktuellen Stand.

## Ablauf

| Status | Bedeutung |
| --- | --- |
| `SENT` | Offene Frage. Ein noch nicht gesendeter Text steht nur im Browser und lässt sich mit „Discard reply“ entfernen |
| `ANSWERED` | Beantwortet. Gäste des Tisches können die Antwort ändern |
| `CONFIRMED` | Vom Personal mit „Antwort bestätigen“ bestätigt und nicht mehr änderbar |

- Eine Antwort ändert die Bestellung nie. Nach dem Bestätigen korrigiert das Personal sie bei Bedarf wie gewohnt mit „Bestellung korrigieren“.
- Gäste und Personal ändern oder bestätigen nur die Version, die sie sehen. Sonst kommt 409.
- Gäste sehen weder Entwürfe noch Namen des Personals oder Gründe von Korrekturen.
- Der Status der Bestellung ist `IN_PROGRESS`, `DELIVERED` oder `CANCELLED`, berechnet aus den Aufträgen der Stationen.

## API

| Route | Zweck |
| --- | --- |
| `GET /api/orders`, `GET /api/orders/{id}` | Wie bisher ([US19](US19-order.md)), zusätzlich mit `status`, `amendments` und `clarifications` |
| `PUT /api/orders/clarifications/{id}/reply` | Antwort senden oder ändern: `{ "version": 1, "reply": "…" }` (höchstens 500 Zeichen). 404 für Fragen anderer Tische und Entwürfe |
| `POST /api/service/clarifications/{id}/confirmation` | Antwort bestätigen (Service und Leitung): `{ "version": 2 }` |

## Lokale Datenbank

Eine H2-Datenbank aus US23 lehnt die neuen Statuswerte ab. Starte das Backend dann mit `SPRING_DATASOURCE_URL=jdbc:h2:file:./data/gig-us24`. Das legt eine separate Testdatenbank an, die alten Daten bleiben erhalten.

## Offen

- Neue Fragen und Antworten erscheinen erst nach dem Aktualisieren der Seite.

## Tests

- `ClarificationIntegrationTests`: Antworten, Ändern, Bestätigen, fremde Tische, Rollen, Verlauf ohne interne Angaben.
- `order-page.spec.ts`, `orders-page.spec.ts`, `order-clarifications.spec.ts`: Oberfläche.
- `e2e/guest-service-draft.spec.ts`: Frage, Antwort, Bestätigung und Korrektur, Gast bei 320 px.
