# US39 – KI-Zusammenfassungen gespeicherter Auswertungen

Die Leitung kann zu einer gespeicherten Auswertung aus [US33](US33-reports.md) eine KI-Zusammenfassung erstellen, als Entwurf bearbeiten, durchsuchen, löschen und nach einer Zahlenprüfung freigeben. Die Zusammenfassungen erscheinen in der Detailansicht der Auswertung unter „KI-Zusammenfassungen“.

## Ablauf

| Status | Bedeutung |
| --- | --- |
| `DRAFT` | Entwurf der KI oder der Leitung. Kann bearbeitet, freigegeben oder gelöscht werden |
| `APPROVED` | Freigegeben. Kann nicht mehr bearbeitet werden, ist aber für US40 sichtbar |

- „Zusammenfassung vorschlagen“ erzeugt mit den aktuellen Kennzahlen einen Entwurf. Ist die KI nicht erreichbar oder liefert sie keine brauchbare Antwort, erscheint eine Fehlermeldung (`503`) und es wird nichts gespeichert. Die Auswertung bleibt unverändert nutzbar.
- Gespeichert werden die Zusammenfassung, ein unveränderlicher **Report-Snapshot** (Zeitraum, Filter, Kennzahlen, Report-Version) und die **Prompt-Version** (`report-summary-v1`). Spätere Änderungen der Auswertung verändern bestehende Snapshots nicht.
- „Freigeben“ prüft vorher die Zahlen im Text gegen den Snapshot. Passt eine Zahl nicht, bleibt der Entwurf offen und die Antwort nennt die abweichende Angabe (`409`). Nach einer Korrektur kann erneut freigegeben werden.
- Freigegebene Zusammenfassungen sind schreibgeschützt (`409` beim Bearbeiten). Beim Löschen einer Auswertung werden ihre Zusammenfassungen und Snapshots mitgelöscht.

## Was die KI bekommt

An den KI-Dienst gehen nur aggregierte Werte aus dem Snapshot:

- Zeitraum (`from`, `until`)
- Bestellungen gesamt, QR-Bestellungen, Service-Bestellungen
- QR-Anteil in Prozent (gerundet), Anzahl getimter Bestellungen, durchschnittliche Zeit bis zur Bestellung in Sekunden (eine Nachkommastelle)
- die häufigen Extras mit Name, Menge und Anzahl Bestellungen
- Korrekturen gesamt und je Status
- ob nach Quelle (QR/SERVICE) oder Tisch gefiltert wurde (ohne Tisch- oder Personennamen)

Nicht an die KI gehen Report-Name, Name der Leitung oder anderer Mitarbeiter, Gastdaten, Bestell-IDs, Notizen oder der freie Tabellenfilter-Text.

Der Prompt fordert einen kurzen deutschen Management-Entwurf mit 2 bis 5 Sätzen und festen Zahlenformaten (`67 %`, `3,4 s`, `4×`). Antworten über 4000 Zeichen oder leere Antworten gelten als nicht verfügbar.

## Zahlenprüfung

`SummaryMetricCheck` liest vor der Freigabe alle Zahlen aus dem Text und vergleicht sie mit dem Snapshot:

- Angaben wie „6 Bestellungen“, „4 per QR-Code“, „2 durch den Service“ und „3 Korrekturen“ werden mit der jeweiligen Kennzahl verglichen. Bei anderen Formulierungen muss die Zahl unter den gespeicherten Anzahlen vorkommen.
- Prozentangaben müssen zum gerundeten QR-Anteil passen (ganzzahlig oder mit einer Nachkommastelle, Komma oder Punkt).
- Zeiten in Sekunden müssen zur auf eine Nachkommastelle gerundeten durchschnittlichen Zeit passen; ohne Messwerte sind keine Zeitangaben erlaubt.
- Mengen mit `×`/`x`/`mal` müssen zur Menge eines Extras passen.
- Datumsangaben müssen dem Anfang oder Ende des Zeitraums entsprechen (z. B. `10.12.2026`, `10.12.` oder `2026-12-10`). Einzelne Teile des Datums gelten nicht als Anzahlen.
- Wörter wie „zwei“ statt Ziffern werden nicht geprüft; der Prompt verlangt Ziffern.

Abweichungen werden als `409` mit den betroffenen Angaben gemeldet, z. B. „Die Zusammenfassung passt nicht zu den Kennzahlen (99 %). Bitte korrigiere den Entwurf.“

## API

| Route | Zweck | Erfolg |
| --- | --- | --- |
| `POST /api/reports/{reportId}/summaries` | KI-Entwurf aus den aktuellen Kennzahlen erzeugen | `201` mit `Location` und Entwurf |
| `GET /api/report-summaries?reportId=&status=&query=&page=&size=&sort=` | Suche/Liste (`createdAt`/`updatedAt`, max. 50 pro Seite) | `200` `PagedModel` |
| `GET /api/report-summaries/{id}` | Detail inklusive Snapshot | `200` |
| `PUT /api/report-summaries/{id}` | Entwurf bearbeiten (`{ "version": n, "text": "..." }`) | `200` |
| `POST /api/report-summaries/{id}/approve` | Zahlen prüfen und freigeben (`{ "version": n }`) | `200` |
| `DELETE /api/report-summaries/{id}?version=n` | Zusammenfassung löschen | `204` |

Fehler:

- `400` ungültige Eingaben, ungültige ID, ungültige Sortierung oder Seite zu groß
- `401` nicht angemeldet, `403` falsche Rolle
- `404` unbekannte Auswertung oder Zusammenfassung
- `409` veraltete Version, freigegebene Zusammenfassung bearbeiten, bereits freigegeben, Zahl passt nicht zu den Kennzahlen
- `503` KI nicht eingerichtet oder nicht verfügbar/leere/zu lange Antwort

Alle Antworten und Fehler tragen `Cache-Control: no-store`. Die Endpunkte liegen im `ReportSummaryController` und sind damit nur für `MANAGER` erlaubt.

## KI-Dienst

`ReportSummaryAdvisor` nutzt den vorhandenen `AiClient` aus [US23](US23-clarifications.md) und spricht dasselbe Chat-Completions-Format. Die Konfiguration erfolgt über `gig.ai.url`/`GIG_AI_URL`, `gig.ai.model`/`GIG_AI_MODEL` und optional `gig.ai.token`/`GIG_AI_TOKEN`. Ohne Adresse oder Modell wird nichts verschickt (`503`). Die Antwort des Anbieters wird nicht geloggt; im Log steht nur der technische Grund (z. B. `HTTP 500`, `Empty answer`, `Not configured`).

Der KI-Aufruf läuft außerhalb der Datenbanktransaktion. Zuerst werden die Kennzahlen gelesen, dann wird die KI gefragt und erst bei Erfolg werden Snapshot und Entwurf gespeichert.

## Frontend

In der Auswertungs-Detailansicht zeigt der Bereich „KI-Zusammenfassungen“ (Komponente `ReportSummaries`):

- Button „Zusammenfassung vorschlagen“ mit Wartemeldung („Zusammenfassung wird erstellt …“) und Fehlermeldung bei `503`
- Suche nach Text und Status (`Alle`, `Entwurf`, `Freigegeben`) sowie Seitennavigation
- Karten mit Status, Zeitraum/Filter des Snapshots, Text und den Aktionen „Bearbeiten“, „Freigeben“ (nur bei Entwurf) und „Löschen“ (mit Bestätigungsdialog)
- Textfeld zum Bearbeiten (nicht leer, höchstens 4000 Zeichen), Hinweis bei ungültiger Eingabe und Servermeldung bei `409`
- Fokus auf die Überschrift nach Aktionen, Fokussierung des Textfelds beim Bearbeiten und Bedienung ab 320 px ohne horizontalen Overflow

## Lokal testen

Backend und Frontend starten wie bei [US33](US33-reports.md). Für einen echten KI-Dienst `GIG_AI_URL`, `GIG_AI_MODEL` (und ggf. `GIG_AI_TOKEN`) setzen; ein lokales Modell mit Chat-Completions-Endpunkt funktioniert ohne Token. Für Tests genügt ein lokaler HTTP-Stub (siehe `ClarificationIntegrationTests` und `playwright.config.ts`, das `gig.ai.url=http://127.0.0.1:18081/` und `gig.ai.model=e2e` setzt).

## Tests

- **Backend:** `ReportSummaryIntegrationTests` prüft Erzeugen mit Snapshot und Prompt-Version, Whitelist der KI-Daten, KI-Fehler (`503`, nichts gespeichert, Report bleibt nutzbar), Bearbeiten mit Version, Zahlenprüfung und Freigabe, Suche/Pagination, Snapshot-Unveränderlichkeit, Kaskade beim Löschen der Auswertung und RBAC (`401`/`403`). `ReportSummaryNotConfiguredTests` deckt die nicht eingerichtete KI ab. `SummaryMetricCheckTests` prüft Formate, Rundung, Datumsangaben und falsche Zahlen.
- **Frontend:** `report-summaries.spec.ts` deckt Liste, Leerzustand, Erzeugen mit Wartemeldung und Fehler, Bearbeiten mit Validierung, Freigabe mit Zahlenfehler und Erfolg, Löschen mit Dialog, Suche/Filter und Seiten-Fallback ab; `report-page.spec.ts` wurde um den zusätzlichen Summary-Aufruf beim Öffnen ergänzt.
- **E2E:** `reports.spec.ts` prüft den kompletten Ablauf im Browser (erzeugen, bearbeiten, freigeben, suchen, falsche Zahl mit Hinweis und Korrektur, löschen), den KI-Fehlerfall sowie Darstellung, Touch-Ziele und Axe von 320 bis 1280 px.
