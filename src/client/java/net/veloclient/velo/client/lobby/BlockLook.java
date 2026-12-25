package net.veloclient.velo.client.lobby;

//? if <26 {
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.Identifier;

/**
 * The real textures of a block for {@link SoftView}, read from the block state and model files of the running game
 * (resource packs included). Reading them by hand keeps this the same on every version before 26.x. One per scene load.
 */
final class BlockLook {
	private static final int GRASS = 0x91BD59, FOLIAGE = 0x77AB2F, SPRUCE = 0x619961, BIRCH = 0x80A755, WATER = 0x3F76E4;
	private final Map<String, int[]> images = new HashMap<>();

	/** {@code state} as stored in a scene, like {@code minecraft:oak_log[axis=y]}; null when it has no readable look. */
	SoftView.Tex of(String state) {
		try {
			int open = state.indexOf('[');
			Identifier id = Identifier.of(open < 0 ? state : state.substring(0, open));
			String path = id.getPath();
			if (path.equals("water") || path.equals("bubble_column")) {
				int[] water = image("minecraft:block/water_still", WATER);
				return water == null ? null : new SoftView.Tex(water, water, water, false);
			}
			if (path.equals("lava")) {
				int[] lava = image("minecraft:block/lava_still", -1);
				return lava == null ? null : new SoftView.Tex(lava, lava, lava, false);
			}
			Map<String, String> props = new HashMap<>();
			if (open >= 0) {
				for (String pair : state.substring(open + 1, state.length() - 1).split(",")) {
					int eq = pair.indexOf('=');
					props.put(pair.substring(0, eq), pair.substring(eq + 1));
				}
			}
			String model = model(json(Identifier.of(id.getNamespace(), "blockstates/" + path + ".json")), props);
			Map<String, String> textures = new HashMap<>();
			boolean cross = false;
			for (int i = 0; i < 8 && model != null; i++) {
				Identifier at = Identifier.of(model);
				if (at.getPath().startsWith("builtin/")) {
					break;
				}
				cross |= at.getPath().endsWith("cross") || at.getPath().endsWith("block/crop");
				JsonObject json = json(Identifier.of(at.getNamespace(), "models/" + at.getPath() + ".json"));
				if (json.has("textures")) {
					for (var entry : json.getAsJsonObject("textures").entrySet()) {
						if (entry.getValue().isJsonPrimitive()) {
							textures.putIfAbsent(entry.getKey(), entry.getValue().getAsString());
						}
					}
				}
				model = json.has("parent") ? json.get("parent").getAsString() : null;
			}
			int tint = tint(path);
			if (cross) {
				int[] plant = pick(textures, tint, "cross", "crop", "particle");
				return plant == null ? null : new SoftView.Tex(plant, plant, plant, true);
			}
			boolean grassBlock = path.equals("grass_block") && !"true".equals(props.get("snowy"));
			int[] top = pick(textures, tint, "up", "top", "end", "all", "texture", "particle");
			int[] side = pick(textures, grassBlock ? -1 : tint, "side", "north", "all", "front", "texture", "particle");
			int[] bottom = pick(textures, grassBlock ? -1 : tint, "down", "bottom", "end", "all", "texture", "particle");
			if (grassBlock && side != null) {
				int[] overlay = image("minecraft:block/grass_block_side_overlay", GRASS);
				if (overlay != null && overlay.length == side.length) {
					side = side.clone();
					for (int i = 0; i < side.length; i++) {
						if (overlay[i] >>> 24 >= 128) {
							side[i] = overlay[i];
						}
					}
				}
			}
			return top == null || side == null || bottom == null ? null : new SoftView.Tex(top, side, bottom, false);
		} catch (IOException | RuntimeException e) {
			return null; // the flat map colour then
		}
	}

	private static int tint(String path) {
		return switch (path) {
			case "grass_block", "short_grass", "grass", "tall_grass", "fern", "large_fern", "sugar_cane" -> GRASS;
			case "oak_leaves", "jungle_leaves", "acacia_leaves", "dark_oak_leaves", "mangrove_leaves", "vine" -> FOLIAGE;
			case "spruce_leaves" -> SPRUCE;
			case "birch_leaves" -> BIRCH;
			default -> -1;
		};
	}

	// the variant whose conditions this state meets; of several models the first
	private static String model(JsonObject file, Map<String, String> props) {
		JsonElement chosen = null;
		if (file.has("variants")) {
			for (var entry : file.getAsJsonObject("variants").entrySet()) {
				boolean fits = true;
				for (String pair : entry.getKey().split(",")) {
					int eq = pair.indexOf('=');
					fits &= eq < 0 || pair.substring(eq + 1).equals(props.get(pair.substring(0, eq)));
				}
				if (fits) {
					chosen = entry.getValue();
					break;
				}
			}
		} else if (file.has("multipart")) {
			JsonArray parts = file.getAsJsonArray("multipart");
			chosen = parts.get(0).getAsJsonObject().get("apply");
		}
		if (chosen == null) {
			return null;
		}
		JsonObject one = chosen.isJsonArray() ? chosen.getAsJsonArray().get(0).getAsJsonObject() : chosen.getAsJsonObject();
		return one.get("model").getAsString();
	}

	private int[] pick(Map<String, String> textures, int tint, String... keys) throws IOException {
		for (String key : keys) {
			String value = textures.get(key);
			for (int i = 0; i < 6 && value != null && value.startsWith("#"); i++) {
				value = textures.get(value.substring(1));
			}
			if (value != null && !value.startsWith("#")) {
				return image(value, tint);
			}
		}
		return null;
	}

	// the first frame of an animated texture
	private int[] image(String name, int tint) throws IOException {
		String key = name + " " + tint;
		int[] cached = images.get(key);
		if (cached != null) {
			return cached;
		}
		Identifier id = Identifier.of(name);
		var resource = MinecraftClient.getInstance().getResourceManager().getResource(Identifier.of(id.getNamespace(), "textures/" + id.getPath() + ".png"));
		if (resource.isEmpty()) {
			return null;
		}
		try (InputStream in = resource.get().getInputStream()) {
			var image = javax.imageio.ImageIO.read(in);
			if (image == null || image.getHeight() < image.getWidth()) {
				return null;
			}
			int n = image.getWidth();
			int[] argb = image.getRGB(0, 0, n, n, null, 0, n);
			// grey PNGs: getRGB would brighten them by its colour space conversion, the stored values are what the game shows
			if (image.getColorModel().getColorSpace().getType() == java.awt.color.ColorSpace.TYPE_GRAY) {
				var raster = image.getRaster();
				for (int i = 0; i < argb.length; i++) {
					argb[i] = argb[i] & 0xFF000000 | raster.getSample(i % n, i / n, 0) * 0x010101;
				}
			}
			if (tint >= 0) {
				for (int i = 0; i < argb.length; i++) {
					int c = argb[i];
					argb[i] = c & 0xFF000000 | (c >> 16 & 255) * (tint >> 16 & 255) / 255 << 16
							| (c >> 8 & 255) * (tint >> 8 & 255) / 255 << 8 | (c & 255) * (tint & 255) / 255;
				}
			}
			images.put(key, argb);
			return argb;
		}
	}

	private JsonObject json(Identifier id) throws IOException {
		var resource = MinecraftClient.getInstance().getResourceManager().getResource(id);
		if (resource.isEmpty()) {
			throw new IOException("no " + id);
		}
		try (var reader = new InputStreamReader(resource.get().getInputStream(), StandardCharsets.UTF_8)) {
			return JsonParser.parseReader(reader).getAsJsonObject();
		}
	}
}
//?}
