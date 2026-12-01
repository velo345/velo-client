package net.veloclient.velo.client.redstone;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Entities of a paste (item frames, paintings, armor stands, minecarts, mobs...) as plain data, placed after every block:
 * where they go relative to the paste corner, turned and mirrored with the paste. Plain Java (SNBT strings) so it can be
 * checked offline; {@link Clip#entity} reads a clip's entity through {@link RmWorld}.
 *
 * <p>Hanging entities (frames, paintings, leash knots) aren't placed by their position but by the block they hang in
 * ({@code block_pos}, older {@code TileX/Y/Z}) and their facing ({@code Facing}, a painting's {@code facing}): both are
 * turned with the paste too, else a turned paste had frames facing the old way and wide paintings a block off.
 */
public final class PasteEntities {

	/** 3D direction ids: down, up, north, south, west, east. */
	private static final int NORTH = 2;
	private static final int SOUTH = 3;
	private static final int WEST = 4;
	private static final int EAST = 5;
	/** Unit vectors of the 3D direction ids. */
	private static final int[][] VECTORS = {{0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}};
	/** Counter-clockwise of each horizontal direction (seen from above): north -&gt; west -&gt; south -&gt; east. */
	private static final int[] CCW = {0, 1, WEST, EAST, SOUTH, NORTH};

	private static boolean onEdge(double v) {
		double frac = v - Math.floor(v);
		return frac < 0.01 || frac > 0.99;
	}

	/** One entity, relative to the paste corner. */
	public static final class Entity {
		public final String id;
		/** Top-level NBT keys with their SNBT values (without "id"). */
		public final Map<String, String> nbt;
		public final double x;
		public final double y;
		public final double z;
		public final float yaw;
		/** A hanging entity (frame, painting, leash knot): placed by the block it hangs in, not by its position. */
		public final boolean hanging;
		/** Its facing as a 3D direction id, or null. */
		public final Integer facing;

		public Entity(String id, Map<String, String> nbt, double x, double y, double z, float yaw, boolean hanging, Integer facing) {
			this.id = id;
			this.nbt = nbt;
			this.x = x;
			this.y = y;
			this.z = z;
			this.yaw = yaw;
			this.hanging = hanging;
			this.facing = facing;
		}

		/**
		 * The block it hangs in (relative), from its middle and facing the way the game puts it there: the middle sits
		 * 0.46875 off the block's centre against the facing, and half a block further along the wall (counter-clockwise of
		 * the facing) / up for even painting sizes. Null for other entities.
		 */
		public int[] anchor() {
			if (!hanging) {
				return null;
			}
			double[] p = {x, y, z};
			int[] d = facing == null ? null : VECTORS[facing];
			if (d != null) {
				for (int a = 0; a < 3; a++) {
					p[a] += d[a] * 0.46875;
				}
				if (facing >= NORTH) {
					int[] ccw = VECTORS[CCW[facing]];
					int axis = ccw[0] != 0 ? 0 : 2;
					if (onEdge(p[axis])) {
						p[axis] -= 0.5 * ccw[axis];
					}
					if (onEdge(p[1])) {
						p[1] -= 0.5;
					}
				}
			}
			return new int[] {(int) Math.floor(p[0] + 1e-6), (int) Math.floor(p[1] + 1e-6), (int) Math.floor(p[2] + 1e-6)};
		}
	}

	private PasteEntities() {
	}

	/** From NBT read as text, at x/y/z relative to the clip corner (its stored Pos says where that corner was). */
	public static Entity fromNbt(String id, Map<String, String> nbt, double x, double y, double z, float yaw) {
		boolean hanging = nbt.containsKey("block_pos") || nbt.containsKey("TileX");
		Integer facing = null;
		if (nbt.containsKey("Facing")) {
			facing = number(nbt.get("Facing"));
		} else if (nbt.containsKey("facing")) {
			Integer f2 = number(nbt.get("facing"));
			// 2D ids: south, west, north, east
			facing = f2 == null ? null : switch (f2) {
				case 0 -> SOUTH;
				case 1 -> WEST;
				case 2 -> NORTH;
				default -> EAST;
			};
		}
		if (hanging && facing != null) {
			int[] stored = storedAnchor(nbt);
			double[] pos = doubles(nbt.get("Pos"));
			if (stored != null && pos != null && pos.length == 3) {
				// the block it hangs in, relative (Pos minus the relative position is where the clip's corner was)
				double[] rel = {x, y, z};
				int[] anchor = new int[3];
				for (int a = 0; a < 3; a++) {
					anchor[a] = stored[a] - (int) Math.round(pos[a] - rel[a]);
				}
				if (Math.abs(anchor[0] + 0.5 - x) <= 3 && Math.abs(anchor[1] + 0.5 - y) <= 3 && Math.abs(anchor[2] + 0.5 - z) <= 3) {
					// its exact middle, the way the game puts it (half a block along the wall / up for even painting sizes)
					double[] c = {anchor[0] + 0.5, anchor[1] + 0.5, anchor[2] + 0.5};
					int[] d = VECTORS[facing];
					for (int a = 0; a < 3; a++) {
						c[a] -= d[a] * 0.46875;
					}
					int[] size = "minecraft:painting".equals(id) || "painting".equals(id) ? paintingSize(nbt.get("variant")) : new int[] {1, 1};
					if (facing >= NORTH && size[0] % 2 == 0) {
						int[] ccw = VECTORS[CCW[facing]];
						c[0] += ccw[0] * 0.5;
						c[2] += ccw[2] * 0.5;
					}
					if (facing >= NORTH && size[1] % 2 == 0) {
						c[1] += 0.5;
					}
					x = c[0];
					y = c[1];
					z = c[2];
				}
			}
		}
		return new Entity(id, nbt, x, y, z, yaw, hanging, facing);
	}

	/** Mirrored east-west (if asked), then turned {@code turns} times clockwise seen from above, in a clip of sx by sz. */
	public static Entity transformed(Entity e, int sx, int sz, int turns, boolean mirror) {
		turns = ((turns % 4) + 4) % 4;
		double x = e.x;
		float yaw = e.yaw;
		if (mirror) {
			x = sx - x;
			yaw = -yaw;
		}
		double[] p = turn(x, e.z, sx, sz, turns);
		Integer facing = e.facing;
		if (facing != null && facing >= NORTH) {
			int f = facing;
			if (mirror) {
				f = f == EAST ? WEST : f == WEST ? EAST : f;
			}
			for (int t = 0; t < turns; t++) {
				f = switch (f) {
					case NORTH -> EAST;
					case EAST -> SOUTH;
					case SOUTH -> WEST;
					default -> NORTH;
				};
			}
			facing = f;
		}
		return new Entity(e.id, e.nbt, p[0], e.y, p[1], yaw + 90f * turns, e.hanging, facing);
	}

	private static double[] turn(double x, double z, int sx, int sz, int turns) {
		return switch (turns) {
			case 1 -> new double[] {sz - z, x};
			case 2 -> new double[] {sx - x, sz - z};
			case 3 -> new double[] {z, sx - x};
			default -> new double[] {x, z};
		};
	}

	/** Where it goes in the world: a hanging entity at the middle of its block (the game takes the block from there). */
	public static double[] spawnPos(Entity e, int x0, int y0, int z0) {
		int[] anchor = e.anchor();
		if (anchor != null) {
			return new double[] {x0 + anchor[0] + 0.5, y0 + anchor[1] + 0.5, z0 + anchor[2] + 0.5};
		}
		return new double[] {x0 + e.x, y0 + e.y, z0 + e.z};
	}

	/**
	 * Its NBT placed at the paste: Pos, Rotation, hanging block and facing moved / turned, no UUID (a fresh one each
	 * time, never a clash), riders left out; {@code tag} (if not null) is added to its Tags so the paste can be undone.
	 */
	public static Map<String, String> placedNbt(Entity e, int x0, int y0, int z0, String tag) {
		Map<String, String> out = new LinkedHashMap<>(e.nbt);
		double[] at = spawnPos(e, x0, y0, z0);
		out.put("Pos", "[" + num(at[0]) + "d," + num(at[1]) + "d," + num(at[2]) + "d]");
		double[] rotation = doubles(e.nbt.get("Rotation"));
		float pitch = rotation != null && rotation.length > 1 ? (float) rotation[1] : 0f;
		out.put("Rotation", "[" + num(e.yaw) + "f," + num(pitch) + "f]");
		out.remove("UUID");
		out.remove("Passengers");
		out.remove("Motion");
		int[] anchor = e.anchor();
		if (anchor != null) {
			int ax = x0 + anchor[0];
			int ay = y0 + anchor[1];
			int az = z0 + anchor[2];
			if (out.containsKey("block_pos")) {
				out.put("block_pos", "[I;" + ax + "," + ay + "," + az + "]");
			}
			if (out.containsKey("TileX")) {
				out.put("TileX", String.valueOf(ax));
				out.put("TileY", String.valueOf(ay));
				out.put("TileZ", String.valueOf(az));
			}
		}
		if (e.facing != null) {
			if (out.containsKey("Facing")) {
				out.put("Facing", e.facing + "b");
			} else if (out.containsKey("facing")) {
				int f2 = switch (e.facing) {
					case SOUTH -> 0;
					case WEST -> 1;
					case NORTH -> 2;
					default -> 3;
				};
				out.put("facing", f2 + "b");
			}
		}
		if (tag != null) {
			String tags = out.get("Tags");
			String entry = "\"" + tag + "\"";
			out.put("Tags", tags == null || tags.replace(" ", "").equals("[]") ? "[" + entry + "]"
					: tags.substring(0, tags.lastIndexOf(']')) + "," + entry + "]");
		}
		return out;
	}

	/** The whole compound as SNBT (with its id), for spawning it in singleplayer. */
	public static String snbt(Entity e, Map<String, String> nbt) {
		StringBuilder out = new StringBuilder("{");
		if (e.id != null) {
			out.append("id:\"").append(e.id).append('"');
		}
		for (Map.Entry<String, String> entry : nbt.entrySet()) {
			if (out.length() > 1) {
				out.append(',');
			}
			out.append(CommandPaste.snbtKey(entry.getKey())).append(':').append(entry.getValue());
		}
		return out.append('}').toString();
	}

	/** Runtime state that a fresh entity sets itself (left out so the command stays short). */
	private static final java.util.Set<String> RUNTIME = java.util.Set.of("Motion", "UUID", "Passengers", "Air", "FallDistance", "fall_distance",
			"Fire", "OnGround", "PortalCooldown", "HurtTime", "HurtByTimestamp", "DeathTime", "AbsorptionAmount", "FallFlying", "Brain",
			"attributes", "Attributes", "last_hurt_by_mob", "last_hurt_by_player", "last_hurt_by_player_memory_time", "ticks_since_last_hurt_by_mob");
	/** Keys that must come with the summon itself (a hanging entity without its block and facing is refused). */
	private static final java.util.List<String> FIRST = java.util.List.of("Pos", "block_pos", "TileX", "TileY", "TileZ", "Facing", "facing",
			"variant", "Rotation", "Tags");

	/** Commands for one entity: the summon, and any data that didn't fit in it. */
	public record Summon(java.util.List<String> commands, int skipped) {
	}

	/** {@code /summon} for it at the paste (null when it has no id or even the bare summon would be too long). */
	public static String summon(Entity e, int x0, int y0, int z0, String tag) {
		Summon s = summon(e, x0, y0, z0, tag, null);
		return s == null ? null : s.commands().get(0);
	}

	/**
	 * {@code /summon} for it at the paste, with as much of its data as fits; the rest goes in by {@code /data merge entity}
	 * on {@code unique} (a tag only this entity gets, removed again at the end). Null when it can't be summoned at all.
	 */
	public static Summon summon(Entity e, int x0, int y0, int z0, String tag, String unique) {
		if (e.id == null) {
			return null;
		}
		Map<String, String> nbt = placedNbt(e, x0, y0, z0, tag);
		nbt.keySet().removeAll(RUNTIME);
		if (!e.hanging) {
			nbt.remove("Pos"); // the command's position; a hanging entity needs it in its data too (checked against its block)
		}
		double[] at = spawnPos(e, x0, y0, z0);
		String id = e.id.startsWith("minecraft:") ? e.id.substring("minecraft:".length()) : e.id;
		String head = "summon " + id + " " + num(at[0]) + " " + num(at[1]) + " " + num(at[2]) + " ";
		java.util.List<String> keys = new java.util.ArrayList<>();
		for (String k : FIRST) {
			if (nbt.containsKey(k)) {
				keys.add(k);
			}
		}
		for (String k : nbt.keySet()) {
			if (!keys.contains(k)) {
				keys.add(k);
			}
		}
		if (unique != null) {
			String tags = nbt.get("Tags");
			nbt.put("Tags", tags == null ? "[\"" + unique + "\"]" : tags.substring(0, tags.lastIndexOf(']')) + ",\"" + unique + "\"]");
			if (!keys.contains("Tags")) {
				keys.add(0, "Tags");
			}
		}
		StringBuilder data = new StringBuilder();
		java.util.List<String> rest = new java.util.ArrayList<>();
		for (String k : keys) {
			String entry = CommandPaste.snbtKey(k) + ":" + nbt.get(k);
			boolean must = FIRST.contains(k);
			if (head.length() + data.length() + entry.length() + 3 <= CommandPaste.MAX_COMMAND) {
				data.append(data.length() == 0 ? "" : ",").append(entry);
			} else if (must) {
				return null;
			} else {
				rest.add(entry);
			}
		}
		java.util.List<String> commands = new java.util.ArrayList<>();
		commands.add(head + "{" + data + "}");
		int skipped = 0;
		if (!rest.isEmpty() && unique != null) {
			String target = "@e[tag=" + unique + ",limit=1]";
			for (String entry : rest) {
				String merge = "data merge entity " + target + " {" + entry + "}";
				if (merge.length() <= CommandPaste.MAX_COMMAND) {
					commands.add(merge);
				} else {
					skipped++;
				}
			}
			commands.add("tag " + target + " remove " + unique);
		} else {
			skipped += rest.size();
		}
		if (unique != null && rest.isEmpty()) {
			// nothing followed: the summon doesn't need the extra tag
			String first = commands.get(0);
			commands.set(0, first.replace(",\"" + unique + "\"", ""));
		}
		return new Summon(commands, skipped);
	}

	// ---- SNBT bits ----

	/** Vanilla paintings {width, height} (custom variants: 1 x 1, then the position decides). */
	private static final Map<String, int[]> PAINTINGS = new java.util.HashMap<>();

	static {
		String[][] sizes = {{"pool,courbet,sea,sunset,creebet", "2,1"}, {"wanderer,graham,prairie_ride", "1,2"},
				{"match,bust,stage,void,skull_and_roses,wither,earth,wind,water,fire,baroque,humble", "2,2"},
				{"fighters,changing,finding,lowmist,passage", "4,2"}, {"skeleton,donkey_kong", "4,3"},
				{"pointer,pigscene,burning_skull,unpacked,orb", "4,4"}, {"backyard,pond", "3,4"},
				{"bouquet,cavebird,cotan,endboss,fern,owlemons,sunflowers,tides,dennis", "3,3"}};
		for (String[] row : sizes) {
			String[] wh = row[1].split(",");
			for (String name : row[0].split(",")) {
				PAINTINGS.put(name, new int[] {Integer.parseInt(wh[0]), Integer.parseInt(wh[1])});
			}
		}
	}

	private static int[] paintingSize(String variant) {
		if (variant == null) {
			return new int[] {1, 1};
		}
		String v = variant.replace("\"", "").replace("'", "");
		v = v.startsWith("minecraft:") ? v.substring("minecraft:".length()) : v;
		return PAINTINGS.getOrDefault(v, new int[] {1, 1});
	}

	private static int[] storedAnchor(Map<String, String> nbt) {
		String pos = nbt.get("block_pos");
		if (pos != null) {
			String[] parts = pos.replace("[I;", "").replace("[", "").replace("]", "").split(",");
			if (parts.length != 3) {
				return null;
			}
			try {
				return new int[] {Integer.parseInt(parts[0].trim()), Integer.parseInt(parts[1].trim()), Integer.parseInt(parts[2].trim())};
			} catch (NumberFormatException e) {
				return null;
			}
		}
		Integer x = number(nbt.get("TileX"));
		Integer y = number(nbt.get("TileY"));
		Integer z = number(nbt.get("TileZ"));
		return x == null || y == null || z == null ? null : new int[] {x, y, z};
	}

	private static Integer number(String value) {
		if (value == null) {
			return null;
		}
		String v = value.trim().replaceAll("[bBsSlL]$", "");
		try {
			return Integer.parseInt(v);
		} catch (NumberFormatException e) {
			return null;
		}
	}

	private static double[] doubles(String list) {
		if (list == null || !list.startsWith("[")) {
			return null;
		}
		String[] parts = list.substring(1, list.length() - 1).split(",");
		double[] out = new double[parts.length];
		try {
			for (int i = 0; i < parts.length; i++) {
				out[i] = Double.parseDouble(parts[i].trim().replaceAll("[dDfF]$", ""));
			}
		} catch (NumberFormatException e) {
			return null;
		}
		return out;
	}

	private static String num(double v) {
		String s = String.format(Locale.ROOT, "%.4f", v);
		s = s.replaceAll("0+$", "");
		return s.endsWith(".") ? s + "0" : s;
	}
}
