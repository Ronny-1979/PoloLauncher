# Testbericht v0.31.156 – Sperrungen nach Neuaufbau der Karte

Anlass: Auf dem Radio fehlten am 03.12. die Sperrungen in Oschatz (Bahnhofstraße) und am Startpunkt, obwohl sie morgens angezeigt wurden. Das Diagnose-Log (16:49–16:51) enthält keine Sperrungs-Zeilen und keine Stilgröße, die Ursache ist daher nicht aus dem Log belegt.

Geprüft: Mit den Daten vom 02.12. sind Bahnhofstraße Oschatz (Vollsperrung bis 23.12.), Nordstraße, Wellerswalder Weg und weitere am 03.12. aktiv, die Daten erklären das Fehlen also nicht. Im Code gefunden: Das Ergebnis des Ladevorgangs ging an den zuletzt übergebenen Listener, der bei Neuaufbau der Hauptseite die zerstörte Seite war (behoben). Zusätzlich gleicht die Karte sich regelmäßig mit dem Speicher ab.
compile-check und run-tests: siehe Lauf.

NICHT geprüft: Verhalten auf dem Radio; ob dies die tatsächliche Ursache war. Die neue Diagnosezeile zeigt beim nächsten Mal Speicher, aktive Sperrungen und Kartenzustand.
