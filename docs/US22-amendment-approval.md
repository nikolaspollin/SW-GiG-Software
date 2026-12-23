# US22 – Korrekturen durch die Station freigeben

Hat eine Station einen Auftrag schon begonnen, wartet die Korrektur des Service ([US21](US21-amendments.md)) auf ihre Entscheidung. Küche und Schänke sehen sie unter `/preparation-tickets` direkt am Auftrag und geben sie frei oder lehnen sie mit einem Grund ab.

- Jede Station sieht und entscheidet nur die Änderungen an ihrem eigenen Auftrag. Wartende Aufträge brauchen keine Freigabe.
- Die Korrektur wird erst übernommen, wenn alle begonnenen Stationen zugestimmt haben. Dann ändern sich Aufträge und Summe genau einmal. Lehnt eine Station ab, ist die ganze Korrektur abgelehnt.
- Bearbeitet der Service die Korrektur, verfallen bisherige Freigaben. Wer noch den alten Stand sieht, bekommt 409.
- Fertige Positionen ändern sich nur mit Freigabe. Kommt dabei Arbeit dazu (höhere Menge oder andere Notiz), geht der Auftrag zurück auf „In Arbeit“. Ist ein betroffener Auftrag schon ausgeliefert, lässt sich die Korrektur nur noch ablehnen oder zurückziehen.
- Jede Entscheidung steht mit Person, Zeit und Grund im Verlauf. Der Service bekommt sie über das ntfy-Thema aus [US26](US29-US30-preparation-stations.md#fertigmeldung-und-auslieferung), wenn es eingerichtet ist.

## API

| Route | Zweck |
| --- | --- |
| `GET /api/preparation-tickets/amendments?stationId=…` | Offene Entscheidungen der Station |
| `POST /api/preparation-tickets/{ticketId}/amendments/{id}/approval` | Freigeben: `{ "version": 0 }` |
| `POST /api/preparation-tickets/{ticketId}/amendments/{id}/rejection` | Ablehnen: `{ "version": 0, "reason": "…" }` |

Nur `KITCHEN` und `BAR` dürfen entscheiden, jeweils für Stationen ihrer Art. Sonst 401 oder 403.

## Offen

- Login (US41): `StationAmendmentController` braucht `@PreAuthorize("hasAnyRole('KITCHEN', 'BAR')")`. Ohne Login ist die Ansicht wie bisher gesperrt.
- Zuordnung zur Station (US30, #14): Bis dahin darf jede Küche für alle Küchen entscheiden. Die Prüfung gehört in `AmendmentService.requireDecision` und `awaitingDecision`.
- Eine lokale Datenbank, die schon mit US21 lief, kennt die neuen Status nicht. Dann `backend/data` löschen.
