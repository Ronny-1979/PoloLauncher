# Testbericht v0.31.152 – Straßensperrungen (Sachsen)

Geprüft am Rechner (nicht auf dem Radio):
- compile-check: 128 Klassen gegen die echte Android-API (MapLibre-Teile gegen handgeschriebene Platzhalter).
- run-tests: alle Tests ohne Fehler, darunter neu `RoadClosuresTest` (JSON-Leser, Koordinatenumrechnung gegen PROJ, Datumsfilter, Auszug der echten Datei, Stil-Zusammenbau, Treffersuche beim Antippen).
- Echte Datei (Download-ZIP vom 02.12.2026): ZIP-Entpacken und Auswerten gelaufen, 881 von 899 Einträgen übernommen (15 Parkverbote, 3 Strecken unter 1 m übersprungen), 810 heute aktiv. Alle Punkte stimmen mit PROJ auf 1e-5 Grad (ca. 1 m) überein.
- Stil mit Sperrungen (Tag/Nacht, mit/ohne Einschränkungen) gegen den MapLibre-Style-Spec-Validator geprüft: 0 Fehler. Mit maplibre-gl im Browser gezeichnet: Linien liegen an den erwarteten Stellen.

NICHT geprüft (nur auf dem Radio möglich):
- Abruf über das Mobilfunknetz des Radios (Adresse wurde vom Nutzer im Browser bestätigt, vom Entwicklungsrechner aus ist der Server gesperrt).
- Echte MapLibre-Aufrufe (`getSourceAs`, `setGeoJson`, Antippen) – gegen Platzhalter kompiliert, der CI-Build prüft sie gegen die echte Bibliothek.
- Aussehen und Antippen auf dem Radio, Speicher und Laufzeit beim ersten Stil mit Sperrungen.

Prüfpunkte im Diagnose-Log: „Sperrungen: N geladen (…)", „Sperrungen: Abruf fehlgeschlagen – …", „Sperrungen: Daten unverändert (HTTP 304)".
