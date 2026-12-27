package net.veloclient.velo.client.gui.servers;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.narration.NarrationMessageBuilder;
import net.minecraft.client.gui.screen.narration.NarrationPart;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import net.veloclient.velo.client.gui.title.MenuKit;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Direct Connect, Velo style (2026-12-05): one centered card - the address on top, below it the server as the server
 * list shows it (icon, MOTD in its own colours, version, players, ping), filled in live while the address is typed,
 * then Join / Cancel. Vanilla's screen, field and buttons stay (Enter still joins, other mods' hooks still work); this
 * widget draws the card under them and lays them out, and {@code DirectConnectLabelMixin} drops vanilla's own title and
 * "Server Address" lines while it's there.
 *
 * <p>Pings are vanilla's status handshake (never a bare connect: anti-bot proxies block those), started only once the
 * address stopped changing for {@link #DEBOUNCE_MS}; a newer address closes the older ping's connection, and a result
 * is kept for a little while so retyping the same address doesn't ping again.
 *
 * <p>Add / Edit Server gets the same card: Server Name, Server Address, the live preview, the server resource pack
 * choice, then Done / Cancel.
 */
public final class DirectPreview extends ClickableWidget {

	private static final long DEBOUNCE_MS = 400;
	private static final long TIMEOUT_MS = 7000;
	private static final long KEEP_MS = 20_000;
	private static final int CARD_W = 320;
	private static final int ENTRY_H = 56;

	/** The screens showing a preview (the label mixin asks). */
	private static final Set<Screen> ACTIVE = Collections.newSetFromMap(new WeakHashMap<>());
	private static final Set<Screen> HOOKED = Collections.newSetFromMap(new WeakHashMap<>());

	/** One pinger for the preview, whichever screen shows it: ticked while drawn, closed with the screen. */
	private static Object pinger;
	private static long lastTick;
	/** Recent results by address (lower case), oldest first. */
	private static final Map<String, Result> RESULTS = new LinkedHashMap<>();

	private static final class Result {
		final ServerCompat.Server server;
		final long startedAt = System.currentTimeMillis();
		boolean timedOut;

		Result(ServerCompat.Server server) {
			this.server = server;
		}
	}

	private final Screen screen;
	private final TextFieldWidget field;
	/** Add / Edit Server only: the name field (Direct Connect has none). */
	private final TextFieldWidget nameField;
	/** The fields and buttons standing on the card, lifted a shade off it over the title's place. */
	private final java.util.List<ClickableWidget> standing = new java.util.ArrayList<>();
	private int panelX;
	private int panelY;
	private int panelW;
	private int panelH;
	private int entryY;
	private int nameLabelY;
	private int addressLabelY;
	private String typed;
	private long changedAt;
	private Result shown;
	private final long openedAt = System.nanoTime();

	private DirectPreview(Screen screen, TextFieldWidget nameField, TextFieldWidget field) {
		super(0, 0, screen.width, screen.height, screen.getTitle());
		this.screen = screen;
		this.field = field;
		this.nameField = nameField;
		this.active = false;   // never takes clicks or focus: the field and buttons on top do
		this.typed = key(field.getText());
		this.changedAt = System.currentTimeMillis() - DEBOUNCE_MS + 120;   // the remembered address pings right away
	}

	/**
	 * Lays the direct-connect screen (one field: the address; Join, Cancel) or the add / edit server screen (name and
	 * address fields; the resource pack choice, Done, Cancel) out as one card with the live preview (after
	 * {@link VeloSkin#skin(Screen)}).
	 */
	static void install(Screen screen, java.util.List<ClickableWidget> widgets, boolean manage) {
		java.util.List<TextFieldWidget> fields = new java.util.ArrayList<>();
		java.util.List<ClickableWidget> buttons = new java.util.ArrayList<>();
		for (var child : screen.children()) {
			if (child instanceof TextFieldWidget f) {
				fields.add(f);
			} else if (VeloSkin.isButton(child)) {
				buttons.add((ClickableWidget) child);
			}
		}
		if (fields.size() < (manage ? 2 : 1) || buttons.size() < (manage ? 3 : 2)) {
			return;
		}
		widgets.removeIf(w -> w instanceof DirectPreview);
		DirectPreview preview = manage ? new DirectPreview(screen, fields.get(0), fields.get(1)) : new DirectPreview(screen, null, fields.get(0));
		ClickableWidget primary = buttons.get(manage ? 1 : 0);
		// rows above Done / Cancel: the resource pack choice, then whatever other mods added after vanilla's buttons
		// (Essential's "Show to Friends") - left alone they sit where vanilla put them, on top of the card's fields
		java.util.List<ClickableWidget> rows = new java.util.ArrayList<>();
		if (manage) {
			rows.add(buttons.get(0));
		}
		java.util.List<ClickableWidget> icons = new java.util.ArrayList<>();
		for (ClickableWidget added : buttons.subList(manage ? 3 : 2, buttons.size())) {
			(added.getWidth() > 40 ? rows : icons).add(added);
		}
		preview.layout(rows, primary, buttons.get(manage ? 2 : 1));
		for (int i = 0; i < icons.size(); i++) {
			icons.get(i).setX(Math.min(screen.width - icons.get(i).getWidth() - 2, preview.panelX + preview.panelW + 4));
			icons.get(i).setY(preview.panelY + i * 24);
		}
		widgets.add(0, preview);   // first in the draw order: the card goes under the fields and buttons
		VeloSkin.primary(primary);
		ACTIVE.add(screen);
		if (HOOKED.add(screen)) {
			net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.remove(screen).register(removed -> {
				ACTIVE.remove(removed);
				if (pinger != null) {
					ServerCompat.cancelPinger(pinger);   // joining or leaving: no ping keeps running
				}
			});
		}
	}

	/** True while vanilla's own title and label must not be drawn on {@code screen} (the card shows them). */
	public static boolean hidesLabels(Object screen) {
		return screen instanceof Screen s && ACTIVE.contains(s);
	}

	private void layout(java.util.List<ClickableWidget> rows, ClickableWidget join, ClickableWidget cancel) {
		panelW = Math.min(CARD_W, screen.width - 24);
		int pad = 12;
		// title 10, gap 8, [label 8, gap 5, name field 20, gap 8,] label 8, gap 5, field 20, gap 10, entry, gap 10,
		// [rows of 20, gap 8 each,] buttons 20 - one gap less where the screen is short
		int titleBlock = net.veloclient.velo.client.gui.window.MenuScene.available() ? 24 : 10;   // over the title's place the heading is the title's big one
		int nameBlock = nameField != null ? 8 + 5 + 20 + 8 : 0;
		int extraBlock = rows.size() * (20 + 8);
		panelH = pad + titleBlock + 8 + nameBlock + 8 + 5 + 20 + 10 + ENTRY_H + (rows.isEmpty() ? 12 : 10) + extraBlock + 20 + pad;
		// on the title's place the card stands left like the lists, you on the right
		panelX = beside() ? net.veloclient.velo.client.gui.title.TitleKit.margin() : (screen.width - panelW) / 2;
		panelY = Math.max(4, (screen.height - panelH) / 2);
		int inner = panelX + pad;
		int innerW = panelW - pad * 2;
		int y = panelY + pad + titleBlock + 8;
		if (nameField != null) {
			nameLabelY = y;
			VeloSkin.place(nameField, inner, y + 8 + 5, innerW);
			y += nameBlock;
		}
		addressLabelY = y;
		int fieldY = y + 8 + 5;
		VeloSkin.place(field, inner, fieldY, innerW);
		entryY = fieldY + 20 + 10;
		int buttonY = entryY + ENTRY_H + (rows.isEmpty() ? 12 : 10);
		for (ClickableWidget row : rows) {
			row.setX(inner);
			row.setY(buttonY);
			row.setWidth(innerW);
			buttonY += 20 + 8;
		}
		standing.clear();
		standing.addAll(rows);
		standing.add(join);
		standing.add(cancel);
		int half = (innerW - 6) / 2;
		join.setX(inner);
		join.setY(buttonY);
		join.setWidth(half);
		cancel.setX(inner + innerW - half);
		cancel.setY(buttonY);
		cancel.setWidth(half);
	}

	private boolean beside() {
		return net.veloclient.velo.client.gui.window.MenuScene.available()
				&& net.veloclient.velo.client.gui.widget.EntityPreviewWidget.STANDING && screen.width >= 460;
	}

	private static String key(String address) {
		return address == null ? "" : address.trim().toLowerCase(Locale.ROOT);
	}

	// ---- pinging ----

	private void update() {
		long now = System.currentTimeMillis();
		if (pinger == null) {
			pinger = ServerCompat.newPinger();
		}
		if (now - lastTick >= 50) {
			lastTick = now;
			ServerCompat.tickPinger(pinger);
		}
		String address = key(field.getText());
		if (!address.equals(typed)) {
			typed = address;
			changedAt = now;
			if (shown != null && isPinging(shown)) {
				ServerCompat.cancelPinger(pinger);   // stale: its connection closes now
				RESULTS.remove(key(shown.server.address()));
			}
			shown = null;
		}
		if (shown == null && !address.isEmpty() && ServerCompat.validAddress(address) && now - changedAt >= DEBOUNCE_MS) {
			Result known = RESULTS.get(address);
			if (known != null && now - known.startedAt < KEEP_MS && !isPinging(known)) {
				shown = known;
			} else {
				Result fresh = new Result(ServerCompat.detached("", address));
				RESULTS.remove(address);
				RESULTS.put(address, fresh);
				while (RESULTS.size() > 16) {
					RESULTS.remove(RESULTS.keySet().iterator().next());
				}
				shown = fresh;
				ServerCompat.ping(pinger, fresh.server, () -> {
				});
			}
		}
		if (shown != null && isPinging(shown) && now - shown.startedAt > TIMEOUT_MS) {
			shown.timedOut = true;
			ServerCompat.cancelPinger(pinger);
		}
	}

	private static boolean isPinging(Result r) {
		if (r.timedOut) {
			return false;
		}
		ServerCompat.State state = r.server.state();
		// vanilla writes "Can't connect" into the MOTD when the connection drops before an answer (it may still try the
		// old ping after that): show it as offline
		return (state == ServerCompat.State.PINGING || state == ServerCompat.State.WAITING) && r.server.motd().getString().isEmpty();
	}

	// ---- drawing ----

	@Override
	protected void renderWidget(DrawContext context, int mouseX, int mouseY, float delta) {
		update();
		TextRenderer textRenderer = MinecraftClient.getInstance().textRenderer;
		boolean scene = net.veloclient.velo.client.gui.window.MenuScene.available();
		if (scene) {
			// the same place as behind the lists, a little further back
			int from = panelX + panelW;
			boolean beside = beside() && screen.width - from >= 80;
			net.veloclient.velo.client.gui.window.MenuScene.draw(context, screen.width, screen.height,
					beside ? (from + screen.width) / 2f / screen.width : 0.5f);
			context.fill(0, 0, screen.width, screen.height, 0x5A06080E);
			if (beside) {
				net.veloclient.velo.client.gui.window.MenuScene.player(context, screen.width, screen.height,
						new int[] {from, 0, screen.width - from, screen.height}, 0.86f);
			}
			net.veloclient.velo.client.gui.title.TitleKit.sheet(context, panelX, panelY, panelW, panelH, net.veloclient.velo.client.gui.title.TitleKit.radius(), 0xC411131A);
			for (TextFieldWidget w : new TextFieldWidget[] {nameField, field}) {
				if (w != null) {
					net.veloclient.velo.client.gui.widget.VeloDraw.fillRounded(context, w.getX() - 7, w.getY() - 6, w.getWidth() + 14, w.getHeight() + 6,
							Math.min(10f, net.veloclient.velo.client.gui.title.TitleKit.radius()), 0x1CFFFFFF);
				}
			}
			for (ClickableWidget w : standing) {
				if (w.visible) {
					net.veloclient.velo.client.gui.widget.VeloDraw.fillRounded(context, w.getX(), w.getY(), w.getWidth(), w.getHeight(),
							Math.min(w.getHeight() / 2f, net.veloclient.velo.client.gui.title.TitleKit.radius()), 0x1CFFFFFF);
				}
			}
		} else {
			MenuKit.panel(context, panelX, panelY, panelW, panelH, 10);
		}
		int inner = panelX + 12;
		int innerW = panelW - 24;
		Text title = MenuKit.uiBold(screen.getTitle().getString());
		if (scene) {
			String words = screen.getTitle().getString();
			if (nameField != null && words.indexOf(' ') < 0) {
				words += " Server";   // vanilla's "Add" alone says too little as a big heading
			}
			net.veloclient.velo.client.gui.title.TitleKit.heading(context, words, panelX + (panelW - net.veloclient.velo.client.gui.title.TitleKit.headingWidth(words)) / 2f, panelY + 24, 0xFFFFFFFF);
		} else {
			MenuKit.text(context, textRenderer, title, panelX + (panelW - MenuKit.width(textRenderer, title)) / 2, panelY + 13, MenuKit.TEXT);
		}
		if (nameField != null) {
			MenuKit.text(context, textRenderer, MenuKit.ui(Text.translatableWithFallback("manageServer.enterName", "Server Name").getString()), inner + 1, nameLabelY, MenuKit.TEXT_3);
		}
		MenuKit.text(context, textRenderer, MenuKit.ui(Text.translatableWithFallback("manageServer.enterIp", "Server Address").getString()), inner + 1, addressLabelY, MenuKit.TEXT_3);
		drawEntry(context, textRenderer, inner, entryY, innerW);
	}

	private void drawEntry(DrawContext context, TextRenderer textRenderer, int x, int y, int w) {
		float p = ListLook.enter(openedAt, 1);
		ListLook.pushEnter(context, p, x, y, w, ENTRY_H);
		ListLook.card(context, x, y, w, ENTRY_H, false, false);
		int iconX = x + 8;
		int iconY = y + 12;
		int textX = x + 48;
		int right = x + w - 10;
		String address = typed;
		if (address.isEmpty() || !ServerCompat.validAddress(address)) {
			MenuKit.tile(context, iconX, iconY, 32, 32, 6);
			String hint = address.isEmpty() ? "Type an address to see the server here" : "That isn't a valid address";
			MenuKit.text(context, textRenderer, MenuKit.fit(textRenderer, MenuKit.ui(hint), w - 58), textX, y + (ENTRY_H - MenuKit.CAP_UI) / 2, MenuKit.TEXT_3);
			context.getMatrices().popMatrix();
			return;
		}
		Result r = shown;
		boolean waiting = r == null || isPinging(r);
		ServerCompat.Server s = r == null ? null : r.server;
		boolean failed = !waiting && (r.timedOut || s.state() == ServerCompat.State.OFFLINE
				|| s.state() == ServerCompat.State.PINGING || s.state() == ServerCompat.State.WAITING);
		ServerCompat.State state = waiting ? ServerCompat.State.PINGING : failed ? ServerCompat.State.OFFLINE : s.state();
		if (s != null && !waiting && !failed) {
			context.drawTexture(RenderPipelines.GUI_TEXTURED, VeloServerList.icon(s), iconX, iconY, 0f, 0f, 32, 32, 32, 32, 32, 32);
		} else {
			MenuKit.tile(context, iconX, iconY, 32, 32, 6);
		}
		// first line: the address, players + ping on the right
		VeloServerList.drawPing(context, right - 10, y + 8, state, s == null ? -1 : s.ping());
		int statusW = 0;
		if (!waiting && !failed) {
			boolean incompatible = state == ServerCompat.State.INCOMPATIBLE;
			Text status = MenuKit.ui(s.players().getString());
			statusW = MenuKit.width(textRenderer, status) + 6;
			MenuKit.text(context, textRenderer, status, right - 14 - MenuKit.width(textRenderer, status), y + 8,
					incompatible ? 0xFFFF6B6E : MenuKit.TEXT_2);
		}
		String label = nameField != null && !nameField.getText().isBlank() ? nameField.getText().trim() : field.getText().trim();
		Text name = MenuKit.fit(textRenderer, MenuKit.uiBold(label), Math.max(20, right - 16 - statusW - textX));
		MenuKit.text(context, textRenderer, name, textX, y + 8, MenuKit.TEXT);
		if (waiting) {
			MenuKit.text(context, textRenderer, MenuKit.ui("Pinging..."), textX, y + 20, MenuKit.TEXT_3);
		} else if (failed) {
			String why = r.timedOut ? "No answer from the server"
					: s.motd().getString().isEmpty() ? Text.translatable("multiplayer.status.cannot_connect").getString() : s.motd().getString();
			MenuKit.text(context, textRenderer, MenuKit.fit(textRenderer, MenuKit.ui(why), w - 58), textX, y + 20, 0xFFFF6B6E);
			MenuKit.text(context, textRenderer, MenuKit.ui("Check the address, or the server may be down"), textX, y + 32, MenuKit.TEXT_3);
		} else {
			// the MOTD, two lines in the server's own colours, like the server list
			var lines = textRenderer.wrapLines(s.motd(), w - 58);
			for (int i = 0; i < Math.min(2, lines.size()); i++) {
				context.drawTextWithShadow(textRenderer, lines.get(i), textX, y + 19 + i * 10, 0xFF808080);
			}
			String version = s.version().getString();
			String meta = (version.isBlank() ? "" : version + "  ·  ") + (s.ping() >= 0 ? s.ping() + " ms" : "");
			if (state == ServerCompat.State.INCOMPATIBLE) {
				meta = "Needs " + version + " - you're on another version";
			}
			MenuKit.text(context, textRenderer, MenuKit.fit(textRenderer, MenuKit.ui(meta), w - 58), textX, y + 42,
					state == ServerCompat.State.INCOMPATIBLE ? 0xFFFF6B6E : MenuKit.TEXT_3);
		}
		context.getMatrices().popMatrix();
	}

	@Override
	public boolean isMouseOver(double mouseX, double mouseY) {
		return false;
	}

	@Override
	protected void appendClickableNarrations(NarrationMessageBuilder builder) {
		builder.put(NarrationPart.TITLE, getMessage());
	}
}
