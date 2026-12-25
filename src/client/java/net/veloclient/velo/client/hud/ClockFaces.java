package net.veloclient.velo.client.hud;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.veloclient.velo.client.gui.title.MenuKit;
import net.veloclient.velo.client.gui.widget.VeloDraw;
import net.veloclient.velo.client.util.ClientCompat;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * The Clock's looks: a digital watch with lit segments, a flip clock whose leaves fall on every change and a round
 * watch with a sweeping second hand. Segments and hands are drawn in screen pixels, sharp at any GUI scale.
 */
public final class ClockFaces {

	public static final int DIGITAL_WIDTH = 100;
	public static final int DIGITAL_HEIGHT = 43;
	public static final int FLIP_WIDTH = 98;
	public static final int FLIP_HEIGHT = 34;
	public static final int WATCH_SIZE = 58;

	private static final int ACCENT = 0xFFFF3B4E;
	private static final int CARD = 0x8C0E0F13;
	/** Which of the segments a..g (bit 0..6) each digit lights. */
	private static final int[] SEGMENTS = {0x3F, 0x06, 0x5B, 0x4F, 0x66, 0x6D, 0x7D, 0x07, 0x7F, 0x6F};

	private static final Digit[] DIGITS = {new Digit(), new Digit(), new Digit(), new Digit(), new Digit(), new Digit()};
	private static final Leaf[] LEAVES = {new Leaf(), new Leaf(), new Leaf()};
	private static long drawnAt;
	private static long shownSince;

	private ClockFaces() {
	}

	/** A digit that remembers what it showed before, so segments fade over instead of jumping. */
	private static final class Digit {
		int value = -1;
		int before;
		long changedAt;

		float change(int now, long time) {
			if (now != value) {
				before = value < 0 ? now : value;
				value = now;
				changedAt = time;
			}
			return Math.min(1f, (time - changedAt) / 180_000_000f);
		}
	}

	private static final class Leaf {
		int value = -1;
		int before;
		long changedAt;
	}

	/** Pops the face open when it was just switched on; returns after pushing the matrix it has to pop. */
	private static long begin(DrawContext context, int x, int y, int w, int h) {
		long now = System.nanoTime();
		if (now - drawnAt > 500_000_000L) {
			shownSince = now;
			for (Digit digit : DIGITS) {
				digit.value = -1;
			}
			for (Leaf leaf : LEAVES) {
				leaf.value = -1;
			}
		}
		drawnAt = now;
		float in = Math.min(1f, (now - shownSince) / 380_000_000f);
		float size = 0.6f + 0.4f * (1 - (float) Math.pow(1 - in, 3));
		context.getMatrices().pushMatrix();
		context.getMatrices().translate(x + w / 2f, y + h / 2f);
		context.getMatrices().scale(size, size);
		context.getMatrices().translate(-(x + w / 2f), -(y + h / 2f));
		return now;
	}

	/** Enters screen pixels with the origin at (x, y); returns the GUI scale. */
	private static int pixels(DrawContext context, int x, int y) {
		int scale = Math.max(1, ClientCompat.guiScale());
		context.getMatrices().pushMatrix();
		context.getMatrices().translate(x, y);
		context.getMatrices().scale(1f / scale, 1f / scale);
		return scale;
	}

	public static void digital(DrawContext context, int x, int y) {
		long now = begin(context, x, y, DIGITAL_WIDTH, DIGITAL_HEIGHT);
		LocalDateTime time = LocalDateTime.now();
		TextRenderer renderer = MinecraftClient.getInstance().textRenderer;
		if (!HudLook.inCard) {
			VeloDraw.fillRounded(context, x, y, DIGITAL_WIDTH, DIGITAL_HEIGHT, 7, CARD);
		}

		String day = DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH).format(time).toUpperCase(Locale.ROOT);
		String month = DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH).format(time).toUpperCase(Locale.ROOT);
		MenuKit.text(context, renderer, HudLook.label(day), x + 7, y + 4, ACCENT);
		var date = HudLook.label(time.getDayOfMonth() + " " + month);
		MenuKit.text(context, renderer, date, x + DIGITAL_WIDTH - 7 - MenuKit.width(renderer, date), y + 4, 0xFF8E919C);

		int scale = pixels(context, x, y);
		int[] values = {time.getHour() / 10, time.getHour() % 10, time.getMinute() / 10, time.getMinute() % 10,
				time.getSecond() / 10, time.getSecond() % 10};
		int[] left = {7, 22, 44, 59, 77, 86};
		for (int i = 0; i < 6; i++) {
			boolean small = i >= 4;
			float mix = DIGITS[i].change(values[i], now);
			segments(context, left[i] * scale, (small ? 24 : 15) * scale, (small ? 7 : 12) * scale, (small ? 12 : 21) * scale,
					Math.max(2, (small ? 3 : 5) * scale / 2), DIGITS[i].before, DIGITS[i].value, mix,
					small ? ACCENT : 0xFFF4F5F8, 0x14FFFFFF, 0, Integer.MAX_VALUE);
		}
		// the colon breathes once a second
		float beat = 0.35f + 0.65f * (0.5f + 0.5f * (float) Math.cos(time.getNano() / 1e9 * Math.PI * 2));
		int colon = Math.round(beat * 255) << 24 | 0xF4F5F8;
		context.fill(38 * scale, 21 * scale, 40 * scale, 23 * scale, colon);
		context.fill(38 * scale, 28 * scale, 40 * scale, 30 * scale, colon);
		// the running minute
		float passed = (time.getSecond() + time.getNano() / 1e9f) / 60f;
		int bar = (DIGITAL_WIDTH - 14) * scale;
		context.fill(7 * scale, 39 * scale, 7 * scale + bar, 40 * scale, 0x22FFFFFF);
		context.fill(7 * scale, 39 * scale, 7 * scale + Math.round(bar * passed), 40 * scale, ACCENT);
		context.getMatrices().popMatrix();
		context.getMatrices().popMatrix();
	}

	public static void flip(DrawContext context, int x, int y) {
		long now = begin(context, x, y, FLIP_WIDTH, FLIP_HEIGHT);
		LocalDateTime time = LocalDateTime.now();
		int[] values = {time.getHour(), time.getMinute(), time.getSecond()};
		int scale = pixels(context, x, y);
		int w = 30 * scale, h = FLIP_HEIGHT * scale, hinge = h / 2;
		for (int i = 0; i < 3; i++) {
			Leaf leaf = LEAVES[i];
			if (values[i] != leaf.value) {
				leaf.before = leaf.value < 0 ? values[i] : leaf.value;
				leaf.changedAt = leaf.value < 0 ? 0 : now;
				leaf.value = values[i];
			}
			float t = Math.min(1f, (now - leaf.changedAt) / 420_000_000f);
			int left = i * 34 * scale;
			// behind the falling leaf: the new top and the old bottom
			half(context, left, w, h, scale, leaf.value, true, 1);
			half(context, left, w, h, scale, t < 1 ? leaf.before : leaf.value, false, 1);
			if (t < 0.5f) {
				half(context, left, w, h, scale, leaf.before, true, 1 - 4 * t * t);
			} else if (t < 1) {
				float down = (t - 0.5f) * 2;
				half(context, left, w, h, scale, leaf.value, false, 1 - (1 - down) * (1 - down));
			}
			context.fill(left, hinge - Math.max(1, scale / 2), left + w, hinge, 0xFF000000);
		}
		context.getMatrices().popMatrix();
		context.getMatrices().popMatrix();
	}

	/** One half of a flip card, squeezed towards the hinge while it falls. */
	private static void half(DrawContext context, int left, int w, int h, int scale, int value, boolean top, float open) {
		int hinge = h / 2, round = 3 * scale;
		context.getMatrices().pushMatrix();
		context.getMatrices().translate(0, hinge);
		context.getMatrices().scale(1, open);
		context.getMatrices().translate(0, -hinge);
		int color = top ? 0xFF1D1F26 : 0xFF15161C;
		int from = top ? 0 : hinge, to = top ? hinge : h;
		for (int row = from; row < to; row++) {
			int edge = Math.min(row, h - 1 - row);
			int inset = edge >= round ? 0 : round - (int) Math.sqrt(round * round - (round - edge) * (round - edge));
			context.fill(left + inset, row, left + w - inset, row + 1, color);
		}
		for (int i = 0; i < 2; i++) {
			int digit = i == 0 ? value / 10 : value % 10;
			segments(context, left + (4 + i * 12) * scale, 6 * scale, 10 * scale, 22 * scale, Math.max(2, 5 * scale / 2),
					digit, digit, 1, 0xFFF4F5F8, 0, from, to);
		}
		context.getMatrices().popMatrix();
	}

	private static void segments(DrawContext context, int x, int y, int w, int h, int t, int before, int value, float mix,
			int lit, int unlit, int clipTop, int clipBottom) {
		int was = SEGMENTS[before], is = SEGMENTS[value];
		int middle = y + (h - t) / 2;
		for (int s = 0; s < 7; s++) {
			float on = ((was >> s & 1) * (1 - mix)) + (is >> s & 1) * mix;
			int color = on >= 0.999f ? lit : on <= 0.001f ? unlit : blend(unlit, lit, on);
			if (color >>> 24 == 0) {
				continue;
			}
			switch (s) {
				case 0 -> across(context, x + 1, y, w - 2, t, color, clipTop, clipBottom);
				case 1 -> down(context, x + w - t, y + 1, t, middle + t / 2 - y - 1, color, clipTop, clipBottom);
				case 2 -> down(context, x + w - t, middle + t / 2 + 1, t, y + h - 1 - (middle + t / 2 + 1), color, clipTop, clipBottom);
				case 3 -> across(context, x + 1, y + h - t, w - 2, t, color, clipTop, clipBottom);
				case 4 -> down(context, x, middle + t / 2 + 1, t, y + h - 1 - (middle + t / 2 + 1), color, clipTop, clipBottom);
				case 5 -> down(context, x, y + 1, t, middle + t / 2 - y - 1, color, clipTop, clipBottom);
				default -> across(context, x + 1, middle, w - 2, t, color, clipTop, clipBottom);
			}
		}
	}

	/** A lying segment with pointed ends. */
	private static void across(DrawContext context, int x, int y, int w, int t, int color, int clipTop, int clipBottom) {
		for (int i = 0; i < t; i++) {
			int inset = Math.abs(2 * i - (t - 1)) / 2;
			if (y + i >= clipTop && y + i < clipBottom) {
				context.fill(x + inset, y + i, x + w - inset, y + i + 1, color);
			}
		}
	}

	/** A standing segment with pointed ends. */
	private static void down(DrawContext context, int x, int y, int t, int h, int color, int clipTop, int clipBottom) {
		for (int i = 0; i < t; i++) {
			int inset = Math.abs(2 * i - (t - 1)) / 2;
			int from = Math.max(y + inset, clipTop), to = Math.min(y + h - inset, clipBottom);
			if (to > from) {
				context.fill(x + i, from, x + i + 1, to, color);
			}
		}
	}

	private static int blend(int a, int b, float t) {
		int out = 0;
		for (int shift = 0; shift < 32; shift += 8) {
			int from = a >>> shift & 0xFF, to = b >>> shift & 0xFF;
			out |= Math.round(from + (to - from) * t) << shift;
		}
		return out;
	}

	public static void watch(DrawContext context, int x, int y) {
		begin(context, x, y, WATCH_SIZE, WATCH_SIZE);
		LocalDateTime time = LocalDateTime.now();
		TextRenderer renderer = MinecraftClient.getInstance().textRenderer;
		float r = WATCH_SIZE / 2f;
		VeloDraw.fillRounded(context, x, y, WATCH_SIZE, WATCH_SIZE, r, CARD);
		VeloDraw.strokeRounded(context, (float) x, (float) y, (float) WATCH_SIZE, (float) WATCH_SIZE, r, 0.75f, 0x50FFFFFF);
		var date = HudLook.label(String.valueOf(time.getDayOfMonth()));
		MenuKit.text(context, renderer, date, x + WATCH_SIZE / 2 - MenuKit.width(renderer, date) / 2, y + WATCH_SIZE - 18, 0xFF8E919C);

		int scale = pixels(context, x, y);
		float c = r * scale;
		for (int i = 0; i < 12; i++) {
			boolean quarter = i % 3 == 0;
			hand(context, c, i / 12f, (r - (quarter ? 9 : 7)) * scale, (r - 4) * scale,
					quarter ? scale : Math.max(1, scale / 2), quarter ? 0xFFF4F5F8 : 0x80FFFFFF);
		}
		float second = time.getSecond() + time.getNano() / 1e9f;
		float minute = time.getMinute() + second / 60f;
		float hour = time.getHour() % 12 + minute / 60f;
		hand(context, c, hour / 12f, 0, (r - 15) * scale, Math.round(2.5f * scale), 0xFFF4F5F8);
		hand(context, c, minute / 60f, 0, (r - 8) * scale, Math.round(1.5f * scale), 0xFFF4F5F8);
		hand(context, c, second / 60f, -6 * scale, (r - 5) * scale, Math.max(1, scale / 2 + 1), ACCENT);
		context.getMatrices().popMatrix();
		VeloDraw.fillRounded(context, x + r - 2, y + r - 2, 4, 4, 2, ACCENT);
		context.getMatrices().popMatrix();
	}

	/** A straight stroke from the middle outwards, {@code turn} going once around the dial from twelve. */
	private static void hand(DrawContext context, float c, float turn, float from, float to, int thick, int color) {
		double angle = turn * Math.PI * 2;
		float dx = (float) Math.sin(angle), dy = -(float) Math.cos(angle);
		for (float at = from; at <= to; at += 0.75f) {
			int px = Math.round(c + dx * at - thick / 2f), py = Math.round(c + dy * at - thick / 2f);
			context.fill(px, py, px + thick, py + thick, color);
		}
	}
}
