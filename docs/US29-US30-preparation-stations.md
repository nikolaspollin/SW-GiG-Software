# US25 bis US30 – Stationen und Aufträge

Unter `/admin/preparation-stations` verwaltet die Leitung Küche und Schänke. Sie kann nach Name, Stationsart, Status und Zuordnung filtern. Die Liste zeigt Kapazität und offene Aufträge. Eine Pause stoppt neue Bestellungen. Vorhandene Aufträge bleiben sichtbar. Die Station lässt sich erst ohne offene Aufträge deaktivieren oder in eine andere Stationsart ändern.

Die Leitung wählt Kategorien und Produkte nach Namen aus. Eine Kategorie gilt für alle zugehörigen Produkte. Eine aktive Produktregel hat Vorrang. So kann beim Mittagstisch die Apfelschorle an die Schänke gehen, während die übrigen Positionen in der Küche landen. Pausiert die Schänke, wird die Bestellung abgelehnt. Pro Produkt oder Kategorie gibt es höchstens eine Regel. Archivierte Einträge bleiben in bestehenden Zuordnungen sichtbar und können deaktiviert oder entfernt werden.

Unter `/preparation-tickets` bearbeiten Küche und Schänke ihre Aufträge getrennt. Sie können einen Auftrag als eilig markieren, starten und fertig melden. Nur wartende Aufträge lassen sich mit einem Grund stornieren. Der Service sieht servierbereite Aufträge beider Bereiche mit Tisch und Abholstation und bestätigt die Auslieferung einzeln. Die Suche zeigt auch ausgelieferte und stornierte Aufträge. Die Liste aktualisiert sich alle zwei Sekunden. Bei einem Verbindungsfehler bleiben die letzten Daten mit einem Hinweis sichtbar und die Aktionen gesperrt.

Die ungefilterte Liste zeigt pro Station, wie viele Aufträge warten, in Arbeit oder servierbereit sind. Ein Auftrag zählt einmal, auch wenn er mehrere Positionen enthält. Die Kapazität gibt an, wie viele Aufträge das Team gleichzeitig bearbeiten kann. Bei einer Suche entfällt die Übersicht, weil die Treffer nur einen Teil der Arbeit zeigen.

Die Leitung weist einer Station unter „Personal für Pause, Kapazität und Gruppenplanung“ aktive Personen aus Küche bzw. Schänke zu. Eine Person kann mehrere Stationen betreuen. In der ungefilterten Auftragsliste können die zugewiesenen Personen und die Leitung [Gruppen planen](US31-US32-batches.md), die Kapazität ändern und neue Bestellungen pausieren oder wieder zulassen. Ohne Zuordnung kann das nur die Leitung. Die Bearbeitung bestehender Aufträge richtet sich weiterhin nach der Rolle.

## Geschäftsmodell

```mermaid
classDiagram
    PreparationStation "0..*" --> "0..*" Staff : staff
    PreparationStation "1" <-- "0..*" RoutingRule : station
    PreparationStation "1" <-- "0..*" PreparationTicket : station
    PreparationTicket "1" *-- "1..*" PreparationItem : items
    PreparationTicket "1" <-- "0..*" TicketReassignment : ticketId
    class PreparationStation {
        UUID id
        String name
        Type type
        boolean active
        boolean acceptingOrders
        int capacity
    }
    class RoutingRule {
        UUID id
        TargetType targetType
        UUID targetId
        boolean active
    }
    class PreparationTicket {
        UUID id
        UUID orderId
        String tableName
        Instant submittedAt
        Status status
        boolean urgent
        String cancellationReason
    }
    class PreparationItem {
        UUID orderItemId
        UUID productId
        String productName
        int quantity
        String extras
        String note
    }
    class TicketReassignment {
        UUID ticketId
        UUID fromStationId
        UUID toStationId
        String manager
        Instant movedAt
    }
```

## REST-API

- `GET /api/preparation-stations?name=&type=KITCHEN&active=true&page=0&size=20`. Optional filtert `targetId` nach einer zugeordneten Produkt- oder Kategorie-UUID.
- `POST /api/preparation-stations` und `GET`, `PUT`, `DELETE /api/preparation-stations/{id}`. Die Detailantwort enthält die Zuordnungen. `DELETE` deaktiviert die Station.
- Nur die Leitung erhält die Personalauswahl über `GET /api/preparation-stations/staff` und die zugeordneten `staffIds` in den Stationsdetails. Beim Speichern ersetzt `staffIds` die Zuordnung. Ein leeres Array entfernt alle Personen. Fehlt das Feld, bleibt die Zuordnung erhalten.
- `PUT /api/preparation-stations/{id}/availability` mit `{"acceptingOrders":false,"capacity":3}` pausiert die Annahme und setzt die Kapazität auf drei. Die offene Auftragsliste liefert `canChangeAvailability`. Der Server prüft die Berechtigung beim Speichern erneut.
- `POST /api/station-routing-rules` und `PUT`, `DELETE /api/station-routing-rules/{id}`. Die Auswahl nutzt `GET /api/categories` und `GET /api/station-routing-rules/products`.
- `GET /api/preparation-tickets/stations` liefert die Arbeitsbereiche der angemeldeten Person. `GET /api/preparation-tickets/open?stationId=…` liefert alle offenen Aufträge in `content`, die Seitenangaben in `page` und die aktuelle Station mit Kapazität und Annahmestatus in `station`.
- Die Suche über `GET /api/preparation-tickets?stationId=…&status=QUEUED,IN_PROGRESS&tableName=5&page=0&size=20` zeigt die ältesten Aufträge zuerst. Ohne Status sind alle Zustände enthalten. Der Zeitraum reicht von `from` inklusive bis `until` exklusive (ISO 8601 mit Zeitzone).
- `PUT /api/preparation-tickets/{id}/priority` mit `{"urgent":true}` und `PUT /api/preparation-tickets/{id}/status` mit `{"status":"IN_PROGRESS"}`. Küche und Schänke wechseln von `QUEUED` über `IN_PROGRESS` zu `READY`. `DELETE /api/preparation-tickets/{id}` mit `{"reason":"Zutat fehlt"}` setzt einen wartenden Auftrag auf `CANCELLED`.
- Die Leitung kann die Priorität für `QUEUED` und `IN_PROGRESS` an jeder Station ändern (US32). Sie muss einen Grund angeben, etwa `{"urgent":true,"reason":"Vorspeise fehlt"}`. Jede Änderung speichert Priorität, Benutzer, Zeitpunkt und gegebenenfalls den Grund. In der offenen Liste stehen eilige Aufträge vorne. Innerhalb jeder Priorität gilt die Eingangszeit.
- `GET /api/preparation-tickets/ready?tableName=5` zeigt dem Service die abholbereiten Aufträge. Nur der Service setzt sie über den Status-Endpunkt auf `DELIVERED`.
- `GET /api/preparation-tickets/orders/{orderId}/status` liefert dem Service den Gesamtstatus. Solange mindestens ein Auftrag offen ist, bleibt die Bestellung `IN_PROGRESS`. Sind alle übrigen Aufträge ausgeliefert, ist sie `DELIVERED`. Sind alle storniert, ist sie `CANCELLED`.
- `PUT /api/preparation-tickets/{id}/station` mit `stationId` verschiebt einen offenen Auftrag zu einer aktiven Station derselben Art. Der Server prüft `MANAGER` und protokolliert die angemeldete Person, Zeit und beide Stationen.

## Fertigmeldung und Auslieferung

Bei einer Bestellung mit Wasser und Pasta kann der Service zuerst das Wasser bringen. Nach der Bestätigung zeigt die App an, ob noch etwas offen ist. Der Server ermittelt den Stand aus den Aufträgen derselben Bestellung. Scheitert diese Abfrage, bleibt die Auslieferung bestätigt.

Für zusätzliche Nachrichten kann die Leitung ein geschütztes [ntfy-Thema](https://docs.ntfy.sh/publish/) einrichten. Das Backend liest die vollständige Themen-URL aus `GIG_NTFY_URL` und bei Bedarf ein Zugriffstoken aus `GIG_NTFY_TOKEN`. Ohne URL bleibt der Versand aus. Für den Betrieb einen privaten HTTPS-Endpunkt verwenden.

Beim ersten Wechsel zu `READY` sendet der `ProductionNotificationService` nach dem Commit eine Nachricht mit Tisch, Station und Bestell-ID. Wiederholte Anfragen erzeugen keine weitere Meldung. Bei einem Fehler oder nach drei Sekunden ohne Antwort protokolliert der Server die Auftrags-ID und den Fehler. Die interne Liste funktioniert unabhängig vom Versand.

## Anschluss an die übrigen Funktionen

- Der Gäste-Checkout ruft innerhalb der Bestelltransaktion `PreparationTicketService.createForOrder(orderId, tableName, items)` auf. Jede Position ist ein `PreparationItem(orderItemId, productId, productName, quantity, extras, note)` mit den Daten bei Bestellabgabe. Die Kategorie ergibt sich aus dem Produkt im Katalog. Der Dienst legt pro beteiligter Station einen Auftrag an und gibt die Stations-ID pro Bestellposition zurück. Bei fehlender Zuordnung oder geschlossener Station wird die gesamte Transaktion zurückgerollt.
- Die Auftrags-API nutzt die Rollen `KITCHEN`, `BAR`, `SERVICE` und `MANAGER` und die angemeldete Person aus [T01](T01-US41-login.md).
- Eine Stornierung ändert den Vorbereitungsstatus. Die Anpassung der Rechnung gehört zum Bestell- und Abrechnungsablauf.

## Lasttest der Auftragsanzeigen (US44)

Den [Lasttest](../frontend/e2e/queue-load.spec.ts) im Ordner `frontend` einzeln starten. Playwright startet die Anwendung mit einer leeren H2-Datenbank und den Profilen `cart-demo,demo-accounts`. Die normale Demo hat weiterhin zwei Tische.

```bash
GIG_DEMO_TABLES=20 npm run test:e2e -- queue-load.spec.ts
```

Unter Windows gilt die Einstellung mit diesem Befehl nur für den Testlauf.

```powershell
cmd /c "set GIG_DEMO_TABLES=20&& npm run test:e2e -- queue-load.spec.ts"
```

Die Gäste bestellen ohne Personal-Login an 20 Tischen je fünf Portionen Pasta und fünf Wasser. Küche und Schänke melden sich getrennt an und sehen je 100 offene Positionen.

Danach bestellt jeder Tisch noch einmal Pasta und Wasser. Der Test misst ab dem Absenden von `POST /api/orders`, bis die Bestellnotiz auf beiden Anzeigen sichtbar ist. Mindestens 19 von 20 Bestellungen müssen innerhalb von drei Sekunden erscheinen.

Bei einem Verbindungsabbruch muss die Schänke eine Warnung anzeigen. Nach dem Wiederverbinden verschwindet sie. Auch nach dem Neuladen bleiben pro Station genau 40 Aufträge mit 120 Positionen sichtbar.

Im lokalen Lauf mit Chromium am 23.12.2026 erschienen alle 20 Bestellungen rechtzeitig. Das 95. Perzentil lag bei 2,315 Sekunden, der Höchstwert bei 2,318 Sekunden. Nach dem Wiederverbinden und Neuladen gab es keine doppelten Aufträge.
