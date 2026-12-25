package net.veloclient.velo.dev.shields;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;
import net.veloclient.velo.client.cosmetics.CosmeticsCatalog;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * A shield skin ready to draw: its cuboids as quads (from the catalog item's inline model - Blockbench space, y up,
 * 1/16 block, the front facing north), the base texture and, when it has one, the glow layer - a strip of frames kept
 * in memory whose current frame is copied into one texture in place (the way the animated cloaks swap frames).
 * Everything loads off the render thread (the files come from the cosmetics cache); until it is there the vanilla
 * shield is drawn. Render thread only.
 */
public final class ShieldArt {

	/** Corner order per face seen from outside: top-left, top-right, bottom-right, bottom-left (0 = from, 1 = to). */
	private static final String[] FACES = {"south", "north", "east", "west", "up", "down"};
	private static final int[][][] CORNERS = {
			{{0, 1, 1}, {1, 1, 1}, {1, 0, 1}, {0, 0, 1}},
			{{1, 1, 0}, {0, 1, 0}, {0, 0, 0}, {1, 0, 0}},
			{{1, 1, 1}, {1, 1, 0}, {1, 0, 0}, {1, 0, 1}},
			{{0, 1, 0}, {0, 1, 1}, {0, 0, 1}, {0, 0, 0}},
			{{0, 1, 0}, {1, 1, 0}, {1, 1, 1}, {0, 1, 1}},
			{{0, 0, 1}, {1, 0, 1}, {1, 0, 0}, {0, 0, 0}}};
	private static final float[][] NORMALS = {{0, 0, 1}, {0, 0, -1}, {1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}};
	private static final int MAX_BOXES = 600;

	private static final Map<String, ShieldArt> READY = new HashMap<>();
	private static final Map<String, Long> FAILED_AT = new HashMap<>();
	private static long lastSweep;

	/** Per quad: 4 corners x (x, y, z) in blocks. */
	final float[] positions;
	/** Per quad: its normal. */
	final float[] normals;
	/** Per quad: 4 corners x (u, v), 0..1 of one frame. */
	final float[] uvs;
	/** Quads that have something in the glow layer. */
	final boolean[] glows;
	final int quads;
	final Identifier base;
	/** The glow layer's texture (the current frame), or null. */
	Identifier glow;
	private NativeImageBackedTexture glowTexture;
	/** The full texture's hash while this is built from the stand-in, else null. */
	private String fullSha;
	private NativeImage strip;
	private int frames;
	private int frameMs;
	private int frameHeight;
	private int frame = -1;
	private long usedAt;

	private ShieldArt(float[] positions, float[] normals, float[] uvs, boolean[] glows, Identifier base) {
		this.positions = positions;
		this.normals = normals;
		this.uvs = uvs;
		this.glows = glows;
		this.quads = glows.length;
		this.base = base;
	}

	private record Decoded(NativeImage base, NativeImage strip) {
	}

	/** The skin, or null while it loads (or when its art can't be had - asked again after a while). */
	public static ShieldArt get(String id) {
		long now = System.currentTimeMillis();
		if (now - lastSweep > 5000) {
			lastSweep = now;
			sweep(now);
		}
		ShieldArt art = READY.get(id);
		// bought meanwhile: the real texture replaces the stand-in
		if (art != null && art.fullSha != null && CosmeticsCatalog.file(art.fullSha) != null) {
			READY.remove(id);
			art = null;
		}
		if (art != null) {
			art.usedAt = now;
			art.advance(now);
			return art;
		}
		Long failed = FAILED_AT.get(id);
		if (failed != null && now - failed < 15_000) {
			return null;
		}
		String itemId = ShieldCosmetics.ITEM_PREFIX + id;
		CosmeticsCatalog.Item item = CosmeticsCatalog.item(itemId).orElse(null);
		JsonObject model = CosmeticsCatalog.model(itemId);
		if (item == null || model == null) {
			CosmeticsCatalog.requestItem(itemId); // someone else holds it: looked up, here on a later frame
			return null;
		}
		// not yours yet: the server hands out a stand-in of the texture, good enough to try the shield on
		Path baseFile = CosmeticsCatalog.file(item.files().get("texture"), true);
		boolean standIn = CosmeticsCatalog.isPreview(baseFile);
		String glowSha = item.files().get("glow");
		int frameCount = !standIn && glowSha != null && model.has("frames") ? model.get("frames").getAsInt() : 0;
		Path glowFile = frameCount > 0 ? CosmeticsCatalog.file(glowSha) : null;
		if (baseFile == null || frameCount > 0 && glowFile == null) {
			return null; // downloading
		}
		try {
			Decoded decoded = net.veloclient.velo.client.cosmetics.AsyncLoad.poll("shield:" + id, () -> {
				NativeImage baseImage;
				try (InputStream in = Files.newInputStream(baseFile)) {
					baseImage = NativeImage.read(in);
				}
				NativeImage stripImage = null;
				if (glowFile != null) {
					try (InputStream in = Files.newInputStream(glowFile)) {
						stripImage = NativeImage.read(in);
					}
				}
				return new Decoded(baseImage, stripImage);
			});
			if (decoded == null) {
				return null;
			}
			boolean smooth = model.has("smooth") && model.get("smooth").getAsBoolean();
			ShieldArt made = build(model, net.veloclient.velo.client.cosmetics.CapeManager.registerPreloadedTexture("shield_" + id, decoded.base(),
					"shield " + id, smooth));
			if (decoded.strip() != null && frameCount > 0 && decoded.strip().getHeight() >= frameCount) {
				made.strip = decoded.strip();
				made.frames = frameCount;
				made.frameMs = Math.max(20, model.has("frameMs") ? model.get("frameMs").getAsInt() : 62);
				made.frameHeight = decoded.strip().getHeight() / frameCount;
				NativeImage image = new NativeImage(decoded.strip().getWidth(), made.frameHeight, false);
				String label = "shield glow " + id;
				// (named "texture": the 26.x port rewrites "texture.getImage(" - see AnimatedCapeAsset)
				NativeImageBackedTexture texture = smooth ? new net.veloclient.velo.client.cosmetics.AnimatedCapeAsset.SmoothTexture(() -> label, image)
						: new NativeImageBackedTexture(() -> label, image);
				made.glow = Identifier.of("velo-client", "shield_glow_" + id.replace('-', '_'));
				MinecraftClient.getInstance().getTextureManager().registerTexture(made.glow, texture);
				made.glowTexture = texture;
			}
			made.fullSha = standIn ? item.files().get("texture") : null;
			made.usedAt = now;
			made.advance(now);
			READY.put(id, made);
			return made;
		} catch (RuntimeException e) {
			FAILED_AT.put(id, now);
			net.veloclient.velo.VeloClient.LOGGER.debug("Couldn't load shield {}: {}", id, e.toString());
			return null;
		}
	}

	/** Copies the frame that is due into the glow texture (one upload per frame change, only while it is drawn). */
	private void advance(long now) {
		if (strip == null) {
			return;
		}
		int due = (int) (now / frameMs % frames);
		if (due == frame) {
			return;
		}
		frame = due;
		NativeImageBackedTexture texture = glowTexture;
		strip.copyRect(texture.getImage(), 0, due * frameHeight, 0, 0, strip.getWidth(), frameHeight, false, false);
		texture.upload();
	}

	/** Glow strips are a few MB of pixels each: freed a minute after their shield was last drawn (loaded again on the next draw). */
	private static void sweep(long now) {
		var it = READY.entrySet().iterator();
		while (it.hasNext()) {
			ShieldArt art = it.next().getValue();
			if (art.strip != null && now - art.usedAt > 60_000) {
				MinecraftClient.getInstance().getTextureManager().destroyTexture(art.glow);
				art.strip.close();
				it.remove();
			}
		}
	}

	private static ShieldArt build(JsonObject model, Identifier base) {
		JsonArray tex = model.getAsJsonArray("tex");
		float tw = tex.get(0).getAsFloat();
		float th = tex.get(1).getAsFloat();
		JsonArray boxes = model.getAsJsonArray("boxes");
		int count = 0;
		int boxCount = Math.min(boxes.size(), MAX_BOXES);
		for (int b = 0; b < boxCount; b++) {
			count += boxes.get(b).getAsJsonObject().getAsJsonObject("faces").size();
		}
		float[] positions = new float[count * 12];
		float[] normals = new float[count * 3];
		float[] uvs = new float[count * 8];
		boolean[] glows = new boolean[count];
		int q = 0;
		for (int b = 0; b < boxCount; b++) {
			JsonObject box = boxes.get(b).getAsJsonObject();
			float[] from = floats(box.getAsJsonArray("from"));
			float[] to = floats(box.getAsJsonArray("to"));
			boolean glow = box.has("glow") && box.get("glow").getAsBoolean();
			org.joml.Matrix3f rotation = null;
			float[] origin = {0, 0, 0};
			if (box.has("rotation")) {
				float[] r = floats(box.getAsJsonArray("rotation"));
				if (box.has("origin")) {
					origin = floats(box.getAsJsonArray("origin"));
				}
				// Blockbench: Rz * Ry * Rx
				rotation = new org.joml.Matrix3f().rotateZ((float) Math.toRadians(r[2])).rotateY((float) Math.toRadians(r[1]))
						.rotateX((float) Math.toRadians(r[0]));
			}
			JsonObject faces = box.getAsJsonObject("faces");
			for (int f = 0; f < FACES.length; f++) {
				if (!faces.has(FACES[f])) {
					continue;
				}
				float[] uv = floats(faces.getAsJsonArray(FACES[f]));
				org.joml.Vector3f v = new org.joml.Vector3f();
				for (int c = 0; c < 4; c++) {
					int[] corner = CORNERS[f][c];
					v.set(corner[0] == 1 ? to[0] : from[0], corner[1] == 1 ? to[1] : from[1], corner[2] == 1 ? to[2] : from[2]);
					if (rotation != null) {
						v.sub(origin[0], origin[1], origin[2]);
						rotation.transform(v);
						v.add(origin[0], origin[1], origin[2]);
					}
					positions[q * 12 + c * 3] = v.x / 16f;
					positions[q * 12 + c * 3 + 1] = v.y / 16f;
					positions[q * 12 + c * 3 + 2] = v.z / 16f;
					uvs[q * 8 + c * 2] = (c == 0 || c == 3 ? uv[0] : uv[2]) / tw;
					uvs[q * 8 + c * 2 + 1] = (c < 2 ? uv[1] : uv[3]) / th;
				}
				v.set(NORMALS[f][0], NORMALS[f][1], NORMALS[f][2]);
				if (rotation != null) {
					rotation.transform(v);
				}
				normals[q * 3] = v.x;
				normals[q * 3 + 1] = v.y;
				normals[q * 3 + 2] = v.z;
				glows[q] = glow;
				q++;
			}
		}
		return new ShieldArt(positions, normals, uvs, glows, base);
	}

	private static float[] floats(JsonArray array) {
		float[] out = new float[array.size()];
		for (int i = 0; i < out.length; i++) {
			out[i] = array.get(i).getAsFloat();
		}
		return out;
	}

	@FunctionalInterface
	public interface Sink {
		void vertex(float x, float y, float z, float u, float v, float nx, float ny, float nz);
	}

	/**
	 * Writes the quads, transformed: every quad with its corners counter-clockwise seen from outside; the glow pass
	 * ({@code glowPass}) only the quads that glow, and each also the other way round (its render type culls back faces,
	 * and the back of a one-face plate must glow too).
	 */
	void emit(org.joml.Matrix4f m, org.joml.Matrix3f n, boolean glowPass, Sink sink) {
		for (int q = 0; q < quads; q++) {
			if (glowPass && !glows[q]) {
				continue;
			}
			float a = normals[q * 3], b = normals[q * 3 + 1], c = normals[q * 3 + 2];
			float nx = n.m00() * a + n.m10() * b + n.m20() * c;
			float ny = n.m01() * a + n.m11() * b + n.m21() * c;
			float nz = n.m02() * a + n.m12() * b + n.m22() * c;
			float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
			if (len > 1e-6f) {
				nx /= len;
				ny /= len;
				nz /= len;
			}
			for (int pass = 0; pass < (glowPass ? 2 : 1); pass++) {
				for (int k = 0; k < 4; k++) {
					// stored top-left, top-right, bottom-right, bottom-left (clockwise from outside)
					int corner = pass == 0 ? (4 - k) % 4 : k;
					int i = q * 12 + corner * 3;
					float x = positions[i], y = positions[i + 1], z = positions[i + 2];
					sink.vertex(m.m00() * x + m.m10() * y + m.m20() * z + m.m30(), m.m01() * x + m.m11() * y + m.m21() * z + m.m31(),
							m.m02() * x + m.m12() * y + m.m22() * z + m.m32(), uvs[q * 8 + corner * 2], uvs[q * 8 + corner * 2 + 1], nx, ny, nz);
				}
			}
		}
	}
}
