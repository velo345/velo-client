package net.veloclient.legacy.menu;

import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.menu.TitleScreen;
import net.minecraft.client.gui.screen.menu.multiplayer.ConnectScreen;
import net.minecraft.client.gui.screen.menu.multiplayer.MultiplayerScreen;
import net.minecraft.client.options.ServerListEntry;
import net.veloclient.legacy.net.Social;
import net.veloclient.legacy.net.VeloNetwork;
import net.veloclient.legacy.ui.Gfx;

import java.util.ArrayList;
import java.util.List;

/** Friends, chat, requests, party and blocked players: the modern Friends screen on 1.8.9. */
public final class FriendsScreen extends VeloPanel {

	private static final String[] TABS = {"Friends", "Requests", "Party", "Blocked"};
	private static final float SIDE = 240f;

	private static int tab;

	private final Field add = new Field("Username or UUID", 40);
	private final Field message = new Field("Message", 256);
	private final Field invite = new Field("Invite by name or UUID", 40);
	private final Field partyMessage = new Field("Message your party", 256);
	private final Field block = new Field("Block by name or UUID", 40);
	private final Scroll friends = list();
	private final Scroll chat = new Scroll();
	private final Scroll requests = list();
	private final Scroll members = list();
	private final Scroll partyChat = new Scroll();
	private final Scroll blocked = list();
	private String selected;

	public FriendsScreen(Screen parent) {
		super(parent, "Friends");
		add.enter = () -> send(add, name -> Social.request(name, this::toast));
		block.enter = () -> send(block, name -> Social.block(name, this::toast));
		invite.enter = () -> send(invite, name -> Social.partyInvite(name, this::toast));
		partyMessage.enter = () -> send(partyMessage, text -> Social.partyChat(text, this::toast));
		message.enter = () -> {
			String to = selected;
			if (to != null) {
				send(message, text -> Social.message(to, text, this::toast));
			}
		};
	}

	/** Dev screenshots. */
	public void show(int newTab, String friend) {
		tab = newTab;
		if (friend != null) {
			select(friend);
		}
	}

	private static void send(Field field, java.util.function.Consumer<String> action) {
		String value = field.take();
		if (!value.isEmpty()) {
			action.accept(value);
		}
	}

	private void select(String uuid) {
		selected = uuid;
		chat.offset = chat.max = 0f;
		Social.openChat(uuid);
	}

	@Override
	public void removed() {
		super.removed();
		Social.openChat(null);
	}

	@Override
	void header(float right, float cy) {
		Social.State s = Social.state();
		if (s == null) {
			return;
		}
		String label = s.invisible() ? "Appearing offline" : "Appear offline";
		float w = B().width(label) + 26f;
		button(right - w, cy - 11f, w, 22f, label, s.invisible() ? Style.PRIMARY : Style.PLAIN,
				() -> Social.invisible(!s.invisible(), this::toast));
	}

	@Override
	void content(float x, float y, float w, float h) {
		Social.State s = Social.state();
		if (s == null) {
			boolean signedIn = VeloNetwork.sessionToken() != null;
			centred(T(), signedIn ? "Loading your friends..." : "Friends aren't available", x + w / 2f, y + h / 2f - 12f, WHITE);
			centred(R(), R().fit(signedIn ? "One moment" : VeloNetwork.status(), w), x + w / 2f, y + h / 2f + 8f, TEXT_2);
			return;
		}
		String[] labels = TABS.clone();
		int asked = s.incoming().size();
		if (asked > 0) {
			labels[1] += " " + asked;
		}
		if (!Social.invites().isEmpty()) {
			labels[2] += " " + Social.invites().size();
		}
		tabs(labels, x, y, w, tab, i -> {
			tab = i;
			unfocus();
			if (i != 0) {
				Social.openChat(null);
			} else if (selected != null) {
				Social.openChat(selected);
			}
		});
		y += 34f;
		h -= 34f;
		switch (tab) {
			case 1 -> requests(s, x, y, w, h);
			case 2 -> party(s, x, y, w, h);
			case 3 -> blocked(s, x, y, w, h);
			default -> friends(s, x, y, w, h);
		}
	}

	// ---------------------------------------------------------------- friends and chat

	private void friends(Social.State s, float x, float y, float w, float h) {
		field(add, x, y, SIDE - 54f);
		button(x + SIDE - 48f, y, 48f, 24f, "Add", Style.PRIMARY, add.enter);
		float top = y + 32f;
		float height = h - 32f;
		if (s.friends().isEmpty()) {
			text(S(), "No friends yet - add one by name.", x + 4f, top + 10f, TEXT_3);
		}
		float row = beginScroll(friends, x, top, SIDE, height, s.friends().size() * 36f);
		for (Social.Friend f : s.friends()) {
			boolean on = f.uuid().equals(selected);
			Gfx.round(x, row, SIDE, 33f, 11f, on ? 0x26FFFFFF : hovered(x, row, SIDE, 33f) ? 0x1AFFFFFF : CARD);
			Gfx.circle(x + 13f, row + 16.5f, 4f, f.online() ? GREEN : 0x55FFFFFF);
			float room = SIDE - 30f - (f.unread() > 0 ? 28f : 8f);
			text(B(), B().fit(f.name(), room), x + 24f, row + 11f, f.online() ? WHITE : TEXT_2);
			text(S(), S().fit(describe(f), room), x + 24f, row + 23f, TEXT_3);
			if (f.unread() > 0) {
				String n = f.unread() > 99 ? "99+" : String.valueOf(f.unread());
				float bw = Math.max(16f, Mo().width(n) + 8f);
				Gfx.round(x + SIDE - bw - 8f, row + 8.5f, bw, 16f, 8f, RED);
				centred(Mo(), n, x + SIDE - 8f - bw / 2f, row + 16.5f, WHITE);
			}
			click(x, row, SIDE, 33f, () -> select(f.uuid()));
			row += 36f;
		}
		endScroll();

		float cx = x + SIDE + 12f;
		float cw = w - SIDE - 12f;
		Gfx.round(cx, y, cw, h, 16f, CARD);
		Social.Friend f = selected == null ? null : Social.friend(selected);
		if (f == null) {
			centred(R(), "Pick a friend to chat", cx + cw / 2f, y + h / 2f, TEXT_3);
			return;
		}
		float right = cx + cw - 10f;
		armed(right - 56f, y + 9f, 56f, 22f, "block:" + f.uuid(), "Block", "Sure?", Style.PLAIN, () -> Social.block(f.uuid(), this::toast));
		armed(right - 122f, y + 9f, 62f, 22f, "remove:" + f.uuid(), "Remove", "Sure?", Style.PLAIN,
				() -> Social.unfriend(f.uuid(), this::toast));
		float left = right - 128f;
		if (f.online()) {
			button(left - 50f, y + 9f, 50f, 22f, "Invite", Style.PLAIN, () -> Social.partyInvite(f.uuid(), this::toast));
			left -= 56f;
		}
		if (joinable(f)) {
			armed(left - 50f, y + 9f, 50f, 22f, "join:" + f.uuid(), "Join", "Sure?", Style.PRIMARY, () -> join(f));
			left -= 56f;
		}
		text(B(), B().fit(f.name(), left - cx - 16f), cx + 14f, y + 15f, WHITE);
		text(S(), S().fit(describe(f), left - cx - 16f), cx + 14f, y + 27f, TEXT_3);
		Gfx.rect(cx + 12f, y + 39f, cw - 24f, 1f / Gfx.dev, LINE);

		List<String[]> lines = new ArrayList<>();
		for (Social.Msg m : Social.chat(f.uuid())) {
			boolean mine = m.from().equals(s.me());
			String who = mine ? "You" : f.name();
			boolean first = true;
			for (String part : wrap(m.text(), cw - 100f)) {
				lines.add(new String[] {first ? who : "", part, mine ? "me" : ""});
				first = false;
			}
		}
		lines(chat, lines, cx + 8f, y + 44f, cw - 16f, h - 80f, "Say hello to " + f.name() + ".");
		field(message, cx + 8f, y + h - 30f, cw - 70f);
		button(cx + cw - 56f, y + h - 30f, 48f, 24f, "Send", Style.PRIMARY, message.enter);
	}

	/** Chat lines, newest at the bottom: {who, text, "me" or ""}. */
	private void lines(Scroll scroll, List<String[]> lines, float x, float y, float w, float h, String empty) {
		if (lines.isEmpty()) {
			centred(S(), empty, x + w / 2f, y + h / 2f, TEXT_3);
			return;
		}
		float row = beginScroll(scroll, x, y, w, h, lines.size() * 15f + 4f);
		row += Math.max(0f, h - lines.size() * 15f - 4f);
		for (String[] line : lines) {
			if (row + 15f >= y && row <= y + h) {
				if (!line[0].isEmpty()) {
					text(B(), B().fit(line[0], 66f), x + 6f, row + 8f, line[2].isEmpty() ? WHITE : TEXT_2);
				}
				text(R(), R().fit(line[1], w - 84f), x + 78f, row + 8f, line[2].equals("system") ? TEXT_3 : TEXT_1);
			}
			row += 15f;
		}
		endScroll();
	}

	private static List<String> wrap(String text, float width) {
		List<String> out = new ArrayList<>();
		StringBuilder line = new StringBuilder();
		for (String word : text.replace('§', ' ').split(" ")) {
			String next = line.length() == 0 ? word : line + " " + word;
			if (R().width(next) <= width) {
				line.setLength(0);
				line.append(next);
				continue;
			}
			if (line.length() > 0) {
				out.add(line.toString());
				line.setLength(0);
			}
			while (word.length() > 1 && R().width(word) > width) {
				int n = word.length() - 1;
				while (n > 1 && R().width(word.substring(0, n)) > width) {
					n--;
				}
				out.add(word.substring(0, n));
				word = word.substring(n);
			}
			line.append(word);
		}
		if (line.length() > 0) {
			out.add(line.toString());
		}
		return out;
	}

	private static String describe(Social.Friend f) {
		if (!f.online()) {
			return f.lastSeen() > 0 ? "Offline - last seen " + ago(f.lastSeen()) : "Offline";
		}
		String detail = f.detail() == null || f.detail().isEmpty() ? null : f.detail();
		return switch (f.kind() == null ? "menu" : f.kind()) {
			case "server" -> detail == null ? "Playing multiplayer" : "Playing on " + detail;
			case "singleplayer" -> detail == null ? "Playing singleplayer" : "Singleplayer - " + detail;
			case "realm" -> detail == null ? "On a Realm" : "On Realm " + detail;
			case "launcher" -> "In the launcher";
			default -> "In the menus";
		};
	}

	private static String ago(long time) {
		long minutes = Math.max(0, System.currentTimeMillis() - time) / 60_000;
		if (minutes < 1) {
			return "just now";
		}
		if (minutes < 60) {
			return minutes + " min ago";
		}
		return minutes < 48 * 60 ? minutes / 60 + " h ago" : minutes / 1440 + " days ago";
	}

	private boolean joinable(Social.Friend f) {
		if (!f.online() || !"server".equals(f.kind()) || f.detail() == null || f.detail().isEmpty()) {
			return false;
		}
		ServerListEntry current = minecraft.getCurrentServerEntry();
		return minecraft.world == null || minecraft.isIntegratedServerRunning() || current == null || !current.ip.equalsIgnoreCase(f.detail());
	}

	private void join(Social.Friend f) {
		if (minecraft.world != null) {
			minecraft.world.disconnect();
			minecraft.setWorld(null);
		}
		minecraft.openScreen(new ConnectScreen(new MultiplayerScreen(new TitleScreen()), minecraft,
				new ServerListEntry(f.name() + "'s server", f.detail(), false)));
	}

	// ---------------------------------------------------------------- requests

	private void requests(Social.State s, float x, float y, float w, float h) {
		field(add, x, y, SIDE);
		button(x + SIDE + 8f, y, 90f, 24f, "Send request", Style.PRIMARY, add.enter);
		float top = y + 34f;
		float content = 40f + Math.max(1, s.incoming().size()) * 34f + Math.max(1, s.outgoing().size()) * 34f;
		float row = beginScroll(requests, x, top, w, h - 34f, content);
		text(S(), "Incoming", x + 4f, row + 9f, TEXT_3);
		row += 20f;
		for (Social.Person p : s.incoming()) {
			personRow(p, x, row, w);
			button(x + w - 140f, row + 5f, 62f, 20f, "Accept", Style.PRIMARY, () -> Social.respond(p.uuid(), true, this::toast));
			button(x + w - 72f, row + 5f, 64f, 20f, "Decline", Style.PLAIN, () -> Social.respond(p.uuid(), false, this::toast));
			row += 34f;
		}
		if (s.incoming().isEmpty()) {
			text(R(), "No requests right now.", x + 4f, row + 12f, TEXT_3);
			row += 34f;
		}
		text(S(), "Sent", x + 4f, row + 9f, TEXT_3);
		row += 20f;
		for (Social.Person p : s.outgoing()) {
			personRow(p, x, row, w);
			button(x + w - 72f, row + 5f, 64f, 20f, "Cancel", Style.PLAIN, () -> Social.cancel(p.uuid(), this::toast));
			row += 34f;
		}
		if (s.outgoing().isEmpty()) {
			text(R(), "Nothing waiting.", x + 4f, row + 12f, TEXT_3);
		}
		endScroll();
	}

	private void personRow(Social.Person p, float x, float y, float w) {
		Gfx.round(x, y, w, 30f, 11f, CARD);
		text(B(), p.name(), x + 12f, y + 15f, WHITE);
	}

	// ---------------------------------------------------------------- party

	private void party(Social.State s, float x, float y, float w, float h) {
		Social.Party party = Social.party();
		if (party == null) {
			button(x, y, 110f, 24f, "Start a party", Style.PRIMARY, () -> Social.partyCreate(this::toast));
			float row = y + 34f;
			for (Social.Invite i : Social.invites()) {
				Gfx.round(x, row, w, 30f, 11f, CARD);
				text(B(), i.leader() + " invited you to their party", x + 12f, row + 15f, WHITE);
				button(x + w - 140f, row + 5f, 62f, 20f, "Join", Style.PRIMARY, () -> Social.partyRespond(i.party(), true, this::toast));
				button(x + w - 72f, row + 5f, 64f, 20f, "Decline", Style.PLAIN, () -> Social.partyRespond(i.party(), false, this::toast));
				row += 34f;
			}
			if (Social.invites().isEmpty()) {
				text(R(), "You're not in a party. Start one, or wait for an invite.", x + 4f, row + 10f, TEXT_3);
			}
			return;
		}
		boolean leader = s.me().equals(party.leader());
		field(invite, x, y, SIDE - 58f);
		button(x + SIDE - 52f, y, 52f, 24f, "Invite", Style.PRIMARY, invite.enter);
		float row = beginScroll(members, x, y + 32f, SIDE, h - 64f, party.members().size() * 36f);
		for (Social.Member m : party.members()) {
			Gfx.round(x, row, SIDE, 33f, 11f, CARD);
			Gfx.circle(x + 13f, row + 16.5f, 4f, m.online() ? GREEN : 0x55FFFFFF);
			boolean me = m.uuid().equals(s.me());
			boolean manage = leader && !me;
			text(B(), B().fit(m.name(), SIDE - (manage ? 130f : 40f)), x + 24f, row + 11f, WHITE);
			text(S(), m.uuid().equals(party.leader()) ? "Leader" : me ? "You" : m.online() ? "Member" : "Offline", x + 24f, row + 23f, TEXT_3);
			if (manage) {
				armed(x + SIDE - 100f, row + 6.5f, 48f, 20f, "lead:" + m.uuid(), "Lead", "Sure?", Style.PLAIN,
						() -> Social.partyTransfer(m.uuid(), this::toast));
				armed(x + SIDE - 48f, row + 6.5f, 42f, 20f, "kick:" + m.uuid(), "Kick", "Sure?", Style.PLAIN,
						() -> Social.partyKick(m.uuid(), this::toast));
			}
			row += 36f;
		}
		endScroll();
		armed(x, y + h - 24f, SIDE, 24f, "leave", "Leave party", "Click again to leave", Style.PLAIN, () -> Social.partyLeave(this::toast));

		float cx = x + SIDE + 12f;
		float cw = w - SIDE - 12f;
		Gfx.round(cx, y, cw, h, 16f, CARD);
		List<String[]> lines = new ArrayList<>();
		for (Social.Line l : party.chat()) {
			boolean first = true;
			for (String part : wrap(l.text(), cw - 100f)) {
				lines.add(new String[] {first && !l.system() ? l.name() : "", part, l.system() ? "system" : s.me().equals(l.from()) ? "me" : ""});
				first = false;
			}
		}
		lines(partyChat, lines, cx + 8f, y + 8f, cw - 16f, h - 44f, "Say hello to your party.");
		field(partyMessage, cx + 8f, y + h - 30f, cw - 70f);
		button(cx + cw - 56f, y + h - 30f, 48f, 24f, "Send", Style.PRIMARY, partyMessage.enter);
	}

	// ---------------------------------------------------------------- blocked

	private void blocked(Social.State s, float x, float y, float w, float h) {
		field(block, x, y, SIDE);
		button(x + SIDE + 8f, y, 64f, 24f, "Block", Style.PLAIN, block.enter);
		float row = beginScroll(blocked, x, y + 34f, w, h - 34f, s.blocked().size() * 34f);
		for (Social.Person p : s.blocked()) {
			personRow(p, x, row, w);
			button(x + w - 78f, row + 5f, 70f, 20f, "Unblock", Style.PLAIN, () -> Social.unblock(p.uuid(), this::toast));
			row += 34f;
		}
		endScroll();
		if (s.blocked().isEmpty()) {
			text(R(), "You haven't blocked anyone.", x + 4f, y + 46f, TEXT_3);
		}
	}
}
