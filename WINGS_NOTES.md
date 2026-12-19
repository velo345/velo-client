Onyx/Ivory "two lines" investigation (not reproduced):
- onyx/ivory .vmesh + png + rig checked: geometry, UV, bones (1 static bone), quad pairing all sane; WingAnimator.deform harness (26.2 classes) gives finite, correct extents for all poses.
- PosePool, texture memo, cosmetic lookup cache, GPU dynamic path reviewed: no defect found.
- Added a sanity guard in WingsFeatureRenderer.posed (non-finite / far geometry -> rest pose).
