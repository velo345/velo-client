package net.veloclient.velo.client.gui.servers;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.narration.NarrationMessageBuilder;
import net.minecraft.client.gui.screen.narration.NarrationPart;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.veloclient.velo.client.gui.title.MenuKit;
import net.veloclient.velo.client.gui.widget.VeloDraw;
import net.veloclient.velo.client.hosting.WorldHosting;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The Velo server list, in place of vanilla's on the multiplayer screen: three folding sections - Discover (Velo's
 * partner servers, LuckySMP first), Favourites (starred) and All servers - as a grid of up to three glass cards per row,
 * each with the server's own icon and
 * MOTD in its own colours, players and ping. Click selects (vanilla's Join / Edit / Delete act on it), double click or
 * the play button joins, the star pins it to Favourites. Servers, pings and joining are vanilla's (see
 * {@link ServerCompat}).
 */
public final class VeloServerList extends ClickableWidget {

	private static final String DISCOVER = "discover";
	private static final String FAVOURITES = "favourites";
	private static final String ALL = "all";
	private static final String LAN = "lan";
	private static final int CARD_H = 74;
	/** A card never gets narrower than this; as many columns as fit, three at most. */
	private static final int MIN_CARD_W = 136;
	private static final int MAX_GRID_W = 900;
	/** The width vanilla gives a MOTD: what servers write theirs for. */
	private static final int MOTD_W = 270;
	private static final int HEADER_H = 22;
	private static final int GAP = 8;
	private static final Identifier UNKNOWN = Identifier.of("minecraft", "textures/misc/unknown_server.png");

	/** Partner servers that aren't in servers.dat, kept while the game runs (pinged again each time the list opens). */
	private static final Map<String, ServerCompat.Server> DETACHED = new LinkedHashMap<>();
	private static final Map<Object, Icon> ICONS = new HashMap<>();

	private record Icon(byte[] bytes, Identifier id) {
	}

	private record Row(String key, String section, ServerCompat.Server server, boolean partner, String note, int x, int y, int w, int h, String title,
			ServerCompat.Lan lan) {
	}

	/** A card's MOTD wrapped to its width - kept until the server answers with another one. */
	//? if <26.1 {
	private record Motd(Text text, int width, List<net.minecraft.text.OrderedText> lines) {
		static Motd of(TextRenderer textRenderer, Text text, int width) {
			List<net.minecraft.text.OrderedText> out = new ArrayList<>();
			for (net.minecraft.text.OrderedText line : textRenderer.wrapLines(text, width)) {
				// servers centre their MOTD with leading spaces for vanilla's wide rows - on a card that only pushes it out of sight
				boolean[] started = {false};
				line.accept((index, style, codePoint) -> {
					started[0] |= codePoint != ' ';
					return true;
				});
				if (!started[0]) {
					continue;
				}
				out.add(visitor -> {
					boolean[] ink = {false};
					return line.accept((index, style, codePoint) -> {
						ink[0] |= codePoint != ' ';
						return !ink[0] || visitor.accept(index, style, codePoint);
					});
				});
			}
			return new Motd(text, width, out);
		}
	}
	//?} else {
	/*private record Motd(Text text, int width, List<net.minecraft.util.FormattedCharSequence> lines) {
		static Motd of(TextRenderer textRenderer, Text text, int width) {
			List<net.minecraft.util.FormattedCharSequence> out = new ArrayList<>();
			for (net.minecraft.util.FormattedCharSequence line : textRenderer.wrapLines(text, width)) {
				// servers centre their MOTD with leading spaces for vanilla's wide rows - on a card that only pushes it out of sight
				boolean[] started = {false};
				line.accept((index, style, codePoint) -> {
					started[0] |= codePoint != ' ';
					return true;
				});
				if (!started[0]) {
					continue;
				}
				out.add(visitor -> {
					boolean[] ink = {false};
					return line.accept((index, style, codePoint) -> {
						ink[0] |= codePoint != ' ';
						return !ink[0] || visitor.accept(index, style, codePoint);
					});
				});
			}
			return new Motd(text, width, out);
		}
	}
	*///?}

	private final Map<Object, Motd> motds = new HashMap<>();
	// the lists behind the rows: read from vanilla a few times a second, not every frame (and not at all mid-drag)
	private List<ServerCompat.Server> all = List.of();
	private List<ServerCompat.Server> discover = List.of();
	private List<ServerCompat.Lan> lanWorlds = List.of();
	private boolean dirty = true;
	private long refreshedAt;

	private final Map<Object, String> titles = new HashMap<>();
	private final Screen screen;
	private final List<Row> rows = new ArrayList<>();
	private double scroll;
	private int contentH;
	private Object selected;
	private long lastClickAt;
	private Object lastClickOn;
	private final long openedAt = System.nanoTime();

	private final ClickableWidget vanilla;

	/** Opened from the title screen: a column over its place. */
	private final SceneColumn column = new SceneColumn();

	// -- drag to reorder (Favourites / All servers), the scrollbar, and the glide of every row --
	/** Where each row is drawn (content y), gliding to where it belongs - so cards make room and settle smoothly. */
	private final Map<String, float[]> shown = new HashMap<>();
	private long lastFrame = System.nanoTime();
	private Row pressRow;
	private double pressX;
	private double pressY;
	private boolean dragging;
	private Object dragRaw;
	private String dragSection;
	private double grab;
	private double grabX;
	private double lastMouseX;
	private int dragW;
	private int dragTarget;
	private float dragLift;
	private int cardsTop;
	private int cardsCount;
	private int cardsCols = 1;
	private boolean layoutReady;
	private int maxScroll;
	private int barH;
	private boolean barDrag;
	/** Favourites as last laid out (servers.dat ones and starred partners), in the player's own order. */
	private List<ServerCompat.Server> shownFavourites = List.of();
	private double lastMouseY;
	private double barGrab;

	/** The screenshot tour's pointer (held down), so a drag can be pictured without a real mouse. */
	public int[] tourMouse;

	/** After a dialog (edit, delete...): vanilla rebuilt its entries, so give it our selection again. */
	void reselect() {
		dirty = true;
		for (ServerCompat.Server s : ServerCompat.servers(screen)) {
			if (s.raw() == selected) {
				ServerCompat.select(screen, s);
				return;
			}
		}
		selected = null;
		ServerCompat.select(screen, null);
	}

	public VeloServerList(Screen screen, ClickableWidget vanilla, int x, int y, int width, int height) {
		super(x, y, width, height, Text.translatable("multiplayer.title"));
		this.screen = screen;
		this.vanilla = vanilla;
		for (ServerCompat.Server s : DETACHED.values()) {
			ServerCompat.resetPing(s);
		}
	}

	private int gridW() {
		return column.gridW(getWidth(), MAX_GRID_W);
	}

	private int gridX() {
		return getX() + column.colX(getWidth(), gridW());
	}

	private int columns() {
		return Math.max(1, Math.min(3, (gridW() + GAP) / (MIN_CARD_W + GAP)));
	}

	// ---- building the rows ----

	/** Reads the servers, partners and LAN worlds again. */
	private void refresh() {
		all = ServerCompat.servers(screen);
		Map<String, ServerCompat.Server> byAddress = new HashMap<>();
		for (ServerCompat.Server s : all) {
			byAddress.putIfAbsent(s.address().toLowerCase(Locale.ROOT), s);
		}
		// Discover: the partners (in the player's list or not)
		List<ServerCompat.Server> partnerServers = new ArrayList<>();
		titles.clear();
		for (Partner p : partners()) {
			ServerCompat.Server s = byAddress.get(p.address.toLowerCase(Locale.ROOT));
			if (s == null) {
				s = DETACHED.computeIfAbsent(p.address.toLowerCase(Locale.ROOT), a -> ServerCompat.detached(p.name, p.address));
			}
			partnerServers.add(s);
			titles.put(s.raw(), p.name);   // the partner's own name, not whatever the player typed into the list
		}
		discover = partnerServers;
		// starred partners that aren't in servers.dat count too (they only live in Discover)
		List<ServerCompat.Server> favourites = new ArrayList<>(all.stream().filter(s -> ServerPrefs.favourite(s.address())).toList());
		for (ServerCompat.Server s : discover) {
			if (ServerPrefs.favourite(s.address()) && favourites.stream().noneMatch(f -> f.raw() == s.raw())) {
				favourites.add(s);
			}
		}
		Map<Object, Integer> order = new HashMap<>();
		for (ServerCompat.Server s : favourites) {
			order.put(s.raw(), ServerPrefs.favouriteIndex(s.address()));
		}
		favourites.sort(java.util.Comparator.comparingInt(s -> order.get(s.raw())));
		shownFavourites = List.copyOf(favourites);
		lanWorlds = ServerCompat.lan(screen);
		dirty = false;
		refreshedAt = System.nanoTime();
	}

	private void build() {
		if (dirty || !dragging && System.nanoTime() - refreshedAt > 250_000_000L) {
			refresh();
		}
		rows.clear();
		int y = 0;
		y = section(DISCOVER, discover, true, y, null);
		y = section(FAVOURITES, shownFavourites, false, y, "Star a server to pin it here");
		y = lanSection(lanWorlds, y);
		y = section(ALL, all, false, y, "No servers yet - add one below");
		contentH = y;
	}

	private void header(String id, int count, int y) {
		rows.add(new Row("h:" + id, id, null, false, String.valueOf(count), gridX(), y, gridW(), HEADER_H, null, null));
	}

	private int section(String id, List<ServerCompat.Server> list, boolean partner, int y, String empty) {
		header(id, list.size(), y);
		y += HEADER_H;
		if (ServerPrefs.collapsed(id)) {
			return y + GAP;
		}
		if (list.isEmpty()) {
			if (empty != null) {
				rows.add(new Row("e:" + id, id, null, false, empty, gridX(), y, gridW(), 20, null, null));
				y += 20 + GAP;
			}
			return y + 4;
		}
		int cols = columns();   // one grid for every section
		int cw = (gridW() - GAP * (cols - 1)) / cols;
		if (dragging && id.equals(dragSection)) {
			list = preview(list);
			cardsTop = y;
			cardsCount = list.size();
			cardsCols = cols;
			dragW = cw;
			layoutReady = true;
		}
		for (int i = 0; i < list.size(); i++) {
			ServerCompat.Server s = list.get(i);
			boolean isPartner = partner || titles.containsKey(s.raw());
			rows.add(new Row("c:" + id + ":" + System.identityHashCode(s.raw()), id, s, isPartner, null, gridX() + (i % cols) * (cw + GAP),
					y + (i / cols) * (CARD_H + GAP), cw, CARD_H, titles.get(s.raw()), null));
		}
		return y + (list.size() + cols - 1) / cols * (CARD_H + GAP) + 4;
	}

	/** Friends' worlds on the same network - only there when there are some. */
	private int lanSection(List<ServerCompat.Lan> list, int y) {
		if (list.isEmpty()) {
			return y;
		}
		header(LAN, list.size(), y);
		y += HEADER_H;
		if (ServerPrefs.collapsed(LAN)) {
			return y + GAP;
		}
		int cols = columns();
		int cw = (gridW() - GAP * (cols - 1)) / cols;
		for (int i = 0; i < list.size(); i++) {
			ServerCompat.Lan lan = list.get(i);
			rows.add(new Row("l:" + System.identityHashCode(lan.entry()), LAN, null, false, null, gridX() + (i % cols) * (cw + GAP),
					y + (i / cols) * (CARD_H + GAP), cw, CARD_H, null, lan));
		}
		return y + (list.size() + cols - 1) / cols * (CARD_H + GAP) + 4;
	}

	private record Partner(String name, String address) {
	}

	private static List<Partner> partners() {
		List<Partner> out = new ArrayList<>();
		for (WorldHosting.Partner p : WorldHosting.partnersCached()) {
			out.add(new Partner(p.name(), p.address()));
		}
		if (out.stream().noneMatch(p -> p.address.equalsIgnoreCase("luckysmp.net"))) {
			out.add(0, new Partner("LuckySMP", "luckysmp.net"));   // the default partner, even when the feed isn't there
		}
		return out;
	}

	// ---- drawing ----

	@Override
	protected void renderWidget(DrawContext context, int mouseX, int mouseY, float delta) {
		// vanilla's list is the one the screen lays out (resize, returning from a dialog): follow it
		if (vanilla.getHeight() > 0) {
			setY(vanilla.getY());
			setHeight(vanilla.getHeight() - 8 + column.freed);
			setWidth(screen.width);
		}
		if (tourMouse != null) {
			mouseX = tourMouse[0];
			mouseY = tourMouse[1];
		}
		if (SceneColumn.available()) {
			column.draw(context, screen, this);
		} else {
			ListLook.background(context, screen.width, screen.height, openedAt);
		}
		long nowNs = System.nanoTime();
		float dt = Math.min(0.05f, (nowNs - lastFrame) / 1_000_000_000f);
		lastFrame = nowNs;
		boolean mouseDown = tourMouse != null || net.veloclient.velo.client.util.Keys.isMouseDown(net.veloclient.velo.client.util.Keys.MOUSE_LEFT);
		if (dragging && !mouseDown) {
			finishDrag();   // the release went to another widget (the buttons below, the title)
		}
		if (barDrag && !mouseDown) {
			barDrag = false;
		}
		int top = getY();
		lastMouseX = mouseX;
		lastMouseY = mouseY;
		if (dragging) {
			dragLift = Math.min(1f, dragLift + dt * 7f);
			// held near the top / bottom edge (or beyond it): the list scrolls so the rest comes into reach
			double zone = 40;
			double fromTop = mouseY - top;
			double fromBottom = top + getHeight() - mouseY;
			double speed = 0;
			if (fromTop < zone) {
				speed = -Math.min(2.5, (zone - fromTop) / zone);   // the further past the edge, the faster
			} else if (fromBottom < zone) {
				speed = Math.min(2.5, (zone - fromBottom) / zone);
			}
			scroll += speed * 900 * dt;
			if (layoutReady) {
				double centreY = mouseY - grab - top - 4 + (int) scroll + CARD_H / 2.0;
				double centreX = mouseX - grabX - gridX() + dragW / 2.0;
				int col = Math.max(0, Math.min(cardsCols - 1, (int) Math.floor(centreX / (dragW + GAP))));
				int line = Math.max(0, (int) Math.floor((centreY - cardsTop) / (CARD_H + GAP)));
				dragTarget = Math.max(0, Math.min(cardsCount - 1, line * cardsCols + col));
			}
		}
		build();
		maxScroll = Math.max(0, contentH - getHeight() + 8);
		scroll = Math.max(0, Math.min(maxScroll, scroll));
		// every row glides to its place (a card being dragged opens a gap, folding a section pulls the rest up)
		Map<String, float[]> next = new HashMap<>();
		float follow = 1f - (float) Math.exp(-dt * 24f);
		for (Row row : rows) {
			float[] cur = shown.get(row.key);
			float[] v = cur == null ? new float[] {row.x, row.y} : cur;
			v[0] += (row.x - v[0]) * (column.sliding() ? 1f : follow);   // the sliding column carries its cards in
			v[1] += (row.y - v[1]) * follow;
			if (Math.abs(row.x - v[0]) < 0.3f) {
				v[0] = row.x;
			}
			if (Math.abs(row.y - v[1]) < 0.3f) {
				v[1] = row.y;
			}
			next.put(row.key, v);
		}
		shown.clear();
		shown.putAll(next);
		TextRenderer textRenderer = MinecraftClient.getInstance().textRenderer;
		context.enableScissor(getX(), top, getX() + getWidth(), top + getHeight());
		boolean inside = !dragging && mouseY >= top && mouseY < top + getHeight();
		int shownIndex = 0;
		Row dragRow = null;
		for (Row row : rows) {
			if (dragging && row.server != null && row.server.raw() == dragRaw && row.section.equals(dragSection)) {
				dragRow = row;
				continue;
			}
			float[] at = shown.get(row.key);
			int x = Math.round(at[0]);
			int w = row.w;
			int y = top + 4 + Math.round(at[1]) - (int) scroll;
			if (y + row.h < top || y > top + getHeight()) {
				continue;
			}
			float p = ListLook.enter(column.continued() ? 0L : openedAt, shownIndex++);
			if (p <= 0f) {
				continue;   // not in yet: the cards arrive one after another
			}
			ListLook.pushEnter(context, p, x, y, w, row.h);
			boolean hovered = inside && mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + row.h;
			if (row.lan != null) {
				drawLan(context, textRenderer, row.lan, x, y, w, hovered && p >= 1f);
			} else if (row.server == null && row.h == HEADER_H) {
				drawHeader(context, textRenderer, row, x, y, w, hovered);
			} else if (row.server == null) {
				MenuKit.text(context, textRenderer, MenuKit.ui(row.note), x + 10, y + 6, SceneColumn.available() ? 0xFFE2E4EA : MenuKit.TEXT_3);
			} else {
				ServerCompat.pingIfNeeded(screen, row.server, () -> {
				});
				drawCard(context, textRenderer, row, x, y, w, mouseX, mouseY, hovered && p >= 1f);
			}
			context.getMatrices().popMatrix();
		}
		if (dragRow != null) {
			drawDragged(context, textRenderer, dragRow, top, mouseX, mouseY);
		}
		context.disableScissor();
		if (maxScroll > 0) {
			int areaH = getHeight();
			barH = Math.max(20, areaH * areaH / (areaH + maxScroll));
			int barY = top + (int) ((areaH - barH) * (scroll / maxScroll));
			int bx = barX();
			boolean overBar = !dragging && mouseX >= bx - 5 && mouseX < bx + 9 && mouseY >= top && mouseY < top + areaH;
			float grow = barDrag ? 1f : overBar ? 0.7f : 0f;
			if (grow > 0f) {
				VeloDraw.fillRounded(context, bx - 1, top, 5, areaH, 2.5f, 0x14FFFFFF);   // the track, while it's in use
			}
			int thumbW = 3 + Math.round(grow * 2);
			VeloDraw.fillRounded(context, bx + 1 - thumbW / 2 + 1, barY, thumbW, barH, thumbW / 2f, barDrag ? 0xA0FFFFFF : overBar ? 0x78FFFFFF : 0x40FFFFFF);
		}
	}

	private int barX() {
		return gridX() + gridW() + 6;
	}

	/** The list with the card being dragged moved to the slot it hovers: an insertion, the others shift by one. */
	private List<ServerCompat.Server> preview(List<ServerCompat.Server> list) {
		List<ServerCompat.Server> out = new ArrayList<>(list);
		for (int i = 0; i < out.size(); i++) {
			if (out.get(i).raw() == dragRaw) {
				ServerCompat.Server s = out.remove(i);
				out.add(Math.max(0, Math.min(out.size(), dragTarget)), s);
				break;
			}
		}
		return out;
	}

	/** The lifted card under the pointer: bigger, with a shadow and the accent ring. */
	private void drawDragged(DrawContext context, TextRenderer textRenderer, Row row, int top, int mouseX, int mouseY) {
		float lift = 1f - (1f - dragLift) * (1f - dragLift);
		int w = row.w;
		int x = (int) Math.max(getX(), Math.min(getX() + getWidth() - w, mouseX - grabX));
		int y = (int) Math.max(top, Math.min(top + getHeight() - row.h, mouseY - grab));
		int r = ListLook.radius();
		for (int i = 1; i <= 4; i++) {
			VeloDraw.fillRounded(context, x - i, y + 2 + i, w + 2 * i, row.h + i, r + i, (Math.round(0x34 * lift / i) << 24));
		}
		context.getMatrices().pushMatrix();
		float s = 1f + 0.025f * lift;
		context.getMatrices().translate(x + w / 2f, y + row.h / 2f);
		context.getMatrices().scale(s, s);
		context.getMatrices().translate(-(x + w / 2f), -(y + row.h / 2f));
		VeloDraw.fillRounded(context, x, y, w, row.h, r, 0xFF0F0F14);   // solid under the glass, so the cards behind don't shine through
		drawCard(context, textRenderer, row, x, y, w, mouseX, mouseY, true);
		VeloDraw.strokeRounded(context, x - 1, y - 1, w + 2, row.h + 2, r + 1, 1.5f, (ListLook.accent() & 0x00FFFFFF) | (Math.round(0xFF * lift) << 24));
		context.getMatrices().popMatrix();
	}

	private void drawHeader(DrawContext context, TextRenderer textRenderer, Row row, int x, int y, int w, boolean hovered) {
		boolean folded = ServerPrefs.collapsed(row.section);
		String title = switch (row.section) {
			case DISCOVER -> "DISCOVER";
			case FAVOURITES -> "FAVOURITES";
			case LAN -> "LAN WORLDS";
			default -> "ALL SERVERS";
		};
		// over the live scene (bright sky) the muted menu greys vanish
		int color = SceneColumn.available() ? (hovered ? 0xFFFFFFFF : 0xFFF0F1F5) : hovered ? MenuKit.TEXT : MenuKit.TEXT_2;
		MenuKit.icon(context, folded ? "d_chev_r" : "d_chev_d", x + 1, y + 8, 8, color);
		Text label = MenuKit.uiBold(title);
		MenuKit.text(context, textRenderer, label, x + 14, y + 8, color);
		int lw = MenuKit.width(textRenderer, label);
		Text count = MenuKit.ui(row.note);
		MenuKit.text(context, textRenderer, count, x + 20 + lw, y + 8, SceneColumn.available() ? 0xFFD0D3DB : MenuKit.TEXT_3);
		context.fill(x + 28 + lw + MenuKit.width(textRenderer, count), y + 12, x + w, y + 13, 0x1AFFFFFF);
	}

	private void drawCard(DrawContext context, TextRenderer textRenderer, Row row, int x, int y, int w, int mouseX, int mouseY, boolean hovered) {
		ServerCompat.Server s = row.server;
		boolean isSelected = selected == s.raw();
		ListLook.card(context, x, y, w, row.h, hovered, isSelected);
		context.drawTexture(RenderPipelines.GUI_TEXTURED, icon(s), x + 8, y + 8, 0f, 0f, 32, 32, 32, 32, 32, 32);
		ListLook.playButton(context, x + 8, y + 8, MenuKit.hover("play:" + row.section + s.address(), hovered));
		int textX = x + 48;
		// star
		boolean fav = ServerPrefs.favourite(s.address());
		boolean starHover = hovered && onStar(mouseX, mouseY, x, y, w);
		MenuKit.icon(context, fav ? "star_on" : "star", x + w - 18, y + 8, 10, fav ? 0xFFFFD34D : starHover ? MenuKit.TEXT : 0x66FFFFFF);
		// name
		String name = row.title != null ? row.title : s.name().isBlank() ? s.address() : s.name();
		MenuKit.text(context, textRenderer, MenuKit.fit(textRenderer, MenuKit.uiBold(name), Math.max(20, x + w - 22 - textX)), textX, y + 10, MenuKit.TEXT);
		// ping bars + players, then the partner tag if there's room
		ServerCompat.State state = s.state();
		boolean incompatible = state == ServerCompat.State.INCOMPATIBLE;
		drawPing(context, textX + 1, y + 26, state, s.ping());
		// vanilla writes its failures into the MOTD in dark red: said up here instead, readably
		String said = s.motd().getString();
		boolean failed = state == ServerCompat.State.OFFLINE || said.equals(Text.translatable("multiplayer.status.cannot_connect").getString())
				|| said.equals(Text.translatable("multiplayer.status.cannot_resolve").getString());
		Text status = MenuKit.fit(textRenderer, MenuKit.ui(failed ? (said.equals(Text.translatable("multiplayer.status.cannot_resolve").getString()) ? "Unknown host" : "Can't connect") : incompatible ? s.version().getString() : s.players().getString()), Math.max(20, x + w - 8 - (textX + 16)));
		MenuKit.text(context, textRenderer, status, textX + 16, y + 26, failed || incompatible ? 0xFFFFA8AA : MenuKit.TEXT_2);
		boolean wide = wide(row);
		if (row.partner) {
			Text tag = MenuKit.uiBold("Partner");
			int tagW = MenuKit.width(textRenderer, tag) + 10;
			int tx = textX + 16 + MenuKit.width(textRenderer, status) + 7;
			if (tx + tagW <= x + w - (wide ? 64 : 8)) {
				VeloDraw.fillRounded(context, tx, y + 24, tagW, 12, 6, 0x24FFFFFF);
				MenuKit.text(context, textRenderer, tag, tx + 5, y + 26, MenuKit.TEXT);
			}
		}
		// MOTD, two lines, vanilla's colours
		boolean waiting = state == ServerCompat.State.PINGING || state == ServerCompat.State.WAITING;
		int motdW = w - 16 - (wide ? 60 : 0);
		Text shownMotd = waiting ? Text.literal("Pinging...") : s.motd();
		Motd full = motd(textRenderer, s.raw(), shownMotd, MOTD_W);
		int gui = Math.max(1, net.veloclient.velo.client.util.ClientCompat.guiScale());
		float scale = Math.max(Math.min(2, gui), Math.min(gui, (float) Math.floor(motdW * gui / (float) Math.max(1, widest(textRenderer, full))))) / gui;
		// only a card too narrow even for that wraps the lines again
		var lines = widest(textRenderer, full) * scale <= motdW + 1 ? full.lines : motd(textRenderer, s.raw(), shownMotd, (int) (motdW / scale)).lines;
		// no line sliced in half by the list's lower edge
		int room = Math.max(0, (getY() + getHeight() - (y + 47) + 1) / 10);
		context.getMatrices().pushMatrix();
		context.getMatrices().translate(x + 8, y + 47);
		context.getMatrices().scale(scale, scale);
		for (int i = 0; !failed && i < Math.min(Math.min(2, room), lines.size()); i++) {
			context.drawTextWithShadow(textRenderer, lines.get(i), 0, i * 10, waiting ? 0xFF555555 : 0xFF808080);
		}
		context.getMatrices().popMatrix();
		// a wide partner card has room for a real button
		if (wide) {
			boolean over = hovered && onJoin(mouseX, mouseY, x, y, w);
			boolean themed = SceneColumn.available();
			VeloDraw.fillRounded(context, x + w - 56, y + row.h - 25, 48, 17, 6, themed
					? (over ? 0xFF000000 : 0xD0000000) | net.veloclient.velo.client.gui.title.TitleKit.accent() & 0xFFFFFF
					: over ? 0xFFFFFFFF : 0xE6ECECEF);
			Text join = MenuKit.uiBold("Join");
			MenuKit.text(context, textRenderer, join, x + w - 32 - MenuKit.width(textRenderer, join) / 2, y + row.h - 20, themed ? net.veloclient.velo.client.gui.title.TitleKit.ink(net.veloclient.velo.client.gui.title.TitleKit.accent()) : 0xFF0F0F14);
		}
	}

	private static boolean wide(Row row) {
		return DISCOVER.equals(row.section) && row.w >= 300;
	}

	private static boolean onStar(double mx, double my, int x, int y, int w) {
		return mx >= x + w - 22 && mx <= x + w - 4 && my >= y + 4 && my <= y + 22;
	}

	private boolean onJoin(double mx, double my, int x, int y, int w) {
		return mx >= x + w - 56 && mx < x + w - 8 && my >= y + CARD_H - 25 && my < y + CARD_H - 8;
	}

	private static int widest(TextRenderer textRenderer, Motd motd) {
		int most = 0;
		for (var line : motd.lines) {
			//? if <26.1 {
			most = Math.max(most, textRenderer.getWidth(line));
			//?} else {
			/*most = Math.max(most, textRenderer.width(line));
			*///?}
		}
		return most;
	}

	private Motd motd(TextRenderer textRenderer, Object server, Text motd, int width) {
		Motd cached = motds.get(server);
		if (cached == null || cached.width != width || !cached.text.equals(motd)) {
			cached = Motd.of(textRenderer, motd, width);
			motds.put(server, cached);
		}
		return cached;
	}

	private void drawLan(DrawContext context, TextRenderer textRenderer, ServerCompat.Lan lan, int x, int y, int w, boolean hovered) {
		ListLook.card(context, x, y, w, CARD_H, hovered, selected == lan.entry());
		context.drawTexture(RenderPipelines.GUI_TEXTURED, UNKNOWN, x + 8, y + 8, 0f, 0f, 32, 32, 32, 32, 32, 32);
		ListLook.playButton(context, x + 8, y + 8, MenuKit.hover("lan:" + lan.address(), hovered));
		int textX = x + 48;
		MenuKit.text(context, textRenderer, MenuKit.uiBold("LAN World"), textX, y + 10, MenuKit.TEXT);
		MenuKit.text(context, textRenderer, MenuKit.fit(textRenderer, MenuKit.ui(lan.address()), w - 56), textX, y + 26, MenuKit.TEXT_3);
		context.drawTextWithShadow(textRenderer, MenuKit.fit(textRenderer, Text.literal(lan.motd()), w - 16), x + 8, y + 47, 0xFF808080);
	}

	/** The signal bars beside a line of text drawn at {@code y}. */
	static void drawPing(DrawContext context, int x, int y, ServerCompat.State state, long ping) {
		// four 2 px bars (3 px pitch); offline / incompatible = every bar a dim red, no strike line
		int bars;
		int color;
		int empty = 0x33FFFFFF;
		if (state == ServerCompat.State.OFFLINE || state == ServerCompat.State.INCOMPATIBLE) {
			bars = 0;
			color = 0;
			empty = 0x99E5484D;
		} else if (state != ServerCompat.State.ONLINE) {
			bars = (int) (System.currentTimeMillis() / 180 % 5);
			color = 0xFF8E8384;
		} else {
			bars = ping < 0 ? 0 : ping < 150 ? 4 : ping < 300 ? 3 : ping < 600 ? 2 : 1;
			color = bars >= 3 ? 0xFF4ADE80 : bars == 2 ? 0xFFFACC15 : 0xFFF97316;
		}
		// in screen pixels: the tallest bar is exactly as tall as the digits beside it and stands on the same line
		int scale = Math.max(1, net.veloclient.velo.client.util.ClientCompat.guiScale());
		int digits = Math.round(6.4f * scale);
		context.getMatrices().pushMatrix();
		context.getMatrices().translate(x - 1, y);
		context.getMatrices().scale(1f / scale, 1f / scale);
		for (int i = 0; i < 4; i++) {
			int h = Math.round(digits * (i + 2) / 5f);
			context.fill(i * 3 * scale, digits - h, (i * 3 + 2) * scale, digits, i < bars ? color : empty);
		}
		context.getMatrices().popMatrix();
	}

	/** The server's own icon (uploaded when it changes), or vanilla's unknown-server picture. */
	static Identifier icon(ServerCompat.Server s) {
		byte[] bytes = s.favicon();
		Icon icon = ICONS.get(s.raw());
		if (bytes == null) {
			return icon != null ? icon.id : UNKNOWN;
		}
		if (icon != null && Arrays.equals(icon.bytes, bytes)) {
			return icon.id;
		}
		try {
			NativeImage image = NativeImage.read(bytes);
			Identifier id = icon != null ? icon.id : Identifier.of("velo-client", "server_icon/" + Integer.toHexString(System.identityHashCode(s.raw()))
					+ "_" + Integer.toHexString(s.address().hashCode()));
			MinecraftClient.getInstance().getTextureManager().registerTexture(id,
					new net.veloclient.velo.client.cosmetics.AnimatedCapeAsset.SmoothTexture(() -> "server icon " + s.address(), image));
			ICONS.put(s.raw(), new Icon(bytes, id));
			return id;
		} catch (Exception e) {
			ICONS.put(s.raw(), new Icon(bytes, UNKNOWN));
			return UNKNOWN;
		}
	}

	// ---- input ----

	@Override
	public void onClick(net.minecraft.client.gui.Click click, boolean doubled) {
		double mx = click.x();
		double my = click.y();
		pressRow = null;
		if (maxScroll > 0 && mx >= barX() - 5 && mx < barX() + 9 && my >= getY() && my < getY() + getHeight()) {
			int barY = getY() + (int) ((getHeight() - barH) * (scroll / maxScroll));
			barGrab = my >= barY && my <= barY + barH ? my - barY : barH / 2.0;   // on the thumb: grab it; on the track: jump there
			barDrag = true;
			dragBar(my);
			return;
		}
		for (Row row : rows) {
			float[] at = shown.get(row.key);
			int x = at == null ? row.x : Math.round(at[0]);
			int w = row.w;
			int y = getY() + 4 + Math.round(at == null ? row.y : at[1]) - (int) scroll;
			if (mx < x || mx >= x + w || my < y || my >= y + row.h || my < getY() || my >= getY() + getHeight()) {
				continue;
			}
			if (row.lan != null) {
				boolean icon = mx >= x + 8 && mx < x + 40 && my >= y + 8 && my < y + 40;
				long now = System.currentTimeMillis();
				boolean twice = lastClickOn == row.lan.entry() && now - lastClickAt < 350;
				lastClickOn = row.lan.entry();
				lastClickAt = now;
				selected = row.lan.entry();
				ServerCompat.selectLan(screen, row.lan);
				if (icon || twice) {
					ServerCompat.joinLan(screen, row.lan);
				}
				return;
			}
			if (row.server == null) {
				if (row.h == HEADER_H) {
					ServerPrefs.toggleCollapsed(row.section);
					dirty = true;
					net.veloclient.velo.client.sound.VeloUiSounds.click(1.0f);
				}
				return;
			}
			ServerCompat.Server s = row.server;
			if (onStar(mx, my, x, y, w)) {
				ServerPrefs.toggleFavourite(s.address());
				dirty = true;
				net.veloclient.velo.client.sound.VeloUiSounds.click(1.0f);
				return;
			}
			boolean onIcon = mx >= x + 8 && mx < x + 40 && my >= y + 8 && my < y + 40 || wide(row) && onJoin(mx, my, x, y, w);
			long now = System.currentTimeMillis();
			boolean twice = lastClickOn == s.raw() && now - lastClickAt < 350;
			lastClickOn = s.raw();
			lastClickAt = now;
			select(s, row.partner);
			if (onIcon || twice) {
				ServerCompat.join(screen, s);
				return;
			}
			if (FAVOURITES.equals(row.section) || ALL.equals(row.section) && ServerCompat.servers(screen).stream().anyMatch(o -> o.raw() == s.raw())) {
				pressRow = row;   // may turn into a drag once the pointer moves
				pressX = mx;
				pressY = my;
			}
			return;
		}
	}

	private void select(ServerCompat.Server s, boolean partner) {
		selected = s.raw();
		boolean inList = ServerCompat.servers(screen).stream().anyMatch(x -> x.raw() == s.raw());
		ServerCompat.select(screen, inList ? s : null);
	}

	@Override
	//? if <1.21.5 {
	/*protected void onDrag(double mouseX, double mouseY, double offsetX, double offsetY) {
		dragged(mouseX, mouseY);
	}
	*///?} else {
	protected void onDrag(net.minecraft.client.gui.Click click, double offsetX, double offsetY) {
		dragged(click.x(), click.y());
	}
	//?}

	@Override
	//? if <1.21.5 {
	/*public void onRelease(double mouseX, double mouseY) {
		finishDrag();
		barDrag = false;
	}
	*///?} else {
	public void onRelease(net.minecraft.client.gui.Click click) {
		finishDrag();
		barDrag = false;
	}
	//?}

	private void dragged(double mx, double my) {
		lastMouseX = mx;
		lastMouseY = my;
		if (barDrag) {
			dragBar(my);
			return;
		}
		if (!dragging && pressRow != null && Math.abs(mx - pressX) + Math.abs(my - pressY) > 4) {
			startDrag();
		}
	}

	private void dragBar(double my) {
		double span = getHeight() - barH;
		if (span > 0) {
			scroll = Math.max(0, Math.min(maxScroll, (my - getY() - barGrab) / span * maxScroll));
		}
	}

	private void startDrag() {
		Row row = pressRow;
		float[] at = shown.get(row.key);
		grab = Math.max(0, Math.min(CARD_H, pressY - (getY() + 4 + Math.round(at == null ? row.y : at[1]) - (int) scroll)));
		grabX = Math.max(0, Math.min(row.w, pressX - (at == null ? row.x : at[0])));
		dragW = row.w;
		int index = 0;
		for (Row other : rows) {
			if (other == row) {
				break;
			}
			if (other.server != null && other.section.equals(row.section)) {
				index++;
			}
		}
		dragRaw = row.server.raw();
		dragSection = row.section;
		dragTarget = index;
		dragLift = 0f;
		layoutReady = false;
		dragging = true;
		net.veloclient.velo.client.sound.VeloUiSounds.click(1.0f);
	}

	/** The card is let go: servers.dat takes the new order (an insertion, not a swap) and the card glides into its slot. */
	private void finishDrag() {
		if (!dragging) {
			pressRow = null;
			return;
		}
		String section = dragSection;
		Object raw = dragRaw;
		int top = getY();
		double mouseY = lastMouseY;
		try {
			if (ALL.equals(section)) {
				ServerCompat.reorder(screen, preview(ServerCompat.servers(screen)));
			} else {
				// the Favourites keep their own order (velo-servers.json): All servers stays as servers.dat has it
				ServerPrefs.orderFavourites(preview(shownFavourites).stream().map(ServerCompat.Server::address).toList());
			}
			reselect();
		} catch (RuntimeException e) {
			net.veloclient.velo.VeloClient.LOGGER.warn("Couldn't save the new server order", e);
		}
		double y = Math.max(top, Math.min(top + getHeight() - CARD_H, mouseY - grab));
		double x = Math.max(getX(), Math.min(getX() + getWidth() - dragW, lastMouseX - grabX));
		shown.put("c:" + section + ":" + System.identityHashCode(raw), new float[] {(float) x, (float) (y - top - 4 + (int) scroll)});
		dirty = true;
		dragging = false;
		dragRaw = null;
		dragSection = null;
		pressRow = null;
		net.veloclient.velo.client.sound.VeloUiSounds.click(1.0f);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		if (!isMouseOver(mouseX, mouseY)) {
			return false;
		}
		scroll -= verticalAmount * 36;
		return true;
	}

	@Override
	protected void appendClickableNarrations(NarrationMessageBuilder builder) {
		builder.put(NarrationPart.TITLE, getMessage());
	}
}
