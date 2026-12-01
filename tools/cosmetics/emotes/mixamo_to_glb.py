"""Blender script: every work/mixamo/*.fbx -> work/mixamo/<slug>.glb with bone names the retargeter knows.

    ~/.local/opt/blender/blender -b -P tools/cosmetics/emotes/mixamo_to_glb.py

Mixamo's "mixamorig:Hips" ... become Hips, Spine01 (first spine bone), neck, Head, LeftArm, LeftForeArm, LeftHand, LeftUpLeg,
LeftLeg, LeftFoot (the names import_emotes.retarget reads); the animation is renamed to the file's slug.
"""
import re
import sys
from pathlib import Path

import bpy

DIR = Path(bpy.path.abspath("//")) if bpy.data.filepath else None
HERE = Path(__file__).resolve().parent / "work/mixamo"
RENAME = {"Spine": "Spine01", "Neck": "neck"}


def slug(name):
    s = re.sub(r"\(\d+\)", "", name).strip().lower()
    return re.sub(r"[^a-z0-9]+", "_", s).strip("_")


# "-- name ..." converts only those files
ONLY = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
for fbx in sorted(f for f in HERE.glob("*.fbx") if not ONLY or f.stem in ONLY):
    bpy.ops.wm.read_factory_settings(use_empty=True)
    bpy.ops.import_scene.fbx(filepath=str(fbx), automatic_bone_orientation=False)
    arm = next(o for o in bpy.data.objects if o.type == "ARMATURE")
    for b in arm.data.bones:
        n = b.name.split(":")[-1]
        b.name = RENAME.get(n, n)
    act = arm.animation_data.action if arm.animation_data else None
    if act:
        act.name = slug(fbx.stem)
        start, end = act.frame_range
        bpy.context.scene.frame_start, bpy.context.scene.frame_end = int(start), int(end)
    out = HERE / f"{slug(fbx.stem)}.glb"
    bpy.ops.export_scene.gltf(filepath=str(out), export_format="GLB", export_animations=True, export_skins=False,
                              export_force_sampling=True, export_frame_range=False, export_anim_single_armature=True)
    print("WROTE", out.name, act.frame_range if act else None)
