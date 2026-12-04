# Testbericht v0.31.174

- Absturz beim Start (v0.31.171-173) behoben: überzähliges canvas.restore() im Kompass.
- Neue Prüfung in SourceAuditTest: save/restore je Datei gleich oft.
- `tests/run-tests.sh` und `tests/compile-check.sh`: siehe Lauf.
- Nicht geprüft: Start auf dem Radio. Die Ursache ist aus dem Code abgeleitet, kein Absturz-Log lag vor.
