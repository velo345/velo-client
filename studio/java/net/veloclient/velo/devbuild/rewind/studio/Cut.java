package net.veloclient.velo.devbuild.rewind.studio;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A recording's cut-out: who is lifted off the world, what is behind them and the outline around them. Lengths are in
 * pixels of a picture 1080 high.
 */
public final class Cut {

	public static final List<String> STAY = List.of("Players", "Everyone", "Chosen ones", "All but the sky");
	public static final List<String> BACKS = List.of("The world", "Color", "Green screen", "Blue screen", "Image or video", "Transparent");
	public static final int PLAYERS = 0;
	public static final int EVERYONE = 1;
	public static final int CHOSEN = 2;
	public static final int SKY = 3;
	public static final int WORLD = 0;
	public static final int COLOR = 1;
	public static final int GREEN = 2;
	public static final int BLUE = 3;
	public static final int MEDIA = 4;
	public static final int CLEAR = 5;

	public boolean on;
	public int stay;
	public int back;
	/** For "Chosen ones": their uuids. */
	public List<String> who = new ArrayList<>();
	public Anim values = new Anim();
	/** The picture or video behind them. */
	public StudioProject.Item media;

	public static final List<Param> PARAMS = List.of(
			Param.color("color", "Color", "Color", 0x2A6BFF),
			Param.color("color2", "Second color", "Color", 0x0B1030),
			Param.angle("angle", "Direction", "Color", 90),
			Param.num("blur", "Blur", "Background", 0, 80, 0.5, 0, "px"),
			Param.num("bright", "Brightness", "Background", 0, 2, 0.01, 1, "%"),
			Param.num("sat", "Color", "Background", 0, 2, 0.01, 1, "%"),
			Param.pct("tint", "Tint", "Background", 0),
			Param.color("tint_color", "Tint color", "Background", 0x2A6BFF),
			Param.num("line", "Width", "Outline", 0, 60, 0.5, 0, "px"),
			Param.color("line_color", "Color", "Outline", 0xFFFFFF),
			Param.color("line_color2", "Second color", "Outline", 0xFFFFFF),
			Param.angle("line_angle", "Direction", "Outline", 90),
			Param.num("line_soft", "Softness", "Outline", 0, 30, 0.5, 0, "px"),
			Param.num("ring", "Second line", "Outline", 0, 60, 0.5, 0, "px"),
			Param.color("ring_color", "Its color", "Outline", 0x000000),
			Param.num("glow", "Strength", "Glow", 0, 2, 0.01, 0, "%"),
			Param.num("glow_size", "Size", "Glow", 1, 160, 1, 50, "px"),
			Param.color("glow_color", "Color", "Glow", 0x4DA3FF),
			Param.pct("shadow", "Strength", "Shadow", 0),
			Param.num("shadow_x", "Right", "Shadow", -200, 200, 1, 14, "px"),
			Param.num("shadow_y", "Down", "Shadow", -200, 200, 1, 14, "px"),
			Param.num("shadow_blur", "Softness", "Shadow", 0, 120, 1, 18, "px"),
			Param.color("shadow_color", "Color", "Shadow", 0x000000),
			Param.num("own_bright", "Brightness", "Themselves", 0, 2, 0.01, 1, "%"),
			Param.num("own_contrast", "Contrast", "Themselves", 0, 2, 0.01, 1, "%"),
			Param.num("own_sat", "Color", "Themselves", 0, 2, 0.01, 1, "%"),
			Param.num("rim", "Edge light", "Themselves", 0, 2, 0.01, 0, "%"),
			Param.color("rim_color", "Its color", "Themselves", 0xFFFFFF),
			Param.num("rim_size", "Its size", "Themselves", 1, 40, 0.5, 8, "px"),
			Param.num("edge", "Grow / shrink", "Edge", -6, 6, 0.1, 0, "px"),
			Param.num("feather", "Softness", "Edge", 0, 20, 0.1, 0, "px"));

	/** What a new cut-out gets: the plain white line that nearly every thumbnail has. */
	public static final String SIMPLE = "Simple white";
	private static final Map<String, Param> BY_ID = new LinkedHashMap<>();
	private static final Map<String, Map<String, Double>> STYLES = new LinkedHashMap<>();
	private static final List<String> STYLED = List.of("Outline", "Glow", "Shadow");

	static {
		PARAMS.forEach(p -> BY_ID.put(p.id(), p));
		style(SIMPLE, "line", 9);
		style("None");
		style("Sticker", "line", 12, "shadow", 0.45);
		style("Thick white", "line", 22);
		style("Thin white", "line", 4);
		style("Black line", "line", 10, "line_color", 0x000000, "line_color2", 0x000000);
		style("White and black", "line", 12, "ring", 10);
		style("Yellow pop", "line", 14, "line_color", 0xFFE11A, "line_color2", 0xFFE11A, "ring", 7, "shadow", 0.5);
		style("Red alert", "line", 12, "line_color", 0xFF2A2A, "line_color2", 0xFF2A2A, "glow", 1, "glow_color", 0xFF1010, "glow_size", 60);
		style("Gold", "line", 12, "line_color", 0xFFF3B0, "line_color2", 0xD98A00, "glow", 0.7, "glow_color", 0xFFB020, "glow_size", 70);
		style("Fire", "line", 9, "line_color", 0xFFE04A, "line_color2", 0xFF3A00, "line_soft", 5, "glow", 1.4, "glow_color", 0xFF4A00, "glow_size", 90);
		style("Ice", "line", 9, "line_color", 0xFFFFFF, "line_color2", 0x6FD3FF, "glow", 1, "glow_color", 0x4DC3FF, "glow_size", 70);
		style("Neon blue", "line", 5, "line_color", 0xDFF6FF, "line_color2", 0xDFF6FF, "ring", 3, "ring_color", 0x18A8FF, "glow", 1.5, "glow_color", 0x1890FF, "glow_size", 70);
		style("Neon pink", "line", 5, "line_color", 0xFFE6FA, "line_color2", 0xFFE6FA, "ring", 3, "ring_color", 0xFF3AC8, "glow", 1.5, "glow_color", 0xFF20B0, "glow_size", 70);
		style("Neon green", "line", 5, "line_color", 0xEEFFE6, "line_color2", 0xEEFFE6, "ring", 3, "ring_color", 0x3AFF5A, "glow", 1.5, "glow_color", 0x20FF50, "glow_size", 70);
		style("Pink to blue", "line", 12, "line_color", 0xFF4FD8, "line_color2", 0x3A8CFF, "line_angle", 60, "glow", 0.6, "glow_color", 0x9A6BFF);
		style("Holy light", "glow", 1.6, "glow_color", 0xFFF6D8, "glow_size", 130);
		style("Dark aura", "glow", 1.6, "glow_color", 0x000000, "glow_size", 110);
		style("Purple aura", "glow", 1.8, "glow_color", 0x8A2BFF, "glow_size", 120);
		style("Drop shadow", "shadow", 0.7, "shadow_x", 18, "shadow_y", 18, "shadow_blur", 26);
		style("Hard shadow", "shadow", 1, "shadow_x", 16, "shadow_y", 16, "shadow_blur", 0);
	}

	private static void style(String name, Object... v) {
		Map<String, Double> m = new LinkedHashMap<>();
		for (int i = 0; i < v.length; i += 2) {
			m.put((String) v[i], ((Number) v[i + 1]).doubleValue());
		}
		STYLES.put(name, m);
	}

	/** The outline, glow and shadow as they are at {@code t}, to keep as a style of one's own. */
	public Map<String, Double> styled(double t) {
		Map<String, Double> m = new LinkedHashMap<>();
		for (Param p : PARAMS) {
			if (STYLED.contains(p.group()) && Math.abs(values.get(p, t) - p.def()) > 1e-6) {
				m.put(p.id(), values.get(p, t));
			}
		}
		return m;
	}

	/** Whether these values are that style. */
	public boolean is(Map<String, Double> style) {
		for (Param p : PARAMS) {
			if (STYLED.contains(p.group()) && (values.animated(p.id()) || Math.abs(values.get(p, 0) - style.getOrDefault(p.id(), p.def())) > 1e-6)) {
				return false;
			}
		}
		return true;
	}

	public static Param param(String id) {
		return BY_ID.get(id);
	}

	/** A new one as most want it: switched on, with a plain white line. */
	public static Cut fresh() {
		Cut c = new Cut();
		c.on = true;
		c.style(STYLES.get(SIMPLE));
		return c;
	}

	/** Ready-made outlines, glows and shadows. */
	public static Map<String, Map<String, Double>> styles() {
		return STYLES;
	}

	public void style(Map<String, Double> style) {
		for (Param p : PARAMS) {
			if (STYLED.contains(p.group())) {
				values.clear(p.id());
				values.base.remove(p.id());
			}
		}
		values.base.putAll(style);
	}

	/** The style these values are, or "Custom". */
	public String style() {
		for (var s : STYLES.entrySet()) {
			if (is(s.getValue())) {
				return s.getKey();
			}
		}
		return "Custom";
	}

	public double get(String id, double t) {
		return values.get(BY_ID.get(id), t);
	}

	/** Whether the world itself is gone. */
	public boolean replaces() {
		return on && back != WORLD && stay != SKY;
	}
}
