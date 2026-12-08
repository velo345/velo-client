package net.veloclient.velo.client.modules.pvp;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Identifier;
import net.veloclient.velo.client.gui.widget.VeloDraw;
import net.veloclient.velo.client.hud.HudLook;
import net.veloclient.velo.client.hud.HudModule;
import net.veloclient.velo.client.hud.HudPosition;
import net.veloclient.velo.client.pvp.CombatTracker;
import net.veloclient.velo.client.pvp.PvpCompat;
import net.veloclient.velo.client.util.ClientCompat;
import net.veloclient.velo.module.AbstractModule;
import net.veloclient.velo.module.ConfigField;
import net.veloclient.velo.module.Configurable;
import net.veloclient.velo.module.ModuleCategory;
import net.veloclient.velo.module.SafetyTag;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Opponent Armor: how broken the other player's armor is, at a glance.
 * <ul>
 * <li><b>Durability tint</b> (on by default): worn armor, trims and elytra are tinted green, yellow, orange and red by
 * each piece's own durability, flashing when a piece is almost gone. Applied as the tint colour the armor is already
 * drawn with (OpponentArmorWearerMixin + OpponentArmorTintMixin) - no extra passes.</li>
 * <li><b>Above-head indicator</b> (off by default): the four armor icons with % or bars over the player you're
 * fighting or looking at, in the HUD font (Inter when HUD Style is off), fading out after the fight.</li>
 * <li><b>HUD element</b> (off by default): the same row, movable in the HUD editor.</li>
 * </ul>
 * Durability is only what the server sends with other players' equipment. When a server strips it (no max damage on an
 * item that normally has one) the piece shows "?" and isn't tinted - nothing is ever estimated.
 */
public final class OpponentArmorModule extends AbstractModule implements HudModule, Configurable {

	private static final List<String> WHO = List.of("Enemies Only", "All Players");
	private static final List<String> STYLES = List.of("Percent", "Bars");
	private static OpponentArmorModule instance;

	/** Until dragged: below-right of the crosshair (HudAutoLayout's CROSSHAIR slot), never stacked into a corner. */
	private final HudPosition position = new HudPosition(0.55f, 0.56f, HudPosition.Corner.CROSSHAIR);

	// tint
	private boolean tint = true;
	private String look = "Solid Color";
	private String who = "Enemies Only";
	private boolean ownArmor = false;
	private boolean onlyInCombat = false;
	private boolean tintUndamaged = false;
	private boolean tintElytra = true;
	private boolean smooth = true;
	private double intensity = 0.75;
	private double yellowBelow = 70;
	private double orangeBelow = 40;
	private double redBelow = 20;
	private double flashBelow = 12;
	private int green = 0x4CFF6A;
	private int yellow = 0xFFE14A;
	private int orange = 0xFF9A2E;
	private int red = 0xFF3B3B;

	// indicator
	private boolean aboveHead = false;
	private boolean hudElement = false;
	private String style = "Percent";
	private boolean showTotal = true;
	private boolean lookedAt = true;
	private double holdSeconds = 4;
	private double headHeight = 0.9;
	private double indicatorSize = 1.0;

	// state (render thread / client thread)
	private static final Set<Integer> ELIGIBLE = new HashSet<>();
	private static boolean tintOwn;
	/** Set while the armor (or elytra) of an entity that gets the tint is being drawn. */
	private static boolean wearerActive;
	private long tick;
	private int targetId = Integer.MIN_VALUE;
	private long targetTick = -10_000;
	private int selfLastHurt;

	public OpponentArmorModule() {
		super("opponent-armor", "Opponent Armor",
				"Tints other players' armor by durability (green to red, flashing when almost broken) and can show their armor % above their head or on your HUD.",
				ModuleCategory.PVP, SafetyTag.CHECK_SERVER_RULES, false);
		instance = this;
		ClientTickEvents.END_CLIENT_TICK.register(client -> tick());
		CombatTracker.addListener((target, ownHit, crit) -> {
			if (ownHit && isEnabled() && countsAsOpponent(target)) {
				targetId = target.getId();
				targetTick = tick;
			}
		});
	}

	@Override
	public HudPosition position() {
		return position;
	}

	// ------------------------------------------------------------------ tick: who gets the tint, who's the target

	private void tick() {
		tick++;
		LivingEntity self = PvpCompat.localPlayer();
		if (!isEnabled() || self == null) {
			ELIGIBLE.clear();
			tintOwn = false;
			targetId = Integer.MIN_VALUE;
			return;
		}
		// Getting hit: the closest opponent within reach is who hit you.
		int hurt = PvpCompat.hurtTime(self);
		if (hurt > selfLastHurt && hurt >= PvpCompat.maxHurtTime(self) - 1) {
			LivingEntity closest = null;
			double best = 6;
			for (LivingEntity other : PvpCompat.otherPlayers()) {
				double d = PvpCompat.distanceTo(other);
				if (d < best && countsAsOpponent(other)) {
					best = d;
					closest = other;
				}
			}
			if (closest != null) {
				targetId = closest.getId();
				targetTick = tick;
			}
		}
		selfLastHurt = hurt;
		int recent = CombatTracker.recentTarget(2);
		if (recent != Integer.MIN_VALUE && countsAsOpponent(PvpCompat.entityById(recent))) {
			targetId = recent;
			targetTick = tick;
		}
		if (lookedAt) {
			LivingEntity looked = PvpCompat.crosshairPlayer();
			if (looked != null && looked != self && countsAsOpponent(looked)) {
				targetId = looked.getId();
				targetTick = tick;
			}
		}

		// "Only In Combat": a hit dealt or taken in the last 10 seconds (just looking at someone isn't a fight)
		if (CombatTracker.recentTarget(200) != Integer.MIN_VALUE || hurt > 0) {
			lastFightTick = tick;
		}
		ELIGIBLE.clear();
		boolean combat = !onlyInCombat || tick - lastFightTick <= 200;
		tintOwn = tint && ownArmor && combat;
		if (!tint || !combat) {
			return;
		}
		boolean all = who.equals("All Players");
		for (LivingEntity other : PvpCompat.otherPlayers()) {
			if (all || !PvpCompat.isTeammate(other)) {
				ELIGIBLE.add(other.getId());
			}
		}
	}

	private long lastFightTick = -10_000;

	/** A player who isn't on your team or in your party (bots and NPCs you fight count). */
	private static boolean countsAsOpponent(Entity entity) {
		return entity != null && PvpCompat.isPlayer(entity) && entity.getId() != PvpCompat.localPlayerId() && !PvpCompat.isTeammate(entity);
	}

	// ------------------------------------------------------------------ tint (called from the armor render mixins)

	/** Start of an armor / elytra layer for the entity with this id ({@code Integer.MIN_VALUE}: not a player). */
	public static void beginWearer(int entityId) {
		OpponentArmorModule m = instance;
		wearerActive = m != null && m.isEnabled() && m.tint && entityId != Integer.MIN_VALUE
				&& (entityId == PvpCompat.localPlayerId() ? tintOwn : ELIGIBLE.contains(entityId));
	}

	public static void endWearer() {
		wearerActive = false;
		pendingSolid = -1;
	}

	/** The tint an armor layer of {@code stack} is drawn with, multiplied by its durability colour. */
	public static int tint(int tint, ItemStack stack) {
		if (pendingSolid != -1) {
			// the layer that solidLayer() just swapped to plain armor: drawn in the durability colour itself
			int solid = pendingSolid;
			pendingSolid = -1;
			return solid;
		}
		if (!wearerActive || instance.solidLook() && solidCapable) {
			return tint; // solid look: trims and glint keep their own look (elytra still get the blend)
		}
		int color = pieceColor(stack);
		return color == -1 ? tint : HitColorModule.multiply(tint, color);
	}

	/** Colour set by {@link #solidLayer} for the armor layer drawn next (-1: none). Render thread only. */
	private static int pendingSolid = -1;
	/** The layer being drawn can take the solid look (humanoid armor, not elytra). */
	private static boolean solidCapable;

	private boolean solidLook() {
		return look.equals("Solid Color");
	}

	/**
	 * "Solid Color": a damaged piece is drawn with vanilla's plain (undyed leather) armor texture in its durability
	 * colour, so the colour reads the same on diamond, netherite or iron - multiplying diamond's cyan by yellow came out
	 * green. Returns the vanilla texture path to draw instead ({@code textures/entity/equipment/<layer>/leather.png}), or
	 * null to keep the piece's own. {@code layerType} is the equipment layer type's enum name.
	 */
	public static String solidLayer(String layerType, ItemStack stack) {
		pendingSolid = -1;
		if (!wearerActive || !instance.solidLook()) {
			return null;
		}
		String folder = switch (layerType) {
			case "HUMANOID" -> "humanoid";
			case "HUMANOID_LEGGINGS" -> "humanoid_leggings";
			case "HUMANOID_BABY" -> "humanoid_baby";
			default -> null; // elytra and animal armor keep their texture (and get the blend tint)
		};
		solidCapable = folder != null;
		int color = folder == null ? -1 : pieceColor(stack);
		if (color == -1) {
			return null;
		}
		pendingSolid = color;
		return "textures/entity/equipment/" + folder + "/leather.png";
	}

	/** 1.21.1: the same, for the old armor textures ({@code legs} = the inner layer). Returns the path or null. */
	public static String solidLayerOld(boolean legs, ItemStack stack) {
		if (!wearerActive || !instance.solidLook() || pieceColor(stack) == -1) {
			return null;
		}
		return "textures/models/armor/leather_layer_" + (legs ? 2 : 1) + ".png";
	}

	/** 1.21.1's armor colour argument: solid look replaces it, blend multiplies. */
	public static int tintOld(int tint, ItemStack stack) {
		if (!wearerActive) {
			return tint;
		}
		int color = pieceColor(stack);
		return color == -1 ? tint : instance.solidLook() ? color : HitColorModule.multiply(tint, color);
	}

	/** The durability colour (ARGB, strength and flash applied) a piece is drawn with, or -1 for none. */
	private static int pieceColor(ItemStack stack) {
		OpponentArmorModule m = instance;
		if (stack == null || stack.isEmpty() || !stack.isDamageable() || stack.getMaxDamage() <= 0) {
			return -1; // no durability sent (or unbreakable): never guess
		}
		if (!m.tintElytra && PvpCompat.itemId(stack).endsWith(":elytra")) {
			return -1;
		}
		float left = 1f - (float) stack.getDamage() / stack.getMaxDamage();
		if (left >= 0.9995f && !m.tintUndamaged) {
			return -1;
		}
		int rgb = m.colorFor(left);
		double k = m.intensity;
		if (left * 100 < m.flashBelow) {
			// almost broken: pulse towards white, twice a second
			double pulse = 0.5 + 0.5 * Math.sin(System.nanoTime() / 1e9 * Math.PI * 4);
			k *= 0.35 + 0.65 * pulse;
		}
		return 0xFF000000 | lerp(0xFFFFFF, rgb, (float) Math.max(0, Math.min(1, k)));
	}

	/** Durability colour of a piece with {@code left} (0..1) of its durability left. */
	int colorFor(float left) {
		float p = left * 100f;
		if (!smooth) {
			return p < redBelow ? red : p < orangeBelow ? orange : p < yellowBelow ? yellow : green;
		}
		// green at full -> yellow at its threshold -> orange -> red at the red threshold and below
		float y = (float) yellowBelow, o = (float) orangeBelow, r = (float) redBelow;
		if (p <= r) {
			return red;
		}
		if (p <= o) {
			return lerp(red, orange, (p - r) / Math.max(1f, o - r));
		}
		if (p <= y) {
			return lerp(orange, yellow, (p - o) / Math.max(1f, y - o));
		}
		return lerp(yellow, green, (p - y) / Math.max(1f, 100f - y));
	}

	private static int lerp(int a, int b, float t) {
		t = Math.max(0f, Math.min(1f, t));
		int r = Math.round(((a >> 16) & 0xFF) + (((b >> 16) & 0xFF) - ((a >> 16) & 0xFF)) * t);
		int g = Math.round(((a >> 8) & 0xFF) + (((b >> 8) & 0xFF) - ((a >> 8) & 0xFF)) * t);
		int bl = Math.round((a & 0xFF) + ((b & 0xFF) - (a & 0xFF)) * t);
		return r << 16 | g << 8 | bl;
	}

	// ------------------------------------------------------------------ the indicator row

	/** A piece as the row shows it: percent left (0..100), -1 = server sent no durability ("?"), -2 = empty / no durability at all. */
	private static float percent(ItemStack stack) {
		if (stack == null || stack.isEmpty()) {
			return -2;
		}
		if (stack.isDamageable() && stack.getMaxDamage() > 0) {
			return 100f * (stack.getMaxDamage() - stack.getDamage()) / stack.getMaxDamage();
		}
		//? if <26.1 {
		boolean normallyDamageable = stack.getItem().getDefaultStack().isDamageable();
		//?} else {
		/*boolean normallyDamageable = stack.getItem().getDefaultInstance().isDamageableItem();
		*///?}
		return normallyDamageable ? -1 : -2;
	}

	private static final int CELL = 20;
	private static final int PAD = 4;

	private int rowWidth(List<ItemStack> pieces) {
		int n = 0;
		for (ItemStack piece : pieces) {
			if (!piece.isEmpty()) {
				n++;
			}
		}
		int w = PAD * 2 + Math.max(1, n) * CELL;
		if (showTotal) {
			w += 6 + textWidth("100%");
		}
		return w;
	}

	private int rowHeight() {
		return PAD * 2 + 16 + 2 + (style.equals("Bars") ? 3 : HudLook.lineHeight() + 1);
	}

	/** Draws the row with its top-left at (x, y); {@code alpha} 0..1 fades the panel and numbers. */
	private void drawRow(DrawContext context, int x, int y, List<ItemStack> pieces, float alpha) {
		int w = rowWidth(pieces);
		int h = rowHeight();
		int a = Math.round(255 * Math.max(0, Math.min(1, alpha)));
		if (a < 8) {
			return;
		}
		if (HudLook.hasBackground()) {
			HudLook.panel(context, x, y, w, h);
		} else {
			VeloDraw.fillRounded(context, x, y, w, h, 5, withAlpha(0xA0101014, a));
		}
		int cx = x + PAD;
		int sumLeft = 0, sumMax = 0;
		boolean unknown = false;
		for (ItemStack piece : pieces) {
			if (piece.isEmpty()) {
				continue;
			}
			float p = percent(piece);
			if (a > 90) {
				context.drawItemWithoutEntity(piece, cx + (CELL - 16) / 2, y + PAD);
			}
			int lineY = y + PAD + 18;
			if (p == -1) {
				unknown = true;
				drawCentered(context, "?", cx + CELL / 2, lineY, withAlpha(0xFFB8B8C0, a));
			} else if (p >= 0) {
				sumLeft += piece.getMaxDamage() - piece.getDamage();
				sumMax += piece.getMaxDamage();
				int color = 0xFF000000 | colorFor(p / 100f);
				if (style.equals("Bars")) {
					int bw = CELL - 4;
					VeloDraw.fillRounded(context, cx + 2, lineY, bw, 3, 1, withAlpha(0x50FFFFFF, a));
					VeloDraw.fillRounded(context, cx + 2, lineY, Math.max(2, Math.round(bw * p / 100f)), 3, 1, withAlpha(color, a));
				} else {
					drawCentered(context, Math.round(p) + "", cx + CELL / 2, lineY, withAlpha(color, a));
				}
			}
			cx += CELL;
		}
		if (showTotal) {
			String total = sumMax > 0 ? Math.round(100f * sumLeft / sumMax) + "%" : unknown ? "?" : "-";
			int color = sumMax > 0 ? 0xFF000000 | colorFor((float) sumLeft / sumMax) : 0xFFB8B8C0;
			int tx = cx + 6;
			int ty = y + (h - HudLook.lineHeight()) / 2;
			context.fill(cx + 2, y + PAD + 2, cx + 3, y + h - PAD - 2, withAlpha(0x30FFFFFF, a));
			text(context, total, tx, ty, withAlpha(color, a));
		}
	}

	private static void drawCentered(DrawContext context, String s, int cx, int y, int color) {
		text(context, s, cx - textWidth(s) / 2, y, color);
	}

	/** HUD Style's font when it's on, else Inter - never the pixel font by default. */
	private static void text(DrawContext context, String s, int x, int y, int color) {
		if (HudLook.on()) {
			HudLook.draw(context, s, x, y, color);
		} else {
			HudLook.text(context, net.veloclient.velo.client.gui.title.MenuKit.ui(s), x, y + 1, color);
		}
	}

	private static int textWidth(String s) {
		return HudLook.on() ? HudLook.measure(s) : HudLook.width(net.veloclient.velo.client.gui.title.MenuKit.ui(s));
	}

	private static int withAlpha(int argb, int alpha) {
		int a = (argb >>> 24) * alpha / 255;
		return a << 24 | (argb & 0xFFFFFF);
	}

	/** The player whose armor the indicator shows, and how visible it is (0..1). */
	private LivingEntity target() {
		if (targetId == Integer.MIN_VALUE || tick - targetTick > holdTicks() + 10) {
			return null;
		}
		Entity e = PvpCompat.entityById(targetId);
		return e instanceof LivingEntity living && living.isAlive() ? living : null;
	}

	private int holdTicks() {
		return (int) Math.round(holdSeconds * 20);
	}

	private float fade() {
		long since = tick - targetTick;
		return since <= holdTicks() ? 1f : Math.max(0f, 1f - (since - holdTicks()) / 10f);
	}

	private static List<ItemStack> sample;

	/** Example armor for the HUD editor and the R-Shift preview (made once). */
	private static List<ItemStack> sample() {
		if (sample == null) {
			sample = makeSample();
		}
		return sample;
	}

	private static List<ItemStack> makeSample() {
		List<ItemStack> list = new ArrayList<>();
		String[] ids = {"minecraft:netherite_helmet", "minecraft:diamond_chestplate", "minecraft:diamond_leggings", "minecraft:netherite_boots"};
		float[] left = {0.82f, 0.46f, 0.21f, 0.08f};
		for (int i = 0; i < 4; i++) {
			ItemStack stack = PvpCompat.itemStack(ids[i]);
			int damage = Math.round(stack.getMaxDamage() * (1 - left[i]));
			//? if <26.1 {
			stack.setDamage(damage);
			//?} else {
			/*stack.setDamageValue(damage);
			*///?}
			list.add(stack);
		}
		return list;
	}

	// ------------------------------------------------------------------ HUD element

	@Override
	public void render(DrawContext context, int x, int y, float tickDelta) {
		if (!hudElement) {
			return;
		}
		LivingEntity target = target();
		if (target == null) {
			if (net.veloclient.velo.client.hud.HudSample.active()) {
				drawRow(context, x, y, sample(), 1f);
			}
			return;
		}
		drawRow(context, x, y, PvpCompat.armor(target), fade());
	}

	@Override
	public int width() {
		if (!hudElement) {
			return 0;
		}
		LivingEntity target = target();
		return rowWidth(target == null ? sample() : PvpCompat.armor(target));
	}

	@Override
	public int height() {
		return hudElement ? rowHeight() : 0;
	}

	// ------------------------------------------------------------------ above the head (every frame, outside the HUD cache)

	public static void renderAboveHead(DrawContext context, int screenWidth, int screenHeight) {
		OpponentArmorModule m = instance;
		if (m == null || !m.isEnabled() || !m.aboveHead || enemyArmorAddonOn()) {
			return;
		}
		LivingEntity target = m.target();
		if (target == null) {
			return;
		}
		List<ItemStack> pieces = PvpCompat.armor(target);
		boolean any = false;
		for (ItemStack piece : pieces) {
			any |= !piece.isEmpty();
		}
		if (!any) {
			return;
		}
		double[] p = PvpCompat.renderPos(target);
		float[] at = ClientCompat.project(ClientCompat.cameraView(p[0], p[1] + 1.8 + m.headHeight, p[2]), screenWidth, screenHeight);
		if (at == null) {
			return;
		}
		double distance = Math.max(1, PvpCompat.distanceTo(target));
		float scale = (float) (Math.max(0.55, Math.min(1.0, 7.0 / distance)) * m.indicatorSize);
		int w = m.rowWidth(pieces);
		int h = m.rowHeight();
		context.getMatrices().pushMatrix();
		context.getMatrices().translate(at[0], at[1]);
		context.getMatrices().scale(scale, scale);
		try {
			m.drawRow(context, -w / 2, -h, pieces, m.fade());
		} finally {
			context.getMatrices().popMatrix();
		}
	}

	/**
	 * The Velo+ addon module "Enemy Armor" already puts armor info over heads (in the name tag lines): while it's on,
	 * the above-head row stays off so nobody gets two rows. Looked up by id - the addon jar is optional. The tint and
	 * the HUD element are unaffected.
	 */
	private static boolean enemyArmorAddonOn() {
		return net.veloclient.velo.module.ModuleRegistry.get("enemy-armor")
				.map(net.veloclient.velo.module.Module::isEnabled).orElse(false);
	}

	// ------------------------------------------------------------------ the R-Shift preview: a fight, with your settings

	private static final double HIT_SECONDS = 0.75;
	private static List<ItemStack> fighting;

	/**
	 * An opponent being hit again and again: their armor wears down and takes the tint exactly as in game (same colours,
	 * thresholds, look and flashing), with the indicators that are switched on - over the head, and as the HUD element.
	 */
	public static void drawPreview(DrawContext context, int x, int y, int width, int height) {
		OpponentArmorModule m = instance;
		if (m == null) {
			return;
		}
		if (fighting == null) {
			fighting = makeSample();
		}
		double now = System.nanoTime() / 1e9;
		// eight hits, then a breath, then a fresh set
		int step = (int) (now / HIT_SECONDS) % 11;
		double since = now % HIT_SECONDS / HIT_SECONDS;
		boolean hurt = step >= 1 && step <= 8 && since < 0.32;
		float[] wear = {0.095f, 0.11f, 0.12f, 0.125f};
		for (int i = 0; i < 4; i++) {
			ItemStack stack = fighting.get(i);
			int damage = Math.round(stack.getMaxDamage() * Math.min(0.95f, wear[i] * Math.min(step, 8)));
			//? if <26.1 {
			stack.setDamage(damage);
			//?} else {
			/*stack.setDamageValue(damage);
			*///?}
		}

		boolean numbers = m.aboveHead || m.hudElement;
		float size = (float) Math.max(0.7, Math.min(1.4, m.indicatorSize));
		int rowW = m.rowWidth(fighting);
		int rowH = m.rowHeight();
		int lift = (int) Math.round(2 + (m.headHeight - 0.3) * 6);
		int top = m.aboveHead ? Math.round(rowH * size) + lift + 8 : 14;
		int bottom = 18;
		// with the HUD row on the right, the figure keeps to the room left of it
		int hudX = Math.max(x + 4, x + width - rowW - 6);
		float unit = Math.max(1f, Math.min((height - top - bottom) / 33f, m.hudElement ? (hudX - x - 8) / 18f : width / 40f));
		int figureX = m.hudElement ? x + (hudX - x) / 2 : x + width / 2;
		if (m.aboveHead) {
			// a wide row can't centre over a figure near the edge: move the figure under the row, short of the HUD
			int under = Math.max(figureX, x + 3 + (int) Math.ceil(rowW * size / 2f));
			figureX = Math.min(under, m.hudElement ? Math.max(figureX, hudX - (int) (9 * unit) - 2) : under);
		}
		int shake = hurt ? (int) Math.round(Math.sin(since * 40) * 2) : 0;
		int figureY = y + top + Math.max(0, Math.round((height - top - bottom - 33 * unit) / 2f));

		context.getMatrices().pushMatrix();
		context.getMatrices().translate(figureX - 8 * unit + shake, figureY + unit);
		context.getMatrices().scale(unit, unit);
		m.drawFighter(context, fighting, hurt);
		context.getMatrices().popMatrix();

		// the sword that does it, and the sparks of the hit
		float swing = hurt ? (float) (1 - since / 0.32) : 0f;
		context.getMatrices().pushMatrix();
		context.getMatrices().translate(Math.max(x + 2f, figureX - 15 * unit) + swing * 7 * unit, figureY + 9 * unit);
		context.getMatrices().scale(unit / 2.4f, unit / 2.4f);
		context.drawItemWithoutEntity(PvpCompat.itemStack("minecraft:diamond_sword"), 0, 0);
		context.getMatrices().popMatrix();
		if (hurt) {
			float p = (float) (since / 0.32);
			for (int i = 0; i < 7; i++) {
				double angle = i * 0.9 + step;
				int s = Math.max(3, Math.round(3 * unit * (1 - p * 0.6f)));
				int px = (int) (figureX + Math.cos(angle) * (4 + p * 8) * unit);
				int py = (int) (figureY + 13 * unit + Math.sin(angle) * (3 + p * 6) * unit);
				context.drawTexture(net.minecraft.client.gl.RenderPipelines.GUI_TEXTURED,
						Identifier.of("minecraft", "textures/particle/critical_hit.png"), px - s / 2, py - s / 2, 0f, 0f, s, s, 8, 8, 8, 8, 0xFFFFFFFF);
			}
		}

		if (m.aboveHead) {
			context.getMatrices().pushMatrix();
			float half = rowW * size / 2f;
			float rowX = Math.max(x + 3 + half, Math.min(x + width - 3 - half, figureX + shake));
			context.getMatrices().translate(rowX, figureY - lift);
			context.getMatrices().scale(size, size);
			m.drawRow(context, -rowW / 2, -rowH, fighting, 1f);
			context.getMatrices().popMatrix();
		}
		if (m.hudElement) {
			int hy = y + height / 2 - rowH / 2 + 8;
			text(context, "HUD", hudX, hy - 12, 0xFFE8E8EE);
			m.drawRow(context, hudX, hy, fighting, 1f);
		}

		// what the colours mean, with the thresholds as set
		if (m.tint || numbers) {
			int[] colors = {m.green, m.yellow, m.orange, m.red};
			String[] labels = {Math.round(m.yellowBelow) + "%+", "<" + Math.round(m.yellowBelow) + "%", "<" + Math.round(m.orangeBelow) + "%",
					"<" + Math.round(m.redBelow) + "%"};
			int total = -8;
			for (String label : labels) {
				total += 9 + textWidth(label) + 8;
			}
			int lx = x + (width - total) / 2;
			int ly = y + height - 13;
			VeloDraw.fillRounded(context, lx - 6, ly - 3, total + 12, 14, 7, 0x8C101014);
			for (int i = 0; i < 4; i++) {
				VeloDraw.fillRounded(context, lx, ly + 1, 6, 6, 3, 0xFF000000 | colors[i]);
				text(context, labels[i], lx + 9, ly - 1, 0xFFE8E8EE);
				lx += 9 + textWidth(labels[i]) + 8;
			}
		}
	}

	/** The opponent from the front, 16 x 32 model pixels: your skin with the armor over it, tinted as the game would. */
	private void drawFighter(DrawContext context, List<ItemStack> pieces, boolean hurt) {
		Identifier skin = net.veloclient.velo.client.gui.widget.SkinModelPreview.currentTexture();
		int flash = hurt ? 0xFFFF7A7A : 0xFFFFFFFF;
		// skin: head and hat, body, arms, legs
		part(context, skin, 4, 0, 8, 8, 8, 8, 8, 8, 64, false, flash);
		part(context, skin, 4, 0, 8, 8, 40, 8, 8, 8, 64, false, flash);
		part(context, skin, 4, 8, 8, 12, 20, 20, 8, 12, 64, false, flash);
		part(context, skin, 0, 8, 4, 12, 44, 20, 4, 12, 64, false, flash);
		part(context, skin, 12, 8, 4, 12, 36, 52, 4, 12, 64, false, flash);
		part(context, skin, 4, 20, 4, 12, 4, 20, 4, 12, 64, false, flash);
		part(context, skin, 8, 20, 4, 12, 20, 52, 4, 12, 64, false, flash);
		String[] materials = {"netherite", "diamond", "diamond", "netherite"};
		for (int slot : new int[] {2, 3, 1, 0}) {
			ItemStack stack = pieces.get(slot);
			int color = tint ? pieceColor(stack) : -1;
			boolean solid = color != -1 && solidLook();
			Identifier texture = armorTexture(solid ? "leather" : materials[slot], slot == 2);
			int ink = HitColorModule.multiply(color == -1 ? 0xFFFFFFFF : color, flash);
			switch (slot) {
				case 0 -> armor(context, texture, 3, -1, 10, 10, 8, 8, 8, 8, false, ink);
				case 1 -> {
					armor(context, texture, 3.5f, 7.5f, 9, 13, 20, 20, 8, 12, false, ink);
					armor(context, texture, -0.5f, 7.5f, 5, 13, 44, 20, 4, 12, false, ink);
					armor(context, texture, 11.5f, 7.5f, 5, 13, 44, 20, 4, 12, true, ink);
				}
				case 2 -> {
					armor(context, texture, 3.75f, 8, 8.5f, 12.5f, 20, 20, 8, 12, false, ink);
					armor(context, texture, 3.75f, 20, 4.5f, 11, 4, 20, 4, 11, false, ink);
					armor(context, texture, 7.75f, 20, 4.5f, 11, 4, 20, 4, 11, true, ink);
				}
				default -> {
					armor(context, texture, 3.5f, 20, 5, 12.5f, 4, 20, 4, 12, false, ink);
					armor(context, texture, 7.5f, 20, 5, 12.5f, 4, 20, 4, 12, true, ink);
				}
			}
		}
	}

	private static Identifier armorTexture(String material, boolean legs) {
		//? if >=1.21.2 {
		return Identifier.of("minecraft", "textures/entity/equipment/" + (legs ? "humanoid_leggings" : "humanoid") + "/" + material + ".png");
		//?} else {
		/*return Identifier.of("minecraft", "textures/models/armor/" + material + "_layer_" + (legs ? 2 : 1) + ".png");
		*///?}
	}

	/** An armor piece (64x32 texture) a little larger than the body part under it. */
	private static void armor(DrawContext context, Identifier texture, float x, float y, float w, float h, int u, int v, int uw, int vh,
			boolean mirrored, int color) {
		context.getMatrices().pushMatrix();
		context.getMatrices().translate(x, y);
		context.getMatrices().scale(w / uw, h / vh);
		part(context, texture, 0, 0, uw, vh, u, v, uw, vh, 32, mirrored, color);
		context.getMatrices().popMatrix();
	}

	private static void part(DrawContext context, Identifier texture, int x, int y, int w, int h, int u, int v, int uw, int vh,
			int textureHeight, boolean mirrored, int color) {
		if (!mirrored) {
			context.drawTexture(net.minecraft.client.gl.RenderPipelines.GUI_TEXTURED, texture, x, y, (float) u, (float) v, w, h, uw, vh, 64, textureHeight, color);
			return;
		}
		// column by column, right to left
		for (int i = 0; i < uw; i++) {
			context.drawTexture(net.minecraft.client.gl.RenderPipelines.GUI_TEXTURED, texture, x + i, y, (float) (u + uw - 1 - i), (float) v, 1, h, 1, vh, 64,
					textureHeight, color);
		}
	}

	@Override
	public List<ConfigField> configFields() {
		List<ConfigField> fields = new ArrayList<>();
		fields.add(new ConfigField.HeaderField("Durability Tint"));
		fields.add(new ConfigField.ToggleField("Durability Tint", () -> tint, v -> tint = v));
		fields.add(new ConfigField.ChoiceField("Tint Look", List.of("Solid Color", "Blend With Armor"), () -> look, v -> look = v));
		fields.add(new ConfigField.ChoiceField("Tint Whose Armor", WHO, () -> who, v -> who = v));
		fields.add(new ConfigField.ToggleField("Tint Your Own Armor", () -> ownArmor, v -> ownArmor = v));
		fields.add(new ConfigField.ToggleField("Only In Combat", () -> onlyInCombat, v -> onlyInCombat = v));
		fields.add(new ConfigField.ToggleField("Tint Undamaged Pieces", () -> tintUndamaged, v -> tintUndamaged = v));
		fields.add(new ConfigField.ToggleField("Tint Elytra", () -> tintElytra, v -> tintElytra = v));
		fields.add(new ConfigField.ToggleField("Smooth Colors", () -> smooth, v -> smooth = v));
		fields.add(new ConfigField.SliderField("Tint Strength", 0.1, 1.0, () -> intensity, v -> intensity = v, v -> Math.round(v * 100) + "%"));
		fields.add(new ConfigField.SliderField("Yellow Below", 5, 100, () -> yellowBelow, v -> yellowBelow = Math.round(v), v -> Math.round(v) + "%"));
		fields.add(new ConfigField.SliderField("Orange Below", 5, 100, () -> orangeBelow, v -> orangeBelow = Math.round(v), v -> Math.round(v) + "%"));
		fields.add(new ConfigField.SliderField("Red Below", 1, 100, () -> redBelow, v -> redBelow = Math.round(v), v -> Math.round(v) + "%"));
		fields.add(new ConfigField.SliderField("Flash Below", 0, 30, () -> flashBelow, v -> flashBelow = Math.round(v),
				v -> Math.round(v) == 0 ? "Off" : Math.round(v) + "%"));
		fields.add(new ConfigField.ColorField("Healthy Color", () -> green, v -> green = v & 0xFFFFFF, false));
		fields.add(new ConfigField.ColorField("Yellow Color", () -> yellow, v -> yellow = v & 0xFFFFFF, false));
		fields.add(new ConfigField.ColorField("Orange Color", () -> orange, v -> orange = v & 0xFFFFFF, false));
		fields.add(new ConfigField.ColorField("Red Color", () -> red, v -> red = v & 0xFFFFFF, false));
		fields.add(new ConfigField.HeaderField("Indicator"));
		fields.add(new ConfigField.ToggleField("Above-Head Indicator", () -> aboveHead, v -> aboveHead = v));
		fields.add(new ConfigField.ToggleField("HUD Element", () -> hudElement, v -> hudElement = v));
		fields.add(new ConfigField.ChoiceField("Indicator Style", STYLES, () -> style, v -> style = v));
		fields.add(new ConfigField.ToggleField("Show Total", () -> showTotal, v -> showTotal = v));
		fields.add(new ConfigField.ToggleField("Also The Player You Look At", () -> lookedAt, v -> lookedAt = v));
		fields.add(new ConfigField.SliderField("Keep Showing After Fight (s)", 1, 15, () -> holdSeconds, v -> holdSeconds = Math.round(v),
				v -> Math.round(v) + "s"));
		fields.add(new ConfigField.SliderField("Height Above Head", 0.3, 2.0, () -> headHeight, v -> headHeight = v,
				v -> String.format(java.util.Locale.ROOT, "%.1f", v)));
		fields.add(new ConfigField.SliderField("Indicator Size", 0.6, 1.6, () -> indicatorSize, v -> indicatorSize = v, v -> Math.round(v * 100) + "%"));
		return fields;
	}

	/** Dev tour: tint everyone, both indicators on, and show this player's armor right away (no fight needed). */
	public static void tourTarget(int entityId) {
		OpponentArmorModule m = instance;
		if (m != null) {
			m.setEnabled(true);
			m.who = "All Players";
			m.aboveHead = true;
			m.hudElement = true;
			m.targetId = entityId;
			m.targetTick = m.tick;
		}
	}
}
