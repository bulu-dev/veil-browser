# Veil Browser – Stand / Übergabe

Auftrag (2026-12-05): Android-Browser wie Brave, immer privat, Zugang nur mit PIN/Fingerabdruck,
Tabs + Logins bleiben erhalten (verschlüsselt), Werbeblocker, Export/Import, Dark Mode, sinnvolle
Einstellungen und klassische Browser-Funktionen. Repo bulu-dev/veil-browser, Release mit APK.

## Technik
- GeckoView 161 (Firefox-Engine), uBlock Origin 1.77.4 als XPI in assets (wird beim ersten Start installiert)
- Kotlin + Jetpack Compose, AGP 9.5.3, Gradle 9.9.3, Kotlin 2.4.21, compileSdk 37.2, minSdk 26, nur arm64-v8a
- JDK 17: C:/Users/User/Tools/jdk/jdk-17.0.21.0.2+1
- Build: `JAVA_HOME=... ./gradlew :app:assembleRelease` -> app/build/outputs/apk/release/
- Release-Keystore: ~/.android-keys/veil-browser.keystore + veil-browser.properties (nie ins Repo)

## Geplant
- [x] Sperre: PIN (PBKDF2 + Keystore), Fingerabdruck (BiometricPrompt + CryptoObject), Auto-Sperre, Fehlversuche
- [x] Verschlüsselter Speicher: Tabs (SessionState), Lesezeichen, Download-Liste
- [x] Tabs, Adressleiste, Suche, Startseite, Menü, Suchen auf Seite, Desktop-Modus, Teilen
- [x] Prompts: Alert/Confirm/Text/Auth/Auswahl/Datei/Datum/Farbe/Popup, Berechtigungen
- [x] Downloads (App-intern), Kontextmenü, Vollbild, externe Apps
- [x] Einstellungen: Design, Suche, Sperre, Privatsphäre, Inhalte, Daten
- [x] Umzug aufs neue Handy: E2E-verschlüsselte Datei (VEILBAK2, PBKDF2 600k + AES-GCM) inkl. Logins (Gecko-Profil-Dateien, Neustart), Lesezeichen-HTML
- [x] Update-Prüfung über GitHub-Releases
- [x] Icon, README, LICENSE
- [x] Unit-Tests (6, grün): ./gradlew :app:testDebugUnitTest
- [ ] Code-Review-Funde (Sonnet-Agent) einarbeiten
- [ ] Repo bulu-dev/veil-browser + Release v0.1.0 mit APK

## Erledigt
- Projekt angelegt, Engine + uBO geladen, API geprüft

## Offen / Hinweise
- Kein Gerät/Emulator am PC (kein Hypervisor) -> Test auf dem Handy des Users nötig
- Release-APK ~101 MB (libxul); minify an
