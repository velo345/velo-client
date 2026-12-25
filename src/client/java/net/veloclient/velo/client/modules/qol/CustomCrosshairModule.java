package net.veloclient.velo.client.modules.qol;

import net.minecraft.client.gui.DrawContext;
import net.veloclient.velo.client.crosshair.CrosshairDefinition;
import net.veloclient.velo.client.crosshair.CrosshairManager;
import net.veloclient.velo.module.AbstractModule;
import net.veloclient.velo.module.ConfigField;
import net.veloclient.velo.module.Configurable;
import net.veloclient.velo.module.ModuleCategory;
import net.veloclient.velo.module.SafetyTag;

import java.util.List;

/**
 * Replaces vanilla's crosshair with the equipped one from the library -
 * managed via a "Manage Crosshairs..." button right in this module's own
 * settings panel (see {@link net.veloclient.velo.client.gui.CrosshairSelectScreen}
 * and {@link net.veloclient.velo.client.gui.CrosshairEditorScreen}), folded
 * in here instead of its own standalone sidebar entry to cut down on side-nav
 * clutter. Actual suppression of vanilla's own crosshair render + drawing
 * this one happens in {@link net.veloclient.velo.client.mixin.CustomCrosshairMixin}.
 */
public final class CustomCrosshairModule extends AbstractModule implements Configurable {

	private int size = 15;
	private boolean placeIndicator = false;
	private boolean placeSidesOnly = false;
	private int placeColor = 0x3DDC97;

	public CustomCrosshairModule() {
		super("custom-crosshair", "Custom Crosshair", "Replaces the vanilla crosshair with one from your library - draw your own or import a PNG.",
				ModuleCategory.PVP, SafetyTag.ALWAYS_SAFE, false);
	}

	public int size() {
		return size;
	}

	/** Renders the equipped crosshair centered on screen, swapping to its hit state if {@code hit}. Called from the mixin, not per-frame HUD iteration, since this isn't a draggable {@code HudModule}. */
	public static void renderIfEquipped(DrawContext context, int screenWidth, int screenHeight, boolean hit) {
		var module = net.veloclient.velo.module.ModuleRegistry.get("custom-crosshair").orElse(null);
		if (!(module instanceof CustomCrosshairModule crosshairModule) || !crosshairModule.isEnabled()) {
			return;
		}
		CrosshairDefinition definition = CrosshairManager.equipped().orElse(null);
		if (definition == null) {
			return;
		}
		boolean useHit = hit && definition.hitMode() != CrosshairDefinition.HitMode.NONE;
		net.minecraft.util.Identifier identifier = switch (useHit ? definition.hitMode() : CrosshairDefinition.HitMode.NONE) {
			case SEPARATE_IMAGE -> CrosshairManager.textureIdentifier(definition.id(), true);
			case COLOR_SWAP -> CrosshairManager.colorSwapTextureIdentifier(definition);
			case NONE -> CrosshairManager.textureIdentifier(definition.id(), false);
		};
		int size = crosshairModule.size;
		int x = (screenWidth - size) / 2;
		int y = (screenHeight - size) / 2;
		// The 12-arg overload is required here, not the 10-arg one: that
		// shorter form silently sets the sampled *texture region* (not just
		// the on-screen size) to (size, size) too, so scaling a small
		// texture up past its own resolution (e.g. a 16x16 crosshair drawn
		// at 32px) sampled UV coordinates past 1.0 and wrapped/repeated the
		// image in a grid instead of just scaling it.
		int canvas = definition.canvasSize();
		context.drawTexture(net.minecraft.client.gl.RenderPipelines.GUI_TEXTURED, identifier, x, y, 0f, 0f,
				size, size, canvas, canvas, canvas, canvas, crosshairModule.tint());
	}

	/** White (untinted) unless the placement indicator is on and a block in your hand can be placed where you look. */
	private int tint() {
		return placeIndicator && canPlace(placeSidesOnly) ? 0xFF000000 | placeColor : 0xFFFFFFFF;
	}

	/** Holding a block and looking at a block face in reach - the moment a right click places (bridging). */
	private static boolean canPlace(boolean sidesOnly) {
		var client = net.minecraft.client.MinecraftClient.getInstance();
		if (client.player == null || !(client.crosshairTarget instanceof net.minecraft.util.hit.BlockHitResult hit)
				|| hit.getType() != net.minecraft.util.hit.HitResult.Type.BLOCK) {
			return false;
		}
		if (!net.veloclient.velo.client.pvp.PvpCompat.isBlockItem(net.veloclient.velo.client.pvp.PvpCompat.mainHand(client.player))
				&& !net.veloclient.velo.client.pvp.PvpCompat.isBlockItem(net.veloclient.velo.client.pvp.PvpCompat.offHand(client.player))) {
			return false;
		}
		//? if <26.1 {
		return !sidesOnly || hit.getSide().getAxis().isHorizontal();
		//?} else {
		/*return !sidesOnly || hit.getDirection().getAxis().isHorizontal();
		*///?}
	}

	@Override
	public List<ConfigField> configFields() {
		return List.of(
				new ConfigField.ActionButtonField("Manage Crosshairs...", CustomCrosshairModule::openLibrary),
				new ConfigField.SliderField("Size", 5, 63, () -> size, v -> size = odd(v), v -> odd(v) + "px"),
				new ConfigField.HeaderField("Block placement"),
				new ConfigField.ToggleField("Placement Indicator", () -> placeIndicator, v -> placeIndicator = v),
				new ConfigField.ToggleField("Side Faces Only (bridging)", () -> placeSidesOnly, v -> placeSidesOnly = v),
				new ConfigField.ColorField("Placement Color", () -> placeColor, v -> placeColor = v, false));
	}

	/** Odd sizes only: an odd crosshair has one real centre pixel, so it sits exactly on the middle of the screen. */
	private static int odd(double v) {
		return Math.max(5, 2 * (int) Math.floor((Math.round(v) - 1) / 2.0) + 1);
	}

	private static void openLibrary() {
		var client = net.minecraft.client.MinecraftClient.getInstance();
		//? if <26.1 {
		var parent = client.currentScreen;
		//?} else if <26.2 {
		/*var parent = client.screen;
		*///?} else {
		/*var parent = client.gui.screen();
		*///?}
		client.setScreen(new net.veloclient.velo.client.gui.CrosshairSelectScreen(parent));
	}
}
