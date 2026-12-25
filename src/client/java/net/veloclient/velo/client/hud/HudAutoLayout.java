package net.veloclient.velo.client.hud;

import net.minecraft.client.MinecraftClient;
import net.veloclient.velo.module.Module;
import net.veloclient.velo.module.ModuleRegistry;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Places every enabled HUD element the player hasn't positioned themselves: each one stacks into
 * its corner (see {@link HudPosition.Corner}) in module order, 2px apart, so the default HUD is
 * tidy edges only - never the middle of the screen, never overlapping, and stacks close up when an
 * element is turned off or shrinks. Runs once per frame before the HUD (and the HUD editor) draws.
 */
public final class HudAutoLayout {

	private static final int MARGIN = 2;
	private static final int GAP = 2;

	/** {@link #updateThrottled} re-runs the layout at most this often (~20 Hz), or at once on a resize. */
	private static final long THROTTLE_NANOS = 50_000_000L;
	private static long lastUpdate;
	private static int lastW = -1;
	private static int lastH = -1;

	private HudAutoLayout() {
	}

	/**
	 * The in-game HUD's entry point: element sizes change at text speed (an FPS counter going from 3
	 * to 4 digits), not frame speed, so laying out every module every frame - at several hundred FPS -
	 * only burned render-thread time. The HUD editor keeps calling {@link #update} every frame.
	 */
	public static void updateThrottled(int screenW, int screenH) {
		long now = System.nanoTime();
		if (screenW == lastW && screenH == lastH && now - lastUpdate < THROTTLE_NANOS) {
			return;
		}
		lastUpdate = now;
		lastW = screenW;
		lastH = screenH;
		update(screenW, screenH);
	}

	public static void update(int screenW, int screenH) {
		Map<HudPosition.Corner, List<HudModule>> groups = new EnumMap<>(HudPosition.Corner.class);
		for (Module module : ModuleRegistry.all()) {
			if (module instanceof AnchoredHud anchored && anchored.isEnabled()) {
				anchored.anchor(screenW, screenH);   // vanilla's spot until dragged - never stacked into a corner
				continue;
			}
			if (module instanceof HudModule hud && hud.isEnabled() && !hud.position().placed() && !HudCards.isFollower(hud)) {
				groups.computeIfAbsent(hud.position().corner(), c -> new ArrayList<>()).add(hud);
			}
		}

		// Top-left: down from the corner.
		int topLeftBottom = stackDown(groups.get(HudPosition.Corner.TOP_LEFT), MARGIN, screenW, screenH, false);
		// Left side: below the top-left stack, starting no higher than a third of the screen.
		stackDown(groups.get(HudPosition.Corner.LEFT_SIDE), Math.max(screenH * 3 / 10, topLeftBottom + 8), screenW, screenH, false);
		// Top-right: down from the corner, below vanilla's effect icons when those are showing.
		stackDown(groups.get(HudPosition.Corner.TOP_RIGHT), MARGIN + vanillaEffectRows() * 26, screenW, screenH, true);
		// Right side (scoreboard): centred vertically, like vanilla's own sidebar.
		List<HudModule> rightSide = groups.get(HudPosition.Corner.RIGHT_SIDE);
		if (rightSide != null) {
			int total = 0;
			for (HudModule hud : rightSide) {
				total += height(hud) + GAP;
			}
			stackDown(rightSide, Math.max(MARGIN, (screenH - total) / 2), screenW, screenH, true);
		}
		// Top centre (boss bars): centred, down from the top edge like vanilla's own boss bar.
		List<HudModule> topCenter = groups.get(HudPosition.Corner.TOP_CENTER);
		if (topCenter != null) {
			int y = MARGIN + 1;
			for (HudModule hud : topCenter) {
				int h = height(hud);
				if (h <= 0) {
					continue;
				}
				hud.position().setAuto((screenW - width(hud)) / 2, y, screenW, screenH);
				y += h + GAP;
			}
		}
		// Crosshair: a fixed GUI-pixel offset below-right of the screen centre (so it sits the same at every GUI
		// scale), clear of vanilla's crosshair and its attack indicator (centre +-8 px, up to 16 px below), stacked
		// downward and kept on screen.
		List<HudModule> crosshair = groups.get(HudPosition.Corner.CROSSHAIR);
		if (crosshair != null) {
			int x0 = screenW / 2 + 12;
			int y = screenH / 2 + 10;
			for (HudModule hud : crosshair) {
				int h = height(hud);
				if (h <= 0) {
					continue;
				}
				int w = width(hud);
				int x = Math.max(0, Math.min(x0, screenW - w - MARGIN));
				hud.position().setAuto(x, Math.max(0, Math.min(y, screenH - h - MARGIN)), screenW, screenH);
				y += h + GAP;
			}
		}
		// Bottom-right: up from the corner (bottom-left belongs to chat).
		List<HudModule> bottomRight = groups.get(HudPosition.Corner.BOTTOM_RIGHT);
		if (bottomRight != null) {
			int y = screenH - MARGIN;
			for (HudModule hud : bottomRight) {
				int h = height(hud);
				if (h <= 0) {
					continue;
				}
				y -= h;
				hud.position().setAuto(screenW - width(hud) - MARGIN, Math.max(0, y), screenW, screenH);
				y -= GAP;
			}
		}
	}

	/** Lays modules out downward from {@code y}; returns the y below the last one. */
	private static int stackDown(List<HudModule> modules, int y, int screenW, int screenH, boolean rightAligned) {
		if (modules == null) {
			return y;
		}
		for (HudModule hud : modules) {
			int h = height(hud);
			if (h <= 0) {
				continue; // nothing to show right now (e.g. no scoreboard) - takes no space
			}
			int w = width(hud);
			int x = rightAligned ? screenW - w - MARGIN : MARGIN;
			hud.position().setAuto(x, Math.min(y, Math.max(0, screenH - h)), screenW, screenH);
			y += h + GAP;
		}
		return y;
	}

	private static int width(HudModule hud) {
		return Math.round(HudCards.width(hud) * hud.position().scale());
	}

	private static int height(HudModule hud) {
		return Math.round(HudCards.height(hud) * hud.position().scale());
	}

	/** How many rows of vanilla status-effect icons are on screen (0-2) - they live in the top-right corner. */
	private static int vanillaEffectRows() {
		if (ModuleRegistry.get("potion-timers").map(Module::isEnabled).orElse(false)) {
			return 0; // Potion Timers replaces vanilla's icons
		}
		MinecraftClient client = MinecraftClient.getInstance();
		if (client.player == null) {
			return 0;
		}
		boolean beneficial = false;
		boolean harmful = false;
		//? if <26.1 {
		for (var effect : client.player.getStatusEffects()) {
			if (!effect.shouldShowIcon()) {
				continue;
			}
			if (effect.getEffectType().value().isBeneficial()) {
				beneficial = true;
			} else {
				harmful = true;
			}
		}
		//?} else {
		/*for (var effect : client.player.getActiveEffects()) {
			if (!effect.showIcon()) {
				continue;
			}
			if (effect.getEffect().value().isBeneficial()) {
				beneficial = true;
			} else {
				harmful = true;
			}
		}
		*///?}
		return (beneficial ? 1 : 0) + (harmful ? 1 : 0);
	}
}
