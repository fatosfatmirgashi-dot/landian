# Changelog — Landian (蓝点)

Alle nennenswerten Änderungen an Landian (`eu.reluxgroup.landian`), geforkt von [Shelter](https://github.com/PeterCxy/Shelter) (GNU GPLv3).

## [1.0.0] – 2026-11-30

### Design & Assets (Phase 1)
- Prozedurales Blender-/Cycles-Render-Script (`tools/render_assets.py`) für reproduzierbare 1024px-RGBA-Assets:
  - App-Icon (Adaptive Foreground/Background + Android 13+ Monochrome Themed Icon).
  - Freigestelltes blaues Landian-Badge (`#00A8E1`) als PNG und scharfes VectorDrawable.
  - 3 Startscreen-Hero-Zustände (fließend, tropfend, getrocknet/isoliert).
  - 4 Onboarding- und Leer-Zustand-Illustrationen.
  - 8-Frame-Splash-Burst-Sequenz + natives Android `AnimatedVectorDrawable` (`avd_landian_splash.xml`).
- Design-Tokens (`design/tokens.json`, `design/tokens.md`) und `design/README.md`.

### App-Basis & Architektur (Phase 2)
- Vollständige Migration auf Kotlin 2.2, Jetpack Compose, **Material 3 Expressive** (`MotionScheme.expressive()`, Shape-Morphing), `compileSdk 36` / `targetSdk 36` / `minSdk 26`, AGP 8.13, Gradle 8.13.
- Offline gebündelte Schriftart `Noto Sans`, Midnight Blue (`#232F3F`) als Standard-Dark-Mode, gleichwertiger Light-Mode, optionales Dynamic Color.
- Selektiver Hardware-Blur (`RenderEffect` / `Modifier.blur` ab Android 12) mit ruckelfreiem transluzentem Fallback unter Android 12.
- Edge-to-Edge, Predictive Back, Shared-Element-Transitions, SplashScreen API, Haptisches Feedback.
- MVVM + Hilt + Coroutines/Flow + Room + DataStore + WorkManager + zentraler `BridgePolicyManager`.
- StrictMode & LeakCanary (Debug), R8-Regeln, Baseline Profile, lokales Offline-Crash-Log mit „Log teilen“, OEM-Check (Samsung, Xiaomi/HyperOS, Huawei, GrapheneOS), Unit- & Instrumented-Tests.
- Strikt offline: `INTERNET` und `ACCESS_NETWORK_STATE` explizit ausgeschlossen (F-Droid-tauglich).

### Funktionen (Phase 3)
- **Shelter-Parität:** Arbeitsprofil-Provisioning, Klonen (`installExistingPackage` + `PackageInstaller`-Fallback), Einfrieren/Auftauen, Auto-Freeze, Launcher-Shortcuts, Payment-Stub.
- **Bidirektionale Bridge:** 8 Cross-Profile-Intent-Regeln einzeln schaltbar + Presets („Offen“, „Nur Dateien“, „Isoliert“), Copy/Paste-Steuerung, Kontakte-/Anrufer-ID-Sichtbarkeit inkl. Android 14+ `PackagePolicy`, `setCrossProfilePackages`.
- **File Shuttle 2.0:** Bidirektionaler `CrossProfileDocumentsProvider`, zweispaltiger Transfer-Screen mit Drag/Tap, Mehrfachauswahl, Fortschritt & Tropf-Animation, Share-Target „Ins andere Profil senden“, synchronisierter `Download/Landian`-Ordner (`FileObserver`), Screenshot-/Kamera-Auto-Spiegelung, Clipboard-Sync, Transfer-Verlauf & Benachrichtigungen mit Öffnen/Teilen.
- **Messenger-Paket & Landian-Badge:** 1-Tipp-Klonen für WhatsApp, WhatsApp Business, Telegram und Signal, Umbenennen geklonter Apps, Canvas-komponiertes blaues Landian-Badge auf Shortcuts.
- **Steuerung & Sicherheit:** Animierter Startscreen, Arbeitszeit-Plan (mit Einfrier-Fallback), Glance-Widget, 3 Quick-Settings-Tiles, globale Suche, Biometrie-Sperre, Panik-Knopf, Klartext-Diagnose, Onboarding & Shelter-Migrations-Assistent, JSON-Export/Import, Dreisprachigkeit (Deutsch, Englisch, Albanisch).
