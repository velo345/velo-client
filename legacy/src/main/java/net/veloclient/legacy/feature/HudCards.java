package net.veloclient.legacy.feature;

import net.minecraft.client.Minecraft;
import net.minecraft.client.render.platform.GlStateManager;
import net.veloclient.legacy.ui.Gfx;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * HUD cards: elements with the same {@code card} id share one plate, side by side or stacked. The first one draws the whole
 * card, the others are skipped. Also the plate behind elements that bring none ({@code plated}).
 */
public final class HudCards {

	private static final int GAP = 1;

	private HudCards() {
	}

	public static List<LegacyModule> members(LegacyModule m) {
		if (m.card == null) {
			return List.of(m);
		}
		List<LegacyModule> members = new ArrayList<>(4);
		for (LegacyModule other : Modules.all()) {
			if (other.hud && other.enabled && m.card.equals(other.card)) {
				members.add(other);
			}
		}
		members.sort(Comparator.comparingInt(o -> o.cardOrder));
		return members;
	}

	public static boolean isFollower(LegacyModule m) {
		if (m.card == null) {
			return false;
		}
		List<LegacyModule> members = members(m);
		return !members.isEmpty() && members.get(0) != m;
	}

	public static boolean isCard(LegacyModule m) {
		return m.card != null && members(m).size() > 1;
	}

	/** Draws {@code leader} at the origin, alone or as its card; returns the unscaled size. */
	static int[] render(Minecraft mc, LegacyModule leader, boolean preview) {
		List<LegacyModule> members = members(leader);
		if (members.size() < 2) {
			return one(mc, leader, 0, 0, preview);
		}
		boolean column = leader.cardColumn;
		int[] total = size(members, column);
		if (total[0] > 0) {
			HudKit.panel(0, 0, total[0], total[1]);
		}
		HudKit.inCard = true;
		try {
			int at = 0;
			for (LegacyModule m : members) {
				int x = column ? 0 : at;
				int y = column ? at : Math.max(0, (total[1] - m.rawH) / 2);
				if (at > 0 && m.rawW > 0) {
					HudKit.divider(column ? 0 : at - GAP, column ? at - GAP : 0, column ? total[0] : total[1], column);
				}
				GlStateManager.enableBlend();
				GlStateManager.color4f(1f, 1f, 1f, 1f);
				one(mc, m, x, y, preview);
				int step = column ? m.rawH : m.rawW;
				if (step > 0) {
					at += step + GAP;
				}
			}
		} finally {
			HudKit.inCard = false;
		}
		return size(members, column);
	}

	private static int[] size(List<LegacyModule> members, boolean column) {
		int w = 0;
		int h = 0;
		for (LegacyModule m : members) {
			if (m.rawW <= 0 || m.rawH <= 0) {
				continue;
			}
			if (column) {
				w = Math.max(w, m.rawW);
				h += m.rawH + (h > 0 ? GAP : 0);
			} else {
				w += m.rawW + (w > 0 ? GAP : 0);
				h = Math.max(h, m.rawH);
			}
		}
		return new int[] {w, h};
	}

	/** One element at x/y; a plated one gets its plate here, as big as it drew last frame. */
	private static int[] one(Minecraft mc, LegacyModule m, int x, int y, boolean preview) {
		boolean plate = m.plated && HudKit.hasBackground();
		int padX = plate ? 8 : 0;
		int padY = plate ? 4 : 0;
		if (plate && m.rawW > 0) {
			HudKit.panel(x, y, m.rawW, m.rawH);
		}
		GlStateManager.enableBlend();
		int[] size = m.render(mc, x + padX, y + padY, preview);
		m.rawW = size[0] > 0 ? size[0] + padX * 2 : 0;
		m.rawH = size[1] > 0 ? size[1] + padY * 2 : 0;
		return new int[] {m.rawW, m.rawH};
	}

	/** Puts {@code moving} (alone or with its card) onto {@code target}'s card, before or after what is there. */
	public static void join(LegacyModule target, LegacyModule moving, boolean column, boolean before) {
		List<LegacyModule> there = new ArrayList<>(members(target));
		List<LegacyModule> coming = new ArrayList<>(members(moving));
		if (there.contains(moving)) {
			return;
		}
		boolean direction = there.size() > 1 ? target.cardColumn : column;
		String id = there.size() > 1 ? target.card : target.id + "-" + moving.id;
		List<LegacyModule> all = new ArrayList<>(there);
		all.addAll(before ? 0 : all.size(), coming);
		LegacyModule spot = there.get(0);
		float hx = spot.hx;
		float hy = spot.hy;
		float scale = spot.scale;
		for (int i = 0; i < all.size(); i++) {
			LegacyModule m = all.get(i);
			m.card = id;
			m.cardOrder = i;
			m.cardColumn = direction;
			m.hx = hx;
			m.hy = hy;
			m.scale = scale;
		}
		Modules.saveSoon();
	}

	/** The members follow their leader after it was moved or scaled. */
	public static void sync(LegacyModule m) {
		for (LegacyModule other : members(m)) {
			other.hx = m.hx;
			other.hy = m.hy;
			other.scale = m.scale;
		}
	}

	/** The member drawn at a point inside the card (GUI units from the card's corner). */
	public static LegacyModule memberAt(LegacyModule leader, float localX, float localY) {
		boolean column = leader.cardColumn;
		float at = 0;
		LegacyModule last = leader;
		for (LegacyModule m : members(leader)) {
			if (m.rawW <= 0) {
				continue;
			}
			last = m;
			at += (column ? m.rawH : m.rawW) + GAP;
			if ((column ? localY : localX) / leader.scale < at) {
				return m;
			}
		}
		return last;
	}

	/** Takes {@code m} out of its card and puts it at a screen fraction. */
	public static void leave(LegacyModule m, float hx, float hy) {
		List<LegacyModule> rest = new ArrayList<>(members(m));
		rest.remove(m);
		m.card = null;
		m.hx = hx;
		m.hy = hy;
		if (rest.size() == 1) {
			rest.get(0).card = null;
		}
		Modules.saveSoon();
	}

	/** All members out again, spread so they don't sit on top of each other. */
	public static void split(LegacyModule leader, int sw, int sh) {
		List<LegacyModule> members = new ArrayList<>(members(leader));
		boolean column = leader.cardColumn;
		float at = 0;
		for (LegacyModule m : members) {
			m.card = null;
			m.hx = Math.min(0.95f, leader.hx + (column ? 0 : at / sw));
			m.hy = Math.min(0.95f, leader.hy + (column ? at / sh : 0));
			at += ((column ? m.rawH : m.rawW) + 3) * m.scale;
		}
		Modules.saveSoon();
	}
}
