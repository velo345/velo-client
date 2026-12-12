# Spawn-FPS (LuckySMP /spawn) – Stand 12.12.2026

## Messmethode (neu, fair)
- Offline-Nachbau des echten LuckySMP-Spawns: 469 Entities (279 Block-, 165 Text-, 19 Item-Displays) aus dem Live-Server gedumpt und im Singleplayer platziert.
- Kamera dreht sich, aufgenommen werden **genau 2 volle Umdrehungen** nach 20 s Aufwärmen (~45 s pro Lauf).
- Wichtig: Die FPS hängen stark von der Blickrichtung ab (1470–1900). Frühere Zahlen mit anderem Zeitfenster waren dadurch verzerrt.

## Ergebnisse (RTX 3060, 1080p, Vulkan, 26.2)
| Szene | FPS | ms/Frame |
|---|---|---|
| Normale Welt (gleiche Kamerafahrt) | 1560 | 0,641 |
| Spawn ohne GPU-Text | 1230 | 0,813 |
| Spawn mit GPU-Text (neu) | 1254 | 0,797 |
| nur Text-Displays | 1445 | 0,692 |
| nur Block/Item-Displays | 1408 | 0,710 |
| halbe Auflösung: Welt / Spawn | 2345 / 1730 | 0,426 / 0,578 |

**Spawn = ~80 % der normalen Welt** (Ziel 90 % noch nicht erreicht).

## Was gebaut wurde
- **GPU-Text-Meshes (26.2):** Statische Welt-Texte (Hologramme, Text-Displays) werden einmal auf die GPU gelegt und danach nur noch gezeichnet. Pixelgenau identisch (Vulkan + OpenGL geprüft).
  - Text-Aufbau auf dem Render-Thread: von 24 % auf unter 6 % gesunken.
  - FPS-Gewinn in der fairen Messung: **nur ~+2 %**. Die Commit-Nachricht „1263 → 1420“ war ein Messartefakt.
- Bench-Werkzeuge: Spawn-Dump vom Server + Offline-Replay, faire Umdrehungs-Messung.

## Wo die restliche Lücke steckt
- Halbe Auflösung zeigt die gleiche Lücke (~0,15 ms) → **keine GPU-Füllrate**, sondern fester CPU-Aufwand pro Frame.
- Render-Thread am Spawn: +~240 µs Java pro Frame. Verteilt auf ~470 Entities, je ~0,3 µs:
  - Sichtbarkeit +46 µs
  - Render-State +44 µs
  - Submit +43 µs
  - Feature-Vorbereitung +31 µs
  - Frame-Graph +35 µs
- Es gibt keinen einzelnen Hotspot mehr. Kleine Tricks bringen jeweils nur 1–2 %, also im Messrauschen.

## Vorschlag (braucht dein OK – neue Idee)
**„Statische Displays backen“:** Unbewegte Block-, Item- und Text-Displays einer Gegend werden zu einem einzigen GPU-Mesh zusammengefasst. Sie laufen dann gar nicht mehr durch Sichtbarkeit, Extract und Submit, sondern sind ein Draw wie Terrain. Bewegte oder geänderte Displays fallen automatisch in den normalen Pfad zurück.
- Erwartung: Der Großteil der 0,15 ms verschwindet. Damit wären **~90–95 %** der normalen Welt realistisch.
- Aufwand: groß (eigenes System, Licht- und Änderungs-Erkennung), Risiko mittel.

Offen ebenfalls: Greedy-Meshing / „Fusen“ für die normale Welt (Shading muss gleich bleiben) – auch erst nach deinem OK.
