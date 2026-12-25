# velo-ui: the launcher's UI engine

JavaFX's scene graph, CSS and layout rules, drawn with Skia. Screens are translated line by line: one Java call is
one method on [`Ui`]. It loads the Java launcher's own `launcher.css` and fonts unchanged.

`examples/tour.rs` is every snippet below in one compiling program (`cargo run -p velo-ui --example tour -- <dir>`
renders it to PNG without a window). `cargo doc -p velo-ui --open` lists every method.

```rust
use velo_ui::prelude::*;

velo_ui::app::run(Ui::new(), |ui| {                       // Application.start
    let root = ui.stack(&[]);                             // scene root (gets the "root" style class)
    let spec = WindowSpec { undecorated: true, width: 1100.0, height: 680.0, ..Default::default() };
    let win = ui.create_window(spec, root);               // new Stage + new Scene; the first one is the main window
})?;
```

## The model

* A node is a `NodeId` (a small `Copy` handle). Everything is `ui.something(node, ...)`.
* Handlers and listeners get `&mut Ui` back: `Fn(&mut Ui, &Event)`. A screen's fields go in an
  `Rc<RefCell<Screen>>` captured by the closures (or `ui.set_data(node, value)` / `ui.data::<T>(node)`).
  **Drop the `borrow_mut` before calling `ui` again** if that call can run a handler (`set_text`, `set_selected`,
  `select_index`, `fire`, `set_vvalue`...), exactly where Java would re-enter.
* Nodes live until `ui.dispose(node)`. Where Java rebuilds a list (`getChildren().setAll(newRows)`), use
  `ui.rebuild(parent, &rows)`: it frees the old ones. `set_children` only detaches (for nodes you add again).
  Using a disposed handle does nothing.
* Everything is single-threaded. `Platform.runLater` from a background thread: `let h = ui.handle();` then
  `h.run_later(move |ui| ...)` (`h` is `Send`; node ids are `Send`, your `Rc` state is not: keep it on the UI side,
  e.g. look it up with `ui.data`). On the UI thread: `ui.run_later(...)`.

## JavaFX → velo-ui

### Nodes
| Java | Rust |
|---|---|
| `new VBox(6, a, b)` / `HBox` | `ui.vbox(6.0, &[a, b])` / `ui.hbox(..)` |
| `new StackPane(a)`, `Pane`, `Group`, `Region` | `ui.stack(&[a])`, `ui.pane(&[..])`, `ui.group(&[..])`, `ui.region()` |
| `new FlowPane(h, v)`, `GridPane`, `BorderPane` | `ui.flow(h, v, &[..])`, `ui.grid()`, `ui.border_pane()` |
| `grid.add(n, col, row, cs, rs)`, `ColumnConstraints` | `ui.grid_add(grid, n, col, row, cs, rs)`, `ui.set_column_constraints` |
| `border.setCenter(n)` | `ui.set_center(border, Some(n))` (`set_top`, `set_left`...) |
| `Label`, `Button`, `ToggleButton`, `CheckBox`, `RadioButton`, `Hyperlink` | `ui.label(t)`, `button`, `toggle_button`, `check_box`, `radio_button`, `hyperlink` |
| `ToggleGroup` | `let g = ui.toggle_group(); ui.set_toggle_group(b, g)`; `ui.selected_toggle(g)` |
| `TextField`, `PasswordField`, `TextArea` | `ui.text_field(t)`, `password_field()`, `text_area(t)` |
| `TextFormatter` filter | `ui.set_text_filter(f, \|s\| ...)` |
| `ComboBox<T>` | `ui.combo_box(&labels)`, `select_index`, `selected_index`, `combo_value`, `set_cell_factory`; keep your `T`s by index |
| `MenuButton` + `MenuItem` | `ui.menu_button(text, vec![MenuItem::new("..").action(..)])` |
| `Slider(min, max, v)` | `ui.slider(min, max, v)`, `slider_value`, `listen(s, Prop::Value, ..)`, `is_value_changing` |
| `ProgressBar`, `ProgressIndicator` | `ui.progress_bar(p)`, `progress_indicator(p)` (negative = indeterminate), `set_progress` |
| `ScrollPane` | `ui.scroll_pane(Some(c))`, `set_fit_to_width`, `set_hbar_policy`, `set_vvalue`, `set_pannable`, `scroll_to_node` |
| `ListView` + cell factory | `ui.list_view(keys, \|ui, i, key\| node)` (only rows in view exist), `set_list_keys`, `scroll_to` |
| `TabPane`, `Tab` | `ui.tab_pane(vec![Tab::new("Mods", Some(c))])`, `select_tab`, `set_tab_content` |
| `TitledPane` | `ui.titled_pane(title, Some(c))`, `set_expanded`, `set_animated` |
| `Text`, `TextFlow` | `ui.text(t)`, `ui.text_flow(&[..])` (simple: whole `Text`s wrap, not words across them) |
| `ImageView`, `Image` | `ui.image_view(Some(img))`; `Image::from_bytes / from_path / from_argb` (decode off-thread; `Send`); `set_fit_width`, `set_preserve_ratio`, `set_smooth`, `set_viewport`; GIFs animate |
| `Rectangle(w,h)`, `Circle(r)`, `Line`, `SVGPath`, `Arc`, `Polygon` | `ui.rectangle(w,h)`, `circle(r)`, `line(..)`, `svg_path(d)`, `ui.shape(Geometry::..)`; `set_arc` (diameters), `edit_geometry` |
| `Canvas` + `GraphicsContext` | `ui.canvas(w,h)`, `ui.set_painter(c, \|skia_canvas, w, h\| ..)`, `ui.repaint(c)`; or `set_canvas_image` |
| `extends Region/Pane` with `layoutChildren`, `compute*` | `impl Custom for MyView`, `ui.custom("MyView", view, &children)`; type selectors see `"MyView"` |
| `Icons.icon(name, 22, color)` / `pathOf` | `icons::icon(ui, name, 22.0, color)` / `icons::path_of` |

Not resizable (as in Java): ImageView, shapes, Text, Canvas, Group.

### Style
| Java | Rust |
|---|---|
| `getStyleClass().add/remove/setAll` | `add_class`, `remove_class`, `toggle_class(n, c, on)`, `set_classes` |
| `setStyle("-fx-...")`, `setId` | `ui.set_style(n, "...")`, `set_id` |
| `pseudoClassStateChanged(PseudoClass.getPseudoClass("x"), on)` | `ui.set_pseudo_class(n, "x", on)` |
| `scene.getStylesheets().add(url)` | `ui.add_stylesheet(name, css)` (launcher.css is already loaded by `Ui::new`) |
| `applyCss(); layout()` | `ui.apply_css_and_layout(n)` (`apply_css`, `layout_tree`) |
| `themeStyle()` / `applyTheme()` | `theme::theme_style(&theme, tint, glass_darkness)`, `theme::apply(ui, win, page_root, ..)`; themes: `theme::{presets, velo_dark, store}` (from velo-core) |
| `-velo-accent` looked up in code | `ui.lookup_color(n, "-velo-accent")` |
| `Color.web("#F4EFEE")`, `Color.web(c, 0.5)` | `Rgba::web("#F4EFEE")`, `Rgba::web_a(c, 0.5)`, `.derive(0.1)`, `.interpolate` |
| `new Font(name, size)` / `Font.font(family, weight, size)` | `FontSpec::new("Geist", 13.0).weight(700)`, `ui.set_font` |

Priority is JavaFX's: Modena < values set from code < launcher.css < inline style.

### Properties and layout
`setX(..)` is `ui.set_x(n, ..)`: `set_min/pref/max_width|height|size` (`USE_PREF_SIZE`, `USE_COMPUTED_SIZE`, `MAX`),
`set_padding(n, 8.0)` or `(t, r, b, l)`, `set_spacing`, `set_alignment(n, Pos::CenterLeft)`, `set_hgap/vgap`,
`set_pref_wrap_length`, `set_visible`, `set_managed`, `set_shown` (both), `set_opacity`, `set_translate_x`, `set_scale`,
`set_rotate`, `set_disable`, `set_mouse_transparent`, `set_pick_on_bounds`, `set_view_order`, `set_cursor`,
`set_clip(n, Some(shape))`, `set_effect(n, Some(Effect::Shadow(..)))`, `set_blend_mode`, `set_text`, `set_graphic`,
`set_wrap_text`, `set_text_fill`, `set_content_display`, `set_graphic_text_gap`, `set_text_overrun`,
`set_text_alignment`, `set_selected`, `set_default_button`, `set_focus_traversable`.
Statics: `HBox.setHgrow(c, ALWAYS)` → `ui.set_hgrow(c, Priority::Always)`; `set_vgrow`, `set_margin(c, ..)`,
`set_child_alignment(c, Pos)` (StackPane/BorderPane), `set_halignment/valignment`.
Geometry: `width`, `height`, `layout_x`, `layout_bounds`, `bounds_in_parent`, `bounds_in_scene`, `local_to_scene`,
`scene_to_local`, `relocate`, `resize`, `resize_relocate`, `autosize`, `pref_width(n, -1.0)`.
Geometry is valid after a layout pass (the loop does one per frame; in setup code call `ui.layout()` first).

`getProperties().put(k, v)` → `put_property` / `property::<T>`; typed per-node state: `set_data` / `data::<T>`.
`lookup(".x")` / `lookupAll` → `ui.lookup(n, ".x")`, `lookup_all`.
`x.widthProperty().addListener(..)` / `bind` → `ui.listen(x, Prop::Width, |ui, x| ..)` (a binding is a listener that
sets the target, called once yourself for the initial value). `Prop`: Width, Height, LayoutBounds, Scene, Parent,
Children, Visible, Disabled, Hover, Focused, Text, Value (slider/combo/progress/tab/list/scroll bar), Selected,
Showing, Hvalue, Vvalue, Expanded, LayoutPulse (on the root: `addPostLayoutPulseListener`).

### Input
`setOnAction` → `ui.on_action(b, |ui, e| ..)`; also `on_mouse_clicked/pressed/released/entered/exited/moved/dragged`,
`on_scroll`, `on_key_pressed/released`, `on_drag_over/dropped` (files: `e.files`, `e.accept_transfer()`,
`e.set_drop_completed(true)`). `addEventHandler`/`addEventFilter` → `add_event_handler` / `add_event_filter` with
`EventType`. `e.consume()`, `e.x/y`, `scene_x/y`, `screen_x/y`, `click_count`, `button`, `mods.shortcut()`, `key`,
`still_since_press`. `button.fire()` → `ui.fire(b)`; `requestFocus` → `request_focus`; accelerators →
`ui.add_accelerator(win, KeyCode::K, mods, ..)`. Wheel deltas are pixels (40 per notch).
Clipboard: `ui.clipboard_text()`, `set_clipboard_text`, `set_clipboard_image`.

### Animation (times in ms)
| Java | Rust |
|---|---|
| `new FadeTransition(d, n)` from/to | `ui.fade(200.0, n, from_opt, to_opt)` |
| `TranslateTransition`, `ScaleTransition` | `ui.translate(ms, n, (from_x, from_y), (to_x, to_y))`, `scale_transition` |
| `RotateTransition` | `ui.rotate_transition(ms, n, from, to, by)` |
| `Timeline(new KeyFrame(t, new KeyValue(prop, v, ip)))` | `ui.timeline(vec![KeyFrame::new(t, vec![KeyValue::eased(Target::LayoutY(n), v, ip)])])`; a property of your own: `Target::Double(set, get)`, colours `Target::Color` |
| `KeyFrame` with handler | `KeyFrame::new(..).with_action(..)` |
| `Parallel/Sequential/PauseTransition` | `ui.parallel(vec![..])`, `sequential`, `pause_transition(ms)` |
| `setDelay/CycleCount/AutoReverse/Rate/Interpolator/OnFinished` | `ui.set_delay(a, ms)`, `set_cycle_count(a, INDEFINITE)`, ... |
| `play/playFromStart/stop/pause/getStatus` | `ui.play(a)`, `play_from_start`, `stop_animation`, `pause`, `animation_status` |
| `Interpolator.SPLINE`, `EASE_OUT`, custom `curve` | `Interpolator::Spline(..)`, `::EaseOut`, `::Curve(Rc::new(..))`; `UiMotion.EASE_OUT` is `EASE_OUT_VELO` |
| `AnimationTimer` | `let t = ui.animation_timer(\|ui, now_ns\| ..); ui.start_timer(t)` |
| `UiMotion.afterFirstFrame` | `ui.after_first_frame(..)` |

Animations are values you may drop: free one you will not reuse with `ui.dispose_animation(a)` (e.g. in its
`on_finished`). Nothing is drawn while nothing changes.

### Popups, dialogs, windows
| Java | Rust |
|---|---|
| `Tooltip.install` / `setTooltip` | `ui.install_tooltip(n, Tooltip::new("..").show_delay(300))` |
| `ContextMenu.show(owner, x, y)` | `ui.show_context_menu(win, &items, scene_x, scene_y)` |
| `new Popup()` + `show` | build the content, `ui.show_popup(win, node, x, y, PopupOptions{auto_hide, hide_on_escape, keep_inside, ..})`, `hide_popup`, `set_on_popup_hidden`. Like Java's popup scene it inherits nothing: add class `"root"` and copy the theme style as `Popover` does |
| `new Alert(CONFIRMATION)`, header/content, `showAndWait()` | `let mut d = Dialog::alert(AlertType::Confirmation); d.header_text = ..; ui.show_alert(win, d, \|ui, result\| ..)` — **no blocking**: the code after `showAndWait` goes into the callback |
| custom `Dialog` | `let h = ui.build_dialog(Dialog{ content: Some(node), buttons: vec![ButtonType::cancel(), ButtonType::new("Save", 'O')], ..Default::default() })`, `h.button(&t)` (`lookupButton`), `h.set_button_filter`, `h.set_on_result`, `ui.show_dialog(win, &h)`. `DialogStyling.apply` is built in (card, scrim, pop-in, drag) |
| `new Stage()` (second window) | `ui.create_window(spec, root)`, `close_window`, `window_root` |
| `stage.setIconified/Title`, `setOnCloseRequest`, `Platform.exit` | `set_iconified`, `set_title`, `set_on_close_request` (return false to veto), `ui.exit()` |
| maximized/focused/size listeners | `ui.window_listen(win, WindowProp::Maximized, ..)`, `window_maximized`, `window_size`, `screens()` |
| window manager move/resize | `ui.window_request(win, WindowRequest::DragMove / DragResize(Cursor::SeResize))` |
| `FileChooser` / `DirectoryChooser` | `ui.show_open_dialog(FileChooser::new("..").filter("Images", &["*.png"]), \|ui, path\| ..)`, `show_open_multiple_dialog`, `show_save_dialog`, `show_directory_dialog` |

## Testing without a window

```rust
std::env::set_var("VELO_UI_HEADLESS", "1");   // no system clipboard, no file dialogs
let win = ui.offscreen(root, 1100.0, 680.0);
for _ in 0..40 { ui.pulse(Some(16.0)); }       // runs queued work, animations, layout
ui.save_png(win, path)?;                       // or snapshot / snapshot_node
let bounds = ui.dump_bounds(win);              // JSON: path, type, classes, scene bounds, label text box
ui.set_fixed_clock(Some(0));                   // freeze GIFs and spinners
```
Drive input with `pointer_moved`, `pointer_button`, `key_event`, `text_typed`, `pointer_scroll`, `files_dropped`.
Geometry gate against real JavaFX: `gate/ui/` (see `gate/ui/run.sh`).

## 3D (no GPU: a software rasteriser that follows JavaFX's ES2 pipeline)
| Java | Rust |
|---|---|
| `Group`, `MeshView`, `TriangleMesh`, `Box`, `Sphere`, `PhongMaterial`, `AmbientLight`, `PointLight`, `PerspectiveCamera`, `Rotate`/`Translate`/`Scale`/`Affine` | `scene3d::{Scene3D, Mesh, Material, Texture, Transform}` |
| `SubScene` in a `StackPane` | `scene3d::view::sub_scene(ui, scene, root, camera)`; `view.update(ui, \|s\| ..)` redraws |
| `AnimationTimer` on a viewer | `scene3d::view::while_shown(ui, node, \|ui, now_ns\| ..)` |
| `ui/PlayerSkin3DView`, `ui/Wear3D` | `skin3d` |
| `ui/EmoteFigureFx` | `emote_figure` |

Also: `wings3d` (`Wings3D`), `aura_fx` (`AuraFx`, from `effects`: the mod's aura / kill-effect animations translated
from the Java by `gate/ui/j2r`), `christmas_scene`, `present3d`, `Effect::Perspective`.
Gates (all in `gate/ui/`): `scene3d.sh` (engine, 41 scenes), `skin3d.sh` (the real viewer classes), `wings3d.sh`,
`wingrigs.sh`, `effects.sh`, `aurafx.sh`, `christmas.sh`.

## Not there yet
text selection by touch, right-to-left text,
complex script shaping. Shape bounds with wide strokes on arcs can be 1 px smaller than JavaFX's.
