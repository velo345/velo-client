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
 * partner servers, LuckySMP first), Favourites (starred) and All servers - as glass cards with the server's own icon and
 * MOTD in its own colours, players and ping. Click selects (vanilla's Join / Edit / Delete act on it), double click or
 * the play button joins, the star pins it to Favourites. Servers, pings and joining are vanilla's (see
 * {@link ServerCompat}).
 */
public final class VeloServerList extends ClickableWidget {

	private static final String DISCOVER = "discover";
	private static final String FAVOURITES = "favourites";
	private static final String ALL = "all";
	private static final String LAN = "lan";
	private static final int CARD_H = 42;
	private static final int HEADER_H = 22;
	private static final int GAP = 5;
	private static final Identifier UNKNOWN = Identifier.of("minecraft", "textures/misc/unknown_server.png");

	/** Partner servers that aren't in servers.dat, kept while the game runs (pinged again each time the list opens). */
	private static final Map<String, ServerCompat.Server> DETACHED = new LinkedHashMap<>();
	private static final Map<Object, Icon> ICONS = new HashMap<>();

	private record Icon(byte[] bytes, Identifier id) {
	}

	private record Row(String section, ServerCompat.Server server, boolean partner, String note, int y, int h, String title, ServerCompat.Lan lan) {
	}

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

	// -- drag to reorder (Favourites / All servers), the scrollbar, and the glide of every row --
	/** Where each row is drawn (content y), gliding to where it belongs - so cards make room and settle smoothly. */
	private final Map<String, Float> shownY = new HashMap<>();
	private long lastFrame = System.nanoTime();
	private Row pressRow;
	private double pressY;
	private boolean dragging;
	private Object dragRaw;
	private String dragSection;
	private double grab;
	private int dragTarget;
	private float dragLift;
	private int cardsTop;
	private int cardsCount;
	private boolean layoutReady;
	private int maxScroll;
	private int barH;
	private boolean barDrag;
	/** Favourites as last laid out (servers.dat ones and starred partners), in the player's own order. */
	private List<ServerCompat.Server> shownFavourites = List.of();
	private double lastMouseY;
	private double barGrab;

	/** After a dialog (edit, delete...): vanilla rebuilt its entries, so give it our selection again. */
	void reselect() {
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

	private int cardX() {
		return getX() + (getWidth() - cardW()) / 2;
	}

	private int cardW() {
		return Math.min(getWidth() - 24, 460);
	}

	// ---- building the rows ----

	private void build() {
		rows.clear();
		List<ServerCompat.Server> all = ServerCompat.servers(screen);
		Map<String, ServerCompat.Server> byAddress = new HashMap<>();
		for (ServerCompat.Server s : all) {
			byAddress.putIfAbsent(s.address().toLowerCase(Locale.ROOT), s);
		}
		int y = 0;
		// Discover: the partners (in the player's list or not)
		List<ServerCompat.Server> discover = new ArrayList<>();
		titles.clear();
		for (Partner p : partners()) {
			ServerCompat.Server s = byAddress.get(p.address.toLowerCase(Locale.ROOT));
			if (s == null) {
				s = DETACHED.computeIfAbsent(p.address.toLowerCase(Locale.ROOT), a -> ServerCompat.detached(p.name, p.address));
			}
			discover.add(s);
			titles.put(s.raw(), p.name);   // the partner's own name, not whatever the player typed into the list
		}
		y = section(DISCOVER, discover, true, y, null);
		// starred partners that aren't in servers.dat count too (they only live in Discover)
		List<ServerCompat.Server> favourites = new ArrayList<>(all.stream().filter(s -> ServerPrefs.favourite(s.address())).toList());
		for (ServerCompat.Server s : discover) {
			if (ServerPrefs.favourite(s.address()) && favourites.stream().noneMatch(f -> f.raw() == s.raw())) {
				favourites.add(s);
			}
		}
		favourites.sort(java.util.Comparator.comparingInt(s -> ServerPrefs.favouriteIndex(s.address())));
		shownFavourites = List.copyOf(favourites);
		y = section(FAVOURITES, favourites, false, y, "Star a server to pin it here");
		y = lanSection(ServerCompat.lan(screen), y);
		y = section(ALL, all, false, y, "No servers yet - add one below");
		contentH = y;
	}

	private int section(String id, List<ServerCompat.Server> list, boolean partner, int y, String empty) {
		rows.add(new Row(id, null, false, String.valueOf(list.size()), y, HEADER_H, null, null));
		y += HEADER_H;
		if (ServerPrefs.collapsed(id)) {
			return y + GAP;
		}
		if (list.isEmpty() && empty != null) {
			rows.add(new Row(id, null, false, empty, y, 20, null, null));
			y += 20 + GAP;
		}
		if (dragging && id.equals(dragSection)) {
			list = preview(list);
			cardsTop = y;
			cardsCount = list.size();
			layoutReady = true;
		}
		for (ServerCompat.Server s : list) {
			boolean isPartner = partner || titles.containsKey(s.raw());
			rows.add(new Row(id, s, isPartner, null, y, CARD_H, titles.get(s.raw()), null));
			y += CARD_H + GAP;
		}
		return y + 4;
	}

	/** Friends' worlds on the same network - only there when there are some. */
	private int lanSection(List<ServerCompat.Lan> list, int y) {
		if (list.isEmpty()) {
			return y;
		}
		rows.add(new Row(LAN, null, false, String.valueOf(list.size()), y, HEADER_H, null, null));
		y += HEADER_H;
		if (ServerPrefs.collapsed(LAN)) {
			return y + GAP;
		}
		for (ServerCompat.Lan lan : list) {
			rows.add(new Row(LAN, null, false, null, y, CARD_H, null, lan));
			y += CARD_H + GAP;
		}
		return y + 4;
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
			setHeight(vanilla.getHeight());
			setWidth(screen.width);
		}
		ListLook.background(context, screen.width, screen.height, openedAt);
		long nowNs = System.nanoTime();
		float dt = Math.min(0.05f, (nowNs - lastFrame) / 1_000_000_000f);
		lastFrame = nowNs;
		boolean mouseDown = net.veloclient.velo.client.util.Keys.isMouseDown(net.veloclient.velo.client.util.Keys.MOUSE_LEFT);
		if (dragging && !mouseDown) {
			finishDrag();   // the release went to another widget (the buttons below, the title)
		}
		if (barDrag && !mouseDown) {
			barDrag = false;
		}
		int top = getY();
		lastMouseY = mouseY;
		if (dragging) {
			dragLift = Math.min(1f, dragLift + dt * 7f);
			// held near the top / bottom edge (or beyond it): the list scrolls so the rest comes into reach
			double zone = 40;
			double fromTop = mouseY - top;
			double fromBottom = top + getHeight() - mouseY;
			double speed = 0;
			if (fromTop < zone) {
				speed = -Math.min(1.6, (zone - fromTop) / zone);
			} else if (fromBottom < zone) {
				speed = Math.min(1.6, (zone - fromBottom) / zone);
			}
			scroll += speed * 520 * dt;
			if (layoutReady) {
				double centre = mouseY - grab - top - 4 + (int) scroll + CARD_H / 2.0;
				dragTarget = Math.max(0, Math.min(Math.max(0, cardsCount - 1), (int) Math.floor((centre - cardsTop) / (CARD_H + GAP))));
			}
		}
		build();
		maxScroll = Math.max(0, contentH - getHeight() + 8);
		scroll = Math.max(0, Math.min(maxScroll, scroll));
		// every row glides to its place (a card being dragged opens a gap, folding a section pulls the rest up)
		Map<String, Float> next = new HashMap<>();
		float follow = 1f - (float) Math.exp(-dt * 16f);
		for (Row row : rows) {
			String key = key(row);
			Float cur = shownY.get(key);
			float v = cur == null ? row.y : cur + (row.y - cur) * follow;
			next.put(key, Math.abs(row.y - v) < 0.3f ? row.y : v);
		}
		shownY.clear();
		shownY.putAll(next);
		TextRenderer textRenderer = MinecraftClient.getInstance().textRenderer;
		int x = cardX();
		int w = cardW();
		context.enableScissor(getX(), top, getX() + getWidth(), top + getHeight());
		boolean inside = !dragging && mouseY >= top && mouseY < top + getHeight();
		int shownIndex = 0;
		Row dragRow = null;
		for (Row row : rows) {
			if (dragging && row.server != null && row.server.raw() == dragRaw && row.section.equals(dragSection)) {
				dragRow = row;
				continue;
			}
			int y = top + 4 + Math.round(shownY.get(key(row))) - (int) scroll;
			if (y + row.h < top || y > top + getHeight()) {
				continue;
			}
			float p = ListLook.enter(openedAt, shownIndex++);
			ListLook.pushEnter(context, p, x, y, w, row.h);
			boolean hovered = inside && mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + row.h;
			if (row.lan != null) {
				drawLan(context, textRenderer, row.lan, x, y, w, hovered && p >= 1f);
			} else if (row.server == null && row.h == HEADER_H) {
				drawHeader(context, textRenderer, row, x, y, w, hovered);
			} else if (row.server == null) {
				MenuKit.text(context, textRenderer, MenuKit.ui(row.note), x + 10, y + 6, MenuKit.TEXT_3);
			} else {
				ServerCompat.pingIfNeeded(screen, row.server, () -> {
				});
				drawCard(context, textRenderer, row, x, y, w, mouseX, mouseY, hovered && p >= 1f);
			}
			context.getMatrices().popMatrix();
		}
		if (dragRow != null) {
			drawDragged(context, textRenderer, dragRow, x, w, top, mouseX, mouseY);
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
		return cardX() + cardW() + 6;
	}

	private static String key(Row r) {
		if (r.server != null) {
			return "c:" + r.section + ":" + System.identityHashCode(r.server.raw());
		}
		if (r.lan != null) {
			return "l:" + System.identityHashCode(r.lan.entry());
		}
		return (r.h == HEADER_H ? "h:" : "e:") + r.section;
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
	private void drawDragged(DrawContext context, TextRenderer textRenderer, Row row, int x, int w, int top, int mouseX, int mouseY) {
		float lift = 1f - (1f - dragLift) * (1f - dragLift);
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
		int color = hovered ? MenuKit.TEXT : MenuKit.TEXT_2;
		MenuKit.icon(context, folded ? "d_chev_r" : "d_chev_d", x + 1, y + 8, 8, color);
		Text label = MenuKit.uiBold(title);
		MenuKit.text(context, textRenderer, label, x + 14, y + 8, color);
		int lw = MenuKit.width(textRenderer, label);
		Text count = MenuKit.ui(row.note);
		MenuKit.text(context, textRenderer, count, x + 20 + lw, y + 8, MenuKit.TEXT_3);
		context.fill(x + 28 + lw + MenuKit.width(textRenderer, count), y + 12, x + w, y + 13, 0x1AFFFFFF);
	}

	private void drawCard(DrawContext context, TextRenderer textRenderer, Row row, int x, int y, int w, int mouseX, int mouseY, boolean hovered) {
		ServerCompat.Server s = row.server;
		boolean isSelected = selected == s.raw();
		ListLook.card(context, x, y, w, row.h, hovered, isSelected);
		if (!isSelected && row.partner) {
			context.fill(x + 1, y + 8, x + 3, y + row.h - 8, (ListLook.accent() & 0x00FFFFFF) | 0xCC000000);
		}
		// icon
		context.drawTexture(RenderPipelines.GUI_TEXTURED, icon(s), x + 5, y + 5, 0f, 0f, 32, 32, 32, 32, 32, 32);
		ListLook.playButton(context, x + 5, y + 5, MenuKit.hover("play:" + s.address(), hovered));
		int textX = x + 44;
		int right = x + w - 8;
		// star
		boolean fav = ServerPrefs.favourite(s.address());
		boolean starHover = hovered && mouseX >= right - 10 && mouseX <= right + 2 && mouseY >= y + 3 && mouseY <= y + 15;
		MenuKit.icon(context, fav ? "star_on" : "star", right - 9, y + 4, 10, fav ? 0xFFFFD34D : starHover ? MenuKit.TEXT : 0x66FFFFFF);
		// status: players + ping bars
		int statusRight = right - 14;
		ServerCompat.State state = s.state();
		boolean incompatible = state == ServerCompat.State.INCOMPATIBLE;
		Text status = MenuKit.ui(incompatible ? s.version().getString() : s.players().getString());
		int sw = MenuKit.width(textRenderer, status);
		drawPing(context, statusRight - 10, y + 6, state, s.ping());
		MenuKit.text(context, textRenderer, status, statusRight - 14 - sw, y + 6, incompatible ? 0xFFFF6B6E : MenuKit.TEXT_2);
		// name (+ partner tag)
		int nameMax = statusRight - 20 - sw - textX;
		String name = row.title != null ? row.title : s.name().isBlank() ? s.address() : s.name();
		Text partnerTag = MenuKit.uiBold("Partner");
		int tagW = MenuKit.width(textRenderer, partnerTag) + 10;
		Text nameText = MenuKit.fit(textRenderer, MenuKit.uiBold(name), Math.max(20, nameMax - (row.partner ? tagW + 6 : 0)));
		MenuKit.text(context, textRenderer, nameText, textX, y + 6, MenuKit.TEXT);
		if (row.partner) {
			int tx = textX + MenuKit.width(textRenderer, nameText) + 6;
			VeloDraw.fillRounded(context, tx, y + 4, tagW, 12, 6, (ListLook.accent() & 0x00FFFFFF) | 0x47000000);
			MenuKit.text(context, textRenderer, partnerTag, tx + 5, y + 6, MenuKit.TEXT);
		}
		// MOTD, two lines, vanilla's colours
		boolean waiting = state == ServerCompat.State.PINGING || state == ServerCompat.State.WAITING;
		Text motd = waiting ? Text.literal("Pinging...") : s.motd();
		var lines = textRenderer.wrapLines(motd, w - 52);
		for (int i = 0; i < Math.min(2, lines.size()); i++) {
			context.drawTextWithShadow(textRenderer, lines.get(i), textX, y + 18 + i * 10, waiting ? 0xFF555555 : 0xFF808080);
		}
	}

	private void drawLan(DrawContext context, TextRenderer textRenderer, ServerCompat.Lan lan, int x, int y, int w, boolean hovered) {
		ListLook.card(context, x, y, w, CARD_H, hovered, selected == lan.entry());
		context.drawTexture(RenderPipelines.GUI_TEXTURED, UNKNOWN, x + 5, y + 5, 0f, 0f, 32, 32, 32, 32, 32, 32);
		ListLook.playButton(context, x + 5, y + 5, MenuKit.hover("lan:" + lan.address(), hovered));
		int textX = x + 44;
		MenuKit.text(context, textRenderer, MenuKit.uiBold("LAN World"), textX, y + 6, MenuKit.TEXT);
		context.drawTextWithShadow(textRenderer, MenuKit.fit(textRenderer, Text.literal(lan.motd()), w - 54), textX, y + 18, 0xFF808080);
		MenuKit.text(context, textRenderer, MenuKit.ui(lan.address()), textX, y + 29, MenuKit.TEXT_3);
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
		int x = cardX();
		int w = cardW();
		pressRow = null;
		if (maxScroll > 0 && mx >= barX() - 5 && mx < barX() + 9 && my >= getY() && my < getY() + getHeight()) {
			int barY = getY() + (int) ((getHeight() - barH) * (scroll / maxScroll));
			barGrab = my >= barY && my <= barY + barH ? my - barY : barH / 2.0;   // on the thumb: grab it; on the track: jump there
			barDrag = true;
			dragBar(my);
			return;
		}
		for (Row row : rows) {
			Float shown = shownY.get(key(row));
			int y = getY() + 4 + Math.round(shown == null ? row.y : shown) - (int) scroll;
			if (mx < x || mx >= x + w || my < y || my >= y + row.h || my < getY() || my >= getY() + getHeight()) {
				continue;
			}
			if (row.lan != null) {
				boolean icon = mx >= x + 5 && mx < x + 37 && my >= y + 5 && my < y + 37;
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
					net.veloclient.velo.client.sound.VeloUiSounds.click(1.0f);
				}
				return;
			}
			ServerCompat.Server s = row.server;
			int right = x + w - 8;
			if (mx >= right - 10 && mx <= right + 2 && my >= y + 3 && my <= y + 15) {
				ServerPrefs.toggleFavourite(s.address());
				net.veloclient.velo.client.sound.VeloUiSounds.click(1.0f);
				return;
			}
			boolean onIcon = mx >= x + 5 && mx < x + 37 && my >= y + 5 && my < y + 37;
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
		dragged(mouseY);
	}
	*///?} else {
	protected void onDrag(net.minecraft.client.gui.Click click, double offsetX, double offsetY) {
		dragged(click.y());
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

	private void dragged(double my) {
		lastMouseY = my;
		if (barDrag) {
			dragBar(my);
			return;
		}
		if (!dragging && pressRow != null && Math.abs(my - pressY) > 4) {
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
		Float shown = shownY.get(key(row));
		grab = Math.max(0, Math.min(CARD_H, pressY - (getY() + 4 + Math.round(shown == null ? row.y : shown) - (int) scroll)));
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
		shownY.put("c:" + section + ":" + System.identityHashCode(raw), (float) (y - top - 4 + (int) scroll));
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
		scroll -= verticalAmount * 24;
		return true;
	}

	@Override
	protected void appendClickableNarrations(NarrationMessageBuilder builder) {
		builder.put(NarrationPart.TITLE, getMessage());
	}
}
