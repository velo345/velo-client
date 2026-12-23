package net.veloclient.velo.client.gui.servers;

import net.minecraft.client.MinecraftClient;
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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The Velo world selection: vanilla's world list stays alive but unseen (it loads the saves, and its Play / Edit /
 * Delete / Re-create buttons act on its selection); this draws its worlds as glass cards - icon, name, last played,
 * game mode / version - and passes clicks on (select, double click or the play button opens the world).
 * 1.21.10 and newer (1.21.1's entries don't expose their save).
 */
public final class VeloWorldList extends ClickableWidget {

	private static final int CARD_H = 48;
	private static final int GAP = 8;
	private static final Identifier UNKNOWN = Identifier.of("minecraft", "textures/misc/unknown_pack.png");
	private static final Map<String, Identifier> ICONS = new HashMap<>();

	/** One world of vanilla's list. */
	private record World(Object entry, String name, String folder, long lastPlayed, Text details, Path icon) {
	}

	private final ClickableWidget vanilla;
	private double scroll;
	private int maxScroll;
	private int barH;
	private boolean barDrag;
	private double barGrab;
	private Object selected;
	private long lastClickAt;
	private Object lastClickOn;
	private final List<World> worlds = new ArrayList<>();
	private final long openedAt = System.nanoTime();
	private final Screen screen;
	private boolean loading = true;

	public VeloWorldList(Screen screen, ClickableWidget vanilla, int x, int y, int width, int height) {
		super(x, y, width, height, Text.translatable("selectWorld.title"));
		this.vanilla = vanilla;
		this.screen = screen;
	}

	/** Opened from the title screen: a column over its place. */
	private final SceneColumn column = new SceneColumn();

	private int cardW() {
		return Math.min(column.areaW(getWidth()) - 24, 420);
	}

	private int cardX() {
		return getX() + (column.areaW(getWidth()) - cardW()) / 2 + column.slideX(getWidth());
	}

	@Override
	protected void renderWidget(DrawContext context, int mouseX, int mouseY, float delta) {
		// vanilla's list is the one the screen lays out (resize, returning from a dialog): follow it
		if (vanilla.getHeight() > 0) {
			setY(vanilla.getY());
			setHeight(vanilla.getHeight() - 8);
			setWidth(screen.width);
		}
		// vanilla's list does its loading while it draws: let it draw where nothing shows
		context.enableScissor(0, 0, 1, 1);
		//? if <26.1 {
		vanilla.render(context, -1000, -1000, delta);
		//?} else {
		/*vanilla.extractRenderState(context, -1000, -1000, delta);
		*///?}
		context.disableScissor();
		if (SceneColumn.available()) {
			column.draw(context, screen, this);
		} else {
			ListLook.background(context, screen.width, screen.height, openedAt);
		}
		collect();
		var textRenderer = MinecraftClient.getInstance().textRenderer;
		int x = cardX();
		int w = cardW();
		int top = getY();
		int contentH = worlds.size() * (CARD_H + GAP) + 8;
		maxScroll = Math.max(0, contentH - getHeight());
		if (barDrag && !net.veloclient.velo.client.util.Keys.isMouseDown(net.veloclient.velo.client.util.Keys.MOUSE_LEFT)) {
			barDrag = false;
		}
		scroll = Math.max(0, Math.min(maxScroll, scroll));
		context.enableScissor(getX(), top, getX() + getWidth(), top + getHeight());
		if (worlds.isEmpty()) {
			Text empty = MenuKit.ui(loading ? "Loading worlds..." : "No worlds match");
			MenuKit.text(context, textRenderer, empty, x + (w - MenuKit.width(textRenderer, empty)) / 2, top + 30, MenuKit.TEXT_3);
		}
		int y = top + 4 - (int) scroll;
		int shownIndex = 0;
		for (World world : worlds) {
			if (y + CARD_H >= top && y <= top + getHeight()) {
				float p = ListLook.enter(openedAt, shownIndex++);
				boolean hovered = p >= 1f && mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + CARD_H && mouseY >= top && mouseY < top + getHeight();
				if (p > 0f) {
					ListLook.pushEnter(context, p, x, y, w, CARD_H);
					drawCard(context, textRenderer, world, x, y, w, hovered);
					context.getMatrices().popMatrix();
				}
			}
			y += CARD_H + GAP;
		}
		context.disableScissor();
		if (maxScroll > 0) {
			int areaH = getHeight();
			barH = Math.max(20, areaH * areaH / (areaH + maxScroll));
			int barY = top + (int) ((areaH - barH) * (scroll / maxScroll));
			int bx = x + w + 6;
			boolean overBar = mouseX >= bx - 5 && mouseX < bx + 9 && mouseY >= top && mouseY < top + areaH;
			if (barDrag || overBar) {
				VeloDraw.fillRounded(context, bx - 1, top, 5, areaH, 2.5f, 0x14FFFFFF);
			}
			int thumbW = barDrag ? 5 : overBar ? 4 : 3;
			VeloDraw.fillRounded(context, bx + 2 - thumbW / 2, barY, thumbW, barH, thumbW / 2f, barDrag ? 0xA0FFFFFF : overBar ? 0x78FFFFFF : 0x40FFFFFF);
		}
	}

	private void drawCard(DrawContext context, net.minecraft.client.font.TextRenderer textRenderer, World world, int x, int y, int w, boolean hovered) {
		boolean isSelected = selected == world.entry;
		ListLook.card(context, x, y, w, CARD_H, hovered, isSelected);
		context.drawTexture(RenderPipelines.GUI_TEXTURED, icon(world), x + 8, y + 8, 0f, 0f, 32, 32, 32, 32, 32, 32);
		ListLook.playButton(context, x + 8, y + 8, MenuKit.hover(world.entry, hovered));
		int textX = x + 48;
		Text when = MenuKit.ui(world.lastPlayed <= 0 ? "" : ago(world.lastPlayed));
		int whenW = MenuKit.width(textRenderer, when);
		MenuKit.text(context, textRenderer, when, x + w - 10 - whenW, y + 8, MenuKit.TEXT_3);
		MenuKit.text(context, textRenderer, MenuKit.fit(textRenderer, MenuKit.uiBold(world.name), w - 68 - whenW), textX, y + 8, MenuKit.TEXT);
		MenuKit.text(context, textRenderer, MenuKit.fit(textRenderer, MenuKit.ui(world.folder), w - 58), textX, y + 20, MenuKit.TEXT_3);
		MenuKit.text(context, textRenderer, MenuKit.fit(textRenderer, MenuKit.ui(world.details.getString()), w - 58), textX, y + 32, MenuKit.TEXT_2);
	}

	private static String ago(long at) {
		long minutes = Math.max(0, (System.currentTimeMillis() - at) / 60_000);
		if (minutes < 1) {
			return "just now";
		}
		if (minutes < 60) {
			return minutes + " min ago";
		}
		long hours = minutes / 60;
		if (hours < 24) {
			return hours + " h ago";
		}
		long days = hours / 24;
		return days < 30 ? days + (days == 1 ? " day ago" : " days ago")
				: java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy").format(java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault()));
	}

	private static Identifier icon(World world) {
		if (world.icon == null) {
			return UNKNOWN;
		}
		String key;
		try {
			key = world.icon + "@" + Files.getLastModifiedTime(world.icon).toMillis();
		} catch (Exception e) {
			return UNKNOWN;
		}
		Identifier cached = ICONS.get(key);
		if (cached != null) {
			return cached;
		}
		try (var in = Files.newInputStream(world.icon)) {
			NativeImage image = NativeImage.read(in);
			Identifier id = Identifier.of("velo-client", "world_icon/" + Integer.toHexString(key.hashCode()));
			MinecraftClient.getInstance().getTextureManager().registerTexture(id,
					new net.veloclient.velo.client.cosmetics.AnimatedCapeAsset.SmoothTexture(() -> "world icon " + world.folder, image));
			ICONS.put(key, id);
			return id;
		} catch (Exception e) {
			ICONS.put(key, UNKNOWN);
			return UNKNOWN;
		}
	}

	// ---- vanilla's list, per version ----

	private void collect() {
		worlds.clear();
		loading = false;
		//? if <1.21.10 {
		/*if (true) {
			return;   // never installed on 1.21.1 (its entries don't expose their save)
		}
		*///?}
		//? if <26.1 {
		var list = (net.minecraft.client.gui.screen.world.WorldListWidget) vanilla;
		for (var entry : list.children()) {
			if (entry instanceof net.minecraft.client.gui.screen.world.WorldListWidget.WorldEntry we) {
				//? if >=1.21.10 {
				var level = we.getLevel();
				//?} else {
				/*net.minecraft.world.level.storage.LevelSummary level = null;
				*///?}
				worlds.add(new World(we, level.getDisplayName(), level.getName(), level.getLastPlayed(), level.getDetails(), level.getIconPath()));
			} else if (entry instanceof net.minecraft.client.gui.screen.world.WorldListWidget.LoadingEntry) {
				loading = true;
			}
		}
		//?} else {
		/*var list = (net.minecraft.client.gui.screens.worldselection.WorldSelectionList) vanilla;
		for (var entry : list.children()) {
			if (entry instanceof net.minecraft.client.gui.screens.worldselection.WorldSelectionList.WorldListEntry we) {
				var level = we.getLevelSummary();
				worlds.add(new World(we, level.getLevelName(), level.getLevelId(), level.getLastPlayed(), level.getInfo(), level.getIcon()));
			} else if (entry instanceof net.minecraft.client.gui.screens.worldselection.WorldSelectionList.LoadingHeader) {
				loading = true;
			}
		}
		*///?}
	}

	private void select(Object entry) {
		selected = entry;
		//? if <26.1 {
		((net.minecraft.client.gui.screen.world.WorldListWidget) vanilla).setSelected((net.minecraft.client.gui.screen.world.WorldListWidget.Entry) entry);
		//?} else {
		/*((net.minecraft.client.gui.screens.worldselection.WorldSelectionList) vanilla).setSelected((net.minecraft.client.gui.screens.worldselection.WorldSelectionList.Entry) entry);
		*///?}
	}

	private static void play(Object entry) {
		//? if <26.1 {
		((net.minecraft.client.gui.screen.world.WorldListWidget.WorldEntry) entry).play();
		//?} else {
		/*((net.minecraft.client.gui.screens.worldselection.WorldSelectionList.WorldListEntry) entry).joinWorld();
		*///?}
	}

	// ---- input ----

	@Override
	public void onClick(net.minecraft.client.gui.Click click, boolean doubled) {
		double mx = click.x();
		double my = click.y();
		int x = cardX();
		int w = cardW();
		if (maxScroll > 0 && mx >= x + w + 1 && mx < x + w + 15 && my >= getY() && my < getY() + getHeight()) {
			int barY = getY() + (int) ((getHeight() - barH) * (scroll / maxScroll));
			barGrab = my >= barY && my <= barY + barH ? my - barY : barH / 2.0;   // on the thumb: grab it; on the track: jump there
			barDrag = true;
			dragBar(my);
			return;
		}
		int y = getY() + 4 - (int) scroll;
		for (World world : worlds) {
			if (mx >= x && mx < x + w && my >= y && my < y + CARD_H) {
				boolean onIcon = mx >= x + 8 && mx < x + 40 && my >= y + 8 && my < y + 40;
				long now = System.currentTimeMillis();
				boolean twice = lastClickOn == world.entry && now - lastClickAt < 350;
				lastClickOn = world.entry;
				lastClickAt = now;
				select(world.entry);
				if (onIcon || twice) {
					play(world.entry);
				}
				return;
			}
			y += CARD_H + GAP;
		}
	}

	@Override
	//? if <1.21.5 {
	/*protected void onDrag(double mouseX, double mouseY, double offsetX, double offsetY) {
		dragBar(mouseY);
	}
	*///?} else {
	protected void onDrag(net.minecraft.client.gui.Click click, double offsetX, double offsetY) {
		dragBar(click.y());
	}
	//?}

	@Override
	//? if <1.21.5 {
	/*public void onRelease(double mouseX, double mouseY) {
		barDrag = false;
	}
	*///?} else {
	public void onRelease(net.minecraft.client.gui.Click click) {
		barDrag = false;
	}
	//?}

	private void dragBar(double my) {
		double span = getHeight() - barH;
		if (barDrag && span > 0) {
			scroll = Math.max(0, Math.min(maxScroll, (my - getY() - barGrab) / span * maxScroll));
		}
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

	/** Swaps vanilla's world list on {@code screen} for this one (true when done). */
	public static boolean install(Screen screen, List<ClickableWidget> widgets) {
		ClickableWidget found = null;
		for (var child : screen.children()) {
			//? if <26.1 {
			if (child instanceof net.minecraft.client.gui.screen.world.WorldListWidget w) {
				found = w;
			}
			//?} else {
			/*if (child instanceof net.minecraft.client.gui.screens.worldselection.WorldSelectionList w) {
				found = w;
			}
			*///?}
		}
		if (found == null) {
			return false;
		}
		widgets.remove(found);
		// first in the draw order: its background goes under the buttons
		widgets.add(0, new VeloWorldList(screen, found, 0, found.getY(), screen.width, found.getHeight()));
		return true;
	}
}
