package net.veloclient.velo.client.hud;

/**
 * "Show sample content": HUD elements that are empty without live data (no target, no effects, no boss...) draw a
 * believable example instead - in the HUD editor, and since 2026-11 in a module's live preview too, so every preview
 * shows what the module does.
 */
public final class HudSample {

	private static int previewing;
	private static int offScreen;
	private static long lastPreview;

	private HudSample() {
	}

	public static boolean active() {
		return previewing > 0 || net.veloclient.velo.client.util.ClientCompat.currentScreen() instanceof net.veloclient.velo.client.gui.HudEditScreen;
	}

	/** A preview or the HUD editor is on screen (also between frames, for the ticks that count clicks). */
	public static boolean lately() {
		return active() || System.nanoTime() - lastPreview < 500_000_000L;
	}

	/** Around drawing (and measuring) an element for a preview. */
	public static void begin() {
		previewing++;
		lastPreview = System.nanoTime();
	}

	public static void end() {
		previewing = Math.max(0, previewing - 1);
	}

	/**
	 * True while an element is drawn away from its real spot (a settings-page preview, one dragged out of the drawer):
	 * vanilla parts that Velo only moves (hotbar, chat) draw a stand-in there - on screen the real one is already visible.
	 */
	public static boolean offScreen() {
		return offScreen > 0;
	}

	public static void beginOffScreen() {
		offScreen++;
	}

	public static void endOffScreen() {
		offScreen = Math.max(0, offScreen - 1);
	}
}
