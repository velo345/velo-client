package net.veloclient.velo.client.redstone;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Turns a paste into server commands, for servers where you're OP in creative (the singleplayer paste writes the world
 * directly instead). Plain Java - block states are their command form ("minecraft:repeater[delay=2,...]"), block entity
 * data is SNBT - so it can be checked offline.
 *
 * <p>Only cells that differ from what's there now are touched. Runs of one state become {@code /fill} (greedy merging
 * along x, then z, then y, at most {@link Options#fillLimit} blocks), everything else {@code /setblock} with every
 * property and the block entity data that fits; data too long for one command goes in afterwards with
 * {@code /data merge block} per key and {@code /data modify block ... append} per list entry (container items), and what
 * still doesn't fit is skipped and counted. No command is longer than {@link #MAX_COMMAND} characters (the client
 * disconnects on longer ones).
 *
 * <p>Order: fragile blocks that are in the way go first, then (with "replace air") what has to become air, top down;
 * then the solid blocks bottom up; then redstone components, then fragile blocks (dust, torches, repeaters, rails,
 * buttons, doors - pairs right after each other, lower half first), then observers, then water and lava. Where the
 * server has {@code strict} (1.21.5+: no neighbour updates, no on-place logic, no drops) clearing and solid blocks use
 * it, so nothing falls or fires while the build is half there; redstone goes in normally so wires connect and
 * components schedule their ticks.
 */
public final class CommandPaste {

	/** The longest command a client may send (without the slash). */
	public static final int MAX_COMMAND = 256;
	/** Vanilla's default fill limit (gamerule commandModificationBlockLimit). */
	public static final int FILL_LIMIT = 32768;

	public static final int CLEAR_FRAGILE = 0;
	public static final int CLEAR = 1;
	public static final int SOLID = 2;
	public static final int COMPONENTS = 3;
	public static final int FRAGILE = 4;
	public static final int OBSERVERS = 5;
	public static final int FLUIDS = 6;
	private static final int PHASES = 7;
	private static final int SKIP = -1;

	/** Block entity data: top-level keys with their SNBT values; a list value also has its entries (else null). */
	public record Data(List<String> keys, List<String> values, List<List<String>> elements) {
		public boolean isEmpty() {
			return keys.isEmpty();
		}
	}

	/** The paste: what should be in each cell and what's there now. Index order x, then y, then z (like {@link Clip}). */
	public static final class Grid {
		public final int sx;
		public final int sy;
		public final int sz;
		/** Wanted state per cell; null = leave the cell alone. */
		public final String[] target;
		/** Wanted block entity data (null = none). */
		public final Data[] data;
		/** What's there now (null = unknown). */
		public final String[] current;
		/** A block entity is there now (a fill over it would wipe it, so it's never filled over by accident). */
		public final boolean[] currentData;

		public Grid(int sx, int sy, int sz) {
			this.sx = sx;
			this.sy = sy;
			this.sz = sz;
			int n = sx * sy * sz;
			target = new String[n];
			data = new Data[n];
			current = new String[n];
			currentData = new boolean[n];
		}

		public int index(int x, int y, int z) {
			return (x * sy + y) * sz + z;
		}
	}

	public static final class Options {
		/** Cells that should be air are cleared (off = air in the paste leaves the world's blocks). */
		public boolean replaceAir;
		/** The server knows {@code setblock ... strict} / {@code fill ... strict}. */
		public boolean strict;
		/** {@code /data} is available (for block entity data too long for {@code /setblock}). */
		public boolean dataCommand = true;
		public int fillLimit = FILL_LIMIT;
		/** World build limits (inclusive). */
		public int minY = -64;
		public int maxY = 319;
	}

	/** The commands in order, plus what they cover. */
	public static final class Plan {
		public final List<String> commands = new ArrayList<>();
		/** The phase of each command (same order). */
		public final List<Integer> phases = new ArrayList<>();
		/** Cells a command changes (for undo). */
		public boolean[] touched;
		public int fills;
		public int setblocks;
		public int dataCommands;
		/** Block entity data parts that didn't fit any command. */
		public int skippedData;
		/** Cells outside the world's height limits. */
		public int outsideWorld;
		/** Cells that can't be placed by command (moving pistons). */
		public int skippedBlocks;
		/** Cells to change. */
		public int changed;

		void add(String command, int phase) {
			commands.add(command);
			phases.add(phase);
		}
	}

	private CommandPaste() {
	}

	// ---- block kinds ----

	private static final Set<String> FLUIDS_IDS = Set.of("water", "lava", "bubble_column");
	private static final Set<String> COMPONENT_IDS = Set.of("piston", "sticky_piston", "dropper", "dispenser", "hopper", "redstone_lamp",
			"note_block", "target", "daylight_detector", "sculk_sensor", "calibrated_sculk_sensor", "crafter", "tnt", "redstone_block",
			"trapped_chest", "lectern", "jukebox");
	private static final Set<String> FRAGILE_IDS = Set.of("redstone_wire", "redstone_torch", "redstone_wall_torch", "torch", "wall_torch",
			"soul_torch", "soul_wall_torch", "copper_torch", "copper_wall_torch", "repeater", "comparator", "lever", "rail", "powered_rail",
			"detector_rail", "activator_rail", "ladder", "vine", "tripwire", "tripwire_hook", "snow", "lantern", "soul_lantern", "scaffolding",
			"cactus", "sugar_cane", "bamboo", "bamboo_sapling", "kelp", "kelp_plant", "seagrass", "tall_seagrass", "lily_pad", "dead_bush",
			"short_grass", "grass", "fern", "tall_grass", "large_fern", "sunflower", "lilac", "rose_bush", "peony", "pitcher_plant",
			"pitcher_crop", "torchflower", "torchflower_crop", "wheat", "carrots", "potatoes", "beetroots", "nether_wart", "cocoa",
			"sweet_berry_bush", "pointed_dripstone", "piston_head", "fire", "soul_fire", "nether_portal", "glow_lichen", "sculk_vein",
			"twisting_vines", "twisting_vines_plant", "weeping_vines", "weeping_vines_plant", "cave_vines", "cave_vines_plant", "hanging_roots",
			"spore_blossom", "small_dripleaf", "big_dripleaf", "big_dripleaf_stem", "frogspawn", "bell", "melon_stem", "pumpkin_stem",
			"attached_melon_stem", "attached_pumpkin_stem", "chorus_plant", "chorus_flower", "brown_mushroom", "red_mushroom",
			"crimson_fungus", "warped_fungus", "crimson_roots", "warped_roots", "nether_sprouts", "dandelion", "poppy", "blue_orchid",
			"allium", "azure_bluet", "oxeye_daisy", "cornflower", "lily_of_the_valley", "wither_rose", "pink_petals", "leaf_litter",
			"wildflowers", "bush", "firefly_bush", "short_dry_grass", "tall_dry_grass", "resin_clump", "cactus_flower", "candle",
			"mangrove_propagule", "open_eyeblossom", "closed_eyeblossom", "pale_hanging_moss", "turtle_egg", "sniffer_egg");
	private static final String[] FRAGILE_SUFFIXES = {"_button", "_pressure_plate", "_door", "_carpet", "_sign", "_banner", "_sapling", "_bed",
			"_candle", "_coral", "_coral_fan", "_wall_fan", "_tulip", "_skull", "_head", "_fungus"};

	/** The id without namespace and properties: "minecraft:repeater[delay=1]" -&gt; "repeater". */
	static String path(String state) {
		int end = state.indexOf('[');
		int brace = state.indexOf('{');
		if (end < 0 || brace >= 0 && brace < end) {
			end = brace;
		}
		String id = end < 0 ? state : state.substring(0, end);
		int colon = id.indexOf(':');
		return colon < 0 ? id : id.substring(colon + 1);
	}

	public static boolean isAir(String state) {
		if (state == null) {
			return false;
		}
		String p = path(state);
		return p.equals("air") || p.equals("cave_air") || p.equals("void_air");
	}

	/** Blocks that need something to stand or hang on (placed after the solid ones, cleared first). */
	public static boolean fragile(String state) {
		String p = path(state);
		if (FRAGILE_IDS.contains(p)) {
			return true;
		}
		for (String suffix : FRAGILE_SUFFIXES) {
			if (p.endsWith(suffix)) {
				return true;
			}
		}
		return false;
	}

	static int phaseOf(String state) {
		String p = path(state);
		if (p.equals("moving_piston")) {
			return SKIP;
		}
		if (FLUIDS_IDS.contains(p)) {
			return FLUIDS;
		}
		if (p.equals("observer")) {
			return OBSERVERS;
		}
		if (fragile(state)) {
			return FRAGILE;
		}
		if (COMPONENT_IDS.contains(p) || p.endsWith("copper_bulb")) {
			return COMPONENTS;
		}
		return SOLID;
	}

	/** Command form of a state: without "minecraft:" (shorter), properties kept. */
	static String shortState(String state) {
		return state.startsWith("minecraft:") ? state.substring("minecraft:".length()) : state;
	}

	private static String prop(String state, String name) {
		int open = state.indexOf('[');
		if (open < 0) {
			return null;
		}
		int close = state.indexOf(']', open);
		for (String part : state.substring(open + 1, close < 0 ? state.length() : close).split(",")) {
			int eq = part.indexOf('=');
			if (eq > 0 && part.substring(0, eq).trim().equals(name)) {
				return part.substring(eq + 1).trim();
			}
		}
		return null;
	}

	/** Doors and tall plants (two blocks high, "half" lower / upper). */
	private static boolean twoTall(String state) {
		String half = prop(state, "half");
		if (!"lower".equals(half) && !"upper".equals(half)) {
			return false;
		}
		String p = path(state);
		return p.endsWith("_door") || p.equals("small_dripleaf") || prop(state, "facing") == null;
	}

	private static int[] facingOffset(String facing) {
		if (facing == null) {
			return null;
		}
		return switch (facing) {
			case "north" -> new int[] {0, 0, -1};
			case "south" -> new int[] {0, 0, 1};
			case "west" -> new int[] {-1, 0, 0};
			case "east" -> new int[] {1, 0, 0};
			default -> null;
		};
	}

	/** Where the second half of a two-block block is (from a door / tall plant's lower half, a bed's foot); null for others. */
	static int[] partner(String state) {
		if (twoTall(state) && "lower".equals(prop(state, "half"))) {
			return new int[] {0, 1, 0};
		}
		if (path(state).endsWith("_bed") && "foot".equals(prop(state, "part"))) {
			return facingOffset(prop(state, "facing"));
		}
		return null;
	}

	/** Where the first half is, seen from a second half (upper half, bed head); null for others. */
	static int[] firstHalf(String state) {
		if (twoTall(state) && "upper".equals(prop(state, "half"))) {
			return new int[] {0, -1, 0};
		}
		if (path(state).endsWith("_bed") && "head".equals(prop(state, "part"))) {
			int[] d = facingOffset(prop(state, "facing"));
			return d == null ? null : new int[] {-d[0], -d[1], -d[2]};
		}
		return null;
	}

	private static boolean isPairMember(String state) {
		return twoTall(state) || path(state).endsWith("_bed");
	}

	// ---- planning ----

	public static Plan plan(Grid g, int ox, int oy, int oz, Options o) {
		int n = g.sx * g.sy * g.sz;
		Plan plan = new Plan();
		plan.touched = new boolean[n];
		int[] place = new int[n]; // phase that places the target here, or SKIP
		int[] clear = new int[n]; // phase that clears the cell first, or SKIP
		boolean[] dataOnly = new boolean[n]; // the state is right, only the block entity data is written
		java.util.Arrays.fill(place, SKIP);
		java.util.Arrays.fill(clear, SKIP);
		for (int x = 0; x < g.sx; x++) {
			for (int y = 0; y < g.sy; y++) {
				for (int z = 0; z < g.sz; z++) {
					int i = g.index(x, y, z);
					String want = g.target[i];
					if (want == null) {
						continue;
					}
					int wy = oy + y;
					if (wy < o.minY || wy > o.maxY) {
						plan.outsideWorld++;
						continue;
					}
					String now = g.current[i];
					boolean wantAir = isAir(want);
					if (wantAir && !o.replaceAir) {
						continue;
					}
					boolean hasData = !wantAir && g.data[i] != null && !g.data[i].isEmpty();
					boolean same = now != null && (now.equals(want) || wantAir && isAir(now));
					if (same && !hasData) {
						continue;
					}
					int phase = wantAir ? CLEAR : phaseOf(want);
					if (phase == SKIP) {
						plan.skippedBlocks++;
						continue;
					}
					if (same) {
						dataOnly[i] = true;
						place[i] = phase;
						plan.touched[i] = true;
						plan.changed++;
						continue;
					}
					plan.touched[i] = true;
					plan.changed++;
					boolean nowAir = now != null && isAir(now);
					if (!nowAir && now != null && fragile(now)) {
						// a fragile block in the way goes first, so nothing it hangs on is changed under it
						clear[i] = CLEAR_FRAGILE;
					}
					if (wantAir) {
						if (clear[i] == SKIP) {
							clear[i] = CLEAR;
						}
					} else {
						place[i] = phase;
					}
				}
			}
		}
		Work w = new Work(g, plan, place, clear, dataOnly, ox, oy, oz, o);
		w.clearPhase(CLEAR_FRAGILE);
		w.clearPhase(CLEAR);
		for (int phase = SOLID; phase < PHASES; phase++) {
			w.placePhase(phase);
		}
		return plan;
	}

	private static final class Work {
		final Grid g;
		final Plan plan;
		final int[] place;
		final int[] clear;
		final boolean[] dataOnly;
		final boolean[] done;
		final int ox;
		final int oy;
		final int oz;
		final Options o;

		Work(Grid g, Plan plan, int[] place, int[] clear, boolean[] dataOnly, int ox, int oy, int oz, Options o) {
			this.g = g;
			this.plan = plan;
			this.place = place;
			this.clear = clear;
			this.dataOnly = dataOnly;
			this.done = new boolean[place.length];
			this.ox = ox;
			this.oy = oy;
			this.oz = oz;
			this.o = o;
		}

		boolean strict(int phase) {
			return o.strict && phase <= SOLID;
		}

		/** What's in the cell once the clearing phases ran. */
		String after(int i) {
			return clear[i] != SKIP ? "minecraft:air" : g.current[i];
		}

		/** A cell that already holds {@code key} and nothing will change: a fill may run over it. */
		boolean free(int i, String key) {
			if (place[i] != SKIP || clear[i] != SKIP || g.currentData[i]) {
				return false;
			}
			String now = g.current[i];
			if (now == null) {
				return false;
			}
			return isAir(key) ? isAir(now) : now.equals(key);
		}

		void clearPhase(int phase) {
			java.util.Arrays.fill(done, false);
			// top down, so what stands on something goes before it
			for (int y = g.sy - 1; y >= 0; y--) {
				for (int z = 0; z < g.sz; z++) {
					for (int x = 0; x < g.sx; x++) {
						int i = g.index(x, y, z);
						if (clear[i] == phase && !done[i]) {
							grow(x, y, z, "minecraft:air", phase, -1, c -> clear[c] == phase);
						}
					}
				}
			}
		}

		void placePhase(int phase) {
			java.util.Arrays.fill(done, false);
			for (int y = 0; y < g.sy; y++) {
				for (int z = 0; z < g.sz; z++) {
					for (int x = 0; x < g.sx; x++) {
						int i = g.index(x, y, z);
						if (place[i] != phase || done[i]) {
							continue;
						}
						String want = g.target[i];
						if (dataOnly[i] || mergeable(i)) {
							if (dataOnly[i]) {
								done[i] = true;
								dataMerge(i, x, y, z, phase);
							} else {
								String key = want;
								grow(x, y, z, key, phase, 1, c -> place[c] == phase && mergeable(c) && key.equals(g.target[c]));
							}
							continue;
						}
						int cx = x;
						int cy = y;
						int cz = z;
						int[] back = firstHalf(want);
						if (back != null && inside(x + back[0], y + back[1], z + back[2])) {
							int j = g.index(x + back[0], y + back[1], z + back[2]);
							if (place[j] == phase && !done[j] && !dataOnly[j]) {
								// the first half comes first; this one follows it as its partner
								cx += back[0];
								cy += back[1];
								cz += back[2];
								i = j;
								want = g.target[j];
							}
						}
						single(i, cx, cy, cz, phase);
						int[] d = partner(want);
						if (d != null) {
							int px = cx + d[0];
							int py = cy + d[1];
							int pz = cz + d[2];
							if (inside(px, py, pz)) {
								int j = g.index(px, py, pz);
								if (place[j] == phase && !done[j]) {
									// the other half right after, so neither half is ever alone for long
									if (dataOnly[j]) {
										done[j] = true;
										dataMerge(j, px, py, pz, phase);
									} else {
										single(j, px, py, pz, phase);
									}
								}
							}
						}
					}
				}
			}
		}

		boolean inside(int x, int y, int z) {
			return x >= 0 && y >= 0 && z >= 0 && x < g.sx && y < g.sy && z < g.sz;
		}

		boolean mergeable(int i) {
			Data d = g.data[i];
			return (d == null || d.isEmpty()) && !isPairMember(g.target[i]);
		}

		/**
		 * The biggest box from (x, y, z) - along x, then z, then y ({@code dy} = 1 up, -1 down) - whose cells are all
		 * {@code wanted} and not done yet, or already hold the state; one command for it.
		 */
		void grow(int x, int y, int z, String key, int phase, int dy, java.util.function.IntPredicate wanted) {
			java.util.function.IntPredicate ok = c -> wanted.test(c) && !done[c] || free(c, key);
			int limit = Math.max(1, o.fillLimit);
			int x1 = x;
			while (x1 + 1 < g.sx && (x1 + 2 - x) <= limit && ok.test(g.index(x1 + 1, y, z))) {
				x1++;
			}
			int lx = x1 - x + 1;
			int z1 = z;
			grow:
			while (z1 + 1 < g.sz && (long) lx * (z1 + 2 - z) <= limit) {
				for (int xx = x; xx <= x1; xx++) {
					if (!ok.test(g.index(xx, y, z1 + 1))) {
						break grow;
					}
				}
				z1++;
			}
			int lz = z1 - z + 1;
			int y1 = y;
			layers:
			while (y1 + dy >= 0 && y1 + dy < g.sy && (long) lx * lz * (Math.abs(y1 + dy - y) + 1) <= limit) {
				for (int xx = x; xx <= x1; xx++) {
					for (int zz = z; zz <= z1; zz++) {
						if (!ok.test(g.index(xx, y1 + dy, zz))) {
							break layers;
						}
					}
				}
				y1 += dy;
			}
			// trim layers / rows at the far ends that only hold cells that are already right
			int ya = Math.min(y, y1);
			int yb = Math.max(y, y1);
			while (yb > ya && !anyWanted(x, x1, yb, yb, z, z1, wanted)) {
				yb--;
			}
			while (ya < yb && !anyWanted(x, x1, ya, ya, z, z1, wanted)) {
				ya++;
			}
			while (z1 > z && !anyWantedZ(x, x1, ya, yb, z1, wanted)) {
				z1--;
			}
			while (x1 > x && !anyWantedX(x1, ya, yb, z, z1, wanted)) {
				x1--;
			}
			for (int xx = x; xx <= x1; xx++) {
				for (int yy = ya; yy <= yb; yy++) {
					for (int zz = z; zz <= z1; zz++) {
						int c = g.index(xx, yy, zz);
						if (wanted.test(c)) {
							done[c] = true;
						}
					}
				}
			}
			String state = shortState(key);
			String suffix = strict(phase) ? " strict" : "";
			if (x1 == x && ya == yb && z1 == z) {
				emit("setblock " + (ox + x) + " " + (oy + ya) + " " + (oz + z) + " " + state + suffix, phase, true);
			} else {
				emit("fill " + (ox + x) + " " + (oy + ya) + " " + (oz + z) + " " + (ox + x1) + " " + (oy + yb) + " " + (oz + z1) + " " + state
						+ suffix, phase, false);
			}
		}

		private boolean anyWanted(int x0, int x1, int y0, int y1, int z0, int z1, java.util.function.IntPredicate wanted) {
			for (int xx = x0; xx <= x1; xx++) {
				for (int yy = y0; yy <= y1; yy++) {
					for (int zz = z0; zz <= z1; zz++) {
						if (wanted.test(g.index(xx, yy, zz)) && !done[g.index(xx, yy, zz)]) {
							return true;
						}
					}
				}
			}
			return false;
		}

		private boolean anyWantedZ(int x0, int x1, int y0, int y1, int z, java.util.function.IntPredicate wanted) {
			return anyWanted(x0, x1, y0, y1, z, z, wanted);
		}

		private boolean anyWantedX(int x, int y0, int y1, int z0, int z1, java.util.function.IntPredicate wanted) {
			return anyWanted(x, x, y0, y1, z0, z1, wanted);
		}

		void emit(String command, int phase, boolean setblock) {
			if (command.length() > MAX_COMMAND) {
				plan.skippedBlocks++;
				return;
			}
			plan.add(command, phase);
			if (setblock) {
				plan.setblocks++;
			} else {
				plan.fills++;
			}
		}

		/** One /setblock with as much of the block entity data as fits, the rest by /data. */
		void single(int i, int x, int y, int z, int phase) {
			done[i] = true;
			String pos = (ox + x) + " " + (oy + y) + " " + (oz + z);
			String head = "setblock " + pos + " " + shortState(g.target[i]);
			String suffix = strict(phase) ? " strict" : "";
			Data d = g.data[i];
			if (d == null || d.isEmpty()) {
				emit(head + suffix, phase, true);
				return;
			}
			List<String> entries = entries(d);
			String all = "{" + String.join(",", entries) + "}";
			if (head.length() + all.length() + suffix.length() <= MAX_COMMAND) {
				emit(head + all + suffix, phase, true);
				return;
			}
			// as many whole keys as fit go with the block, the rest follow
			StringBuilder with = new StringBuilder();
			List<Integer> rest = new ArrayList<>();
			for (int k = 0; k < entries.size(); k++) {
				String e = entries.get(k);
				int extra = (with.length() == 0 ? 2 : 1) + e.length();
				if (head.length() + with.length() + extra + suffix.length() <= MAX_COMMAND) {
					with.append(with.length() == 0 ? "" : ",").append(e);
				} else {
					rest.add(k);
				}
			}
			emit(head + (with.length() == 0 ? "" : "{" + with + "}") + suffix, phase, true);
			for (int k : rest) {
				follow(pos, d, k, entries.get(k), phase);
			}
		}

		/** The state is already right: only the data goes in. */
		void dataMerge(int i, int x, int y, int z, int phase) {
			if (!o.dataCommand) {
				plan.skippedData++;
				return;
			}
			String pos = (ox + x) + " " + (oy + y) + " " + (oz + z);
			Data d = g.data[i];
			List<String> entries = entries(d);
			String head = "data merge block " + pos + " ";
			String all = "{" + String.join(",", entries) + "}";
			if (head.length() + all.length() <= MAX_COMMAND) {
				data(head + all, phase);
				return;
			}
			for (int k = 0; k < entries.size(); k++) {
				follow(pos, d, k, entries.get(k), phase);
			}
		}

		/** One key that didn't fit: by itself, or (a list) emptied and then filled entry by entry. */
		void follow(String pos, Data d, int k, String entry, int phase) {
			if (!o.dataCommand) {
				plan.skippedData++;
				return;
			}
			String merge = "data merge block " + pos + " {" + entry + "}";
			if (merge.length() <= MAX_COMMAND) {
				data(merge, phase);
				return;
			}
			List<String> elements = d.elements().get(k);
			if (elements == null) {
				plan.skippedData++;
				return;
			}
			String key = snbtKey(d.keys().get(k));
			data("data merge block " + pos + " {" + key + ":[]}", phase);
			String append = "data modify block " + pos + " " + pathKey(d.keys().get(k)) + " append value ";
			for (String element : elements) {
				if (append.length() + element.length() <= MAX_COMMAND) {
					data(append + element, phase);
				} else {
					plan.skippedData++;
				}
			}
		}

		void data(String command, int phase) {
			plan.add(command, phase);
			plan.dataCommands++;
		}
	}

	static List<String> entries(Data d) {
		List<String> out = new ArrayList<>(d.keys().size());
		for (int k = 0; k < d.keys().size(); k++) {
			out.add(snbtKey(d.keys().get(k)) + ":" + d.values().get(k));
		}
		return out;
	}

	private static boolean plain(String key, boolean dots) {
		if (key.isEmpty()) {
			return false;
		}
		for (int i = 0; i < key.length(); i++) {
			char c = key.charAt(i);
			boolean ok = c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '_' || c == '-' || c == '+' || dots && c == '.';
			if (!ok) {
				return false;
			}
		}
		return true;
	}

	private static String quote(String key) {
		return "\"" + key.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
	}

	/** A compound key as SNBT writes it. */
	static String snbtKey(String key) {
		return plain(key, true) ? key : quote(key);
	}

	/** A key as an NBT path ("." separates path parts, so it's quoted there). */
	static String pathKey(String key) {
		return plain(key, false) ? key : quote(key);
	}
}
