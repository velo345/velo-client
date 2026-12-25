package net.veloclient.velo.client.chat;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;
import net.veloclient.velo.client.modules.qol.ChatShortcutsModule;
import net.veloclient.velo.client.modules.qol.ChatTabsModule;
import net.veloclient.velo.client.util.Keys;

/**
 * The row above the open chat box: a compact group of chat tabs, search and command shortcuts, only as wide as its contents. Holds
 * which tab is picked (it stays picked when chat closes) and what is searched for (it doesn't).
 */
public final class ChatBar {

	private static final int HEIGHT = 12;
	private static final Pattern FORMATTING = Pattern.compile("§.");
	private static final Pattern PRIVATE = Pattern.compile(
			"^(from |to )\\S|whispers to you|^you whisper to |^\\[[^\\]]*(-> ?(me|you)|^\\[(me|you) ?->)[^\\]]*\\]|^\\[(me|you) ?->|^(msg|pm) (from|to) ");
	private static final Pattern PARTY = Pattern.compile("^(\\[party\\]|party ?[>»:|]|p ?[>»]|\\[p\\])|(joined|left) (the|your) party");
	private static final Pattern TEAM = Pattern.compile("^(\\[(team|guild|clan)\\]|(team|guild|clan|g) ?[>»:|])");

	/** 0 All, 1 Private, 2 Party, 3 Team, from 4 the own tabs. */
	private static int tab;
	private static final int[] unread = new int[4 + ChatTabsModule.OWN];
	private static boolean searching;
	/** The + tab is open: the chat box takes the tag for a new tab. */
	private static boolean adding;
	private static String draft = "";
	private static String query = "";
	/** Rebuilds the visible chat lines from the log; set by the chat mixin. */
	private static Runnable relayout;

	private record Hit(int x, int y, int w, Runnable action, Runnable remove) {
	}

	private static final List<Hit> hits = new ArrayList<>();
	/** Set by the chat screen mixin around a click: what to type into the chat box. */
	private static String typed;

	private ChatBar() {
	}

	public static void bind(Runnable rebuild) {
		relayout = rebuild;
	}

	private static void rebuild() {
		if (relayout != null) {
			relayout.run();
		}
	}

	/** Back to the plain chat (module switched off). */
	public static void reset() {
		tab = 0;
		searching = false;
		adding = false;
		query = "";
		rebuild();
	}

	private static String plain(String message) {
		return FORMATTING.matcher(message).replaceAll("").strip().toLowerCase(Locale.ROOT);
	}

	private static boolean matches(int which, String text) {
		ChatTabsModule module = ChatTabsModule.on();
		return switch (which) {
			case 1 -> PRIVATE.matcher(text).find();
			case 2 -> PARTY.matcher(text).find();
			case 3 -> TEAM.matcher(text).find();
			default -> {
				if (which == 0) {
					yield true;
				}
				for (String word : module.words(which - 4).split(",")) {
					String w = word.strip().toLowerCase(Locale.ROOT);
					if (!w.isEmpty() && text.contains(w)) {
						yield true;
					}
				}
				yield false;
			}
		};
	}

	/** Whether a chat line belongs on screen right now. */
	public static boolean shows(String message) {
		if (ChatTabsModule.on() == null || (tab == 0 && query.isEmpty())) {
			return true;
		}
		String text = plain(message);
		return matches(tab, text) && (query.isEmpty() || text.contains(query));
	}

	/** A new message arrived: count it on the other tabs it belongs to. */
	public static void arrived(String message) {
		ChatTabsModule module = ChatTabsModule.on();
		if (module == null) {
			return;
		}
		String text = plain(message);
		for (int i = 1; i < unread.length; i++) {
			if (i != tab && (i < 4 || !module.name(i - 4).isEmpty()) && matches(i, text)) {
				unread[i] = Math.min(99, unread[i] + 1);
			}
		}
	}

	public static void closed() {
		adding = false;
		if (searching) {
			searching = false;
			query = "";
			rebuild();
		}
	}

	/** While searching or adding a tab the chat box is that field: Enter finishes it and sends nothing. */
	public static boolean key(int key) {
		if ((!searching && !adding) || (key != Keys.ENTER && key != Keys.KP_ENTER)) {
			return false;
		}
		ChatTabsModule module = ChatTabsModule.on();
		if (adding && module != null) {
			int slot = module.add(draft);
			if (slot >= 0) {
				tab = 4 + slot;
				unread[tab] = 0;
			}
		}
		adding = false;
		searching = false;
		query = "";
		typed = "";
		rebuild();
		return true;
	}

	/** Text the chat box should be set to after the last click or key, or null. */
	public static String takeTyped() {
		String value = typed;
		typed = null;
		return value;
	}

	/** Left click picks; right click removes an own tab. */
	public static boolean click(double mouseX, double mouseY, int button) {
		for (Hit hit : hits) {
			if (mouseX >= hit.x() && mouseX < hit.x() + hit.w() && mouseY >= hit.y() && mouseY < hit.y() + HEIGHT) {
				Runnable action = button == 0 ? hit.action() : hit.remove();
				if (action != null) {
					action.run();
				}
				return true;
			}
		}
		return false;
	}

	public static void render(DrawContext context, String input, int screenWidth, int screenHeight, int mouseX, int mouseY) {
		hits.clear();
		ChatTabsModule tabs = ChatTabsModule.on();
		ChatShortcutsModule shortcuts = ChatShortcutsModule.on();
		if (searching) {
			String now = input.strip().toLowerCase(Locale.ROOT);
			if (!now.equals(query)) {
				query = now;
				rebuild();
			}
		} else if (adding) {
			draft = input.strip();
		} else if (input.startsWith("/")) {
			return; // the command suggestions sit here
		}
		int y = screenHeight - 14 - HEIGHT;
		MinecraftClient client = MinecraftClient.getInstance();
		int x = 2;
		if (tabs != null) {
			String[] names = {"All", "Private", "Party", "Team"};
			for (int i = 0; i < unread.length; i++) {
				String name = i < 4 ? names[i] : tabs.name(i - 4);
				if (name.isEmpty()) {
					continue;
				}
				int which = i;
				String label = unread[i] > 0 ? name + " " + unread[i] : name;
				x = chip(context, client, label, x, y, tab == i && !adding, mouseX, mouseY, () -> {
					adding = false;
					tab = which;
					unread[which] = 0;
					rebuild();
				}, which < 4 ? null : () -> {
					tabs.remove(which - 4);
					unread[which] = 0;
					if (tab == which) {
						tab = 0;
					}
					rebuild();
				});
			}
			if (tabs.room()) {
				x = chip(context, client, adding ? "Type a tag like [Shop], Enter" : "+", x, y, adding, mouseX, mouseY, () -> {
					adding = !adding;
					searching = false;
					query = "";
					draft = "";
					typed = "";
					rebuild();
				}, null);
			}
			if (tabs.search()) {
				x = chip(context, client, searching ? "Searching" : "Search", x, y, searching, mouseX, mouseY, () -> {
					searching = !searching;
					adding = false;
					query = "";
					typed = "";
					rebuild();
				}, null);
			}
		}
		if (shortcuts != null && !searching && !adding) {
			x += 6;
			for (int i = 0; i < ChatShortcutsModule.SLOTS; i++) {
				String command = shortcuts.command(i);
				if (command.isBlank()) {
					continue;
				}
				// Quick access: the icon with the command written next to it.
				String label = command.strip();
				if (label.length() > 18) {
					label = label.substring(0, 17) + "…";
				}
				int w = client.textRenderer.getWidth(label) + 16;
				boolean hovered = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + HEIGHT;
				context.fill(x, y, x + w, y + HEIGHT - 1, hovered ? 0xD0404040 : 0xA0000000);
				context.getMatrices().pushMatrix();
				context.getMatrices().translate((float) (x + 1), y + 0.5f);
				context.getMatrices().scale(0.625f, 0.625f);
				context.drawItemWithoutEntity(new ItemStack(shortcuts.icon(i)), 0, 0);
				context.getMatrices().popMatrix();
				context.drawTextWithShadow(client.textRenderer, Text.literal(label), x + 13, y + 2,
						hovered ? 0xFFFFFFFF : 0xFFD0D0D0);
				hits.add(new Hit(x, y, w, () -> run(command), null));
				x += w + 2;
			}
		}
	}

	private static int chip(DrawContext context, MinecraftClient client, String label, int x, int y, boolean active,
			int mouseX, int mouseY, Runnable action, Runnable remove) {
		Text text = Text.literal(label);
		int w = client.textRenderer.getWidth(text) + 8;
		boolean hovered = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + HEIGHT;
		// Folder tabs: the picked one stands taller and runs into the chat box, the others sit back.
		int top = active ? y : y + 2;
		int fill = active ? 0xD0000000 : hovered ? 0xB0303030 : 0x90000000;
		context.fill(x + 1, top, x + w - 1, top + 1, active ? 0xFFFFFFFF : fill);
		context.fill(x, top + 1, x + w, y + HEIGHT, fill);
		context.drawTextWithShadow(client.textRenderer, text, x + 4, top + 2,
				active || hovered ? 0xFFFFFFFF : 0xFFA0A0A0);
		hits.add(new Hit(x, y, w, action, remove));
		return x + w + 1;
	}

	/** Runs a shortcut, or only types it in when it still wants something (ends in a space) or Shift is held. */
	private static void run(String command) {
		MinecraftClient client = MinecraftClient.getInstance();
		if (command.endsWith(" ") || Keys.isKeyDown(Keys.LEFT_SHIFT) || Keys.isKeyDown(Keys.RIGHT_SHIFT) || !command.startsWith("/")) {
			typed = command;
			return;
		}
		var handler = client.getNetworkHandler();
		if (handler != null) {
			//? if <26.1 {
			handler.sendChatCommand(command.substring(1));
			//?} else {
			/*handler.sendCommand(command.substring(1));
			*///?}
			client.setScreen(null);
		}
	}
}
