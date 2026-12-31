# OakPass

Kundenkarten, Mitgliedsausweise, Gutscheine und Tickets an einem Ort – offline, ohne Google-Dienste, mit Sync über die eigene Nextcloud. Teil von OakTrails.

## Funktionen

- **Karten scannen** mit der Kamera (QR, Code 128, EAN, Aztec, PDF417, Data Matrix, Code 39/93, UPC, ITF, Codabar) oder aus einem Bild/Screenshot lesen
- **Apple-Wallet-Tickets (.pkpass / .pkpasses)** öffnen – aus Mail, Browser oder Dateimanager – und im Original-Aufbau anzeigen (Logo, Felder, Farben, Rückseite, Übersetzungen)
- **PDF-Tickets** (z. B. Bahn, Konzert): Barcode wird gesucht, das PDF bleibt als Original erhalten
- **Ticket-Updates** vom Aussteller (Gate, Gleis, Uhrzeit) mit Hinweis bei Änderungen
- **Erinnerungen** vor dem Termin, vor Ablauf; abgelaufene Tickets wandern ins Archiv
- **Hier in der Nähe**: Beim Öffnen in einem Geschäft steht die passende Karte oben – Filialen kommen live aus OpenStreetMap (optional)
- **Sanifair-Bons**: mehrere Bons nacheinander scannen, ein Stapel mit Gesamtwert und Ablauf-Erinnerung, Hinweis an Autobahn-Raststätten
- **In der Nähe**: Hinweis, wenn man an einen Ort oder in eine Filiale einer Karte kommt (Android-Ortung ohne Google)
- **Logos** von Wikimedia oder der Website des Anbieters, für neue Karten auf Wunsch automatisch, Kartenfarbe passend zum Logo
- **Vorzeigen**: volle Helligkeit, Bildschirm bleibt an, kontaktloses Bezahlen wird gesperrt, Barcode im Vollbild
- Favoriten, Sammlungen, Suche, Sortierung, Fotos von Vorder- und Rückseite, Guthaben, PIN, Notizen
- **Widget**, Verknüpfungen am App-Icon, Karte auf den Startbildschirm legen, Kachel in den Schnelleinstellungen
- **Sync** über Nextcloud/WebDAV mit optionaler Ende-zu-Ende-Verschlüsselung, **Sicherung** als ZIP
- App-Sperre (Fingerabdruck/Bildschirmsperre), Bildschirmfotos verhindern
- Deutsch, Englisch, Dänisch

Nicht möglich (wie bei jeder freien App): kontaktlos bezahlen, NFC-Kundenkarten und Tickets mit ständig wechselndem Code.

## Bauen

Die APK baut GitHub Actions bei jedem Push. Ein Release entsteht auf `main`, wenn `versionName` in `app/build.gradle.kts` neu ist und das Secret `SIGNING_PASSWORD` gesetzt ist.

Texte stehen in `tools/i18n/strings.tsv`; nach Änderungen `python3 tools/i18n/gen.py` ausführen.

## Lizenz

GNU GPL v3 oder neuer. Schriften: Fraunces und Manrope (SIL Open Font License 1.1).
