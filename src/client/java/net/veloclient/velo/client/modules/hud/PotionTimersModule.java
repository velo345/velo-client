package net.veloclient.velo.client.modules.hud;

import java.util.List;
import net.veloclient.velo.client.gui.widget.VeloDraw;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
//? if <26.1 {
import net.minecraft.client.gui.hud.InGameHud;
//?} else if <26.2 {
/*import net.minecraft.client.gui.Gui;
*///?} else {
/*import net.minecraft.client.gui.Hud;
*///?}
import net.minecraft.entity.effect.StatusEffectInstance;
import net.veloclient.velo.client.hud.HudModule;
import net.veloclient.velo.client.hud.HudPosition;
import net.veloclient.velo.module.AbstractModule;
import net.veloclient.velo.module.ModuleCategory;
import net.veloclient.velo.module.SafetyTag;

/**
 * Lists active potion effects with their real icon (the same texture vanilla's
 * own inventory-screen status effect list uses, via
 * {@link InGameHud#getEffectTexture}) and remaining duration. The vanilla HUD's
 * own status effect icons (top-right corner) are suppressed while this is
 * enabled - see {@code HudManager} - so effects aren't shown twice.
 */
public final class PotionTimersModule extends AbstractModule implements HudModule, net.veloclient.velo.module.Configurable {

	private static final int ICON_SIZE = 18;
	private static final int ROW_HEIGHT = 20;
	private static final List<String> STYLES = List.of("List", "Compact", "Ring");
	private static final java.util.Map<Integer, String> DURATIONS = new java.util.HashMap<>();
	private final HudPosition position = new HudPosition(0.02f, 0.24f);
	private String style = "List";

	public PotionTimersModule() {
		super("potion-timers", "Potion Effect Timers", "Shows active potion effects with icon and remaining duration.",
				ModuleCategory.HUD, SafetyTag.ALWAYS_SAFE, false);
	}

	@Override
	public HudPosition position() {
		return position;
	}

	@Override
	public void render(DrawContext context, int x, int y, float tickDelta) {
		MinecraftClient client = MinecraftClient.getInstance();
		if (client.player == null) {
			return;
		}
		var effects = client.player.getStatusEffects();
		if (style.equals("Ring")) {
			renderRings(context, x, y, effects);
			return;
		}
		boolean compact = style.equals("Compact");
		int row = compact ? 20 : ROW_HEIGHT + 2;
		int pad = net.veloclient.velo.client.hud.HudLook.hasBackground() ? 5 : 0;
		int side = pad > 0 ? 8 : 0;
		if (pad > 0 && !effects.isEmpty()) {
			net.veloclient.velo.client.hud.HudLook.panel(context, x, y, width(), effects.size() * row + pad * 2);
		}
		int rowY = y + pad;
		int iconX = x + side;
		for (StatusEffectInstance effect : effects) {
			int iconY = rowY + (row - ICON_SIZE) / 2;
			drawIcon(context, effect, iconX, iconY, ICON_SIZE);
			int duration = effect.getDuration();
			String time = duration < 0 ? "∞" : formatDuration(duration);
			// The last 10 seconds: the time turns red.
			int timeColor = duration >= 0 && duration < 200 ? 0xFFFF6B73 : 0xFFD4D4DA;
			int textX = iconX + ICON_SIZE + 5;
			if (compact) {
				net.veloclient.velo.client.hud.HudLook.draw(context, time, textX, rowY + (row - 9) / 2, duration >= 0 && duration < 200 ? 0xFFFF6B73 : 0xFFFFFFFF);
			} else {
				String name = effect.getEffectType().value().getName().getString() + roman(effect.getAmplifier() + 1);
				int top = rowY + (row - 19) / 2;
				net.veloclient.velo.client.hud.HudLook.draw(context, name, textX, top, 0xFFFFFFFF);
				net.veloclient.velo.client.hud.HudLook.draw(context, time, textX, top + 10, timeColor);
			}
			rowY += row;
		}
	}

	private static final int CELL = 30;
	/** The longest duration seen for each running effect - a ring is full right after the effect was (re)applied. */
	private final java.util.Map<Object, Integer> longest = new java.util.HashMap<>();

	/** One round cell per effect: its icon, a ring in the effect's colour that empties clockwise, the time below. */
	private void renderRings(DrawContext context, int x, int y, java.util.Collection<StatusEffectInstance> effects) {
		longest.keySet().removeIf(key -> effects.stream().noneMatch(e -> type(e).equals(key)));
		int cellX = x;
		for (StatusEffectInstance effect : effects) {
			int duration = effect.getDuration();
			float progress = 1f;
			if (duration >= 0) {
				int max = longest.merge(type(effect), Math.max(1, duration), Math::max);
				progress = Math.min(1f, duration / (float) max);
			}
			String time = duration < 0 ? "∞" : formatDuration(duration);
			// Level as vanilla writes it, a Roman numeral, on the line under the ring.
			String level = roman(effect.getAmplifier() + 1).trim();
			int cell = cellWidth(level, time);
			int ringX = cellX + (cell - CELL) / 2;
			float cx = ringX + CELL / 2f;
			float cy = y + CELL / 2f;
			int color = 0xFF000000 | type(effect).value().getColor();
			boolean ending = duration >= 0 && duration < 200;
			if (net.veloclient.velo.client.hud.HudLook.hasBackground()) {
				VeloDraw.fillCircle(context, cx, cy, CELL / 2f, 0x800E0F14);
			}
			VeloDraw.strokeArc(context, cx, cy, CELL / 2f - 2f, 2f, 0, 360, 0x30FFFFFF);
			VeloDraw.strokeArc(context, cx, cy, CELL / 2f - 2f, 2f, 360f * (1f - progress), 360f * progress, color);
			drawIcon(context, effect, ringX + (CELL - 16) / 2, y + (CELL - 16) / 2, 16);
			int textX = cellX + (cell - lineWidth(level, time)) / 2;
			if (!level.isEmpty()) {
				drawNumeral(context, level, textX, y + CELL + 1, 0xFFC8C8D0);
				textX += numeralWidth(level) + 3;
			}
			net.veloclient.velo.client.hud.HudLook.draw(context, time, textX, y + CELL + 1, ending ? 0xFFFF6B73 : 0xFFFFFFFF);
			cellX += cell + 4;
		}
	}

	private static int lineWidth(String level, String time) {
		int width = net.veloclient.velo.client.hud.HudLook.measure(time);
		return level.isEmpty() ? width : width + numeralWidth(level) + 3;
	}

	private static boolean isRoman(String level) {
		return level.chars().allMatch(c -> c == 'I' || c == 'V' || c == 'X');
	}

	private static int numeralWidth(String level) {
		if (!isRoman(level)) {
			return net.veloclient.velo.client.hud.HudLook.measure(level);
		}
		float width = 0;
		for (char c : level.toCharArray()) {
			width += c == 'I' ? 2f : 4f;
		}
		return (int) Math.ceil(width);
	}

	/**
	 * A Roman numeral with serifs, joined top and bottom: the HUD font's capital I is a bare
	 * stroke, so "III" in it reads as three lines and not as a number.
	 */
	private static void drawNumeral(DrawContext context, String level, int x, int y, int color) {
		if (!isRoman(level)) {
			net.veloclient.velo.client.hud.HudLook.draw(context, level, x, y, color);
			return;
		}
		float top = y + 2f;
		float bottom = y + 7f;
		float stroke = 0.7f;
		float left = x;
		for (char c : level.toCharArray()) {
			if (c == 'I') {
				VeloDraw.line(context, left + 1f, top, left + 1f, bottom, stroke, color);
				left += 2f;
				continue;
			}
			VeloDraw.line(context, left + 0.5f, top, c == 'V' ? left + 2f : left + 3.5f, bottom, stroke, color);
			VeloDraw.line(context, left + 3.5f, top, c == 'V' ? left + 2f : left + 0.5f, bottom, stroke, color);
			left += 4f;
		}
		VeloDraw.line(context, x, top, left, top, stroke, color);
		VeloDraw.line(context, x, bottom, left, bottom, stroke, color);
	}

	/** A cell is as wide as its ring, or wider when the text below needs it. */
	private static int cellWidth(String level, String time) {
		return Math.max(CELL, lineWidth(level, time));
	}

	//? if <26.1 {
	private static net.minecraft.registry.entry.RegistryEntry<net.minecraft.entity.effect.StatusEffect> type(StatusEffectInstance effect) {
		return effect.getEffectType();
	}
	//?} else {
	/*private static net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect> type(net.minecraft.world.effect.MobEffectInstance effect) {
		return effect.getEffect();
	}
	*///?}

	private static void drawIcon(DrawContext context, StatusEffectInstance effect, int iconX, int iconY, int size) {
		//? if <1.21.2 {
		/*context.drawSprite(iconX, iconY, 0, size, size, net.minecraft.client.MinecraftClient.getInstance().getStatusEffectSpriteManager().getSprite(effect.getEffectType()));
		*///?} else if <1.21.5 {
		/*context.drawSpriteStretched(net.minecraft.client.render.RenderLayer::getGuiTextured, net.minecraft.client.MinecraftClient.getInstance().getStatusEffectSpriteManager().getSprite(effect.getEffectType()), iconX, iconY, size, size);
		*///?} else if <26.1 {
		context.drawGuiTexture(RenderPipelines.GUI_TEXTURED, InGameHud.getEffectTexture(effect.getEffectType()), iconX, iconY, size, size);
		//?} else if <26.2 {
		/*context.blitSprite(RenderPipelines.GUI_TEXTURED, Gui.getMobEffectSprite(effect.getEffect()), iconX, iconY, size, size);
		*///?} else {
		/*context.blitSprite(RenderPipelines.GUI_TEXTURED, Hud.getMobEffectSprite(effect.getEffect()), iconX, iconY, size, size);
		*///?}
	}

	/** " II", " III"... after an effect's name (nothing for level 1). */
	private static String roman(int level) {
		String[] numerals = {"II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};
		if (level == 1) {
			return "";
		}
		return level >= 2 && level <= 10 ? " " + numerals[level - 2] : " " + level;
	}

	private static String formatDuration(int ticks) {
		int totalSeconds = ticks / 20;
		// asked for by width() and render() on every redraw, the text changes once a second
		if (DURATIONS.size() > 512) {
			DURATIONS.clear();
		}
		return DURATIONS.computeIfAbsent(totalSeconds, s -> String.format("%d:%02d", s / 60, s % 60));
	}

	@Override
	public int width() {
		int pad = net.veloclient.velo.client.hud.HudLook.hasBackground() ? 16 : 0;
		boolean compact = style.equals("Compact");
		MinecraftClient client = MinecraftClient.getInstance();
		if (style.equals("Ring")) {
			if (client.player == null || client.player.getStatusEffects().isEmpty()) {
				return CELL;
			}
			int total = -4;
			for (StatusEffectInstance effect : client.player.getStatusEffects()) {
				int duration = effect.getDuration();
				total += cellWidth(roman(effect.getAmplifier() + 1).trim(), duration < 0 ? "∞" : formatDuration(duration)) + 4;
			}
			return total;
		}
		if (client.player == null || client.player.getStatusEffects().isEmpty()) {
			return (compact ? 60 : 110) + pad;
		}
		// As wide as the longest line, not a fixed slab with empty space to the right.
		int text = 0;
		for (StatusEffectInstance effect : client.player.getStatusEffects()) {
			int duration = effect.getDuration();
			text = Math.max(text, net.veloclient.velo.client.hud.HudLook.measure(duration < 0 ? "∞" : formatDuration(duration)));
			if (!compact) {
				text = Math.max(text, net.veloclient.velo.client.hud.HudLook.measure(
						effect.getEffectType().value().getName().getString() + roman(effect.getAmplifier() + 1)));
			}
		}
		return ICON_SIZE + 5 + text + pad;
	}

	@Override
	public List<net.veloclient.velo.module.ConfigField> configFields() {
		return List.of(new net.veloclient.velo.module.ConfigField.ChoiceField("Style", STYLES, () -> style, v -> style = v));
	}

	@Override
	public int height() {
		MinecraftClient client = MinecraftClient.getInstance();
		int count = client.player != null ? client.player.getStatusEffects().size() : 0;
		if (style.equals("Ring")) {
			return CELL + 11;
		}
		int row = style.equals("Compact") ? 20 : ROW_HEIGHT + 2;
		return Math.max(1, count) * row + (net.veloclient.velo.client.hud.HudLook.hasBackground() ? 10 : 0);
	}
}
