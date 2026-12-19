# US43 – Bestellung bei Verbindungsproblemen sicher wiederholen

Gäste (und später das Servicepersonal) können „Place order“ bei Verbindungsproblemen beliebig oft wiederholen. Das Restaurant erhält trotzdem jede Bestellung und jeden Küchen- bzw. Schankauftrag nur einmal.

## Wie es funktioniert

Siehe [US19](US19-order.md):

- Jeder Bestellversuch hat einen `submissionKey`. Pro Sitzung und Schlüssel gibt es höchstens eine Bestellung (`uk_order_submission`). Eine Wiederholung erhält dieselbe Bestellung mit `200` statt `201`.
- Gleichzeitige Anfragen eines Tisches warten auf die Sperre des Warenkorbs. Die späteren finden die Bestellung der ersten und geben sie zurück.
- Bestellung, Aufträge und das Leeren des Warenkorbs laufen in einer Transaktion. Bricht sie ab, wird nichts gespeichert und derselbe Versuch kann wiederholt werden.
- Ein Schlüssel gehört zu genau einer Warenkorb-Version. Ein Schlüssel, der schon für einen anderen Warenkorb bestellt hat, wird abgelehnt.

## Tests

`OrderRetryIntegrationTests` prüft die Abnahmekriterien automatisiert:

| Abnahmekriterium | Test |
| --- | --- |
| Zehn Wiederholungen mit einem Schlüssel erzeugen eine Bestellung und einen Satz Aufträge | `tenRetriesWithOneKeyCreateOneOrderAndOneTicketSet` |
| Parallele Anfragen mit demselben Schlüssel liefern dieselbe Bestellung | `parallelSubmissionsWithOneKeyReturnTheSameOrder` |
| Abgebrochene Anfragen können wiederholt werden | `anInterruptedSubmissionStoresNothingAndCanBeRetried` (Fehler nach dem Anlegen der Aufträge, vor dem Speichern der Bestellung) |
| Validierungsfehler erzeugen keine Datensätze | `validationErrorsCreateNoRecords` (ungültige Anfrage, fehlender/ungültiger Zugang, geschlossene Sitzung, veraltete Warenkorb-Version, leerer Warenkorb, ausverkauftes Produkt) |

Weitere Fälle (zwei Gäste gleichzeitig, Schlüssel für anderen Warenkorb) stehen in `OrderIntegrationTests`.
