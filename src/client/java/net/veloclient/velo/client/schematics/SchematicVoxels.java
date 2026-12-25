package net.veloclient.velo.client.schematics;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * A {@code .veloschem}, {@code .litematic} or {@code .schem} file as coloured cubes, for previews - the in-game twin
 * of the launcher's schematic preview. Plain Java (own small NBT reader, colours by block name), so it runs on any
 * thread and reads the same on every Minecraft version.
 */
public final class SchematicVoxels {

	/** Past this many blocks a side, one cube stands for a small box of blocks. */
	private static final int MAX_SIDE = 96;
	private static final int MAX_BLOCKS = 8_000_000;
	private static final long MAX_FILE = 32L << 20;
	private static final long MAX_UNPACKED = 192L << 20;

	/** The full build's size in blocks. */
	public final int width;
	public final int height;
	public final int depth;
	public final int blocks;
	/** Block name and count, most used first. */
	public final List<Map.Entry<String, Integer>> materials;
	/** Litematica's own saved picture (ARGB, square), or null. */
	public final int[] picture;
	/** The cubes: {@code cells[(y * sz + z) * sx + x]}, ARGB, 0 for air. */
	public final int[] cells;
	public final int sx;
	public final int sy;
	public final int sz;

	private SchematicVoxels(Grid grid, int[] picture) {
		this.width = grid.width;
		this.height = grid.height;
		this.depth = grid.depth;
		this.cells = grid.cells;
		this.sx = grid.sx;
		this.sy = grid.sy;
		this.sz = grid.sz;
		this.picture = picture;
		Map<String, Integer> named = new HashMap<>();
		int total = 0;
		for (int i = 0; i < grid.counts.length; i++) {
			if (grid.counts[i] > 0 && colorOf(grid.names[i]) != 0) {
				named.merge(pretty(grid.names[i]), grid.counts[i], Integer::sum);
				total += grid.counts[i];
			}
		}
		this.blocks = total;
		List<Map.Entry<String, Integer>> sorted = new ArrayList<>(named.entrySet());
		sorted.sort((a, b) -> !a.getValue().equals(b.getValue()) ? Integer.compare(b.getValue(), a.getValue()) : a.getKey().compareTo(b.getKey()));
		this.materials = List.copyOf(sorted);
	}

	/** Reads a schematic. Slow for big builds: not for the render thread. */
	public static SchematicVoxels read(Path file) throws IOException {
		if (Files.size(file) > MAX_FILE) {
			throw new IOException("Too big to preview");
		}
		String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
		try (DataInputStream in = new DataInputStream(new BufferedInputStream(limited(new GZIPInputStream(Files.newInputStream(file)))))) {
			if (name.endsWith(".veloschem")) {
				return new SchematicVoxels(velo(in), null);
			}
			Map<?, ?> root = nbtRoot(in);
			if (name.endsWith(".litematic")) {
				return new SchematicVoxels(litematic(root), picture(root));
			}
			return new SchematicVoxels(sponge(root), null);
		} catch (RuntimeException e) {
			throw new IOException("Damaged file", e);
		}
	}

	private static InputStream limited(InputStream in) {
		return new FilterInputStream(in) {
			private long left = MAX_UNPACKED;

			@Override
			public int read() throws IOException {
				int b = super.read();
				count(b < 0 ? 0 : 1);
				return b;
			}

			@Override
			public int read(byte[] b, int off, int len) throws IOException {
				int n = super.read(b, off, len);
				count(Math.max(0, n));
				return n;
			}

			private void count(int n) throws IOException {
				left -= n;
				if (left < 0) {
					throw new IOException("Too big to preview");
				}
			}
		};
	}

	/** The full-size build while it is read: counts every block and keeps one colour per sampled cube. */
	private static final class Grid {
		final int width;
		final int height;
		final int depth;
		final int step;
		final int sx;
		final int sy;
		final int sz;
		final int[] cells;
		String[] names = new String[0];
		int[] counts = new int[0];
		/** Height (y in the full build) of the block each cube took its colour from, so the top one wins. */
		private final int[] from;

		Grid(int width, int height, int depth) throws IOException {
			if (width <= 0 || height <= 0 || depth <= 0 || (long) width * height > MAX_BLOCKS
					|| (long) width * height * depth > MAX_BLOCKS) {
				throw new IOException("Too big to preview");
			}
			this.width = width;
			this.height = height;
			this.depth = depth;
			this.step = Math.max(1, (Math.max(width, Math.max(height, depth)) + MAX_SIDE - 1) / MAX_SIDE);
			this.sx = (width + step - 1) / step;
			this.sy = (height + step - 1) / step;
			this.sz = (depth + step - 1) / step;
			this.cells = new int[sx * sy * sz];
			this.from = new int[cells.length];
		}

		/** Adds names to the palette and returns where they start. */
		int palette(String[] more) {
			int at = names.length;
			names = java.util.Arrays.copyOf(names, at + more.length);
			counts = java.util.Arrays.copyOf(counts, at + more.length);
			System.arraycopy(more, 0, names, at, more.length);
			return at;
		}

		void put(int x, int y, int z, int index, int color) {
			if (color == 0) {
				return;
			}
			counts[index]++;
			int at = (y / step * sz + z / step) * sx + x / step;
			if (cells[at] == 0 || y >= from[at]) {
				cells[at] = color;
				from[at] = y;
			}
		}
	}

	private static int[] colors(String[] names) {
		int[] out = new int[names.length];
		for (int i = 0; i < names.length; i++) {
			out[i] = colorOf(names[i]);
		}
		return out;
	}

	private static Grid velo(DataInputStream in) throws IOException {
		in.readUTF();
		in.readInt();
		string(in);
		in.readLong();
		Grid grid = new Grid(in.readInt(), in.readInt(), in.readInt());
		int entries = in.readInt();
		if (entries < 0 || entries > 100_000) {
			throw new IOException("Damaged file");
		}
		String[] names = new String[entries];
		for (int i = 0; i < entries; i++) {
			names[i] = string(in);
		}
		grid.palette(names);
		int[] colors = colors(names);
		for (int x = 0; x < grid.width; x++) {
			for (int y = 0; y < grid.height; y++) {
				for (int z = 0; z < grid.depth; z++) {
					int index = in.readInt();
					if (index >= 0 && index < entries) {
						grid.put(x, y, z, index, colors[index]);
					}
				}
			}
		}
		return grid;
	}

	private static String string(DataInputStream in) throws IOException {
		int length = in.readInt();
		if (length < 0 || length > 65536) {
			throw new IOException("Damaged file");
		}
		byte[] bytes = new byte[length];
		in.readFully(bytes);
		return new String(bytes, StandardCharsets.UTF_8);
	}

	private static Grid litematic(Map<?, ?> root) throws IOException {
		List<Map<?, ?>> regions = new ArrayList<>();
		List<int[]> boxes = new ArrayList<>();
		int[] min = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE};
		int[] max = {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
		for (Object value : map(root.get("Regions")).values()) {
			Map<?, ?> region = map(value);
			Map<?, ?> position = map(region.get("Position"));
			Map<?, ?> size = map(region.get("Size"));
			int[] box = new int[6];
			String[] axes = {"x", "y", "z"};
			for (int a = 0; a < 3; a++) {
				int p = number(position, axes[a]);
				int s = number(size, axes[a]);
				box[a] = s < 0 ? p + s + 1 : p;
				box[a + 3] = Math.abs(s);
				min[a] = Math.min(min[a], box[a]);
				max[a] = Math.max(max[a], box[a] + box[a + 3]);
			}
			regions.add(region);
			boxes.add(box);
		}
		if (regions.isEmpty()) {
			throw new IOException("No regions");
		}
		Grid grid = new Grid(max[0] - min[0], max[1] - min[1], max[2] - min[2]);
		for (int r = 0; r < regions.size(); r++) {
			Map<?, ?> region = regions.get(r);
			int[] box = boxes.get(r);
			List<?> states = (List<?>) region.get("BlockStatePalette");
			String[] names = new String[states.size()];
			for (int i = 0; i < names.length; i++) {
				Object name = map(states.get(i)).get("Name");
				names[i] = name instanceof String s ? s : "air";
			}
			long[] words = (long[]) region.get("BlockStates");
			int base = grid.palette(names);
			int[] colors = colors(names);
			int bits = Math.max(2, 32 - Integer.numberOfLeadingZeros(Math.max(1, names.length - 1)));
			long mask = (1L << bits) - 1;
			long bit = 0;
			for (int y = 0; y < box[4]; y++) {
				for (int z = 0; z < box[5]; z++) {
					for (int x = 0; x < box[3]; x++, bit += bits) {
						int word = (int) (bit >>> 6);
						int offset = (int) (bit & 63);
						long value = words[word] >>> offset;
						if (offset + bits > 64) {
							value |= words[word + 1] << (64 - offset);
						}
						int id = (int) (value & mask);
						if (id < names.length) {
							grid.put(box[0] - min[0] + x, box[1] - min[1] + y, box[2] - min[2] + z, base + id, colors[id]);
						}
					}
				}
			}
		}
		return grid;
	}

	private static int[] picture(Map<?, ?> root) {
		if (!(root.get("Metadata") instanceof Map<?, ?> meta) || !(meta.get("PreviewImageData") instanceof int[] pixels)) {
			return null;
		}
		int side = (int) Math.sqrt(pixels.length);
		return side > 0 && side <= 1024 && side * side == pixels.length ? pixels : null;
	}

	/** Sponge schematics (WorldEdit), versions 2 and 3. */
	private static Grid sponge(Map<?, ?> root) throws IOException {
		Map<?, ?> body = root.get("Schematic") instanceof Map<?, ?> inner ? inner : root;
		Grid grid = new Grid(number(body, "Width") & 0xFFFF, number(body, "Height") & 0xFFFF, number(body, "Length") & 0xFFFF);
		Map<?, ?> blocks = body.get("Blocks") instanceof Map<?, ?> b ? b : null;
		Map<?, ?> palette = map((blocks != null ? blocks : body).get("Palette"));
		byte[] data = (byte[]) (blocks != null ? blocks.get("Data") : body.get("BlockData"));
		String[] names = new String[palette.size()];
		Map<Integer, Integer> ids = new HashMap<>();
		for (Map.Entry<?, ?> entry : palette.entrySet()) {
			names[ids.size()] = (String) entry.getKey();
			ids.put(((Number) entry.getValue()).intValue(), ids.size());
		}
		grid.palette(names);
		int[] colors = colors(names);
		int at = 0;
		int value = 0;
		int shift = 0;
		for (int y = 0; y < grid.height; y++) {
			for (int z = 0; z < grid.depth; z++) {
				for (int x = 0; x < grid.width; x++) {
					value = 0;
					shift = 0;
					byte read;
					do {
						read = data[at++];
						value |= (read & 0x7F) << shift;
						shift = Math.min(28, shift + 7);
					} while ((read & 0x80) != 0);
					Integer index = ids.get(value);
					if (index != null) {
						grid.put(x, y, z, index, colors[index]);
					}
				}
			}
		}
		return grid;
	}

	// ---- NBT ----

	private static Map<?, ?> map(Object tag) throws IOException {
		if (tag instanceof Map<?, ?> m) {
			return m;
		}
		throw new IOException("Damaged file");
	}

	private static int number(Map<?, ?> of, String key) throws IOException {
		if (of.get(key) instanceof Number n) {
			return n.intValue();
		}
		throw new IOException("Damaged file");
	}

	private static Map<?, ?> nbtRoot(DataInputStream in) throws IOException {
		if (in.readByte() != 10) {
			throw new IOException("Not a schematic");
		}
		in.readUTF();
		return map(tag(in, 10, 0));
	}

	private static int length(DataInputStream in) throws IOException {
		int n = in.readInt();
		if (n < 0 || n > MAX_BLOCKS * 2) {
			throw new IOException("Too big to preview");
		}
		return n;
	}

	private static Object tag(DataInputStream in, int type, int depth) throws IOException {
		if (depth > 64) {
			throw new IOException("Damaged file");
		}
		switch (type) {
			case 1:
				return in.readByte();
			case 2:
				return in.readShort();
			case 3:
				return in.readInt();
			case 4:
				return in.readLong();
			case 5:
				return in.readFloat();
			case 6:
				return in.readDouble();
			case 7: {
				byte[] out = new byte[length(in)];
				in.readFully(out);
				return out;
			}
			case 8:
				return in.readUTF();
			case 9: {
				int of = in.readByte();
				int n = length(in);
				List<Object> out = new ArrayList<>();
				for (int i = 0; i < n && of != 0; i++) {
					out.add(tag(in, of, depth + 1));
				}
				return out;
			}
			case 10: {
				Map<String, Object> out = new LinkedHashMap<>();
				for (int next = in.readByte(); next != 0; next = in.readByte()) {
					String key = in.readUTF();
					out.put(key, tag(in, next, depth + 1));
				}
				return out;
			}
			case 11: {
				int[] out = new int[length(in)];
				for (int i = 0; i < out.length; i++) {
					out[i] = in.readInt();
				}
				return out;
			}
			case 12: {
				long[] out = new long[length(in)];
				for (int i = 0; i < out.length; i++) {
					out[i] = in.readLong();
				}
				return out;
			}
			default:
				throw new IOException("Damaged file");
		}
	}

	// ---- colours (the launcher's table) ----

	/** "minecraft:red_concrete[..]" as "Red concrete". */
	private static String pretty(String state) {
		String name = plain(state).replace('_', ' ');
		return name.isEmpty() ? name : Character.toUpperCase(name.charAt(0)) + name.substring(1);
	}

	private static String plain(String state) {
		int bracket = state.indexOf('[');
		String name = bracket < 0 ? state : state.substring(0, bracket);
		return name.substring(name.indexOf(':') + 1);
	}

	private static final String[] DYED = {"wool", "concrete", "terracotta", "stained_glass", "carpet", "shulker_box", "glazed", "candle",
			"banner", "bed"};
	private static final Object[][] DYES = {
			{"light_blue", 0x3AAFD9}, {"light_gray", 0x8E8E86}, {"white", 0xE6E8E8}, {"orange", 0xF07613}, {"magenta", 0xBE44B4},
			{"yellow", 0xF8C627}, {"lime", 0x70B919}, {"pink", 0xEE8DAC}, {"gray", 0x44494E}, {"cyan", 0x158991}, {"purple", 0x792AAC},
			{"blue", 0x35399D}, {"brown", 0x724728}, {"green", 0x546D1B}, {"red", 0xAA2823}, {"black", 0x1C1C21}};
	/** First match wins: the narrower words come first. Alpha below FF is see-through. */
	private static final Object[][] COLORS = {
			{"water", 0x963769DC}, {"lava", 0xFFE8701C}, {"glass", 0x6EB4DCEB}, {"slime", 0xBE73BE5A}, {"honey", 0xD2E8A228},
			{"redstone", 0xFFBC2218}, {"repeater", 0xFFAA9691}, {"comparator", 0xFFB29891}, {"observer", 0xFF626060},
			{"piston", 0xFFA68C5E}, {"hopper", 0xFF4C4C52}, {"dispenser", 0xFF707070}, {"dropper", 0xFF767676}, {"chest", 0xFFA67430},
			{"barrel", 0xFF8C663A}, {"rail", 0xFF82705A}, {"torch", 0xFFFCCD5A}, {"lantern", 0xFFF4BE5A}, {"grass_block", 0xFF60943C},
			{"leaves", 0xFF3E762E}, {"kelp", 0xFF568232}, {"melon", 0xFF80A82A}, {"pumpkin", 0xFFD67C18}, {"bamboo", 0xFF80A034},
			{"cactus", 0xFF58802C}, {"petal", 0xFFE896C8}, {"flower", 0xFFE8AA5A}, {"deepslate", 0xFF4E4E54}, {"blackstone", 0xFF302A32},
			{"obsidian", 0xFF20162E}, {"netherite", 0xFF423C3E}, {"nether", 0xFF702A2A}, {"end_stone", 0xFFDCE0A4}, {"quartz", 0xFFEAE5DC},
			{"iron", 0xFFD6D6D6}, {"gold", 0xFFF5CE3E}, {"diamond", 0xFF60DCD6}, {"emerald", 0xFF2AC65C}, {"copper", 0xFFC06C50},
			{"prismarine", 0xFF62A296}, {"sandstone", 0xFFD8CA9A}, {"sand", 0xFFDBD0A2}, {"spruce", 0xFF705232}, {"birch", 0xFFC4B27C},
			{"dark_oak", 0xFF462E18}, {"oak", 0xFFA0804E}, {"dirt", 0xFF866042}, {"brick", 0xFF966254}, {"cobble", 0xFF767676},
			{"stone", 0xFF808082}};

	/** ARGB for a block state, 0 for air. */
	static int colorOf(String state) {
		String name = plain(state);
		switch (name) {
			case "air", "cave_air", "void_air", "structure_void", "barrier", "light":
				return 0;
			default:
		}
		for (String kind : DYED) {
			if (name.contains(kind)) {
				for (Object[] dye : DYES) {
					if (name.startsWith((String) dye[0])) {
						return 0xFF000000 | (Integer) dye[1];
					}
				}
				break;
			}
		}
		for (Object[] color : COLORS) {
			if (name.contains((String) color[0])) {
				return (Integer) color[1];
			}
		}
		return 0xFF968C82;
	}
}
