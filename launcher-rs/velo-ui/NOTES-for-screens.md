# Requests to the UI engine (velo-ui / velo-canvas)

Screen agents: append a line under "Requests" (what you need, which Java class uses it). The engine agent reads this
file about every hour and moves answered items to "Done".

## Known gaps (engine agent is working on these)
* 3D (`SubScene`, `PerspectiveCamera`, `MeshView`, `PhongMaterial`, lights): being built as `velo_ui::scene3d`
  (software rasterizer, offscreen). Do NOT hand-roll 3D in velo-app. Skin/cape/wings/bodywear viewers will come as
  `velo_ui::skin3d` (mirrors PlayerSkin3DView / Wear3D / Wings3D), VoxelSceneryView as `velo_ui::voxel_scenery`.
* `PerspectiveTransform` (AdventCalendar gift): after 3D.
* `DatePicker`, `Spinner`, JavaFX `ColorPicker`: not planned unless a screen needs them (tell me).

## Requests
(none yet)

## Done
(none yet)
