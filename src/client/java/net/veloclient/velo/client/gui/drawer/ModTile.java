package net.veloclient.velo.client.gui.drawer;

import net.veloclient.velo.client.util.ClientCompat;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.ModDependency;
import net.minecraft.client.MinecraftClient;
import net.veloclient.velo.client.mods.LiveSwitchBridge;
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
import java.util.Map;
import java.util.zip.ZipFile;

/**
 * One of the player's own mods shown as a module card in the drawer's "Mods" category. The switch goes through LiveSwitch
 * when it is there (instant where it can, else from the next start), else it renames the jar. A click on the card opens the
 * mod's own settings screen; the card's page is for mods without one, and for locked or waiting ones. Not registered as a
 * module: profiles don't know it.
 */
final class ModTile implements Module, Configurable {

	/** Never switched from here, with the reason shown. */
	private static final Map<String, String> ALWAYS_ON = Map.ofEntries(
			Map.entry("liveswitch", "Does the switching itself."), Map.entry("velo-client", "This is Velo."),
			Map.entry("velo-addons", "Part of Velo."), Map.entry("fabricloader", "Loads every mod."),
			Map.entry("fabric-api", "Velo and most mods need it."));
	private static final String LAUNCHERS = "Velo works with it: change it in the launcher.";
	private static final java.util.Set<String> VELOS = java.util.Set.of("sodium", "iris", "vulkanmod", "nvidium", "distanthorizons",
			"essential", "essential-container", "essential-loader", "gnetum", "immediatelyfast", "ixeris");

	private static List<Module> tiles;

	/** Null for a mod that was already switched off when the game started (it isn't loaded). */
	final ModConfigs.Mod mod;
	private final String modId, name, description;
	/** The switched-off jar of a mod that isn't loaded. */
	private final Path off;
	private boolean offEnabled;
	/** What the switch was just set to, shown until LiveSwitch's list has caught up. */
	private Boolean expected;
	/** Why the last switch didn't work, or null. */
	private String problem;
	private boolean pageWanted;
	private boolean noSettings;
	private String lock;
	private long lockAt;

	private ModTile(ModConfigs.Mod mod, String id, String name, String description, Path off) {
		this.mod = mod;
		this.modId = id;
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

	/** LiveSwitch's view of this mod, or null without LiveSwitch (or before its first list is in). */
	private LiveSwitchBridge.Entry status() {
		if (!LiveSwitchBridge.usable()) {
			return null;
		}
		if (!LiveSwitchBridge.current() || LiveSwitchBridge.age() > 5000) {
			LiveSwitchBridge.refreshAsync(null);
		}
		for (LiveSwitchBridge.Entry entry : LiveSwitchBridge.cached()) {
			if (entry.id().equals(modId)) {
				return entry;
			}
		}
		return null;
	}

	/** Why this switch can't be used, or null. */
	String lockReason() {
		if (System.currentTimeMillis() - lockAt > 500) {
			lockAt = System.currentTimeMillis();
			lock = findLock();
		}
		return lock;
	}

	private String findLock() {
		String own = ALWAYS_ON.get(modId);
		if (own != null) {
			return own;
		}
		if (VELOS.contains(modId)) {
			return LAUNCHERS;
		}
		LiveSwitchBridge.Entry entry = status();
		if (entry != null && entry.state().equals("LOCKED")) {
			return "Part of the base setup: it stays on.";
		}
		if (!isEnabled()) {
			return null;
		}
		for (ModContainer other : FabricLoader.getInstance().getAllMods()) {
			ModContainer top = other;
			while (top.getContainingMod().isPresent()) {
				top = top.getContainingMod().get();
			}
			String otherId = top.getMetadata().getId();
			if (otherId.equals(modId) || !enabled(otherId)) {
				continue;
			}
			for (ModDependency dependency : other.getMetadata().getDependencies()) {
				if (dependency.getKind() == ModDependency.Kind.DEPENDS && dependency.getModId().equals(modId)) {
					return top.getMetadata().getName() + " needs it.";
				}
			}
		}
		return null;
	}

	/** Whether another mod is (still) on; mods without a card count as on. */
	private static boolean enabled(String id) {
		for (Module m : all()) {
			if (m instanceof ModTile tile && tile.modId.equals(id)) {
				return tile.isEnabled();
			}
		}
		return true;
	}

	/** Whether the switch takes effect while the game runs. LiveSwitch knows no "rejoin": it is this or a restart. */
	boolean instant() {
		LiveSwitchBridge.Entry entry = status();
		return entry != null && entry.live() && !entry.pending() && LiveSwitchBridge.live();
	}

	/** Switched, but only from the next start. */
	boolean pending() {
		LiveSwitchBridge.Entry entry = status();
		if (entry != null) {
			return entry.pending();
		}
		return mod != null ? !ModConfigs.enabledNextStart(mod) : offEnabled;
	}

	/** The card's word for how its switch applies. */
	String applies() {
		return pending() ? "Relaunch to apply" : instant() ? "Instant" : "Relaunch";
	}

	boolean failed() {
		return problem != null;
	}

	/** The next opening of this card shows its page, not the mod's settings. */
	void showPage() {
		pageWanted = true;
	}

	/** Opens the mod's own settings screen. False when the card's page should show instead. */
	boolean openSettings() {
		boolean wanted = pageWanted;
		pageWanted = false;
		return !wanted && !pending() && openScreen();
	}

	private boolean openScreen() {
		var settings = mod == null || !isEnabled() ? null : ModConfigs.configFor(mod.id());
		if (settings == null) {
			return false;
		}
		var screen = settings.apply(ClientCompat.currentScreen());
		if (screen == null) {
			noSettings = true;   // Mod Menu's default factory: the mod has none
			return false;
		}
		MinecraftClient.getInstance().setScreen(screen);
		return true;
	}

	@Override
	public String id() {
		return "mod:" + modId;
	}

	@Override
	public String displayName() {
		return name;
	}

	@Override
	public String description() {
		String locked = lockReason();
		String how = problem != null ? problem : locked != null ? "Locked: " + locked
				: pending() ? "Takes effect after a relaunch." : instant() ? "Switches instantly, no restart."
				: "Switching needs a relaunch.";
		return how + (description.isBlank() ? "" : " - " + description);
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
		LiveSwitchBridge.Entry entry = status();
		if (expected != null) {
			if (!LiveSwitchBridge.current()) {
				return expected;
			}
			expected = null;
		}
		if (entry != null) {
			return entry.on();
		}
		return mod != null ? ModConfigs.enabledNextStart(mod) : offEnabled;
	}

	@Override
	public void setEnabled(boolean enabled) {
		lockAt = 0;
		String locked = lockReason();
		if (locked != null) {
			// say why, wherever the click came from (card strip, list row, search)
			net.veloclient.velo.client.social.NotificationOverlay.replaceKeyed("modlock", new net.veloclient.velo.client.social.NotificationOverlay.Toast(
					null, null, "Locked: " + displayName(), locked, 3500, null, null, null));
			return;
		}
		problem = null;
		if (status() != null) {
			LiveSwitchBridge.Preview preview = LiveSwitchBridge.preview(enabled, modId);
			if (!preview.possible()) {
				problem = preview.problems().isEmpty() ? "LiveSwitch can't switch it." : preview.problems().get(0);
				return;
			}
			LiveSwitchBridge.Result result = LiveSwitchBridge.turn(enabled, List.of(modId));
			if (result.ok()) {
				expected = enabled;
			} else {
				problem = result.errors().isEmpty() ? "That didn't work." : result.errors().get(0);
			}
			LiveSwitchBridge.refreshAsync(null);
			return;
		}
		if (mod != null) {
			problem = ModConfigs.setEnabled(mod, enabled);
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
			problem = "Couldn't change it while the game runs: use the launcher.";
		}
	}

	@Override
	public String blockedReason() {
		return pending() ? "Relaunch the game to apply." : null;
	}

	@Override
	public List<ConfigField> configFields() {
		List<ConfigField> fields = new ArrayList<>();
		if (pending()) {
			fields.add(new ConfigField.ActionButtonField("Quit game (applies on next start)", ModTile::quit));
		}
		if (mod != null && isEnabled() && !noSettings && ModConfigs.configFor(mod.id()) != null) {
			fields.add(new ConfigField.ActionButtonField("Open Mod Settings", this::openScreen));
		}
		return fields;
	}

	private static void quit() {
		//? if <26.1 {
		MinecraftClient.getInstance().scheduleStop();
		//?} else {
		/*net.minecraft.client.Minecraft.getInstance().stop();
		*///?}
	}
}
