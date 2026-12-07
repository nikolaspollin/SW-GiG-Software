# US29 und US30 – Vorbereitungsstationen

Die Verwaltung ist unter `/admin/preparation-stations` erreichbar. Der Manager kann Küche und Schänke anlegen, bearbeiten, deaktivieren und nach Name, Stationsart, Status und zugeordneter Produkt- oder Kategorie-ID suchen. Die Liste ist nach Name sortiert und paginiert. Eine Station kann aktiv sein und die Annahme neuer Bestellungen vorübergehend pausieren.

## Geschäftsmodell

```mermaid
classDiagram
    PreparationStation "1" <-- "0..*" RoutingRule : station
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
```

Kategorien werden aus dem Katalog ausgewählt. Eine aktive Produktregel hat Vorrang vor einer aktiven Kategorieregel. Pro Produkt oder Kategorie gibt es höchstens eine Regel. Archivierte Kategorien bleiben in bestehenden Zuordnungen sichtbar, fallen aber aus der Bestellzuordnung. Die Stations-ID bleibt beim Deaktivieren erhalten.

## REST-API

- `GET /api/preparation-stations?name=&type=KITCHEN&active=true&page=0&size=20`. Optional filtert `targetId` nach einer zugeordneten Produkt- oder Kategorie-UUID.
- `POST /api/preparation-stations` und `GET`, `PUT`, `DELETE /api/preparation-stations/{id}`. Die Detailantwort enthält die Zuordnungen. `DELETE` deaktiviert die Station.
- `POST /api/station-routing-rules` und `PUT`, `DELETE /api/station-routing-rules/{id}`.

## Anschluss an die übrigen Funktionen

- F06 liefert die Produktdaten. Bis zur Anbindung des Produktkatalogs verwendet das Formular die Produkt-UUID.
- F10 ruft für jede Position `PreparationStationService.resolveForOrder(productId, categoryId)` mit den IDs aus dem Katalog innerhalb der Bestelltransaktion auf. Bei einer fehlenden Zuordnung oder geschlossenen Station muss die Bestellabgabe mit der Fehlermeldung abbrechen.
- T01 übernimmt die Autorisierung der Verwaltungsrouten und die stationsbezogene Zuordnung des Personals. Die Auftragsauslastung und die protokollierte Umbuchung brauchen die Tickets aus F13 und F14.
