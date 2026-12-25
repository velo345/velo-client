package net.veloclient.velo.client.gui.shaders;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.MinecraftClient;
import net.veloclient.velo.VeloClient;
import net.veloclient.velo.module.ConfigField;
import net.veloclient.velo.module.Configurable;
import net.veloclient.velo.module.Module;
import net.veloclient.velo.module.ModuleRegistry;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Which shader pack this profile runs: the one last applied in Video Settings &gt; Shader Packs, or none.
 * Kept per profile in {@code <game dir>/config/velo-shaderpack.json} (the launcher clears it when it removes that pack).
 * Never selected = Off. A pack that's gone (removed, renamed, turned off in the launcher) silently means Off, and Off
 * is written back - a missing pack is never loaded.
 *
 * <p>The pack itself runs in the Shader Packs module ({@code shader-packs}, Vulkan builds only): this only drives it
 * through its own settings (its "Pack" choice and on / off), so the runtime stays as it is.
 */
public final class ShaderPackSelection {

	public static final String MODULE_ID = "shader-packs";
	private static final String FILE = "velo-shaderpack.json";

	private ShaderPackSelection() {
	}

	public static Optional<Module> module() {
		return ModuleRegistry.get(MODULE_ID);
	}

	/** True where Velo can run packs itself and no other shader mod owns them. */
	public static boolean available() {
		return module().isPresent() && !net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("iris");
	}

	static Path gameDir() {
		//? if <26.1 {
		return MinecraftClient.getInstance().runDirectory.toPath();
		//?} else {
		/*return MinecraftClient.getInstance().gameDirectory.toPath();
		*///?}
	}

	public static Path folder() {
		return gameDir().resolve("shaderpacks");
	}

	private static Path file() {
		return gameDir().resolve("config").resolve(FILE);
	}

	/** Pack folders and zips, sorted (the same ones the module can load; turned-off ".disabled" files aren't packs). */
	public static List<String> packs() {
		List<String> names = new ArrayList<>();
		Path dir = folder();
		if (Files.isDirectory(dir)) {
			try (Stream<Path> list = Files.list(dir)) {
				list.filter(p -> Files.isDirectory(p) || p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".zip"))
						.map(p -> p.getFileName().toString()).sorted(String.CASE_INSENSITIVE_ORDER).forEach(names::add);
			} catch (Exception e) {
				VeloClient.LOGGER.warn("Shader packs: can't list {}", dir, e);
			}
		}
		return names;
	}

	/** The saved pack, or "" for Off (also when the saved one isn't there any more - then Off is saved). */
	public static String saved() {
		String pack = "";
		try {
			if (Files.exists(file())) {
				JsonObject json = JsonParser.parseString(Files.readString(file(), StandardCharsets.UTF_8)).getAsJsonObject();
				pack = json.has("pack") && !json.get("pack").isJsonNull() ? json.get("pack").getAsString().trim() : "";
			}
		} catch (Exception e) {
			pack = "";
		}
		if (!pack.isEmpty() && !packs().contains(pack)) {
			save("");
			return "";
		}
		return pack;
	}

	static void save(String pack) {
		try {
			JsonObject json = new JsonObject();
			json.addProperty("pack", pack == null ? "" : pack);
			Files.createDirectories(file().getParent());
			Files.writeString(file(), json.toString(), StandardCharsets.UTF_8);
		} catch (Exception e) {
			VeloClient.LOGGER.warn("Shader packs: couldn't save the selection", e);
		}
	}

	/** Runs {@code pack} ("" = Off) and remembers it for this profile. */
	public static void apply(String pack) {
		String p = pack == null ? "" : pack;
		if (!p.isEmpty() && !packs().contains(p)) {
			p = "";
		}
		save(p);
		Optional<Module> m = module();
		if (m.isEmpty()) {
			return;
		}
		Module module = m.get();
		if (p.isEmpty()) {
			if (module.isEnabled()) {
				module.setEnabled(false);
			}
			return;
		}
		boolean wasOn = module.isEnabled();
		boolean changed = !p.equals(current());
		choose(module, p);
		if (!wasOn) {
			module.setEnabled(true);
		} else if (!changed) {
			reload(module);   // the same pack again: read it fresh (it may have been replaced on disk)
		}
	}

	private static boolean restored;

	/** Once, on the first tick - after the module profile was applied (registered after it, so it runs after it). */
	public static void restoreOnFirstTick() {
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (!restored) {
				restored = true;
				restore();
			}
		});
	}

	/** At start: the profile's saved pack runs, or none (never selected / gone = Off). */
	public static void restore() {
		try {
			Optional<Module> m = module();
			if (m.isEmpty()) {
				return;
			}
			String pack = saved();
			if (pack.isEmpty()) {
				if (m.get().isEnabled()) {
					m.get().setEnabled(false);
				}
				return;
			}
			choose(m.get(), pack);
			if (!m.get().isEnabled()) {
				m.get().setEnabled(true);
			}
		} catch (RuntimeException | LinkageError e) {
			VeloClient.LOGGER.warn("Shader packs: couldn't restore the selection", e);
		}
	}

	/** The pack the module has picked ("" = none), from its own "Pack" setting. */
	public static String current() {
		Optional<Module> m = module();
		if (m.isEmpty() || !m.get().isEnabled()) {
			return "";
		}
		for (ConfigField f : fields(m.get())) {
			if (f instanceof ConfigField.ChoiceField c && c.label().equals("Pack")) {
				String v = c.get().get();
				return v == null || v.equals("None") ? "" : v;
			}
		}
		return "";
	}

	/** The module's own status line (running / partial / not running + why / preparing N pipelines). */
	public static String status() {
		Optional<Module> m = module();
		if (m.isEmpty() || !m.get().isEnabled()) {
			return "";
		}
		for (ConfigField f : fields(m.get())) {
			if (f instanceof ConfigField.HeaderField h) {
				return h.label();
			}
		}
		return "";
	}

	private static List<ConfigField> fields(Module module) {
		return module instanceof Configurable c ? c.configFields() : List.of();
	}

	private static void choose(Module module, String pack) {
		for (ConfigField f : fields(module)) {
			if (f instanceof ConfigField.ChoiceField c && c.label().equals("Pack")) {
				c.set().accept(pack);
				return;
			}
		}
	}

	private static void reload(Module module) {
		for (ConfigField f : fields(module)) {
			if (f instanceof ConfigField.ActionButtonField a && a.label().equals("Reload Pack")) {
				a.action().run();
				return;
			}
		}
	}
}
