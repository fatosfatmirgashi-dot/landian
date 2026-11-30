# Landian (蓝点) Design Tokens

Haltung: **Dieter Rams – „weniger, aber besser“.** Ruhige Geometrie, großzügiger Weißraum, präzise Typografie und ein einziger lebendiger Akzent: der nasse blaue Tropfen **#00A8E1** auf **Midnight Blue #232F3F** und klarem **Weiß**.

## 1. Farb-Tokens

| Token | Hex | Rolle |
| --- | --- | --- |
| `landianBlue` | `#00A8E1` | Primärakzent, Landian-Tropfen, aktive Bridge, Badge |
| `landianBlueDeep` | `#007EAD` | Pressed-State, Gradient-Tiefe, Light-Mode-Kontrast |
| `landianBlueBright` | `#44C9F5` | Specular-Akzent, eingeschränkte Bridge („Nur Dateien“) |
| `midnightBlue` | `#232F3F` | Standard-Surface im Dark Mode, „Arbeit“-Profilkarte, Icon-Hintergrund |
| `midnightDeep` | `#161F2B` | Tiefster Dark-Mode-Hintergrund |
| `porcelainWhite` | `#F5F7FA` | „Privat“-Profilkarte, ruhiger Light-Mode-Hintergrund |
| `driedGrey` | `#7B8794` | Geschlossene/isolierte Bridge („Isoliert“) |
| `panicRed` | `#E03131` | Panik-Knopf & kritische Sicherheitswarnungen |

- **Standard-Modus**: Dark Mode (Midnight Blue `#232F3F`), Light Mode gleichwertig implementiert.
- **Dynamic Color**: Optional in den Einstellungen zuschaltbar; Standard bleibt das Landian-Theme.

## 2. Typografie (`Noto Sans`)

| Rolle | Größe | Zeilenhöhe | Gewicht | Tracking |
| --- | --- | --- | --- | --- |
| Display Large | 44 sp | 50 sp | Bold (700) | -0.5 |
| Headline Medium | 26 sp | 32 sp | SemiBold (600) | -0.2 |
| Title Large | 21 sp | 27 sp | SemiBold (600) | 0.0 |
| Title Medium | 16 sp | 22 sp | SemiBold (600) | 0.1 |
| Body Large | 15 sp | 22 sp | Regular (400) | 0.15 |
| Body Medium | 13.5 sp | 19 sp | Regular (400) | 0.2 |
| Label Large | 14 sp | 20 sp | SemiBold (600) | 0.1 |
| Label Small | 11 sp | 15 sp | Medium (500) | 0.4 |

## 3. Material 3 Expressive: Shapes, Motion & Blur

- **Shapes**: Großzügige, weiche Radien (`14dp` Chips, `20dp` Karten, `28dp` Hero/Sheets, `36dp` Expressive-Container) mit Shape-Morphing bei Toggle- und Filter-Elementen.
- **Motion**: Expressive Spatial Spring (`dampingRatio = 0.72`, `stiffness = 380`) für Layouts & Shared Elements; kritisch gedämpfter Effects Spring (`dampingRatio = 1.0`, `stiffness = 900`) für Farben & Alpha.
- **Blur & Tiefe**:
  - Ab **Android 12 (API 31+)**: `RenderEffect` / `Modifier.blur` sparsam eingesetzt auf gescrollter Top-Bar (`20dp`), Bottom Sheets & Dialog-Backdrops (`24dp`) sowie schwebenden Status-Karten über der Hero-Grafik (`16dp`).
  - Unter **Android 12 (API 26–30)**: Sauberer, ruckelfreier Fallback mit hochdeckenden, halbtransparenten Flächen (`90–92 %` Deckkraft) und feiner `1dp` Haarlinie.
