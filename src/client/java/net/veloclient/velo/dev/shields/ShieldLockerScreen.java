package net.veloclient.velo.dev.shields;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import net.veloclient.velo.client.gui.CapeEquipScreen;
import net.veloclient.velo.client.gui.title.MenuKit;
import net.veloclient.velo.client.gui.widget.VeloDraw;
import net.veloclient.velo.client.gui.widget.VeloUi;
import net.veloclient.velo.client.gui.window.VeloWindow;

import java.util.ArrayList;
import java.util.List;

/**
 * Locker > Shields: pick the skin of the shield you hold. One click equips a shield you own (or takes it off when it
 * is the one you have on), one you don't own opens its Store page. The pick is saved where the launcher's Locker reads
 * it and goes into the look you have on, like every other slot.
 */
public final class ShieldLockerScreen extends VeloWindow implements net.veloclient.velo.client.gui.window.MenuPage {

	@Override
	protected boolean sceneLayout() {
		return true; // on the title screen the whole Locker is the windowless title layout, never one tab in a window
	}

	@Override
	public String railId() {
		return "skins";
	}

	private static final int TILE = 64;
	private static final int TILE_GAP = 8;

	/** This tab's index in the Locker (set when it registers). */
	static int tabIndex = -1;

	private record Hit(int x, int y, int w, int h, Runnable action) {
		boolean contains(double mx, double my) {
			return mx >= x && mx < x + w && my >= y && my < y + h;
		}
	}

	private final List<Hit> hits = new ArrayList<>();
	/** The shield on the stage ("" = none). */
	private String selected;
	private String status = "";
	private net.veloclient.velo.client.gui.widget.VeloScrollRegion list;
	/** The shield under the mouse: shown on the stage while hovered. */
	private String hoveredId;

	public ShieldLockerScreen(Screen parent) {
		super(Text.literal("Locker"), 940, 580);
		returnTo(parent);
		selected = worn();
	}

	@Override
	protected String[] headerTabs() {
		return new String[0];
	}

	@Override
	protected int headerTab() {
		return tabIndex;
	}

	@Override
	protected void selectHeaderTab(int index) {
		if (index != tabIndex) {
			this.client.setScreen(CapeEquipScreen.open(returnScreen(), index));
		}
	}

	private int stageX() {
		CapeEquipScreen.frame(contentX(), contentY(), contentWidth(), contentBottom());
		return CapeEquipScreen.stageX();
	}

	private int panelX() {
		stageX();
		return CapeEquipScreen.rightX();
	}

	@Override
	protected boolean hasStage() {
		return true;
	}

	@Override
	public int stageFloor() {
		return CapeEquipScreen.stageBottom() - 30;
	}

	/** True where the game can't draw you without a world: the shield's turntable stands on the stage instead. */
	private boolean spriteOnly() {
		return MinecraftClient.getInstance().player == null && !net.veloclient.velo.client.gui.widget.EntityPreviewWidget.STANDING;
	}

	@Override
	public void removed() {
		ShieldTryOn.set(null);
		super.removed();
	}

	@Override
	protected void layoutContent() {
		this.clearChildren();
		if (!liveStage() && !spriteOnly()) {
			int x = stageX();
			addDrawableChild(new net.veloclient.velo.client.gui.widget.EntityPreviewWidget(x + 6, contentY() + 6, CapeEquipScreen.showcaseW() - 12,
					stageFloor() - contentY() - 10).spin(0f, 25f).noStage().zoom(1.35f));
		}
	}

	private static String worn() {
		String id = ShieldCosmetics.equippedId();
		return id == null ? "" : id;
	}

	@Override
	protected void renderContentLayer(DrawContext context, int mouseX, int mouseY, float delta) {
		hits.clear();
		CapeEquipScreen.drawSlots(context, this.textRenderer, contentX(), contentY(), tabIndex, mouseX, mouseY);
		CapeEquipScreen.drawLoadouts(context, this.textRenderer, contentX(), contentY(), contentBottom(), mouseX, mouseY);
		renderStage(context, hoveredId != null ? hoveredId : selected);
		hoveredId = null;

		int px = panelX();
		int pw = CapeEquipScreen.rightW();
		int y = CapeEquipScreen.rightTop();
		List<String> ids = new ArrayList<>();
		ids.add("");
		for (var item : ShieldCosmetics.shown()) {
			ids.add(ShieldCosmetics.idOf(item));
		}
		long owned = ids.stream().filter(ShieldCosmetics::owns).count();
		Text heading = MenuKit.display("Shields");
		MenuKit.text(context, this.textRenderer, heading, px, y + 1, MenuKit.TEXT);
		MenuKit.text(context, this.textRenderer, MenuKit.small(owned + " OWNED"), px + this.textRenderer.getWidth(heading) + 8, y + 4, MenuKit.TEXT_3);
		Text note = MenuKit.ui(status);
		int noteX = px + pw - this.textRenderer.getWidth(note);
		int taken = px + this.textRenderer.getWidth(heading) + 16 + this.textRenderer.getWidth(MenuKit.small(owned + " OWNED"));
		if (!status.isEmpty() && noteX >= taken) {   // whole or not at all
			MenuKit.text(context, this.textRenderer, note, noteX, y + 2, MenuKit.TEXT_3);
		}
		renderGrid(context, ids, px, pw, y + 20, mouseX, mouseY);
	}

	/** One click: equip it (or take it off if it's on), or its Store page when you don't have it yet. */
	private void pick(String id) {
		selected = id;
		if (!id.isEmpty() && !ShieldCosmetics.owns(id)) {
			ShieldCosmetics.item(id).ifPresent(item -> MinecraftClient.getInstance().setScreen(new ShieldScreens.Detail(this, item)));
			return;
		}
		if (id.isEmpty() || id.equals(worn())) {
			ShieldCosmetics.equip(null);
			status = id.isEmpty() ? "Shield skin taken off" : ShieldCosmetics.name(id) + " taken off";
		} else {
			ShieldCosmetics.equip(id);
			status = "Your shield is " + ShieldCosmetics.name(id) + " now";
		}
	}

	/** You stand on the stage holding the shield (the shell draws the panels); just its name is written here. */
	private void renderStage(DrawContext context, String shown) {
		ShieldTryOn.set(shown);
		int x = stageX();
		int w = CapeEquipScreen.showcaseW();
		if (spriteOnly() && !shown.isEmpty()) {
			int size = Math.min(w - 20, CapeEquipScreen.stageBottom() - contentY() - 40);
			ShieldPreviews.draw(context, shown, x + (w - size) / 2, contentY() + 6, size, false);
		}
		Text label = MenuKit.uiBold(shown.isEmpty() ? "Vanilla shield" : ShieldCosmetics.name(shown));
		int lw = this.textRenderer.getWidth(label);
		VeloDraw.fillRounded(context, x + (w - lw) / 2 - 7, CapeEquipScreen.stageBottom() - 24, lw + 14, 18, 6, 0xC014161C);
		MenuKit.text(context, this.textRenderer, label, x + (w - lw) / 2, CapeEquipScreen.stageBottom() - 19, MenuKit.TEXT);
	}

	private void renderGrid(DrawContext context, List<String> ids, int px, int pw, int gy, int mouseX, int mouseY) {
		int bottom = contentBottom() - (CapeEquipScreen.rightTop() - contentY());
		list = net.veloclient.velo.client.gui.widget.VeloScrollRegion.manual(list, px, gy, pw, bottom - gy);
		int columns = list.columnsFor(TILE, TILE_GAP);
		int rows = (ids.size() + columns - 1) / columns;
		int contentH = rows * (TILE + 14 + TILE_GAP) - TILE_GAP;
		int scroll = list.manualOffset(contentH);
		context.enableScissor(px, gy, px + pw, bottom);
		for (int i = 0; i < ids.size(); i++) {
			int tx = px + (i % columns) * (TILE + TILE_GAP);
			int ty = gy + (i / columns) * (TILE + 14 + TILE_GAP) - scroll;
			if (ty + TILE + 14 < gy || ty > bottom) {
				continue;
			}
			drawTile(context, ids.get(i), tx, ty, mouseX, mouseY, gy, bottom);
		}
		context.disableScissor();
		list.manualScrollbar(context, contentH);
	}

	private void drawTile(DrawContext context, String id, int x, int y, int mouseX, int mouseY, int clipTop, int clipBottom) {
		boolean hovered = mouseX >= x && mouseX < x + TILE && mouseY >= y && mouseY < y + TILE + 14 && mouseY >= clipTop && mouseY < clipBottom;
		if (hovered) {
			hoveredId = id;
		}
		boolean active = id.equals(selected);
		boolean on = !id.isEmpty() && id.equals(worn());
		int accent = MenuKit.accent();
		VeloDraw.fillRounded(context, x, y, TILE, TILE, 8, active ? VeloUi.withAlpha(accent, 0x40) : hovered ? 0xFF1E1E26 : 0xFF15151B);
		if (id.isEmpty()) {
			MenuKit.icon(context, "close", x + TILE / 2 - 9, y + TILE / 2 - 9, 18, MenuKit.TEXT_3);
		} else {
			ShieldPreviews.draw(context, id, x + 2, y + 2, TILE - 4, true);
		}
		VeloDraw.strokeRounded(context, x, y, TILE, TILE, 8, active ? VeloUi.withAlpha(accent, 0xC0) : 0x17FFFFFF);
		if (on) {
			VeloDraw.fillCircle(context, x + 8f, y + 8f, 3f, MenuKit.GREEN);
		}
		if (!id.isEmpty() && !ShieldCosmetics.owns(id)) {
			// Not yours yet: dimmed, with what it costs.
			VeloDraw.fillRounded(context, x, y, TILE, TILE, 8, 0x8C0B0B10);
			int price = ShieldCosmetics.item(id).map(ShieldCosmetics::price).orElse(0);
			String cost = price > 0 ? VeloUi.trim(String.format(java.util.Locale.ROOT, "%,d", price), TILE) : "Store";
			int cw = this.textRenderer.getWidth(cost) + 8;
			VeloDraw.fillRounded(context, x + (TILE - cw) / 2, y + TILE - 14, cw, 11, 4, 0xE0101016);
			context.drawTextWithShadow(this.textRenderer, cost, x + (TILE - cw) / 2 + 4, y + TILE - 12, 0xFFF4C542);
		}
		String label = MenuKit.fit(this.textRenderer, MenuKit.ui(ShieldCosmetics.name(id)), TILE).getString();
		context.drawTextWithShadow(this.textRenderer, label, x + (TILE - this.textRenderer.getWidth(label)) / 2, y + TILE + 3, 0xFFE8E8F0);
		int top = Math.max(y, clipTop);
		int end = Math.min(y + TILE + 14, clipBottom);
		hits.add(new Hit(x, top, TILE, Math.max(0, end - top), () -> pick(id)));
	}

	@Override
	public boolean mouseClicked(Click click, boolean doubled) {
		if (click.button() == net.veloclient.velo.client.util.Keys.MOUSE_LEFT && net.veloclient.velo.client.gui.widget.VeloScrollRegion.pressScrollbar(this, click.x(), click.y())) {
			return true;
		}
		if (CapeEquipScreen.loadoutClick(click.x(), click.y(), click.button(), contentX(), contentY(), contentBottom())) {
			return true;
		}
		int slot = CapeEquipScreen.slotAt((int) click.x(), (int) click.y(), contentX(), contentY());
		if (slot >= 0) {
			selectHeaderTab(slot);
			return true;
		}
		for (Hit hit : List.copyOf(hits)) {
			if (hit.contains(click.x(), click.y())) {
				hit.action().run();
				return true;
			}
		}
		return super.mouseClicked(click, doubled);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
		if (list != null && list.scroll(mouseX, mouseY, vertical)) {
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
	}
}
