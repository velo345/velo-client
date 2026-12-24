package net.veloclient.legacy.feature;

import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.List;

/** A Velo module on 1.8.9: switched on/off in the R-Shift menu, optionally a HUD element you can drag. */
public abstract class LegacyModule {

	public final String id;
	public final String name;
	public String category;
	public final String description;
	public final boolean hud;
	public final List<Setting> settings = new ArrayList<>();
	boolean enabled;
	/** HUD position as fractions of the screen (top-left corner). */
	public float hx;
	public float hy;
	/** HUD size (the corner handle in the editor), 0.5 - 3. */
	public float scale = 1f;
	/** Size drawn last frame (GUI units, scale applied): keeps the element on screen. */
	int lastW;
	int lastH;
	/** HUD card this element belongs to (null: on its own), its place in it and whether the card is stacked. */
	String card;
	int cardOrder;
	boolean cardColumn;
	/** Unscaled size drawn last frame, with its plate. */
	int rawW;
	int rawH;
	/** Draws no panel of its own: {@link HudCards} puts one behind it. */
	boolean plated;
	final float defaultX;
	final float defaultY;
	/** Ids this module had in older 1.8.9 builds: their saved settings are still read. */
	String[] oldIds = {};

	protected LegacyModule(String id, String name, String category, String description, boolean hud, boolean enabledByDefault, float hx, float hy) {
		this.id = id;
		this.name = name;
		this.category = category;
		this.description = description;
		this.hud = hud;
		this.enabled = enabledByDefault;
		this.hx = hx;
		this.hy = hy;
		this.defaultX = hx;
		this.defaultY = hy;
	}

	protected void was(String... ids) {
		this.oldIds = ids;
	}

	public void resetPosition() {
		hx = defaultX;
		hy = defaultY;
		scale = 1f;
		card = null;
		Modules.saveSoon();
	}

	public boolean cardColumn() {
		return cardColumn;
	}

	public boolean enabled() {
		return enabled;
	}

	public void setEnabled(boolean on) {
		if (on != enabled) {
			enabled = on;
			net.veloclient.legacy.perf.HudCache.invalidate();
			onToggle(on);
			Modules.saveSoon();
		}
	}

	protected <T extends Setting> T add(T setting) {
		settings.add(setting);
		return setting;
	}

	protected void onToggle(boolean on) {
	}

	/** Every client tick while enabled. */
	public void tick(Minecraft mc) {
	}

	/** Every frame while enabled (also for input that must not miss a click). */
	public void frame(Minecraft mc) {
	}

	/** Buttons on the module's page in the menu (label, what it opens). */
	public void actions(java.util.function.BiConsumer<String, Runnable> out) {
	}

	/** HUD modules: draws at (x, y) and returns {width, height}; {@code preview} = HUD editor (show sample data). */
	public int[] render(Minecraft mc, int x, int y, boolean preview) {
		return new int[] {0, 0};
	}
}
