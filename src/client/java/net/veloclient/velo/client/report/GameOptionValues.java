package net.veloclient.velo.client.report;

import net.minecraft.client.MinecraftClient;

import java.util.Locale;

/** The game options a report names, on every version. */
final class GameOptionValues {

	private static final String[] NAMES = {"render distance", "simulation distance", "graphics", "particles", "vsync", "max FPS", "GUI scale", "mipmaps"};

	private GameOptionValues() {
	}

	// in the order of NAMES
	//? if <26.1 {
	private static net.minecraft.client.option.SimpleOption<?>[] options() {
		var o = MinecraftClient.getInstance().options;
		return new net.minecraft.client.option.SimpleOption<?>[] {o.getViewDistance(), o.getSimulationDistance(),
				MinecraftClient.getInstance().options.getPreset(), o.getParticles(), o.getEnableVsync(), o.getMaxFps(), o.getGuiScale(), o.getMipmapLevels()};
	}

	private static Object value(net.minecraft.client.option.SimpleOption<?> option) {
		return option.getValue();
	}
	//?} else {
	/*private static net.minecraft.client.OptionInstance<?>[] options() {
		var o = net.minecraft.client.Minecraft.getInstance().options;
		return new net.minecraft.client.OptionInstance<?>[] {o.renderDistance(), o.simulationDistance(), o.graphicsPreset(),
				o.particles(), o.enableVsync(), o.framerateLimit(), o.guiScale(), o.mipmapLevels()};
	}

	private static Object value(net.minecraft.client.OptionInstance<?> option) {
		return option.get();
	}
	*///?}

	/** The option's name if it is one of the watched ones, else null. */
	static String name(Object option) {
		var options = options();
		for (int i = 0; i < NAMES.length; i++) {
			if (options[i] == option) {
				return NAMES[i];
			}
		}
		return null;
	}

	static String all() {
		var options = options();
		StringBuilder b = new StringBuilder();
		for (int i = 0; i < NAMES.length; i++) {
			b.append(i == 0 ? "" : ", ").append(NAMES[i]).append(' ').append(show(value(options[i])));
		}
		return b.toString();
	}

	static String show(Object value) {
		if (value instanceof Enum<?> e) {
			return e.name().toLowerCase(Locale.ROOT);
		}
		return value instanceof Boolean on ? on ? "on" : "off" : value instanceof Number ? value.toString() : "?";
	}
}
