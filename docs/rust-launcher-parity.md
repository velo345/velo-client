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
| Window chrome, native drag, placement, min size, splash + intro | - |
| Top bar, side nav, profile switcher, account menu, notifications | - |
| Home (ridgeline night, 3D player, Play card, news, recent, search, rewards strip) | - |
| Library / profiles, instance detail, mods / packs / datapacks / worlds / schematics / modpacks tabs | - |
| Instance create, edit, settings, icon, performance settings, graphics toggle | - |
| Locker: skins, cloaks, wings, bodywear, auras, emotes, kill effects, pets, name style, badges | - |
| 3D previews (skin, cloak, wings, bodywear, pets, aura, emote, kill effect) | - |
| Store, item pages, coins, sale, referrals, web code | built: Store 271/277 page boxes (time text, wing bob), Velo+ 228/228, cloak page 51/51, coins 195/195, referrals 142/143; wings/aura/kill-fx 3D animations missing (Wings3D, AuraFx, KillFxSound); sale pop-up, web code, bundles, wishlist, buying not compared | gate/app 05-store, 05b, 05k, 05d, 08b (demo data) |
| Servers, server edit, rules | - |
| Friends, party, social | built: friends list 156/161 offline, demo list 153/160 relative (all 7 = height under the offline banner); party page, chat, report dialog and party controller dialogs built, not compared | gate/app 05c, 05g; DumpFriends.java + rel.py |
| News, news post, news editor, polls, changelog, update popup / dialog | part: News list, post, editor, poll editor, bug reports built (boxes within 1 px: list 239/251, post 188/193, editor 202/280 - editable tag box missing); update popup / dialog not yet | gate/app steps 01b-01d (demo feed) |
| Media: clips, clip player, screenshots | - |
| Settings pages, theme editor, colour picker, customize screens | - |
| Sign-in, onboarding, client import, system check | part: sign-in dialog and account page built (account page 114/114 boxes; sign-in compared by eye); onboarding / import / system check: other agent | gate/app 07-account, 07b-signin |
| Crash report, Doctor dialog and panel, repair, error, confirm, bug report, report questions | - |
| Testing page and **tester window** (tester builds) | - |
| Owner views (players, reports, previews, partners), Velo+ pages | - |
| Offline banner, toasts, skeletons, scroll keeping, popovers | - |
| Advent calendar, Christmas scene | - |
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
