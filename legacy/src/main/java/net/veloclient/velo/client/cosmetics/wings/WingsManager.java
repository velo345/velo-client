package net.veloclient.velo.client.cosmetics.wings;

/**
 * 1.8.9 stand-in: the shared wing code ({@code WingAnimator}, {@code WingRigs}) only needs these two types from the modern
 * WingsManager. Keep them in step with it.
 */
public final class WingsManager {

	public enum Style {
		FEATHERED(1f, 1f, 1f),
		BAT(1.15f, 1.1f, 0.6f),
		CRYSTAL(0.9f, 1.3f, 0.5f),
		TENTACLE(0.8f, 0.6f, 0.3f);

		public final float speed;
		public final float amplitude;
		public final float flex;

		Style(float speed, float amplitude, float flex) {
			this.speed = speed;
			this.amplitude = amplitude;
			this.flex = flex;
		}
	}

	public record Settings(float scale, float offsetY, float offsetZ, float spread, float flapSpeed, float flapStrength, int color) {
		public static final Settings DEFAULT = new Settings(1f, 0f, 0f, 6f, 1f, 1f);

		public Settings(float scale, float offsetY, float offsetZ, float spread, float flapSpeed, float flapStrength) {
			this(scale, offsetY, offsetZ, spread, flapSpeed, flapStrength, 0);
		}

		public Settings {
			color = color < 0 || color > WingRigs.TINT_RAINBOW ? 0 : color;
			scale = clamp(scale, 0.4f, 2f, 1f);
			offsetY = clamp(offsetY, -0.5f, 0.5f, 0f);
			offsetZ = clamp(offsetZ, -0.2f, 0.5f, 0f);
			spread = clamp(spread, -30f, 60f, 6f);
			flapSpeed = clamp(flapSpeed, 0.25f, 3f, 1f);
			flapStrength = clamp(flapStrength, 0f, 2f, 1f);
		}

		private static float clamp(float v, float min, float max, float fallback) {
			return Float.isFinite(v) ? Math.max(min, Math.min(max, v)) : fallback;
		}

		public float spreadRadians() {
			return (float) Math.toRadians(spread);
		}

		public Settings withColor(int code) {
			return new Settings(scale, offsetY, offsetZ, spread, flapSpeed, flapStrength, code);
		}

		/** From the network value's parts: percent / hundredths of a block / degrees / colour code. */
		public static Settings decode(String[] parts, int from) {
			try {
				return new Settings(Integer.parseInt(parts[from]) / 100f, Integer.parseInt(parts[from + 1]) / 100f,
						Integer.parseInt(parts[from + 2]) / 100f, Integer.parseInt(parts[from + 3]),
						Integer.parseInt(parts[from + 4]) / 100f, Integer.parseInt(parts[from + 5]) / 100f,
						parts.length > from + 6 ? Integer.parseInt(parts[from + 6]) : 0);
			} catch (RuntimeException e) {
				return DEFAULT;
			}
		}
	}

	public record Worn(String id, Settings settings) {
	}
}
