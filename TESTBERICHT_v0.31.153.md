# Testbericht v0.31.153 – TLS-Korrektur für den Sperrungs-Abruf

Auslöser: Diagnose-Log vom Radio, „SSLHandshakeException: Trust anchor for certification path not found“ beim Abruf von www.list.smwa.sachsen.de.

Geprüft am Rechner (nicht auf dem Radio):
- Lokale Kette Wurzel → Zwischenzertifikat → Server (Server sendet nur sein eigenes Zertifikat, Ausstellerlink im Zertifikat): ohne `AiaTrust` Fehler „unable to find valid certification path“, mit `AiaTrust` HTTP 200. Log-Zeile „TLS: Zertifikatskette des Servers: … nachgeladen … Kette vollständig und vom System vertraut“.
- `AiaTrustTest`: Ausstellerlink wird aus dem Zertifikat gelesen, PEM wird gelesen.
- compile-check und run-tests siehe Lauf unten.

NICHT geprüft:
- Die echte Kette des Sachsen-Servers (vom Entwicklungsrechner nicht erreichbar). Die Korrektur hilft nur, wenn dem Server ein Zwischenzertifikat mit Ausstellerlink fehlt und das Wurzelzertifikat im Radio vorhanden ist. Fehlt das Wurzelzertifikat im Radio, bleibt der Fehler; dann zeigt die Log-Zeile „TLS: Zertifikatskette des Servers: …“ Aussteller und Zertifikate für den nächsten Schritt.
- Kein Abschalten der Zertifikatsprüfung, keine Vertrauensausnahme.
