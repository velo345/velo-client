package net.veloclient.legacy.map;

import net.minecraft.world.biome.Biome;

/** Colours of the map styles, and the 1.8 biomes under the names the modern map files use. */
final class MapShading {

	static final int SURFACE = 0;
	static final int TOPOGRAPHY = 1;
	static final int BIOMES = 2;
	static final int CAVES = 3;

	/** Modern id per 1.8 biome number (0-39). */
	private static final String[] NAMES = {"ocean", "plains", "desert", "windswept_hills", "forest", "taiga", "swamp", "river",
			"nether_wastes", "the_end", "frozen_ocean", "frozen_river", "snowy_plains", "snowy_plains", "mushroom_fields",
			"mushroom_fields", "beach", "desert", "forest", "taiga", "windswept_hills", "jungle", "jungle", "sparse_jungle",
			"deep_ocean", "stony_shore", "snowy_beach", "birch_forest", "birch_forest", "dark_forest", "snowy_taiga",
			"snowy_taiga", "old_growth_pine_taiga", "old_growth_pine_taiga", "windswept_forest", "savanna", "savanna_plateau",
			"badlands", "wooded_badlands", "badlands"};

	private MapShading() {
	}

	static String biomeName(int id) {
		if (id == 127) {
			return "minecraft:the_void";
		}
		if (id >= 128) {
			switch (id) {
				case 129:
					return "minecraft:sunflower_plains";
				case 132:
					return "minecraft:flower_forest";
				case 140:
					return "minecraft:ice_spikes";
				case 155:
				case 156:
					return "minecraft:old_growth_birch_forest";
				case 163:
				case 164:
					return "minecraft:windswept_savanna";
				case 165:
				case 166:
				case 167:
					return "minecraft:eroded_badlands";
				default:
					id -= 128;
			}
		}
		return "minecraft:" + (id >= 0 && id < NAMES.length ? NAMES[id] : "plains");
	}

	static int biomeColor(String name) {
		String path = name.substring(name.indexOf(':') + 1);
		for (int i = 0; i < NAMES.length; i++) {
			if (NAMES[i].equals(path)) {
				Biome b = Biome.byId(i);
				if (b != null) {
					return b.baseColor;
				}
			}
		}
		// a biome 1.8 doesn't have (explored with a newer version): a steady colour of its own
		int h = path.hashCode();
		return 0x404040 + (h & 0x7F7F7F);
	}

	private static int mix(int a, int b, float t) {
		t = Math.max(0f, Math.min(1f, t));
		int r = Math.round(((a >> 16) & 0xFF) * (1 - t) + ((b >> 16) & 0xFF) * t);
		int g = Math.round(((a >> 8) & 0xFF) * (1 - t) + ((b >> 8) & 0xFF) * t);
		int bl = Math.round((a & 0xFF) * (1 - t) + (b & 0xFF) * t);
		return r << 16 | g << 8 | bl;
	}

	private static int heightColor(int y) {
		if (y < 40) {
			return mix(0x0B2A5C, 0x1E5AA8, (y + 64) / 104f);
		}
		if (y < 63) {
			return mix(0x1E5AA8, 0x4A90D9, (y - 40) / 23f);
		}
		if (y < 90) {
			return mix(0x5DA34A, 0xA9C25A, (y - 63) / 27f);
		}
		if (y < 130) {
			return mix(0xA9C25A, 0xC9A35A, (y - 90) / 40f);
		}
		if (y < 190) {
			return mix(0xC9A35A, 0x8A6A4A, (y - 130) / 60f);
		}
		return mix(0x8A6A4A, 0xF2F2F2, (y - 190) / 65f);
	}

	static int scale(int rgb, float f) {
		int r = Math.min(255, (int) (((rgb >> 16) & 0xFF) * f));
		int g = Math.min(255, (int) (((rgb >> 8) & 0xFF) * f));
		int b = Math.min(255, (int) ((rgb & 0xFF) * f));
		return r << 16 | g << 8 | b;
	}

	/** The pixel of column {@code i} of a region in a style; 0 where nothing was explored. */
	static int pixel(MapData data, MapData.Region r, int i, int style, int[] biomeColors) {
		int stored = r.rgb[i];
		if (stored == 0) {
			return 0;
		}
		int h = r.height[i];
		int north = i >= MapData.SIZE && r.rgb[i - MapData.SIZE] != 0 ? r.height[i - MapData.SIZE] : h;
		float slope = h > north ? 1f : h < north ? 0.71f : 0.86f;
		if (style == TOPOGRAPHY) {
			int c = heightColor(h);
			return 0xFF000000 | (h / 8 != north / 8 ? scale(c, 0.62f) : c);
		}
		if (style == BIOMES) {
			int index = r.biome[i] & 0xFFFF;
			int c;
			if (index < biomeColors.length) {
				c = biomeColors[index];
				if (c == 0) {
					c = biomeColors[index] = 0xFF000000 | biomeColor(data.biome(index));
				}
			} else {
				c = biomeColor(data.biome(index));
			}
			return 0xFF000000 | scale(c, 0.3f + slope * 0.7f);
		}
		return 0xFF000000 | scale(stored, slope);
	}
}
