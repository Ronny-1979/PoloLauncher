# Testbericht v0.31.158 – größere farbige POI-Symbole, Marken-Schilder

Geprüft am Rechner: Kartenstil (alle vier vollen Varianten) gegen den MapLibre-Style-Spec-Validator, 0 Fehler; Browser-Rendering (maplibre-gl) mit Testpunkten: Kategorie-Abzeichen, Marken-Schilder (Aral, Marktkauf, HEM, Aldi, Edeka, dm, McD, Sparkasse) und Rückfall auf Kategorie-Symbol bei unbekannten Namen funktionieren; compile-check und run-tests siehe Lauf.

NICHT geprüft: Darstellung auf dem Radio mit den echten Kartenkacheln (Größe, Gedränge von Symbolen, Beschriftungen, Schriften). Der Ausdruck für die Markenerkennung (`index-of`) ist gegen den Validator und die Bibliothek-Quelle geprüft, nicht in der laufenden Android-Karte. Bei Namensgleichheit kann eine Marke falsch erkannt werden (kurze Namen wie dm, OBI, KiK nur am Namensanfang).

Änderung gegenüber v0.31.157: kleinere Symbole, kein doppelter Name bei Marken-Schildern. Stil erneut gegen den Validator geprüft (0 Fehler), run-tests ohne Fehler.
