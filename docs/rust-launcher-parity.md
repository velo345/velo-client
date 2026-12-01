# Rust launcher: parity checklist (1:1 with the Java launcher)

One row per thing the Java launcher does. A row is done only when it is built **and** checked against the Java
launcher. The tester is not switched to Rust until every row passes.

Status: `-` not started · `part` · `built` · `verified`

## Where it stands (2026-11-30, paused by the owner)

Code: `launcher-rs/`. **No usable Rust launcher yet.** All crates build (`cargo check --all-targets`).

- Done and compared with Java: game launch (`gate/launch.py`), data layer (`gate/data.sh`, `gate/datalayer.sh`), Doctor
  logic (`gate/doctor/run.py`), accounts and server APIs (`gate/net/run.py`, 19 of 20: co-op messages), updater and
  system (`gate/system/run.py`, Linux only).
- UI engine (`velo-ui`, `README.md` there): geometry gate against JavaFX in `gate/ui/run.sh`; next pixels, then 3D.
- Screens (`velo-app`): Home, library, settings started and building; not compared with Java yet. All others missing.
- Velo World / Snake / Blockfall (`velo-world`): written; Java determinism and frame comparison unfinished.

Rules for porting agents: `launcher-rs/AGENTS.md`.

## Core (no window needed; checked offline against Java)

| Item (Java classes) | Status | How it's checked |
|---|---|---|
| Paths and data files (VeloPaths, InstancePaths, all `data/*Store`) | verified: 25 files byte for byte, 21 comparison lines | every file read and written back unchanged |
| Settings (LauncherSettings, InterfacePrefs, theme/*) | verified (data and themes; window styling not yet) | round-trip |
| Instances (instance/*: store, icons, archive, running games, memory guard) | verified for store, icons data, archive; running games, memory guard built (stand-in processes) | round-trip, same list |
| Version metadata and downloads (Mojang, Fabric, Ornithe, Downloader, assets, libraries, natives) | verified: same command on all versions, fresh 1.8.9 download started | same URL list and hashes |
| Java runtime selection and AppCDS | verified (launch gate) | same choice per version |
| Launch command (GameLauncher, MemoryPlanner, GraphicsApi) | verified: 11 cases identical | byte-identical command per profile and version |
| Performance mods, Fabric API, Velo jar install, addons | verified (launch gate); add-on server sync not yet | same files in `mods/` |
| Instant Play | built, tested with stand-in processes only (not with a real game) | same start / adopt / release behaviour |
| Microsoft sign-in, tokens, skins (auth/*) | verified against a fake server (live sign-in never run); restore/refresh flow not compared | device-code flow, same account files |
| Doctor (doctor/*, incl. ClashResolver, learned rules) | verified (logic): 337 synthetic + 201 replayed cases identical to Java; UI dialogs not yet | saved crash reports give the same result |
| Updater, app hop, repair, tester updates | verified on Linux decisions (90 scenarios); real install, Windows, macOS untested; release pipeline changes needed | old install updates itself |
| Modrinth (search, install, modpacks, datapacks, schematics) | - | same files installed |
| Client import (Lunar, Modrinth, CurseForge, NoRisk) | built; Modrinth lookups not verified | same imported set |
| Server pinger, MOTD, worlds / NBT, world import | verified: pinger, MOTD, worlds / NBT / import | same parsed values |
| Server API: social, friends, party, news, store, coins, tester, referrals | verified: requests identical to Java on a fake server; party controller not compared | same requests |
| Discord / single instance / logs / crash check | part: single instance verified both ways, logs and crash check built | |

## Screens (checked by screenshot + element positions)

| Screen / dialog | Status |
|---|---|
| Window chrome, native drag, placement, min size, splash + intro | built: own frame with drag / resize / window buttons, placement saved and restored, 1240x790 minimum, splash; frame behaviour not compared with Java (needs a real window); pages at the 1240x790 minimum compared: home 126/127, library 99/99, servers 149/152, settings 347/352 (gate steps 13-minsize-*) |
| Top bar, side nav, profile switcher, account menu, notifications | - |
| Home (ridgeline night, 3D player, Play card, news, recent, search, rewards strip) | - |
| Library / profiles, instance detail, mods / packs / datapacks / worlds / schematics / modpacks tabs | built, compared offline (boxes within 1 px): library page 93/99 (menu button graphic 2 px), profile page 232/233; whole frame with tabs: resource packs 330/336, worlds 273/280, datapacks 279/284, schematics 278/282, modpacks 267/271, shaders 327/332, Doctor 316/321 (tab runs older than the banner picture fix); installs / downloads / update checks not run; gate/app steps p0-p8 (scripts/instance.txt), 02-profile |
| Instance create, edit, settings, icon, performance settings, graphics toggle | built: new / edit profile dialog 117/117 boxes, change-version panel 299/299 page boxes, profile RAM & JVM dialog matched by eye (live memory numbers differ); profile code dialogs not compared (gate steps 10-dialog-profile, scripts/version.txt, scripts/settings-dialog.txt) |
| Locker: skins, cloaks, wings, bodywear, auras, emotes, kill effects, pets, name style, badges | built: page boxes cloaks 113/118, wings 144/145, auras 133/134, skins 97/98, bodywear 133/136, emotes 93/94, badges 129/130, plus clicks on both sides (scripts/locker.txt: wings 149/150, auras 135/137, name style 349/357, kill effects 153/180); aura / kill-effect stills, 3D wings (motion chips, live sliders), aura around the 3D player and the kill-effect card come from the engine and were checked by eye; cloak upload converter pixels equal Java's `CapeArt` (test), GIF bytes differ (other encoder), upload dialog not compared; kill-effect 'Play with sound' (`KillFxSound`) not offered; skin upload / copy, loadout wear and context menus not driven | gate/app 04-cosmetics, 04b-04g, scripts/locker.txt; CapeArtGate.java, effects tests |
| 3D previews (skin, cloak, wings, bodywear, pets, aura, emote, kill effect) | - |
| Store, item pages, coins, sale, referrals, web code | built: Store 271/277 page boxes (time text, wing bob), Velo+ 228/228, cloak page 51/51, coins 195/195, referrals 142/143; wings/aura/kill-fx 3D animations missing (Wings3D, AuraFx, KillFxSound); sale pop-up, web code, bundles, wishlist, buying not compared | gate/app 05-store, 05b, 05k, 05d, 08b (demo data) |
| Servers, server edit, rules | built: servers page 98/152 boxes (a 2 px server-text line height shifts the rows below, engine), server dialog 20/20; struck-through server text missing; discover joining and server rules not compared (gate steps 06-servers, 10b-dialog-server) |
| Friends, party, social | built: friends list 156/161 offline, demo list 153/160 relative (all 7 = height under the offline banner); party page, chat, report dialog and party controller dialogs built, not compared | gate/app 05c, 05g; DumpFriends.java + rel.py |
| News, news post, news editor, polls, changelog, update popup / dialog | part: News list, post, editor, poll editor, bug reports built (boxes within 1 px: list 239/251, post 188/193, editor 202/280 - editable tag box missing); update popup compared (frame boxes 289/294 ready, 290/295 available; steps 23*), update / repair progress dialog built, not compared | gate/app steps 01b-01d (demo feed) |
| Media: clips, clip player, screenshots | built: with made-up clips and screenshots gallery 29/29 page boxes, screenshot viewer 19/19, AVI viewer with recap and trim bar 68/78 (playhead timing differs between the two drivers); FFmpeg player test (decode, seek, stop at trim end, silent clip); sound output, Clips Pro viewer UI, trimming / saving, share links, export, delete not run | gate/app 05f-clips, scripts/media.txt with VELO_GATE_MEDIA=1 |
| Settings pages, theme editor, colour picker, customize screens | built, compared offline: settings page 347/352 (only live memory numbers differ), theme editor 151/151, switch page 59/59; customize page boxes: title 156/156, pause 163/163, loading 100/100, menus 132/132, server list 110/111 after a tab click on both sides (the one box is the clicked button, still hovered in Rust); screens.json / glass.json byte for byte after the same clicks; preview text looks heavier (engine); file pickers not driven (gate steps 03-settings, 08-themes, 03c-customize-*, scripts/customize*.txt) |
| Sign-in, onboarding, client import, system check | part: sign-in dialog and account page built (account page 114/114 boxes; sign-in compared by eye); client import page 59/59; first-run guide frame 71/72, steps 333/338, 319/324, 327/332, steps 3-4 compared by eye; launcher tour first stop 18/21 frame boxes, page behind it 127/127, and by eye (step 41-launcher-tour; later stops not compared); system check built, not compared (gate steps 07-account, 07b-signin, 09-switch, 09b/09c-firstrun) |
| Crash report, Doctor dialog and panel, repair, error, confirm, bug report, report questions | built: Doctor section on the profile page, confirm dialog 10/10, crash report dialog 50/50 and bug report dialog 43/44 boxes compared (steps 09-crash, 10d-bugreport); Doctor dialog before Play, repair, error, report questions and launcher error card built, not compared (a UI-thread panic after start still ends the program; a panic during start-up is caught and handed to the report form; a forced panic was caught and the launcher stayed up, the form window itself was not seen) |
| Testing page and **tester window** (tester builds) | built: the Tester window (test plan, report form with files / drop / paste, My reports, Known issues, Logs, Results for owners) as its own window; boxes of the pages equal Java's except an invisible nav icon (plan 68/71, report 47/51, mine 31/34, known 31/34, logs 53/56 - gate/app/wincmp.py, offline with a made-up plan); the what's-new / update-ready cards and the start-up update check are built, not compared; sending reports, uploads, replies, downloads not run (they POST to the server); the in-launcher Testing page of Java is not reachable in Java either (the nav row opens the window) | gate/app steps tw-*, scripts/tester.txt |
| Owner views (players, reports, previews, partners), Velo+ pages | built: panel with Cosmetics / Bundles (list, editor) / Collections / Players / Partner servers / Reports; page boxes 05h/08c 440/481, bundles 218/259, bundle editor 327/370 (nav rows 1 px taller in Java, date picker parts); aura / kill-effect thumbnails drawn; nothing that POSTs was run (save, give coins, bans); Velo+ page 228/228 (Store) | gate/app 05h-owner, 08c-08e |
| Offline banner, toasts, skeletons, scroll keeping, popovers | - |
| Advent calendar, Christmas scene | built: calendar window over the winter ridgeline, doors (Java's shuffle order, test), swing with the perspective effect, 3D present drop / shake / burst, rays, confetti, reward panel; with the demo data window 517/542, present 523/566, reward 532/667 boxes (rest: Home's own layout, confetti timing); claiming (POST) not run; auto-open after sign-in wired | gate/app 40b-40d (JAVA_EXTRA=-Dvelo.launcherTourExtra=advent) |
| UI sounds, launcher themes | - |

## Animations, shortcuts, easter eggs

| Item | Status |
|---|---|
| Page transitions, hover / press motion (UiMotion), particle background, ridgeline bob/twinkle | - |
| Konami code: backflip + confetti | - |
| 3–4 a.m.: sleepy moon, "Go to bed… one more game?" | - |
| Velo birthday: party hat for the day | - |
| Keyboard shortcuts (inventory in phase 0) | - |

## Velo World (arcade on Home)

| Item | Status |
|---|---|
| WASD side-scroller: physics, biomes, liquids, items | - |
| Dungeons, bosses (and boss art), villages, mobs | - |
| Blockfall and Snake mini games | - |
| Co-op through the party relay, remote skins | - |
| Chip audio | - |

## Platforms

| Platform | Status |
|---|---|
| Linux build and run | - |
| Windows build (CI only from here) | untested until CI |
| macOS build (CI only from here) | untested until CI |
