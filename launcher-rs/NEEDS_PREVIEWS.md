# Launcher work the cosmetics batch needs (for the launcher agent)

Written by the cosmetics agent, 2026-12-06. The game side is done; these are the launcher-side pieces.

## 1. WearTint.colorize changed (colour picks now tint whole items) - launcher must match the game

Game: `src/client/java/net/veloclient/velo/client/cosmetics/wear/WearTint.java` (`colorize`). Port it into
`launcher-rs/velo-core/src/shared/wear_tint.rs` (and wherever `wear3d.rs` / the DataCheck gate copies the maths, and
the website try-on if it has its own copy). Three differences from the old version:

1. The reference brightness `base` is the **median** of the masked pixels' brightness (weighted by the mask), not
   the weighted mean. Same 256-bin histogram as the game: bin = `min(255, (int)(lum * 255))`, walk the bins until the
   cumulative weight reaches half of the total, `base = max(0.006, (bin + 0.5) / 255)`.
2. The floor of `base` is 0.006 (was 0.03), so near-black items (top hat, combat boots) come out as the picked colour.
3. The highlight lift is capped: `lift = min(0.6, (ratio - 1) * 0.45)` (was capped at 1.0).

`tools/cosmetics/blockwear/tintsweep.py` is a numpy copy of the new maths and renders every recolourable item at four
colours (`python3 tools/cosmetics/blockwear/tintsweep.py --out /tmp/ts`) - use it as the reference for the launcher's
preview: the launcher picture of a tinted item must look like those rows.

The masks of nearly every bodywear item were rewritten (more materials are in the mask: hats, ears, shoes, boots, watches,
packs, masks, straps), so the launcher must re-download masks (the seed revs were bumped; nothing else to do if it
follows `rev`/`hash`).

## 2. Removed from the catalog (hidden on the server) - drop from launcher lists

- Pet `seal` (Mochi the Seal Pup): `launcher-rs/velo-core/src/data/pets.rs` line 52 still lists it. Remove the entry.
- Cloak `cape_wine_silk` (Wine Silk): hidden on the server, nothing hard-coded known in the launcher - check
  `velo-core` for the id.
- Headbands `wear_headband_lava` (Lava Cave) and `wear_headband_clouds` (Cloud Sky): replaced by
  `wear_headband_magma` (Magma Headband) and `wear_headband_drift` (Drift Headband), both HD animated.

## 3. Previews

- Hand and foot effects (`wear_fx_flamegloves`, `_frostgloves`, `_voltgloves`, `_flameboots`, `_voidboots`, `_galeboots`) have
  no mesh and no texture: their only catalog file is `preview` (`wear/fx_<id>_preview.png`, 384 x 288, transparent
  background, rendered from the launcher's own 3D player by `velo-ui/examples/limb_fx_gate` and cut by
  `tools/cosmetics/blockwear/fx_previews.py`). The Locker and the Store page draw them live on the 3D player in the picked
  colour (`skin3d::limb_fx`); the picture is only the card art.
- Headbands: the launcher and the website show `files.texture` (frame 0, the still). In game the strip
  `files.anim` plays. If the launcher wants to animate them: the strip is `frames` (40) frames of the texture's size
  stacked vertically, `frametime` ms each, sampled smoothly when `model.smooth` is true. Headbands are not tintable
  (no mask) - the art is the design.
