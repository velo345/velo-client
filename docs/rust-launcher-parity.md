# Rust launcher: parity checklist (1:1 with the Java launcher)

One row per thing the Java launcher does. A row is done only when it is built **and** checked against the Java
launcher. The tester is not switched to Rust until every row passes.

Status: `-` not started · `part` · `built` · `verified`

## Where it stands (2026-11-30)

Code: `launcher-rs/`. There is **no Rust launcher yet**: a data layer and a drawing test.

- `velo-core`: instances, launcher settings, servers, quick launch, play time. `launcher-rs/gate/data.sh
  ~/.velo-client-dev/launcher-app/<v> ~/.velo-client ~/.velo-client-dev` has Java and Rust re-write each file and
  compares the bytes: 28 of 28 the same (real files and edge cases). Rust keeps unknown fields; Java drops them.
- `velo-glass-spike` (throwaway): Skia draws the glass look from the real `sunset` backdrop with the Java frost
  method. Static mock on an RTX 3060, hidden KWin session: first frame 237 ms, 0.19 ms per frame (0.84 ms with a
  live blur per panel), 223 MB peak. A mock with no data, 3D or network: not comparable with the full launcher.

## Core (no window needed; checked offline against Java)

| Item (Java classes) | Status | How it's checked |
|---|---|---|
| Paths and data files (VeloPaths, InstancePaths, all `data/*Store`) | part: servers, quick launch, play time | every file read and written back unchanged |
| Settings (LauncherSettings, InterfacePrefs, theme/*) | part: LauncherSettings | round-trip |
| Instances (instance/*: store, icons, archive, running games, memory guard) | part: load and save | round-trip, same list |
| Version metadata and downloads (Mojang, Fabric, Ornithe, Downloader, assets, libraries, natives) | - | same URL list and hashes |
| Java runtime selection and AppCDS | - | same choice per version |
| Launch command (GameLauncher, MemoryPlanner, GraphicsApi) | - | byte-identical command per profile and version |
| Performance mods, Fabric API, Velo jar install, addons | - | same files in `mods/` |
| Instant Play | - | same start / adopt / release behaviour |
| Microsoft sign-in, tokens, skins (auth/*) | - | device-code flow, same account files |
| Doctor (doctor/*, incl. ClashResolver, learned rules) | verified (logic): 337 synthetic + 201 replayed cases identical to Java; UI dialogs not yet | saved crash reports give the same result |
| Updater, app hop, repair, tester updates | - | old install updates itself |
| Modrinth (search, install, modpacks, datapacks, schematics) | - | same files installed |
| Client import (Lunar, Modrinth, CurseForge, NoRisk) | - | same imported set |
| Server pinger, MOTD, worlds / NBT, world import | - | same parsed values |
| Server API: social, friends, party, news, store, coins, tester, referrals | - | same requests |
| Discord / single instance / logs / crash check | - | |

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
| Store, item pages, coins, sale, referrals, web code | - |
| Servers, server edit, rules | - |
| Friends, party, social | - |
| News, news post, news editor, polls, changelog, update popup / dialog | - |
| Media: clips, clip player, screenshots | - |
| Settings pages, theme editor, colour picker, customize screens | - |
| Sign-in, onboarding, client import, system check | - |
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
