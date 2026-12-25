# Requests to the UI engine (velo-ui / velo-canvas)

Screen agents: append a line under "Requests" (what you need, which Java class uses it). The engine agent reads this
file about every hour and moves answered items to "Done".

## 3D is available now (2026-11-30, engine agent)
* `velo_ui::skin3d`: `create_viewer(ui, png, slim)`, `create_viewer_with(.., Options { cape, interactive,
  initial_yaw, auto_spin, decorate })`, `create_showcase`, `create_emote_viewer(ui, png, slim, || animation)`,
  `create_idle_viewer(ui, png, slim, cape, decorate)` (Home; `IdleControl::of(ui, node)` -> `.wave()`,
  `.play_emote(a)`), `set_party_hat`, `cape_thumbnail(frame, w, h)`. `skin3d::viewer(ui, node)` gives yaw / camera /
  projection (Java's `velo.yaw` / `velo.camera` properties).
* Bodywear: call `skin3d::wear3d::set_env(env)` once at start (UI thread), else viewers show none;
  `wear3d::nudge(ui, id, offset, depth)`.
* `velo_ui::emote_figure::create(ui, &env, &emote_type, w, h)` = `EmoteFigureFx.create`.
* Do NOT hand-roll 3D. Own 3D scenes: `velo_ui::scene3d` (`Scene3D`, `scene3d::view::sub_scene`).
* Dev builds draw 3D ~10x slower than release (ask the coordinator for `[profile.dev.package.velo-ui] opt-level = 2`
  in the root Cargo.toml if that hurts).

## Wings3D is available (2026-11-30)
* `skin3d::create_wings_showcase(ui, &env, png, slim, |ui, wings| { wings.settings(Some(s)); wings.show(ui, Some(id)) })`
  = `createWingsShowcase`. `wings` (`wings3d::Wings3D`) is a cheap handle: keep it for sliders / motion buttons.
* Wings on any viewer (`DressedPlayer`): `Options { decorate: Some(Box::new(move |ui, view, model| {
  let w = Wings3D::new(ui, &env, view, model); w.settings(..); w.show(ui, Some(id)) })), .. }` for
  `create_viewer_with`, or the same closure as `create_idle_viewer(.., Some(..))`.
* `wings3d::warm(&env, id)` off the UI thread before showing (loads mesh + atlas).
* `wings3d::rigs` = the mod's `WingRigs` (`recolorable`, `effect`, ...).
* Checked: 1.86 M numbers bit-identical to Java; all 38 pairs render within 1.1 % of JavaFX's pixels.

## AuraFx, ChristmasScene, Present3D, PerspectiveTransform are available (2026-11-30)
* `velo_ui::aura_fx` = `ui/AuraFx`: `attach(ui, &env, viewer_node, || Shown { id, settings })` (around a `skin3d`
  viewer), `card(ui, &env, kind, || settings, w, h)`, `snapshot(&env, kind, settings, w, h)`, `preview_frames`,
  `kill_fx_card(.., on_start, on_leave)` + `restart_kill_fx`, `kill_fx_snapshot`, `kill_fx_frames`. Kinds / ids:
  `velo_ui::effects::aura::{kind(id), Kind}`, `effects::killfx::{kind(id), sound(kind)}` (the game's own animation code,
  translated from the Java and bit-identical: `gate/ui/effects.sh`).
* `velo_ui::christmas_scene::winter` is the builder for `RidgelineView::set_winter_scene` (pixel for pixel as Java).
* `velo_ui::present3d::Present3D::new(ui)`: the advent present's 3D scene; drive it with `set_gift_y`, `set_gift_scale`,
  `set_spin`, `set_tilt`, `set_lid` from your timelines (`Target::Double`).
* `Effect::Perspective { quad, input }` (JavaFX `PerspectiveTransform`, e.g. the advent door swing; input
  `Effect::ColorAdjust` for the dimming) and `ColorAdjust` now follow JavaFX's own formula (hue / saturation /
  brightness / contrast). Hit testing ignores the perspective (a door is clicked before it swings).
* `VoxelSceneryView` is not used anywhere in the Java launcher (only a comment mentions it): not ported.
* `PetSheetView`: already in velo-app (`store/art.rs`), nothing engine-side missing.

## Requests
* [app-b, 2026-12-01] **IMPORTANT - repeating timelines never run their actions**: `KeyFrame::new(1000.0, vec![])
  .with_action(..)` with `set_cycle_count(INDEFINITE)` never fires (`anim.rs`: at a cycle's end `t` wraps to 0 before
  `apply_timeline`, so the frame at `time == cycle` is never reached; `fired` is also only cleared by `reset`, so a
  mid-cycle action would fire once only). JavaFX fires it every cycle. Seen: web sign-in code countdown stays empty,
  sale strip's countdown stands still; the same pattern is used by ~20 places (launch bar clock, running games, Store
  banner rotation, news carousel, sign-in code timer, onboarding poll, doctor watch...).
  -> app-b, later: fixed in `anim.rs` (working tree, tests `anim::tests`); the web code countdown ticks (gate step wc1).
* [app-b, 2026-12-01] **Glass over Home hides the Play card**: with `glass::install` on the emote wheel's disc (an
  overlay in the window's layers, `screens/emote_wheel.rs`), the Play card below loses its contents in the headless
  picture (profile row and Play button gone, nodes still visible in the dump); without the install call it draws.
  Repro: `VELO_GATE_FLAGS=-Dvelo.tourSkin=<png> VELO_GATE_SCRIPT=$PWD/scripts/wheel.txt gate/app/run.sh --rust-only 01-home`.
  -> app-b, later: no longer happens (same script, Play card draws); the disc glass looks brighter than Java's.
* [world] `velo-canvas` (low priority, from `gate/world/frames.sh`, es2 reference): `fill_text` comes out about
  0.3 px bolder than a JavaFX canvas (Skia's glyph mask gamma; filling the glyph outlines would likely match), and an
  anti-aliased `fill_round_rect` on whole pixels covers its edge pixels fully where JavaFX gives them about 0.91.
* [world -> Home screen] The Home arcade is ready to host: copy `HomeArcade` from
  `velo-world/examples/home_host.rs` (key filter, Pane + canvas, timer, fullscreen move, text fade, suspend / save).
  App wiring: `Options { root: VeloPaths.root(), tour: false, social: net.world_social(), .. }`, `set_skin` on every
  skin change, `suspend()` on leaving Home / minimize, `save()` on exit, `OpenSettings` -> `show_settings`.

## Done
* [audit, 2026-12-01] Small engine additions made by the gap audit (checked: `cargo check --all-targets`, offscreen + windowed smoke):
  `Ui::on_drag_exited` and `Ui::files_hover_cancelled` - **behaviour change**: `DRAG_EXITED` now fires (to every node that
  listens, files from another program carry no pointer position) when files leave the window and **after** a drop, as JavaFX does
  (the instance "Add" drop zone's `add-drop-hover` was never removed before); `Ui::simulate_maximized(win, on)` (offscreen gate only:
  sets the maximized state and listeners); `Ui::prompt_text(node)` (`getPromptText`); `Ui::window_title(win)` (`getTitle`).
* [app-c] Crash on page changes (`UiMotion`'s play-once disposes the parts, then the whole): `anim.rs` skips
  disposed children (tests `anim::tests`).
(2026-11-30, engine agent; checked against JavaFX with `gate/ui/run.sh requests`)
* Full ring: `Geometry::Arc` with `length` ±360 draws. Drop the -359.99 workaround.
* `MenuButton`: `set_graphic`, `graphic`, `set_text`, `get_text`, `set_graphic_text_gap`, `set_content_display` go to
  its label; sizes equal JavaFX's. Drop the `menu_label` workaround (it still works).
* HBox with a `BASELINE_*` alignment no longer fills the height (spacer 0 high, as in JavaFX).
* `ui.spinner(min, max, value, step, integer)` (+ `spinner_value`, `set_spinner_value`) exists (`pickers.rs`);
  preferred width and height now match.
* `TextFlow` is a real paragraph: words wrap across `Text`s, shared baseline, `set_line_spacing` on the flow, mixed
  fonts. New: `ui.set_strikethrough(text, true)`.
* Editable `ComboBox`: `ui.set_combo_editable(c, true)`; `combo_value` is the typed text, `set_combo_value` takes any
  string, the action fires on Enter / focus loss.
* `ProgressIndicator` shrinks to its pref size (16 px) and stretches like JavaFX's; dots centred.
* Slider: `set_slider_ticks(major, minor, snap)` + `set_block_increment`. Like JavaFX, `set_slider_value` never snaps;
  drag moves freely and snaps on release, track press and keys snap. New: `adjust_slider_value`. The value listener
  workaround is only needed if the Java code snaps itself.
* [app-a] ColorPicker: "button" style class hides the arrow, max height = preferred, label shows the colour name or
  lower-case `#rrggbb` (as wide as the longest name), `-fx-color-label-visible: false` works, `-fx-arc-width/height`
  apply to Rectangles. JavaFX has no `-fx-width` on a Rectangle (the swatch rule's width is ignored there too).
  Standard colour names are English only (JavaFX localises them with the system language).
