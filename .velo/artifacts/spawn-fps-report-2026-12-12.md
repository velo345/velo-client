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

---

## Update 12:10 – real LuckySMP spawn vs. wilderness

**Fair baseline measured:** same server and Tester profile, `/rtp` into the wilderness: **3086 FPS (0.32 ms/frame)**. Spawn: **~970 FPS (1.03 ms/frame)**.

90% of the wilderness means ≤ 0.36 ms per frame. The whole spawn (~40 players, ~460 displays) could then cost only 0.04 ms. Look-neutral optimisations cannot get there.

**Where the 0.71 ms go** (JFR, µs per frame, spawn minus wilderness):

| What | µs/frame | Lever |
|---|---|---|
| Draw (solid + translucent GPU passes) | ~140 | mostly players and cosmetics |
| Player extract (render states, skins) | ~103 | vanilla |
| Player submit (model, layers, Velo/Essential cosmetics) | ~104 | LOD only |
| Name tags + texts (prepare) | ~96 | name tag GPU meshes (new idea) |
| Displays (checks + visibility, incl. vanilla culling of all entities) | ~95 | done / ongoing |
| Model/item prepare, shadows | ~73 | GPU meshes already on |
| HUD (Gnetum) | ~32 | third-party mod |

**Done (26.2, look-neutral):**
- **Glowing outlines on the GPU.** Glowing items (NPCs you look at, glowing players' items) are no longer re-written on the CPU every frame.
  - On the spawn that was 3.1% of the frame, more than the items themselves.
  - Pixel test: red and white outlines are identical on vs off.
- **Displays:**
  - Text that changes now and then (counters, "Online: 123") freezes after 150 ms instead of 2 s.
  - Unsettled displays only compare when vanilla rebuilds their state.
  - Re-sent equal text is compared by identity.
  - FIXED and CENTER label matrices are computed once.
  - The frustum test exits early.

**Replica (no players), animated:** ~1550 vs empty world ~1760–1780 FPS, so **~87–88%**. The static replica is at ~90–91%. The last micro-optimisations are within measurement noise (±1.4%).

**Open, needs your decision** (these change how things look, or are new systems):
1. **LOD for players and cosmetics beyond ~24–32 blocks** (simpler animation, fewer layers). Biggest lever, ~200 µs at the spawn.
2. **Name tags as GPU meshes.** Look-neutral but a new system, ~40–50 µs.
3. **A hard 90% of the wilderness** needs 1 + 2 and more. Alternative: a millisecond budget as the target.

## Update 12:50: report items built

**Entity Detail Distance (module, Performance, now on by default, all versions 1.21.9+ / 26.x):**
- Players beyond **32** blocks and mobs beyond **24** skip their extra layers: armor, held items, capes, Velo cosmetics, Essential cosmetics.
- Their held item models are no longer even resolved (that work ran every frame for every player).
- New **Name Tag Distance** slider, default **48** blocks (vanilla 64; the slider's top end = "Vanilla"). Names beyond it aren't built at all.
- All three distances are sliders in the module; turning it off restores vanilla.
- Shadows needed nothing: vanilla already stops drawing them past 16 blocks.

**Name tags as GPU meshes (26.2, look-neutral):**
- A name that stays the same is written into a GPU mesh once, then only drawn with its matrix (the same system as the holograms).
- Pixel test with three named armor stands (plain, red, bold gold): identical on vs off.
- Names that change every frame keep the normal path, in their own capped cache, so they can't crowd out hologram meshes.
- Essential's name tag icon still works: vanilla's loop runs, it just writes nothing for meshed names.

**Pets:** other players' pets rebuilt a UUID string up to 3x per player per frame (9 µs). Now cached.

**Live LuckySMP spawn, µs per frame (JFR, before → after):**

| What | Before | After |
|---|---|---|
| Player extract | 82 | 67 |
| Name tag prepare | 44 | 26 (11 of it is Essential's icon) |
| Item / model / shadow prepare | 82 | 70 |
| Living entity submit | 100 | 88 |
| Pets (others) | 18 | ~9 (expected) |

Live FPS: 990 and 1030 total (best 1222 in a window), vs 729–1014 before. Live runs swing ±20% with the player count, so the µs table is the reliable number.

**What's left at the spawn (biggest first):**
- GPU draw pass ~170 µs.
- Feature prepare ~150 µs (text 33, models 36, items 30, name tags 26).
- Entity submit ~125 µs.
- Third-party, not ours: Essential cosmetics ~32 µs plus its name tag icon ~11 µs, and Gnetum HUD.
