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

## Update 06:25: animated holograms

The spawn replica can now be animated like the live server (`-Dvelo.benchAnimate`): 46 holograms bob, 46 change their text about 1.5 times a second, and 19 blocks spin.

**What changed (26.2, 4 commits):**
- **Text displays** follow their live transformation and any billboard (center/vertical/horizontal/fixed). Bobbing holograms stay frozen.
- **Block displays** follow their live transformation. Spinning blocks stay frozen.
- **Re-sent values** that did not change (hologram plugins send all data with every step) no longer count as a change.
- **Player heads in text** now go on the GPU text path. Each head's skin is re-checked every second, and a skin that loads later rebuilds the mesh. Previously about 95 text submits per frame fell back to vanilla.
- **Bug fix:** frozen text in frames without any vanilla text was drawn with a stale view matrix (wrong place). It is now drawn after the translucent pass.
- **Bug fix:** a mesh give-up now backs off for 2 s instead of sticking forever.

**Pixel diffs:** on vs off, static and animated, show no differences except the HUD and moving mobs.

**FPS:**

| Replica | FPS | Share of empty world (1726) |
|---|---|---|
| Animated, static displays off | ~1320 | |
| Animated, static displays on | ~1375 | ~80% |
| Static | ~1450 | ~84% |
| All displays removed | 1682 | 97% |

So the remaining gap is the displays. What still costs time:
- About 14% goes to the per-display check and visibility test across ~440 displays per frame.
- Item displays are not frozen yet (~3%).
- Text that really changes is rebuilt every time.

**Next steps** (would get closer to 90%):
- Group frozen displays by chunk section, with one visibility test per group.
- Freeze item displays.

**Not done yet:** 26.3 and 1.21.11 ports (once 26.2 is accepted).
