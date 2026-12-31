# US31 und US32 – Gruppenplanung

Unter „Aufträge“ öffnet „Gruppen planen“ die Vorschläge der gewählten Station in der ungefilterten Liste. Küche und Schänke planen für die ihnen zugewiesenen Stationen, die Leitung für alle aktiven Stationen.

- „KI-Vorschlag erstellen“ wählt das erste Produkt mit mindestens zwei passenden Positionen in der Warteschlange. Eilige Aufträge kommen zuerst, danach zählt die Wartezeit. Infrage kommen nur wartende Positionen ohne Extras, Hinweise oder freigegebenen Plan.
- Über Produkt und Status lassen sich Vorschläge und Pläne suchen. Entwürfe können bearbeitet, verworfen oder freigegeben werden. Vor der Freigabe prüft der Server Mengen, Station, Status und bestehende Pläne erneut.
- Eine Freigabe startet und beendet keinen Auftrag. Die Auftragsliste, Allergene und Zeitvorgaben bleiben unverändert. Die Leitung kann wartende Positionen aus dem Plan nehmen. Die letzte Entnahme verwirft den Plan.
- Jede Änderung speichert Person, Zeitpunkt und Aktion. Die Leitung sieht auch die Wartezeit und kann die [Priorität mit Begründung ändern](US29-US30-preparation-stations.md).

## KI und Ausfall

Die KI wählt aus den Positionen dieses Produkts eine Gruppe aus. Sie bekommt nur Zeilennummern, Mengen, Wartezeiten, Dringlichkeit und die maximale Gruppengröße. Der Server prüft die Antwort (z. B. `1,3`) auf gültige, eindeutige Zeilen und die Kapazität der Station. Bei einem Fehler oder Timeout bleibt die Liste nutzbar.

### Lokal mit Ollama testen

Ollama mit installiertem Qwen starten. Dann im Ordner `backend` die Demo mit eigener Datenbank im Arbeitsspeicher starten. Die [KI-Einstellungen](US23-clarifications.md#ki-dienst) gelten für alle KI-Funktionen. `none` schaltet bei diesem Modell den Denkmodus aus, damit es innerhalb von 20 Sekunden antworten kann.

```bash
SERVER_ADDRESS=127.0.0.1 SPRING_DATASOURCE_URL=jdbc:h2:mem:gig \
GIG_AI_URL=http://127.0.0.1:11434/v1/chat/completions \
GIG_AI_MODEL=qwen3.5:4b-q4_K_M GIG_AI_REASONING_EFFORT=none GIG_AI_TOKEN= \
./mvnw spring-boot:run -Dspring-boot.run.profiles=cart-demo,demo-data,demo-accounts
```

Im [Frontend](../README.md#running-locally) an [Tisch 1](http://localhost:4200/menu#access=demo-table-1) und [Tisch 2](http://localhost:4200/menu#access=demo-table-2) je einmal Pasta ohne Hinweis bestellen. Als [Leitung](T01-US41-login.md) unter „Aufträge“ die Küche öffnen, „Gruppen planen“ und „KI-Vorschlag erstellen“ wählen. Beide Positionen sollen im Entwurf stehen. Die Aufträge warten weiter.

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
