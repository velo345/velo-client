package net.veloclient.velo.client.cosmetics.wings;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.util.Identifier;
import net.veloclient.velo.VeloClient;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.io.DataInputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * "Living" wing pairs: waves of energy run out through the blades - each one a single wave across all blades, a few
 * behind each other, surging faster and slower - while the chrome crown at the root keeps the pair's own texture and a
 * glint passes over it.
 *
 * <p>Nothing is computed per texel: the blades are drawn with a clean, seamless energy texture, and each frame only their
 * vertices' texture coordinates move (how far along its blade a vertex is, minus the wave's phase). The GPU interpolates
 * that smoothly over every pixel, at any distance. Each blade vertex also has a fixed row in the texture (its gloss: the
 * dark body at the top, the bright edge at the bottom), which gives every blade its glossy edge. The energy texture holds
 * three identical tiles side by side and every quad is shifted to start in the first one, so the scroll never needs a
 * repeating texture (not every game version lets a texture repeat). The crown uses the pair's own texture at 2048 with
 * the glint as vertex colour.
 *
 * <p>The data comes from tools/cosmetics/living_wings.py ({@code textures/cosmetics/wings/living/<id>_energy.png},
 * {@code _crown.png}, {@code _living.bin}) in the order of the pair's mesh; if the mesh doesn't match, the pair simply
 * stays still. Only Cosmetics Quality Low draws the still texture (see WingsFeatureRenderer).
 */
public final class LivingWings {

	private static final Set<String> LIVING = Set.of("hellblade", "voidcleaver", "emerald_reaper", "eclipse", "frostblade");
	private static final Map<String, Data> LOADED = new HashMap<>();
	private static final Set<String> FAILED = new HashSet<>();
	private static final String DIR = "textures/cosmetics/wings/living/";
	/** Tiles side by side in the energy texture. */
	private static final float TILES = 3f;

	/** A loaded living pair. {@code along}: per vertex how far along its blade (already in tiles); {@code row}: its gloss row. */
	public record Data(Identifier energy, Identifier crown, float[][] along, float[][] row, float[][] glint, int[][] crownQuads,
			int[][] bladeQuads) {
	}

	@FunctionalInterface
	public interface Sink {
		void accept(float x, float y, float z, int color, float u, float v, float nx, float ny, float nz);
	}

	private LivingWings() {
	}

	public static boolean isLiving(String id) {
		return LIVING.contains(id);
	}

	/** The living data for {@code id} drawn with {@code model}, or null (not a living pair, or it couldn't load). Render thread. */
	public static Data get(String id, WingModel model) {
		if (!LIVING.contains(id) || FAILED.contains(id)) {
			return null;
		}
		Data data = LOADED.get(id);
		if (data == null) {
			// the files come from the Velo server (RemoteAssets): not here yet = still for now, not failed
			for (String part : new String[] {"_living.bin", "_energy.png", "_crown.png"}) {
				String path = DIR + id + part;
				if (net.veloclient.velo.client.cosmetics.RemoteAssets.remote(path) && net.veloclient.velo.client.cosmetics.RemoteAssets.file(path) == null) {
					return null;
				}
			}
			try {
				data = load(id, model);
				LOADED.put(id, data);
			} catch (Exception | LinkageError e) {
				FAILED.add(id);
				VeloClient.LOGGER.warn("Living wings: couldn't load {} - it stays still", id, e);
				return null;
			}
		}
		// the mesh must be the one the data was made for (same halves, same vertices)
		if (model.halves.length != data.along().length) {
			return null;
		}
		for (int h = 0; h < model.halves.length; h++) {
			if (model.halves[h].vertexCount() != data.along()[h].length) {
				return null;
			}
		}
		return data;
	}

	private static Data load(String id, WingModel model) throws Exception {
		byte[] raw;
		try (InputStream in = open(DIR + id + "_living.bin")) {
			raw = in.readAllBytes();
		}
		DataInputStream in = new DataInputStream(new java.io.ByteArrayInputStream(raw));
		if (in.readInt() != 0x564C5735) {   // "VLW5"
			throw new IllegalStateException("not a living wings file");
		}
		int halves = in.readInt();
		if (halves != model.halves.length) {
			throw new IllegalStateException("made for " + halves + " halves, the mesh has " + model.halves.length);
		}
		float[][] along = new float[halves][];
		float[][] row = new float[halves][];
		float[][] glint = new float[halves][];
		int[][] crownQuads = new int[halves][];
		int[][] bladeQuads = new int[halves][];
		for (int h = 0; h < halves; h++) {
			int vertices = in.readInt();
			int triangles = in.readInt();
			WingModel.Half half = model.halves[h];
			if (vertices != half.vertexCount() || triangles * 3 != half.triangles.length) {
				throw new IllegalStateException("made for another mesh (half " + h + ": " + vertices + " vertices, the mesh has "
						+ half.vertexCount() + ")");
			}
			along[h] = floats(in, vertices);
			row[h] = floats(in, vertices);
			glint[h] = floats(in, vertices);
			int crownCount = 0;
			boolean[] crown = new boolean[triangles];
			for (int t = 0; t < triangles; t++) {
				crown[t] = in.readByte() != 0;
				if (crown[t]) {
					crownCount++;
				}
			}
			int[] crownTris = new int[crownCount * 3];
			int[] bladeTris = new int[(triangles - crownCount) * 3];
			int c = 0;
			int b = 0;
			for (int t = 0; t < triangles; t++) {
				for (int k = 0; k < 3; k++) {
					int v = half.triangles[t * 3 + k];
					if (crown[t]) {
						crownTris[c++] = v;
					} else {
						bladeTris[b++] = v;
					}
				}
			}
			crownQuads[h] = net.veloclient.velo.client.cosmetics.render.MeshLod.quadIndices(crownTris);
			bladeQuads[h] = net.veloclient.velo.client.cosmetics.render.MeshLod.quadIndices(bladeTris);
		}
		Identifier energy = texture(id, "energy");
		Identifier crown = texture(id, "crown");
		return new Data(energy, crown, along, row, glint, crownQuads, bladeQuads);
	}

	private static float[] floats(DataInputStream in, int count) throws java.io.IOException {
		float[] out = new float[count];
		for (int i = 0; i < count; i++) {
			out[i] = in.readFloat();
		}
		return out;
	}

	private static InputStream open(String path) {
		InputStream in = net.veloclient.velo.client.cosmetics.RemoteAssets.open(path);
		if (in == null) {
			throw new IllegalStateException("missing " + path);
		}
		return in;
	}

	/** Registers {@code <id>_<name>.png} as a smoothly sampled texture. */
	private static Identifier texture(String id, String name) throws Exception {
		NativeImage image;
		try (InputStream in = open(DIR + id + "_" + name + ".png")) {
			image = NativeImage.read(in);
		}
		Identifier textureId = Identifier.of("velo-client", "living_wings/" + id + "_" + name);
		var texture = new net.veloclient.velo.client.cosmetics.AnimatedCapeAsset.SmoothTexture(() -> "living wings " + id + " " + name, image);
		MinecraftClient.getInstance().getTextureManager().registerTexture(textureId, texture);
		net.veloclient.velo.client.util.TextureMemory.dropPixelsLater(texture);   // 2048 px: 16 MB of RAM otherwise
		return textureId;
	}

	/** Where the waves are (in tiles): always forward, faster and slower in surges. */
	private static float phase(float seconds) {
		return 1.6f * seconds + 0.35f * (float) Math.sin(1.1f * seconds) + 0.12f * (float) Math.sin(2.3f * seconds);
	}

	/** The blades: the energy texture, its coordinates moved by the waves. {@code geometry}: the posed halves. */
	public static void emitBlades(Data data, WingModel model, float[][] geometry, float seconds, Matrix4f position, Matrix3f normal,
			int color, Sink sink) {
		float phase = phase(seconds);
		Vector3f p = new Vector3f();
		Vector3f n = new Vector3f();
		for (int h = 0; h < model.halves.length; h++) {
			float[] g = geometry[h];
			float[] along = data.along()[h];
			float[] row = data.row()[h];
			int[] quads = data.bladeQuads()[h];
			for (int k = 0; k + 3 < quads.length; k += 4) {
				// the whole quad moved into the first tile: the same picture, and its coordinates stay inside the texture
				float min = Float.MAX_VALUE;
				for (int j = 0; j < 4; j++) {
					min = Math.min(min, phase - along[quads[k + j]]);
				}
				float shift = (float) Math.floor(min);
				for (int j = 0; j < 4; j++) {
					int v = quads[k + j];
					float u = Math.min(TILES - 0.001f, phase - along[v] - shift) / TILES;
					vertex(g, v, position, normal, p, n);
					sink.accept(p.x, p.y, p.z, color, u, row[v], n.x, n.y, n.z);
				}
			}
		}
	}

	/** The crown: the pair's own texture, a glint passing over it. */
	public static void emitCrown(Data data, WingModel model, float[][] geometry, float seconds, Matrix4f position, Matrix3f normal,
			int color, Sink sink) {
		Vector3f p = new Vector3f();
		Vector3f n = new Vector3f();
		float a = (color >>> 24) & 0xFF;
		float cr = ((color >> 16) & 0xFF) / 255f;
		float cg = ((color >> 8) & 0xFF) / 255f;
		float cb = (color & 0xFF) / 255f;
		for (int h = 0; h < model.halves.length; h++) {
			WingModel.Half half = model.halves[h];
			float[] g = geometry[h];
			float[] glint = data.glint()[h];
			int[] quads = data.crownQuads()[h];
			for (int k = 0; k < quads.length; k++) {
				int v = quads[k];
				float s = glint[v] - seconds * 0.35f;
				s = s - (float) Math.floor(s) - 0.5f;
				float shine = 0.85f + 0.15f * (float) Math.exp(-s * s * 60f);
				int c = ((int) a << 24) | ((int) (cr * shine * 255f) << 16) | ((int) (cg * shine * 255f) << 8) | (int) (cb * shine * 255f);
				vertex(g, v, position, normal, p, n);
				sink.accept(p.x, p.y, p.z, c, half.uv[v * 2], half.uv[v * 2 + 1], n.x, n.y, n.z);
			}
		}
	}

	private static void vertex(float[] g, int v, Matrix4f position, Matrix3f normal, Vector3f p, Vector3f n) {
		int i = v * 6;
		position.transformPosition(g[i], g[i + 1], g[i + 2], p);
		normal.transform(g[i + 3], g[i + 4], g[i + 5], n);
		float length = n.length();
		if (length > 1e-6f) {
			n.div(length);
		}
	}
}
