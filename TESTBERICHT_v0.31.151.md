# Testbericht v0.31.151

Geprüft (Quelltext-Audit, Kompilierung gegen Android-API, Unit-Tests): compile-check 124 Klassen, run-tests ohne Fehler.
NICHT auf dem Radio getestet. Das Standby-Verhalten lässt sich nur im Auto prüfen.

Änderungen: DAB-Rückkehr überlebt den Karten-Neuaufbau nach dem Aufwachen; Neuaufbau wartet auf die Rückkehr; CarPlay-Rückkehr wird beim Aufwachen neu scharf geschaltet; Vordergrund-App mit 3 Minuten Rückblick.
Prüfpunkte im Diagnose-Log: "CarPlay-Automatik: nach Standby neu scharf", "DAB-Autostart: Launcher-Rückkehr angefordert".
