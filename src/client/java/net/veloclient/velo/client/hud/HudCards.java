package net.veloclient.velo.client.hud;

import net.minecraft.client.gui.DrawContext;
import net.veloclient.velo.module.ModuleRegistry;
import net.veloclient.velo.module.Module;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Several HUD elements on one card (FPS next to the coordinates, ...). Every member keeps a card id and its place in the
 * card on its {@link HudPosition}; the first one that has something to show is the leader and stands for the whole card
 * (position, scale, layout), the others are drawn by it.
 */
public final class HudCards {

	/** Room between two members of a card. */
	private static final int GAP = 1;

	private HudCards() {
	}

	/**
	 * Card members found during the running HUD pass, by card id (null outside a pass). Every member asked for them again
	 * and again - each time a walk over all modules plus every member's width() and height(), so a card of four cost
	 * dozens of text layouts per element.
	 */
	private static Map<String, List<HudModule>> pass;
	private static final Map<String, List<HudModule>> PASS = new HashMap<>();

	/** Around one drawing of all HUD elements: the cards' members are looked up once. */
	static void beginPass() {
		PASS.clear();
		pass = PASS;
	}

	static void endPass() {
		pass = null;
		PASS.clear();
	}

	/** The members of {@code hud}'s card that show something right now, in order; just {@code hud} without a card. */
	public static List<HudModule> members(HudModule hud) {
		String card = hud.position().card();
		if (card == null) {
			return List.of(hud);
		}
		if (pass != null) {
			List<HudModule> known = pass.get(card);
			if (known != null) {
				return known;
			}
		}
		List<HudModule> members = new ArrayList<>(4);
		for (Module module : ModuleRegistry.all()) {
			if (module instanceof HudModule other && card.equals(other.position().card()) && other.isEnabled()
					&& other.showsNow() && other.width() > 0 && other.height() > 0) {
				members.add(other);
			}
		}
		members.sort(Comparator.comparingInt(m -> m.position().cardOrder()));
		if (pass != null) {
			pass.put(card, members);
		}
		return members;
	}

	/** True when another element draws this one as part of its card. */
	public static boolean isFollower(HudModule hud) {
		if (hud.position().card() == null) {
			return false;
		}
		List<HudModule> members = members(hud);
		return !members.isEmpty() && members.get(0) != hud;
	}

	public static boolean isCard(HudModule hud) {
		return hud.position().card() != null && members(hud).size() > 1;
	}

	/** Text extent each {@link Plated} element drew last frame: its plate is that big. */
	private static final Map<HudModule, int[]> DRAWN = new IdentityHashMap<>();

	private static int[] drawn(HudModule hud) {
		if (!(hud instanceof Plated plated && plated.wantsPlate()) || !HudLook.hasBackground()) {
			return null;
		}
		int[] size = DRAWN.get(hud);
		return size == null || size[0] == 0 ? null : size;
	}

	private static int wide(HudModule hud) {
		int[] size = drawn(hud);
		return size == null ? hud.width() : size[0] + HudLook.padX() * 2;
	}

	private static int tall(HudModule hud) {
		int[] size = drawn(hud);
		return size == null ? hud.height() : size[1] + HudLook.padY() * 2;
	}

	/** One element at x/y, with its plate when it brings none itself. */
	private static void one(DrawContext context, HudModule hud, int x, int y, float tickDelta) {
		if (!(hud instanceof Plated plated && plated.wantsPlate()) || !HudLook.hasBackground()) {
			hud.render(context, x, y, tickDelta);
			return;
		}
		if (drawn(hud) != null) {
			HudLook.panel(context, x, y, wide(hud), tall(hud));
		}
		int innerX = x + HudLook.padX();
		int innerY = y + HudLook.padY();
		HudLook.startTracking();
		try {
			hud.render(context, innerX, innerY, tickDelta);
		} finally {
			DRAWN.put(hud, HudLook.stopTracking(innerX, innerY));
		}
	}

	/** Unscaled width of the element, or of its whole card. */
	public static int width(HudModule hud) {
		List<HudModule> members = members(hud);
		if (members.size() < 2) {
			return wide(hud);
		}
		boolean column = hud.position().cardColumn();
		int total = 0;
		for (HudModule m : members) {
			total = column ? Math.max(total, wide(m)) : total + wide(m) + (total > 0 ? GAP : 0);
		}
		return total;
	}

	public static int height(HudModule hud) {
		List<HudModule> members = members(hud);
		if (members.size() < 2) {
			return tall(hud);
		}
		boolean column = hud.position().cardColumn();
		int total = 0;
		for (HudModule m : members) {
			total = column ? total + tall(m) + (total > 0 ? GAP : 0) : Math.max(total, tall(m));
		}
		return total;
	}

	/** Draws {@code leader} (unscaled, at x/y): alone, or its card with one plate behind all members. */
	public static void render(DrawContext context, HudModule leader, int x, int y, float tickDelta) {
		List<HudModule> members = members(leader);
		if (members.size() < 2) {
			one(context, leader, x, y, tickDelta);
			return;
		}
		card(context, members, leader.position().cardColumn(), x, y, width(leader), height(leader), tickDelta);
	}

	private static void card(DrawContext context, List<HudModule> members, boolean column, int x, int y, int w, int h, float tickDelta) {
		HudLook.panel(context, x, y, w, h);
		HudLook.enterCard();
		try {
			int at = 0;
			boolean previousText = false;
			for (HudModule m : members) {
				int mw = wide(m);
				int mh = tall(m);
				if (at > 0) {
					HudLook.divider(context, column ? x : x + at - GAP, column ? y + at - GAP : y, column ? w : h, column,
							previousText && text(mh));
				}
				previousText = text(mh);
				if (column) {
					one(context, m, x, y + at, tickDelta);
					at += mh + GAP;
				} else {
					one(context, m, x + at, y + (h - mh) / 2, tickDelta);
					at += mw + GAP;
				}
			}
		} finally {
			HudLook.leaveCard();
		}
	}

	/** A member one line high: the slant belongs between two of these, not beside a graph or a clock face. */
	private static boolean text(int height) {
		return height <= HudLook.lineHeight() + HudLook.padY() * 2 + 4;
	}

	/** Unscaled size of the card {@link #join} would make. */
	public static int[] joinedSize(HudModule target, HudModule moving, boolean column) {
		boolean direction = members(target).size() > 1 ? target.position().cardColumn() : column;
		List<HudModule> all = new ArrayList<>(members(target));
		all.addAll(members(moving));
		int w = 0;
		int h = 0;
		for (HudModule m : all) {
			w = direction ? Math.max(w, wide(m)) : w + wide(m) + (w > 0 ? GAP : 0);
			h = direction ? h + tall(m) + (h > 0 ? GAP : 0) : Math.max(h, tall(m));
		}
		return new int[] {w, h};
	}

	/** Draws the card {@link #join} would make, unscaled at x/y, without changing anything. */
	public static void preview(DrawContext context, HudModule target, HudModule moving, boolean column, boolean before, int x, int y, float tickDelta) {
		boolean direction = members(target).size() > 1 ? target.position().cardColumn() : column;
		List<HudModule> all = new ArrayList<>(members(target));
		all.addAll(before ? 0 : all.size(), members(moving));
		int[] size = joinedSize(target, moving, column);
		card(context, all, direction, x, y, size[0], size[1], tickDelta);
	}

	/** Puts {@code moving} (alone or with its card) onto {@code target}'s card, before or after what is there. */
	public static void join(HudModule target, HudModule moving, boolean column, boolean before) {
		List<HudModule> there = new ArrayList<>(members(target));
		List<HudModule> coming = new ArrayList<>(members(moving));
		if (there.contains(moving)) {
			return;
		}
		String card = target.position().card() != null ? target.position().card() : UUID.randomUUID().toString().substring(0, 8);
		// a card that already exists keeps its direction
		boolean direction = there.size() > 1 ? target.position().cardColumn() : column;
		there.addAll(before ? 0 : there.size(), coming);
		for (int i = 0; i < there.size(); i++) {
			there.get(i).position().setCard(card, i, direction);
		}
		sync(target);
		HudFrameCache.invalidate();
	}

	/** Every member takes over {@code hud}'s spot and size, so the card stays put whoever leads it. */
	public static void sync(HudModule hud) {
		if (hud.position().card() == null) {
			return;
		}
		for (HudModule m : members(hud)) {
			if (m != hud) {
				m.position().copySpot(hud.position());
			}
		}
	}

	/** Takes one element out of its card and puts it at x/y fractions. */
	public static void leave(HudModule hud, float xFraction, float yFraction) {
		List<HudModule> rest = new ArrayList<>(members(hud));
		hud.position().setCard(null, 0, false);
		rest.remove(hud);
		if (rest.size() == 1) {
			rest.get(0).position().setCard(null, 0, false);
		}
		hud.position().set(xFraction, yFraction);
		hud.position().setPlaced(true);
		HudFrameCache.invalidate();
	}

	/** Back to single elements, stacked where the card was. */
	public static void split(HudModule leader, int screenWidth, int screenHeight) {
		List<HudModule> members = new ArrayList<>(members(leader));
		float scale = leader.position().scale();
		int x = leader.position().resolveX(screenWidth, Math.round(width(leader) * scale));
		int y = leader.position().resolveY(screenHeight, Math.round(height(leader) * scale));
		for (HudModule m : members) {
			m.position().setCard(null, 0, false);
			int w = Math.round(wide(m) * scale);
			int h = Math.round(tall(m) * scale);
			m.position().set(screenWidth > w ? x / (float) (screenWidth - w) : 0f, screenHeight > h ? y / (float) (screenHeight - h) : 0f);
			m.position().setPlaced(true);
			y += h + 3;
		}
		HudFrameCache.invalidate();
	}

	/** The member of {@code leader}'s card under a point (element coordinates, unscaled), or null. */
	/** {x, y, width, height} of one member inside the card's unscaled box. */
	public static int[] memberBox(HudModule leader, HudModule member) {
		boolean column = leader.position().cardColumn();
		int at = 0;
		for (HudModule m : members(leader)) {
			if (m == member) {
				return column ? new int[] {0, at, width(leader), tall(m)} : new int[] {at, (height(leader) - tall(m)) / 2, wide(m), tall(m)};
			}
			at += (column ? tall(m) : wide(m)) + GAP;
		}
		return null;
	}

	public static HudModule memberAt(HudModule leader, double localX, double localY) {
		boolean column = leader.position().cardColumn();
		int at = 0;
		for (HudModule m : members(leader)) {
			at += (column ? tall(m) : wide(m)) + GAP;
			if ((column ? localY : localX) < at) {
				return m;
			}
		}
		return null;
	}
}
