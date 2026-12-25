package net.veloclient.velo.client.hud;

/**
 * A text-only HUD element that has no plate of its own: {@link HudCards} puts one behind it, sized to the text it actually drew
 * (its fixed {@code width()} is only the room it may use).
 */
public interface Plated {

	/** False while the element shows a look that brings its own card (the live graphs): no plate, no inset. */
	default boolean wantsPlate() {
		return true;
	}
}
