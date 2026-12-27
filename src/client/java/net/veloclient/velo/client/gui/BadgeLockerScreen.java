package net.veloclient.velo.client.gui;

import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import net.veloclient.velo.client.gui.title.MenuKit;
import net.veloclient.velo.client.gui.widget.EntityPreviewWidget;
import net.veloclient.velo.client.gui.widget.VeloDraw;
import net.veloclient.velo.client.gui.window.VeloWindow;
import net.veloclient.velo.client.network.StoreClient;
import net.veloclient.velo.client.network.WornBadges;

import java.util.ArrayList;
import java.util.List;

/** Locker > Badges: the one or two badges in front of your name, picked from those your account may wear (shared with the launcher). */
public final class BadgeLockerScreen extends VeloWindow implements net.veloclient.velo.client.gui.window.MenuPage {

	private static final int TILE_H = 72;
	private static final int TILE_GAP = 8;

	private record Hit(int x, int y, int w, int h, Runnable action) {
		boolean contains(double mx, double my) {
			return mx >= x && mx < x + w && my >= y && my < y + h;
		}
	}

	private final List<Hit> hits = new ArrayList<>();
	private net.veloclient.velo.client.gui.widget.VeloScrollRegion list;

	public BadgeLockerScreen(Screen parent) {
		super(Text.literal("Locker"), 940, 580);
		returnTo(parent);
		StoreClient.refresh(false, null);
	}

	/** The worn badges in words, for the Locker's list. */
	static String wornNames() {
		return String.join(", ", WornBadges.worn().stream().map(WornBadges::title).toList());
	}

	@Override
	protected boolean sceneLayout() {
		return true;
	}

	@Override
	public String railId() {
		return "skins";
	}

	@Override
	protected String[] headerTabs() {
		return new String[0];
	}

	@Override
	protected int headerTab() {
		return CapeEquipScreen.BADGES_TAB;
	}

	@Override
	protected void selectHeaderTab(int index) {
		if (index != CapeEquipScreen.BADGES_TAB) {
			this.client.setScreen(CapeEquipScreen.open(returnScreen(), index));
		}
	}

	@Override
	protected boolean hasStage() {
		return true;
	}

	@Override
	protected void layoutContent() {
		CapeEquipScreen.frame(contentX(), contentY(), contentWidth(), contentBottom());
		this.clearChildren();
		if (!liveStage()) {
			addDrawableChild(new EntityPreviewWidget(CapeEquipScreen.stageX(), contentY(), CapeEquipScreen.showcaseW(), CapeEquipScreen.stageBottom() - contentY()).spin(0f, 20f));
		}
	}

	@Override
	protected void renderContentLayer(DrawContext context, int mouseX, int mouseY, float delta) {
		hits.clear();
		CapeEquipScreen.frame(contentX(), contentY(), contentWidth(), contentBottom());
		CapeEquipScreen.drawSlots(context, this.textRenderer, contentX(), contentY(), CapeEquipScreen.BADGES_TAB, mouseX, mouseY);
		CapeEquipScreen.drawLoadouts(context, this.textRenderer, contentX(), contentY(), contentBottom(), mouseX, mouseY);
		CapeEquipScreen.drawArmorToggle(context, this.textRenderer, mouseX, mouseY);

		int px = CapeEquipScreen.rightX();
		int pw = CapeEquipScreen.rightW();
		int y = CapeEquipScreen.rightTop();
		MenuKit.text(context, this.textRenderer, MenuKit.display("Badges"), px, y + 1, MenuKit.TEXT);
		Text hint = MenuKit.ui("Pick up to " + WornBadges.MAX);
		MenuKit.text(context, this.textRenderer, hint, px + pw - this.textRenderer.getWidth(hint), y - 1, MenuKit.TEXT_2);

		// your name as others read it
		String user = net.veloclient.velo.client.gui.title.MenuInfo.username();
		String name = user == null || user.isEmpty() ? "Steve" : user;
		int[] kinds = VeloBadge.ownKinds();
		int badgesW = VeloBadge.width(kinds) + 3;
		int nameW = badgesW + this.textRenderer.getWidth(name);
		float scale = Math.min(1.5f, (pw - 16) / (float) nameW);
		VeloDraw.fillRounded(context, px, y + 20, pw, 30, 7, 0x3A000000);
		context.getMatrices().pushMatrix();
		context.getMatrices().translate(px + (pw - nameW * scale) / 2f, y + 35 - 4 * scale);
		context.getMatrices().scale(scale, scale);
		VeloBadge.drawBeside(context, 0, 0, kinds);
		context.drawTextWithShadow(this.textRenderer, name, badgesW, 0, 0xFFFFFFFF);
		context.getMatrices().popMatrix();

		List<String> ids = new ArrayList<>();
		for (String id : WornBadges.ALL) {
			if (WornBadges.mayWear(id) || id.equals("plus")) {
				ids.add(id);
			}
		}
		int gy = y + 58;
		list = net.veloclient.velo.client.gui.widget.VeloScrollRegion.manual(list, px, gy, pw, contentBottom() - gy);
		int columns = Math.max(3, (pw + TILE_GAP) / 128);
		int tileW = (pw - 6 - (columns - 1) * TILE_GAP) / columns;
		int contentH = (ids.size() + columns - 1) / columns * (TILE_H + TILE_GAP) - TILE_GAP;
		int scroll = list.manualOffset(contentH);
		context.enableScissor(px, gy, px + pw, contentBottom());
		for (int i = 0; i < ids.size(); i++) {
			int ty = gy + i / columns * (TILE_H + TILE_GAP) - scroll;
			if (ty + TILE_H >= gy && ty <= contentBottom()) {
				drawTile(context, ids.get(i), px + i % columns * (tileW + TILE_GAP), ty, tileW, mouseX, mouseY, gy);
			}
		}
		context.disableScissor();
		list.manualScrollbar(context, contentH);
	}

	/** The Locker's tile: the badge large, its name under it; a worn one has the green edge and its place (1 or 2). */
	private void drawTile(DrawContext context, String id, int x, int y, int w, int mouseX, int mouseY, int clipTop) {
		boolean may = WornBadges.mayWear(id);
		int place = WornBadges.place(id);
		boolean hovered = mouseY >= clipTop && MenuKit.inside(mouseX, mouseY, x, y, w, TILE_H);
		int nameH = 22;
		VeloDraw.fillRounded(context, x, y, w, TILE_H, 7, hovered ? 0x24FFFFFF : 0x14FFFFFF);
		VeloDraw.fillRounded(context, x + 3, y + 3, w - 6, TILE_H - nameH - 4, 5, hovered ? 0x14000000 : 0x22000000);
		VeloDraw.strokeRounded(context, x, y, w, TILE_H, 7, place > 0 ? MenuKit.GREEN : hovered ? 0x40FFFFFF : 0x14FFFFFF);
		int kind = VeloBadge.kindOfId(id);
		float scale = 3f;
		float badgeX = x + (w - VeloBadge.width(kind) * scale) / 2f;
		float badgeY = y + 3 + (TILE_H - nameH - 4 - VeloBadge.SIZE * scale) / 2f;
		context.getMatrices().pushMatrix();
		context.getMatrices().translate(badgeX, badgeY);
		context.getMatrices().scale(scale, scale);
		VeloBadge.draw(context, 0, 0, kind);
		context.getMatrices().popMatrix();
		if (place > 0) {
			Text n = MenuKit.uiBold(String.valueOf(place));
			VeloDraw.fillRounded(context, x + w - 17, y + 5, 12, 12, 6, MenuKit.GREEN);
			MenuKit.text(context, this.textRenderer, n, x + w - 11 - this.textRenderer.getWidth(n) / 2, y + 8, 0xFF10131A);
		}
		MenuKit.tileName(context, this.textRenderer, may ? WornBadges.title(id) : "Comes with Velo+", x + 4, y + TILE_H - nameH + 1, w - 8, may ? 0xFFF4F4F6 : 0xFFA9A9B3);
		int top = Math.max(y, clipTop);
		hits.add(new Hit(x, top, w, Math.max(0, Math.min(y + TILE_H, contentBottom()) - top), () -> {
			if (may) {
				WornBadges.toggle(id);
			} else {
				net.veloclient.velo.client.gui.store.StoreScreen.showPlus();
				this.client.setScreen(new net.veloclient.velo.client.gui.store.StoreScreen(this));
			}
		}));
	}

	@Override
	public boolean mouseClicked(Click click, boolean doubled) {
		// the list's scrollbar first: it sits beside the tiles, never under one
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
		if (mouseX >= CapeEquipScreen.rightX() && list != null) {
			list.wheel(vertical);   // anywhere over the panel, as before
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
	}
}
