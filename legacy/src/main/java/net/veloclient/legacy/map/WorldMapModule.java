package net.veloclient.legacy.map;

import net.minecraft.client.Minecraft;
import net.veloclient.legacy.feature.LegacyModule;
import net.veloclient.legacy.feature.Modules;
import net.veloclient.legacy.feature.Setting;
import org.lwjgl.input.Keyboard;

import java.util.function.BiConsumer;

/** The full-screen map of everything you have explored. */
public final class WorldMapModule extends LegacyModule {

	private static WorldMapModule instance;
	private final Setting.Key key = add(new Setting.Key("Open World Map", Keyboard.KEY_M));
	final Setting.Toggle coordinates = add(new Setting.Toggle("Show Coordinates", true));
	final Setting.Toggle biomes = add(new Setting.Toggle("Show Biomes", true));
	private final Setting.Toggle caves = add(new Setting.Toggle("Record Caves", true));
	private boolean down;

	public WorldMapModule() {
		super("world-map", "World Map", "Utility", "A full-screen map of everywhere you have been, with your waypoints.", false, true, 0f, 0f);
		instance = this;
		MapEngine.install();
	}

	static WorldMapModule get() {
		return instance;
	}

	/** Chunks are read while the world map or the minimap is on. */
	static boolean recording() {
		return instance != null && instance.enabled() || Modules.on("minimap");
	}

	static boolean recordsCaves() {
		return instance != null && instance.caves.value;
	}

	int keyCode() {
		return key.value;
	}

	@Override
	public void tick(Minecraft mc) {
		boolean now = key.down();
		if (now && !down && mc.screen == null && mc.world != null) {
			mc.openScreen(new WorldMapScreen(null));
		}
		down = now;
	}

	@Override
	public void actions(BiConsumer<String, Runnable> out) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.world != null) {
			out.accept("Open world map", () -> mc.openScreen(new WorldMapScreen(null)));
		}
	}
}
