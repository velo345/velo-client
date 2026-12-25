package net.veloclient.velo.client.cosmetics.wear;

/**
 * Where head bodywear goes when the player wears something on the head: hats are stretched from the 8 px head cube onto
 * the outside of what's worn there, ears and horns are lifted onto its top. Plain Java (shared with the 1.8.9 mod).
 *
 * <p>Sizes are the vanilla renderers' own, in skin pixels in the head bone's space (y down, the neck at 0, the head's top
 * at -8): armor helmets are the head cube inflated by 1 px on every side; blocks on the head (carved pumpkins) are a
 * block drawn at 0.625 around the head's centre (10 px); skulls are 8 px heads drawn 1.1875 times as big standing on
 * the neck. A small gap keeps the hat off the helmet's surface.
 */
public final class HelmetFit {

	/** What a head-slot item is, as far as the fit goes. */
	public enum Kind {
		/** Armor helmets (any {@code *_helmet}, the turtle shell too). */
		ARMOR,
		/** A block on the head: carved pumpkin, or any other block item put there by command. */
		BLOCK,
		/** Mob and player heads. */
		SKULL,
		/** The piglin head: a skull with a wider snout and ears. */
		PIGLIN,
		/** Something too big or odd to sit a hat on (dragon head, flat items): the hat stays hidden, as before. */
		HIDE
	}

	private static final float GAP = 0.15f;

	private HelmetFit() {
	}

	/**
	 * The kind for an item id path ({@code "iron_helmet"}, {@code "carved_pumpkin"}, {@code "player_head"}) and whether it
	 * is a block item; null for an empty head slot.
	 */
	public static Kind kind(String path, boolean blockItem) {
		if (path == null || path.isEmpty() || "air".equals(path)) {
			return null;
		}
		if (path.endsWith("_helmet") || path.contains("helmet")) {
			return Kind.ARMOR;
		}
		if (blockItem) {
			if ("dragon_head".equals(path)) {
				return Kind.HIDE;
			}
			if ("piglin_head".equals(path)) {
				return Kind.PIGLIN;
			}
			if (path.endsWith("_skull") || path.endsWith("_head") || "skull".equals(path)) {
				return Kind.SKULL;
			}
			return Kind.BLOCK;
		}
		return Kind.HIDE;
	}

	/**
	 * The outside of what's worn: {half width x, half width z, top y, bottom y} in skin pixels (head bone space), or null
	 * when nothing is worn (no change) - {@link Kind#HIDE} gives null too, check {@link #hides} first.
	 */
	public static float[] shell(Kind kind) {
		if (kind == null) {
			return null;
		}
		return switch (kind) {
			case ARMOR, BLOCK -> new float[] {5f + GAP, 5f + GAP, -9f - GAP, 1f};
			case SKULL -> new float[] {4.75f + GAP, 4.75f + GAP, -9.5f - GAP, 0f};
			case PIGLIN -> new float[] {5.94f + GAP, 4.75f + GAP, -9.5f - GAP, 0f};
			case HIDE -> null;
		};
	}

	/** Head and ear items can't be shown over this (they stay hidden, like before). */
	public static boolean hides(Kind kind) {
		return kind == Kind.HIDE;
	}

	/** Slots that move onto the helmet (headbands like hats: stretched round it); face, mask and neck items stay where they are. */
	public static boolean moves(String slot) {
		return "head".equals(slot) || "ears".equals(slot) || "headband".equals(slot);
	}

	/**
	 * The transform for an item in {@code slot} over {@code shell}, applied after the head bone's own: {translate x, y, z
	 * (blocks), scale x, y, z}. Hats: the head cube (x/z -4..4, y -8..0) maps onto the shell, so a hat fitted to the head
	 * fits the helmet. Ears and horns keep their size and are lifted by the shell's extra height.
	 */
	public static float[] transform(String slot, float[] shell) {
		if (shell == null) {
			return null;
		}
		if ("ears".equals(slot)) {
			return new float[] {0f, (shell[2] + 8f) / 16f, 0f, 1f, 1f, 1f};
		}
		return new float[] {0f, shell[3] / 16f, 0f, shell[0] / 4f, (shell[3] - shell[2]) / 8f, shell[1] / 4f};
	}
}
