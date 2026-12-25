package net.veloclient.velo.client.modules.performance;

/**
 * Velo Turbo: the width of each name tag, by name object. Vanilla measures every name tag letter by letter every frame
 * just to centre it (~0.8% of the frame with 60 players around). The name object of a player stays the same while
 * its content does (TurboEntityNameTagMixin), and the game itself treats a drawn name as fixed (it keeps its laid-out
 * letters), so the same object gets the same width. A different name is a different object and is measured. Render
 * thread only; dropped when fonts reload. Off with {@code -Dvelo.nameWidthMemo=false} (A/B name "namewidth").
 */
public final class NameTagWidths {

	private static final boolean ON = !"false".equals(System.getProperty("velo.nameWidthMemo"));
	private static final boolean AB = net.veloclient.velo.client.util.PerfAB.listed("namewidth");
	private static final int SIZE = 1024;
	private static final Object[] NAME = new Object[SIZE];
	private static final Object[] FONT = new Object[SIZE];
	private static final int[] WIDTH = new int[SIZE];
	private static final int[] CONTEXT = new int[SIZE];

	private NameTagWidths() {
	}

	private static boolean usable() {
		return ON && PerformanceBoostModule.turbo && !(AB && net.veloclient.velo.client.util.PerfAB.offPhase)
				&& com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread();
	}

	private static int slot(Object name) {
		int h = System.identityHashCode(name) * 0x9E3779B1;
		return (h ^ (h >>> 16)) & (SIZE - 1);
	}

	/** The remembered width, or -1. */
	public static int get(Object font, Object name) {
		if (name == null || !usable()) {
			return -1;
		}
		int i = slot(name);
		return NAME[i] == name && FONT[i] == font && CONTEXT[i] == net.veloclient.velo.client.gui.VeloFonts.contextKey() ? WIDTH[i] : -1;
	}

	public static void put(Object font, Object name, int width) {
		if (name == null || !usable()) {
			return;
		}
		int i = slot(name);
		NAME[i] = name;
		FONT[i] = font;
		WIDTH[i] = width;
		CONTEXT[i] = net.veloclient.velo.client.gui.VeloFonts.contextKey();
	}

	/** Fonts reloaded: widths may differ now. */
	public static void clear() {
		java.util.Arrays.fill(NAME, null);
		java.util.Arrays.fill(FONT, null);
	}
}
