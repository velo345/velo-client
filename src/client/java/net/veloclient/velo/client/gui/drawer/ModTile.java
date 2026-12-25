package net.veloclient.velo.client.gui.drawer;

import net.veloclient.velo.client.util.ClientCompat;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.veloclient.velo.client.mods.ModConfigs;
import net.veloclient.velo.module.ConfigField;
import net.veloclient.velo.module.Configurable;
import net.veloclient.velo.module.Module;
import net.veloclient.velo.module.ModuleCategory;
import net.veloclient.velo.module.SafetyTag;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipFile;

/**
 * One of the player's own mods shown as a module card in the drawer's "Mods" category: the switch renames its jar (applies
 * on the next start), its page opens the mod's settings screen. Not registered as a module: profiles don't know it.
 */
final class ModTile implements Module, Configurable {

	private static final String RESTART = "Applies after a restart.";
	private static List<Module> tiles;

	/** Null for a mod that was already switched off when the game started (it isn't loaded). */
	final ModConfigs.Mod mod;
	private final String id, name, description;
	/** The switched-off jar of a mod that isn't loaded. */
	private final Path off;
	private boolean offEnabled;

	private ModTile(ModConfigs.Mod mod, String id, String name, String description, Path off) {
		this.mod = mod;
		this.id = "mod:" + id;
		this.name = name;
		this.description = description;
		this.off = off;
	}

	/** The mods in the mods folder, Velo's own parts and libraries left out. Read once per game start. */
	static List<Module> all() {
		if (tiles != null) {
			return tiles;
		}
		List<ModTile> out = new ArrayList<>();
		for (ModConfigs.Mod m : ModConfigs.mods()) {
			if (m.jar() != null && !m.core() && !m.library()) {
				out.add(new ModTile(m, m.id(), m.name(), m.description(), null));
			}
		}
		Path dir = FabricLoader.getInstance().getGameDir().resolve("mods");
		if (Files.isDirectory(dir)) {
			try (var files = Files.newDirectoryStream(dir, "*.jar.disabled")) {
				for (Path file : files) {
					ModTile tile = disabled(file);
					if (tile != null) {
						out.add(tile);
					}
				}
			} catch (Exception e) {
				// no list of switched-off mods then; the loaded ones still show
			}
		}
		out.sort(java.util.Comparator.comparing(t -> t.name.toLowerCase(java.util.Locale.ROOT)));
		return tiles = List.copyOf(out);
	}

	private static ModTile disabled(Path file) {
		try (ZipFile zip = new ZipFile(file.toFile())) {
			var entry = zip.getEntry("fabric.mod.json");
			if (entry == null) {
				return null;
			}
			try (var in = new InputStreamReader(zip.getInputStream(entry), StandardCharsets.UTF_8)) {
				JsonObject json = JsonParser.parseReader(in).getAsJsonObject();
				String id = json.get("id").getAsString();
				return new ModTile(null, id, json.has("name") ? json.get("name").getAsString() : id,
						json.has("description") ? json.get("description").getAsString() : "", file);
			}
		} catch (Exception e) {
			return null;
		}
	}

	@Override
	public String id() {
		return id;
	}

	@Override
	public String displayName() {
		return name;
	}

	@Override
	public String description() {
		return description;
	}

	@Override
	public ModuleCategory category() {
		return ModuleCategory.QOL;
	}

	@Override
	public SafetyTag safetyTag() {
		return SafetyTag.ALWAYS_SAFE;
	}

	@Override
	public boolean defaultEnabled() {
		return true;
	}

	@Override
	public boolean isEnabled() {
		return mod != null ? ModConfigs.enabledNextStart(mod) : offEnabled;
	}

	@Override
	public void setEnabled(boolean enabled) {
		if (mod != null) {
			ModConfigs.setEnabled(mod, enabled);
			return;
		}
		String file = off.getFileName().toString();
		Path on = off.resolveSibling(file.substring(0, file.length() - ".disabled".length()));
		try {
			if (enabled) {
				Files.move(off, on);
			} else {
				Files.move(on, off);
			}
			offEnabled = enabled;
		} catch (Exception e) {
			// the file is gone or locked: the switch stays as it is
		}
	}

	@Override
	public String blockedReason() {
		return (mod != null ? !ModConfigs.enabledNextStart(mod) : offEnabled) ? RESTART : null;
	}

	@Override
	public List<ConfigField> configFields() {
		var settings = mod == null ? null : ModConfigs.configFor(mod.id());
		if (settings == null) {
			return List.of();
		}
		return List.of(new ConfigField.ActionButtonField("Open Mod Settings", () -> {
			MinecraftClient client = MinecraftClient.getInstance();
			var screen = settings.apply(ClientCompat.currentScreen());
			if (screen != null) {
				client.setScreen(screen);
			}
		}));
	}
}
