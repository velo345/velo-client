package net.veloclient.velo.client.modules.qol;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.veloclient.velo.module.AbstractModule;
import net.veloclient.velo.module.ConfigField;
import net.veloclient.velo.module.Configurable;
import net.veloclient.velo.module.ModuleCategory;
import net.veloclient.velo.module.SafetyTag;

/** Up to six icon buttons over the open chat, each one a command. */
public final class ChatShortcutsModule extends AbstractModule implements Configurable {

	public static final int SLOTS = 6;
	private static final List<String> ICONS = List.of("Compass", "Door", "Ender Pearl", "Ender Chest", "Paper", "Sword",
			"Emerald", "Diamond", "Book", "Clock", "Chest", "Grass Block");
	private static ChatShortcutsModule instance;
	private final String[] commands = {"/spawn", "/home", "/tpa ", "/ec", "/msg ", ""};
	private final String[] icons = {"Compass", "Door", "Ender Pearl", "Ender Chest", "Paper", "Emerald"};

	public ChatShortcutsModule() {
		super("chat-shortcuts", "Chat Shortcuts",
				"Icon buttons in chat that run your commands. A command ending in a space (or Shift-click) is only typed in.",
				ModuleCategory.QOL, SafetyTag.ALWAYS_SAFE, true);
		instance = this;
	}

	public static ChatShortcutsModule on() {
		ChatShortcutsModule m = instance;
		return m != null && m.isEnabled() ? m : null;
	}

	/** The slot's command, "" when unused. */
	public String command(int i) {
		return commands[i];
	}

	public Item icon(int i) {
		return switch (icons[i]) {
			case "Door" -> Items.OAK_DOOR;
			case "Ender Pearl" -> Items.ENDER_PEARL;
			case "Ender Chest" -> Items.ENDER_CHEST;
			case "Paper" -> Items.PAPER;
			case "Sword" -> Items.DIAMOND_SWORD;
			case "Emerald" -> Items.EMERALD;
			case "Diamond" -> Items.DIAMOND;
			case "Book" -> Items.BOOK;
			case "Clock" -> Items.CLOCK;
			case "Chest" -> Items.CHEST;
			case "Grass Block" -> Items.GRASS_BLOCK;
			default -> Items.COMPASS;
		};
	}

	@Override
	public List<ConfigField> configFields() {
		List<ConfigField> fields = new ArrayList<>();
		for (int i = 0; i < SLOTS; i++) {
			int slot = i;
			fields.add(new ConfigField.TextField("Button " + (i + 1) + " Command", "e.g. /spawn", () -> commands[slot],
					v -> commands[slot] = v == null ? "" : v));
			fields.add(new ConfigField.ChoiceField("Button " + (i + 1) + " Icon", ICONS, () -> icons[slot], v -> icons[slot] = v));
		}
		return fields;
	}
}
