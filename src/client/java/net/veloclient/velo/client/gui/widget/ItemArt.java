package net.veloclient.velo.client.gui.widget;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.Identifier;
import net.veloclient.velo.client.cosmetics.aura.AuraEffects;
import net.veloclient.velo.client.cosmetics.aura.LimbEffects;
import net.veloclient.velo.client.cosmetics.wear.WearManager;
import net.veloclient.velo.client.cosmetics.wings.WingAnimator;
import net.veloclient.velo.client.cosmetics.wings.WingModel;
import net.veloclient.velo.client.cosmetics.wings.WingRigs;
import net.veloclient.velo.client.cosmetics.wings.WingsManager;
import net.veloclient.velo.client.cosmetics.wings.WingsPreview;
import net.veloclient.velo.client.emotes.EmoteProps;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Bodywear and wings as they are in game - the real mesh with its real texture (or the hand / foot effect on your
 * own skin) - fitted into a box of a tile, card or popup, swaying a little. Rebuilt 30 times a second, not while a
 * list scrolls. Each call returns false while the item's files are still on their way.
 */
public final class ItemArt {

	private static final Identifier ATLAS = Identifier.of("velo-client", "textures/cosmetics/aura/atlas.png");
	private static final long STEP_NANOS = 1_000_000_000L / 30;

	private static final class Kept {
		ModelScene.Baked baked;
		long bakedAt;
		float spanX;
		float spanY;
		float centreX;
		float centreY;
		float[][] wingBuffer;
	}

	private static final Map<String, Kept> CACHE = new LinkedHashMap<>(64, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<String, Kept> eldest) {
			return size() > 96;
		}
	};

	private interface Builder {
		/** The scene at {@code seconds}, turned {@code sway} from its usual angle; null while not loaded. */
		ModelScene build(Kept entry, float sway, float seconds);
	}

	private ItemArt() {
	}

	public static boolean wings(DrawContext context, String id, float x, float y, float w, float h) {
		WingsManager.WingType type = WingsManager.type(id).orElse(null);
		if (type == null) {
			return false;
		}
		WingModel model = WingsManager.model(id);
		Identifier texture = model == null ? null : WingsManager.texture(id);
		if (texture == null) {
			return false;
		}
		boolean owned = WingsManager.owns(id);
		WingsManager.Settings settings = owned ? WingsManager.settings(id) : WingsManager.Settings.DEFAULT;
		int key = id.hashCode();
		return show(context, "wings:" + id, x, y, w, h, 0.22f, (entry, sway, seconds) -> {
			WingAnimator.Pose pose = WingAnimator.pose(key, WingsPreview.Showcase.IDLE.motion, type.style(), settings, id);
			entry.wingBuffer = WingAnimator.deform(model, pose, settings, type.offsetY(), entry.wingBuffer);
			int tint = WingRigs.recolorable(id) ? WingRigs.tint(id, settings.color(), pose.seconds()) : -1;
			Identifier frame = WingsManager.texture(id, model, pose.seconds());
			Identifier shown = frame != null ? frame : texture;
			// from behind: that's where wings are seen
			ModelScene scene = new ModelScene((float) Math.PI + sway, 0.14f);
			for (int i = 0; i < model.halves.length; i++) {
				scene.triangles(shown, entry.wingBuffer[i], model.halves[i].uv, model.halves[i].triangles, tint < 0 ? 0xFFFFFF : tint);
			}
			return scene;
		});
	}

	public static boolean wear(DrawContext context, String id, float x, float y, float w, float h) {
		WearManager.WearType type = WearManager.type(id).orElse(null);
		if (type == null) {
			return false;
		}
		if (type.effect() != null) {
			return limbEffect(context, id, type, x, y, w, h);
		}
		WearManager.Model art = WearManager.model(id);
		Identifier texture = art == null ? null : WearManager.texture(id, WearManager.color(id));
		if (texture == null) {
			return false;
		}
		float yaw = switch (type.slot()) {
			case "back" -> (float) Math.PI - 0.6f;
			case "neck" -> 0.25f;
			default -> 0.55f;
		};
		boolean small = Math.max(w, h) < 56;
		return show(context, "wear:" + id + (small ? ":s" : ""), x, y, w, h, 0.3f, (entry, sway, seconds) -> {
			ModelScene scene = new ModelScene(yaw + sway, 0.24f);
			for (int side = 0; side < (type.mirrorBone() != null ? 2 : 1); side++) {
				String bone = side == 0 ? type.bone() : type.mirrorBone();
				EmoteProps.Mesh mesh = small && art.lowMesh(side) != null ? art.lowMesh(side) : art.mesh(side, false);
				scene.mesh(texture, mesh, pivotX(bone), pivotY(bone), 0, 0);
			}
			return scene;
		});
	}

	/** A hand or foot effect: it only exists around a limb, so your own arms or legs wear it. */
	private static boolean limbEffect(DrawContext context, String id, WearManager.WearType type, float x, float y, float w, float h) {
		String effect = LimbEffects.effect(id);
		if (effect == null) {
			return false;
		}
		boolean feet = LimbEffects.FEET.contains(effect);
		boolean slim = ModelScene.slimSkin();
		return show(context, "wear:" + id, x, y, w, h, 0.3f, (entry, sway, seconds) -> {
			ModelScene scene = new ModelScene(0.4f + sway, 0.2f);
			scene.player(feet ? ModelScene.LEGS : ModelScene.HEAD | ModelScene.TORSO | ModelScene.ARMS, 255);
			for (int side = 0; side < 2; side++) {
				boolean left = side == 1;
				float px = feet ? (left ? 1.9f : -1.9f) : (left ? 5 : -5);
				float py = feet ? 12 : 2;
				LimbEffects.draw(effect, left, seconds, 0, 0, -1, !feet && slim ? 1.5f : 2f, 0, -1, 0, 1, limbOut(scene, px, py));
			}
			return scene;
		});
	}

	/** Effect geometry (blocks around a limb's pivot, y down, front -z) into the scene. */
	private static AuraEffects.Out limbOut(ModelScene scene, float px, float py) {
		float atlasW = AuraEffects.ATLAS_CELL * AuraEffects.ATLAS_COLUMNS;
		float atlasH = AuraEffects.ATLAS_CELL * AuraEffects.ATLAS_ROWS;
		return new AuraEffects.Out() {
			@Override
			public void sprite(float x, float y, float z, float size, int rgb, float alpha, int shape) {
				if (alpha <= 0.02f) {
					return;
				}
				int cell = AuraEffects.cell(shape);
				float u = AuraEffects.cellX(cell), v = AuraEffects.cellY(cell), s = AuraEffects.cellSize(cell);
				scene.sprite(ATLAS, px + x * 16, 24 - (py + y * 16), -z * 16, size * 16, AuraEffects.upright(shape) ? 1f : 0.35f,
						(u + 0.5f) / atlasW, (v + 0.5f) / atlasH, (u + s - 0.5f) / atlasW, (v + s - 0.5f) / atlasH,
						argb(rgb, alpha));
			}

			@Override
			public void panel(float x, float y, float z, float w, float h, float nx, float nz, int cell, int rgb, float alpha) {
				float tx = -nz * w / 2;
				float tz = nx * w / 2;
				quad(new float[] {x + tx, y - h / 2, z + tz, x + tx, y + h / 2, z + tz, x - tx, y + h / 2, z - tz, x - tx, y - h / 2, z - tz}, cell, rgb, alpha);
			}

			@Override
			public void quad(float[] c, int cell, int rgb, float alpha) {
				if (alpha <= 0.02f) {
					return;
				}
				int index = cell & 0xFFFF;
				float u = AuraEffects.cellX(index), v = AuraEffects.cellY(index), s = AuraEffects.cellSize(index);
				float u0 = (u + 0.5f) / atlasW, v0 = (v + 0.5f) / atlasH, u1 = (u + s - 0.5f) / atlasW, v1 = (v + s - 0.5f) / atlasH;
				float[] p = new float[12];
				for (int k = 0; k < 4; k++) {
					p[k * 3] = px + c[k * 3] * 16;
					p[k * 3 + 1] = 24 - (py + c[k * 3 + 1] * 16);
					p[k * 3 + 2] = -c[k * 3 + 2] * 16;
				}
				scene.quad(ATLAS, p, new float[] {u0, v0, u0, v1, u1, v1, u1, v0}, argb(rgb, alpha), 0.5f);
			}

			@Override
			public void beam(float x1, float y1, float z1, float x2, float y2, float z2, float width, int rgb, float alpha) {
				for (int i = 0; i <= 4; i++) {
					float t = i / 4f;
					sprite(x1 + (x2 - x1) * t, y1 + (y2 - y1) * t, z1 + (z2 - z1) * t, width, rgb, alpha * 0.7f, AuraEffects.GLOW);
				}
			}
		};
	}

	private static int argb(int rgb, float alpha) {
		return Math.round(Math.min(1, alpha) * 255) << 24 | (rgb & 0xFFFFFF);
	}

	private static float pivotX(String bone) {
		return switch (bone) {
			case "rightArm" -> -5f;
			case "leftArm" -> 5f;
			case "rightLeg" -> -1.9f;
			case "leftLeg" -> 1.9f;
			default -> 0f;
		};
	}

	private static float pivotY(String bone) {
		return switch (bone) {
			case "rightArm", "leftArm" -> 2f;
			case "rightLeg", "leftLeg" -> 12f;
			default -> 0f;
		};
	}

	private static boolean show(DrawContext context, String key, float x, float y, float w, float h, float swing, Builder builder) {
		Kept entry = CACHE.computeIfAbsent(key, k -> new Kept());
		long now = System.nanoTime();
		float seconds = (System.currentTimeMillis() % 3_600_000L) / 1000f;
		float sway = (float) Math.sin(seconds / 1.6 + (key.hashCode() & 0xFF) / 40f) * swing;
		if (entry.baked == null || now - entry.bakedAt >= STEP_NANOS && !VeloScrollRegion.scrolling()) {
			ModelScene scene = builder.build(entry, sway, seconds);
			if (scene == null) {
				return false;
			}
			entry.bakedAt = now;
			boolean first = entry.baked == null;
			entry.baked = scene.bake();
			if (first) {
				// frame it once, over the whole sway, so it neither breathes nor leaves its box
				float minX = entry.baked.minX, minY = entry.baked.minY, maxX = entry.baked.maxX, maxY = entry.baked.maxY;
				for (float at : new float[] {-swing, swing}) {
					ModelScene.Baked other = builder.build(entry, at, seconds).bake();
					minX = Math.min(minX, other.minX);
					minY = Math.min(minY, other.minY);
					maxX = Math.max(maxX, other.maxX);
					maxY = Math.max(maxY, other.maxY);
				}
				entry.centreX = (minX + maxX) / 2;
				entry.centreY = (minY + maxY) / 2;
				entry.spanX = Math.max(1e-3f, maxX - minX);
				entry.spanY = Math.max(1e-3f, maxY - minY);
			}
		}
		if (entry.baked.isEmpty()) {
			return false;
		}
		float scale = Math.min(w / entry.spanX, h / entry.spanY) * 0.94f;
		entry.baked.draw(context, x + w / 2f - entry.centreX * scale, y + h / 2f - entry.centreY * scale, scale);
		return true;
	}
}
