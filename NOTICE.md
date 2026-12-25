# Third-party assets

## Audiowide font

`assets/fonts/Audiowide-Regular.ttf` (used for the in-game title screen and the launcher's home
screen wordmark) is the [Audiowide](https://fonts.google.com/specimen/Audiowide) typeface by
Astigmatic, licensed under the [SIL Open Font License 1.1](https://openfontlicense.org/).

## Inter font

`src/client/resources/assets/velo-client/font/inter_*.ttf` and
`launcher/src/main/resources/net/veloclient/launcher/fonts/Inter-*.ttf` (the UI font of the in-game
menus and the launcher) are [Inter](https://rsms.me/inter/) by Rasmus Andersson, licensed under the
[SIL Open Font License 1.1](https://openfontlicense.org/). The in-game copies are modified: their
TrueType hinting instructions were removed (outlines and metrics unchanged), because FreeType's
hinting interpreter crashed the game while preloading glyphs.

## Phosphor icons

Module icons under `src/client/resources/assets/velo-client/textures/icon/module/` and sidebar
navigation icons under `src/client/resources/assets/velo-client/textures/icon/nav/` are rasterized
from [Phosphor Icons](https://phosphoricons.com) (https://github.com/phosphor-icons/core),
Copyright (c) 2023 Phosphor Icons, used under the MIT License.

## Lucide icons

Icons under `launcher/src/main/resources/net/veloclient/launcher/images/icons/` are rasterized from
[Lucide](https://lucide.dev) (https://github.com/lucide-icons/lucide), used under the ISC license:

```
ISC License

Copyright (c) for portions of Lucide are held by Cole Bemis 2013-2022 as part of Feather (MIT).
All other copyright (c) for Lucide are held by Lucide Contributors 2022.

Permission to use, copy, modify, and/or distribute this software for any
purpose with or without fee is hereby granted, provided that the above
copyright notice and this permission notice appear in all copies.

THE SOFTWARE IS PROVIDED "AS IS" AND THE AUTHOR DISCLAIMS ALL WARRANTIES WITH
REGARD TO THIS SOFTWARE INCLUDING ALL IMPLIED WARRANTIES OF MERCHANTABILITY
AND FITNESS. IN NO EVENT SHALL THE AUTHOR BE LIABLE FOR ANY SPECIAL, DIRECT,
INDIRECT, OR CONSEQUENTIAL DAMAGES OR ANY DAMAGES WHATSOEVER RESULTING FROM
LOSS OF USE, DATA OR PROFITS, WHETHER IN AN ACTION OF CONTRACT, NEGLIGENCE OR
OTHER TORTIOUS ACTION, ARISING OUT OF OR IN CONNECTION WITH THE USE OR
PERFORMANCE OF THIS SOFTWARE.
```

## Sora and JetBrains Mono fonts

`launcher/src/main/resources/net/veloclient/launcher/fonts/Sora-*.ttf` (launcher display headings, and the
in-game copies `src/client/resources/assets/velo-client/font/sora_*.ttf`) are
[Sora](https://fonts.google.com/specimen/Sora) by Jonathan Barnbrook and Julián Moncada, and
`launcher/src/main/resources/net/veloclient/launcher/fonts/JetBrainsMono-*.ttf` and the in-game
`src/client/resources/assets/velo-client/font/jetbrains_mono_medium.ttf` (versions, numbers, keys)
are [JetBrains Mono](https://www.jetbrains.com/lp/mono/) by JetBrains. Both are licensed under the
[SIL Open Font License 1.1](https://openfontlicense.org/); the license texts sit next to the fonts
(`OFL-Sora.txt`, `OFL-JetBrainsMono.txt`). The bundled files are the Latin static subsets.

## Onest font

`src/client/resources/assets/velo-client/font/onest_*.ttf` (the menu font) is
[Onest](https://fonts.google.com/specimen/Onest), licensed under the
[SIL Open Font License 1.1](https://openfontlicense.org/).

## HUD fonts: Space Grotesk, Poppins, IBM Plex Sans

The HUD Style font choices `src/client/resources/assets/velo-client/font/space_grotesk_bold.ttf`
([Space Grotesk](https://github.com/floriankarsten/space-grotesk) by Florian Karsten),
`poppins_regular.ttf` ([Poppins](https://github.com/itfoundry/Poppins) by Indian Type Foundry) and
`ibm_plex_sans_semibold.ttf` ([IBM Plex Sans](https://github.com/IBM/plex) by IBM) are licensed under the
[SIL Open Font License 1.1](https://openfontlicense.org/); the license texts sit next to the fonts
(`OFL-SpaceGrotesk.txt`, `OFL-Poppins.txt`, `OFL-IBMPlexSans.txt`).

## Unihan (pinyin table)

`src/client/resources/assets/velo-client/lyrics/pinyin.bin` (Mandarin readings for the Lyrics module's
Latin letters, built by `tools/lyrics/make_pinyin.py`) is derived from the kMandarin field of the
[Unicode Han Database (Unihan)](https://www.unicode.org/charts/unihan.html), Copyright (c) 1991-2026
Unicode, Inc., used under the [Unicode License v3](https://www.unicode.org/license.txt).

## Concentus (Opus codec, party voice)

`libs/concentus-1.0.2.jar` (`io.github.jaredmdobson:concentus`, bundled into the mod jar and the Velo server) is
[Concentus](https://github.com/lostromb/concentus), a pure-Java port of the Opus audio codec by Logan Stromberg,
Copyright (c) 2016 Logan Stromberg, the Xiph.Org Foundation, Skype Limited, Octasic, Jean-Marc Valin, Timothy B.
Terriberry, CSIRO, Gregory Maxwell, Mark Borgerding and Erik de Castro Lopo, licensed under the 3-clause BSD license.
Party voice's noise suppression and echo cancellation (`voice/dsp/`) are Velo's own code.

## DB-IP IP to Country Lite (server country statistics)

The Velo server downloads the monthly [DB-IP](https://db-ip.com) "IP to Country Lite" database to turn client
addresses into country codes for the owner panel's per-country counts. IP geolocation by DB-IP, licensed under
[Creative Commons Attribution 4.0 International](https://creativecommons.org/licenses/by/4.0/).

## Natural Earth (owner panel world map)

`panel/src/main/resources/web/world.json` (built by `tools/server/world_map.py`) is derived from the
[Natural Earth](https://www.naturalearthdata.com) 1:110m and 1:50m admin-0 country data, which is in the public domain.

## LiveSwitch

Velo's launcher can preinstall **LiveSwitch by urivo**, which turns mods on and off while the game runs. LiveSwitch is
the author's own work, all rights reserved; Velo ships it with the author's written permission (2026-12-08). It is not
part of this repository and its license does not extend to Velo's.

## modrinth-sandbox

The launcher's opt-in game sandbox uses Modrinth's `modrinth-sandbox` library, vendored in
`launcher-rs/vendor/modrinth-sandbox` under its MIT or Apache-2.0 license (license files included there).

## TwelveMonkeys ImageIO

The mod jar includes TwelveMonkeys ImageIO's WebP reader and the modules it needs (`com.twelvemonkeys.*`, version
3.12.0), Copyright (c) Harald Kuhr, BSD-3-Clause license: https://github.com/haraldk/TwelveMonkeys
