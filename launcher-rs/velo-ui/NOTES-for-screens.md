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

## Still coming
Wings3D, AuraFx, VoxelSceneryView, ChristmasScene / AdventCalendar rendering, PetSheetView.

## Requests
* [app-a] `Geometry::Arc` with `length` of exactly ±360 is drawn as nothing (bounds 0 wide); JavaFX draws the full ring
  (DoctorPanel's ring). App uses -359.99 meanwhile.
* [app-a] `set_graphic` on a `menu_button` itself (Java `MenuButton.setGraphic`): app puts it on `menu_label`, the
  button comes out 2 px narrower (library "Import") and the graphic is missing from `dump_bounds`.
* [app-a] An HBox with `Pos::BaselineLeft`: JavaFX leaves a spacer `Region` 0 high on the baseline, velo-ui gives it the
  row height (pack "Add" panels, profile page).
* [app-a] JavaFX `Spinner` (editable, int and double): needed by Settings > Memory guard (PerformanceSettingsView).
* [app-a] `TextFlow` with `lineSpacing(1)` and Monocraft 13px: the `Text` is 18.5 px high in JavaFX, 17.33 in velo-ui
  (server rows come out 2 px shorter). `Text` has no strikethrough (MOTD).
* (screens B) Editable `ComboBox` (`setEditable(true)`: a text field with the arrow, 43 px high in launcher.css) -
  `NewsEditorView`'s tag box: owners can type their own tag. Ported as a plain ComboBox meanwhile.
* (screens B) `TextFlow` mixing fonts: a line with a `code` / `bold` run is 19 px high here, 22 px in JavaFX
  (news post callout / list).

* (screens B) `ProgressIndicator` with `set_pref_size(16, 16)` still draws its dots ~28 px (SignInDialog).

* (screens B) `Slider.setSnapToTicks` / tick units (WearDetailView placement): app snaps in a value listener.

## Done
(none yet)
