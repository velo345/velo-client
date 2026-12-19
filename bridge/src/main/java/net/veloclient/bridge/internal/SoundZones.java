package net.veloclient.bridge.internal;

import com.google.gson.JsonObject;
import net.veloclient.bridge.api.VeloPlayer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Music by area: when a Velo player walks into a zone its music fades in, when they leave it fades out (or the next
 * zone's takes over). Sounds are sound event ids - vanilla ones or your resource pack's (custom music: add an .ogg to
 * your pack under a sound event). Checked twice a second.
 *
 * <pre>
 * sound-zones:
 *   spawn:
 *     world: world
 *     from: [-50, 0, -50]
 *     to: [50, 320, 50]
 *     sound: "minecraft:music_disc.cat"
 *     volume: 0.8
 *     loop: true
 *     priority: 0           # overlapping zones: the higher one wins
 * world-music:              # music for a whole world when no zone applies
 *   world_nether: "minecraft:music.nether.basalt_deltas"
 * </pre>
 */
public final class SoundZones {

	private static final Map<UUID, String> PLAYING = new ConcurrentHashMap<>();
	/** Music an API call started - zones leave it alone until it's stopped. */
	private static final Map<UUID, Boolean> MANUAL = new ConcurrentHashMap<>();

	private SoundZones() {
	}

	/** One configured zone, read from the config once per check instead of once per player. */
	private record Zone(String id, String world, double[] from, double[] to, int priority, String spec) {
		boolean contains(Location l) {
			return inside(l.getX(), from[0], to[0]) && inside(l.getY(), from[1], to[1]) && inside(l.getZ(), from[2], to[2]);
		}
	}

	public static void tick(ConfigurationSection zones, ConfigurationSection worldMusic) {
		if (Players.all().isEmpty()) {
			return;
		}
		List<Zone> parsed = parse(zones);
		Map<String, String> worlds = new HashMap<>();
		if (worldMusic != null) {
			for (String world : worldMusic.getKeys(false)) {
				worlds.put(world, worldMusic.getString(world) + "|0.7|true|world");
			}
		}
		// Nothing configured and nothing still playing (a removed zone's music has to be stopped once): done.
		if (parsed.isEmpty() && worlds.isEmpty() && PLAYING.isEmpty()) {
			return;
		}
		for (VeloPlayer velo : Players.all()) {
			if (MANUAL.containsKey(velo.uuid())) {
				continue;
			}
			Player p = Bukkit.getPlayer(velo.uuid());
			if (p != null) {
				Tasks.forPlayer(p, () -> check(p, parsed, worlds));
			}
		}
	}

	private static List<Zone> parse(ConfigurationSection zones) {
		if (zones == null) {
			return List.of();
		}
		List<Zone> out = new ArrayList<>();
		for (String id : zones.getKeys(false)) {
			ConfigurationSection z = zones.getConfigurationSection(id);
			if (z == null || !z.getBoolean("enabled", true)) {
				continue;
			}
			var a = z.getDoubleList("from");
			var b = z.getDoubleList("to");
			if (a.size() < 3 || b.size() < 3) {
				continue;
			}
			out.add(new Zone(id, z.getString("world", "world"), new double[] {a.get(0), a.get(1), a.get(2)}, new double[] {b.get(0), b.get(1), b.get(2)},
					z.getInt("priority", 0), z.getString("sound", "") + "|" + z.getDouble("volume", 0.8) + "|" + z.getBoolean("loop", true) + "|zone:" + id));
		}
		return out;
	}

	private static void check(Player p, List<Zone> zones, Map<String, String> worlds) {
		Location l = p.getLocation();
		String world = l.getWorld().getName();
		Zone best = null;
		for (Zone z : zones) {
			if ((best == null || z.priority() > best.priority()) && z.world().equals(world) && z.contains(l)) {
				best = z;
			}
		}
		String spec = best != null ? best.spec() : worlds.getOrDefault(world, "");
		String now = PLAYING.getOrDefault(p.getUniqueId(), "");
		if (!spec.equals(now)) {
			if (spec.isEmpty()) {
				PLAYING.remove(p.getUniqueId());
				Protocol.send(p, Protocol.message("music_stop"));
			} else {
				PLAYING.put(p.getUniqueId(), spec);
				String[] s = spec.split("\\|");
				send(p, s[0], Double.parseDouble(s[1]), Boolean.parseBoolean(s[2]));
			}
		}
	}

	private static boolean inside(double v, double a, double b) {
		return v >= Math.min(a, b) && v <= Math.max(a, b) + 1;
	}

	private static void send(Player p, String sound, double volume, boolean loop) {
		JsonObject m = Protocol.message("music");
		m.addProperty("sound", sound);
		m.addProperty("volume", Math.max(0, Math.min(1, volume)));
		m.addProperty("loop", loop);
		Protocol.send(p, m);
	}

	/** API / actions: "sound|volume|loop" or "" to stop (zones take over again). */
	public static void manual(Player p, String spec) {
		if (spec == null || spec.isBlank()) {
			MANUAL.remove(p.getUniqueId());
			PLAYING.remove(p.getUniqueId());
			Protocol.send(p, Protocol.message("music_stop"));
			return;
		}
		String[] s = spec.split("\\|");
		MANUAL.put(p.getUniqueId(), true);
		PLAYING.put(p.getUniqueId(), "manual");
		send(p, s[0], s.length > 1 ? Double.parseDouble(s[1]) : 0.8, s.length <= 2 || Boolean.parseBoolean(s[2]));
	}

	public static void forget(UUID uuid) {
		PLAYING.remove(uuid);
		MANUAL.remove(uuid);
	}

	/** Positions for "/velobridge zone pos1|pos2" while creating a zone. */
	public static final Map<UUID, double[][]> SELECTION = new HashMap<>();
}
