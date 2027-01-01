# US23 – Rückfragen zu unklaren Notizen

Hat eine bestellte Position eine Notiz, können Servicekräfte unter `/service/tables/<sessionId>` mit „Rückfrage stellen“ eine Frage an den Gast vorbereiten. „Frage von KI vorschlagen“ füllt das Textfeld mit einer Frage zur Notiz. Unter „Rückfragen“ (`/service/clarifications`) lassen sich alle Rückfragen nach Tisch, Status und Tag suchen.

Nur Service und Leitung haben Zugriff ([Login](T01-US41-login.md)).

## Ablauf

| Status | Bedeutung |
| --- | --- |
| `DRAFT` | Entwurf. Kann bearbeitet, gelöscht oder mit „Freigeben und senden“ gesendet werden |
| `SENT` | Vom Personal freigegeben und nicht mehr änderbar. Gespeichert wird, wer wann freigegeben hat |
| `ANSWERED`, `CONFIRMED` | Vom Gast beantwortet und danach vom Personal bestätigt ([US24](US24-replies-history.md)) |

- Die KI liefert nur einen Text. Gespeichert wird er erst mit „Entwurf speichern“, gesendet erst nach der Freigabe. Bestellung, Produkte, Extras und Allergene ändern sich nie.
- Fällt die KI aus oder ist sie nicht eingerichtet, schreibt das Personal die Frage selbst.
- Der Entwurf merkt sich die Notiz, auf die er sich bezieht, auch wenn sie später korrigiert wird ([US21](US21-amendments.md)).

## KI-Dienst

`AiClient` ist nicht an Rückfragen gebunden und kann auch für die anderen KI-Funktionen verwendet werden. Er spricht das verbreitete „Chat Completions“-Format (`model` und `messages` in der Anfrage, `choices[0].message.content` in der Antwort), der Anbieter ist also reine Konfiguration.

| Einstellung | Umgebungsvariable | Bedeutung |
| --- | --- | --- |
| `gig.ai.url` | `GIG_AI_URL` | Vollständige Adresse des Endpunkts, meist mit `/v1/chat/completions` am Ende |
| `gig.ai.model` | `GIG_AI_MODEL` | Name des Modells beim Anbieter |
| `gig.ai.token` | `GIG_AI_TOKEN` | API-Schlüssel. Nicht einchecken. Darf bei lokalen Modellen fehlen |
| `gig.ai.reasoning-effort` | `GIG_AI_REASONING_EFFORT` | Optional für alle KI-Funktionen. Leer lassen, wenn der Anbieter `reasoning_effort` nicht unterstützt. [Lokales Beispiel](US31-US32-batches.md#ki-und-ausfall) |

Ohne Adresse oder Modell wird nichts verschickt. Übertragen werden nur der Name der Position und die Notiz, weder Tisch noch Bestellnummer. Die Notiz ist Freitext und kann Persönliches wie Allergien enthalten. Das ist bei der Wahl des Anbieters zu beachten.

## API

| Route | Zweck |
| --- | --- |
| `POST /api/service/orders/{orderId}/clarifications/suggestion` | Vorschlag holen, ohne etwas zu speichern: `{ "itemId": "<uuid>" }` → `{ "question": "…" }`. 503, wenn die KI keine brauchbare Antwort liefert |
| `POST /api/service/orders/{orderId}/clarifications` | Entwurf anlegen: `{ "itemId": "<uuid>", "question": "…" }` |
| `PUT /api/service/clarifications/{id}` | Entwurf ändern: `{ "version": 0, "question": "…" }` |
| `POST /api/service/clarifications/{id}/send` | Freigeben und senden: `{ "version": 0 }` |
| `POST /api/service/clarifications/{id}/suggestion` | Vorschlag zur gespeicherten Notiz des Entwurfs, auch nach einer Korrektur der Bestellung |
| `DELETE /api/service/clarifications/{id}?version=0` | Nur die angezeigte Version des Entwurfs löschen |
| `GET /api/service/clarifications` | Suche mit `tableName`, `status`, `from` (einschließlich), `until` (ausschließlich), `page`, `size` und `sort` (`createdAt`) |

`GET /api/service/tables/{sessionId}/orders` liefert die Rückfragen jeder Bestellung in `clarifications`.

Fehler: 409 bei geschlossenem Tisch, veralteter `version` oder schon gesendeter Rückfrage. 422, wenn die Position keine Notiz hat oder nicht mehr zur Bestellung gehört.

## Offen

- Es ist noch kein Anbieter ausgewählt. Getestet ist bisher gegen einen lokalen HTTP-Server.

## Tests

- `ClarificationIntegrationTests`: Anfrage an die KI, Ausfall und unbrauchbare Antworten, Entwurf bis Freigabe, Rollen, Suche, unveränderte Bestellung.
- `order-clarifications.spec.ts`, `clarification-list-page.spec.ts`: Oberfläche.
- `e2e/guest-service-draft.spec.ts`: Rückfrage bei 320 px ohne und mit KI.
