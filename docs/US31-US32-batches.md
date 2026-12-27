# US31 und US32 – Gruppenplanung

Unter „Aufträge“ öffnet „Gruppen planen“ die Vorschläge der gewählten Station in der ungefilterten Liste. Küche und Schänke planen für die ihnen zugewiesenen Stationen, die Leitung für alle aktiven Stationen.

- „KI-Vorschlag erstellen“ nimmt mindestens zwei wartende Positionen desselben Produkts ohne Extras oder Hinweise. Die Kapazität begrenzt die Gruppengröße.
- Über Produkt und Status lassen sich Vorschläge und Pläne suchen. Entwürfe können bearbeitet, verworfen oder freigegeben werden. Vor der Freigabe prüft der Server Mengen, Station, Status und bestehende Pläne erneut.
- Eine Freigabe startet und beendet keinen Auftrag. Die Auftragsliste, Allergene und Zeitvorgaben bleiben unverändert. Die Leitung kann wartende Positionen aus dem Plan nehmen. Die letzte Entnahme verwirft den Plan.
- Jede Änderung speichert Person, Zeitpunkt und Aktion. Die Leitung sieht auch die Wartezeit und kann die [Priorität mit Begründung ändern](US29-US30-preparation-stations.md).

## KI und Ausfall

Die [Konfiguration aus US23](US23-clarifications.md) gilt auch hier. Für die Gruppierung erhält das Modell laufende Zeilen- und Produktnummern, Mengen, Wartezeiten, Dringlichkeit und Kapazität. Die Antwort enthält nur Zeilennummern, zum Beispiel `1,3`. Bei fehlender Konfiguration, Zeitüberschreitung oder ungültiger Antwort bleibt die normale Liste nutzbar.

## REST

Unter `/api/preparation-stations/{stationId}/batches` sucht `GET` nach `product`, `status` und `page`. `POST` erstellt einen Entwurf. Die weiteren Aufrufe benötigen die angezeigte `version` als Parameter, bei `PUT` im JSON.

| Aufruf | Zweck |
| --- | --- |
| `GET /{id}/choices` | Passende Positionen zum Bearbeiten |
| `PUT /{id}` | Auswahl mit `version` und `itemIds` speichern |
| `POST /{id}/approve` | Entwurf freigeben |
| `DELETE /{id}` | Entwurf verwerfen |
| `DELETE /{id}/items/{itemId}` | Wartende Position entfernen (Leitung) |

`PreparationStationIntegrationTests` prüft Rollen und konkurrierende Pläne. `e2e/preparation-batches.spec.ts` prüft den Ablauf bei 320 px mit einem lokalen KI-Testserver und bei Ausfall.
