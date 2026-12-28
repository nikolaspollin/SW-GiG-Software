# US34 – Auswertung per E-Mail senden

Die Leitung kann eine gespeicherte Auswertung aus [US33](US33-reports.md) an eine E-Mail-Adresse schicken. Dazu in der Detailansicht einer Auswertung „Per E-Mail senden“ klicken, die Adresse eintragen und absenden.

Die E-Mail wird sofort in der Anfrage verschickt, nicht im Hintergrund. Die Antwort ist `204`, wenn der E-Mail-Dienst die Nachricht angenommen hat, sonst ein Fehler. Die Auswertung selbst bleibt dabei unverändert: Beim Senden wird nichts gespeichert und die `version` bleibt gleich. Nach einem Fehler bleibt der Dialog mit der eingetragenen Adresse offen und „Senden“ versucht es noch einmal.

## Inhalt der E-Mail

Der Betreff ist „Auswertung – <Name> (<Zeitraum>)“, Zeilenumbrüche im Namen werden dabei zu Leerzeichen. Der Text enthält:

- Name, Zeitraum in `TT.MM.JJJJ`, Filter („Tisch: … · Quelle: …“ oder „Alle Bestellungen“) und wer die Auswertung angelegt hat
- Bestellungen gesamt mit QR-/Service-Aufteilung, QR-Anteil in Prozent, Zeit bis zur Bestellung als Durchschnitt in Sekunden
- die fünf häufigsten Extras mit Menge und Anzahl Bestellungen
- Korrekturen gesamt und nach Status

Leere Daten stehen als „Keine Daten“ bzw. „Keine Extras bestellt“ in der Mail; bei einem komplett leeren Zeitraum steht nur „Keine Daten im gewählten Zeitraum.“ Es gehen nur zusammengefasste Kennzahlen raus, keine Gast- oder Bestelldaten im Einzelnen.

## Versand

`ReportNotificationService` lädt die Auswertung über `ReportService.get` (inklusive Kennzahlen) und schickt sie über `EmailClient` an die REST-API des E-Mail-Dienstes. Der HTTP-Aufruf läuft außerhalb der Datenbanktransaktion.

Die Einstellungen sind dieselben wie für Bestellbestätigungen ([US20](US20-service-order.md)):

| Einstellung | Umgebungsvariable | Bedeutung |
| --- | --- | --- |
| `gig.email.token` | `GIG_EMAIL_TOKEN` | API-Schlüssel. Nicht einchecken |
| `gig.email.sender` | `GIG_EMAIL_SENDER` | Bestätigte Absenderadresse |
| `gig.email.url` | `GIG_EMAIL_URL` | Anderer Endpunkt, Standard ist Brevo |

Ohne Schlüssel oder Absender antwortet der Endpunkt mit `503` („Der E-Mail-Versand ist nicht eingerichtet.“), bei einem Fehler des Dienstes mit `502` („Die E-Mail konnte nicht gesendet werden. Bitte erneut versuchen.“). Der Grund wird nur geloggt (z. B. `HTTP 503`), nicht an den Client gegeben und nie mit Adresse oder Nachrichtentext.

## API

| Route | Zweck |
| --- | --- |
| `POST /api/reports/{id}/send` | Auswertung mit der angezeigten Version senden (`{ "recipient": "manager@example.com", "version": 0 }`). `204` bei Erfolg |

Fehlercodes:

- `400` ungültige Adresse oder Eingaben, ungültige Auswertungs-ID
- `401` nicht angemeldet, `403` falsche Rolle
- `404` unbekannte Auswertung
- `409` Auswertung wurde seit dem Öffnen geändert. Vor dem Versand erneut öffnen.
- `502` der E-Mail-Dienst hat den Versand nicht angenommen
- `503` E-Mail-Versand ist nicht eingerichtet

Antworten und Fehler tragen `Cache-Control: no-store`. Die Adresse wird nur für diesen einen Versand verwendet und nicht gespeichert.

## Berechtigungen

Der Endpunkt liegt im `ReportController` und gilt damit wie die übrigen Auswertungs-Routen nur für `MANAGER`. Der Dialog „Per E-Mail senden“ erscheint nur auf der Manager-Seite `/admin/reports`.

## Frontend

In der Detailansicht gibt es neben „Schließen“ den Button „Per E-Mail senden“. Er öffnet einen Dialog mit E-Mail-Feld (Pflicht, Format, maximal 254 Zeichen). Ungültige Adressen zeigen einen Hinweis und lassen „Senden“ deaktiviert. Nach Erfolg schließt sich der Dialog und die Seite meldet „Auswertung an … gesendet.“; bei einem Fehler bleibt der Dialog offen und zeigt die Servermeldung.

## Lokal testen

Backend und Frontend starten wie in [US33](US33-reports.md). Ohne `GIG_EMAIL_TOKEN` und `GIG_EMAIL_SENDER` zeigt der Versand die 503-Meldung. Für einen echten Versand die beiden Werte setzen (siehe US20). Gegen einen lokalen HTTP-Server geht es z. B. mit `GIG_EMAIL_URL=http://localhost:9000/mail GIG_EMAIL_TOKEN=test GIG_EMAIL_SENDER=gig@example.com`.

## Tests

- **Backend:** `ReportEmailIntegrationTests` prüft Betreff und Inhalt der Mail (Zeitraum, Filter, Kennzahlen, Extras, Korrekturen, „Keine Daten“), dass die Auswertung unverändert bleibt, Fehler des Mail-Dienstes (`502`) mit erneutem Versuch, ungültige Adressen, unbekannte Auswertung und Rollen (`401`/`403`). `ReportEmailNotConfiguredTests` deckt die `503`-Antwort ohne Zugangsdaten ab.
- **Frontend:** Unit-Tests für Dialog (leeres Feld, ungültige Adresse, gültige Adresse, Fehler mit erneutem Versuch, Abbrechen, Escape, busy) und die Seite (Erfolg mit Statusmeldung, Fehler mit offenem Dialog und Retry).
- **E2E:** `reports.spec.ts` prüft den Dialog im Browser mit ungültiger Adresse und nicht eingerichtetem Versand, Retry, Fokus, Axe und die Darstellung von 320 bis 1280 px.
