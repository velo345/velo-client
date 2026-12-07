package net.veloclient.velo.client.modules.performance;

/**
 * Velo Turbo - terrain texture sampling (Texture Filtering: RGSS). The game's terrain shader, and Sodium's copy of it,
 * take four supersamples AND one nearest sample for every pixel, then blend the two with a factor that is exactly 0 for
 * magnified texels (near ground) and exactly 1 for minified ones (everything further away). One side is always thrown
 * away there. Two early returns skip it: same picture, up to four texture reads less per terrain pixel.
 *
 * <p>The source is only edited when the expected lines are there exactly once; a changed shader (a resource pack, a new
 * game or renderer version) is passed through untouched. Off with -Dvelo.noRgssBranch=true or -Dvelo.turboOff=true.
 */
public final class TerrainSampling {

	private static final boolean ON = !Boolean.getBoolean("velo.noRgssBranch") && !Boolean.getBoolean("velo.turboOff");
	private static final String BAND = "float blendFactor = smoothstep(transitionStart, transitionEnd, maxTexelSize);";
	private static final String NEAREST = "vec4 nearestColor = sampleNearest(source, uv, pixelSize, du, dv, texelScreenSize);";
	private static final String BLEND = "return mix(nearestColor, rgssColor, blendFactor);";
	private static final String SKIP_SUPERSAMPLES = " if (blendFactor <= 0.0) { return sampleNearest(source, uv, pixelSize, du, dv, texelScreenSize); }";
	private static final String SKIP_NEAREST = "if (blendFactor >= 1.0) { return rgssColor; } ";

	private static final java.util.concurrent.atomic.AtomicBoolean LOGGED = new java.util.concurrent.atomic.AtomicBoolean();

	private TerrainSampling() {
	}

	/** The shader source with the unused sampling paths skipped, or the same string if it isn't the shader we know. */
	public static String patch(String source) {
		if (!ON || !PerformanceBoostModule.turbo || source == null) {
			return source;
		}
		int band = source.indexOf(BAND);
		if (band < 0 || source.contains(SKIP_NEAREST)) {
			return source;
		}
		int nearest = source.indexOf(NEAREST);
		if (nearest < band || source.indexOf(BLEND) < nearest || source.indexOf(BAND, band + 1) >= 0
				|| source.indexOf(NEAREST, nearest + 1) >= 0) {
			return source;
		}
		// both insertions stay on the lines they are anchored to, so compiler errors keep their line numbers
		int afterBand = band + BAND.length();
		String patched = source.substring(0, afterBand) + SKIP_SUPERSAMPLES + source.substring(afterBand, nearest) + SKIP_NEAREST
				+ source.substring(nearest);
		if (LOGGED.compareAndSet(false, true)) {
			net.veloclient.velo.VeloClient.LOGGER.info("Velo Turbo: terrain shader skips unused texture samples (RGSS filtering)");
		}
		return patched;
	}
}
