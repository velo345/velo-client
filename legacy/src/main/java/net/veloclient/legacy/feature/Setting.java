package net.veloclient.legacy.feature;

/** One setting of a 1.8.9 module: a switch, a slider, a choice, a colour, a text or a key. */
public abstract class Setting {

	public final String name;
	/** The card it is grouped in on the module page ("Settings" when none). */
	public String group;
	/** Only shown when this returns true (e.g. options of a mode). */
	public java.util.function.BooleanSupplier visible = () -> true;

	Setting(String name) {
		this.name = name;
	}

	public Setting in(String group) {
		this.group = group;
		return this;
	}

	public static final class Choice extends Setting {
		public final java.util.List<String> options;
		public String value;

		public Choice(String name, String value, String... options) {
			super(name);
			this.options = java.util.List.of(options);
			this.value = value;
		}

		public void set(String v) {
			if (options.contains(v)) {
				value = v;
			}
		}

		public boolean is(String v) {
			return value.equals(v);
		}
	}

	public static final class Color extends Setting {
		public int value;

		public Color(String name, int argb) {
			super(name);
			this.value = argb;
		}
	}

	public static final class Text extends Setting {
		public String value;
		public final int max;

		public Text(String name, String value, int max) {
			super(name);
			this.value = value;
			this.max = max;
		}
	}

	/** A key (LWJGL 2 key code; 0 = none). */
	public static final class Key extends Setting {
		public int value;

		public Key(String name, int key) {
			super(name);
			this.value = key;
		}

		public boolean down() {
			return value > 0 && org.lwjgl.input.Keyboard.isKeyDown(value);
		}

		public String shown() {
			if (value <= 0) {
				return "None";
			}
			String n = org.lwjgl.input.Keyboard.getKeyName(value);
			return n == null ? "#" + value : n;
		}
	}

	public static final class Toggle extends Setting {
		public boolean value;

		public Toggle(String name, boolean value) {
			super(name);
			this.value = value;
		}
	}

	public static final class Slider extends Setting {
		public final double min;
		public final double max;
		public final double step;
		public final String unit;
		public double value;

		public Slider(String name, double min, double max, double step, double value, String unit) {
			super(name);
			this.min = min;
			this.max = max;
			this.step = step;
			this.value = value;
			this.unit = unit;
		}

		public void set(double v) {
			double s = Math.round(Math.max(min, Math.min(max, v)) / step) * step;
			value = Math.round(s * 1000) / 1000.0;
		}

		public String shown() {
			return (step >= 1 ? String.valueOf((int) Math.round(value)) : String.format(java.util.Locale.ROOT, "%.1f", value)) + unit;
		}
	}
}
