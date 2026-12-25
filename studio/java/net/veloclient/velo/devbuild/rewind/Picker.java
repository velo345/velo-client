package net.veloclient.velo.devbuild.rewind;

import net.veloclient.velo.client.util.Keys;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

/** A long list to search in: ids like minecraft:iron_golem. Enter takes the first. */
abstract class Picker extends Ui.Popup {
	private final String hint;
	private final Collection<String> all;
	private String find = "";
	/** Room between the field and the list. */
	double top;

	Picker(String hint, Collection<String> all, Ui ui, double mx, double my) {
		this.hint = hint;
		this.all = all;
		w = 190;
		quick = true;
		h = 270;
		x = Math.max(6, Math.min(mx, ui.c.w - 216));
		y = Math.max(6, Math.min(my, ui.c.h - h - 6));
	}

	abstract void chosen(String id);

	boolean shows(String id) {
		return true;
	}

	void first(String typed, List<String> to) {
	}

	void above(Ui u) {
	}

	String label(String id) {
		return GuiLibrary.pretty(id);
	}

	String icon(String id) {
		return null;
	}

	@Override
	void draw(Ui u) {
		Canvas c = u.c;
		if (fresh) {
			u.type("picker find", "");
		}
		boolean enter = u.keys.contains(Keys.ENTER) || u.keys.contains(Keys.KP_ENTER);
		String s = u.field("picker find", find, hint, x + 7, y + 7, w - 14, 20, true);
		if (s != null) {
			find = s;
		}
		above(u);
		String typed = find.strip();
		String q = typed.toLowerCase(Locale.ROOT).replace(' ', '_');
		List<String> l = new ArrayList<>();
		first(typed, l);
		int own = l.size();
		for (String t : all) {
			String name = t.substring(t.indexOf(':') + 1);
			if (shows(t) && t.contains(q)) {
				// what begins with it comes first
				if (!q.isEmpty() && name.startsWith(q)) {
					l.add(own++, t);
				} else {
					l.add(t);
				}
			}
		}
		double ly = y + 32 + top;
		double lh = h - 38 - top;
		double off = u.scroll("picker list", x, ly, w, lh, l.size() * 19 + 4);
		c.clip(x, ly, w, lh);
		String take = enter && !q.isEmpty() && !l.isEmpty() ? l.get(q.length() > 0 && l.size() > 1 && l.get(0).startsWith("player:") && l.get(1).endsWith(":" + q) ? 1 : 0) : null;
		for (int i = 0; i < l.size(); i++) {
			double ry = ly + i * 19 - off;
			if (!c.visible(x, ry, w, 19)) {
				continue;
			}
			String t = l.get(i);
			if (u.over(x + 4, ry, w - 8, 19)) {
				c.round(x + 4, ry, w - 8, 19, 4, Ui.HOVER);
			}
			String icon = icon(t);
			if (icon != null) {
				c.icon(icon, x + 15, ry + 9.5, 10, Ui.SOFT);
			}
			c.text(c.fit(label(t), w - 40, 9, Canvas.Face.TEXT), x + (icon == null ? 12 : 26), ry + 9.5, 9, Ui.TEXT);
			if (u.click("pick " + t, x + 4, ry, w - 8, 19)) {
				take = t;
			}
		}
		if (l.isEmpty()) {
			c.text("Nothing found", x + 12, ly + 10, 9, Ui.DIM);
		}
		c.unclip();
		u.bars();
		if (take != null) {
			chosen(take);
			u.close(this);
		}
	}
}
