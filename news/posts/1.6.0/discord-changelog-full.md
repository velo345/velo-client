<!-- Discord: post each block as its own message (each under 2000 characters) -->
===== (1/5)
# Velo Client 1.6.0 — the complete changelog
Someone asked for *everything* that changed in 1.6. Here it is — every detail, grouped.

## ✨ New look: glass everywhere
- **R-Shift is a glass drawer and the HUD editor in one.** Drag, scale and click HUD elements directly, slide the drawer away, or grow it into the full menu.
- **Full menu:** category pills, module cards with **live previews**, Edit HUD, a dock with Locker, Friends, Clips, World Map, Waypoints, Fight Recap, Mods, Schematics, Redstone and more.
- R-Shift home: search that's always active (just start typing), pinned modules (foldable), categories, features as tiles.
- Profiles dropdown in the drawer header, pins, smart minimize, drag HUD modules out of the menu straight onto the screen.
- R-Shift has its **own scale**, independent of your GUI scale.
- Smooth, calm animations: the drawer morphs into the full menu and into every Velo window and back (no pop).
- Smooth + touch-drag scrolling with fling, a draggable scroll bar, no overscroll jump.
- **Esc steps back** (module → category → home), R-Shift closes from anywhere.
- New **R-Shift tour** for first-time players, new interface sounds.
- Crisp text (Geist font, pixel-exact) and a clean new icon set — 39 new module icons.
- Every module's settings live right in the menu now: wrapped text, value chips, colour presets, live numbers.
- R-Shift shows **example content** for every HUD widget while the menu is open (no empty boxes).
- **Every Velo window** (Locker, Store, Friends, Cloud Sync, Keybinds, Name Style, emote wheel...) uses the same glass design: the game stays sharp around the window, only the glass is frosted.
- **Pause menu in glass** with a strong blur only behind its panels and buttons; the game around it stays clear.
===== (2/5)
- **Theme settings:** accent colour, glass darkness, blur strength and corner roundness — live in every menu.
- **HUD Style:** a new look for Keystrokes, Mouse Buttons, Server Display and more; a glass HUD style with real blur.
- Glass notifications, glass emote wheel, glass Redstone Mode overlay, glass start guide.
- New title screen space scene; Continue shows the saved server's name and icon.
- Customize and **Cloud Sync** redesigned (glass header, restore points by day, hover actions).

## 🖥️ New launcher
- **New Home** with your 3D player, running games, friends and news.
- Glass pages, calm page transitions, loading skeletons, new interface sounds.
- New **Theme editor** in the launcher (glass).
- **Party lobby**, **emote wheel** in the launcher (hold and point).
- Launcher tour on your first Home visit.
- No window rebuild when you switch accounts; account switcher with real faces.
- New **log viewer** for running games.
- **Instant Play** (Settings, off by default): the game waits hidden at its title screen, so Play opens it at once (Minecraft 1.21.1 – 26.2).
- **Game priority boost for Windows** (Settings, on by default): faster loading and steadier frames next to other programs.
- Own dark colour picker everywhere; theme corners applied everywhere.
- Popup menus without black corners; party chat, friends and drawer polish; profile switcher, Home dock and sidebar fixes; second skin layer on the 3D player lit correctly; Monochrome theme icons readable.
- Store tabs, sale bar and calendar polish; Store poses pose the whole character.
- New **Velo-Client-Setup** installer for new players on Windows: one dark window, per-user, no admin rights.
- Updates install in place in the background (no failed updates while an antivirus scans), "Install & Restart" only restarts.
===== (3/5)
- Iris (or another OpenGL-only mod) on Vulkan: the game asks once to switch to OpenGL.
- Mod browser: a **BUILT IN** badge on mods Velo already covers, many more of them recognised.
- The Linux .deb carries the full version number.

## 🎮 Game
- **Tier Tagger:** PvPTiers and SubTiers above heads and in the tab list — item icon plus HT1…LT5 in tier colours, best tier or a chosen mode, retired/peak options.
- **Velo Turbo on Minecraft 1.21.11:** Anti Farm Lag (item farms, light deferral, flat piston lighting), packet and light pacing, text and name tag memo, vignette skip, display and entity culling, Sodium 0.8 tweaks, Chunk Animator on Sodium 0.8.
- **Velo Rewind** and the **account switcher** on 1.21.11.
- **Custom Skybox** on 1.21.10 / 1.21.11, drawn right after vanilla's sky (clouds and everything stay in front); sun and moon from the time of day.
- **Low Latency Mode** (opt-in): smaller render queue and a precise frame cap.
- **Throttle Hidden Window** (on, Windows/macOS): 15 FPS while the game is covered or on another desktop and unfocused — never while OBS, streaming or screen share runs.
- Frame Time Graph shows average and 1% low.
- **Full Bright** that really works on 26.x and 1.21.11 (true colours, no night-vision tint).
- Time lock (Time, Weather & Fog) survives the server's time updates.
- **Armor Bar:** Move Up With Extra Hearts, Hide When the Server Hides the Hearts; it steps aside when a server pack has its own.
- Fast Crystal (formerly Input Latency) re-reads input on Windows too.
- Hold-to-pick **emote wheel**; cloaks and wings follow the body during emotes.
- Two Sodium options in Performance: Terrain Culling Window and Leaf Culling Depth; faster HUD (HUD Canvas).
- Potion Timers preview shows List vs Compact; crosshair canvases saved as 15×15 with a true middle.
===== (4/5)
- HD skins: player heads use the face at the skin's real scale.
- Velo cloak hides the Minecraft cape; duplicate Store cloaks merged.
- Keybinds: the key you bind no longer types into the search box.
- Storage Memory / World Map keys unbound by default (yours stay).
- Essential's side-menu flags removed; Essential's buttons keep vanilla sizes.
- Joining a server no longer runs a second full resource reload.

## ⚡ Start-up & memory
- Faster start: block state caches built on all CPU cores, cloak library reads only what it needs (no 228 MB of GIFs decoded at every start), fewer memory clean-ups while mods load.
- The game gives back the memory loading needed while you sit in the menu.

## 🛍️ Store & coins
- **All cosmetics 30% cheaper** for good (wings now 1.5–2.5k).
- Login, streak, weekly and quest coins ×1.5; quest pool 9 → 19 (3 a day, rotating daily).
- Free coins strip with **Claim** buttons in the launcher, a gold "ready" button in game.
- **Velo+ gives 3,000 coins a month**; 1,000 Velo Coins welcome gift for everyone.
- Velo Coin icon with the real Velo logo.

## 🌐 Velo Browser
- Normal browsing keeps your data locally; a Chrome-like **incognito** toggle; Clear Browsing Data; faster page drawing.

## 🧪 Testers & reports
- Velo Client Tester launcher and in-game `/velo tester` (test plan, reports with screenshots, clips and logs).
- Anonymous performance reports for the first 3 sessions after an update (start-up, FPS, memory, hardware class) so we can see if an update made things slower.

## 🩺 Doctor & fixes
- Doctor knows the inotify-limit crash and resource packs that need a newer Minecraft.
- Minecraft 1.21.1: the Velo loading screen finishes again.
===== (5/5)
- Many visual fixes (Home dock and sidebar, profile switcher, world map buttons, pause blur, R-Shift details, sky tinted behind menus, waypoint icons outside a world, overflowing labels, Schematics panel crash, Store previews).

Download: https://velo-client.com
