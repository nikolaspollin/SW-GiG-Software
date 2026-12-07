# US29 und US30 – Vorbereitungsstationen

Die Verwaltung ist unter `/admin/preparation-stations` erreichbar. Der Manager kann Küche und Schänke anlegen, bearbeiten, deaktivieren und nach Name, Stationsart, Status und zugeordneter Produkt- oder Kategorie-ID suchen. Die Liste ist nach Name sortiert und paginiert. Sie zeigt die offenen Aufträge und die eingestellte Kapazität. Eine aktive Station kann die Annahme neuer Bestellungen vorübergehend pausieren. Deaktivieren lässt sie sich erst, wenn ihre offenen Aufträge abgeschlossen sind.

## Geschäftsmodell

```mermaid
classDiagram
    PreparationStation "1" <-- "0..*" RoutingRule : station
    PreparationStation "1" <-- "0..*" PreparationTicket : station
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
        Set~UUID~ orderItemIds
        Status status
    }
    class TicketReassignment {
        UUID ticketId
        UUID fromStationId
        UUID toStationId
        String manager
        Instant movedAt
    }
```

Kategorien werden aus dem Katalog ausgewählt. Eine aktive Produktregel hat Vorrang vor einer aktiven Kategorieregel. Pro Produkt oder Kategorie gibt es höchstens eine Regel. Archivierte Kategorien bleiben in bestehenden Zuordnungen sichtbar, fallen aber aus der Bestellzuordnung. Die Stations-ID bleibt beim Deaktivieren erhalten.

## REST-API

- `GET /api/preparation-stations?name=&type=KITCHEN&active=true&page=0&size=20`. Optional filtert `targetId` nach einer zugeordneten Produkt- oder Kategorie-UUID.
- `POST /api/preparation-stations` und `GET`, `PUT`, `DELETE /api/preparation-stations/{id}`. Die Detailantwort enthält die Zuordnungen. `DELETE` deaktiviert die Station.
- `POST /api/station-routing-rules` und `PUT`, `DELETE /api/station-routing-rules/{id}`.
- `PUT /api/preparation-tickets/{id}/station` verschiebt einen offenen Auftrag. Die Anfrage enthält die neue `stationId`. Der Server prüft die Rolle `MANAGER` und protokolliert die Identität aus der Anmeldung, Zeit und beide Stationen.

## Anschluss an die übrigen Funktionen

- F06 liefert die Produktdaten. Bis zur Anbindung des Produktkatalogs verwendet das Formular die Produkt-UUID.
- F10 ruft `PreparationTicketService.createForOrder(orderId, items)` einmal in der Bestelltransaktion auf. Jede Position liefert die Bestellpositions-ID, Produkt-ID und optional die Kategorie-ID aus dem Katalog. Der Dienst legt pro beteiligter Station einen Auftrag an und gibt die Stations-ID pro Position zurück. Bei fehlender Zuordnung oder geschlossener Station bricht die Transaktion ab.
- T01 übernimmt die Autorisierung der Verwaltungsrouten und die stationsbezogene Zuordnung des Personals. Die Umbuchung erwartet einen angemeldeten Benutzer mit der Servlet-Rolle `MANAGER`. F13 und F14 ergänzen die Bedienung der angelegten Tickets.
