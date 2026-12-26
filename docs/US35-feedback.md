# US35 – Gäste-Feedback

Gäste können für ihren Besuch Feedback anlegen, bearbeiten, löschen und ansehen. Ein Eintrag besteht aus einer Bewertung von 1 bis 5 und einem optionalen Text. Der Zugriff ist an die Tisch-Session gebunden: Gäste sehen und ändern nur die Einträge ihrer eigenen Session, andere Tische bekommen 404.

Managersuche, Follow-ups und Zuweisungen an Service-Mitarbeiter stehen in [US36](US36-feedback-follow-ups.md).

## Domänenmodell

Ein Feedback gehört zu genau einer Session (`sessionId`). Die Session-Entity aus F03 gibt es noch nicht, deshalb wird die ID als UUID gespeichert (wie bei Bestellungen in US19). Eine direkte Beziehung kann später ergänzt werden.

- `id`: UUID
- `sessionId`: UUID der Session, kommt immer aus dem Gast-Token
- `tableName`: Tischname als Schnappschuss für die Managersuche (US36); bei älteren Einträgen kann er leer sein
- `rating`: 1–5
- `text`: optional, maximal 1000 Zeichen, wird getrimmt; leerer Text wird `null`
- `createdAt`, `updatedAt`: Serverzeit
- `deleted`: Soft-Delete

Gelöschte Einträge bleiben für Audit und spätere Follow-ups erhalten und werden in Abfragen ausgeblendet.

## API

Alle Routen liegen unter `/api/feedback` und brauchen `Authorization: Bearer <token>`. Die Session wird aus dem Token bestimmt, nie aus dem Request. `/feedback/**` ist in `SecurityConfiguration` als Gastpfad freigegeben und der Controller trägt `@PreAuthorize("permitAll()")`, damit Gäste ohne Mitarbeiter-Login zugreifen können.

| Route | Zweck |
| --- | --- |
| `GET /current` | eigene Einträge der Session lesen (neueste zuerst) |
| `POST /` | Feedback anlegen: `{ "rating": 4, "text": "Sehr freundlich" }` |
| `PUT /{id}` | eigenes Feedback ändern |
| `DELETE /{id}` | eigenes Feedback löschen (Soft-Delete) |

Fehler kommen als Problem Details: 400 ungültiges Rating oder Text zu lang, 401 fehlender/ungültiger Token, 404 unbekannte, gelöschte oder fremde ID, 409 Session geschlossen, 409 gleichzeitige Änderung.

## Lokal testen

Benötigt das Profil `cart-demo` für die Demo-Tische:

```bash
cd backend
./mvnw spring-boot:run -Dspring-boot.run.profiles=cart-demo
```

```bash
cd frontend
npm start
```

Danach `http://localhost:4200/feedback#access=demo-table-1` öffnen. `demo-table-2` ist ein zweiter Tisch, `demo-closed-table` eine geschlossene Session.

```bash
curl -X POST http://localhost:8080/api/feedback \
  -H "Authorization: Bearer demo-table-1" -H "Content-Type: application/json" \
  -d '{"rating":4,"text":"Sehr freundlich"}'

curl http://localhost:8080/api/feedback/current \
  -H "Authorization: Bearer demo-table-1"
```

## Frontend

Die Seite `/feedback` liest das Tisch-Token wie der Warenkorb aus `#access=<token>` und speichert es in `sessionStorage`. Über das Formular kann der Gast Feedback anlegen oder einen bestehenden Eintrag bearbeiten; die Liste zeigt die Einträge der eigenen Session und erlaubt Löschen.

## Tests

```bash
cd backend && ./mvnw test
cd frontend && npm test -- --watch=false && npm run build
cd frontend && npm run test:e2e
```

Die Backend-Tests decken Validierung, Grenzwerte, fremde Tische, geschlossene Sessions, Soft-Delete und ungültige Tokens ab. Der Playwright-Test prüft den kompletten Ablauf im Browser inklusive Sichtbarkeit und Zugriffsschutz zwischen zwei Tischen.

## Offen

- Gast-Login (F03): `GuestSessionAccess` wird später durch echte Sessions ersetzt.
