package net.veloclient.velo.client.hud;

/**
 * A HUD element that is a vanilla part Velo only moves and scales (Hotbar Layout, Chat Layout). Its {@link HudPosition}
 * uses {@link HudPosition.Corner#ANCHORED}: until the player drags it, the element sits on vanilla's own anchor, so
 * {@link #anchor} puts the box there every layout pass (the editors read it like any auto-placed element).
 */
public interface AnchoredHud extends HudModule {

	/** Sets the auto position ({@link HudPosition#setAuto}) to vanilla's spot at the current scale. */
	void anchor(int screenWidth, int screenHeight);
}
