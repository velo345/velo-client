package net.veloclient.velo.client.modules.performance;

/**
 * Velo Turbo - plain-string memo. Screens built from plain strings (the F3 overlay's 50+ lines, HUD counters, signs
 * of numbers) hand the game a brand-new string every frame, and the game does two jobs with each: measure it
 * (character by character, a glyph lookup for every character, twice per F3 line) and turn it into a "visual order"
 * character sequence whose glyph list the text memo ({@link FontPrepareMemo}) can only recognise by object identity -
 * so a line that did not change still got measured and fully prepared again every frame.
 *
 * <p>Here both answers are kept by the string's content: the same string gives back the same width and the very same
 * sequence object, so the prepared-text memo hits for every unchanged line. Both are pure functions of the string, the
 * font and the language, so this draws exactly what the game would; everything is dropped whenever fonts reload, the
 * language is part of the key, and nothing is used off the render thread. Small fixed tables (two slots per hash, the
 * older one is replaced), no allocation per lookup. Off with {@code -Dvelo.stringMemo=false} or Turbo off.
 */
public final class FontStringMemo {

	public static final boolean ON = !"false".equals(System.getProperty("velo.stringMemo"));
	/** {@code -Dvelo.perfAB=stringmemo}: off in the odd seconds, for the in-run A/B. */
	private static final boolean AB = net.veloclient.velo.client.util.PerfAB.listed("stringmemo");

	private static final int SIZE = 1024;
	private static final String[] SEQ_KEY = new String[SIZE];
	private static final Object[] SEQ_LANG = new Object[SIZE];
	private static final Object[] SEQ_VALUE = new Object[SIZE];
	private static final long[] SEQ_USED = new long[SIZE];
	private static final String[] W_KEY = new String[SIZE];
	private static final Object[] W_FONT = new Object[SIZE];
	private static final int[] W_VALUE = new int[SIZE];
	/** {@code VeloFonts.contextKey()} the width was measured under. */
	private static final int[] W_CONTEXT = new int[SIZE];
	private static final long[] W_USED = new long[SIZE];
	private static long clock;

	private FontStringMemo() {
	}

	/** Whether the memo may be used right now. */
	public static boolean active() {
		return ON && PerformanceBoostModule.turbo && !(AB && net.veloclient.velo.client.util.PerfAB.offPhase)
				&& com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread();
	}

	private static int slot(String s) {
		int h = s.hashCode() * 0x9E3779B1;
		return (h ^ (h >>> 16)) & (SIZE - 1);
	}

	/** The character sequence kept for {@code s} in this language, or null. */
	public static Object sequence(Object language, String s) {
		if (s == null || !active()) {
			return null;
		}
		int a = slot(s);
		int b = a ^ 1;
		if (SEQ_LANG[a] == language && s.equals(SEQ_KEY[a])) {
			SEQ_USED[a] = ++clock;
			return SEQ_VALUE[a];
		}
		if (SEQ_LANG[b] == language && s.equals(SEQ_KEY[b])) {
			SEQ_USED[b] = ++clock;
			return SEQ_VALUE[b];
		}
		return null;
	}

	public static void storeSequence(Object language, String s, Object value) {
		if (s == null || value == null || !active()) {
			return;
		}
		int a = slot(s);
		int slot = SEQ_USED[a] <= SEQ_USED[a ^ 1] ? a : a ^ 1;
		SEQ_KEY[slot] = s;
		SEQ_LANG[slot] = language;
		SEQ_VALUE[slot] = value;
		SEQ_USED[slot] = ++clock;
	}

	/** The width kept for {@code s} in this font, or -1. */
	public static int width(Object font, String s) {
		if (s == null || !active()) {
			return -1;
		}
		int a = slot(s);
		int b = a ^ 1;
		int context = net.veloclient.velo.client.gui.VeloFonts.contextKey();
		if (W_FONT[a] == font && W_CONTEXT[a] == context && s.equals(W_KEY[a])) {
			W_USED[a] = ++clock;
			return W_VALUE[a];
		}
		if (W_FONT[b] == font && W_CONTEXT[b] == context && s.equals(W_KEY[b])) {
			W_USED[b] = ++clock;
			return W_VALUE[b];
		}
		return -1;
	}

	public static void storeWidth(Object font, String s, int width) {
		if (s == null || !active()) {
			return;
		}
		int a = slot(s);
		int slot = W_USED[a] <= W_USED[a ^ 1] ? a : a ^ 1;
		W_KEY[slot] = s;
		W_FONT[slot] = font;
		W_VALUE[slot] = width;
		W_CONTEXT[slot] = net.veloclient.velo.client.gui.VeloFonts.contextKey();
		W_USED[slot] = ++clock;
	}

	/** Fonts or language reloaded: every kept answer may be out of date. */
	public static void clear() {
		java.util.Arrays.fill(SEQ_KEY, null);
		java.util.Arrays.fill(SEQ_LANG, null);
		java.util.Arrays.fill(SEQ_VALUE, null);
		java.util.Arrays.fill(W_KEY, null);
		java.util.Arrays.fill(W_FONT, null);
	}
}
