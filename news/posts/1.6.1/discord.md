<!-- Discord: post as separate messages, each block between the ===== lines is under 2000 characters -->
===== (1/5)
# Velo Client 1.6.1 — new menus, more FPS, lots of fixes
Thanks to everyone who sent reports after 1.6 — almost every point below comes from one. ❤️

**🌐 A new server list**
- **Discover**: Velo's partner servers (LuckySMP first) with players and ping, joinable in one click
- **Favourites**: star any server and it's pinned on top
- **All servers**: your list as glass cards — server icons, coloured MOTDs, player counts, ping bars
- Sections fold away, double click or the play button joins, and the cards slide in when you open it
- **LAN worlds** get their own section. With **Essential** installed, Minecraft's list stays (Essential's tabs need it)
- The title screen's background carries on behind it, so leaving the title screen feels seamless

**🗺️ Singleplayer worlds** in the same look (Minecraft 1.21.10 and newer): world icons, last played, mode and version.

**🪟 Every screen around them** — add / edit server, direct connect, create world, confirmations — now uses Velo's buttons and text fields.

**🎛️ Velo or Minecraft menus — your choice**
- New players pick it in the first setup, everyone else gets asked once in the launcher
- Switch any time: R-Shift → Settings → Velo screens (all at once or each screen on its own)
===== (2/5)
**✨ More new things**
- **Menu size** slider (R-Shift → Settings → Controls): make the Velo menu up to 40% bigger if it's too small for you
- New players: R-Shift opens the **big menu** right away
- **Vulkan on 1.21.11**: flip the Vulkan / OpenGL switch on your profile — the launcher sets up VulkanMod for you and pauses the mods that can't run with it (Sodium, Iris...). Back to OpenGL brings them all back
- **We can ask you about your bug report**: if a report needs more details, a question pops up in your game or launcher and you answer right there — it goes straight to the team working on the fix
- **Velo+ Customize** has a new **Server list** tab: your own background picture, card style, see-through, corners, accent colour and how the cards come in
- A few small secrets are hidden in the launcher and on the title screen. Have fun finding them 👀
===== (3/5)
**🚀 Performance (the FPS you lost in 1.6 is back — and then some)**
- The launcher gives the game enough memory to start with again (1.6.0 started too small → Java cleaned up memory 2–3× as often → stutters). With enough **free** RAM it now even keeps a roomier heap: **half the garbage collections**. Never worse than 1.5.1.
- **Custom Skybox costs almost nothing now**: it's only drawn where you actually see sky (like a texture pack sky). Measured at 1440p: 690 → 810 FPS, sky off is 819. Works on Vulkan, OpenGL and 1.21.11. Vanilla's sky isn't drawn underneath anymore either.
- **Less RAM**: cloaks, wings and the skybox no longer keep a second copy of their pictures in memory.
- **Color Grading** is skipped completely when all sliders are at "no change"
- **Clips** on PCs without a graphics-card encoder no longer churn memory every frame
- **Full Bright** (26.x) no longer redraws the light map every frame
- *HUD Canvas* and *Terrain Culling Window* are now **off by default** (still in Performance as "experimental") — they caused HUD / crosshair blinking and chunk flashes on some drivers
- 1.21.x draws the HUD live every frame again — no more HUD flicker there
===== (4/5)
**🛠️ Fixes in game**
- **Stripes and flickering around Velo windows** (Mods, Skybox, Friends...) on big or scaled screens — gone
- **Pause menu & R-Shift**: the game behind the menu no longer shakes
- **HUD & crosshair blinking** fixed
- **Velo menus with VulkanMod** no longer flicker
- **White theme**: switches and play buttons are visible again (they were white on white)
- **Search in R-Shift** works on **26.3 on Windows** again
- No more freeze when going back to the pause menu after the Locker
- **Crashes fixed:** VulkanMod on 1.21.x didn't start · Anti Coords Leak while drawing a screen · after the first-start guide on 1.21.1 · on some third-party launchers · the "Watchdog" crash when closing the game
- **Cloaks** no longer fly over your head during emotes
- **Toggle Sprint** has an **Always** mode (now default): just hold W
- The **FOV** from the first-start guide now stays
- **GPU %** shows a calm average
- R-Shift → Settings → Velo screens: **Title / Pause on "Vanilla" now stays** (it kept switching back) and no longer resets your Velo+ Customize look
===== (5/5)
**🧩 Launcher**
- **Mods page**: mods already in your profile show **Installed** instead of "Add"
- **Removed mods stay removed** (some came back on the next start)
- **Installing mods never fails silently**: if Windows blocks the folder, Velo asks for permission and tries again (the "can't install Voice Chat" problem)
- **"A file is locked" at start** (lwjgl.dll held by antivirus) no longer stops the launch
- Your **saved accounts** can't be wiped by one bad read anymore — Velo keeps a backup
- **Doctor** recognises Essential's broken downloads and fixes them in one click
- Party invites: friends' names are readable again
- First Vulkan start on 1.21.11 shows "Setting up Vulkan (VulkanMod)..." while it downloads

**📊 Performance reports** (anonymous, first 3 sessions after an update) now include your CPU model, active Velo modules and mod list — so we can see *why* two PCs perform differently. Nothing personal.

Update: the launcher updates by itself — or grab it at https://velo-client.com
