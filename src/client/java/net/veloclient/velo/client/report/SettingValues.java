package net.veloclient.velo.client.report;

import net.veloclient.velo.module.ConfigField;
import net.veloclient.velo.module.Configurable;
import net.veloclient.velo.module.Module;

import java.util.Set;

/** Which of a module's setting values may stand in a report: switches, numbers and fixed choices - never typed text or keys. */
final class SettingValues {

	/** Their choices are the player's own files. */
	private static final Set<String> OWN_FILES = Set.of("custom-image", "custom-skybox");

	private SettingValues() {
	}

	/** A saved value, or null when only "changed" may be said. */
	static String show(Module module, String label, Object value) {
		if (!(module instanceof Configurable configurable)) {
			return null;
		}
		for (ConfigField field : configurable.configFields()) {
			if (field.label().equals(label)) {
				return field instanceof ConfigField.ToggleField && value instanceof Boolean on ? onOff(on)
						: field instanceof ConfigField.SliderField && value instanceof Number n ? number(n.doubleValue())
						: field instanceof ConfigField.ChoiceField choice && value instanceof String s ? choice(module, choice, s) : null;
			}
		}
		return null;
	}

	/** "Label=value" of a field as it is now, or null when it doesn't belong in a report. */
	static String now(Module module, ConfigField field) {
		String value = field instanceof ConfigField.ToggleField toggle ? onOff(toggle.get().getAsBoolean())
				: field instanceof ConfigField.SliderField slider ? number(slider.get().getAsDouble())
				: field instanceof ConfigField.ChoiceField choice ? choice(module, choice, choice.get().get()) : null;
		return value == null ? null : field.label() + "=" + value;
	}

	private static String onOff(boolean on) {
		return on ? "on" : "off";
	}

	private static String choice(Module module, ConfigField.ChoiceField field, String value) {
		return value != null && value.length() <= 40 && !OWN_FILES.contains(module.id()) && field.options().contains(value) ? value : null;
	}

	private static String number(double v) {
		return v == Math.rint(v) && Math.abs(v) < 1e9 ? String.valueOf((long) v) : String.valueOf(Math.round(v * 1000) / 1000.0);
	}
}
