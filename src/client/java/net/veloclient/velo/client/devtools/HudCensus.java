package net.veloclient.velo.client.devtools;

/**
 * Dev tool ({@code -Dvelo.hudCensus=true}, 26.2+): counts, right before the GUI pass of every frame, how many crosshair and
 * vignette elements the frame's GUI state holds and which HUD path built it (live / Velo replay / Velo record, Gnetum
 * caching or not). A crosshair drawn 0 or 2 times (2 = the inverting blend cancels itself out) or a vignette drawn 0 or
 * 2 times is exactly a one-frame flicker - this finds it without pixel readbacks, at any frame rate. Logs a summary
 * every two seconds and the first odd frames.
 */
public final class HudCensus {

	public static final boolean ON = Boolean.getBoolean("velo.hudCensus");
	private static final java.util.Map<String, Integer> COUNTS = new java.util.TreeMap<>();
	private static long windowStart;
	private static int odd;
	private static int cross;
	private static int vig;
	private static int total;
	private static int vigIndex;
	private static int crossIndex;
	private static long orderHash;

	private HudCensus() {
	}

	private static java.lang.reflect.Field flushing;
	private static boolean flushLooked;

	private static boolean gnetumFlushing() {
		if (!flushLooked) {
			flushLooked = true;
			try {
				flushing = Class.forName("me.decce.gnetum.Gnetum").getField("flushing");
			} catch (Throwable t) {
				flushing = null;
			}
		}
		try {
			return flushing != null && flushing.getBoolean(null);
		} catch (Throwable t) {
			return false;
		}
	}

	/** Start of the main GUI pass (TurboHudCanvasMixin). */
	public static void onGuiRender() {
		//? if >=26.2 {
		/*var client = net.minecraft.client.Minecraft.getInstance();
		if (client.level == null || client.player == null || net.veloclient.velo.client.util.ClientCompat.currentScreen() != null) {
			return;
		}
		if (gnetumFlushing()) {
			return;   // Gnetum drawing its cached HUD into its own framebuffer - not a shown frame
		}
		var state = client.gameRenderer.gameRenderState().guiRenderState;
		cross = 0;
		vig = 0;
		total = 0;
		vigIndex = -1;
		crossIndex = -1;
		orderHash = 1;
		state.forEachElement(e -> {
			Object p = e.pipeline();
			orderHash = orderHash * 31 + System.identityHashCode(p);
			if (p == net.minecraft.client.renderer.RenderPipelines.CROSSHAIR) {
				if (crossIndex < 0) {
					crossIndex = total;
				}
				cross++;
			} else if (p == net.minecraft.client.renderer.RenderPipelines.VIGNETTE) {
				if (vigIndex < 0) {
					vigIndex = total;
				}
				vig++;
			}
			total++;
		}, net.minecraft.client.renderer.state.gui.GuiRenderState.TraverseRange.ALL);
		String path = switch (net.veloclient.velo.client.hud.HudFrameCache.lastPath) {
			case 1 -> "replay";
			case 2 -> "record";
			default -> "live";
		};
		net.veloclient.velo.client.hud.HudFrameCache.lastPath = 0;
		boolean gnetum = net.veloclient.velo.client.modules.performance.HudCacheTuner.gnetumCaching();
		String key = path + (gnetum ? "+gnetum" : "") + " cross=" + cross + "@" + crossIndex + " vig=" + vig + "@" + vigIndex
				+ " n=" + total + " order=" + Long.toHexString(orderHash & 0xFFFF);
		COUNTS.merge(key, 1, Integer::sum);
		if (cross != 1 && odd < 30) {
			odd++;
			net.veloclient.velo.VeloClient.LOGGER.info("[hud census] odd frame: {} elements={} vignetteAt={}", key, total, vigIndex);
		}
		long now = System.nanoTime();
		if (windowStart == 0) {
			windowStart = now;
		}
		if (now - windowStart > 2_000_000_000L) {
			net.veloclient.velo.VeloClient.LOGGER.info("[hud census] {}", COUNTS);
			COUNTS.clear();
			windowStart = now;
		}
		*///?}
	}
}
