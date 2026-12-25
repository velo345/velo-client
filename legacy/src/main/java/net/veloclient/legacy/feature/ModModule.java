package net.veloclient.legacy.feature;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.ModOrigin;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.Screen;

import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipFile;

/**
 * One of the player's own mods as a card in the menu's "Mods" category: the switch renames its jar (applies on the next
 * start), its page opens the mod's settings screen if it offers one. Not in {@link Modules#all()}: nothing is saved.
 */
public final class ModModule extends LegacyModule {

	private static List<LegacyModule> mods;

	private final Path jar;
	/** The loaded mod's id; null for one that was already switched off at start. */
	private final String modId;

	private ModModule(String id, String name, String description, Path jar, String modId) {
		super("mod:" + id, name, "Mods", "Switching applies after a restart. " + description, false, modId != null, 0, 0);
		this.jar = jar;
		this.modId = modId;
	}

	/** The mods in the mods folder, Velo's own parts and libraries left out. Read once per game start. */
	public static List<LegacyModule> list() {
		if (mods != null) {
			return mods;
		}
		List<LegacyModule> out = new ArrayList<>();
		Path dir = FabricLoader.getInstance().getGameDir().resolve("mods").toAbsolutePath().normalize();
		java.util.Set<String> managed = managed();
		for (ModContainer c : FabricLoader.getInstance().getAllMods()) {
			String id = c.getMetadata().getId();
			if (c.getContainingMod().isPresent() || c.getOrigin().getKind() != ModOrigin.Kind.PATH || id.startsWith("velo")
					|| id.startsWith("osl") || id.startsWith("fabric") || id.equals("mixinextras") || id.equals("pylon")) {
				continue;
			}
			for (Path p : c.getOrigin().getPaths()) {
				Path file = p.toAbsolutePath().normalize();
				if (dir.equals(file.getParent()) && file.getFileName().toString().endsWith(".jar")
						&& !managed.contains(file.getFileName().toString())) {
					out.add(new ModModule(id, c.getMetadata().getName(), c.getMetadata().getDescription(), file, id));
					c.getMetadata().getIconPath(64).flatMap(c::findPath).ifPresent(icon -> {
						try (var in = Files.newInputStream(icon)) {
							net.veloclient.legacy.ui.Icons.register("mod:" + id, in);
						} catch (Exception e) {
							// the default icon then
						}
					});
				}
			}
		}
		if (Files.isDirectory(dir)) {
			try (var files = Files.newDirectoryStream(dir, "*.jar.disabled")) {
				for (Path file : files) {
					if (managed.contains(file.getFileName().toString().replace(".jar.disabled", ".jar"))) {
						continue;
					}
					try (ZipFile zip = new ZipFile(file.toFile());
							var in = new InputStreamReader(zip.getInputStream(zip.getEntry("fabric.mod.json")), StandardCharsets.UTF_8)) {
						JsonObject json = new JsonParser().parse(in).getAsJsonObject();
						String id = json.get("id").getAsString();
						String name = file.getFileName().toString();
						out.add(new ModModule(id, json.has("name") ? json.get("name").getAsString() : id,
								json.has("description") ? json.get("description").getAsString() : "",
								file.resolveSibling(name.substring(0, name.length() - ".disabled".length())), null));
						icon(zip, json, "mod:" + id);
					} catch (Exception e) {
						// not a mod this loader could start
					}
				}
			} catch (Exception e) {
				// only the loaded mods then
			}
		}
		out.sort(java.util.Comparator.comparing(m -> m.name.toLowerCase(java.util.Locale.ROOT)));
		return mods = List.copyOf(out);
	}

	/** The icon of a switched-off mod, straight from its jar: "icon" is a path or a size-to-path object. */
	private static void icon(ZipFile zip, JsonObject json, String id) {
		try {
			var icon = json.get("icon");
			String path = icon.isJsonPrimitive() ? icon.getAsString() : icon.getAsJsonObject().entrySet().iterator().next().getValue().getAsString();
			try (var in = zip.getInputStream(zip.getEntry(path))) {
				net.veloclient.legacy.ui.Icons.register(id, in);
			}
		} catch (Exception e) {
			// no icon: the default one
		}
	}

	/** The jars the launcher installs itself (the renderer and speed mods): part of Velo, not the player's to switch. */
	private static java.util.Set<String> managed() {
		java.util.Set<String> out = new java.util.HashSet<>();
		try (var in = Files.newBufferedReader(FabricLoader.getInstance().getGameDir().resolve("velo-performance-mods.json"))) {
			for (var e : new JsonParser().parse(in).getAsJsonObject().getAsJsonObject("installed").entrySet()) {
				out.add(e.getValue().getAsString());
			}
		} catch (Exception e) {
			// started without the launcher: nothing is managed
		}
		return out;
	}

	@Override
	public void setEnabled(boolean on) {
		Path off = jar.resolveSibling(jar.getFileName() + ".disabled");
		try {
			if (on && Files.exists(off)) {
				Files.move(off, jar);
			} else if (!on && Files.exists(jar)) {
				Files.move(jar, off);
			}
			enabled = on;
		} catch (Exception e) {
			// Windows keeps a running game's jars locked: the switch stays (the launcher can do it with the game closed)
			net.veloclient.legacy.VeloLegacy.LOGGER.warn("Velo: couldn't switch {}", jar.getFileName(), e);
		}
	}

	/** The mod's Mod Menu settings screen (read by reflection: no Mod Menu needed to compile). */
	@Override
	public void actions(java.util.function.BiConsumer<String, Runnable> out) {
		if (modId == null) {
			return;
		}
		for (var entry : FabricLoader.getInstance().getEntrypointContainers("modmenu", Object.class)) {
			if (!entry.getProvider().getMetadata().getId().equals(modId)) {
				continue;
			}
			try {
				Object api = entry.getEntrypoint();
				Object factory = method(api, "getModConfigScreenFactory").invoke(api);
				if (factory != null) {
					out.accept("Open Mod Settings", () -> {
						try {
							Method create = method(factory, "create");
							Object screen = create.invoke(factory, Minecraft.getInstance().screen);
							if (screen instanceof Screen s) {
								Minecraft.getInstance().openScreen(s);
							}
						} catch (Exception e) {
							net.veloclient.legacy.VeloLegacy.LOGGER.warn("Velo: couldn't open {}'s settings", modId, e);
						}
					});
				}
			} catch (Throwable e) {
				// no usable settings screen
			}
		}
	}

	private static Method method(Object target, String name) throws NoSuchMethodException {
		for (Method m : target.getClass().getMethods()) {
			if (m.getName().equals(name)) {
				m.setAccessible(true);
				return m;
			}
		}
		throw new NoSuchMethodException(name);
	}
}
