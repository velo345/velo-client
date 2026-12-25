package net.veloclient.velo.client.gui;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import net.veloclient.velo.client.gui.widget.VeloAnim;
import net.veloclient.velo.client.gui.widget.VeloDraw;
import net.veloclient.velo.client.gui.widget.VeloUi;
import net.veloclient.velo.client.gui.window.VeloWindow;
import net.veloclient.velo.client.network.SocialClient;
import net.veloclient.velo.client.network.SocialStatusCache;
import net.veloclient.velo.client.network.VeloServerClient;
import net.veloclient.velo.client.social.FriendStatus;
import net.veloclient.velo.client.social.SocialNotifications;
import net.veloclient.velo.client.social.SocialSettings;
import net.veloclient.velo.client.theme.Theme;
import net.veloclient.velo.client.theme.ThemeManager;
import net.veloclient.velo.client.util.ClientCompat;
import net.veloclient.velo.client.waypoints.WaypointIcons;
import net.veloclient.velo.client.waypoints.WaypointManager;
import net.veloclient.velo.module.ModuleRegistry;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Friends &amp; messages, in game (the launcher has the same thing in its Friends tab). Left: your
 * own status, "add friend", and your friends with live presence. Right: a chat with the selected
 * friend, or the Requests / Blocked / Notifications views picked from the bar on top.
 */
public final class FriendsScreen extends VeloWindow implements net.veloclient.velo.client.gui.window.MenuPage {

	@Override
	public String railId() {
		return "friends";
	}


	private enum View { PARTY, CHAT, REQUESTS, BLOCKED, NOTIFICATIONS }

	private static final int MAX_LEFT_WIDTH = 230;
	private static final int ROW_HEIGHT = 30;
	/** Inner padding of the friends card (launcher look: the list sits in a card). */
	private static final int CARD_PAD = 8;

	private static FriendsScreen openInstance;

	/** Party first while you're in one (or have an invite), otherwise your friends' chats. */
	private View view = View.CHAT;
	/** 0 = the list fills the window, 1 = a side panel (chat, party, requests...) is open next to it - eased. */
	private float panelOpen = -1;
	private long panelNanos;
	private String partyMember;
	private String selected;
	private TextFieldWidget addField;
	private TextFieldWidget chatField;
	private String addFieldValue = "";
	private String chatFieldValue = "";
	private String feedback = "";
	private boolean feedbackError;
	private long feedbackUntil;
	private double friendsScroll;
	private double chatScroll;
	private double rightScroll;
	private String confirmAction;
	private long confirmUntil;
	private final List<VeloUi.Hit> hits = new ArrayList<>();
	private final java.util.Set<String> loadedConversations = new java.util.HashSet<>();

	public FriendsScreen() {
		super(Text.literal("Friends"), 860, 540);
	}

	/** Opened from another Velo screen (the R-Shift menu): closing goes back to it. */
	public FriendsScreen(net.minecraft.client.gui.screen.Screen parent) {
		this();
		returnTo(parent);
	}

	// ---- Entry points (popups, keybind, menus) ----

	public static void open() {
		show(new FriendsScreen());
	}

	public static void openChat(String uuid) {
		FriendsScreen screen = openInstance != null && ClientCompat.currentScreen() == openInstance ? openInstance : new FriendsScreen();
		screen.view = View.CHAT;
		screen.select(uuid);
		show(screen);
	}

	public static void openParty() {
		FriendsScreen screen = openInstance != null && ClientCompat.currentScreen() == openInstance ? openInstance : new FriendsScreen();
		screen.view = View.PARTY;
		show(screen);
	}

	public static void openRequests() {
		FriendsScreen screen = openInstance != null && ClientCompat.currentScreen() == openInstance ? openInstance : new FriendsScreen();
		screen.view = View.REQUESTS;
		show(screen);
	}

	public static void openNotifications() {
		FriendsScreen screen = openInstance != null && ClientCompat.currentScreen() == openInstance ? openInstance : new FriendsScreen();
		screen.view = View.NOTIFICATIONS;
		show(screen);
	}

	private static void show(FriendsScreen screen) {
		MinecraftClient client = MinecraftClient.getInstance();
		if (ClientCompat.currentScreen() != screen) {
			client.setScreen(screen);
		}
	}

	/** Whether {@code uuid}'s chat is on screen right now (its messages then don't pop up). */
	public static boolean isChatOpen(String uuid) {
		FriendsScreen screen = openInstance;
		return screen != null && ClientCompat.currentScreen() == screen && screen.view == View.CHAT && uuid.equals(screen.selected);
	}

	private void select(String uuid) {
		selected = uuid;
		chatScroll = 0;
		if (uuid != null) {
			SocialNotifications.clearBurst(uuid);
			if (loadedConversations.add(uuid)) {
				SocialClient.loadConversation(uuid);
			}
			SocialClient.markRead(uuid);
		}
	}

	// ---- Header tabs (launcher look) ----

	private static final View[] TAB_VIEWS = {View.CHAT, View.PARTY, View.REQUESTS, View.BLOCKED, View.NOTIFICATIONS};

	@Override
	protected String[] headerTabs() {
		// 2026-11, like the launcher: one window - the list is the page, chat/party/requests open beside it
		return new String[0];
	}

	/** A panel is wanted beside the list: a chat with someone, or party / requests / blocked / popups. */
	private boolean panelWanted() {
		return view != View.CHAT || SocialClient.friend(selected) != null;
	}

	private void closePanel() {
		view = View.CHAT;
		selected = null;
		layoutContent();
	}

	@Override
	protected int headerTab() {
		for (int i = 0; i < TAB_VIEWS.length; i++) {
			if (TAB_VIEWS[i] == view) {
				return i;
			}
		}
		return 0;
	}

	@Override
	protected void selectHeaderTab(int index) {
		view = TAB_VIEWS[index];
		rightScroll = 0;
		layoutContent();
	}

	@Override
	protected void renderHeaderExtras(DrawContext context, int mouseX, int mouseY) {
		if (!SocialClient.isReady()) {
			return;
		}
		SocialClient.State state = SocialClient.snapshot();
		long online = state.friends.stream().filter(f -> f.online).count();
		Text line = net.veloclient.velo.client.gui.title.MenuKit.ui(online + " online  ·  " + state.friends.size() + (state.friends.size() == 1 ? " friend" : " friends"));
		int w = this.textRenderer.getWidth(line);
		net.veloclient.velo.client.gui.title.MenuKit.text(context, this.textRenderer, line, headerRight() - w, windowY + (titleRow() - 8) / 2 + 1,
				net.veloclient.velo.client.gui.title.MenuKit.TEXT_3);
	}

	// ---- Layout ----

	@Override
	protected boolean contentReady() {
		return net.veloclient.velo.client.network.SocialClient.snapshot() != null;
	}

	@Override
	protected void layoutContent() {
		openInstance = this;
		if (addField != null) {
			addFieldValue = addField.getText();
		}
		if (chatField != null) {
			chatFieldValue = chatField.getText();
		}
		this.clearChildren();

		int leftX = contentX();
		addField = new TextFieldWidget(this.textRenderer, leftX + CARD_PAD + 6, contentY() + CARD_PAD + 40, leftWidth() - CARD_PAD * 2 - 58, 14, Text.literal("Add friend"));
		addField.setDrawsBackground(false);
		addField.setPlaceholder(net.veloclient.velo.client.gui.widget.VeloUi.placeholder(VeloUi.trim("Username or UUID", addField.getWidth() - 8)));
		addField.setMaxLength(36);
		addField.setText(addFieldValue);
		addDrawableChild(addField);

		int rightX = rightX();
		int rightWidth = rightWidth();
		chatField = new TextFieldWidget(this.textRenderer, rightX + 16, contentBottom() - 19, Math.max(10, rightWidth - 84), 14, Text.literal("Message"));
		chatField.setDrawsBackground(false);
		chatField.setPlaceholder(net.veloclient.velo.client.gui.widget.VeloUi.placeholder(VeloUi.trim(view == View.PARTY ? "Message your party..." : "Write a message...", chatField.getWidth() - 8)));
		chatField.setMaxLength(500);
		chatField.setText(chatFieldValue);
		chatField.visible = (view == View.CHAT && SocialClient.friend(selected) != null || view == View.PARTY && SocialClient.party() != null) && rightWidth > 120;
		addDrawableChild(chatField);
	}

	/** The friends column shrinks on small GUI sizes (Auto GUI scale on 1080p is only 480x270). */
	private int leftWidth() {
		int narrow = Math.max(150, Math.min(MAX_LEFT_WIDTH + 2 * CARD_PAD, (int) (contentWidth() * 0.36f)));
		float open = panelOpen < 0 ? (panelWanted() ? 1f : 0f) : panelOpen;
		float eased = 1f - (1f - open) * (1f - open) * (1f - open);
		return Math.round(contentWidth() + (narrow - contentWidth()) * eased);
	}

	/** Eases {@link #panelOpen} toward what's wanted (the list narrows smoothly when a chat opens, and back). */
	private void stepPanel() {
		long now = System.nanoTime();
		float dt = panelNanos == 0 ? 0.016f : Math.min(0.05f, (now - panelNanos) / 1e9f);
		panelNanos = now;
		float target = panelWanted() ? 1f : 0f;
		if (panelOpen < 0) {
			panelOpen = target;
		}
		float before = panelOpen;
		panelOpen += (target - panelOpen) * Math.min(1f, dt * 12f);
		if (Math.abs(target - panelOpen) < 0.003f) {
			panelOpen = target;
		}
		if (Math.round(before * 200) != Math.round(panelOpen * 200)) {
			layoutContent();
		}
	}

	private int rightX() {
		return contentX() + leftWidth() + 10;
	}

	private int rightWidth() {
		return contentWidth() - leftWidth() - 10;
	}

	// ---- Rendering ----

	@Override
	protected void renderContentLayer(DrawContext context, int mouseX, int mouseY, float delta) {
		hits.clear();
		stepPanel();
		if (chatField != null) {
			chatField.visible = (view == View.CHAT && SocialClient.friend(selected) != null || view == View.PARTY && SocialClient.party() != null)
					&& SocialClient.isReady() && rightWidth() > 120;
		}
		if (addField != null) {
			addField.visible = SocialClient.isReady();
		}
		if (!SocialClient.isReady()) {
			renderNotConnected(context, mouseX, mouseY);
			return;
		}
		renderLeft(context, mouseX, mouseY);
		if (rightWidth() > 60) {
			renderRight(context, mouseX, mouseY);
			// the panel's close cross (top right): the list takes the whole window again
			// a real round button, with the action buttons kept clear of it
			int cx = rightX() + rightWidth() - 26;
			int cy = contentY() + 2;
			boolean over = VeloUi.inside(mouseX, mouseY, cx, cy, 22, 22);
			VeloDraw.fillRounded(context, cx, cy, 22, 22, 11, over ? 0x2EFFFFFF : 0x16FFFFFF);
			VeloDraw.cross(context, cx + 11f, cy + 11f, 4.5f, 1.5f, 0xFFFFFFFF);
			hits.add(new VeloUi.Hit(cx, cy, 22, 22, this::closePanel));
		}
	}

	private void renderNotConnected(DrawContext context, int mouseX, int mouseY) {
		Theme theme = ThemeManager.active();
		int centerX = contentX() + contentWidth() / 2;
		int y = contentY() + 70;
		boolean networkOn = ModuleRegistry.get("velo-network").map(m -> m.isEnabled()).orElse(false);
		boolean signedIn = VeloServerClient.sessionToken() != null;
		String title = !networkOn ? "Velo Network is turned off" : signedIn ? "Loading your friends..." : "Connecting to Velo Network...";
		String socialError = SocialClient.lastError();
		String detail = !networkOn ? "Friends and messages need Velo Network."
				: socialError != null ? VeloServerClient.status() + " - friends: " + socialError
				: VeloServerClient.status();
		int lineY = net.veloclient.velo.client.gui.title.MenuKit.emptyState(context, this.textRenderer, "friends", title, detail, centerX, y - 20,
				contentWidth() - 24);
		if (!networkOn) {
			hits.add(VeloUi.pill(context, centerX - 60, lineY + 10, 120, 18, "Turn on Velo Network", 1, mouseX, mouseY,
					() -> ModuleRegistry.get("velo-network").ifPresent(m -> m.setEnabled(true))));
		} else {
			hits.add(VeloUi.pill(context, centerX - 40, lineY + 10, 80, 18, "Retry now", 0, mouseX, mouseY, VeloServerClient::retryNow));
		}
	}

	private void renderLeft(DrawContext context, int mouseX, int mouseY) {
		Theme theme = ThemeManager.active();
		SocialClient.State state = SocialClient.snapshot();
		cardPanel(context, contentX(), contentY(), leftWidth(), contentBottom() - contentY());
		int x = contentX() + CARD_PAD;
		int y = contentY() + CARD_PAD;
		int lw = leftWidth() - CARD_PAD * 2;

		// Your own row + status switch.
		String myUuid = state.me != null ? state.me.uuid : null;
		String myName = state.me != null ? state.me.username : "You";
		PlayerHeads.draw(context, myUuid, myName, x + 6, y + 6, 20);
		context.drawTextWithShadow(this.textRenderer, VeloUi.trim(myName, lw - 106), x + 32, y + 6, theme.text());
		boolean invisible = state.me != null ? state.me.invisible : SocialStatusCache.invisible();
		int dot = invisible ? FriendStatus.OFFLINE_COLOR : FriendStatus.ONLINE_COLOR;
		VeloDraw.fillCircle(context, x + 35, y + 21, 2, dot);
		context.drawTextWithShadow(this.textRenderer, VeloUi.trim(invisible ? "Appearing offline" : "Online", lw - 116), x + 41, y + 17, VeloUi.muted());
		int pillWidth = 62;
		hits.add(VeloUi.pill(context, x + lw - pillWidth - 6, y + 8, pillWidth, 16, invisible ? "Go online" : "Hide me", 0,
				mouseX, mouseY, () -> report(SocialClient.setInvisible(!invisible),
						!invisible ? "You now appear offline to friends" : "Friends can see you again")));

		// Add friend.
		int addY = y + 38;
		VeloDraw.fillRounded(context, x, addY - 2, lw - 50, 18, 5, fieldColor(addField != null && addField.isFocused()));
		hits.add(VeloUi.pill(context, x + lw - 46, addY - 2, 46, 18, "Add", 1, mouseX, mouseY, this::submitAdd));

		// Feedback line.
		int listTop = addY + 22;
		if (!feedback.isEmpty() && System.currentTimeMillis() < feedbackUntil) {
			context.drawTextWithShadow(this.textRenderer, VeloUi.trim(feedback, lw), x, listTop,
					feedbackError ? 0xFFFF7070 : 0xFF6FE39A);
			listTop += 12;
		}

		// Requests banner.
		if (!state.incoming.isEmpty()) {
			boolean hovered = VeloUi.inside(mouseX, mouseY, x, listTop, lw, 16);
			// A calm card with an accent dot (launcher look), not a solid red bar.
			VeloDraw.fillRounded(context, x, listTop, lw, 16, 5, VeloUi.withAlpha(theme.accentStart(), hovered ? 0x33 : 0x1F));
			VeloDraw.strokeRounded(context, x, listTop, lw, 16, 5, VeloUi.withAlpha(theme.accentStart(), hovered ? 0xB0 : 0x59));
			VeloDraw.fillCircle(context, x + 9, listTop + 8, 2.5f, theme.accentStart() | 0xFF000000);
			String banner = state.incoming.size() == 1 ? "1 friend request" : state.incoming.size() + " friend requests";
			context.drawTextWithShadow(this.textRenderer, VeloUi.trim(banner, lw - 24), x + 17, listTop + 4, 0xFFF4F4F6);
			hits.add(new VeloUi.Hit(x, listTop, lw, 16, () -> view = View.REQUESTS));
			listTop += 20;
		}

		// Party: a row of its own (members or open invites), opening the party beside the list.
		var partyNow = SocialClient.party();
		int partyInvites = SocialClient.partyInvites().size();
		{
			String label = partyNow != null ? "Your party  ·  " + partyNow.getAsJsonArray("members").size()
					: partyInvites > 0 ? partyInvites + (partyInvites == 1 ? " party invite" : " party invites") : "Start a party";
			boolean hovered = VeloUi.inside(mouseX, mouseY, x, listTop, lw, 16);
			boolean active = view == View.PARTY;
			VeloDraw.fillRounded(context, x, listTop, lw, 16, 5, active ? net.veloclient.velo.client.gui.widget.VeloStyle.glassOr(0xFF1C1617, 0x30FFFFFF) : hovered ? 0x14FFFFFF : 0x0AFFFFFF);
			VeloDraw.strokeRounded(context, x, listTop, lw, 16, 5, active ? VeloUi.withAlpha(theme.accentStart(), 0xB0) : 0x14FFFFFF);
			net.veloclient.velo.client.gui.title.MenuKit.icon(context, "party", x + 5, listTop + 3, 10, partyInvites > 0 ? theme.accentStart() | 0xFF000000 : 0xFFB3A8A9);
			context.drawTextWithShadow(this.textRenderer, VeloUi.trim(label, lw - 24), x + 19, listTop + 4, 0xFFEDE6E6);
			hits.add(new VeloUi.Hit(x, listTop, lw, 16, () -> {
				view = View.PARTY;
				rightScroll = 0;
				layoutContent();
			}));
			listTop += 20;
		}

		// Friends list: online first, then offline, each under its own small heading.
		listTop += 2;
		int listBottom = contentBottom() - CARD_PAD - 16;
		// Footer: Blocked and the popup settings open beside the list.
		{
			int fy = contentBottom() - CARD_PAD - 11;
			int fx = x + 2;
			for (Object[] link : new Object[][] {{"Blocked (" + state.blocked.size() + ")", View.BLOCKED}, {"Popups", View.NOTIFICATIONS}}) {
				String label = (String) link[0];
				int w = this.textRenderer.getWidth(label);
				boolean over = VeloUi.inside(mouseX, mouseY, fx, fy - 2, w, 12);
				context.drawTextWithShadow(this.textRenderer, label, fx, fy, view == link[1] ? 0xFFFFFFFF : over ? 0xFFEDE6E6 : 0xFF8E8384);
				View target = (View) link[1];
				hits.add(new VeloUi.Hit(fx, fy - 2, w, 12, () -> {
					view = target;
					rightScroll = 0;
					layoutContent();
				}));
				fx += w + 14;
			}
		}
		if (listBottom - listTop < 12) {
			return;
		}
		int listHeight = listBottom - listTop;
		List<SocialClient.Friend> online = state.friends.stream().filter(f -> f.online).toList();
		List<SocialClient.Friend> offline = state.friends.stream().filter(f -> !f.online).toList();
		int sectionH = 14;
		int contentHeight = (online.isEmpty() ? 0 : sectionH) + (offline.isEmpty() ? 0 : sectionH) + state.friends.size() * (ROW_HEIGHT + 2);
		friendsScroll = Math.max(0, Math.min(friendsScroll, Math.max(0, contentHeight - listHeight)));
		if (state.friends.isEmpty()) {
			int lineY = listTop + 8;
			for (Text line : net.veloclient.velo.client.gui.title.MenuKit.wrap(this.textRenderer, "No friends yet. Type a username above and press Add.",
					net.veloclient.velo.client.gui.title.MenuKit::ui, lw - 8)) {
				net.veloclient.velo.client.gui.title.MenuKit.text(context, this.textRenderer, line, x + 4, lineY, net.veloclient.velo.client.gui.title.MenuKit.TEXT_3);
				lineY += 11;
			}
		}
		context.enableScissor(x, listTop, x + lw, listBottom);
		int rowY = listTop - (int) friendsScroll;
		for (int section = 0; section < 2; section++) {
			List<SocialClient.Friend> group = section == 0 ? online : offline;
			if (group.isEmpty()) {
				continue;
			}
			net.veloclient.velo.client.gui.title.MenuKit.text(context, this.textRenderer,
					net.veloclient.velo.client.gui.title.MenuKit.small((section == 0 ? "ONLINE  " : "OFFLINE  ") + group.size()), x + 4, rowY + 4,
					net.veloclient.velo.client.gui.title.MenuKit.TEXT_3);
			rowY += sectionH;
			for (SocialClient.Friend friend : group) {
				if (rowY + ROW_HEIGHT >= listTop && rowY <= listBottom) {
					drawFriendRow(context, friend, x, rowY, mouseX, mouseY, listTop, listBottom);
				}
				rowY += ROW_HEIGHT + 2;
			}
		}
		context.disableScissor();
		drawScrollbar(context, x + lw - 2, listTop, listHeight, contentHeight, friendsScroll);
	}

	private void drawFriendRow(DrawContext context, SocialClient.Friend friend, int x, int y, int mouseX, int mouseY, int clipTop, int clipBottom) {
		Theme theme = ThemeManager.active();
		int rowW = leftWidth() - CARD_PAD * 2;
		boolean isSelected = view == View.CHAT && friend.uuid.equals(selected);
		boolean hovered = mouseY >= clipTop && mouseY < clipBottom && VeloUi.inside(mouseX, mouseY, x, y, rowW, ROW_HEIGHT);
		if (isSelected || hovered) {
			int bg = isSelected ? net.veloclient.velo.client.gui.widget.VeloStyle.glassOr(VeloAnim.lerpArgb(theme.accentStart(), 0xFF000000, 0.55f), 0x2EFFFFFF) : VeloUi.withAlpha(0xFFFFFFFF, 0x12);
			VeloDraw.fillRounded(context, x, y, rowW - 4, ROW_HEIGHT, 5, bg);
		}
		if (isSelected) {
			VeloDraw.fillRounded(context, x, y + 5, 2, ROW_HEIGHT - 10, 1, theme.accentStart());
		}
		PlayerHeads.draw(context, friend.uuid, friend.username, x + 6, y + 5, 20);
		VeloDraw.fillCircle(context, x + 25, y + 24, 3, 0xFF101010);
		VeloDraw.fillCircle(context, x + 25, y + 24, 2, FriendStatus.dotColor(friend));
		int textX = x + 32;
		int badgeSpace = friend.unread > 0 ? 22 : 0;
		// A friend who is on Velo right now: their badges behind the name.
		int[] badges = friend.online && net.veloclient.velo.client.network.VeloUserRegistry.isOnlineName(friend.username)
				? VeloBadge.kindsOf(null, friend.username) : new int[0];
		int badgesWidth = badges.length == 0 ? 0 : VeloBadge.width(badges) + 3;
		var shownName = VeloUi.trim(friend.username, rowW - 40 - badgeSpace - badgesWidth);
		context.drawTextWithShadow(this.textRenderer, shownName, textX, y + 5,
				friend.online ? theme.text() : VeloUi.withAlpha(theme.text(), 0xAA));
		VeloBadge.draw(context, textX + this.textRenderer.getWidth(shownName) + 3, y + 5 + (this.textRenderer.fontHeight - VeloBadge.SIZE) / 2, badges);
		String status = FriendStatus.describe(friend);
		if (SocialSettings.isMuted(friend.uuid)) {
			status = "(muted) " + status;
		}
		context.drawTextWithShadow(this.textRenderer, VeloUi.trim(status, rowW - 40), textX, y + 17, VeloUi.muted());
		if (friend.unread > 0) {
			String count = friend.unread > 99 ? "99+" : String.valueOf(friend.unread);
			int badgeWidth = Math.max(14, this.textRenderer.getWidth(count) + 6);
			int badgeX = x + rowW - 8 - badgeWidth;
			VeloDraw.fillRounded(context, badgeX, y + 4, badgeWidth, 11, 5, theme.accentStart());
			context.drawTextWithShadow(this.textRenderer, count, badgeX + (badgeWidth - this.textRenderer.getWidth(count)) / 2, y + 6, theme.onAccent());
		}
		if (hovered && !inParty(friend.uuid) && y + 8 >= clipTop && y + 22 <= clipBottom) {
			hits.add(VeloUi.pill(context, x + rowW - 24, y + 7, 18, 16, "+", 1, mouseX, mouseY, () -> {
				report(SocialClient.partyInvite(friend.uuid), "Invited " + friend.username + " to your party");
				view = View.PARTY;
				layoutContent();
			}));
		}
		if (hovered && net.veloclient.velo.client.hosting.WorldHosting.canHost() && y + 8 >= clipTop && y + 22 <= clipBottom) {
			hits.add(VeloUi.pill(context, x + rowW - 70, y + 7, 42, 16, "Invite", 1, mouseX, mouseY, () ->
					net.veloclient.velo.client.hosting.WorldHosting.inviteFriend(friend.uuid, error -> net.veloclient.velo.client.hosting.WorldHosting.toast(
							error == null ? "Invite sent" : "Couldn't invite " + friend.username,
							error == null ? friend.username + " can join your world now" : error))));
		}
		if (hovered) {
			hits.add(new VeloUi.Hit(x, Math.max(y, clipTop), rowW, Math.min(ROW_HEIGHT, clipBottom - Math.max(y, clipTop)), () -> {
				view = View.CHAT;
				select(friend.uuid);
				layoutContent();
			}));
		}
	}

	private void renderRight(DrawContext context, int mouseX, int mouseY) {
		int x = rightX();
		int width = rightWidth();
		int y = contentY();
		cardPanel(context, x, y, width, contentBottom() - y);

		int bodyTop = y + 12;
		if (view == View.PARTY) {
			renderParty(context, x, bodyTop, width, mouseX, mouseY);
			return;
		}
		if (view == View.CHAT) {
			renderChat(context, x, bodyTop, width, mouseX, mouseY);
			return;
		}
		// The list views scroll inside the panel and are clipped to it; clicks outside the visible
		// part are ignored so a scrolled-away button can't be hit through the panel edge.
		int bodyBottom = contentBottom() - 4;
		int hitsBefore = hits.size();
		context.enableScissor(x, bodyTop, x + width, bodyBottom);
		int top = bodyTop - (int) rightScroll;
		int end = switch (view) {
			case REQUESTS -> renderRequests(context, x, top, width, mouseX, mouseY);
			case BLOCKED -> renderBlocked(context, x, top, width, mouseX, mouseY);
			default -> renderNotificationSettings(context, x, top, width, mouseX, mouseY);
		};
		context.disableScissor();
		clipHits(hitsBefore, bodyTop, bodyBottom);
		int contentHeight = end - top;
		rightScroll = Math.max(0, Math.min(rightScroll, Math.max(0, contentHeight - (bodyBottom - bodyTop))));
		drawScrollbar(context, x + width - 2, bodyTop, bodyBottom - bodyTop, contentHeight, rightScroll);
	}

	/** Drops/shrinks hits registered since {@code from} so only their part inside [top, bottom) stays clickable. */
	private void clipHits(int from, int top, int bottom) {
		for (int i = hits.size() - 1; i >= from; i--) {
			VeloUi.Hit hit = hits.get(i);
			int y1 = Math.max(hit.y(), top);
			int y2 = Math.min(hit.y() + hit.height(), bottom);
			if (y2 <= y1) {
				hits.remove(i);
			} else if (y1 != hit.y() || y2 != hit.y() + hit.height()) {
				hits.set(i, new VeloUi.Hit(hit.x(), y1, hit.width(), y2 - y1, hit.action()));
			}
		}
	}

	private static boolean inParty(String uuid) {
		var party = SocialClient.party();
		if (party == null) {
			return false;
		}
		for (String key : new String[] {"members", "invited"}) {
			if (party.has(key)) {
				for (var member : party.getAsJsonArray(key)) {
					if (uuid.equals(member.getAsJsonObject().get("uuid").getAsString())) {
						return true;
					}
				}
			}
		}
		return false;
	}

	private static String str(com.google.gson.JsonObject o, String key) {
		return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString() : "";
	}

	/** Party tab: invites, members (click one for leader actions), party chat. */
	private void renderParty(DrawContext context, int x, int top, int width, int mouseX, int mouseY) {
		Theme theme = ThemeManager.active();
		int y = top;
		for (var invite : SocialClient.partyInvites()) {
			int h = 38;
			VeloDraw.fillRounded(context, x + 6, y, width - 12, h, 7, VeloUi.withAlpha(theme.accentStart(), 0x40));
			PlayerHeads.draw(context, str(invite, "from"), str(invite, "fromName"), x + 12, y + 7, 24);
			context.drawTextWithShadow(this.textRenderer, VeloUi.trim(str(invite, "fromName") + " invited you", width - 150), x + 42, y + 8, 0xFFFFFFFF);
			context.drawTextWithShadow(this.textRenderer, VeloUi.trim(str(invite, "leaderName") + "'s party", width - 150), x + 42, y + 21,
					VeloUi.withAlpha(0xFFFFFFFF, 0xB0));
			String partyId = str(invite, "party");
			hits.add(VeloUi.pill(context, x + width - 112, y + 11, 50, 16, "Join", 2, mouseX, mouseY,
					() -> report(SocialClient.partyRespond(partyId, true), "You joined the party")));
			hits.add(VeloUi.pill(context, x + width - 58, y + 11, 46, 16, "Decline", 0, mouseX, mouseY,
					() -> report(SocialClient.partyRespond(partyId, false), "Invite declined")));
			y += h + 6;
		}
		var party = SocialClient.party();
		if (party == null) {
			int lineY = y + 10;
			for (String line : VeloUi.wrap("Play together: party chat (/" + net.veloclient.velo.client.social.PartyChat.commandName()
					+ "), pings for your party, live positions on the world map, shared waypoints and launching together from the launcher.", width - 24)) {
				context.drawTextWithShadow(this.textRenderer, line, x + 12, lineY, VeloUi.muted());
				lineY += 11;
			}
			hits.add(VeloUi.pill(context, x + 12, lineY + 6, 110, 18, "Start a party", 1, mouseX, mouseY,
					() -> report(SocialClient.partyCreate(), "Party started - hover a friend and click + to invite")));
			context.drawTextWithShadow(this.textRenderer, VeloUi.trim("or hover a friend on the left and click +", width - 140), x + 130, lineY + 11,
					VeloUi.muted());
			return;
		}
		String me = SocialClient.myUuidPublic();
		boolean leader = SocialClient.isPartyLeader();
		String leaderUuid = str(party, "leader");
		var members = party.getAsJsonArray("members");
		// header: the title on the left, Leave on the same line at the right
		int leaveW = VeloUi.pillWidth("Leave party", 3);
		context.drawTextWithShadow(this.textRenderer, "PARTY  " + members.size() + "/8", x + 10, y + 3, theme.text());
		// left of the panel's close cross (top right), never under it
		hits.add(VeloUi.pill(context, x + width - 36 - leaveW, y + 1, leaveW, 16, "Leave party", 3, mouseX, mouseY,
				() -> report(SocialClient.partyLeave(), "You left the party")));
		y += 22;
		// Opt-in extras, off for every new party (your live position on the party's maps, voice, and - leader - asking
		// everyone to follow you): a row of their own, each pill as wide as its words, wrapping when the panel is narrow
		java.util.List<Object[]> toggles = new java.util.ArrayList<>();
		toggles.add(new Object[] {"Share location", net.veloclient.velo.client.worldmap.PartyLocator.sharing(),
				(Runnable) () -> net.veloclient.velo.client.worldmap.PartyLocator.setSharing(!net.veloclient.velo.client.worldmap.PartyLocator.sharing())});
		if (net.veloclient.velo.client.social.PartyVoice.available()) {
			toggles.add(new Object[] {"Voice group", SocialSettings.voiceGroup(), (Runnable) () -> SocialSettings.setVoiceGroup(!SocialSettings.voiceGroup())});
		}
		if (leader) {
			toggles.add(new Object[] {"Follow me", net.veloclient.velo.client.social.PartyFollow.requesting(),
					(Runnable) () -> net.veloclient.velo.client.social.PartyFollow.setRequesting(!net.veloclient.velo.client.social.PartyFollow.requesting())});
		}
		int tx = x + 10;
		for (Object[] toggle : toggles) {
			String label = (String) toggle[0];
			int tw = VeloUi.pillWidth(label, 1);
			if (tx + tw > x + width - 8 && tx > x + 10) {
				tx = x + 10;
				y += 20;
			}
			hits.add(VeloUi.pill(context, tx, y, tw, 16, label, (Boolean) toggle[1] ? 1 : 0, mouseX, mouseY, (Runnable) toggle[2]));
			tx += tw + 4;
		}
		y += 30;
		int slot = 58;
		int hx = x + 10;
		for (var element : members) {
			var member = element.getAsJsonObject();
			String uuid = str(member, "uuid");
			String name = str(member, "name");
			boolean online = member.has("online") && member.get("online").getAsBoolean();
			boolean hovered = VeloUi.inside(mouseX, mouseY, hx, y, slot - 4, 40);
			if (uuid.equals(partyMember) || hovered) {
				VeloDraw.fillRounded(context, hx - 2, y - 2, slot - 2, 42, 5, VeloUi.withAlpha(0xFFFFFFFF, uuid.equals(partyMember) ? 0x22 : 0x12));
			}
			PlayerHeads.draw(context, uuid, name, hx + (slot - 4 - 22) / 2, y + 2, 22);
			net.veloclient.velo.client.social.VoiceRing.draw(context, uuid, hx + (slot - 4 - 22) / 2, y + 2, 22);
			VeloDraw.fillCircle(context, hx + (slot - 4) / 2 + 10, y + 23, 3, 0xFF101010);
			VeloDraw.fillCircle(context, hx + (slot - 4) / 2 + 10, y + 23, 2, online ? 0xFF43D17A : 0xFF7A7A80);
			if (uuid.equals(leaderUuid)) {
				context.drawTextWithShadow(this.textRenderer, "\u265B", hx + (slot - 4) / 2 - 3, y - 7, 0xFFFFC53D);
			}
			String shown = VeloUi.trim(uuid.equals(me) ? "You" : name, slot - 6);
			context.drawTextWithShadow(this.textRenderer, shown, hx + (slot - 4 - this.textRenderer.getWidth(shown)) / 2, y + 28,
					online ? theme.text() : VeloUi.muted());
			if (leader && !uuid.equals(me)) {
				hits.add(new VeloUi.Hit(hx, y, slot - 4, 40, () -> partyMember = uuid.equals(partyMember) ? null : uuid));
			}
			hx += slot;
			if (hx + slot > x + width) {
				// next row (eight members don't fit one line of a narrow panel): never cut off
				hx = x + 10;
				y += 50;
			}
		}
		y += hx == x + 10 ? 6 : 50;
		String[] voice = net.veloclient.velo.client.social.PartyVoice.current();
		if (voice != null) {
			String line = "Voice chat group: " + voice[0] + "   password: " + voice[1];
			context.drawTextWithShadow(this.textRenderer, VeloUi.trim(line, width - 90), x + 10, y + 2, VeloUi.muted());
			String password = voice[1];
			hits.add(VeloUi.pill(context, x + width - 72, y - 2, 62, 14, "Copy", 0, mouseX, mouseY, () -> MinecraftClient.getInstance().keyboard.setClipboard(password)));
			y += 16;
		}
		if (leader && partyMember != null) {
			String target = partyMember;
			int promoteW = VeloUi.pillWidth("Make leader", 1);
			int removeW = VeloUi.pillWidth("Remove", 3);
			hits.add(VeloUi.pill(context, x + 10, y, promoteW, 16, "Make leader", 1, mouseX, mouseY, () -> {
				partyMember = null;
				report(SocialClient.partyTransfer(target), "Leadership handed over");
			}));
			hits.add(VeloUi.pill(context, x + 14 + promoteW, y, removeW, 16, "Remove", 3, mouseX, mouseY, () -> {
				partyMember = null;
				report(SocialClient.partyKick(target), "Removed from the party");
			}));
			y += 22;
		}
		// Party chat, newest at the bottom above the input.
		int chatTop = y;
		int chatBottom = contentBottom() - 30;
		VeloDraw.fillRounded(context, x + 6, chatTop, width - 12, chatBottom - chatTop, 5, VeloUi.withAlpha(0xFF000000, 0x30));
		context.enableScissor(x + 6, chatTop, x + width - 6, chatBottom);
		var chat = party.has("chat") ? party.getAsJsonArray("chat") : new com.google.gson.JsonArray();
		int lineY = chatBottom - 4 + (int) chatScroll;
		for (int i = chat.size() - 1; i >= 0 && lineY > chatTop - 200; i--) {
			var line = chat.get(i).getAsJsonObject();
			boolean system = "system".equals(str(line, "kind"));
			boolean mine = str(line, "from").equals(me);
			int nameColor = mine ? net.veloclient.velo.client.gui.title.MenuKit.accentText() : 0xFF7FD8FF;
			String text = system ? str(line, "text") : str(line, "name") + ": " + str(line, "text");
			List<String> wrapped = VeloUi.wrap(text, width - 24);
			for (int w = wrapped.size() - 1; w >= 0; w--) {
				lineY -= 10;
				int color = system ? VeloUi.muted() : w == 0 ? nameColor : theme.text();
				if (!system && w == 0) {
					String name = str(line, "name") + ":";
					context.drawTextWithShadow(this.textRenderer, name, x + 12, lineY, nameColor);
					context.drawTextWithShadow(this.textRenderer, wrapped.get(0).substring(Math.min(wrapped.get(0).length(), name.length())),
							x + 12 + this.textRenderer.getWidth(name), lineY, theme.text());
				} else {
					context.drawTextWithShadow(this.textRenderer, wrapped.get(w), x + 12, lineY, color);
				}
			}
			lineY -= 3;
		}
		context.disableScissor();
		chatScroll = Math.max(0, chatScroll);
		VeloDraw.fillRounded(context, x + 8, contentBottom() - 24, width - 68, 18, 5, fieldColor(chatField != null && chatField.isFocused()));
		VeloDraw.strokeRounded(context, x + 8, contentBottom() - 24, width - 68, 18, 5, 0x17FFFFFF);
		hits.add(VeloUi.pill(context, x + width - 56, contentBottom() - 24, 48, 18, "Send", 1, mouseX, mouseY, this::submitMessage));
		// Report someone in the party chat.
		java.util.List<String[]> others = new java.util.ArrayList<>();
		for (var element : members) {
			var member = element.getAsJsonObject();
			if (!str(member, "uuid").equals(me)) {
				others.add(new String[] {str(member, "uuid"), str(member, "name")});
			}
		}
		if (!others.isEmpty()) {
			int reportW = VeloUi.pillWidth("Report", 3);
			hits.add(VeloUi.pill(context, x + width - 8 - reportW, chatTop + 2, reportW, 14, "Report", 3, mouseX, mouseY,
					() -> this.client.setScreen(ReportScreen.party(this, others))));
		}
	}

	private void renderChat(DrawContext context, int x, int top, int width, int mouseX, int mouseY) {
		Theme theme = ThemeManager.active();
		SocialClient.Friend friend = SocialClient.friend(selected);
		if (friend == null) {
			SocialClient.State state = SocialClient.snapshot();
			String hint = state.friends.isEmpty()
					? "Add a friend on the left - they'll get a request they can accept in the launcher or in game."
					: "Pick a friend on the left to chat.";
			// Launcher empty state: an icon chip, a heading and one quiet line.
			int midY = top + Math.max(30, (contentBottom() - top) / 2 - 40);
			int chip = 24;
			VeloDraw.fillRounded(context, x + (width - chip) / 2, midY, chip, chip, 7, 0x14FFFFFF);
			net.veloclient.velo.client.gui.title.MenuKit.icon(context, "feedback", x + (width - 12) / 2, midY + 6, 12,
					net.veloclient.velo.client.gui.title.MenuKit.TEXT_2);
			Text heading = net.veloclient.velo.client.gui.title.MenuKit.displaySm(state.friends.isEmpty() ? "Add your first friend" : "Pick a friend to chat");
			net.veloclient.velo.client.gui.title.MenuKit.text(context, this.textRenderer, heading, x + (width - this.textRenderer.getWidth(heading)) / 2,
					midY + chip + 10, net.veloclient.velo.client.gui.title.MenuKit.TEXT);
			int lineY = midY + chip + 26;
			String sub = state.friends.isEmpty() ? hint : "Messages also pop up while you play.";
			for (Text line : net.veloclient.velo.client.gui.title.MenuKit.wrap(this.textRenderer, sub, net.veloclient.velo.client.gui.title.MenuKit::ui, width - 40)) {
				net.veloclient.velo.client.gui.title.MenuKit.text(context, this.textRenderer, line, x + (width - this.textRenderer.getWidth(line)) / 2, lineY,
						net.veloclient.velo.client.gui.title.MenuKit.TEXT_3);
				lineY += 11;
			}
			return;
		}

		// Header: who, where, actions (actions drop to their own row when the panel is narrow).
		String joinableHere = joinableAddress(friend);
		int buttonsWidth = 46 + 58 + 52 + 52 + (joinableHere != null ? 52 : 0) + 8 + 30;   // + the panel's close button
		boolean stacked = width - buttonsWidth < 150;
		int textWidth = stacked ? width - 50 : width - buttonsWidth - 52;
		PlayerHeads.draw(context, friend.uuid, friend.username, x + 8, top, 24);
		context.drawTextWithShadow(this.textRenderer, VeloUi.trim(friend.username, textWidth), x + 38, top + 2, theme.text());
		VeloDraw.fillCircle(context, x + 41, top + 17, 2, FriendStatus.dotColor(friend));
		context.drawTextWithShadow(this.textRenderer, VeloUi.trim(FriendStatus.describe(friend), textWidth - 9), x + 47, top + 13, VeloUi.muted());
		int buttonRow = stacked ? top + 28 : top + 3;
		int buttonX = x + width - 8 - (stacked ? 0 : 30);   // clear of the close button
		boolean muted = SocialSettings.isMuted(friend.uuid);
		// Shrink the buttons evenly when even a row of their own is too narrow for them.
		int buttonCount = joinableHere != null ? 5 : 4;
		float fit = Math.min(1f, (width - 16 - 4f * buttonCount) / (buttonsWidth - 8f));
		int blockWidth = Math.round(46 * fit);
		int unfriendWidth = Math.round(54 * fit);
		int muteWidth = Math.round(48 * fit);
		int joinWidth = Math.round(48 * fit);
		int reportWidth = Math.round(48 * fit);
		buttonX -= reportWidth;
		hits.add(VeloUi.pill(context, buttonX, buttonRow, reportWidth, 16, "Report", 3, mouseX, mouseY,
				() -> this.client.setScreen(new ReportScreen(this, friend.uuid, friend.username))));
		buttonX -= blockWidth + 4;
		hits.add(confirmPill(context, buttonX, buttonRow, blockWidth, "Block", "block:" + friend.uuid, mouseX, mouseY,
				() -> report(SocialClient.block(friend.uuid), "Blocked " + friend.username)));
		buttonX -= unfriendWidth + 4;
		hits.add(confirmPill(context, buttonX, buttonRow, unfriendWidth, "Unfriend", "unfriend:" + friend.uuid, mouseX, mouseY,
				() -> report(SocialClient.unfriend(friend.uuid), "Removed " + friend.username)));
		buttonX -= muteWidth + 4;
		hits.add(VeloUi.pill(context, buttonX, buttonRow, muteWidth, 16, muted ? "Unmute" : "Mute", 0, mouseX, mouseY, () -> {
			SocialSettings.setMuted(friend.uuid, !muted);
			flash(muted ? "Popups from " + friend.username + " are back on" : "No more popups from " + friend.username, false);
		}));
		String joinable = joinableAddress(friend);
		if (joinable != null) {
			boolean sameServer = joinable.equalsIgnoreCase(String.valueOf(ClientCompat.currentServerAddress()))
					&& ClientCompat.dimensionId() != null;
			buttonX -= joinWidth + 4;
			VeloUi.Hit join = VeloUi.pill(context, buttonX, buttonRow, joinWidth, 16, sameServer ? "Here" : "Join", sameServer ? 0 : 2,
					mouseX, mouseY, () -> ClientCompat.joinServer(joinable, friend.username + "'s server"));
			if (!sameServer) {
				hits.add(join);
			}
		}

		int chatTop = top + (stacked ? 50 : 30);
		context.fill(x + 6, chatTop - 3, x + width - 6, chatTop - 2, VeloUi.withAlpha(theme.text(), 0x20));
		int chatBottom = contentBottom() - 34;
		if (chatBottom - chatTop < 12) {
			return;
		}
		drawMessages(context, friend, x + 6, chatTop, width - 12, chatBottom - chatTop, mouseX, mouseY);

		// Input bar.
		int inputY = contentBottom() - 26;
		boolean focused = chatField != null && chatField.isFocused();
		VeloDraw.fillRounded(context, x + 8, inputY, width - 72, 22, 11, focused ? 0x26FFFFFF : 0x16FFFFFF);
		if (focused) {
			VeloDraw.strokeRounded(context, x + 8, inputY, width - 72, 22, 11, 0x52FFFFFF);
		}
		hits.add(VeloUi.pill(context, x + width - 58, inputY, 50, 22, "Send", 1, mouseX, mouseY, this::submitMessage));
	}

	private void drawMessages(DrawContext context, SocialClient.Friend friend, int x, int top, int width, int height, int mouseX, int mouseY) {
		Theme theme = ThemeManager.active();
		List<SocialClient.Message> messages = SocialClient.conversation(friend.uuid);
		String me = SocialClient.snapshot().me != null ? SocialClient.snapshot().me.uuid : "";
		int maxBubble = (int) (width * 0.72f);

		// Lay out bottom-up so the newest message sits right above the input.
		record Laid(SocialClient.Message message, boolean mine, List<String> lines, int bubbleWidth, int height, boolean showTime) {
		}
		List<Laid> laid = new ArrayList<>();
		int total = 0;
		for (int i = 0; i < messages.size(); i++) {
			SocialClient.Message message = messages.get(i);
			boolean mine = message.from.equals(me);
			SocialClient.Message next = i + 1 < messages.size() ? messages.get(i + 1) : null;
			boolean showTime = next == null || !next.from.equals(message.from) || next.time - message.time > 5 * 60_000;
			List<String> lines;
			int bubbleWidth;
			int bubbleHeight;
			if (message.isWaypoint()) {
				lines = List.of();
				bubbleWidth = Math.min(maxBubble, 190);
				bubbleHeight = mine ? 34 : 52;
			} else {
				lines = VeloUi.wrap(message.text, maxBubble - 20);
				int widest = 0;
				for (String line : lines) {
					widest = Math.max(widest, this.textRenderer.getWidth(line));
				}
				bubbleWidth = widest + 20;
				bubbleHeight = lines.size() * 12 + 12;   // roomier bubbles, easier to read
				// A shared clip link gets a Watch button: it plays right here in the game.
				if (net.veloclient.velo.client.clips.core.ClipTools.shareId(message.text) != null) {
					bubbleWidth = Math.max(bubbleWidth, 120);
					bubbleHeight += 24;
				}
			}
			int h = bubbleHeight + (showTime ? 13 : 4);
			laid.add(new Laid(message, mine, lines, bubbleWidth, h, showTime));
			total += h;
		}
		chatScroll = Math.max(0, Math.min(chatScroll, Math.max(0, total - height)));

		context.enableScissor(x, top, x + width, top + height);
		if (messages.isEmpty()) {
			context.drawCenteredTextWithShadow(this.textRenderer, Text.literal("Say hi to " + friend.username + "!"),
					x + width / 2, top + height / 2 - 4, VeloUi.muted());
		}
		int cursor = top + height + (int) chatScroll;
		for (int i = laid.size() - 1; i >= 0; i--) {
			Laid item = laid.get(i);
			cursor -= item.height();
			if (cursor > top + height || cursor + item.height() < top) {
				continue;
			}
			int bubbleHeight = item.height() - (item.showTime() ? 13 : 4);
			int bubbleX = item.mine() ? x + width - item.bubbleWidth() - 2 : x + 2;
			boolean glass = net.veloclient.velo.client.gui.widget.VeloStyle.glass();
			// yours in the accent (like a phone), theirs in glass
			int bubbleColor = item.mine() ? (glass ? net.veloclient.velo.client.gui.title.MenuKit.accent() : VeloAnim.lerpArgb(theme.accentStart(), 0xFF000000, 0.25f))
					: VeloUi.withAlpha(0xFFFFFFFF, 0x24);
			// text in the accent's own ink (a light accent took white text); a waypoint card has white lines, so it stays quiet
			int textColor = item.mine() ? glass ? net.veloclient.velo.client.gui.title.MenuKit.onAccent() : theme.onAccent() : 0xFFFFFFFF;
			if (item.message().isWaypoint()) {
				bubbleColor = VeloUi.withAlpha(0xFFFFFFFF, 0x24);
			}
			VeloDraw.fillRounded(context, bubbleX, cursor, item.bubbleWidth(), bubbleHeight, Math.min(11, bubbleHeight / 2f), bubbleColor);
			if (item.message().isWaypoint()) {
				drawWaypointCard(context, item.message(), item.mine(), friend, bubbleX, cursor, item.bubbleWidth(), mouseX, mouseY, top, top + height);
			} else {
				int lineY = cursor + 7;
				for (String line : item.lines()) {
					net.veloclient.velo.client.gui.title.MenuKit.text(context, this.textRenderer, Text.literal(line), bubbleX + 10, lineY, textColor);
					lineY += 12;
				}
				String clipId = net.veloclient.velo.client.clips.core.ClipTools.shareId(item.message().text);
				if (clipId != null && lineY + 20 > top && lineY < top + height) {
					String sender = item.mine() ? null : friend.username;
					hits.add(VeloUi.pill(context, bubbleX + 6, lineY + 2, item.bubbleWidth() - 12, 18, "▶  Watch clip", 1, mouseX, mouseY,
							() -> this.client.setScreen(new net.veloclient.velo.client.gui.media.ClipWatchScreen(this, clipId, sender))));
				}
			}
			if (item.showTime()) {
				String time = VeloUi.clock(item.message().time);
				int timeX = item.mine() ? x + width - 2 - this.textRenderer.getWidth(time) : x + 4;
				context.drawTextWithShadow(this.textRenderer, time, timeX, cursor + bubbleHeight + 2, VeloUi.withAlpha(theme.text(), 0x66));
			}
		}
		context.disableScissor();
		drawScrollbar(context, x + width, top, height, total, Math.max(0, total - height) - chatScroll);
	}

	private void drawWaypointCard(DrawContext context, SocialClient.Message message, boolean mine, SocialClient.Friend friend,
			int x, int y, int width, int mouseX, int mouseY, int clipTop, int clipBottom) {
		Map<String, Object> waypoint = message.waypoint;
		String icon = waypoint.get("icon") instanceof String s ? s : WaypointIcons.NONE;
		var stack = WaypointIcons.stack(icon);
		int color = waypoint.get("color") instanceof Number n ? n.intValue() | 0xFF000000 : 0xFFFFFFFF;
		if (stack != null) {
			context.drawItemWithoutEntity(stack, x + 6, y + 6);
		} else {
			VeloDraw.fillCircle(context, x + 14, y + 14, 6, color);
		}
		String name = waypoint.get("name") instanceof String s ? s : "Waypoint";
		context.drawTextWithShadow(this.textRenderer, VeloUi.trim(name, width - 34), x + 28, y + 5, color);
		String coords = String.format(Locale.ROOT, "%d, %d, %d  %s", (int) Math.floor(number(waypoint.get("x"))),
				(int) Math.floor(number(waypoint.get("y"))), (int) Math.floor(number(waypoint.get("z"))),
				WaypointManager.dimensionLabel(waypoint.get("dimension") instanceof String d ? d : "minecraft:overworld"));
		context.drawTextWithShadow(this.textRenderer, VeloUi.trim(coords, width - 34), x + 28, y + 17, VeloUi.withAlpha(0xFFFFFFFF, 0xB0));
		if (!mine) {
			boolean visible = y + 32 >= clipTop && y + 48 <= clipBottom;
			VeloUi.Hit hit = VeloUi.pill(context, x + 6, y + 32, width - 12, 15, "Add to my waypoints", 1, mouseX, mouseY, () -> {
				WaypointManager.importShared(waypoint, friend.username);
				flash("Added \"" + name + "\" to your waypoints", false);
			});
			if (visible) {
				hits.add(hit);
			}
		}
	}

	/** The server address a friend is playing on, if it's one you could join (not singleplayer/Realms). */
	static String joinableAddress(SocialClient.Friend friend) {
		if (friend == null || !friend.online || friend.activity == null || !"server".equals(friend.activity.kind)) {
			return null;
		}
		String address = friend.activity.detail;
		return address == null || address.isBlank() ? null : address;
	}

	private static double number(Object value) {
		return value instanceof Number n ? n.doubleValue() : 0;
	}

	private int renderRequests(DrawContext context, int x, int top, int width, int mouseX, int mouseY) {
		SocialClient.State state = SocialClient.snapshot();
		int y = top;
		context.drawTextWithShadow(this.textRenderer, "INCOMING", x + 10, y, VeloUi.muted());
		y += 12;
		if (state.incoming.isEmpty()) {
			context.drawTextWithShadow(this.textRenderer, "No pending requests.", x + 10, y + 2, VeloUi.withAlpha(ThemeManager.active().text(), 0x80));
			y += 16;
		}
		for (SocialClient.Request request : state.incoming) {
			drawPlayerRow(context, x + 6, y, width - 12, request.uuid, request.username, "Sent " + VeloUi.ago(request.time));
			int actions = actionsWidthFor(width - 12);
			int each = (actions - 8) / 2;
			hits.add(VeloUi.pill(context, x + width - 10 - actions, y + 7, each, 16, "Accept", 2, mouseX, mouseY,
					() -> report(SocialClient.respond(request.uuid, true), "You're now friends with " + request.username)));
			hits.add(VeloUi.pill(context, x + width - 10 - each, y + 7, each, 16, "Deny", 3, mouseX, mouseY,
					() -> report(SocialClient.respond(request.uuid, false), "Declined " + request.username)));
			y += ROW_HEIGHT + 2;
		}
		y += 8;
		context.drawTextWithShadow(this.textRenderer, "SENT", x + 10, y, VeloUi.muted());
		y += 12;
		if (state.outgoing.isEmpty()) {
			context.drawTextWithShadow(this.textRenderer, "Nothing waiting on others.", x + 10, y + 2, VeloUi.withAlpha(ThemeManager.active().text(), 0x80));
		}
		for (SocialClient.Request request : state.outgoing) {
			drawPlayerRow(context, x + 6, y, width - 12, request.uuid, request.username, "Waiting - sent " + VeloUi.ago(request.time));
			int cancelWidth = Math.min(54, actionsWidthFor(width - 12));
			hits.add(VeloUi.pill(context, x + width - 10 - cancelWidth, y + 7, cancelWidth, 16, "Cancel", 0, mouseX, mouseY,
					() -> report(SocialClient.cancelRequest(request.uuid), "Cancelled request to " + request.username)));
			y += ROW_HEIGHT + 2;
		}
		return y + 16;
	}

	private int renderBlocked(DrawContext context, int x, int top, int width, int mouseX, int mouseY) {
		SocialClient.State state = SocialClient.snapshot();
		int y = top;
		for (String line : VeloUi.wrap("Blocked players can't message you or send friend requests until you unblock them. They aren't told.", width - 20)) {
			context.drawTextWithShadow(this.textRenderer, line, x + 10, y, VeloUi.muted());
			y += 11;
		}
		y += 6;
		if (state.blocked.isEmpty()) {
			context.drawTextWithShadow(this.textRenderer, "You haven't blocked anyone.", x + 10, y + 2, VeloUi.withAlpha(ThemeManager.active().text(), 0x80));
		}
		for (SocialClient.PlayerRef ref : state.blocked) {
			drawPlayerRow(context, x + 6, y, width - 12, ref.uuid, ref.username, "Blocked");
			int unblockWidth = Math.min(60, actionsWidthFor(width - 12));
			hits.add(VeloUi.pill(context, x + width - 10 - unblockWidth, y + 7, unblockWidth, 16, "Unblock", 0, mouseX, mouseY,
					() -> report(SocialClient.unblock(ref.uuid), "Unblocked " + ref.username)));
			y += ROW_HEIGHT + 2;
		}
		return y + 16;
	}

	private int renderNotificationSettings(DrawContext context, int x, int top, int width, int mouseX, int mouseY) {
		Theme theme = ThemeManager.active();
		int y = top;
		boolean dnd = SocialSettings.doNotDisturb();
		y = switchRow(context, x + 10, y, width - 20, "Do not disturb", "Silence every friend popup at once.", dnd,
				mouseX, mouseY, () -> SocialSettings.setDoNotDisturb(!dnd));
		y += 4;
		context.fill(x + 10, y, x + width - 10, y + 1, VeloUi.withAlpha(theme.text(), 0x20));
		y += 6;
		y = switchRow(context, x + 10, y, width - 20, "Messages", "A popup when a friend messages you.", SocialSettings.messages(),
				mouseX, mouseY, () -> SocialSettings.setMessages(!SocialSettings.messages()));
		y = switchRow(context, x + 10, y, width - 20, "Friend requests", "Accept or deny right on the popup.", SocialSettings.requests(),
				mouseX, mouseY, () -> SocialSettings.setRequests(!SocialSettings.requests()));
		y = switchRow(context, x + 10, y, width - 20, "Friends coming online", "When a friend starts playing.", SocialSettings.online(),
				mouseX, mouseY, () -> SocialSettings.setOnline(!SocialSettings.online()));
		y = switchRow(context, x + 10, y, width - 20, "Shared waypoints", "When a friend sends you a waypoint.", SocialSettings.waypoints(),
				mouseX, mouseY, () -> SocialSettings.setWaypoints(!SocialSettings.waypoints()));
		y = switchRow(context, x + 10, y, width - 20, "Popup sound", "A soft chime with each popup.", SocialSettings.sound(),
				mouseX, mouseY, () -> SocialSettings.setSound(!SocialSettings.sound()));
		y += 4;
		for (String line : VeloUi.wrap("To mute one friend only, open their chat and press Mute.", width - 20)) {
			context.drawTextWithShadow(this.textRenderer, line, x + 10, y, VeloUi.muted());
			y += 11;
		}
		return y + 8;
	}

	private int switchRow(DrawContext context, int x, int y, int width, String title, String subtitle, boolean on,
			int mouseX, int mouseY, Runnable toggle) {
		Theme theme = ThemeManager.active();
		boolean hovered = VeloUi.inside(mouseX, mouseY, x, y, width, 26);
		if (hovered) {
			VeloDraw.fillRounded(context, x - 4, y - 2, width + 8, 28, 5, VeloUi.withAlpha(0xFFFFFFFF, 0x0E));
		}
		context.drawTextWithShadow(this.textRenderer, VeloUi.trim(title, width - 40), x, y + 2, theme.text());
		context.drawTextWithShadow(this.textRenderer, VeloUi.trim(subtitle, width - 40), x, y + 13, VeloUi.muted());
		int trackX = x + width - 30;
		int trackY = y + 6;
		VeloDraw.fillRounded(context, trackX, trackY, 28, 14, 7, on ? theme.accentStart() : 0xFF3A3A40);
		int knobX = on ? trackX + 16 : trackX + 2;
		VeloDraw.fillRounded(context, knobX, trackY + 2, 10, 10, 5, on && theme.onAccent() != 0xFFFFFFFF ? 0xFF22252B : 0xFFFFFFFF);
		hits.add(new VeloUi.Hit(x, y, width, 26, toggle));
		return y + 30;
	}

	private void drawPlayerRow(DrawContext context, int x, int y, int width, String uuid, String name, String subtitle) {
		VeloDraw.fillRounded(context, x, y, width, ROW_HEIGHT, 5, VeloUi.withAlpha(0xFFFFFFFF, 0x0C));
		PlayerHeads.draw(context, uuid, name, x + 6, y + 5, 20);
		int textWidth = Math.max(20, width - 40 - actionsWidthFor(width) - 4);
		context.drawTextWithShadow(this.textRenderer, VeloUi.trim(name, textWidth), x + 32, y + 5, ThemeManager.active().text());
		context.drawTextWithShadow(this.textRenderer, VeloUi.trim(subtitle, textWidth), x + 32, y + 17, VeloUi.muted());
	}

	private static int actionsWidthFor(int rowWidth) {
		return Math.min(130, rowWidth / 2);
	}

	/** A pill that needs a second click within 3s ("Unfriend" -> "Sure?") before doing anything destructive. */
	private VeloUi.Hit confirmPill(DrawContext context, int x, int y, int width, String label, String key, int mouseX, int mouseY, Runnable action) {
		boolean armed = key.equals(confirmAction) && System.currentTimeMillis() < confirmUntil;
		return VeloUi.pill(context, x, y, width, 16, armed ? "Sure?" : label, armed ? 3 : 0, mouseX, mouseY, () -> {
			if (armed) {
				confirmAction = null;
				action.run();
			} else {
				confirmAction = key;
				confirmUntil = System.currentTimeMillis() + 3000;
			}
		});
	}

	private void drawScrollbar(DrawContext context, int x, int top, int height, int contentHeight, double offset) {
		if (contentHeight <= height || height <= 0) {
			return;
		}
		int thumbHeight = Math.max(14, height * height / contentHeight);
		int maxOffset = contentHeight - height;
		int thumbY = top + (int) ((height - thumbHeight) * Math.max(0, Math.min(1, offset / maxOffset)));
		context.fill(x - 2, thumbY, x, thumbY + thumbHeight, VeloUi.withAlpha(ThemeManager.active().accentStart(), 0xAA));
	}

	/** The launcher's card: a slightly lifted graphite fill with a hairline edge. */
	private static void cardPanel(DrawContext context, int x, int y, int w, int h) {
		VeloDraw.fillRounded(context, x, y, w, h, 8, net.veloclient.velo.client.gui.widget.VeloStyle.glassOr(0xFF131318, 0x12FFFFFF));
		VeloDraw.strokeRounded(context, x, y, w, h, 8, 0x17FFFFFF);
	}

	private int panelColor() {
		return VeloUi.withAlpha(0xFF000000, 0x40);
	}

	private int fieldColor(boolean focused) {
		Theme theme = ThemeManager.active();
		return focused ? VeloAnim.lerpArgb(VeloUi.withAlpha(0xFF000000, 0x70), theme.accentStart(), 0.18f) : VeloUi.withAlpha(0xFF000000, 0x60);
	}

	// ---- Actions ----

	private void submitAdd() {
		String target = addField.getText().strip();
		if (target.isEmpty()) {
			flash("Type a username or UUID first", true);
			return;
		}
		SocialClient.sendRequest(target).thenAccept(error -> MinecraftClient.getInstance().execute(() -> {
			if (error == null) {
				addField.setText("");
				addFieldValue = "";
				flash("Friend request sent to " + target, false);
			} else {
				flash(error, true);
			}
		}));
	}

	private void submitMessage() {
		if (view == View.PARTY) {
			String text = chatField.getText().strip();
			if (text.isEmpty() || SocialClient.party() == null) {
				return;
			}
			chatField.setText("");
			chatFieldValue = "";
			chatScroll = 0;
			SocialClient.partyChat(text).thenAccept(error -> MinecraftClient.getInstance().execute(() -> {
				if (error != null) {
					chatField.setText(text);
					flash(error, true);
				}
			}));
			return;
		}
		SocialClient.Friend friend = SocialClient.friend(selected);
		String text = chatField.getText().strip();
		if (friend == null || text.isEmpty()) {
			return;
		}
		chatField.setText("");
		chatFieldValue = "";
		chatScroll = 0;
		SocialClient.sendMessage(friend.uuid, text).thenAccept(error -> MinecraftClient.getInstance().execute(() -> {
			if (error != null) {
				chatField.setText(text);
				flash(error, true);
			}
		}));
	}

	private void report(java.util.concurrent.CompletableFuture<String> future, String success) {
		future.thenAccept(error -> MinecraftClient.getInstance().execute(() -> flash(error == null ? success : error, error != null)));
	}

	private void flash(String message, boolean error) {
		feedback = message;
		feedbackError = error;
		feedbackUntil = System.currentTimeMillis() + 5000;
	}

	// ---- Input ----

	@Override
	public boolean mouseClicked(Click click, boolean doubled) {
		for (VeloUi.Hit hit : List.copyOf(hits)) {
			if (hit.contains(click.x(), click.y())) {
				hit.action().run();
				return true;
			}
		}
		return super.mouseClicked(click, doubled);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		if (mouseX < rightX()) {
			friendsScroll -= verticalAmount * 16;
		} else if (view == View.CHAT || view == View.PARTY) {
			chatScroll += verticalAmount * 16;
		} else {
			rightScroll -= verticalAmount * 16;
		}
		return true;
	}

	@Override
	public boolean keyPressed(net.minecraft.client.input.KeyInput input) {
		int key = input.key();
		if (key == net.veloclient.velo.client.util.Keys.ENTER || key == net.veloclient.velo.client.util.Keys.KP_ENTER) {
			if (chatField != null && chatField.isFocused()) {
				submitMessage();
				return true;
			}
			if (addField != null && addField.isFocused()) {
				submitAdd();
				return true;
			}
		}
		return super.keyPressed(input);
	}

	@Override
	public void removed() {
		if (openInstance == this) {
			openInstance = null;
		}
		super.removed();
	}

	@Override
	public void render(DrawContext context, int mouseX, int mouseY, float delta) {
		// Keep the open chat marked read as new messages arrive while you're looking at it.
		SocialClient.Friend friend = SocialClient.friend(selected);
		if (view == View.CHAT && friend != null && friend.unread > 0) {
			SocialClient.markRead(friend.uuid);
		}
		super.render(context, mouseX, mouseY, delta);
	}
}
