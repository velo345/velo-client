# Launcher redesign (approved concept, December 2026)

`concept.js` + `concept.html` + `scene.js` + `mesh.py` are the mock the design comes from (not built here);
`shots/` shows it. Where they disagree with the list below, the list wins.

- Background = the place last visited, as a real 3D scene; the camera orbits the player (the player does not turn).
- Very clean, a little glass, no glow, no coloured status dots, no odd backgrounds. No item icons as UI icons.
- Home: "You logged out here ...", place name, server icons (first = home icon = title screen), +N opens Servers,
  Play, profile chooser, mods & packs button (outline cube).
- Servers: two columns, name, address, MOTD, ping centred on the right; All / Favourites tabs; drag to rearrange.
- Profiles: tabs Mods, Resource packs, Shaders, Schematics, Worlds, Doctor; tiles or list; updates and versions.
- Profile header: title with the MC version small beside it; folder and settings buttons; no version dropdowns.
  Settings menu (General / Game / Memory & Java) uses chevron rows that open a list, never a dropdown.
- Store: category rail left, player in the middle, items right. Locker: real 3D previews.
- Mock data (prices, "Owned", versions, addresses, doctor results) is sample data: show real data or nothing.
