package net.veloclient.velo.client.modules.qol;

import java.util.ArrayList;
import java.util.List;
import net.veloclient.velo.client.chat.ChatBar;
import net.veloclient.velo.client.profile.VeloProfileStore;
import net.veloclient.velo.module.AbstractModule;
import net.veloclient.velo.module.ConfigField;
import net.veloclient.velo.module.Configurable;
import net.veloclient.velo.module.ModuleCategory;
import net.veloclient.velo.module.SafetyTag;

/** Tabs over the open chat (All, Private, Party, Team and your own, by tag) and a search through the chat log. */
public final class ChatTabsModule extends AbstractModule implements Configurable {

	private static ChatTabsModule instance;
	public static final int OWN = 6;
	private final String[] names = {"", "", "", "", "", ""};
	private final String[] words = {"", "", "", "", "", ""};
	private boolean search = true;

	public ChatTabsModule() {
		super("chat-tabs", "Chat Tabs", "Splits chat into tabs (private, party, team, your own by tag) with unread counts and a search. + adds a tab, right-click removes it.",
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
		List<ConfigField> fields = new ArrayList<>();
		fields.add(new ConfigField.ToggleField("Search Button", () -> search, v -> search = v));
		for (int i = 0; i < OWN; i++) {
			int slot = i;
			fields.add(new ConfigField.TextField("Own Tab " + (i + 1) + " Name", "e.g. Shop", () -> names[slot],
					v -> names[slot] = v == null ? "" : v));
			fields.add(new ConfigField.TextField("Own Tab " + (i + 1) + " Words", "tags or words, e.g. [shop], wts", () -> words[slot],
					v -> words[slot] = v == null ? "" : v));
		}
		return fields;
	}

	/** A tab for one tag typed in chat ("[Shop]" becomes the tab "Shop"); its slot, or -1 when all are taken. */
	public int add(String tag) {
		String name = tag.replaceAll("[\\[\\](){}<>:»|]", "").strip();
		for (int i = 0; i < OWN && !name.isEmpty(); i++) {
			if (name(i).isEmpty()) {
				names[i] = name.length() > 12 ? name.substring(0, 12) : name;
				words[i] = tag.strip();
				VeloProfileStore.saveActive();
				return i;
			}
		}
		return -1;
	}

	public void remove(int i) {
		names[i] = "";
		words[i] = "";
		VeloProfileStore.saveActive();
	}

	/** Whether another tab still fits. */
	public boolean room() {
		for (int i = 0; i < OWN; i++) {
			if (name(i).isEmpty()) {
				return true;
			}
		}
		return false;
	}
}
