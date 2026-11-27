# Kamera Live – Reolink-Livebild fürs Wand-Tablet

Eine kleine Android-App für ein Fire-Tablet an der Wand. Sie zeigt das Livebild einer Reolink-Kamera im Vollbild, dauerhaft und ohne Zeitlimit.

**Was die App macht**

- Zeigt das Livebild direkt von der Kamera (RTSP über TCP), ohne Cloud und ohne Reolink-Konto.
- Wird nach einigen Minuten ohne Berührung **schwarz und ganz dunkel**. Technisch bleibt der Bildschirm an, deshalb reagiert er auf Berührung, und der Stream läuft im Hintergrund weiter. **Ein Tipper zeigt sofort das Livebild.**
- Kann sich optional von selbst aufhellen, wenn die Kamera Bewegung erkennt.
- Verbindet sich nach WLAN-Aussetzern selbst neu und erkennt ein eingefrorenes Bild.
- Der Knopf **„Aufnahmen“** öffnet die Reolink-App. Nach einer einstellbaren Zeit (Standard: 10 Minuten) kommt das Livebild von selbst zurück.
- Startet nach einem Neustart des Tablets (z. B. nach einem Stromausfall) automatisch.
- Hält den Bildschirm selbst an. Die Entwickler-Option „Aktiv bleiben“ ist nicht nötig.

---

## 1. Kamera vorbereiten

1. **RTSP einschalten.** In der Reolink-App die Kamera öffnen und unter Einstellungen → Netzwerk → Erweitert → Server-Einstellungen (je nach Version auch „Port-Einstellungen“) **RTSP** aktivieren und speichern. Bei den meisten Reolink-Kameras ist RTSP ab Werk aus.
2. **Feste IP-Adresse vergeben.** Im Router einstellen, dass die Kamera immer dieselbe IP bekommt. Bei der FRITZ!Box geht das unter Heimnetz → Netzwerk → Kamera bearbeiten → „Diesem Netzwerkgerät immer die gleiche IPv4-Adresse zuweisen“.
3. **Empfehlung: eigener Benutzer fürs Tablet.** In der Reolink-App unter Benutzerverwaltung einen Benutzer mit einfachem Passwort ohne Sonderzeichen anlegen. Sonderzeichen machen bei RTSP manchmal Probleme.
4. Nur für „Bei Bewegung aufhellen“: In den Server-Einstellungen **HTTPS** oder **HTTP** eingeschaltet lassen.

**Kamera hängt an einem Reolink-NVR oder Home Hub?** Dann kommt das Bild über den NVR: RTSP **am NVR** einschalten und in Kamera Live die **IP-Adresse und Zugangsdaten des NVR** sowie den **Kanal** der Kamera (1, 2, 3 …) eintragen. Den Kanal sieht man am NVR-Bildschirm unter Einstellungen → Kanal; zeigt die App die falsche Kamera, einfach eine andere Nummer probieren.

## 2. App auf dem Fire-Tablet installieren

1. Auf dem Tablet: Einstellungen → Sicherheit und Datenschutz → **Apps aus unbekannten Quellen** → für den **Silk-Browser** erlauben.
2. Im Silk-Browser die Seite **[Releases → neueste Version](../../releases/latest)** dieses Repositorys öffnen und **KameraLive.apk** herunterladen.
3. Die heruntergeladene Datei antippen und **Installieren** wählen.

Neue Versionen lassen sich einfach über die alte installieren. Die Einstellungen bleiben dabei erhalten.

## 3. Einrichten

1. **Kamera Live** öffnen. Beim ersten Start erscheinen automatisch die Einstellungen.
2. **IP-Adresse**, **Benutzername** (meist `admin`) und **Passwort** der Kamera eintragen, dann **Speichern und Livebild starten**.
3. In den Einstellungen auf **Berechtigung erteilen** tippen und „Über anderen Apps einblenden“ erlauben. Das braucht die App für den Autostart und die automatische Rückkehr aus der Reolink-App. Falls das Tablet die Einstellung nicht anbietet, geht es am PC mit ADB:
   `adb shell appops set de.wanddisplay.kamera SYSTEM_ALERT_WINDOW allow`
4. Auf dem Fire-Tablet unter Einstellungen → Akku **Smart Suspend ausschalten**, damit das WLAN nicht abgeschaltet wird.

## Bedienung

| Aktion | Ergebnis |
|---|---|
| Tippen aufs Bild | Knöpfe **Aufnahmen**, **Neu verbinden** und **Einstellungen** erscheinen |
| **Einstellungen** gedrückt halten | Einstellungen öffnen (Schutz vor versehentlichem Antippen) |
| Einige Minuten nichts tun | Bildschirm wird schwarz (einstellbar, 0 = nie) |
| Tippen auf den schwarzen Bildschirm | Livebild ist sofort wieder da |
| **Aufnahmen** | Öffnet die Reolink-App. Zurück mit der Zurück-Taste oder automatisch |

## Wenn es nicht klappt

- **„Kamera nicht erreichbar“**: IP-Adresse prüfen und ob RTSP an der Kamera eingeschaltet ist.
- **„Benutzername oder Passwort falsch“**: Zugangsdaten prüfen, Passwort ohne Sonderzeichen verwenden.
- **Schwarzes Bild, Ruckeln oder „Das Tablet schafft dieses Bild nicht“**: In den Einstellungen den **Substream** wählen. Alternativ in der Reolink-App die Auflösung des Hauptstreams („Klar“) senken.
- **Bild friert ein**: Die App erkennt das nach rund 30 Sekunden und verbindet sich neu. Von Hand geht es über **Neu verbinden**.
- Die App probiert die üblichen Reolink-Adressen (`/Preview_01_main` und `/h264Preview_01_main`) selbst durch. Für Sonderfälle kann in den Einstellungen eine eigene RTSP-Adresse eingetragen werden.

---

## Technik

- Android-App in Java, läuft ab Android 5.1 (Fire OS 5 und neuer). Wiedergabe mit AndroidX Media3 (ExoPlayer, RTSP-Modul).
- Bei jedem Push auf `main` baut GitHub Actions automatisch eine signierte APK und veröffentlicht sie als Release (`.github/workflows/build.yml`).
- Der Signatur-Schlüssel liegt in `app/signing/`, damit Updates ohne Deinstallieren klappen. Er dient nur für diese private App.
- Lokal bauen: mit Android Studio öffnen oder `./gradlew assembleRelease` ausführen.
