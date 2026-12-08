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
