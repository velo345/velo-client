package net.veloclient.velo.client.modules.hud;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.veloclient.velo.client.hud.HudModule;
import net.veloclient.velo.client.hud.HudPosition;
import net.veloclient.velo.client.hud.HudLook;
import net.veloclient.velo.client.hud.ClockFaces;
import net.veloclient.velo.module.ConfigField;
import net.veloclient.velo.module.Configurable;
import net.veloclient.velo.module.AbstractModule;
import net.veloclient.velo.module.ModuleCategory;
import net.veloclient.velo.module.SafetyTag;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/** Shows the real-world wall clock time (purely local, never sent anywhere). */
public final class ClockModule extends AbstractModule implements HudModule, Configurable {

	private static final List<String> STYLES = List.of("Classic", "Digital", "Flip", "Watch");
	private String style = "Classic";

	private static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss");
	// Bottom-right, not top-right - Scoreboard (also on by default) owns the
	// top-right corner and can grow tall, so anything else parked there
	// would sit right under/behind it on a fresh profile.
	private final HudPosition position = new HudPosition(0.99f, 0.01f);

	public ClockModule() {
		super("clock", "Clock", "Displays the current real-world time.",
				ModuleCategory.HUD, SafetyTag.ALWAYS_SAFE, true);
	}

	@Override
	public HudPosition position() {
		return position;
	}

	private long second = Long.MIN_VALUE;
	private String time;

	/** Formatted once a second, not on every redraw. */
	private String time() {
		long now = System.currentTimeMillis() / 1000;
		if (now != second) {
			second = now;
			time = LocalTime.now().format(FORMAT);
		}
		return time;
	}

	@Override
	public void render(DrawContext context, int x, int y, float tickDelta) {
		switch (style) {
			case "Digital" -> ClockFaces.digital(context, x, y);
			case "Flip" -> ClockFaces.flip(context, x, y);
			case "Watch" -> ClockFaces.watch(context, x, y);
			default -> classic(context, x, y);
		}
	}

	private void classic(DrawContext context, int x, int y) {
		String text = time();
		if (HudLook.on()) {
			HudLook.line(context, x, y, text, 0xFFFFFFFF);
			return;
		}
		HudLook.draw(context, text, x, y, 0xFFFFFFFF);
	}

	@Override
	public int width() {
		return switch (style) {
			case "Digital" -> ClockFaces.DIGITAL_WIDTH;
			case "Flip" -> ClockFaces.FLIP_WIDTH;
			case "Watch" -> ClockFaces.WATCH_SIZE;
			default -> HudLook.on() ? HudLook.lineWidth("00:00:00") : HudLook.measure("00:00:00");
		};
	}

	@Override
	public int height() {
		return switch (style) {
			case "Digital" -> ClockFaces.DIGITAL_HEIGHT;
			case "Flip" -> ClockFaces.FLIP_HEIGHT;
			case "Watch" -> ClockFaces.WATCH_SIZE;
			default -> HudLook.on() ? HudLook.statHeight() : MinecraftClient.getInstance().textRenderer.fontHeight;
		};
	}

	@Override
	public List<ConfigField> configFields() {
		return List.of(new ConfigField.ChoiceField("Style", STYLES, () -> style, v -> style = STYLES.contains(v) ? v : "Classic"));
	}
}
