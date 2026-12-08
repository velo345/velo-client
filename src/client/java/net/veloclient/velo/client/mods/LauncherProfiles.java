package net.veloclient.velo.client.mods;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.ZipFile;

/**
 * The launcher's profiles, seen from the running game: they are folders next to this one, each with its name, its
 * Minecraft version and its mods. Switching to one means bringing this game's mods to that set - through LiveSwitch, and
 * only between profiles of the same Minecraft version. Settings, worlds and packs stay this profile's. What this profile
 * had before the first switch is remembered, so there is a way back. Reading jars blocks: call off the render thread.
 */
public final class LauncherProfiles {

	public record Profile(Path folder, String name, String version, boolean current) {
	}

	/** What switching would do. {@code add}: jars this profile does not have yet. */
	public record Plan(List<String> off, List<String> on, List<Path> add, List<String> addNames) {

		public boolean nothing() {
			return off.isEmpty() && on.isEmpty() && add.isEmpty();
		}
	}

	private LauncherProfiles() {
	}

	/** The other profiles and this one; empty outside the Velo launcher. */
	public static List<Profile> list() {
		Path here = FabricLoader.getInstance().getGameDir().toAbsolutePath().normalize();
		Path all = here.getParent();
		List<Profile> out = new ArrayList<>();
		if (all == null || !Files.isRegularFile(here.resolve("instance.json"))) {
			return out;
		}
		try (Stream<Path> folders = Files.list(all)) {
			for (Path folder : folders.toList()) {
				JsonObject info = json(folder.resolve("instance.json"));
				if (info != null && info.has("name") && info.has("mcVersion")) {
					out.add(new Profile(folder, info.get("name").getAsString(), info.get("mcVersion").getAsString(), folder.equals(here)));
				}
			}
		} catch (Exception e) {
			return new ArrayList<>();
		}
		String mine = out.stream().filter(Profile::current).map(Profile::version).findFirst().orElse("");
		out.sort(Comparator.<Profile, Boolean>comparing(p -> !p.current()).thenComparing(p -> !p.version().equals(mine))
				.thenComparing(Profile::name, String.CASE_INSENSITIVE_ORDER));
		return out;
	}

	/** To bring the running mods to {@code target}'s. {@code mods}: what is installed here, as LiveSwitch sees it. */
	public static Plan plan(Profile target, List<LiveSwitchBridge.Entry> mods) {
		Map<String, Path> wanted = new LinkedHashMap<>();
		if (target.current()) {
			JsonObject kept = json(remembered());
			if (kept != null && kept.has("on")) {
				kept.getAsJsonArray("on").forEach(id -> wanted.put(id.getAsString(), null));
			}
		} else {
			jars(target.folder().resolve("mods")).forEach(wanted::put);
		}
		return plan(wanted, mods);
	}

	static Plan plan(Map<String, Path> wanted, List<LiveSwitchBridge.Entry> mods) {
		List<String> off = new ArrayList<>();
		List<String> on = new ArrayList<>();
		Map<String, LiveSwitchBridge.Entry> here = new LinkedHashMap<>();
		mods.forEach(m -> here.put(m.id(), m));
		for (LiveSwitchBridge.Entry mod : mods) {
			if (mod.locked() || mod.library()) {
				continue; // what Velo and the game need stays, and so do libraries other mods may lean on
			}
			if (mod.on() && !wanted.containsKey(mod.id())) {
				off.add(mod.id());
			} else if (!mod.on() && wanted.containsKey(mod.id())) {
				on.add(mod.id());
			}
		}
		List<Path> add = new ArrayList<>();
		List<String> addNames = new ArrayList<>();
		wanted.forEach((id, jar) -> {
			if (jar != null && !here.containsKey(id) && !FabricLoader.getInstance().isModLoaded(id)) {
				add.add(jar);
				addNames.add(id);
			}
		});
		return new Plan(off, on, add, addNames);
	}

	/** The folder name of the launcher profile whose mods are in use, or null while these are this profile's own. */
	public static String using() {
		JsonObject kept = json(remembered());
		return kept != null && kept.has("using") ? kept.get("using").getAsString() : null;
	}

	/** Called when switching away: keeps this profile's own set (from the first time) and notes whose is in use now. */
	public static void remember(List<LiveSwitchBridge.Entry> mods, String using) {
		JsonObject kept = json(remembered());
		if (kept == null) {
			JsonArray on = new JsonArray();
			mods.stream().filter(LiveSwitchBridge.Entry::on).forEach(m -> on.add(m.id()));
			kept = new JsonObject();
			kept.add("on", on);
		}
		kept.addProperty("using", using);
		try {
			Files.createDirectories(remembered().getParent());
			Files.writeString(remembered(), kept.toString(), StandardCharsets.UTF_8);
		} catch (Exception ignored) {
			// no way back from the bar then, but nothing is deleted either: switched off jars are only renamed
		}
	}

	/** After going back. */
	public static void forget() {
		try {
			Files.deleteIfExists(remembered());
		} catch (Exception ignored) {
			// kept: it still describes this profile's own set
		}
	}

	private static Path remembered() {
		return FabricLoader.getInstance().getConfigDir().resolve("velo-client").resolve("own-mods.json");
	}

	// ---- Another profile's mods, as files ----

	/** The launcher keeps these three up to date itself: never switched or removed by hand. */
	private static final java.util.Set<String> LAUNCHERS_OWN = java.util.Set.of("velo-client", "velo-addons", "fabric-api");

	/** One mod file in a mods folder. */
	public record ModFile(Path jar, LiveSwitchBridge.Entry mod) {
	}

	/** Every mod in a folder, switched off ones too. */
	public static List<ModFile> files(Path mods) {
		Map<String, ModFile> out = new LinkedHashMap<>();
		if (!Files.isDirectory(mods)) {
			return new ArrayList<>();
		}
		try (Stream<Path> files = Files.list(mods)) {
			for (Path jar : files.sorted().toList()) {
				String name = jar.getFileName().toString();
				boolean on = name.endsWith(".jar");
				if (!on && !name.endsWith(".jar.disabled")) {
					continue;
				}
				JsonObject info = info(jar);
				if (info == null || !info.has("id")) {
					continue;
				}
				String id = info.get("id").getAsString();
				boolean library = info.has("custom") && info.get("custom").toString().contains("\"library\"");
				var entry = new LiveSwitchBridge.Entry(id, text(info, "name", id), text(info, "version", ""), text(info, "description", ""),
						LAUNCHERS_OWN.contains(id) ? "LOCKED" : on ? "ON" : "OFF", false, List.of(), library, List.of(), List.of(), true);
				// two files of one mod: the switched on one counts
				if (on || !out.containsKey(id)) {
					out.put(id, new ModFile(jar, entry));
				}
			}
		} catch (Exception ignored) {
			// unreadable folder: shows as empty
		}
		return new ArrayList<>(out.values());
	}

	/** Changes when files are added, removed or renamed in the folder. */
	public static long stamp(Path mods) {
		try (Stream<Path> files = Files.list(mods)) {
			return files.mapToLong(f -> f.getFileName().toString().hashCode() * 31L + f.toFile().length()).sum();
		} catch (Exception e) {
			return 0;
		}
	}

	/** Switches a file on or off. Returns an error to show, or null. */
	public static String setOn(Path jar, boolean on) {
		String name = jar.getFileName().toString();
		if (on == name.endsWith(".jar")) {
			return null;
		}
		try {
			Files.move(jar, jar.resolveSibling(on ? name.substring(0, name.length() - ".disabled".length()) : name + ".disabled"));
			return null;
		} catch (Exception e) {
			return "That file is in use - close the game that profile is running in";
		}
	}

	/** Moves a mod file into the profile's backups folder (nothing is deleted). False when it is locked right now. */
	public static boolean remove(Path jar) {
		try {
			Path backups = jar.getParent().resolveSibling("backups").resolve("mods");
			Files.createDirectories(backups);
			Files.move(jar, backups.resolve(jar.getFileName().toString().replace(".disabled", "")), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
			return true;
		} catch (Exception e) {
			return false;
		}
	}

	/** A jar the running game keeps locked (Windows): the launcher moves it out before the next start. */
	public static void removeAtNextStart(Path jar) {
		Path list = FabricLoader.getInstance().getConfigDir().resolve("velo-client").resolve("remove-mods.txt");
		try {
			Files.createDirectories(list.getParent());
			Files.writeString(list, jar.getFileName().toString().replace(".disabled", "") + "\n", StandardCharsets.UTF_8,
					java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
		} catch (Exception ignored) {
			// it stays installed, switched off
		}
	}

	private static String text(JsonObject o, String key, String otherwise) {
		return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : otherwise;
	}

	private static JsonObject info(Path jar) {
		try (ZipFile zip = new ZipFile(jar.toFile())) {
			var entry = zip.getEntry("fabric.mod.json");
			if (entry == null) {
				return null;
			}
			try (InputStream in = zip.getInputStream(entry)) {
				return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
			}
		} catch (Exception e) {
			return null;
		}
	}

	/** Mod id to jar for the jars that are on in a mods folder. */
	private static Map<String, Path> jars(Path folder) {
		Map<String, Path> out = new LinkedHashMap<>();
		if (!Files.isDirectory(folder)) {
			return out;
		}
		try (Stream<Path> files = Files.list(folder)) {
			for (Path jar : files.filter(f -> f.getFileName().toString().endsWith(".jar")).sorted().toList()) {
				try (ZipFile zip = new ZipFile(jar.toFile())) {
					var entry = zip.getEntry("fabric.mod.json");
					if (entry == null) {
						continue;
					}
					try (InputStream in = zip.getInputStream(entry)) {
						JsonObject mod = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
						out.put(mod.get("id").getAsString(), jar);
					}
				} catch (Exception ignored) {
					// not a mod we can read: left out
				}
			}
		} catch (Exception ignored) {
			// unreadable folder: nothing to switch to
		}
		return out;
	}

	private static JsonObject json(Path file) {
		try {
			return Files.isRegularFile(file) ? JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject() : null;
		} catch (Exception e) {
			return null;
		}
	}
}
