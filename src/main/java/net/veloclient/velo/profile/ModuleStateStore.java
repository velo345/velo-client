package net.veloclient.velo.profile;

import net.veloclient.velo.module.ConfigField;
import net.veloclient.velo.module.Configurable;
import net.veloclient.velo.module.Module;
import net.veloclient.velo.module.ModuleRegistry;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Generic capture/restore of every module's enabled state and
 * {@link Configurable} field values, keyed by module id and field label so
 * it works for any module without per-module serialization code. Backs the
 * profile system (design spec section 5/8) - before this, none of it was
 * persisted at all, so every setting reset to its code default on relaunch.
 */
public final class ModuleStateStore {

	public record ModuleSnapshot(boolean enabled, Map<String, Object> fields) {
	}

	/** Snapshot entry (not a module) recording which key codes the keybind fields hold. */
	public static final String META_ID = "_velo";
	private static final String KEY_FORMAT = "Key format";
	/** Set once a profile has the 0.9.8 HUD look (elements without their own dark boxes). */
	private static final String HUD_LOOK = "HUD look";
	/** Set once the 1.5 opt-in reset ran (Anti Farm Lag off for everyone, then the player's own choice). */
	private static final String OPT_IN_RESET = "Opt-in 1.5";
	/** Set once Motion Blur's old strong defaults were swapped for the subtle ones (1.6.3). */
	private static final String SUBTLE_BLUR = "Subtle blur 1.6.3";

	/**
	 * Key codes changed meaning in 26.3 (GLFW key codes -> SDL scancodes). The client sets the
	 * running version's format and a converter {@code (storedFormat, code) -> code for this version},
	 * so a profile saved on one version keeps the same physical keys on another.
	 */
	public static String currentKeyFormat = "glfw";
	public static java.util.function.BiFunction<String, Integer, Integer> keyConverter = (format, code) -> code;

	/** Field key for {@link Configurable#extraState()}. */
	private static final String EXTRA_STATE = "__extra";

	private ModuleStateStore() {
	}

	/** True while the saved profile is put back as the game starts. */
	private static boolean startingUp;

	public static boolean startingUp() {
		return startingUp;
	}

	public static void startingUp(boolean value) {
		startingUp = value;
	}

	public static Map<String, ModuleSnapshot> captureAll() {
		Map<String, ModuleSnapshot> result = new LinkedHashMap<>();
		for (Module module : ModuleRegistry.all()) {
			Map<String, Object> fields = new LinkedHashMap<>();
			if (module instanceof Configurable configurable) {
				for (ConfigField field : configurable.configFields()) {
					if (!configurable.persistField(field.label())) {
						continue;
					}
					if (field instanceof ConfigField.SliderField slider) {
						fields.put(slider.label(), slider.get().getAsDouble());
					} else if (field instanceof ConfigField.ToggleField toggle) {
						fields.put(toggle.label(), toggle.get().getAsBoolean());
					} else if (field instanceof ConfigField.TextField text) {
						fields.put(text.label(), text.get().get());
					} else if (field instanceof ConfigField.ChoiceField choice) {
						fields.put(choice.label(), choice.get().get());
					} else if (field instanceof ConfigField.ColorField color) {
						fields.put(color.label(), color.get().getAsInt());
					} else if (field instanceof ConfigField.ChordKeybindField chord) {
						fields.put(chord.label(), chord.get().get());
					} else if (field instanceof ConfigField.KeybindField keybind) {
						fields.put(keybind.label(), keybind.getKeyCode().getAsInt());
					}
				}
				String extra = configurable.extraState();
				if (extra != null) {
					fields.put(EXTRA_STATE, extra);
				}
			}
			result.put(module.id(), new ModuleSnapshot(module.isEnabled(), fields));
		}
		result.put(META_ID, new ModuleSnapshot(false, Map.of(KEY_FORMAT, currentKeyFormat, HUD_LOOK, "0.9.8", OPT_IN_RESET, true, SUBTLE_BLUR, true)));
		return result;
	}

	/**
	 * Settings from older versions: the CPS Counter module was merged into Mouse Buttons (style
	 * "Text"), so a profile that had CPS Counter on - and Mouse Buttons off - gets Mouse Buttons in
	 * text style instead of silently losing its CPS display.
	 */
	static Map<String, ModuleSnapshot> migrate(Map<String, ModuleSnapshot> snapshot) {
		snapshot = migrateHudLook(snapshot);
		snapshot = migrateOptIn(snapshot);
		snapshot = migrateSubtleBlur(snapshot);
		ModuleSnapshot cps = snapshot.get("cps-counter");
		ModuleSnapshot mouse = snapshot.get("mouse-buttons");
		if (cps == null || !cps.enabled() || (mouse != null && mouse.enabled())) {
			return snapshot;
		}
		Map<String, ModuleSnapshot> result = new LinkedHashMap<>(snapshot);
		Map<String, Object> fields = new LinkedHashMap<>(mouse == null ? Map.of() : mouse.fields());
		fields.put("Style", "Text");
		result.put("mouse-buttons", new ModuleSnapshot(true, fields));
		result.remove("cps-counter");
		return result;
	}

	/**
	 * 0.9.8: HUD elements dropped their dark boxes by default (they hid the world). A profile saved before that still
	 * says "Show Background: on" for most of them - once, those switches are dropped so the new default applies.
	 */
	static Map<String, ModuleSnapshot> migrateHudLook(Map<String, ModuleSnapshot> snapshot) {
		ModuleSnapshot meta = snapshot.get(META_ID);
		if (meta != null && meta.fields().get(HUD_LOOK) != null) {
			return snapshot;
		}
		Map<String, ModuleSnapshot> result = new LinkedHashMap<>(snapshot);
		for (Map.Entry<String, ModuleSnapshot> entry : snapshot.entrySet()) {
			Map<String, Object> fields = entry.getValue().fields();
			if (fields.containsKey("Show Background") || fields.containsKey("Background") && fields.get("Background") instanceof Boolean) {
				Map<String, Object> copy = new LinkedHashMap<>(fields);
				copy.remove("Show Background");
				if (copy.get("Background") instanceof Boolean) {
					copy.remove("Background");
				}
				result.put(entry.getKey(), new ModuleSnapshot(entry.getValue().enabled(), copy));
			}
		}
		return result;
	}

	/**
	 * 1.5: Anti Farm Lag became fully opt-in. Profiles saved before that are switched off once; whatever the player picks
	 * afterwards is kept (the marker is written with the next save).
	 */
	static Map<String, ModuleSnapshot> migrateOptIn(Map<String, ModuleSnapshot> snapshot) {
		ModuleSnapshot meta = snapshot.get(META_ID);
		if (meta != null && meta.fields().get(OPT_IN_RESET) != null) {
			return snapshot;
		}
		ModuleSnapshot farm = snapshot.get("anti-farm-lag");
		if (farm == null || !farm.enabled()) {
			return snapshot;
		}
		Map<String, ModuleSnapshot> result = new LinkedHashMap<>(snapshot);
		result.put("anti-farm-lag", new ModuleSnapshot(false, farm.fields()));
		return result;
	}

	/**
	 * 1.6.3: Motion Blur's defaults were far too strong. A profile that still holds exactly the old defaults (the
	 * player never moved those sliders) drops them once, so the subtle new defaults apply; tuned values stay.
	 */
	static Map<String, ModuleSnapshot> migrateSubtleBlur(Map<String, ModuleSnapshot> snapshot) {
		ModuleSnapshot meta = snapshot.get(META_ID);
		if (meta != null && meta.fields().get(SUBTLE_BLUR) != null) {
			return snapshot;
		}
		ModuleSnapshot blur = snapshot.get("motion-blur");
		if (blur == null) {
			return snapshot;
		}
		Map<String, Double> oldDefaults = Map.of("Strength", 1.0, "Trail", 0.45, "Speed Zoom Blur", 0.6, "Max Blur", 0.6);
		Map<String, Object> copy = new LinkedHashMap<>(blur.fields());
		boolean changed = false;
		for (Map.Entry<String, Double> e : oldDefaults.entrySet()) {
			if (copy.get(e.getKey()) instanceof Number n && Math.abs(n.doubleValue() - e.getValue()) < 1e-6) {
				copy.remove(e.getKey());
				changed = true;
			}
		}
		if (!changed) {
			return snapshot;
		}
		Map<String, ModuleSnapshot> result = new LinkedHashMap<>(snapshot);
		result.put("motion-blur", new ModuleSnapshot(blur.enabled(), copy));
		return result;
	}

	public static void applyAll(Map<String, ModuleSnapshot> snapshot) {
		snapshot = migrate(snapshot);
		ModuleSnapshot meta = snapshot.get(META_ID);
		// Saved before the format was recorded = GLFW codes (every version before 26.3).
		String storedFormat = meta != null && meta.fields().get(KEY_FORMAT) instanceof String f ? f : "glfw";
		for (Module module : ModuleRegistry.all()) {
			ModuleSnapshot saved = snapshot.get(module.id());
			if (saved == null) {
				continue;
			}
			if (module instanceof Configurable configurable) {
				for (ConfigField field : configurable.configFields()) {
					if (!configurable.persistField(field.label()) || startingUp && !configurable.restoreAtStart(field.label())) {
						continue;
					}
					Object value = saved.fields().get(field.label());
					if (value == null) {
						// Settings saved before capes were renamed cloaks.
						value = saved.fields().get(field.label().replace("Cloak", "Cape"));
					}
					if (value == null) {
						continue;
					}
					if (field instanceof ConfigField.SliderField slider && value instanceof Number number) {
						slider.set().accept(number.doubleValue());
					} else if (field instanceof ConfigField.ToggleField toggle && value instanceof Boolean bool) {
						toggle.set().accept(bool);
					} else if (field instanceof ConfigField.TextField text && value instanceof String str) {
						text.set().accept(str);
					} else if (field instanceof ConfigField.ChoiceField choice && value instanceof String str) {
						choice.set().accept(str);
					} else if (field instanceof ConfigField.ColorField color && value instanceof Number number) {
						color.set().accept(number.intValue());
					} else if (field instanceof ConfigField.KeybindField keybind && value instanceof Number number) {
						keybind.onKeyCodeChosen().accept(keyConverter.apply(storedFormat, number.intValue()));
					} else if (field instanceof ConfigField.ChordKeybindField chord && value instanceof java.util.List<?> list) {
						// Round-tripped through JSON, so each element
						// deserializes back as a Double rather than the
						// Integer it was captured as - normalize here rather
						// than at every call site.
						java.util.List<Integer> keyCodes = new java.util.ArrayList<>();
						for (Object element : list) {
							if (element instanceof Number number) {
								keyCodes.add(keyConverter.apply(storedFormat, number.intValue()));
							}
						}
						chord.set().accept(keyCodes);
					}
				}
			}
			if (module instanceof Configurable configurable && saved.fields().get(EXTRA_STATE) instanceof String extra) {
				configurable.restoreExtraState(extra);
			}
			// Applied after fields: modules like Performance Boost read
			// their own field state (e.g. which preset is selected) from
			// inside onEnable(), so the fields have to already be correct
			// before enabling can flip that switch. Automation modules opt
			// out of this entirely via restoreEnabledStateOnLoad() - they
			// always come back up disabled regardless of how the profile
			// was saved.
			if (module.restoreEnabledStateOnLoad()) {
				module.setEnabled(saved.enabled());
			}
		}
	}
}
