package net.veloclient.velo.client.hud;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;
import net.veloclient.velo.client.gui.title.MenuKit;
import net.veloclient.velo.client.gui.widget.VeloDraw;
import net.veloclient.velo.client.util.ClientCompat;

import java.util.Locale;

/**
 * The FPS counter's "Live Graph" look: the frame rate big, the 1% low and the frame time beside it, and under them the
 * frame times of the last four seconds scrolling by. A frame that stands out is a red peak and lights the card's edge.
 */
public final class LiveFpsCard {

	public static final int WIDTH = 132;
	public static final int HEIGHT = 56;

	private static long drawnAt;
	private static float shownFps;
	private static float shownTop = 10;
	private static long spikeAt;
	private static long shownSince;

	private LiveFpsCard() {
	}

	public static void draw(DrawContext context, int x, int y) {
		TextRenderer renderer = MinecraftClient.getInstance().textRenderer;
		long now = System.nanoTime();
		float dt = Math.min(0.1f, (now - drawnAt) / 1e9f);
		if (now - drawnAt > 500_000_000L) {
			shownSince = now;   // switched on (or back): it comes in
		}
		drawnAt = now;
		float in = Math.min(1f, (now - shownSince) / 380_000_000f);
		float back = 1 - (float) Math.pow(1 - in, 3);

		float windowMax = 0;
		for (int i = 0; i < FrameSampler.SLOTS; i++) {
			windowMax = Math.max(windowMax, FrameSampler.slotMs(i));
		}
		float newest = Math.max(FrameSampler.slotMs(0), FrameSampler.slotMs(1));
		if (FrameSampler.spike(newest)) {
			spikeAt = now;
		}
		float flash = Math.max(0, 1 - (now - spikeAt) / 700_000_000f);
		// the number counts to its value, the scale glides: quickly up to fit a peak, slowly back down
		shownFps += (FrameSampler.fps() - shownFps) * (1 - (float) Math.exp(-dt * 12));
		float top = Math.max(2f, Math.max(FrameSampler.typicalMs() * 3f, windowMax * 1.1f));
		shownTop += (top - shownTop) * (1 - (float) Math.exp(-dt * (top > shownTop ? 18 : 3)));

		// it pops open from its middle
		float size = 0.6f + 0.4f * back;
		float midX = x + WIDTH / 2f, midY = y + HEIGHT / 2f;
		context.getMatrices().pushMatrix();
		context.getMatrices().translate(midX, midY);
		context.getMatrices().scale(size, size);
		context.getMatrices().translate(-midX, -midY);
		if (!HudLook.inCard) {
			VeloDraw.fillRounded(context, x, y, WIDTH, HEIGHT, 7, 0xD40E0F13);
		}
		if (flash > 0) {
			VeloDraw.strokeRounded(context, x, y, WIDTH, HEIGHT, 7, Math.round(0xC0 * flash) << 24 | 0xFF3B4E);
		}

		Text big = MenuKit.displayLg(String.valueOf(Math.round(shownFps)));
		MenuKit.text(context, renderer, big, x + 7, y + 7, 0xFFFFFFFF);
		MenuKit.text(context, renderer, MenuKit.small("FPS"), x + 10 + MenuKit.width(renderer, big), y + 11, 0xFF8E919C);
		float last = Math.max(FrameSampler.lastMs(), newest);
		right(context, renderer, MenuKit.small("1% " + FrameSampler.lowFps()), x + WIDTH - 7, y + 6, 0xFFB9BCC6);
		right(context, renderer, MenuKit.small(String.format(Locale.ROOT, "%.1f ms", last)), x + WIDTH - 7, y + 15,
				flash > 0 ? 0xFFFF6572 : 0xFF8E919C);

		float phase = (now % (FrameSampler.SLOT_MS * 1_000_000L)) / (FrameSampler.SLOT_MS * 1e6f);
		graph(context, x + 5, y + 27, WIDTH - 10, HEIGHT - 32, FrameSampler.SLOTS, phase, shownTop, FrameSampler::slotMs,
				FrameSampler::spike);
		context.getMatrices().popMatrix();
	}

	static void right(DrawContext context, TextRenderer renderer, Text text, int right, int y, int color) {
		MenuKit.text(context, renderer, text, right - MenuKit.width(renderer, text), y, color);
	}

	/** A value of the graph, {@code back} steps before the newest one; negative: nothing there yet. */
	interface Series {
		float at(int back);
	}

	interface Spikes {
		boolean test(float value);
	}

	/** Drawn in screen pixels, so the line stays thin and the scrolling smooth at any GUI scale. */
	static void graph(DrawContext context, int x, int y, int w, int h, int slots, float phase, float top, Series series,
			Spikes spikes) {
		int scale = Math.max(1, ClientCompat.guiScale());
		int pw = w * scale, ph = h * scale;
		float step = pw / (float) (slots - 2);
		int thick = Math.max(2, scale - 1);

		context.getMatrices().pushMatrix();
		context.getMatrices().translate(x, y);
		context.getMatrices().scale(1f / scale, 1f / scale);
		int previousY = -1;
		int previousX = 0;
		for (int i = 0; i < slots; i++) {
			float value = series.at(slots - 1 - i);
			if (value < 0) {
				continue;
			}
			int px = Math.round((i - phase) * step);
			int py = ph - thick - Math.round(Math.min(1f, value / top) * (ph - thick));
			int from = Math.max(0, previousX), to = Math.min(pw, px);
			if (previousY >= 0 && to > from) {
				boolean spike = spikes.test(value);
				int color = spike ? 0xFFFF4D5E : 0xFFEDEEF2;
				int middle = (from + to) / 2;
				// flat, up or down, flat: a connected line from one slot to the next
				context.fill(from, previousY, middle, previousY + thick, color);
				context.fill(middle, Math.min(previousY, py), middle + thick, Math.max(previousY, py) + thick, color);
				context.fill(middle, py, to, py + thick, color);
				context.fill(from, Math.max(previousY, py) + thick, to, ph, spike ? 0x40FF4D5E : 0x16FFFFFF);
			}
			previousY = py;
			previousX = px;
		}
		context.getMatrices().popMatrix();
	}
}
