package net.veloclient.velo.client.modules.qol;

import java.util.List;
import net.veloclient.velo.client.chat.ChatBar;
import net.veloclient.velo.module.AbstractModule;
import net.veloclient.velo.module.ConfigField;
import net.veloclient.velo.module.Configurable;
import net.veloclient.velo.module.ModuleCategory;
import net.veloclient.velo.module.SafetyTag;

/** Tabs over the open chat (All, Private, Party, Team and two of your own) and a search through the chat log. */
public final class ChatTabsModule extends AbstractModule implements Configurable {

	private static ChatTabsModule instance;
	private final String[] names = {"", ""};
	private final String[] words = {"", ""};
	private boolean search = true;

	public ChatTabsModule() {
		super("chat-tabs", "Chat Tabs", "Splits chat into tabs (private, party, team, your own) with unread counts and a search.",
				ModuleCategory.QOL, SafetyTag.ALWAYS_SAFE, true);
		instance = this;
	}

	public static ChatTabsModule on() {
		ChatTabsModule m = instance;
		return m != null && m.isEnabled() ? m : null;
	}

	public boolean search() {
		return search;
	}

	/** Name of own tab 0/1; blank = not shown. */
	public String name(int i) {
		return names[i].strip();
	}

	public String words(int i) {
		return words[i];
	}

	@Override
	public void onDisable() {
		ChatBar.reset();
	}

	@Override
	public List<ConfigField> configFields() {
		return List.of(
				new ConfigField.ToggleField("Search Button", () -> search, v -> search = v),
				new ConfigField.TextField("Own Tab 1 Name", "e.g. Trade", () -> names[0], v -> names[0] = v == null ? "" : v),
				new ConfigField.TextField("Own Tab 1 Words", "e.g. wts, wtb, [trade]", () -> words[0], v -> words[0] = v == null ? "" : v),
				new ConfigField.TextField("Own Tab 2 Name", "e.g. Friends", () -> names[1], v -> names[1] = v == null ? "" : v),
				new ConfigField.TextField("Own Tab 2 Words", "names or words, comma separated", () -> words[1], v -> words[1] = v == null ? "" : v));
	}
}
