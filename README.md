# Landian (蓝点)

> **蓝点 (*lán diǎn*) = „blauer Tropfen“** — Ein ruhiger, präziser Android-Arbeitsprofil-Manager mit bidirektionaler Bridge und File Shuttle 2.0.
> Fork von **Shelter** (GNU GPLv3, Peter Cai / [PeterCxy/Shelter](https://github.com/PeterCxy/Shelter), Original: [git.angry.im/PeterCxy/Shelter](https://git.angry.im/PeterCxy/Shelter)).

- **Application ID:** `eu.reluxgroup.landian`
- **Lizenz:** GNU General Public License v3.0 ([LICENSE](LICENSE))
- **Sprachen:** Deutsch (`de`), Englisch (`en`), Albanisch (`sq`)
- **Profilnamen in der UI:** **Privat** und **Arbeit**
- **100 % offline & F-Droid-tauglich:** Keine `INTERNET`-Berechtigung, keine Telemetrie, keine Tracker.

---

## Überblick & Features

### 1. Alle Shelter-Kernfunktionen erhalten
- Android-Arbeitsprofil einrichten (`ACTION_PROVISION_MANAGED_PROFILE`) als Profile Owner (DPC)
- Apps klonen (primär über `DevicePolicyManager.installExistingPackage` ab Android 9+, mit `PackageInstaller`-Fallback)
- Apps einfrieren & auftauen (`setApplicationHidden`)
- Auto-Freeze nach Bildschirmsperre (konfigurierbare Verzögerung, optionaler Vordergrund-App-Schutz mit begründeter `PACKAGE_USAGE_STATS`-Anfrage)
- Launcher-Shortcuts („Auftauen & Starten“)

### 2. Bidirektionale Bridge & Kontakte (Privat ↔ Arbeit)
- `DevicePolicyManager.addCrossProfileIntentFilter` in **beide Richtungen** (`FLAG_PARENT_CAN_ACCESS_MANAGED | FLAG_MANAGED_CAN_ACCESS_PARENT`) für:
  `ACTION_SEND`, `ACTION_SEND_MULTIPLE`, `ACTION_VIEW`, `ACTION_GET_CONTENT`, `ACTION_OPEN_DOCUMENT`, `ACTION_PICK`, `ACTION_CREATE_DOCUMENT`, `MediaStore.ACTION_IMAGE_CAPTURE` (`*/*` sowie gängige MIME-Typen). Automatische Neu-Anwendung nach Provisioning, bei `LandianProfileService`-Start, `BOOT_COMPLETED`, `MY_PACKAGE_REPLACED` und `USER_UNLOCKED`.
- Jede Regel einzeln schaltbar unter **Bridge-Einstellungen** plus 3 Presets: **Offen**, **Nur Dateien**, **Isoliert** (mit kompaktem Warnhinweis + „Mehr“-Details).
- Cross-Profile Copy & Paste (`DISALLOW_CROSS_PROFILE_COPY_PASTE`), Kontakte- & Anrufer-ID-Sichtbarkeit (Arbeit → Privat inkl. Diagnose-Direktlink auf den Systemschalter) sowie optionale `setCrossProfilePackages` (Android 11+).
- **Kontakte-Sync (Privat → Arbeit)**: liest private Kontakte (`READ_CONTACTS`) und spiegelt sie offline über die Bridge in ein lokales Konto **„Landian“** (`AccountAuthenticator` + `SyncAdapter`) im Arbeitsprofil – Modi *Aus / Einmalig / Automatisch* (`ContentObserver` + `WorkManager`), optionaler Label-Filter, inkl. Änderungen und Löschungen.

### 3. Rust-Kern (`landian-core`) & File Shuttle 2.0
- **Rust-Kern (`/core`, UniFFI + `cargo-ndk` für `arm64-v8a`, `armeabi-v7a`, `x86_64`)**: Bridge-Policy-Modell/Diff, `WorkScheduleEvaluator`, IPC-Verifikation + Nonce-Replay-Cache (`IpcAuthVerifier`), Chunked-Copy-Transfer-Engine mit BLAKE3 & Resume, 3-Wege-Ordner-Sync-Diff, vCard-Parser/-Diff für Kontakte, `serde_json`-Backup sowie `rusqlite` SQLite-Store (ersetzt Android Room vollständig).
- **Zero-TOFU IPC-Sicherheit**: 256-Bit-Schlüssel wird ausschließlich über `EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE` übergeben, im **Android Keystore** gespeichert und per HMAC-SHA256 über Aktion + alle Extras + Zeitstempel + Nonce geprüft; *„Neu koppeln“* erfordert bestätigte Dialoge in beiden Profilen (6-stelliger BLAKE3-Code).
- **Scoped Storage ohne `MANAGE_EXTERNAL_STORAGE`**: bidirektionaler `CrossProfileDocumentsProvider`, `MediaStore.Downloads`-Export nach `Download/Landian`, `MediaStore`-Observer für Screenshots/Kamera und SAF-Datei-Picker (`OpenDocument`).
- Zweispaltiger **Transfer-Screen** (**Privat | Arbeit**), Share-Target **„Ins andere Profil senden“**, optionaler **Clipboard-Sync** und persistenter Transfer-Verlauf (`rusqlite`).

### 4. Messenger-Paket & Landian-Badge
- **1-Tipp-Messenger-Paket** für WhatsApp, WhatsApp Business, Telegram und Signal inkl. Hinweis zu eigener Rufnummer / „Als verknüpftes Gerät“ und APK-Update-Verhalten.
- Geklonte Apps innerhalb von Landian umbenennbar.
- **Blaues Landian-Badge (`#00A8E1`)**: Alle von Landian erstellten Shortcuts werden programmatisch per Canvas unten rechts mit dem Landian-Tropfen versehen; dasselbe Badge erscheint in der App-Liste, im Transfer-Verlauf und monochrom in Benachrichtigungen.
  > **Hinweis:** Das System-Koffer-Badge des Launchers auf Arbeitsprofil-App-Icons lässt sich unter Android nicht durch eine Profile-Owner-App ersetzen. Das Landian-Badge kommt daher über eigene Shortcuts und die Landian-UI zum Einsatz.

### 5. Komfort, Sicherheit & Robustheit
- **Startscreen**: Kontrastierende Karten (**Privat** hell, **Arbeit** Midnight Blue `#232F3F`) mit animierter 3D-Hero-Farbbrücke (fließend / tropfend / getrocknet).
- **Arbeitszeit-Plan**: Pausiert das Arbeitsprofil außerhalb definierter Zeiten (soweit Android es dem Profile Owner erlaubt; sonst zuverlässiges Einfrieren aller nicht ausgenommenen Arbeits-Apps als Fallback).
- **Jetpack-Glance-Widget** (Bridge-Status, Arbeit pausieren, Schnell-Transfer) & **3 Quick-Settings-Tiles** („Bridge an/aus“, „Arbeit pausieren“, „Letzte Datei senden“).
- **Globale Suche** über Apps und Dateien beider Profile.
- **Sicherheit**: Biometrie-Sperre (für Landian und/oder Transfer), **Panik-Knopf** (Bridge sofort schließen + Arbeit pausieren/einfrieren), **Diagnose-Screen** (alle aktiven Policies im Klartext).
- **Einrichtung & OEM-Check**: Schritt-für-Schritt-Onboarding inkl. **Shelter-Migrations-Assistent** (App-Liste exportieren → altes Profil entfernen → Landian einrichten → automatisch wieder klonen), JSON-Export/Import aller Einstellungen, lokales Offline-Crash-Log mit „Log teilen“ und Hersteller-Check (Samsung One UI, Xiaomi MIUI/HyperOS, Huawei, GrapheneOS).

---

## Unterschiede zu Shelter

| Bereich | Shelter (Original) | Landian (蓝点) |
| --- | --- | --- |
| Fokus | Strikte Isolation des Arbeitsprofils | Kontrollierte Durchlässigkeit (Bridge) & voller Austausch bei erhaltener Kontrolle |
| Architektur & UI | Java, XML-Views, SetupWizardLibrary | **Rust-Kern (`landian-core`, UniFFI, `rusqlite`, BLAKE3)** + Kotlin, Jetpack Compose, **Material 3 Expressive**, Hilt, Coroutines/Flow, DataStore, WorkManager |
| Design-System | Standard Material | Dieter-Rams-Ästhetik, Midnight Blue `#232F3F`, Akzent `#00A8E1`, gebündelte `Noto Sans`, selektiver Android-12+-Blur, Blender-3D-Assets |
| Cross-Profile Intents | Eingeschränkt (v. a. Work → Privat) | Vollständig bidirektional (8 Aktionen), einzeln schaltbar + 3 Presets + Android 14+ Kontakte/Caller-ID-Policies |
| Dateiaustausch | DocumentsProvider (File Shuttle) | **File Shuttle 2.0**: Zweispaltiger Transfer-Screen, Share-Target, `Download/Landian`-Auto-Sync, Screenshot-/Kamera-Spiegelung, Clipboard-Sync, Verlauf |
| Produktivität & Schutz | Auto-Freeze & Shortcuts | + Messenger-Paket, Landian-Badge-Canvas, Arbeitszeit-Plan, Glance-Widget, 3 QS-Tiles, Globale Suche, Biometrie, Panik-Knopf, Diagnose, Shelter-Migration, OEM-Check |
| SDK-Stand | `minSdk 24` / Legacy-Deps | `minSdk 26`, `compileSdk 36`, `targetSdk 36`, Baseline Profiles, R8, StrictMode & LeakCanary (Debug) |

---

## Build-Anleitung

### Voraussetzungen
- **JDK 17** oder **JDK 21**
- **Rust-Toolchain** (`rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android`, `cargo install cargo-ndk --locked`)
- **Android SDK + NDK** (`compileSdk 36`, Build-Tools `35+` / `36+`, NDK `27+` / `29+`)
- Optional für Design-Asset-Regenerierung: **Blender 4.0+ / 5.x**
- Aktueller Feature- & Gerätestatus: siehe [docs/STATUS.md](docs/STATUS.md)

### 0. Rust-Kern-Tests
```bash
cargo test --manifest-path core/Cargo.toml
```

### 1. Design-Assets neu rendern (optional, bereits unter `/design` & `res/` enthalten)
```bash
blender -b -P tools/render_assets.py
```

### 2. Debug-Build & Unit-Tests
```bash
./gradlew testDebugUnitTest assembleDebug
```
Die Debug-APK liegt unter `app/build/outputs/apk/debug/app-debug.apk`.

### 3. Instrumented Tests (Gerät oder Emulator erforderlich)
```bash
./gradlew connectedDebugAndroidTest
```

---

## Signierte Release-APK erstellen

1. **Keystore anlegen** (einmalig, sicher offline aufbewahren – **niemals** ins Git-Repository committen!):
   ```bash
   keytool -genkeypair -v \
     -keystore landian-release.jks \
     -alias landian \
     -keyalg RSA -keysize 4096 -validity 10000
   ```

2. **Umgebungsvariablen setzen und Release-APK bauen** (R8-Minifizierung, Resource-Shrinking & Baseline Profile sind automatisch aktiv):
   ```bash
   export LANDIAN_KEYSTORE_PATH="/pfad/zu/landian-release.jks"
   export LANDIAN_KEYSTORE_PASSWORD="dein-store-passwort"
   export LANDIAN_KEY_ALIAS="landian"
   export LANDIAN_KEY_PASSWORD="dein-key-passwort"

   ./gradlew assembleRelease
   ```
   Alternativ können dieselben Schlüssel als Gradle-Properties in `~/.gradle/gradle.properties` hinterlegt werden.

3. **Signatur & Berechtigungen prüfen** (inkl. Verifikation, dass **keine** `INTERNET`-Berechtigung vorhanden ist):
   ```bash
   apksigner verify --verbose app/build/outputs/apk/release/app-release.apk
   aapt2 dump permissions app/build/outputs/apk/release/app-release.apk
   ```
   Die fertige signierte APK liegt unter `app/build/outputs/apk/release/app-release.apk`.

---

## Credits & Lizenz

- **Landian (蓝点)** — Copyright © 2026 Relux Group (`eu.reluxgroup.landian`)
- **Upstream Shelter** — Copyright © Peter Cai ([PeterCxy](https://github.com/PeterCxy/Shelter) / [git.angry.im/PeterCxy/Shelter](https://git.angry.im/PeterCxy/Shelter))
- **Schriftart:** Noto Sans (SIL Open Font License 1.1), vollständig lokal gebündelt.
- **Lizenz:** Dieses Projekt steht unter der **GNU General Public License v3.0 (GPLv3)** — siehe [LICENSE](LICENSE).
