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

	/** 0 All, 1 Private, 2 Party, 3 Team, 4/5 the own tabs. */
	private static int tab;
	private static final int[] unread = new int[6];
	private static boolean searching;
	private static String query = "";
	/** Rebuilds the visible chat lines from the log; set by the chat mixin. */
	private static Runnable relayout;

	private record Hit(int x, int y, int w, Runnable action) {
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
			case 4, 5 -> {
				for (String word : module.words(which - 4).split(",")) {
					String w = word.strip().toLowerCase(Locale.ROOT);
					if (!w.isEmpty() && text.contains(w)) {
						yield true;
					}
				}
				yield false;
			}
			default -> true;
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
		if (searching) {
			searching = false;
			query = "";
			rebuild();
		}
	}

	/** While searching the chat box is the search field: Enter ends the search and sends nothing. */
	public static boolean key(int key) {
		if (!searching || (key != Keys.ENTER && key != Keys.KP_ENTER)) {
			return false;
		}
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

	public static boolean click(double mouseX, double mouseY) {
		for (Hit hit : hits) {
			if (mouseX >= hit.x() && mouseX < hit.x() + hit.w() && mouseY >= hit.y() && mouseY < hit.y() + HEIGHT) {
				hit.action().run();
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
		} else if (input.startsWith("/")) {
			return; // the command suggestions sit here
		}
		int y = screenHeight - 14 - HEIGHT;
		MinecraftClient client = MinecraftClient.getInstance();
		// The same see-through black as vanilla's chat box, so the row reads as part of it.
		int back = client.options.getTextBackgroundColor(Integer.MIN_VALUE);
		int x = 2;
		if (tabs != null) {
			String[] names = {"All", "Private", "Party", "Team", tabs.name(0), tabs.name(1)};
			for (int i = 0; i < names.length; i++) {
				if (names[i].isEmpty()) {
					continue;
				}
				int which = i;
				String label = unread[i] > 0 ? names[i] + " " + unread[i] : names[i];
				x = chip(context, client, label, x, y, tab == i, mouseX, mouseY, back, () -> {
					tab = which;
					unread[which] = 0;
					rebuild();
				});
			}
			if (tabs.search()) {
				x += 6;
				Text label = Text.literal(searching ? "Searching - type, Enter ends" : "Search");
				int w = client.textRenderer.getWidth(label) + 8;
				boolean hovered = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + HEIGHT;
				context.fill(x, y + 2, x + w, y + HEIGHT, 0x50000000);
				context.drawTextWithShadow(client.textRenderer, label, x + 4, y + 4,
						searching || hovered ? 0xFFFFFFFF : 0xFFA0A0A0);
				hits.add(new Hit(x, y, w, () -> {
					searching = !searching;
					query = "";
					typed = "";
					rebuild();
				}));
				x += w;
			}
		}
		if (shortcuts != null && !searching) {
			x += 4;
			for (int i = 0; i < ChatShortcutsModule.SLOTS; i++) {
				String command = shortcuts.command(i);
				if (command.isBlank()) {
					continue;
				}
				boolean hovered = mouseX >= x && mouseX < x + HEIGHT && mouseY >= y && mouseY < y + HEIGHT;
				context.fill(x, y, x + HEIGHT, y + HEIGHT, hovered ? 0xC0404040 : back);
				context.getMatrices().pushMatrix();
				context.getMatrices().translate((float) (x + 1), (float) (y + 1));
				context.getMatrices().scale(0.625f, 0.625f);
				context.drawItemWithoutEntity(new ItemStack(shortcuts.icon(i)), 0, 0);
				context.getMatrices().popMatrix();
				if (hovered) {
					int w = client.textRenderer.getWidth(command) + 8;
					int left = Math.min(x, screenWidth - w - 2);
					context.fill(left, y - 14, left + w, y - 2, 0xE0000000);
					context.drawTextWithShadow(client.textRenderer, Text.literal(command), left + 4, y - 12, 0xFFFFFFFF);
				}
				hits.add(new Hit(x, y, HEIGHT, () -> run(command)));
				x += HEIGHT + 2;
			}
		}
	}

	private static int chip(DrawContext context, MinecraftClient client, String label, int x, int y, boolean active,
			int mouseX, int mouseY, int back, Runnable action) {
		Text text = Text.literal(label);
		int w = client.textRenderer.getWidth(text) + 8;
		boolean hovered = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + HEIGHT;
		// Folder tabs: the picked one stands taller and runs into the chat box, the others sit back.
		int top = active ? y : y + 2;
		int fill = active ? back : hovered ? 0x70202020 : 0x50000000;
		context.fill(x + 1, top, x + w - 1, top + 1, active ? 0xFFFFFFFF : fill);
		context.fill(x, top + 1, x + w, y + HEIGHT, fill);
		context.drawTextWithShadow(client.textRenderer, text, x + 4, top + 2,
				active || hovered ? 0xFFFFFFFF : 0xFFA0A0A0);
		hits.add(new Hit(x, y, w, action));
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
