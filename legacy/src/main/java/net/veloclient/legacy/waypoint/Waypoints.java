package net.veloclient.legacy.waypoint;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.options.ServerListEntry;
import net.minecraft.world.World;
import net.veloclient.legacy.Json;
import net.veloclient.legacy.VeloLegacy;
import net.veloclient.legacy.VeloPaths;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** The waypoints of every world, in the same file the modern client uses ({@code config/waypoints-v2.json}). */
public final class Waypoints {

	public static final int[] PALETTE = {0xFFE5484D, 0xFFF76B15, 0xFFFFC53D, 0xFF46A758, 0xFF12A594, 0xFF0090FF,
			0xFF3E63DD, 0xFF8E4EC6, 0xFFD6409F, 0xFFFFFFFF, 0xFF8B8D98, 0xFF8D6A4F};
	public static final String LATEST_DEATH = "Latest Death";
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	private static final List<Waypoint> ALL = new ArrayList<>();
	private static final List<Waypoint> HERE = new ArrayList<>();
	private static JsonObject root = new JsonObject();
	private static long fileTime = -1;
	private static long checkedAt;
	private static boolean broken;
	private static int version;

	private static World keyWorld;
	private static String worldKey;
	private static String worldLabel;
	private static String dimension;
	private static int hereVersion = -1;
	private static World hereWorld;

	private Waypoints() {
	}

	private static Path file() {
		return VeloPaths.config().resolve("waypoints-v2.json");
	}

	/** Reads the file again when it changed on disk (looked at no more than every two seconds). */
	private static void refresh() {
		long now = System.currentTimeMillis();
		if (now - checkedAt < 2000) {
			return;
		}
		checkedAt = now;
		Path f = file();
		long time;
		try {
			time = Files.exists(f) ? Files.getLastModifiedTime(f).toMillis() : 0;
		} catch (IOException e) {
			return;
		}
		if (time == fileTime) {
			return;
		}
		fileTime = time;
		JsonObject read = Json.read(f);
		broken = read == null && time != 0;
		root = read == null ? new JsonObject() : read;
		ALL.clear();
		JsonElement list = root.get("waypoints");
		if (list != null && list.isJsonArray()) {
			for (JsonElement e : list.getAsJsonArray()) {
				try {
					ALL.add(new Waypoint(e.getAsJsonObject()));
				} catch (RuntimeException ex) {
					VeloLegacy.LOGGER.warn("Velo: skipped an unreadable waypoint");
					broken = true;
				}
			}
		}
		version++;
	}

	private static void save() {
		version++;
		Path f = file();
		try {
			Files.createDirectories(f.getParent());
			if (broken && Files.exists(f)) {
				// never lose what we couldn't read
				Files.copy(f, f.resolveSibling("waypoints-v2.broken-" + System.currentTimeMillis() + ".json"));
				broken = false;
			}
			JsonArray list = new JsonArray();
			for (Waypoint w : ALL) {
				list.add(w.toJson());
			}
			root.add("waypoints", list);
			Path tmp = f.resolveSibling(f.getFileName() + ".tmp");
			Files.write(tmp, GSON.toJson(root).getBytes(StandardCharsets.UTF_8));
			Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			fileTime = Files.getLastModifiedTime(f).toMillis();
		} catch (IOException e) {
			VeloLegacy.LOGGER.warn("Velo: waypoints couldn't be saved", e);
		}
	}

	// ---------------------------------------------------------------- where we are

	private static void context() {
		Minecraft mc = Minecraft.getInstance();
		if (mc.world == keyWorld && worldKey != null) {
			return;
		}
		keyWorld = mc.world;
		if (mc.world == null) {
			worldKey = null;
			dimension = null;
			return;
		}
		int dim = mc.world.dimension.getId();
		dimension = dim == 0 ? "minecraft:overworld" : dim == -1 ? "minecraft:the_nether" : dim == 1 ? "minecraft:the_end" : "minecraft:dim_" + dim;
		if (mc.isIntegratedServerRunning() && mc.getServer() != null) {
			String save = mc.getServer().getWorldName();
			worldKey = "sp:" + save;
			worldLabel = save + " (Singleplayer)";
			return;
		}
		ServerListEntry server = mc.getCurrentServerEntry();
		if (mc.isConnectedToRealms()) {
			String name = server == null || server.name == null ? "Realm" : server.name;
			worldKey = "realm:" + name;
			worldLabel = name + " (Realm)";
			return;
		}
		String address = server == null ? null : server.ip;
		if (address == null && mc.getNetworkHandler() != null) {
			SocketAddress to = mc.getNetworkHandler().getConnection().getAddress();
			if (to instanceof InetSocketAddress inet) {
				address = inet.getHostString() + ":" + inet.getPort();
			}
		}
		address = address == null ? "unknown" : normalizeAddress(address);
		worldKey = "mp:" + address;
		worldLabel = server != null && server.name != null && !server.name.isBlank() ? server.name + " (" + address + ")" : address;
	}

	static String normalizeAddress(String address) {
		String a = address.strip().toLowerCase(Locale.ROOT);
		a = trimDots(a);
		if (a.endsWith(":25565")) {
			a = a.substring(0, a.length() - 6);
		}
		return trimDots(a);
	}

	private static String trimDots(String a) {
		while (a.endsWith(".")) {
			a = a.substring(0, a.length() - 1);
		}
		return a;
	}

	/** The world's key ({@code sp:}, {@code mp:} or {@code realm:}), null outside a world. */
	public static String worldKey() {
		context();
		return worldKey;
	}

	public static String dimension() {
		context();
		return dimension;
	}

	public static String label(String world) {
		JsonElement names = root.get("worldNames");
		if (names != null && names.isJsonObject()) {
			String n = Json.string(names.getAsJsonObject(), world);
			if (n != null) {
				return n;
			}
		}
		if (world.equals(worldKey)) {
			return worldLabel;
		}
		int colon = world.indexOf(':');
		return colon < 0 ? world : world.substring(colon + 1);
	}

	public static String dimensionName(String dimension) {
		return switch (dimension) {
			case "minecraft:overworld" -> "Overworld";
			case "minecraft:the_nether" -> "Nether";
			case "minecraft:the_end" -> "End";
			default -> dimension.substring(dimension.indexOf(':') + 1);
		};
	}

	// ---------------------------------------------------------------- reading

	public static List<Waypoint> all() {
		refresh();
		return ALL;
	}

	/** Changes whenever the list does. */
	public static int version() {
		refresh();
		return version;
	}

	/** The switched-on waypoints of this world and dimension (cached: fine to call every frame). */
	public static List<Waypoint> here() {
		refresh();
		context();
		if (hereVersion != version || hereWorld != keyWorld) {
			hereVersion = version;
			hereWorld = keyWorld;
			HERE.clear();
			for (Waypoint w : ALL) {
				if (w.enabled && w.world.equals(worldKey) && w.dimension.equals(dimension)) {
					HERE.add(w);
				}
			}
		}
		return HERE;
	}

	// ---------------------------------------------------------------- changing

	private static void rememberWorld(String world) {
		if (!world.equals(worldKey)) {
			return;
		}
		JsonElement names = root.get("worldNames");
		if (names == null || !names.isJsonObject()) {
			names = new JsonObject();
			root.add("worldNames", names);
		}
		names.getAsJsonObject().addProperty(world, worldLabel);
	}

	private static int count(String world, boolean withDeaths) {
		int n = 0;
		for (Waypoint w : ALL) {
			if (w.world.equals(world) && (withDeaths || !w.death)) {
				n++;
			}
		}
		return n;
	}

	/** A new waypoint at these block coordinates, not saved yet (the edit screen saves it). */
	public static Waypoint draft(int bx, int by, int bz) {
		refresh();
		context();
		Waypoint w = new Waypoint();
		w.world = worldKey;
		w.dimension = dimension;
		w.x = bx + 0.5;
		w.y = by;
		w.z = bz + 0.5;
		w.name = "Waypoint " + (count(worldKey, false) + 1);
		w.color = PALETTE[count(worldKey, true) % PALETTE.length];
		return w;
	}

	public static Waypoint draftHere() {
		Minecraft mc = Minecraft.getInstance();
		return draft((int) Math.floor(mc.player.x), (int) Math.floor(mc.player.y), (int) Math.floor(mc.player.z));
	}

	/** Adds the waypoint, or saves the changes made to it. */
	public static void put(Waypoint w) {
		refresh();
		boolean found = false;
		for (int i = 0; i < ALL.size(); i++) {
			if (ALL.get(i).id.equals(w.id)) {
				ALL.set(i, w);
				found = true;
				break;
			}
		}
		if (!found) {
			ALL.add(w);
		}
		rememberWorld(w.world);
		save();
	}

	public static void remove(Waypoint w) {
		refresh();
		ALL.removeIf(o -> o.id.equals(w.id));
		save();
	}

	public static void deleteDeaths(String world) {
		refresh();
		if (ALL.removeIf(w -> w.death && w.world.equals(world))) {
			save();
		}
	}

	public static void recordDeath() {
		refresh();
		context();
		if (worldKey == null) {
			return;
		}
		SimpleDateFormat time = new SimpleDateFormat("MMM d, HH:mm", Locale.ROOT);
		for (Waypoint w : ALL) {
			if (w.death && w.world.equals(worldKey) && w.name.equals(LATEST_DEATH)) {
				w.name = "Death - " + time.format(new Date(w.created));
			}
		}
		Waypoint w = draftHere();
		w.name = LATEST_DEATH;
		w.color = 0xFFE5484D;
		w.icon = "skull";
		w.death = true;
		put(w);
	}
}
