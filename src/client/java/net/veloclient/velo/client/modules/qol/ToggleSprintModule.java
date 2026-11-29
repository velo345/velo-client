package net.veloclient.velo.client.modules.qol;

import net.minecraft.client.MinecraftClient;
import net.veloclient.velo.module.AbstractModule;
import net.veloclient.velo.module.ConfigField;
import net.veloclient.velo.module.Configurable;
import net.veloclient.velo.module.ModuleCategory;
import net.veloclient.velo.module.SafetyTag;

import java.util.List;

/**
 * Sprinting without holding the sprint key. Two modes:
 * <ul>
 * <li><b>Always</b> (default, 2026-11-28 - a player: "auto sprint doesn't make me auto sprint"): moving forward is enough,
 * no double tap, no key. The sprint key is held down for the player every tick (in vanilla's "hold" mode), so vanilla's
 * own rules still decide when sprinting is possible - hunger, sneaking, using an item, blindness, water.</li>
 * <li><b>Toggle</b>: vanilla's own Toggle Sprint option - press the key once to turn sprinting on or off. Forcing the key's
 * state there fought vanilla's toggle logic, so this mode just switches the option.</li>
 * </ul>
 */
public final class ToggleSprintModule extends AbstractModule implements Configurable {

	private static final List<String> MODES = List.of("Always", "Toggle");
	private static ToggleSprintModule instance;
	private static boolean registered;

	private String mode = "Always";
	private Boolean previousToggle;

	public ToggleSprintModule() {
		super("toggle-sprint", "Toggle Sprint", "Sprint without holding the key: Always (just walk forward) or Toggle (press once).",
				ModuleCategory.QOL, SafetyTag.ALWAYS_SAFE, false);
		instance = this;
		if (!registered) {
			registered = true;
			net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(client -> {
				ToggleSprintModule m = instance;
				if (m != null && m.isEnabled() && "Always".equals(m.mode)) {
					holdSprint(client);
				}
			});
		}
	}

	private static void holdSprint(MinecraftClient client) {
		if (client.player == null || client.options == null) {
			return;
		}
		//? if <26.1 {
		client.options.sprintKey.setPressed(true);
		//?} else {
		/*client.options.keySprint.setDown(true);
		*///?}
	}

	@Override
	public void onEnable() {
		apply();
	}

	@Override
	public void onDisable() {
		restoreToggle();
		if ("Always".equals(mode)) {
			MinecraftClient client = MinecraftClient.getInstance();
			if (client.options != null) {
				//? if <26.1 {
				client.options.sprintKey.setPressed(false);
				//?} else {
				/*client.options.keySprint.setDown(false);
				*///?}
			}
		}
	}

	/** Always: vanilla's "hold" mode (the held key then means sprinting); Toggle: vanilla's toggle option on. */
	private void apply() {
		var option = MinecraftClient.getInstance().options.getSprintToggled();
		if (previousToggle == null) {
			previousToggle = option.getValue();
		}
		option.setValue(!"Always".equals(mode));
	}

	private void restoreToggle() {
		if (previousToggle != null) {
			MinecraftClient.getInstance().options.getSprintToggled().setValue(previousToggle);
			previousToggle = null;
		}
	}

	@Override
	public List<ConfigField> configFields() {
		return List.of(new ConfigField.ChoiceField("Mode", MODES, () -> mode, v -> {
			mode = MODES.contains(v) ? v : "Always";
			if (isEnabled()) {
				apply();
			}
		}));
	}
}
