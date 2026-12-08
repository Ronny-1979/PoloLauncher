# Testbericht v0.31.176

- OBD: bei 30 s ohne brauchbare Daten zuerst ATZ über die offene Verbindung (einmal je stiller Phase), erst danach Neuverbindung wie bisher.
- OBD-Diagnose: Bluetooth-Zustand bei fehlgeschlagenen Verbindungsversuchen, Meldung bei hängendem Socket.close().
- Neue Quelltext-Prüfungen in SourceAuditTest.
- `tests/run-tests.sh` und `tests/compile-check.sh`: siehe Lauf.
- Nicht geprüft: am echten Adapter. Ob das Zurücksetzen den Abbruch vom 08.12. verhindert, ist offen, weil die Ursache im Log nicht zu sehen ist.
