package net.veloclient.velo.client.hud;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.veloclient.velo.client.gui.title.MenuKit;
import net.veloclient.velo.client.gui.widget.VeloDraw;

/**
 * The "Live Graph" look for a load in percent (GPU, memory): the value big, two facts beside it and the last twelve
 * seconds scrolling underneath. One instance per element - it keeps that element's history.
 */
public final class LiveStatCard {

	public static final int WIDTH = LiveFpsCard.WIDTH;
	public static final int HEIGHT = LiveFpsCard.HEIGHT;

	private static final int SLOTS = 48;
	private static final long SLOT_MS = 250;

	private final float[] history = new float[SLOTS];
	private int head;
	private int samples;
	private long sampledAt;
	private long drawnAt;
	private long shownSince;
	private float shown;

	/**
	 * @param value   the current load, 0-100
	 * @param alarm   from here on the graph and the card's edge turn red
	 */
	public void draw(DrawContext context, int x, int y, float value, float alarm, String unit, String first, String second) {
		draw(context, x, y, value, 100f, alarm, unit, first, second);
	}

	/** The same for a value that is no percentage: {@code floor} is the lowest top of the graph, a higher peak raises it. */
	public void drawScaled(DrawContext context, int x, int y, float value, float floor, String unit, String first, String second) {
		float peak = value;
		for (int i = 0; i < samples; i++) {
			peak = Math.max(peak, history[Math.floorMod(head - i, SLOTS)]);
		}
		draw(context, x, y, value, Math.max(floor, peak * 1.15f), Float.MAX_VALUE, unit, first, second);
	}

	private void draw(DrawContext context, int x, int y, float value, float ceiling, float alarm, String unit, String first, String second) {
		TextRenderer renderer = MinecraftClient.getInstance().textRenderer;
		long now = System.currentTimeMillis();
		float dt = Math.min(0.1f, (now - drawnAt) / 1000f);
		if (now - drawnAt > 500) {
			shownSince = now;
			samples = 0;
			shown = 0;
		}
		drawnAt = now;
		if (samples == 0 || now - sampledAt >= SLOT_MS) {
			head = (head + 1) % SLOTS;
			history[head] = value;
			samples = Math.min(SLOTS, samples + 1);
			sampledAt = now;
		}
		shown += (value - shown) * (1 - (float) Math.exp(-dt * 10));
		float in = Math.min(1f, (now - shownSince) / 380f);
		float size = 0.6f + 0.4f * (1 - (float) Math.pow(1 - in, 3));

		context.getMatrices().pushMatrix();
		context.getMatrices().translate(x + WIDTH / 2f, y + HEIGHT / 2f);
		context.getMatrices().scale(size, size);
		context.getMatrices().translate(-(x + WIDTH / 2f), -(y + HEIGHT / 2f));
		if (!HudLook.inCard) {
			VeloDraw.fillRounded(context, x, y, WIDTH, HEIGHT, 7, 0xD40E0F13);
		}
		if (value >= alarm) {
			VeloDraw.strokeRounded(context, x, y, WIDTH, HEIGHT, 7, 0x90FF3B4E);
		}
		int bigWidth = HudLook.drawBig(context, String.valueOf(Math.round(shown)), x + 7, y + 15, 0xFFFFFFFF);
		MenuKit.text(context, renderer, HudLook.label(unit), x + 10 + bigWidth, y + 15, 0xFF8E919C);
		LiveFpsCard.right(context, renderer, HudLook.label(first), x + WIDTH - 7, y + 6, 0xFFB9BCC6);
		LiveFpsCard.right(context, renderer, HudLook.label(second), x + WIDTH - 7, y + 15, 0xFF8E919C);
		float phase = Math.min(1f, (now - sampledAt) / (float) SLOT_MS);
		LiveFpsCard.graph(context, x + 5, y + 27, WIDTH - 10, HEIGHT - 32, SLOTS, phase, ceiling,
				back -> back < samples ? history[Math.floorMod(head - back, SLOTS)] : -1, v -> v >= alarm);
		context.getMatrices().popMatrix();
	}
}
