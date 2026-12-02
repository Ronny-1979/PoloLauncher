# Testbericht v0.31.155 – breite Sperr-Flächen und Schilder

Geprüft am Rechner: compile-check (Android-API, MapLibre gegen Platzhalter), run-tests (neu: Mittelpunkt entlang der Linie, eine Linie plus ein Schildpunkt je Sperrung, Schicht-Reihenfolge), Stil Tag/Nacht gegen den MapLibre-Style-Spec-Validator (0 Fehler), Browser-Rendering mit maplibre-gl (Schilder und Linien erscheinen; Schilder dort mit gleicher Form in JavaScript nachgebaut).

NICHT geprüft: Aussehen und Größe der Schilder und Linienbreite auf dem Radio, echter `withImage`-Aufruf (nur gegen Platzhalter kompiliert, der CI-Build prüft ihn gegen die echte Bibliothek), Verhalten in der gekippten 3D-Ansicht.
