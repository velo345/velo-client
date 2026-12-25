package net.veloclient.velo.devbuild.rewind.studio;

import java.util.List;

/**
 * One value the user can set and animate. The inspector is drawn from these lists alone, so a new effect only needs a
 * Param here and the code that reads it.
 */
public record Param(String id, String label, String group, Type type, double min, double max, double step, double def, String unit, List<String> options) {

	public enum Type { NUMBER, ANGLE, COLOR, TOGGLE, CHOICE }

	public static Param num(String id, String label, String group, double min, double max, double step, double def, String unit) {
		return new Param(id, label, group, Type.NUMBER, min, max, step, def, unit, List.of());
	}

	/** 0..1 shown as percent. */
	public static Param pct(String id, String label, String group, double def) {
		return new Param(id, label, group, Type.NUMBER, 0, 1, 0.01, def, "%", List.of());
	}

	/** -1..1 shown as percent, 0 = off. */
	public static Param both(String id, String label, String group) {
		return new Param(id, label, group, Type.NUMBER, -1, 1, 0.01, 0, "%", List.of());
	}

	public static Param angle(String id, String label, String group, double def) {
		return new Param(id, label, group, Type.ANGLE, -180, 180, 1, def, "°", List.of());
	}

	public static Param color(String id, String label, String group, int rgb) {
		return new Param(id, label, group, Type.COLOR, 0, 0xFFFFFF, 1, rgb & 0xFFFFFF, "", List.of());
	}

	public static Param toggle(String id, String label, String group, boolean on) {
		return new Param(id, label, group, Type.TOGGLE, 0, 1, 1, on ? 1 : 0, "", List.of());
	}

	public static Param choice(String id, String label, String group, int def, List<String> options) {
		return new Param(id, label, group, Type.CHOICE, 0, options.size() - 1, 1, def, "", options);
	}

	public double clamp(double v) {
		return type == Type.ANGLE ? v : Math.max(min, Math.min(max, v));
	}

	public String show(double v) {
		return switch (type) {
			case COLOR -> String.format("#%06X", (int) v & 0xFFFFFF);
			case TOGGLE -> v >= 0.5 ? "On" : "Off";
			case CHOICE -> options.get((int) Math.max(0, Math.min(options.size() - 1, Math.round(v))));
			default -> {
				if ("%".equals(unit)) {
					yield Math.round(v * 100) + "%";
				}
				String s = step >= 1 ? String.valueOf(Math.round(v)) : String.format(java.util.Locale.ROOT, step >= 0.1 ? "%.1f" : "%.2f", v);
				yield s + unit;
			}
		};
	}

	/** What the user typed ("50%", "#ff8800", "12.5") as a value, or null. */
	public Double parse(String text) {
		String s = text.trim().replace(',', '.');
		try {
			if (type == Type.COLOR) {
				return (double) (Integer.parseInt(s.startsWith("#") ? s.substring(1) : s, 16) & 0xFFFFFF);
			}
			if (!unit.isEmpty() && s.endsWith(unit)) {
				s = s.substring(0, s.length() - unit.length()).trim();
			}
			double v = Double.parseDouble(s);
			return Double.isFinite(v) ? clamp("%".equals(unit) ? v / 100 : v) : null;
		} catch (NumberFormatException e) {
			return null;
		}
	}
}
