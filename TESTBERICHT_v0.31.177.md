# Testbericht v0.31.177

- Neues optionales Aussehen „MBUX-Stil“ (MbuxTheme, buildUiMbux), Schalter in den Einstellungen, Standard aus.
- Normales Layout: nur Karten-Rahmen in `buildMapFrame(false)` ausgelagert, Werte unverändert.
- Neue Quelltext-Prüfungen: Theme standardmäßig aus, altes Layout bleibt Standardweg, Neuaufbau bei Umschalten.
- `tests/run-tests.sh` und `tests/compile-check.sh`: grün (133 Klassen).
- Nicht geprüft: Aussehen und Bedienung auf dem Radio, Größen auf der echten Auflösung, Ruckeln der Karte im neuen Layout.
