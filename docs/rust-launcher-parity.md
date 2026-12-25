# Rust launcher: parity checklist (1:1 with the Java launcher)

One row per thing the Java launcher does. A row is done only when it is built **and** checked against the Java
launcher. The tester is not switched to Rust until every row passes.

Status: `-` not started · `part` · `built` · `verified`

## Where it stands (2026-11-30, paused by the owner)

Code: `launcher-rs/`. **No usable Rust launcher yet.** All crates build (`cargo check --all-targets`).

- Done and compared with Java: game launch (`gate/launch.py`), data layer (`gate/data.sh`, `gate/datalayer.sh`), Doctor
  logic (`gate/doctor/run.py`), accounts and server APIs (`gate/net/run.py`; the co-op relay scenario now matches too, see Velo World), updater and
  system (`gate/system/run.py`, Linux only).
- UI engine (`velo-ui`, `README.md` there): geometry gate against JavaFX in `gate/ui/run.sh`; next pixels, then 3D.
- Screens (`velo-app`): Home, library, settings started and building; not compared with Java yet. All others missing.
- Velo World / Snake / Blockfall (`velo-world`): checked against the Java game by state, pixels, audio and co-op messages (table below); Home hosting is `velo-app/src/screens/home/arcade.rs`.

Rules for porting agents: `launcher-rs/AGENTS.md`.

## Core (no window needed; checked offline against Java)

| Item (Java classes) | Status | How it's checked |
|---|---|---|
| Paths and data files (VeloPaths, InstancePaths, all `data/*Store`) | verified: 25 files byte for byte, 21 comparison lines | every file read and written back unchanged |
| Settings (LauncherSettings, InterfacePrefs, theme/*) | verified (data and themes; window styling not yet) | round-trip |
| Instances (instance/*: store, icons, archive, running games, memory guard) | verified for store, icons data, archive; running games, memory guard built (stand-in processes) | round-trip, same list |
| Version metadata and downloads (Mojang, Fabric, Ornithe, Downloader, assets, libraries, natives) | verified: same command on all versions, fresh 1.8.9 download started | same URL list and hashes |
| Java runtime selection and AppCDS | verified (launch gate) | same choice per version |
| Launch command (GameLauncher, MemoryPlanner, GraphicsApi) | verified: 11 cases identical, except the heap floor on purpose: "Reserve memory up front" (Rust only, owner 2026-12-01, GAPS.md C) may raise `-Xms` where the PC has room; launch.py accepts only that one argument and only when Rust reports the raise (2026-12-01: 11/11 with 8 GB free = -Xms2048m vs Java 1365m, 1.21.11 identical with 12 GB free (ZGC) and 5 GB free) | byte-identical command per profile and version |
| Performance mods, Fabric API, Velo jar install, addons | verified (launch gate); add-on server sync and the file sync into profiles: gate/system `addons-*` (13) + `jars-refresh`, see Core verification below | same files in `mods/` |
| Instant Play | verified against the 1.6.2.2 jar with stand-in games (26 scenarios, gate/system `ip-*`), incl. the 1.6.2 rules; never with a real game | same state, same log lines after every step |
| Microsoft sign-in, tokens, skins (auth/*) | verified against a fake server (live sign-in never run); restore/refresh flow compared in the UI (gate/flows `restore`: 8 requests of the start equal, `account.json` equal) | device-code flow, same account files |
| Doctor (doctor/*, incl. ClashResolver, learned rules) | verified (logic): 337 synthetic + 201 replayed cases identical to Java; UI dialogs not yet | saved crash reports give the same result |
| Updater, app hop, repair, tester updates | verified on Linux decisions (90 scenarios + 49 app-zip / hop / prepare / tester scenarios, see Core verification); real install, Windows, macOS untested; release pipeline changes needed | old install updates itself |
| Modrinth (search, install, modpacks, datapacks, schematics) | part: mod search, versions, dependency, download and the sha1 lookup equal to Java through the UI (gate/flows `mods`, fake Modrinth, 2 POSTs / same jars; the recorded-assets file differs only through a Java race, see the flows section); modpack search is skipped in tour mode by Rust (Java asks); modpack install, datapacks, schematics not driven | same files installed |
| Client import (Lunar, Modrinth, CurseForge, NoRisk) | built; Modrinth lookups verified (gate/net `clientimport`: identify + import against a fake Modrinth, same requests and files) | same imported set |
| Server pinger, MOTD, worlds / NBT, world import | verified: pinger, MOTD, worlds / NBT / import | same parsed values |
| Server API: social, friends, party, news, store, coins, tester, referrals | verified: requests identical to Java on a fake server; party controller not compared | same requests |
| Discord / single instance / logs / crash check | part: single instance verified both ways, logs and crash check verified (21 scenarios, gate/system `crash-*`, `log-*`); the Java launcher has no Discord presence (only the mod), nothing to port | |

## Screens (checked by screenshot + element positions)

| Screen / dialog | Status | How it's checked |
|---|---|---|
| Window chrome, native drag, placement, min size, splash + intro | built: own frame with drag / resize / window buttons, placement saved and restored, 1240x790 minimum, splash; frame behaviour not compared with Java (needs a real window); pages at the 1240x790 minimum compared: home 126/127, library 99/99, servers 149/152, settings 347/352 (gate steps 13-minsize-*); **maximized frame 330/340 boxes** at 1920x1080 against Java's own maximize button (restored 328/338; the ten are the coins page's owner row, see the audit) - gate/app/scripts/shell.txt `chromemax:`. Java glides its own bounds to the usable area (180 ms) and never uses the window manager's maximize; Rust asks the window manager (Wayland cannot place windows): no glide, deliberate (gate/audit/GAPS.md C) |
| Top bar, side nav, profile switcher, account menu, notifications | built: top bar 50/50 and side nav 77/77 boxes in the page compares; profile switcher popup 340x281 equal (incl. Java's slightly short, scrolling list); **account menu popup 50/50 boxes** and **notifications popover 11/11** (popovers were never box-compared before: `compare.py` now strips JavaFX's popup wrapper pane), entries driven: Skins page 97/98 and Themes page 151/151 after the clicks, bug-report button opens its dialog; the bell now has Java's download row, "Launcher X is ready" and "Update ready" rows and dot (the update states cannot be driven offline) | gate/app scripts/popovers.txt, scripts/shell.txt |
| Home (ridgeline night, 3D player, Play card, news, recent, search, rewards strip) | part: 01-home 267/272 boxes (page 126/127); 3D player with the equipped look, entrance (glow, wave, name tag), B emote wheel, 3D party members and party chat matched by eye (-Dvelo.tourSkin / tourParty, made-up party; party page 117/172, Play card 6 px shorter in Java, unexplained); emote wheel disc glass looks brighter than Java's; outfit-change refresh, real party members and emotes over the network not run; Home arcade host (velo-world): WASD / arrows start it on Home, fullscreen, Esc menu, leaving Home stops it - run by the smoke script, the game itself checked by eye; Ctrl+K search lists profiles, servers, pages and Store items (not compared with Java); owner request 2026-12-01 (differs from Java on purpose): the player is no longer cut off - the camera pulls back (eased, never closer than Java's 93) until the measured reach of wings, cloak, bodywear and the swing of it all fits the box at every turn, and the aura follows the camera - and worn BODYWEAR shows on the Home player on its bones (Java's idle viewer has none); seen with wings (Phoenix) + cloak + aura (Orbit) + crown, backpack, cat ears, boots, front / side / back / other side (steps 60-63, `gate/app/look-seed.py`, `-Dvelo.tourOwned`); the Store wallet's ownership now also re-draws bodywear when it arrives and 'connected' refreshes it (Java: Locker only); Play card kept across page changes and idle mode (it was freed with the old page); `ridgeline` Home, 'recent' / 'what's new' columns and the rewards strip are not on Java's Home any more (`buildHomeHero`, `buildHomeRecent`, `safeWhatsNew` are never called; the rewards strip is on the Store page) | gate/app 01-home, scripts/wheel.txt |
| Library / profiles, instance detail, mods / packs / datapacks / worlds / schematics / modpacks tabs | built, compared offline (boxes within 1 px): library page 93/99 (menu button graphic 2 px), profile page 232/233; whole frame with tabs: resource packs 330/336, worlds 273/280, datapacks 279/284, schematics 278/282, modpacks 267/271, shaders 327/332, Doctor 316/321 (tab runs older than the banner picture fix); installs / downloads / update checks not run; gate/app steps p0-p8 (scripts/instance.txt), 02-profile |
| Instance create, edit, settings, icon, performance settings, graphics toggle | built: new / edit profile dialog 117/117 boxes, change-version panel 299/299 page boxes, profile RAM & JVM dialog matched by eye (live memory numbers differ); profile code dialogs not compared (gate steps 10-dialog-profile, scripts/version.txt, scripts/settings-dialog.txt) |
| Locker: skins, cloaks, wings, bodywear, auras, emotes, kill effects, pets, name style, badges | built: page boxes cloaks 113/118, wings 144/145, auras 133/134, skins 97/98, bodywear 133/136, emotes 93/94, badges 129/130, plus clicks on both sides (scripts/locker.txt: wings 149/150, auras 135/137, name style 349/357, kill effects 153/180); kill effect panel with a Store effect equipped 172/196 page boxes ('Play with sound' button and settings labels in the same place; rest: skull icons about 1 px smaller, the account 'T' text box 7 vs 10 px wide, one Java cell about 1% larger, likely a hover scale); aura / kill-effect stills, 3D wings (motion chips, live sliders), aura around the 3D player and the kill-effect card come from the engine and were checked by eye; kill effect sounds: the 15 WAVs decode (test), never played, so sound output is not verified; cloak upload converter pixels equal Java's `CapeArt` (test), GIF bytes differ (other encoder), upload dialog not compared; skin upload / copy, loadout wear and context menus not driven | gate/app 04-cosmetics, 04b-04g, scripts/locker.txt, scripts/killfx-locker.txt (needs a seeded cosmetics-killfx.json); CapeArtGate.java |
| 3D previews (skin, cloak, wings, bodywear, pets, aura, emote, kill effect) | built: engine viewers (skin3d, wings3d, aura_fx) used in Locker, Store item pages and Home; the engine has its own gate against JavaFX, the screens were checked by eye plus page boxes (aura page 73/73, kill effect page 75/75, bundle page 123/126, cloak page 51/51) | gate/app 05b, 05e, 05j, 05m, scripts/killfx.txt |
| Store, item pages, coins, sale, referrals, web code | built: Store 273/277 page boxes (time text, wing bob), Velo+ 228/228, cloak page 51/51, coins 195/195, referrals 142/143, auras tab 120/124, aura page 73/73, bundles 121/127, bundle page 123/126, Kill FX tab 252/252, kill effect page 75/75; sale strip and sale prices (-Dvelo.tourSale) Home 278/293, Store 413/422, coins 347/356, Velo+ 369/373; web code dialog 9/10 popup boxes (the seconds differ; the extra Close node in the Rust dump is visible in Java too, its dumper leaves button bars out and lists the window twice), countdown ticks; wishlist, gifting, buying, claiming not run (POSTs). Differs from Java on purpose: the sale pop-up opens (Java's `SaleUi.maybePopup` bails when the layer stack has more than 1 child, and it always has 2, so it never opens); here it opens when nothing but the backdrop and the launcher is in the window and looks again every 3 s (up to 2 min) while the splash / a dialog / the update pop-up / setup covers it; seen with `-Dvelo.tourSale=true` (step 41-sale-home) | gate/app 05-store, 05b, 05i-05m, 05k, 05d, 08b, 41*, scripts/killfx.txt, popovers / webcode actions |
| Servers, server edit, rules | built: servers page 98/152 boxes (a 2 px server-text line height shifts the rows below, engine), server dialog 20/20; struck-through server text missing; discover joining and server rules not compared (gate steps 06-servers, 10b-dialog-server) |
| Friends, party, social | built: friends page with demo data 161/161 page boxes (306 total, 301 equal), Party offline 19/19; party chat, friend chat, report dialog and party controller dialogs built, not compared; nothing that sends was run | gate/app 05c, 05g with DumpFriends.java and VELO_GATE_FLAGS=-Dvelo.gateFriends |
| News, news post, news editor, polls, changelog, update popup / dialog | part: News list, post, editor, poll editor, bug reports built (page boxes: list 239/251, post 189/193, editor 132/135 with the editable tag box); update popup compared (frame boxes 289/294 ready, 290/295 available; steps 23*), update / repair progress dialog built, not compared; publishing, voting not run | gate/app steps 01b-01d (demo feed) |
| Media: clips, clip player, screenshots | built: with made-up clips and screenshots gallery 29/29 page boxes, screenshot viewer 19/19, AVI viewer with recap and trim bar 68/78 (playhead timing differs between the two drivers); FFmpeg player test (decode, seek, stop at trim end, silent clip); sound output, Clips Pro viewer UI, trimming / saving, share links, export, delete not run | gate/app 05f-clips, scripts/media.txt with VELO_GATE_MEDIA=1 |
| Settings pages, theme editor, colour picker, customize screens | built, compared offline: settings page 347/352 (only live memory numbers differ), theme editor 151/151, switch page 59/59; customize page boxes: title 156/156, pause 163/163, loading 100/100, menus 132/132, server list 110/111 after a tab click on both sides (the one box is the clicked button, still hovered in Rust); screens.json / glass.json byte for byte after the same clicks; preview text looks heavier (engine); file pickers not driven (gate steps 03-settings, 08-themes, 03c-customize-*, scripts/customize*.txt) |
| Sign-in, onboarding, client import, system check | part: sign-in dialog and account page built (account page 114/114 boxes; sign-in compared by eye); client import page 59/59; first-run guide frame 71/72, steps 333/338, 319/324, 327/332, steps 3-4 compared by eye; launcher tour first stop 18/21 frame boxes, page behind it 127/127, and by eye (step 41-launcher-tour; later stops not compared); system check built, not compared (gate steps 07-account, 07b-signin, 09-switch, 09b/09c-firstrun) |
| Crash report, Doctor dialog and panel, repair, error, confirm, bug report, report questions | built: Doctor section on the profile page, confirm dialog 10/10, crash report dialog 50/50 and bug report dialog 43/44 boxes compared (steps 09-crash, 10d-bugreport); Doctor dialog before Play, repair, error, report questions and launcher error card built, not compared (a UI-thread panic after start is caught by the window loop (velo-ui `Guarded`, gate/flows/panic.sh: logged, card offered, all 24 pages still came up); a panic during start-up is caught and handed to the report form; a forced panic was caught and the launcher stayed up, the form window itself was not seen) |
| Testing page and **tester window** (tester builds) | built: the Tester window (test plan, report form with files / drop / paste, My reports, Known issues, Logs, Results for owners) as its own window; boxes of the pages equal Java's except an invisible nav icon (plan 68/71, report 47/51, mine 31/34, known 31/34, logs 53/56 - gate/app/wincmp.py, offline with a made-up plan); the what's-new / update-ready cards and the start-up update check are built, not compared; sending reports, uploads, replies, downloads not run (they POST to the server); the in-launcher Testing page of Java is not reachable in Java either (the nav row opens the window) | gate/app steps tw-*, scripts/tester.txt |
| Owner views (players, reports, previews, partners), Velo+ pages | built: panel with Cosmetics / Bundles (list, editor) / Collections / Players / Partner servers / Reports; page boxes 05h/08c 440/481, bundles 218/259, bundle editor 327/370 (nav rows 1 px taller in Java, date picker parts); aura / kill-effect thumbnails drawn; nothing that POSTs was run (save, give coins, bans); Velo+ page 228/228 (Store) | gate/app 05h-owner, 08c-08e |
| Offline banner, toasts, skeletons, scroll keeping, popovers | built: offline banner boxes equal in every compare (top bar + banner 50/50); popovers compared (top bar row); **toasts** checked in code: all 68 Java `Toasts.show` calls against Rust (`gate/audit/toasts.py`: 10 had another icon / colour, so another sound, fixed; 0 differ now), no box compare (no toast appears offline in a script step); **scroll keeping** is now `shell/scroll_keeper.rs` = `ScrollKeeper` (pixels, horizontal too, follows growing content until a scroll / click / 2.5 s, "same page" = root type + first label), read side by side, no pixel gate (timing); skeletons mirrored, no stable frame to compare | gate/app (every offline compare), gate/audit |
| Advent calendar, Christmas scene | built: calendar window over the winter ridgeline, doors (Java's shuffle order, test), swing with the perspective effect, 3D present drop / shake / burst, rays, confetti, reward panel; with the demo data window 525/542, present 531/566, reward 538/664 boxes (rest: icon stroke bounds, sheen / ray / confetti phase, the player shadow; for the reward step the Java dump still holds its 3D warm-up node, taken out before comparing); claiming (POST) not run. Differs from Java on purpose: the calendar opens by itself after sign-in when today's door is closed (Java's more-than-1-child guard never let it); same rule as the sale pop-up, retried every 3 s while something covers the window; the auto-open itself is not driven offline (needs a connected account) | gate/app 40b-40d (JAVA_EXTRA=-Dvelo.launcherTourExtra=advent) |
| UI sounds, launcher themes | built: the Java WAVs embedded, all decode (engine test); clicks, hovers, toggles, page / tab ticks, toasts, start and launch swells, advent door and update pop-up wired as in Java; sound output never played here (headless), volume / timbre not compared; `UiSounds.install` read against `ui_sounds::install` (hover rule 70 ms, click / toggle / page / tab mapping, 40 ms debounce: same). Themes: all 6 presets applied in the smoke run; theme editor is in the settings row | gate/app/smoke.sh, `ui_sounds` tests |

## Animations, shortcuts, easter eggs

| Item | Status |
|---|---|
| Page transitions, hover / press motion (UiMotion), particle background, ridgeline bob/twinkle | built: page enter / stagger / popover motion and hover / press motion on in the launcher; smoke run changes pages faster than the animations. Fixed in the engine: page changes panicked in a real window (play-once disposal), and key frame actions of repeating timelines ran at most once (every countdown, poll and the idle tick) - now as JavaFX measured (`gate/app/timeline-probe.sh`, tests in `velo-ui/src/anim.rs`). Motion curves are not compared frame by frame beyond the engine's interpolator gate. `ParticleBackground` is unused in Java; the ridgeline view is only used by the advent calendar |
| Konami code: backflip + confetti | built: run by the smoke script (offscreen), confetti seen; on Home the first arrow also starts the arcade, as in Java; backflip needs the server's emote list, not seen offline |
| 3–4 a.m.: sleepy moon, "Go to bed… one more game?" | built: seen by eye (the run happened at 3-4 a.m.; `-Dvelo.gateLateNight=true` forces it), not compared with a Java picture |
| Velo birthday: party hat for the day | built: date rule and first-start fallback as Java, hat switched on before the viewers are made; on Home at 1536x940 neither Java nor Rust shows anything above the head (pictures compared), so the hat itself is unverified there |
| Keyboard shortcuts (inventory in phase 0) | built: Ctrl/Cmd+K search, Ctrl/Cmd+Shift+B bug report, B (hold) emote wheel, WASD / arrows arcade, Konami, list Ctrl+A / Delete, search arrows / Enter / Esc, media I / O / arrows, tour arrows; the smoke script drives the search field, B, WASD, Konami, Esc (the Ctrl combinations are not pressed). Known gap: the B wheel opens while an empty text field you clicked into has focus (Java types the b) |

## Velo World (arcade on Home)

Gates in `launcher-rs/gate/world/` (all inside a virtual KWin, nothing on the owner's screen; run everything with the
`all.sh` pattern: `game.py`, `frames.sh frames menus skins`, `gen.sh`, `audio.sh`). The Java side is the real
`launcher.jar` of the current app folder, driven through reflection (`GameGate.java`); the Rust side is
`velo-world/examples/gate_game.rs`. Every tick both print the whole game state (doubles as raw bits, hashes of lists)
and the two files must be byte for byte equal.

| Item | Status | Numbers (2026-12-01) |
|---|---|---|
| World generation: noise, chunks, biomes, trees, structures, villages, gates, dungeons, textures, recipes | verified | `gen.sh`: 409 lines identical (5 seeds x 121 chunks x 2 modes, 3 dungeons per seed, every item / tile / mob / boss texture hashed) |
| Simulation determinism: physics, mobs, bosses, items, liquids, mining, crafting, trading, save / reload | verified | 17 scripted scenarios, 101,601 ticks, 2.8 million state lines identical (smoke, world fuzz, places, mining, liquids, dungeons, bosses, shop, Snake, Blockfall, shell, frames, skins, menus, clicks, coop host, coop guest). Bugs found and fixed: villager home used integer division; boss tour scenes threw a Java ConcurrentModificationException the port swallowed |
| Villages, outposts, dungeons, bosses and their art | verified | in the scenarios above (3 seeds x 3 bosses fought, 18 Java exceptions mirrored one for one) |
| Blockfall and Snake | verified | 20,968 + 6,742 ticks identical (random play, game overs, restarts, save / reload, switching) |
| Chip audio | verified | 53 effects + 14 music tracks: 100 % of over 13 M samples bit-identical; the real Java mixer thread (fake sound line) vs the Rust mixer: 2,713 blocks, 1.39 M samples, 0 differ (volumes, mutes, cross fades, 12 voice limit) |
| Rendered frames | verified within anti-aliasing | against JavaFX's GPU pipeline (what players see; its software pipeline is one pixel off on 3x tiles): 79 world frames mean 0.47 % of pixels differ by more than 8, 0.18 % by more than 32 (worst 0.38 %); 13 menu frames 1.9 % / 1.05 % (text weight, round corners); 24 skin frames (classic, slim, legacy, none) 0.5 % / 0.16 %. Look at `png/` in the run folder |
| Controls (HUD buttons, pause menu, volume sliders, inventory, crafting, scroll bar, trader) | verified | `clicks` scenario: real JavaFX pointer events into the real controls vs the Rust shell, 3,530 ticks identical (thumb grab / track jump on sliders, scrim click drop / close, halo of the card shadow) |
| Co-op through the party relay | verified | host and guest games exchange messages through in-memory links: about 19,000 host messages + 491 guest messages byte equal, every message type (welcome, set, hit, shoot, drop, took, loot, pvp, rules, say, boss_dead, sim, players, me, proj); relay protocol + null fields against a fake relay: `gate/net/run.py coop` same (the "null-field" difference no longer shows; both sides print `{"t":"hello","n":null}`) |
| Remote skins | part | the skin goes to the rig the same way (gate uses made-up skins, no Mojang lookups); the Mojang profile fetch is never run |
| Home hosting (keys, mouse, clock, fullscreen move, text fade, suspend, save) | built | `velo-world/examples/home_host.rs` runs the same steps without a window (card -> fullscreen game -> card); the app's own copy is `screens/home/arcade.rs`; not compared with Java on a real window |

Not verified: the Java reference runs with the JVM's `sin` / `cos` / `pow` intrinsics off (the port implements fdlibm;
the shipping JVM's intrinsics can differ in the last bit, which shows in particles and motes after a few seconds -
7 scripts compared under both: the shop script matches fully, the others diverge after 90 to 235 ticks); Windows and macOS; real sound
output; a real window (all pictures are offscreen); text is about 0.3 px bolder than JavaFX's (engine request in
`velo-ui/NOTES-for-screens.md`).

## Gap audit (2026-12-01, `gate/audit/`)

`gate/audit/GAPS.md` lists every Java string (5563 user-facing literals: 352 had no Rust twin, all sorted: 46 dead Java code, 38 dev flags,
71 log text, 59 JVM-only, 20 patterns, 118 with a verdict each, none open), key (301), method (570) and toast with no Rust counterpart, and the Java
code nothing calls. `strings.py`, `keys.py`, `methods.py`, `deadcode.py`, `classify.py`, `toasts.py`, `counts.py`, `numbers.py`, `gaps.py`: no window, no network.
Closed from it: bell update rows + download progress, `ScrollKeeper`, 13 toast icons / colours, `Clipboards.copy` fallbacks, the install permission
dialog (`askForAccess`), `GameWindow.focus`, `Application.stop` (arcade save, `LauncherSocial.shutdown`), tester drop highlight + engine `DragExited`,
`TesterLogging`, `-Dvelo.autoLaunch` / `tourPopover`, two empty / failed list texts, "Couldn't install X" for installs without a bar.

**Method audit** (`gate/audit/METHODS.md`, generated from `method-verdicts.tsv`): the 570 Java methods without a name twin, one row each. 248 were read
next to the Rust (205 equal, 30 differed and were fixed, 13 more differ on purpose), 124 are covered by a gate that runs the path (`launch.py`, `data.sh`,
doctor, net, system, world, ui), 111 are dead or built and never shown, 66 are JVM-only, 11 are dev flags, 10 stay pending (Windows retries, Instant Play,
client import, add-on sync, installer run, macOS arch: platform / core-flows work, no gate, not read). The 97 "page builders compared by page boxes only"
were read handler by handler on 2026-12-01 (datapacks / schematics / modpacks / worlds tabs, project page, tester report form, party chat and lobby,
media gallery, settings key card, aura settings, name style editor, pet sheet, locker preview cache, ...): 13 differed and were fixed (Skeleton.detail
as the loading page of the project / datapack page; the 8-card skeleton while schematics / modpacks results load; "Import failed" without the file
name; the project page set no text colour at all; a Locker preview from the cache no longer drops the live wing / aura handle; the pet sheet cache is
least-recently-USED; the party lobby ignores a rename; first-of-equal-dates for "newest version"; the 250-icon cache of `RemoteIconLoader`; "Open
folder" shows the error dialog / status line when the opener cannot start). Fixed earlier: VersionMigration's
"Couldn't check the mods" path (and a panic in the check or in a launch no longer leaves a busy card), Home's name tag after a Velo+ change, a wallet /
wing-catalog redraw of whatever page is open, the manual update check's state, Instant Play's toggle, game-exit order and tester launch / session
events, the arcade's trim request, "Update all"'s cache, read-only files on Windows, and more (list in GAPS.md A). Open: the coins page owner combo (4 px),
window maximize glide (platform), and the pending rows above.

## Gate rerun (2026-12-01, after the method / handler audit)

Every gate with recorded numbers was run once more, one at a time, against Java launcher **1.6.2.2**. Nothing regressed in Rust; four gates had
drifted because the reference jar is built from `release-1.6.2` while the Rust port follows this tree (`vulkan-1.21.11`). The jar lacks five commits of
this tree (`3ed89a4` own Vulkan renderer, `fb51536` Doctor version changes, `900c042` Instant Play marker, `f4587a4` performance-mod picks, `dcd6222`
Vulkan is the default on 1.21.11) and has three this tree lacks (`54fc9fd` clash resolver, `86dff1d` / `f2fd3ee` Instant Play: fingerprint without
`options.txt`, zip import). The gates now take the packages Rust is ported from out of the source tree, as the Doctor gate always did: `doctor/` +
`GraphicsApi` + `GameJars` (gate/doctor), `launch/*` (gate/launch.py), `InstantPlay` is no longer taken from the source tree: since the 1.6.2 commits are ported, gate/system runs the reference jar's own; the system gate pins both sides to version 1.6.1.5 and
unpacks its reference per build (`system/ref-<build>`, a stale `ref` of 1.6.1.5 had made 29 of 90 scenarios differ); launch.py extracts per build too (a stale
`1.21.11.vulkan` marker), can pin `/proc/meminfo` (`VELO_LAUNCH_MEMINFO`: ZGC vs G1 depends on free memory right now) and run without the Vulkan marker
(`VELO_LAUNCH_NO_VULKAN_MARKER`). **Port backlog:** `54fc9fd` clash resolver (another agent); the Instant Play commits `86dff1d` / `f2fd3ee` are ported (Core verification below).

| Gate | Now | Before |
|---|---|---|
| data.sh | 6 fixture files + 20 files of a throwaway home, all equal | 25 files |
| datalayer.sh | 21 scenarios + 23 requests equal | same |
| doctor | 337 / 337 synthetic, 201 / 201 replayed | same |
| net | 21 of 21 scenarios | 19 of 20 |
| system | 90 / 90 | 90 / 90 |
| launch.py | 11 / 11 with a pinned roomy `/proc/meminfo` (tight and no-Vulkan-marker variants not run); 2026-12-01 after "Reserve memory up front": 11 / 11 with 8 GB of 16 free (only `-Xms` differs, on purpose), 1.21.11 byte-identical with 12 GB and 5 GB free | 11 / 11 |
| ui: pixels, backdrop, interpolators | identical, identical, 0 | same |
| ui/run.sh | screens 18 scenes / 840 nodes 0 differ; sweep 38 / 5479 0 differ; requests 63 nodes 5 differ (corpus `s150` no longer exists) | same |
| ui: scene3d, skin3d, wings3d | 82 files worst 0.004 %; 12 renders worst 1.09 %; 41 renders worst 1.08 % | same |
| ui: wingrigs, effects, aurafx, christmas | 1,861,439 and 5,980,474 numbers bit-identical; 73 stills worst 2.70 %; identical | same |
| world | gen 409 lines; game 17 scenarios / 101,601 ticks / 2.8 M lines; audio 53 + 14 tracks (13.5 M samples) and mixer 2,713 blocks bit-identical; 79 frames 0.47 % / 0.18 % | same |
| app, page boxes | home 267/272, library 240/244 (page 99/99), profile page 233/233, settings page 346/352, servers 152/152, account 114/114, themes 151/151, switch 59/59; Locker cloaks 113/118, wings 144/145, auras 133/134, skins 97/98, bodywear 133/136, emotes 93/94, badges 129/130; Store 272/277, cloak page 51/51, coins 195/195, Velo+ 228/228, auras 120/124, aura page 73/73, bundles 121/127, bundle page 123/126, referrals 143/143; news 239/251, post 189/193, editor page 132/135; friends 161/161; first run 333/338, 319/324; profile dialog popup 117/117; minimum size home 126/127, library 99/99, servers 149/152, settings 346/352; clips 13/13 | same (Store +1 node, settings -1: clock / live memory text) |
| app, smoke.sh | 53 steps offscreen, 24 pages in a real window, no panic | same |

Not rerun (owner asked for speed): the scripted runs (`scripts/*.txt`), the sale / advent flags, the 10b / 10c / 09-crash / 10d / 23* / 41 single-step dialog compares
(a group run leaves earlier dialogs open and showed popup 1/20 and 0/10, an artifact), `flows/` (its work folder is shared with the core-flows agent, who was
running flows; my store-item / coins runs collided with theirs and are void), `flows/panic.sh`, menus / skins frames. Owner panel steps compare 438/481 (05h / 08c)
and 216/259 (08d) against 440/481 and 218/259 recorded earlier: two nodes each, not investigated.

**Defects found in this pass (Rust, fixed):** the project page of a mod / datapack set no text colour (Java: the theme's text colour on stats, description,
chips, headings, body, version rows) and the version picker's heading and sub-heading too; `%.1f` / `%.2f` Java formats were written `{:.1}` (Rust rounds half to
even: 1,250 downloads showed 1.2K, Java 1.3K; prices such as 9.995) in counts, sizes, GB texts, the theme speed and the Store / coins / sale prices (`java_fixed`
now); the icon cache of `RemoteIconLoader`; the 8-card skeleton while schematics / modpacks load and `Skeleton.detail` for a project page; the pet sheet cache is
least recently used; "Open folder" reports a failed start. Left alone in other agents' files: `velo-app/src/launch.rs` has the same `{:.1}` for the download size
and speed.

## Box compare round 2 (2026-12-01 evening, `gate/app`)

Page-box numbers now (Rust vs Java 1.6.2.2, 1536x940, `gate/app/run.sh`; totals count nodes with the 4 x 4 warm-up holder and the empty dialog dimmer left out, see compare.py):

| Page | Before | Now | Left, and why |
|---|---|---|---|
| Every page: top bar, side nav, backdrop, frame | 9/12 backdrop, 5/6 frame | all equal | empty `ImageView`s report their fit size (backdrop layers); warm-up holder is a 2 x 2 box |
| Home / library / profile / servers / account / themes / switch / news post / coins / Velo+ / referrals / aura page / Store item / Store | 262/272, 93/99, 98/152 (stale), ... | all equal (Store 5 more only by wing-bob phase / clock) | - |
| News list | 98/106 | 106/106 | carousel arrows show while the pointer is over the carousel (the gate now puts its pointer where the virtual KWin's is: scene 768, 470) |
| Locker tabs (skins, cloaks, wings, auras, emotes, badges, wear) | 113/118 .. 144/145 | equal except 2 skull / close icon boxes | JavaFX stroker curves (1 px) |
| Owner views | 440/481, 218/259, 327/370 | 478/478, 256/256, 367/367 page boxes equal | Button minimum height of an empty text is the logical line (18.2 for Geist Medium 14): rows 39 high |
| News editor | 132/135 | 132/135 | accent picker width: JavaFX names the colours in the reference's German locale (wider); the gate's Java now runs `-Duser.language=en` |
| Settings | 346/352 | 351/352 | live free-memory text; the version text now equal (`-Dvelo.gateVersion`) |
| Bundles / bundle page | 121/127, 123/126 | equal (+ phase) | wing bob phase |
| Store auras | 120/124 | 120/124 | Java made the hover hint "Try on" while the page came in (transient hover) |
| Dialogs: crash 50/50, bug report 44/44, profile 117/117, server 20/20, confirm 10/10, update popup + update available all, first run 335/335 and steps 1-4 all, launcher tour stop 0 16/18, minimum-size pages | partly stale | equal | advent window: only icon stroke bounds + ray / confetti phase |
| New, compared (made-up content, `scripts/dialogs.txt`, `ExtraDialogs.java` / `gate_dialogs.rs`) | built, not compared | error 13/13, profile join 11/11, report 19/19, report question 22/22, system check 18/18 and 22/22 | repair dialog and server-rules dialog are 10 px narrower in Rust (545 vs 535, 593 vs 583); the Doctor dialog before Play is not in the Java dump (Java side threw in the harness), so only seen by eye |

Fixes in the engine / screens: text height of empty text, scaled labels' text box in the dump, stroke bounds of round caps, strikethrough in server MOTDs, image-less `ImageView` size. Gate tools: `compare.py` (phase / clock allowance, warm-up holder, dialog dimmer), `ref.sh` (English locale, JVM args), `single.sh` (one step group per run), `DumpLauncher` (pointer note, no duplicate dialog), `Probe.java` (measure hand-built JavaFX nodes inside the launcher's scene).

Not done / skipped as minor: Home stage shift while a dialog is open (Java does not shift it in that run), 10 px dialog width of repair / rules, "Try on" hover hint, skull icon 1 px, tester window pages, media, friends, party chat, RunningInstanceView, update / repair progress, Konami, 3-4 a.m. moon, birthday hat (no new Java run).

## Synced with Java 1.6.2 (2026-12-01, `git diff vulkan-1.21.11...release-1.6.2 -- launcher/`)

Every launcher-side hunk of `release-1.6.2` (commits `54fc9fd`, `d684eea`, `86dff1d`, `f2fd3ee`) checked against the Rust port:

- Already in Rust: `ClashResolver` + `Doctor.check` / `checkAfterCrash` wiring (`velo-doctor/clash_resolver.rs`, `doctor.rs`), `Diagnosis` "update:id:id:xyz" key, `FixRunner` "id:" requirement, `ModRequirements.requirementsMet` (`velo-core/modinfo.rs`), `PerformanceModsInstaller.firstThatFits` (`velo-core/mods.rs` `install_one`: preferred build + 8 older, "Skipping X - no build of it fits the installed mods"), `GameLauncher.launch` playStarting / playStarted, `LauncherApp` Play: Instant Play released only when `isCurrent` is false (`velo-system/game.rs` `prepare_play`).
- Ported now: `ProfileArchive.safeDestination` (`velo-core/instance/archive.rs`: rejects empty, leading `/`, `:`, NUL, any `..` segment; must resolve into mods / resourcepacks / shaderpacks / config; unit test `safe_destination_stays_in_the_profile`). `GameJars.isCurrent` completed (`velo-system/game_jars.rs`: also false with another `velo-client-*.jar` beside the jar or any Addons jar; test extended).
- Not in `launcher/` (nothing to port): the FancyMenu crash-at-start note (game mixin), Advent calendar rewards (owned items pay coins, Velo+ days stack), Christmas cloaks / emotes, Mixamo dances, bodywear triangle budget, wings fit: server, game and tools only.
- Skipped (core-flows agent): `InstantPlay` changes of `86dff1d` / `f2fd3ee` (fingerprint without `options.txt` plus the 3-minute settle window `OPTIONS_SETTLE_MS`, `playBusy` / `playQuietUntil` 20 s hold and `playCount` "overtaken" discard, `unsupportedReason` with the VulkanMod "window can't be hidden" case and its once-only log line). `play_starting` / `play_started` themselves exist.
- `launcher/build.gradle` version 1.6.1 -> 1.6.2: Java packaging only.

## Platforms

| Platform | Status |
|---|---|
| Linux build and run | part: `gate/app/smoke.sh` runs the whole launcher offscreen with motion on (53 steps) and in a real window inside a virtual KWin (24 pages), no panic, no error line. Release build (`--release -p velo-app`, fat LTO, 4.3 min, 45 MB binary) runs in a virtual KWin with a fake session: start, memory, idle, 22 page visits, quit with exit code 0 and no leftover process, single instance (second start ends in 19 ms with 0 and brings the first to the front), window close (gone 167 ms, code 0), SIGTERM (ends in 85 ms, code 143 as the JVM's); empty, corrupt-settings and Java-written (`gate/datalayer`) homes all start and visit every page without a panic (`gate/perf/run.sh`, `instances.sh`; numbers in Performance below). Packaging and a real desktop session not run |
| Windows build and run | part (2026-12-01, `launcher-rs/PLATFORMS.md`): `cargo check --workspace --all-targets` and `--release -p velo-app` clean for `x86_64-pc-windows-msvc` (`gate/platforms/check.sh`; links and runs only in CI / on a PC). Platform code read against the Java launcher: no console window, console-less child processes, exe icon (.res linked with lld-link in a test DLL), taskbar icon, open-URL / `GameWindow` commands, locked natives retries; data folder, Java binary, natives, rules, single-instance lock, GPU preference, process boost, SRV lookup the same as Java. Round 2, all checked on Linux: the Inno installer removes the Java launcher's files on an upgrade (`{app}\app\launcher.jar` marker, exact names, only with `#define Native` so the Java build's installer is unchanged; `gate/platforms/check_iss.py` fills the script like CI, checks every referenced file in the packaged tree, the Windows entries against the Java installer's and `launcher/build.gradle`'s tokens, 6 mutations caught); GL context chain (3.3 core, driver default, ES x hardware / any / software pixel formats) with a toast, then (no GL at all) software rendering, see the next rows (`gate/platforms/gl_fallback.sh`, forced in a virtual KWin: windowed smoke run 24 pages on the fallback context); transparent windows open opaque when the pixel format has no alpha; maximize stays above the taskbar (winit's `WM_NCCALCSIZE` clamp to `rcWork`, source pinned in `check.sh`). Not seen: a window, a real GL driver, the installer compiled (`iscc`, CI), sound, update on a PC |
| macOS build and run | part (same): clean for `aarch64-apple-darwin` and `x86_64-apple-darwin` with cpal's CoreAudio part swapped (no Apple SDK here, so macOS audio is first compiled by CI). Fixed in round 1: window resize from the edges (by hand), Cmd+Q ran no `Application.stop`, Option/Cmd text keys, bundle name / icon / identifier like the Java .app. Round 2, checked on Linux: the bundle is laid out by Apple's rules (`Contents/MacOS` = the executable only; `resources/` + `runtime/` in `Contents/Resources`; lookups `app_update::{data_dir, is_packaged, dirs_for}`), built by `package-native.sh`, signed inside out and verified with `codesign --verify --deep --strict` in CI (fails the job; Developer ID + notarisation when the secrets exist, else ad hoc); the app-zip hop now unpacks a whole `.app` and runs inside it (flat zips are refused). `gate/platforms/package.sh`: Mach-O stand-ins, `check_package.py` (13 negative cases), real updater `install_zip` pretending to be a Mac, seal check after the zip round trip (rcodesign rehearsal), 5 Rust tests with `Os::Mac`. Not seen: codesign itself, Dock / LaunchServices after a hop, GL 3.3 on CGL (fallback chain as on Windows), anything running |
| Software rendering (no OpenGL) | built (2026-12-01, `launcher-rs/PLATFORMS.md`): when no GL context opens (or `VELO_SOFTWARE=1` / `-Dvelo.software=true`) every window is drawn by Skia's CPU raster surface and shown with `softbuffer` (X11 / Wayland shm, Windows GDI, macOS CoreGraphics): `velo-ui/src/present.rs`, window loop in `app.rs`. Replaces the old "message box and exit" (the Java launcher falls back to JavaFX's software pipeline). Opaque window, HiDPI scale as on GL, an unchanged frame is not sent, a changed one only as damage rect, 60 fps cap by hand (no vsync). Checked forced on Linux in a virtual KWin: `gate/app/smoke.sh` with `SMOKE_FLAGS=-Dvelo.software=true` windowed run **OK 24 pages**; Home window surface GL vs software: mean abs difference 0.80 of 255, 4.1 % of pixels differ by more than 8, 1.1 % by more than 32 (the 3D player at another animation moment, text / outline edge anti-aliasing, the Play glow). Found on the way: on Wayland `pre_present_notify` + a skipped (unchanged) frame stalls every later redraw (no commit, no frame callback) - not called for software windows. Not seen: GDI / CoreGraphics running, a real GPU-less machine; the CPU path is ~10 fps on animated Home (122 vs 23 frames in 2 s of 1536x940), blur / glass pages cost ~150 ms per frame |

## Performance (2026-12-01, `gate/perf`, Linux)

Release build vs the Java launcher 1.6.2.2 (same fixture home with a fake session, no network, nested KWin with the
real GPU (NVIDIA, GL 3.3), XWayland, 1920x1080, scale 1). The PC was busy with other builds (load 4-7) during the runs, so times
carry some noise (+-20 ms on start). `gate/perf/run.sh rust|java`, `analyze.py`, `instances.sh`; raw logs in `~/.cache/velo-rs-gate/perf/`.

| | Target | Rust | Java |
|---|---|---|---|
| Process start to `main` | - | 0-10 ms | JVM: main at about 480 ms |
| Window on screen (splash with logo) | window with content < 200 ms | **122 ms** window shown, first frame 227 ms (the cold first paint takes 90 ms); **empty home (first start): 107 ms** (was 486 ms offline, 2.7 s with the network: the default profile is now made on a thread while the splash plays) | about 1150 ms (empty home: window at 0.69 s) |
| First frame with Home | - | 553 ms (of which about 400 ms is the splash intro animation, as in Java); empty home 527 ms | 1600 ms |
| Idle RSS on Home | < 120 MB | **206 MB** after perf round 4 (212 before, same batch; PSS 165 vs 171; attribution in Perf round 4 below). Round 3: 215 MB (222 before, same batch; PSS 177 vs 184). Not met: malloc holds 71 MB at Home, but only about 9 MB of it is Rust's (sampling allocation profile); the rest is C / C++ (GL driver, Skia, fontconfig, audio): 8.6 MB before the GL context, 19.9 after it, 62 once Home is built. Plus 79 MB GPU driver mappings, 25 binary, 21 anon | 410 MB (steady; PSS 347 MB) |
| RSS after visiting all 22 pages, 40 s still | < 120 MB | **283 MB** (peak 419 MB; same run before this round: 294 MB, peak 461 MB) | 507 MB (peak 596 MB) |
| Idle CPU, Home, window untouched 30 s (animations paused by `render_gate`) | 0 % | **0.1 %** of one core after perf round 4 (0.5 % before, same batch: the audio device is let go after 30 s without a sound; 11 threads instead of 14). Round 3: 0.5 % (1.35 % before, same batch); 3 frames in 29 s (the news carousel turns every 6 s, as in Java); the rest is the audio threads and the sampler | 57-61 % (no pause seen in this session) |
| CPU, Home in use (ridgeline, 3D player, play card moving) | - | **12.8 %** and **31 frames a second** after perf round 4 (13.3 % and 35 before, same batch: the 60 fps bursts are gone). Round 3: **18 %** vs 64 % before (same batch, same load): 3D on the GPU and 37 frames a second instead of 60 (1041 vs 1653 frames in 28 s) | 57-61 % |
| CPU, Settings in use (only the ridgeline background moves, 10 fps) | - | 4 % | not measured |
| Page switch, `navigate()` to first frame on screen, 22 visits, first visit of each | 1 frame (about 17 ms) | median 15 ms; 16 of 22 under 17 ms; Store 36, Friends 52, Locker 48 (was 82), Skins 74 | build + CSS + layout before the first paint, warm: Home 38-55, Library 21-29, Store 18-28, Locker 5-24 (cold 100), Settings 83-110 ms |
| Quit | clean | window close: process gone in 167 ms, code 0; no leftover process | - |

Perf round two (2026-12-01 afternoon, one measurement batch, `PERF_SCRATCH`/`BIN` in `run.sh`, `MEM=1` and slow-job lines in `analyze.py`):
* First start on an empty home: `ensure_default_profile` (jar copy, Addons check over the network) ran before the window opened (2.7 s with
  the network). Now on a thread; Home waits for it after the splash intro (`start_when_profile_ready`). Window 486 -> 107 ms offline.
* Wake-ups: `Animator::wake_interval` sleeps until the next key frame action or the end of a pause (at most 60 s; was capped at 200 ms, so a
  3-hour timeline woke the loop 5 times a second); the clock of a pulse is no longer cut to 250 ms after a planned sleep and `play()` no
  longer zeroes the time of the animations that already run; animation timers that do nothing while the render gate is closed
  (`while_shown`, particles, name previews) are not counted then; the gate's 1 s clock check pauses once nothing can expire; the idle-mode
  check is armed for its real deadline (6 s) instead of ticking every second.
* Memory: `mallopt(M_ARENA_MAX, 2)`, 3D sample buffers (32 bytes a pixel) freed after 3 s without a frame, Skia cache limit 96 -> 64 MB and
  `purge_unlocked_resources` on the quiet trim and idle mode, picture cache in `res.rs` bounded to 24 MB as well as 160 pictures, wing model /
  living / arms caches bounded to 2-4 entries and dropped on trim, bodywear mesh cache bounded.
* 3D raster: the per-pixel scan of a triangle's box is now one run per row computed with exact integer division, `floor` without a library
  call, wrap without a division when inside the texture; 6 threads instead of 10; pixels unchanged (82 files of `gate/ui/scene3d.sh` bit-identical to
  before, worst 0.004 % over 24 as before). A quiet scene (idle player, cloak, wings) is drawn at most every 28 ms, its timers pace at 33 ms.
  `VELO_3D_THREADS` caps threads.
* Tools: `slow_task` / `slow_timer` / `slow_anim_action` lines (job closure names) and `prepare3d` in the perf log, `mem` lines
  (resident MB by kind of mapping + malloc), `-Dvelo.perfPages=a,b` to visit only some pages, `velo-ui/examples/figure_time.rs`.

What changed in round one (all in the working tree):
* `Ui::edit_geometry` set a shape's outline unconditionally, so Home's glass card (`FlowCard`, which sets its own outline in
  `layout_children`) laid itself out again on every pulse: the whole window repainted at 60 fps forever, even with
  `RenderGate` off. Now like a JavaFX property: no change, no request. Idle frames on Home after 30 s: 60/s -> 0.
* The loop slept at most 16 ms whenever any animation ran, and a once-a-second timeline always runs: 60 wake-ups a second
  for nothing. `Animator::wake_interval`: 16 ms only while something moves a value; otherwise until the next key frame
  action (at most 200 ms), and 200 ms for animation timers while the window is gated.
* 3D rasteriser: bands no triangle touches are no longer cleared, drawn or resolved (the resolve now runs in the band
  workers): raster wall time 4.9 -> 2.1 ms per frame, pixels unchanged (`gate/ui/scene3d.sh`: worst 0.004 %, as before).
* The idle Home player is drawn at 30 fps while nothing touches it (waves, emotes and drags stay at 60).

Not met, and why (after round two):
* Memory < 120 MB: not met (226 MB on Home, 283 MB after the tour). Resident split on Home: GPU driver mappings 84, malloc'd 72-80 (unexplained
  without an allocation profile), binary 25, other libs 16, anon 31. Pages add about 40 MB of heap; the Locker / Skins pages map up to 160 MB
  of files (the cloak GIFs, returned when the page is left). Next: an allocation-site profile of the first 72 MB (a counting global allocator
  with `VELO_PERF`), cloak GIFs decoded frame by frame instead of whole, the 4 MB backdrop layers dropped after upload.
* Idle CPU 0 %: the UI thread is now at 0.2 % (was waking 5 times a second); the 2 % left in the measurement is the audio threads and the sampler. A run
  without the audio device would show the real floor.
* Home in use: the window still repaints at 60 fps. The 30 fps pacing in `about_to_wait` (`next_pulse`) is in the source, but the last run showed
  60 frames a second anyway, so something else keeps asking (not found: `home-player-shadow` is still requested 120 times a second). The
  rasteriser is flat (edge scan 30 %, shading 25 %, texture 20 %, resolve 15 %); the next lever is not drawing hidden voxel faces, which needs
  its own pixel gate.
* Page switch 1 frame: Locker (build 43 ms) and Skins (33 ms) still build their 3D viewers on the UI thread (`figure()` is 5 ms, `prepare` 2 ms,
  so the build is mostly something else on those pages: the build needs its own timing marks), Store 27 ms. The Locker name previews
  (`name_preview::create`, one blurred layer per letter on the CPU) take about 30 ms a tick while visible: with the in-view check and 30 fps
  Locker went from 17 slow ticks in its first 600 ms to 1 (present 82 -> 48 ms), but on Skins the previews in view still cost 30 ms a tick and keep
  drawing while the page fades out, which is what holds Friends (52 ms) back. Next: draw the previews once and only redraw on hover, or
  render the glow with one blur per word instead of one per letter.

## Perf round 3 (2026-12-01 late, `gate/perf`, `gate/perf/lag`, scratch `~/.cache/velo-rs-gate/perf3/`)

Both builds were measured in the same batch, back to back (thin-LTO perf builds; before = the commit 73346f9 tree). The machine carried other agents' work during the runs.

| | Before | After |
|---|---|---|
| Home in use: frames in 28 s / CPU | 1653 (60 fps) / 64 % | 1041 (about 37 fps) / 18 % |
| Home, 3D per frame | 3.8 ms raster on 6 threads (+ 1.2 ms prepare on the UI thread) | 0.4 ms of GL calls on the UI thread (+ 1.1 ms prepare); no raster threads |
| Home untouched (gate closed) | 1.35 % | 0.5 % |
| RSS on Home | 222 MB | 215 MB |
| Locker, UI thread ms/s, tabs and hover | 190-340, plus 80-160 ms/s on the 3D thread | 140-280, 3D thread 0 |
| Store item page (3D wings), CPU ms/s | 810 (644 on the 3D thread) | 225 |
| Store Cloaks tab, first click | click's own work 99 ms, worst pulse 220 ms, then the 3D card pictures on the UI thread (4-14 ms each, pulses of 63 and 23 ms) | click's own work 202 ms, worst pulse 245 ms (**not better**; measured before the `card_sha` and first-frame fixes below, which are unmeasured); no card pictures on the UI thread |

What changed:
* **3D on the GPU** (`velo-ui/src/scene3d/gpu.rs`): `Scene3D::prepare` is unchanged (transform, clip, cull, per-corner tangent-space vectors). The triangles go into one vertex buffer (17 floats a vertex,
  `gl_Position = (ndc * z, 2 zs (z - near) - z, z)`: the CPU's perspective-correct weights and its exact depth formula). The fragment shader is `raster::shade_pixel`
  line for line. Draw order and blending are the CPU's. The target is a 4x multisampled FBO. Textures carry the CPU path's own mip chain, so they are trilinear and repeat. The result is resolved by a blit into a Skia
  texture (a Skia render-target surface per viewer). Raw GL goes through a small hand-written loader (`get_proc_address`, no new crate). Jobs are queued in the pulse and drawn
  in `draw_gl` right before Skia records the frame, then `reset(None)`. Fallbacks: software windows, headless runs, GL < 3.0 / ES < 3.0, a shader or FBO failure, `VELO_3D_CPU=1`.
  Window snapshots (`save_png`) read the texture back. **Pictures:** `gate/ui/scene3d.sh` now also draws the corpus through the GPU path on a windowless EGL device context:
  GPU vs Java worst 0.004 % of pixels over 24/255 (the CPU path's own figure), GPU vs CPU worst 0.002 %. That is the tolerance of record. Real-window pictures of
  every viewer kind (Home, Locker tabs, Store item page) look as before (`lag/runs/perf3-shots-after`).
* **Home at 60 fps:** a changed 3D scene was drawn from a queued task. The pulse after the 30 fps timer's pulse ran that task, moved the animations
  (the player's shadow bob) a second time and drew a second frame. On the CPU path the finished picture's wake-up did the same. Now scenes are drawn at the end of the
  pulse that changed them (`view::render_dirty`, after layout). Work that arrives from other threads less than 40 ms before a paced pulse is done between pulses without an
  animation step (`Ui::run_between_pulses`; GL windows only, otherwise a full pulse as before).
* **Store / Locker cloak cards** (`cosmetic_ui::card_picture`): the disk thumbnail is read, and the first frame is rendered in 3D, on the `velo-art` thread instead of the UI thread.
  An animated card keeps no frames: they are decoded on the first hover (before, every freshly rendered card kept all its GIF frames in its timer). A Store card's still
  decodes only the GIF's first frame (`gif_frames::decode_cape_first`; before, 46 threads decoded every frame of every card to use frame 0). `card_sha` no longer
  copies the whole server catalog for each card. The last two came after the measuring run.
* **Memory:** Skia's CPU-side cache is capped at 16 MB (32 by default) and emptied with the font cache on the quiet trim (no measurable effect: both read 0 MB at Home), and the GPU 3D buffers are freed after 3 s without a frame.
  The allocation profile (`--features alloc-prof`, Rust allocations of the UI thread) says the Rust side holds only about 9 MB at Home (1 MB skin textures, CSS, audio buffers),
  so the 72 MB of malloc are C / C++. The `malloc` lines in the perf log show 8.6 MB before the GL context, 19.9 after it and 62 when Home is built.

Not done / left:
* RSS < 120 MB: not reachable from Rust code alone. The next step needs an LD_PRELOAD malloc tracer (or heaptrack) to split the C side between the NVIDIA driver (shader programs), Skia
  and fontconfig.
* The Store Cloaks tab click itself builds 46 tiles for 100-200 ms (each with a shimmer and the tile's text). Not measured after the `card_sha` / first-frame fixes. The next lever is building only
  the tiles in view. (Done in perf round 4: 13.9 ms.)
* Home still draws at about 37 rather than 30 frames a second: the frame times are mostly 32 ms, with bursts of 3-6 quick frames about every 0.45 s. (Found and fixed in perf round 4.)
* The alloc profiler hung the UI thread once in a lag tour (stack capture vs the loader lock on two threads). It now records the UI thread only. It is for perf builds only.

## Perf round 4 (2026-12-01 night, `gate/perf`, `gate/perf/lag`, `gate/perf/mtrace`, scratch `~/.cache/velo-rs-gate/perf4/`)

One batch, before (the committed tree, 7098155) and after back to back, thin-LTO perf builds, load 5-7 from other agents.

| | Before | After |
|---|---|---|
| Store Cloaks tab, first click: click's own work / worst pulse / click to first frame | 50.7 / 99.7 / 107 ms | **13.9 / 23.5 / 26 ms** |
| Store, every first click (open, 9 tabs, item pages): worst click work / worst pulse | 50.7 / 99.7 ms | **21.6 / 44.3 ms** (opening the Store page) |
| Locker tabs, first click | 4-22 ms | the same within noise (not changed; already under 50) |
| Home in use: frames a second (5 s slices) / CPU | 34.2 / 13.3 % | **31.2** / 12.8 % |
| Home untouched: CPU / threads | 0.50 % / 14 | **0.10 %** / 11 |
| RSS / PSS on Home after 60 s | 212 / 171 MB | **206 / 165 MB** (malloc in use 71 -> 66 MB, held free 18 -> 7) |
| RSS after all pages (peak) | 253 (274) MB | 252 (252) MB |

What changed:
* **Store grids built over frames** (`kit::fill`, used by every Store tab's grid): the click's pulse builds the tiles that fit in about 10 ms (one budget for all
  grids of the page, in page order), the rest 6 ms a pulse after; a newer page's grids go first. Each tile is staggered in at its own moment
  (`ui_motion::stagger_child`, 25 ms apart, as `stagger_children`), so the grid looks the same: the window picture 300 ms after the Cloaks click is
  identical to before's (0.01 % of pixels over 32/255, all inside tiles still fading in). The headless gate builds everything at once. The library mods
  list already did this (`packs.rs`); the Locker tabs were already under 25 ms.
* **Home's bursts of 60 fps frames** (3-6 frames every ~0.45 s): Home runs two once-a-second action timelines. When one's next action was less than
  30 ms away, `wake_interval` returned that wait, the window loop lost its 30 fps beat and every pulse until the action moved the decorations again and
  drew a frame. Now, while only slow decorations move, a planned stop waits for the next beat (`Animator::wake_interval`, `SLOW_BEAT_MS`).
* **Audio**: the interface sounds' device (cpal / PipeWire threads and buffers) is let go after 30 s without a sound and opened again when the
  mouse enters or moves over the window or it gets focus; clips are decoded on their first play (was: all ~60 at start, 1.9 MB).
* **Fonts**: the bundled fonts are handed to Skia in place (`Data::new_bytes` on the binary's bytes) instead of a 1.7 MB copy.
* **Quiet trim after page changes**: `set_content` asks for the trim again (`trimWanted = true` in Java's `setContent`; the Rust port had lost it),
  so the next quiet check gives malloc's free pages back (held free 18 -> 7 MB at Home).
* Perf log: the `mem` lines now carry Skia's GPU cache (`gpu=<resources>/<MB>`: 41 resources / 54 MB at Home, 43 / 55 after all pages; limit 64).

**Where the memory is** (`gate/perf/mtrace`, an LD_PRELOAD tracer of every malloc with its call stack, at Home after 30 s; 89 MB of live malloc):

| Owner | MB | Biggest parts |
|---|---|---|
| NVIDIA GL driver (`libnvidia-glcore`) | 63 | shader compile + link of Skia's programs 38 (2 MB scratch blocks the driver keeps; Skia's `reduced_shader_variations` cut the compiles by a fifth but not the bytes, so it was taken out again), first render pass on the window 14 (one block), GLX display / context 6.7, one texture upload 4 |
| Skia | 9.2 (10.9 before) | backdrop pictures kept on the CPU 7.6 (`glass::backdrop::prepare`: base 3.9, layers 2.0, frost 1.6), glyph atlas, SkSL |
| Rust (`velo_ui` + rest) | 7.7 | CSS sheets and styles, nodes, skin textures 1.3, 3D buffers |
| audio (rodio, PipeWire, ALSA) | 0 (3.5 before) | let go after 30 s |
| fontconfig, X11, xkb, freetype | 1.2 | |

Not met, and why: **RSS < 120 MB is not reachable on this driver**: besides the 63 MB of driver heap, the resident split at Home is GPU driver mappings
77 MB (driver code and `/dev/nvidia*` maps), binary 26, other libs 14. What is ours to cut is about 8 MB: the backdrop's CPU copies (upload them as texture
images on GL windows and drop the raster; needs the snapshot paths to read textures back, so not done blind) and smaller CSS / style tables.

## Locker / Store lag (2026-12-01 evening, `gate/perf/lag`)

The owner saw the Locker (emotes worst) and the Store lag on a real screen. Measured with scripted tours (tabs, hover, scroll, item pages;
`gate/perf/lag/run.sh`, `lag.py`, `prof.py`; a sampling profiler `VELO_PROFILE` because `perf` is forbidden here), virtual KWin on the real GPU, the
real public store catalog with every complete item owned. The PC carried other agents' benches (load 8-17) during the runs, so read the numbers as
upper bounds; UI-thread work per second is the figure to compare, not wall clock.

| Page | Before (UI thread) | After |
|---|---|---|
| Locker, every tab | UI thread saturated: 11-14 frames/s, paint 17-27 ms per frame | 60 frames/s, paint 3-5 ms, UI work 3-6 ms per frame (wings 11 -> 3.2 ms, killfx 8.4 -> 3.4) |
| Locker tab switch, first visit, click's own work | wings 56 ms, auras 51, pets 89, kill fx 26, emotes 9 | wings 11, auras 6.5, pets 3.5, kill fx 8.6, emotes 14, cloaks 6, bodywear 6, skins 24; click to first painted frame 18-24 ms |
| Locker wings hover (new pair) | 145 ms freeze when the viewer was built | the files are read on a thread when the mouse enters the cell and again before the build (the debounced build waits for them) |
| Store (open, scroll, tabs) | paint 6.3 ms per frame, UI work 45 % | paint 3.2 ms, UI work 27 % (item pages 3-5 ms per frame) |

Causes found, biggest first:
* **A fontconfig manager built per text run** (`velo-canvas/font.rs`, `FontMgr::new()` for every glyph the primary face lacks): the name-style preview in
  the Locker's tab column (visible on every tab, 30 fps) and the emote figures' sprite glyphs paid 3-4 ms each time: 60 % of the UI thread. One manager and
  a per-character fallback cache per thread.
* **Filtered nodes drawn as blurred offscreen layers every frame** (slider thumbs, the nav selection, the segmented toggle, scroll-bar arrows and the
  warm-up holder): about 1 ms each, 7 ms on the Wings tab. `paint::PaintCache` keeps a picture of a filtered leaf node while it, its size and its place on
  the pixel grid stay the same (key: repaint version, computed style, matrix); zero-size filtered boxes are skipped.
* **A texture made and freed per canvas picture per frame** (emote figures, 3D viewers, name previews; `glDeleteTexture` is a stall): each canvas now has
  one GPU texture that is updated in place.
* **Twenty emote figures redrawn at 30 fps**: grid figures are stills until the mouse is over them (`emote_figure::create_still`).
* **Decoding on the UI thread while a page builds** (38 wing PNGs, pet JPEGs, 30 aura stills, 15 kill-effect stills): one `velo-art` thread
  (`widgets::art_task`), the cell is there at once, the picture arrives a few frames later; aura / kill-effect stills are cached for all threads.
* **A Locker that rebuilt itself every second** when a Store cloak's file was missing (offline, failed download): `refresh_art` swapped the 1x1
  placeholder into the library bundle, the library watcher saw a change and redrew the page, which did it again (Java has the same bug). Now the bytes must
  match the server's hash first.

Differences kept on purpose are in `gate/audit/GAPS.md` section C. Gates: `cargo check --workspace --all-targets` green; the uncached and cached render of
the `sweep` corpus differ in about 700 of 2 million pixels by at most 2/255 (`VELO_NO_PAINT_CACHE=1` switches the cache off).

Not done / left (3D on the GPU and the Cloaks pictures: done in perf round 3, above). Store Cloaks tab: one 100-300 ms pulse on the first click under load (46 GIF cards; not profiled with a
valid binary). Page builds are still on the UI thread (6-25 ms); wings model building (`Wings3D::build`) too. Idle Home and Friends were not touched.

## Flows that send, panics, packaging (2026-12-01)

**gate/flows** (`gate/flows/run.py <flow>...`, flows in `flows.py`): the same click / type script drives the Java launcher
(virtual KWin) and the Rust launcher (offscreen) against the fake internet of gate/net (loopback only, the real session
handshake runs, fake tokens, throwaway homes in `~/.cache/velo-rs-gate/app-flows`). Compared: every POST / PUT / DELETE in
order (method, path, query, body, headers except content-length), the files left under `instances/` (or `config/`), and as
information the GETs. The Rust side trusts the fake CA only in debug builds (`GATE_CA`, `velo_core::download::gate_tls`).

| Flow | Result |
|---|---|
| store-item | same: wishlist on / off, gift (3 POSTs) |
| coins | same: 9 POSTs: claim daily / quest, coin packs (checkout), owner tools (apply coins, give / remove item, give everything, look up) |
| social | same: 5 POSTs: hide me, friend request, accept, message, party create |
| news | same: poll editor (create poll) and post editor (publish), 2 POSTs |
| owner | same: 6 POSTs: cosmetic save, feature collection, bundle turn off, collection save, player look up |
| report | same: player report with category and text |
| restore | same for the 8 requests of the start (expired Minecraft token renewed from the saved refresh token: MS token, XBL, XSTS, Minecraft login, profile, challenge / join / verify, heartbeat); `account.json` equal. Only the shutdown differs: Java sends `session/end` and saves the window placement, the gate's Rust run ends without the stop path |
| mods | requests equal (search, versions, dependency, downloads, sha1 lookup) and the same jars installed; `installed-mods.json` differs because of a **Java bug** (below; timing-dependent, seen in one run, in which Java recorded only the dependency) |
| party | **same** (2026-12-01): invite pop-up from a `party_invite` event, "Join party" (POST `party/respond`), the "Use the leader's mods?" dialog, "Switch my mods" (5 leader mods: one installed from the CDN, one with no URL, one with a wrong checksum, one `../evil.jar`, one off the CDN; Minecraft version switched), the dialog texts (3 steps), then `instances/` and `cache/party-mods/` byte for byte (the 3 own jars in `party-backup/`, `party-sync.json` with `setAt` / `appliedAt`, the mod, the cached jar) |
| party-launch / party-go | **same**: `party_launch` event, the 8 s "Launch together" dialog (texts), "Not this time" starts nothing; "Launch now" starts the profile on the leader's server (jar installed into `mods/` byte for byte, the same error card in both, with a known text difference below) |
| party-stop | **same**: after the switch the leader stops sharing (a `party` event without `sync`): own mods, Minecraft version and the state file come back by themselves (1 file left: the cached download) |
| party-restore | **same**: a profile left synced (`party-sync.json` + `party-backup/`) while the party is gone gets its own mods back at start |
| party-leader | **same**: "Everyone uses my mods" builds the sync (a sha1 lookup per jar on Modrinth; the `sync` payload with the 3 jars equal byte for byte), then Play sends `party/launch` and starts the profile (jar equal) |
| store-buy / store-welcome | **same**, without the demo answers (`-Dvelo.flowRealStore`): a wing from its item page: `POST store/buy` `{itemId}`, and with the welcome gift in the wallet `POST store/welcome-gift` |
| referral | **same**: coins page, "Invite friends", `POST referral/redeem` `{"code":"K7Q2MX"}` and the reload |
| advent | **same**: Home's "Advent calendar" button, `GET advent`, today's door (`POST advent/open`), the present, "Awesome!" (the door and present are pressed through the tour hooks `AdventCalendar.tourOpenToday` / `tourClickGift`, not a mouse click) |
| news-vote | **same**: `-Dvelo.tourRealNews`; a single-choice poll (click = `POST news/vote` `{pollId, options:[0]}`) and a multi-choice poll (two picks, "Vote": 2 POSTs) |
| datapack | **same**: world picker (seeded `level.dat`), Modrinth search, "Add": the zip in `saves/<world>/datapacks/` and the registry record byte for byte (2 files), 1 POST (sha1 lookup) |
| schematic | **same**: "Add Litematica" with its dependency (MaLiLib) through the version picker, "Browse online" (PhantomMarket search GET): both jars equal; `installed-mods.json` left out of the compare because of the **Java race** (below), Rust's own file is checked to hold both records |
| modpack | **same**: a real `.mrpack` (one CDN mod, a server-only file, `../escape.txt`, a file without a download, `overrides/` and `client-overrides/` for the same config, `overrides/../../` zip entry): 5 files byte for byte (`cache/mrpacks/*.mrpack`, `applied-modpack.json`, `config/pack.txt` = the client-overrides copy, the mod, the shaderpack), nothing outside the profile |

How the new flows work (`gate/flows`): the fake server (gate/net/fake.py) got rule conditions `seen` / `unseen` (a regex that must / must not
have come before) and reply field `hold_until` (a long poll answered when a request has come), so party events arrive when the script has
got there, not by timer (Rust's script clock runs ~8x faster than wall time, Java's tour step closes dialogs for its first ~12 s); `FlowDump`
writes the box dump of every step and `run.py` compares the texts of dialogs and popups per step (`texts=[...]`; buttons left out, Java's dump skips a
control's own parts). `-Dvelo.flowRealStore` (Java: `StoreApi.DEMO` flipped off with Unsafe before the launcher starts; Rust: `Props.flow_real_store`, `store.rs` `demo_mode`)
runs the store without the tour's canned answers; the first-run chooser is skipped by the tour flag, which stays on. Rust's tour shortcuts for modpack /
schematic / datapack-detail lookups are switched off in flows (`gate_flow::network`, `-Dvelo.flows`), since Java has none. Game jars come from the reference jar
(`~/.cache/velo-rs-gate/core/flow-resources`, not the velo-vk build's, which carry the own-Vulkan marker).

Not driven: Tebex checkout (opens a browser), buying bundles, skin / cloak upload, tester window sends, bug report with files, report questions replies, share
codes, party chat / friend chat typed into the real chat boxes (the message POST of friend chat is covered), profile code dialogs, the party invite found in `party/state` at
connect (Java's own tour step closes dialogs for its first 12 s; only the event path is driven), file pickers (schematic / datapack "from file", native dialogs). The API calls behind them
are already equal in gate/net (store 83 lines / 79 requests, news, tester, social, misc, share, services).

Known text difference (left): a DNS failure while starting a game: Java's `ConnectException` has no message, so its card says "the connection to the download server was lost"; Rust's error carries the host and says "the connection to piston-meta.mojang.com was lost" (the gate normalises it).

**Reference build**: the flows (and gate/net `clientimport`) ran against Java launcher **1.6.2.2**, because `launcher-app/1.6.1.5` no longer exists in `~/.velo-client-dev/` (set `VELO_GATE_APP`); AGENTS.md and the older gates still name 1.6.1.5.

**Harness-only GET differences** (informational, not requests that matter): Rust's tour mode skips `report_questions::watch` (`!app.tour`, app.rs) and the library modpack search (`if tour`), so Java's `reports/questions` GET has no Rust twin (and the modpack / schematic / datapack-detail lookups are only shortcut outside `-Dvelo.flows`); the Rust run ends through `gate::run` without the stop path, so `session/end` and the window placement file are missing there (the real close path in `main.rs` calls `app::stop_social()` and `save_window_placement`). Unexplained and not chased: Java-only `cosmetics/catalog`, Rust-only `project/*/members` and `servers/profiles` in single runs.

**Defects found**
* Java and Rust (fixed in Rust, `velo-core` `installed_assets.rs`): `InstalledAssetStore.record` / `forget`
  (`InstalledAssetStore.java:100-114`) is an unguarded read-modify-write, and `installWithDependencies`
  (`InstanceDetailView.java:1976-1987`) installs the mod and its dependencies on two threads: the later save drops the
  other's entry (gate: Java recorded only Fabric API, not Sodium). Rust now takes a process-wide lock. Seen again in the
  `schematic` flow: "Add Litematica" with its MaLiLib dependency left only Litematica in Java's `installed-mods.json` (both jars were installed;
  the dependency's record was dropped, so it later shows as "not from Modrinth"); Rust records both.
* Java, `ModpackInstaller.apply` (`modpack/ModpackInstaller.java:56-64`): a file the pack lists without any `downloads` is skipped silently (counted
  in neither `done` nor an error), and `Result.filesInstalled` counts only listed files, not the overrides. Rust does the same (kept: 1:1), noted only.
* Gate harness (not a launcher bug): the `system` gate's reference folder `~/.cache/velo-rs-gate/system/ref/gamejars` is unpacked once and never
  refreshed, so after a new reference app it holds the older bundled jars (its `1.21.11.jar` sha1 `0819c18…` is not 1.6.2.2's `152da87…`).
* Rust only, fixed: the Owner tools sent `itemId: ""` / `target: ""` for an empty box where Java sends `null`
  (`admin_item_or_null`); "Feature" sent `collection: null` for "Newest" where Java sends `""`; the file-record
  step collapsed duplicate checksums differently from Java's LinkedHashMap (three identical jars sent three identical hashes).
* Rust writes `cache/verified-files.tsv` after a client import / modpack / profile share (Java only after a game
  launch, `GameLauncher.java:402`). Harmless speed-up, left as is, ignored by the gates.

**UI-thread panic** (`velo-ui/src/app.rs` `Guarded`): every call the window loop makes into the UI is wrapped in
`catch_unwind`; a panic ends that call only, is logged, and (through `launcher_errors::install`) offers the "Something went
wrong" card; more than 100 in 5 s gives up. `gate/flows/panic.sh` (real window in a virtual KWin, `-Dvelo.forcePanic=4000`):
the panic was caught, then all 24 pages of the smoke run still came up. Start-up panics still go to the report form.

**Core gaps checked** (gate/net `clientimport`: Java `ClientImport.identify` + `importInto` vs Rust, fake Modrinth): same
3 lookups (`version_files`, `version_files/update`, `projects`), same download, same file in the profile, same lines
(hash order and which jar is "n-th" follow each side's own HashMap order and are normalised). Search / versions / install of
mods in the UI: see the `mods` flow; modpack, datapack and schematic (Litematica) installs: see the flows above. Add-on server sync: the
endpoints are equal in gate/net (store, services); the file sync into profiles: gate/system `addons-*` / `jars-refresh`, same (below). Discord: the Java **launcher**
has no Discord presence (only the mod, `DiscordPresenceModule`), so there is nothing to port. Party controller: see the party flows above. Logs / crash check: gate/system, same (below). Instant Play with a real
game and file pickers (native / portal dialogs) cannot run in a headless gate: not verified. Updater: system gate (90 scenarios) plus the app-zip / hop / prepare / tester scenarios below.

**Core verification (2026-12-01, gate/system, Java 1.6.2.2 vs Rust, both inside `unshare -rn`, throwaway home, no network)**

| Area | Scenarios | Result | What it covers |
|---|---|---|---|
| Instant Play (`ip-*`) | 26 | all same | a stand-in "game" (`sleep`) is parked (Java: reflection into `InstantPlay.parked`; Rust: `gate_park`); every step prints parked / alive / signal file / the `[instant-play]` log lines. Covered: options.txt written by the game inside the 3 minute settle window (no restart, new baseline), after it (restart), 2:50 and 3:05 edges; mod added; two quiet checks needed (one resets); other profile played last; other account; VulkanMod jar appears; 1.21.11 launcher-managed Vulkan vs OpenGL; supported matrix (26.2, 1.21.11, 26.1, 1.8.9, 26.3 + VulkanMod jars); park blockers (unsupported 26.3 once, AI Access, VulkanMod); adopt (same, quick play, other account, other profile, options early / late, mod changed, nothing waiting); release own / other profile; shutdown; setting off |
| Logs and crash check (`crash-*` 17, `log-*` 4) | 21 | all same | `NativeCrashCheck.scan` / `offer` with hs_err fixtures in home, working folder, temp and logs (newest of three, 14 day age edge, not ours, name must be digits, marker inside / past the first 200 000 chars, other ours-markers, graphics lib list order, safe-graphics flag from another version deleted / same version kept, reported list grows, already reported, offer without scan); `LauncherLog` rotation (`launcher.log` to `.1`), banner, info / warn lines, install twice, log before install. The report dialog itself cannot open headless: its content (`hs_err` cut at 60 000, `previousLog` last 300 lines) is covered by `velo-system/tests/system.rs` |
| App update (`appzip-*` 11, `apphop-*` 14) | 25 | all same | `AppUpdate.installZip` vs `app_update::install_zip` with the same abstract zip (jar launcher vs native launcher layout): ok, re-install over an old copy, failed / booting markers cleared, no manifest, wrong Java, wrong platform, listed file missing, main file missing, unsafe entries (`..`, absolute, backslash) skipped, other versions kept; the hop decision (Java really hops into a stand-in `LauncherApp` through its class loader, Rust decides): newer, pointer missing / padded, same or older version removes unpacked folders, failed marker, main file missing, booting retry once, second try old (fallback marker) / recent, garbled counter, not packaged, update flag off, already hopped |
| Installer-free update from a fake server (`prepare-*`) | 12 | all same | `UpdateService.prepareLauncher` vs `prepare_launcher`: zip from the mirror, hash mismatch (resume attempts, `.part` left, installer fallback), both hosts down, wrong Java (unpacked folder removed, installer fallback), main file missing, no zip in the release, no zip and no installer, already staged, staged but failed, not packaged, update flag off, no `dpkg` |
| Tester updates (`tester-*`) | 13 | all same | `TesterUpdate.check` vs `tester_update::check`: newer build downloaded + unpacked, same / older version, no builds, 404 = not-tester, server error text / without a body, build without this platform's zip, download 404, zip for another Java, already unpacked, the last matching file wins |
| Add-on file sync into profiles | 14 | all same | `addons-*` (13) and `jars-refresh`; `fingerprint`, `firststart*` (4) rerun too |

Rust deviations fixed: Instant Play lacked the two `release-1.6.2` commits (`86dff1d`: options.txt out of the fingerprint with a 3 minute re-baseline, VulkanMod profiles not parked and said once; `f2fd3ee`: Play ends the waiting game only when `GameJars.isCurrent` is false, was already ported); `NativeCrashCheck`'s graphics list had three Windows driver names Java does not have (`nvoglv64`, `atio6axx`, `igxelp`), removed for 1:1 (see the Java gap below). Gate fixes: the system gate compiled the old source-tree `InstantPlay` over the reference jar (now the jar's own), `SystemGate` printed its result through the log tee, per-side zip layouts and file-name normalisation.

Java findings: `LauncherLog.java` `TeePrintStream.println(String)` (about line 99): in JDK 25 `PrintStream.println(String)` of a subclass calls the overridden `print(String)`, so the console receives every timestamped line a second time and without a line break (`[hh:mm:ss.SSS] text` glued to the next line). `NativeCrashCheck.java:82` `GRAPHICS_LIBS` lists only Linux library names, so a Windows graphics crash (`nvoglv64.dll`, `igxelp64.dll`) never turns the safe graphics mode on. `LauncherLog.install` swallows raw `System.out.print` into the log in Java; Rust has no such tee (its own lines all go through `log::*`), so stray `println!`s are not logged.

Not verified here: Instant Play with a real game (the hidden window and the show signal are the game's side); the hs_err written by a real JVM / Rust crash handler beyond `tests/system.rs`; app hop and installs on Windows and macOS; a real install replaced by the update (throwaway homes only).

**Packaging** (written, not run in CI, not pushed): `launcher-rs/packaging/package-native.sh <version>` builds the
binary, `resources/` (gamejars, modconfig, pets, store, wings) and `velo-launcher-app.json` (`kind native`, `platform`,
`javaFeature`, `binary`, `files`) into `velo-client-launcher-<v>-native-<platform>.zip` (what `app_update.rs` unpacks into
`launcher-native/<v>/`), plus a first-install tar.gz with a jlink runtime. Checked: a debug build of the zip is accepted by
`install_zip` (71 files, staged, current.txt set; `velo-system/examples/native_zip_check.rs`) and rejected for a wrong
platform, a wrong Java feature (manifest edited) and a missing manifest. `.github/workflows/package-launcher-native.yml`
builds on the four runners (Linux deb-less tar.gz, Windows Inno Setup around the same folder, macOS ad-hoc signed .app and dmg);
`cargo check --target` was not run: only `x86_64-unknown-linux-gnu` is installed.

**Release pipeline (2026-12-01, second pass): written, dry-run, not run in CI - see `docs/rust-launcher-switch.md`** (the switch `tools/release/launcher-engine.json`,
the Java bridge `launch/NativeHop.java`, server policy fields, tester twin workflow, `.deb` / AUR / AppImage variants, `tools/release/native-dry-run.sh`). Items (1), (2) and (5) below are done
there; (3), (4), (6) and (7) still hold.

**Release pipeline changes (first pass, kept for the record)**: (1) the release job must upload the `-native-` zips next to the Java `-app-`
zips (Rust launchers look for `velo-client-launcher-<v>-native-<platform>.zip`; Java ones keep `-app-`); (2) `packaging/aur`
and the `.deb` need a Rust variant (the workflow only makes tar.gz / exe / dmg: no `.deb`, so Debian installs would fall
back to nothing); (3) the Inno template is filled by `packaging/make_iss.py` (adds `#define Native`: the Java launcher's files are removed on an upgrade) and checked by `gate/platforms/check_iss.py`, but `iscc` itself only runs in CI; (4) Linux runner packages (alsa, fontconfig, GL, X11 / Wayland dev) are listed from
the crates' needs, unproven; (5) the tester workflow (`tester-build.yml`) has no native twin yet; (6) macOS notarisation runs only with the `APPLE_*` repository secrets (otherwise ad hoc); (7) `VELO_LAUNCHER_VERSION` must equal the tag (the binary compares it with the release).
