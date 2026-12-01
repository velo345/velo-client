package net.veloclient.velo.client.sound;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Sound Volume's data: a volume (0-200 %) per sound event and per group, applied where the sound engine turns a sound's
 * volume into its gain (SoundVolumeMixin) - so it works for every sound, music and weather included, and never changes
 * how far away a sound can be heard. Only changed values are kept; plain Java, no game classes.
 */
public final class SoundVolumes {

	/** Groups the screen sorts sounds into, by event id. */
	public enum Group {
		WEATHER("Weather"), AMBIENT("Ambient"), MUSIC("Music"), RECORDS("Music discs"), PLAYERS("Players"), MOBS("Mobs & entities"),
		BLOCKS("Blocks"), ITEMS("Items"), UI("Interface"), OTHER("Other");

		public final String label;

		Group(String label) {
			this.label = label;
		}
	}

	public static final int MAX = 200;

	/** Module on (the mixin does nothing while off). */
	private static volatile boolean active;
	/** Percent per event id ("minecraft:weather.rain"); only entries that aren't 100. Copy-on-write. */
	private static volatile Map<String, Integer> sounds = Map.of();
	private static final EnumMap<Group, Integer> GROUPS = new EnumMap<>(Group.class);
	/** True when anything differs from 100 % - the mixin's fast way out. */
	private static volatile boolean changed;
	/** Bumped on every edit (the screen re-filters its "Changed" page). */
	private static int revision;

	private SoundVolumes() {
	}

	public static void setActive(boolean on) {
		active = on;
	}

	public static boolean active() {
		return active;
	}

	/** What the mixin multiplies a sound's volume with (1 = untouched). */
	public static float factor(String id) {
		if (!active || !changed || id == null) {
			return 1f;
		}
		Integer own = sounds.get(id);
		int group = GROUPS.getOrDefault(groupOf(id), 100);
		return (own == null ? 100 : own) * group / 10000f;
	}

	/** The mixin's call: {@code volume} scaled for sound {@code id}. */
	public static float scale(String id, float volume) {
		float f = factor(id);
		if (TOUR) {
			tourLog(id, volume, f);
		}
		return volume * f;
	}

	/** Dev-only (screenshot tour): logs the first scaled play of each sound, to see the engine hook works. */
	public static final boolean TOUR = System.getProperty("velo.screenshotTour") != null;
	private static final java.util.Set<String> TOUR_LOGGED = java.util.concurrent.ConcurrentHashMap.newKeySet();

	public static void tourLog(String id, float volume, float factor) {
		if (factor != 1f && TOUR_LOGGED.add(id)) {
			System.out.println("[Velo tour] sound volume hook: " + id + " volume " + volume + " x " + factor);
		}
	}

	public static boolean anyChange() {
		return changed;
	}

	public static int revision() {
		return revision;
	}

	public static int volume(String id) {
		Integer v = sounds.get(id);
		return v == null ? 100 : v;
	}

	public static void setVolume(String id, int percent) {
		int p = clamp(percent);
		Map<String, Integer> next = new HashMap<>(sounds);
		if (p == 100) {
			next.remove(id);
		} else {
			next.put(id, p);
		}
		sounds = Map.copyOf(next);
		updated();
	}

	public static int groupVolume(Group group) {
		return GROUPS.getOrDefault(group, 100);
	}

	public static synchronized void setGroupVolume(Group group, int percent) {
		int p = clamp(percent);
		if (p == 100) {
			GROUPS.remove(group);
		} else {
			GROUPS.put(group, p);
		}
		updated();
	}

	/** Every sound of {@code group} (and the group itself) back to 100 %. */
	public static synchronized void resetGroup(Group group) {
		Map<String, Integer> next = new HashMap<>(sounds);
		next.keySet().removeIf(id -> groupOf(id) == group);
		sounds = Map.copyOf(next);
		GROUPS.remove(group);
		updated();
	}

	public static synchronized void resetAll() {
		sounds = Map.of();
		GROUPS.clear();
		updated();
	}

	public static int changedCount() {
		return sounds.size();
	}

	public static int changedCount(Group group) {
		int n = 0;
		for (String id : sounds.keySet()) {
			if (groupOf(id) == group) {
				n++;
			}
		}
		return n;
	}

	private static void updated() {
		changed = !sounds.isEmpty() || !GROUPS.isEmpty();
		revision++;
	}

	private static int clamp(int percent) {
		return Math.max(0, Math.min(MAX, percent));
	}

	// ---- Groups & names ----

	public static Group groupOf(String id) {
		String p = id.indexOf(':') >= 0 ? id.substring(id.indexOf(':') + 1) : id;
		if (p.startsWith("weather.") || p.startsWith("entity.lightning_bolt.")) {
			return Group.WEATHER;
		}
		if (p.startsWith("ambient.")) {
			return Group.AMBIENT;
		}
		if (p.startsWith("music_disc.")) {
			return Group.RECORDS;
		}
		if (p.startsWith("music.")) {
			return Group.MUSIC;
		}
		if (p.startsWith("entity.player.")) {
			return Group.PLAYERS;
		}
		if (p.startsWith("entity.")) {
			return Group.MOBS;
		}
		if (p.startsWith("block.")) {
			return Group.BLOCKS;
		}
		if (p.startsWith("item.")) {
			return Group.ITEMS;
		}
		if (p.startsWith("ui.")) {
			return Group.UI;
		}
		return Group.OTHER;
	}

	/** "minecraft:entity.lightning_bolt.thunder" -> "Lightning Bolt - Thunder" (mods get their name in front). */
	public static String friendlyName(String id) {
		int colon = id.indexOf(':');
		String ns = colon < 0 ? "minecraft" : id.substring(0, colon);
		String path = colon < 0 ? id : id.substring(colon + 1);
		String[] parts = path.split("\\.");
		int start = 0;
		if (parts.length > 1 && switch (parts[0]) {
			case "block", "entity", "item", "ambient", "weather", "music", "music_disc", "ui", "event", "enchant", "particle" -> true;
			default -> false;
		}) {
			start = 1;
		}
		StringBuilder sb = new StringBuilder();
		for (int i = start; i < parts.length; i++) {
			if (sb.length() > 0) {
				sb.append(" - ");
			}
			sb.append(words(parts[i]));
		}
		String name = sb.length() == 0 ? words(path) : sb.toString();
		return ns.equals("minecraft") ? name : words(ns) + ": " + name;
	}

	private static String words(String s) {
		StringBuilder sb = new StringBuilder();
		for (String w : s.split("[_/-]")) {
			if (w.isEmpty()) {
				continue;
			}
			if (sb.length() > 0) {
				sb.append(' ');
			}
			sb.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
		}
		return sb.toString();
	}

	// ---- Saving (the module's extraState) ----

	public static synchronized String save() {
		JsonObject root = new JsonObject();
		JsonObject s = new JsonObject();
		sounds.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(e -> s.addProperty(e.getKey(), e.getValue()));
		JsonObject g = new JsonObject();
		GROUPS.forEach((group, v) -> g.addProperty(group.name().toLowerCase(Locale.ROOT), v));
		root.add("sounds", s);
		root.add("groups", g);
		return root.toString();
	}

	public static synchronized void load(String state) {
		Map<String, Integer> next = new HashMap<>();
		GROUPS.clear();
		try {
			JsonObject root = JsonParser.parseString(state).getAsJsonObject();
			if (root.has("sounds")) {
				for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("sounds").entrySet()) {
					int v = clamp(e.getValue().getAsInt());
					if (v != 100) {
						next.put(e.getKey(), v);
					}
				}
			}
			if (root.has("groups")) {
				for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("groups").entrySet()) {
					for (Group group : Group.values()) {
						if (group.name().equalsIgnoreCase(e.getKey())) {
							int v = clamp(e.getValue().getAsInt());
							if (v != 100) {
								GROUPS.put(group, v);
							}
						}
					}
				}
			}
		} catch (RuntimeException ignored) {
			// A broken saved value: start clean.
		}
		sounds = Map.copyOf(next);
		updated();
	}
}
