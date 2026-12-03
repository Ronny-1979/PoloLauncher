# Testbericht v0.31.162

- Geändert: Mindesttempo der Sperrungs-Vorwarnung 5 km/h (vorher 15). Zuvor neu: Sperrungs-Vorwarnung (`ClosureAhead`), Schalter im Kartenmenü (Standard AN), gestapelte Banner.
- `tests/run-tests.sh`: alle Tests bestanden, neu `ClosureAheadTest` (voraus/hinten/Querstraße/Tempo/Einschränkungen/Ablauf, Text, Entfernung, Datum, Einmal-Anzeige, 15 s, Ruhezeit 10 min, 4 s Nachhalten).
- `tests/compile-check.sh`: alle 131 Produktionsklassen kompilieren gegen die Android-API.
- Nicht geprüft: Anzeige und Auslösung auf dem Radio, echte GPS-Kurswerte bei Kurven, Stapelung mit mehreren Bannern gleichzeitig.
- Grenzen: nur Sachsen, Daten bis ca. 3 h alt, keine Route bekannt.
