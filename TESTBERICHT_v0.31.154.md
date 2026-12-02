# Testbericht v0.31.154 – Wurzelzertifikat für den Sperrungs-Abruf

Befund aus dem Radio-Log (v0.31.153): Kette vollständig (Server, SwissSign RSA TLS OV ICA 2026-1, SwissSign RSA TLS Root CA 2022-1), Wurzel dem Radio unbekannt. Die Nachlade-Lösung war außerdem mit der Domain-Konfiguration inkompatibel (Fehler „hostname aware checkServerTrusted“) und wurde entfernt.

Geprüft am Rechner: compile-check, run-tests; Wurzelzertifikat stammt aus dem Mozilla-Bundle (certifi), SHA-256 19:31:44:F4:31:E0:FD:DB:74:07:17:D4:DE:92:6A:57:11:33:88:4B:43:60:D3:0E:27:29:13:CB:E6:60:CE:41, gültig bis 2047.

NICHT geprüft: Abruf auf dem Radio (Server vom Rechner aus nicht erreichbar); die Ressourcen-/XML-Gültigkeit prüft erst der CI-Build.
