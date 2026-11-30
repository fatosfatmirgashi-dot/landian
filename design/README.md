# Landian (蓝点) — Design System & 3D Asset Pipeline

> **Haltung:** Dieter Rams — *„weniger, aber besser“*. Ruhige Geometrie, präzise Typografie (`Noto Sans`), großzügiger Weißraum und ein einziger lebendiger Akzent: der glänzende blaue Tropfen **#00A8E1** auf **Midnight Blue #232F3F** und **Weiß**.

## 1. Reproduzierbares Rendering (Blender / Cycles)

Alle 3D-Assets werden vollständig prozedural und reproduzierbar mit Blender (`bpy`, Cycles, RGBA-PNG mit Transparenz, 1024×1024 px) erzeugt — ohne externe Texturen oder Netzwerkzugriff.

```bash
# Vollständiger Render-Lauf aller Assets (1024px, Cycles)
blender -b -P tools/render_assets.py

# Alternativ direkt aus /design aufrufbar
blender -b -P design/render_assets.py

# Einzelne Gruppen gezielt neu rendern (z. B. nur Icons & Hero)
blender -b -P tools/render_assets.py -- --only icons hero --samples 64 --resolution 1024
```

### Blender-Installation (falls nicht vorhanden)
- **macOS (Homebrew):** `brew install --cask blender`
- **Linux (Ubuntu/Debian):** `sudo apt install blender` oder über [blender.org/download](https://www.blender.org/download/)
- **Windows:** `winget install BlenderFoundation.Blender`

## 2. Motiv „Landian-Tropfen“

Der Landian-Tropfen (`landian_contour_radius` in `tools/render_assets.py`) verbindet eine organische, asymmetrische Farblache mit vier fein abgestimmten Satelliten-Spritzern:
- **Shader:** Principled BSDF in `#00A8E1`, hoher Clearcoat (`Coat Weight = 1.0`, `Coat Roughness = 0.012`), geringe Basis-Rauheit (`0.06`) und dezente Subsurface Scattering (`Subsurface Weight = 0.08`) für nassen Lackglanz.
- **Kein Text** — reine, skulpturale Formsprache.

## 3. Asset-Übersicht

### a) App-Icon (Adaptive Icon & Themed Icon)
| Datei | Format | Verwendung |
| --- | --- | --- |
| `renders/ic_launcher_foreground.png` | 1024px RGBA PNG | Adaptive Icon Foreground (Safe-Zone 66/108) |
| `renders/ic_launcher_background.png` | 1024px PNG | Adaptive Icon Background (`#232F3F` Midnight Blue) |
| `renders/ic_launcher_composite.png` | 1024px PNG | Vollständige Icon-Vorschau / Store-Icon |
| `renders/ic_launcher_monochrome.png` | 1024px RGBA PNG | Referenz-Silhouette für Android 13+ |
| `vectors/ic_launcher_monochrome.xml` | VectorDrawable (108dp) | Android 13+ Monochromes Themed Icon |

### b) Landian-Badge
| Datei | Format | Verwendung |
| --- | --- | --- |
| `renders/landian_badge.png` | 1024px RGBA PNG | Freigestellter Tropfen für hochauflösende Vorschauen |
| `vectors/ic_landian_badge.xml` | VectorDrawable (24dp) | Scharfe Darstellung in App-Liste, Transfer-Verlauf & Shortcut-Canvas |
| `vectors/ic_stat_landian.xml` | VectorDrawable (24dp) | Monochromes Small Icon für Benachrichtigungen & QS-Tiles |

> **System-Hinweis:** Das von Android gezeichnete Koffer-Badge auf Arbeitsprofil-App-Icons im System-Launcher lässt sich aus Sicherheitsgründen nicht durch eine Profile-Owner-App ersetzen. Das blaue Landian-Badge wird deshalb programmatisch auf allen von Landian erzeugten Launcher-Shortcuts (per Canvas unten rechts) sowie überall in der Landian-UI und in Benachrichtigungen verwendet.

### c) Startscreen Hero-Grafiken
| Datei | Zustand | Bedeutung |
| --- | --- | --- |
| `renders/hero_bridge_flow.png` | **Fließend (Offen)** | Flüssige `#00A8E1`-Brücke zwischen „Privat“ (Weiß) und „Arbeit“ (Midnight Blue) |
| `renders/hero_bridge_drip.png` | **Tropfen (Nur Dateien)** | Kontrollierte einzelne Tropfen über die Profilgrenze |
| `renders/hero_bridge_sealed.png` | **Getrocknet (Isoliert)** | Getrennte, matte graue Flächen ohne Austausch |

### d) Onboarding- & Leer-Zustand-Illustrationen
| Datei | Screen |
| --- | --- |
| `renders/illus_onboarding_profiles.png` | Onboarding: Zwei Profile („Privat“ & „Arbeit“) |
| `renders/illus_onboarding_bridge.png` | Onboarding: Bidirektionale Bridge & File Shuttle 2.0 |
| `renders/illus_onboarding_migration.png` | Onboarding: Shelter-Migration & Einrichtung |
| `renders/illus_empty_state.png` | Leer-Zustände (Suche, Transfer-Verlauf, gefilterte App-Liste) |

### e) Splash-Screen-Sequenz & Animated Vector Drawable
| Datei | Verwendung |
| --- | --- |
| `renders/splash/splash_burst_01.png` … `08.png` | 8 Keyframes (1024px RGBA PNG): vom gespannten Tropfen bis zum Aufplatzen |
| `vectors/avd_landian_splash.xml` | Natives Android `AnimatedVectorDrawable` für die Android SplashScreen API (`windowSplashScreenAnimatedIcon`) |

## 4. Design-Tokens

Siehe [`tokens.json`](tokens.json) (maschinenlesbar) und [`tokens.md`](tokens.md) (Farb-, Typo-, Shape-, Blur- und Motion-Spezifikation).

## 5. Screenshots der Hauptscreens

Automatisch per Compose-UI-/Robolectric-Native-Graphics-Test (`MainScreensScreenshotTest`) in `design/screenshots/` sowie für F-Droid unter `fastlane/metadata/android/{de-DE,en-US,sq-AL}/images/phoneScreenshots/` erzeugt:

| Screen | Datei | Vorschau |
| --- | --- | --- |
| Startscreen / Bridge (Dark Mode – Standard) | `screenshots/01_home_dark.png` | ![Startscreen Dark](screenshots/01_home_dark.png) |
| Startscreen / Bridge (Light Mode – „Nur Dateien“) | `screenshots/02_home_light.png` | ![Startscreen Light](screenshots/02_home_light.png) |
| Bridge-Einstellungen (Presets & Einzelregeln) | `screenshots/03_bridge_settings.png` | ![Bridge-Einstellungen](screenshots/03_bridge_settings.png) |
| Apps („Arbeit“ inkl. Messenger-Paket & Landian-Badge) | `screenshots/04_apps_work.png` | ![Apps Arbeit](screenshots/04_apps_work.png) |
| Transfer – File Shuttle 2.0 (Privat \| Arbeit) | `screenshots/05_transfer_dual.png` | ![Transfer](screenshots/05_transfer_dual.png) |
| Einstellungen (Material 3 Expressive, Sprache DE/EN/SQ) | `screenshots/06_settings.png` | ![Einstellungen](screenshots/06_settings.png) |
| Onboarding & Shelter-Migration | `screenshots/07_onboarding.png` | ![Onboarding](screenshots/07_onboarding.png) |

Reproduzierbar neu erzeugen:
```bash
./gradlew testDebugUnitTest --tests "eu.reluxgroup.landian.MainScreensScreenshotTest"
```
