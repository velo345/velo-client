# Text rendering: chat, F3, tab list, HUD numbers, and the Name Style animation lag (2026-12-07)

Branch `merge-dec1`. Rig: Linux, RTX 3060, headless nested KWin, audio off, 1920x1080, GUI scale 2, RD16, Sodium + ImmediatelyFast +
Gnetum + the usual perf mods (the bench mod sets of `~/.cache/velo-bench`), clean world, standing still. Scenes are driven by the dev
tool `devtools/FontBench` (`-Dvelo.benchFont=f3|chat|chatclosed|tab|hud|parity`), frames come from the neutral bench probe.
Other agents were running benchmarks on the same machine (load 2-6), so every number that matters is an **in-run A/B**
(`-Dvelo.perfAB=...`: optimisation on in even wall-clock seconds, off in odd ones, frames split the same way). Noise of one A/B
is about +-7 %; single-switch runs and the interleaved absolute runs below are the cross-check.

Scenes: **f3** = debug overlay open; **chat** = chat screen open, 40 lines/s (coloured, bold, hover/click, `:emoji:`, wrapped,
Name Styles on most names, names coloured per letter); **chatclosed** = same lines in the HUD chat; **tab** = 80 fake players
(rank prefixes, Name Styles, badges, pings, header/footer; Tier tags need network data and are not in the scene);
**hud** = 8 HUD modules that draw numbers. Frame cost of the scene on 26.2 before the work, same rig, nothing else open:
no overlay 0.582 ms (1718 FPS); f3 0.799 ms; chat open 0.685 ms; chat closed 0.610 ms; hud 0.644 ms.

## Where the time went (JFR, render thread, before)
| scene | what |
|---|---|
| f3 | `Font.width(String)` (called twice per line, a glyph lookup per character) 11.7 %, string -> glyph list (the prepared-text memo can never hit: `text(String)` builds a new character sequence object every frame) 14 %, debug overlay string building 6.5 %, per-glyph render states + vertices 12 % |
| chat | per-glyph render states (`GlyphRenderState` + a fresh `TextureSetup` with two sampler-cache lookups + a `Matrix4f` per letter, per frame) 9.8 %, vertex writing 9.2 % |
| tab | `GuiRenderState` layering walk (`findAppropriateNode` 24 %, `hasIntersection` 16 % self): every new element is tested against every element of the layers above it, O(n^2) for 80 rows x (background, name, ping icon); sorting the layers' elements ~10 % |
Earlier dead ends (text cache, MemoryStack, quad bulk) were not repeated; the prepared-text memo and glyph bulk writes already existed.

## What changed (all default on, internal, no setting; kill switches are system properties)
1. **Name Style animation fix** (`FontPrepareMemo`): text with Name Style letters (or obfuscated letters) is remembered as *volatile* and prepared normally
   every frame; every other line still comes from the memo. Dev A/B switch `-Dvelo.textMemoNameStyles=true` brings the old behaviour back.
   1.21.11, 26.1, 26.2, 26.3 (the memo does not exist below 1.21.11). Also: 26.1 never cleared the memo on a font reload - fixed.
2. **`FontStringMemo`** (`TurboFontStringMixin`, `TurboFontWidthMixin`; `-Dvelo.stringMemo=false`): a plain string drawn again gets the same character
   sequence object (so the memo hits) and the same width, keyed by content + language/font, two-way fixed tables, render thread only, cleared on font reload.
   1.21.11, 26.1, 26.2, 26.3.
3. **`GlyphRuns`** (`TurboGlyphRunMixin`; `-Dvelo.noGlyphRuns`): the letters of one text that share pipeline + glyph texture become one render state
   (one texture setup, one matrix, same vertices in the same order). 1.21.11, 26.1, 26.2, 26.3.
4. **Layer rectangles** (`GuiCellMaskList.anyIntersect`; `-Dvelo.noGuiLayerRects`): the layers' cell mask already said "no" quickly; on "maybe" the remembered
   element rectangles (plain ints) answer vanilla's exact strict-overlap question instead of asking every element for its bounds record.
   1.21.5+ (the existing `GuiLayerIntersectMixin`).
Tried and removed because they did not measure: a banded spatial index for the layering test (on-half 5x slower layering in JFR, tab -11 %), and an allocation-free
replacement for the layer sort comparator (+23 % in one run, -6.5 % in the next, tab all-switches runs negative; dropped).

## Results (in-run A/B, optimisations on vs off; positive = faster)
26.2 Vulkan (all of 1-4 switched together; this A/B build still had the sort comparator, which was dropped afterwards):
| scene | avg FPS off -> on | 1 % low off -> on | ms/frame saved |
|---|---|---|---|
| f3 | 1108 -> 1391 (+25.6 %) | 184 -> 214 (+16 %) | 0.184 |
| chat open | 1145 -> 1222 (+6.7 %) | 167 -> 182 (+9 %) | 0.055 |
| chat closed | 1591 -> 1524 (-4 %, within noise; 3 runs -7 / -4 / +8 %) | 264 -> 272 | -0.03 |
| tab (80 players) | 1159 -> 1022 (-12 %, includes the dropped sort comparator) | 184 -> 199 | -0.12 |
| hud numbers | 1507 -> 1619 (+7.4 %) | 229 -> 246 | 0.046 |
Single switches on tab: layer rectangles alone 993 -> 1147 (+15.5 %); glyph runs alone +0.7 %; sort comparator alone -6.5 % (removed). f3: string memo alone +9.5 %, glyph runs alone +4.4 %.

26.2 interleaved absolute runs, "before" jar (HEAD~, no changes) vs "after" jar (final, no A/B), 16 s each:
| scene | before avg / 1 % low | after avg / 1 % low |
|---|---|---|
| f3 | 1004 / 205 | 1268 / 233 (+26 % / +14 %) |
| chat open | 1303 / 201 | 1218 / 212 (-7 % avg, +5 % low; noise, 40 lines/s arrive in both) |
| tab | 943 / 178 | 1084 / 223 (+15 % / +25 %) - note the Name Style fix makes styled rows cost real work again, the memo used to skip it |
| hud numbers | 1478 / 275 | 1530 / 281 (+3.5 % / +2 %) |

26.3: f3 868 -> 1025 (+18 %), chat 931 -> 976 (+5 %, 1 % low +7 %), tab 849 -> 841 (flat, 1 % low +11 %), chat closed +8 % (earlier run).
1.21.11 (OpenGL/Vulkan jar as in the bench, benchspawn world, much heavier frames): f3 544 -> 582 (+7 %, 1 % low +44 %), hud -0.7 %; chat 595 -> 580 (-2.5 %, noise); tab not measured (no player-list accessor on 1.21.11).

## Pixel output
Same-run A/B screenshots (switches flipped by hand, world frozen with `/tick freeze`, `-Dvelo.benchFontParityAB`): the fixed parity screen
(plain strings the F3 way, boxes, colours, bold/italic/underline/strike, unicode, half-transparent, repeated strings, 40 tab-like rows):
**0 differing pixels**. Chat open, chat closed and tab list with static Name Styles: the only differences are +-1 per channel (max channel-sum 3) spread over the
world behind the text (sky/cloud noise between two ticks); **0 pixels differ by more than 3**, i.e. no glyph, box or layer differs. Obfuscated text, Anti Coords Leak
scrambling and Emoji Chat run through the unchanged `prepareText` / `addMessage` hooks (chat scene contains `:fire:` / `:smile:` / `:heart:` and rendered correctly); small caps ordering untouched.
Not pixel-compared: F3 itself (its numbers change every frame; it uses the same string path as the parity screen), small caps, Anti Coords Leak while hiding.

## Name Style animation lag: root cause and evidence
Cause: `NameStyleGlyphMixin` works out each styled letter's colour *while the text is prepared*. `FontPrepareMemo` (Velo Turbo) keeps the prepared glyph list per text object
and hands it out again, so the colour frozen into it only moved when the memo was missed: the tab list rebuilds a row's name Component every 500 ms (`TabListCache`) -> the
animation stepped at ~2 Hz; a chat line (same sequence object for as long as it exists) stayed frozen until it scrolled, faded or was evicted -> "every few seconds".
Name tags rebuild their components each frame, which is why only chat and tab list showed it.
Evidence (`NameStyles.restyled` counter, letters given a colour per second, same scene, old behaviour via `-Dvelo.textMemoNameStyles=true` vs fixed):
| scene | old: letters coloured / s (frames / s) | fixed |
|---|---|---|
| tab, 80 players (HUD, recorded at display rate) | 1220 (206-721 frames) = 2 refreshes per second | 29,000-35,000 = ~56 refreshes per second (display 60 Hz), every record |
| chat closed (lines standing still) | **0** - frozen for good | 2,600 / s = every HUD record |
| chat open (lines standing still) | **0** | ~100,000 / s = every frame |
(Screenshot series sampled at ~4 pictures/s are in `out/fs-*` of the bench dir; the counter is the exact measure - picture sampling was limited by screenshot read-back cost.)
Fix cost: styled lines are prepared every frame again (as before the memo existed), all other lines stay cached.

## Not verified / limits
- No Windows, no weak hardware; one RTX 3060 box with other benchmarks running (A/B noise +-7 %).
- Tier tags and a real server's tab list were not in the scene; Anti Coords Leak while hiding and small caps not pixel-compared.
- 1.21.11 tab list scene missing; 26.1 only compiled (no run); versions below 1.21.11 have no memo (no animation bug) and no new code paths.
- Tab list on 26.3 shows no gain in avg FPS; its remaining cost is the layer walk for ~240 elements, which only the HUD cache replay could avoid.
