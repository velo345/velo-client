package net.veloclient.velo.client.gui;

import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import net.veloclient.velo.client.emotes.EmoteCatalog;
import net.veloclient.velo.client.emotes.Emotes;
import net.veloclient.velo.client.gui.title.MenuKit;
import net.veloclient.velo.client.gui.widget.EmoteStage;
import net.veloclient.velo.client.gui.widget.EntityPreviewWidget;
import net.veloclient.velo.client.gui.widget.VeloDraw;
import net.veloclient.velo.client.gui.widget.VeloUi;
import net.veloclient.velo.client.gui.window.VeloWindow;

import java.util.ArrayList;
import java.util.List;

/**
 * Locker > Emotes: your emote wheel. Pick a slot on the wheel (1-8), then click one of your emotes to put it there -
 * it plays on you in 3D (with its sounds) whenever you pick one. Emotes you don't own yet are shown dimmed and open
 * their Store page. The wheel is what holding B in game offers.
 */
public final class EmoteLockerScreen extends VeloWindow implements net.veloclient.velo.client.gui.window.MenuPage {

	@Override
	protected boolean sceneLayout() {
		return true; // on the title screen the whole Locker is the windowless title layout, never one tab in a window
	}

	@Override
	public String railId() {
		return "skins";
	}


	/** A tile's edge: three or more share the panel's whole width. */
	private int tile = 64;
	private static final int TILE_MIN = 54;
	private static final int TILE_GAP = 8;

	private record Hit(int x, int y, int w, int h, Runnable action) {
		boolean contains(double mx, double my) {
			return mx >= x && mx < x + w && my >= y && my < y + h;
		}
	}

	private final List<Hit> hits = new ArrayList<>();
	private int selectedSlot;
	private String previewing;
	private String status = "";
	/** The emotes list: wheel, a draggable scrollbar (it had none, only the wheel) and eased scrolling. */
	private net.veloclient.velo.client.gui.widget.VeloScrollRegion list;

	public EmoteLockerScreen(Screen parent) {
		super(Text.literal("Locker"), 940, 580);
		returnTo(parent);
		onClosed(() -> Emotes.setPreview(null));
		net.veloclient.velo.client.network.StoreClient.refresh(false, null);
		net.veloclient.velo.client.emotes.EmoteLibrary.prefetch(EmoteCatalog.owned());
	}

	@Override
	protected String[] headerTabs() {
		// kinds are the cards above the catalog (launcher layout)
		return new String[0];
	}

	@Override
	protected int headerTab() {
		return CapeEquipScreen.EMOTES_TAB;
	}

	@Override
	protected void selectHeaderTab(int index) {
		if (index != CapeEquipScreen.EMOTES_TAB) {
			Emotes.setPreview(null);
			this.client.setScreen(CapeEquipScreen.open(returnScreen(), index));
		}
	}

	private int stageX() {
		CapeEquipScreen.frame(contentX(), contentY(), contentWidth(), contentBottom());
		return CapeEquipScreen.stageX();
	}

	private int panelX() {
		return CapeEquipScreen.rightX();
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
			addDrawableChild(new EntityPreviewWidget(stageX(), contentY(), CapeEquipScreen.showcaseW(), CapeEquipScreen.stageBottom() - contentY()).spin(0f, 20f));
		}
	}

	private void preview(String id) {
		previewing = id;
		Emotes.setPreview(id);
	}

	@Override
	protected void renderContentLayer(DrawContext context, int mouseX, int mouseY, float delta) {
		hits.clear();
		CapeEquipScreen.frame(contentX(), contentY(), contentWidth(), contentBottom());
		CapeEquipScreen.drawSlots(context, this.textRenderer, contentX(), contentY(), CapeEquipScreen.EMOTES_TAB, mouseX, mouseY);
		CapeEquipScreen.drawLoadouts(context, this.textRenderer, contentX(), contentY(), contentBottom(), mouseX, mouseY);
		CapeEquipScreen.drawArmorToggle(context, this.textRenderer, mouseX, mouseY);

		int px = panelX();
		int pw = CapeEquipScreen.rightW();
		int y = CapeEquipScreen.rightTop();
		MenuKit.text(context, this.textRenderer, MenuKit.small("YOUR EMOTE WHEEL"), px, y, MenuKit.TEXT_2);
		MenuKit.text(context, this.textRenderer, MenuKit.ui("Hold B in game · pick a slot, then an emote"), px, y + 11, MenuKit.TEXT_2);
		drawWheel(context, px + 63, y + 98, mouseX, mouseY);

		// the selected slot's emote and what to do
		String inSlot = EmoteCatalog.slot(selectedSlot);
		int ix = px + 134;
		int buttonW = Math.min(96, pw - 134);
		MenuKit.text(context, this.textRenderer, MenuKit.small("SLOT " + (selectedSlot + 1)), ix, y + 40, MenuKit.TEXT_2);
		MenuKit.text(context, this.textRenderer, MenuKit.fit(this.textRenderer, MenuKit.uiBold(inSlot == null ? "Empty" : EmoteCatalog.name(inSlot)), pw - 134),
				ix, y + 52, inSlot == null ? MenuKit.TEXT_2 : MenuKit.TEXT);
		if (inSlot != null) {
			button(context, ix, y + 68, buttonW, "Clear slot", mouseX, mouseY, () -> {
				EmoteCatalog.setSlot(selectedSlot, null);
				status = "Slot " + (selectedSlot + 1) + " cleared";
			});
		}
		button(context, ix, y + 92, buttonW, "Get more", mouseX, mouseY, () -> {
			Emotes.setPreview(null);
			net.veloclient.velo.client.gui.store.StoreScreen.showEmotes();
			this.client.setScreen(new net.veloclient.velo.client.gui.store.StoreScreen(this));
		});
		MenuKit.text(context, this.textRenderer, MenuKit.fit(this.textRenderer, MenuKit.ui(status), pw - 134), ix, y + 122, MenuKit.TEXT_2);

		// your emotes, then the ones to get
		int gy = y + 180;
		MenuKit.text(context, this.textRenderer, MenuKit.small("EMOTES"), px, gy - 14, MenuKit.TEXT_2);
		list = net.veloclient.velo.client.gui.widget.VeloScrollRegion.manual(list, px, gy, pw, contentBottom() - gy);
		int columns = list.columnsFor(TILE_MIN, TILE_GAP);
		tile = (list.viewportWidth() - (columns - 1) * TILE_GAP) / columns;
		List<EmoteCatalog.EmoteType> all = new ArrayList<>();
		for (var t : EmoteCatalog.catalog()) {
			if (EmoteCatalog.owns(t.id())) {
				all.add(t);
			}
		}
		for (var t : EmoteCatalog.catalog()) {
			if (!EmoteCatalog.owns(t.id()) && t.inStore()) {
				all.add(t);
			}
		}
		int rows = (all.size() + columns - 1) / columns;
		int contentH = rows * (tile + 14 + TILE_GAP) - TILE_GAP;
		int scroll = list.manualOffset(contentH);
		context.enableScissor(px, gy, px + pw, contentBottom());
		for (int i = 0; i < all.size(); i++) {
			var t = all.get(i);
			int tx = px + (i % columns) * (tile + TILE_GAP);
			int ty = gy + (i / columns) * (tile + 14 + TILE_GAP) - scroll;
			if (ty + tile + 14 < gy || ty > contentBottom()) {
				continue;
			}
			drawTile(context, t, tx, ty, mouseX, mouseY, gy);
		}
		context.disableScissor();
		list.manualScrollbar(context, contentH);
		if (all.isEmpty()) {
			MenuKit.text(context, this.textRenderer, MenuKit.ui("No emotes yet - get some in the Store."), px, gy + 4, MenuKit.TEXT_2);
		}
	}

	private void drawWheel(DrawContext context, int cx, int cy, int mouseX, int mouseY) {
		float inner = 22f;
		float outer = 62f;
		float sweep = 360f / EmoteCatalog.SLOTS;
		int accent = MenuKit.accent();
		double dx = mouseX - cx;
		double dy = mouseY - cy;
		double dist = Math.sqrt(dx * dx + dy * dy);
		int hover = -1;
		if (dist > inner && dist < outer + 4) {
			double deg = (Math.toDegrees(Math.atan2(dx, -dy)) + 360 + sweep / 2) % 360;
			hover = (int) (deg / sweep);
		}
		for (int i = 0; i < EmoteCatalog.SLOTS; i++) {
			// glass segments; the picked slot in the accent (its text turns dark/light to stay readable)
			int fill = i == selectedSlot ? accent : i == hover ? 0x38FFFFFF : 0x1CFFFFFF;
			VeloDraw.strokeArc(context, cx, cy, (inner + outer) / 2f, outer - inner, i * sweep - sweep / 2f + 1.5f, sweep - 3f, fill);
			double a = Math.toRadians(i * sweep - 90);
			int lx = Math.round(cx + (float) Math.cos(a) * (inner + outer) / 2f);
			int ly = Math.round(cy + (float) Math.sin(a) * (inner + outer) / 2f);
			String id = EmoteCatalog.slot(i);
			String label = id == null ? String.valueOf(i + 1) : shortName(EmoteCatalog.name(id));
			int w = this.textRenderer.getWidth(label);
			int labelColor = i == selectedSlot ? MenuKit.onAccent() : id == null ? 0x80FFFFFF : 0xFFFFFFFF;
			MenuKit.text(context, this.textRenderer, MenuKit.uiBold(label), lx - MenuKit.width(this.textRenderer, MenuKit.uiBold(label)) / 2, ly - 4, labelColor);
		}
		VeloDraw.fillCircle(context, (float) cx, cy, inner - 3f, 0x33000000);
		net.minecraft.text.Text key = MenuKit.uiBold("B");
		MenuKit.text(context, this.textRenderer, key, cx - MenuKit.width(this.textRenderer, key) / 2, cy - 4, 0xFFFFFFFF);
		for (int i = 0; i < EmoteCatalog.SLOTS; i++) {
			int slot = i;
			double a = Math.toRadians(i * sweep - 90);
			int hx = Math.round(cx + (float) Math.cos(a) * (inner + outer) / 2f) - 16;
			int hy = Math.round(cy + (float) Math.sin(a) * (inner + outer) / 2f) - 12;
			hits.add(new Hit(hx, hy, 32, 24, () -> {
				selectedSlot = slot;
				String id = EmoteCatalog.slot(slot);
				if (id != null) {
					preview(id);
				}
			}));
		}
	}

	private static String shortName(String name) {
		return name.length() <= 7 ? name : name.substring(0, 6) + "…";
	}

	private void drawTile(DrawContext context, EmoteCatalog.EmoteType t, int x, int y, int mouseX, int mouseY, int clipTop) {
		boolean owned = EmoteCatalog.owns(t.id());
		boolean hovered = mouseX >= x && mouseX < x + tile && mouseY >= y && mouseY < y + tile + 14 && mouseY >= clipTop;
		boolean active = t.id().equals(previewing);
		int slot = EmoteCatalog.slotOf(t.id());
		VeloDraw.fillRounded(context, x, y, tile, tile, 10, active ? 0x2EFFFFFF : hovered ? 0x22FFFFFF : 0x12FFFFFF);
		if (active) {
			VeloDraw.strokeRounded(context, x, y, tile, tile, 10, MenuKit.accent());
		}
		EmoteStage.draw(context, t, t.id(), x + 3, y + 3, x + tile - 3, y + tile - 2, hovered || active);
		if (slot >= 0 && owned) {
			VeloDraw.fillRounded(context, x + 4, y + 4, 13, 13, 6.5f, MenuKit.accent());
			net.minecraft.text.Text n = MenuKit.uiBold(String.valueOf(slot + 1));
			MenuKit.text(context, this.textRenderer, n, x + 4 + (13 - MenuKit.width(this.textRenderer, n)) / 2, y + 7, MenuKit.onAccent());
		}
		if (!owned) {
			VeloDraw.fillRounded(context, x, y, tile, tile, 8, 0x66000000);
			net.veloclient.velo.client.gui.widget.StoreCard.priceTag(context, this.textRenderer, EmoteCatalog.ITEM_PREFIX + t.id(), x + tile - 3, y + tile - 15);
		}
		// a long name is set a little smaller, never cut
		net.minecraft.text.Text name = MenuKit.ui(t.name());
		int nameW = this.textRenderer.getWidth(name);
		float fit = Math.min(1f, tile / (float) Math.max(1, nameW));
		context.getMatrices().pushMatrix();
		context.getMatrices().translate(x + (tile - nameW * fit) / 2f, y + tile + 3);
		context.getMatrices().scale(fit, fit);
		context.drawTextWithShadow(this.textRenderer, name, 0, 0, owned ? 0xFFE8E8F0 : 0xFF8A8A95);
		context.getMatrices().popMatrix();
		int top = Math.max(y, clipTop);
		hits.add(new Hit(x, top, tile, Math.max(0, y + tile + 14 - top), () -> {
			if (!owned) {
				Emotes.setPreview(null);
				this.client.setScreen(new net.veloclient.velo.client.gui.store.EmoteDetailScreen(this, t));
				return;
			}
			preview(t.id());
			EmoteCatalog.setSlot(selectedSlot, t.id());
			status = t.name() + " is on slot " + (selectedSlot + 1);
		}));
	}

	private void button(DrawContext context, int x, int y, int w, String label, int mouseX, int mouseY, Runnable action) {
		boolean hovered = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + 18;
		VeloDraw.fillRounded(context, x, y, w, 18, 9, hovered ? 0x2EFFFFFF : 0x16FFFFFF);
		MenuKit.text(context, this.textRenderer, MenuKit.ui(label), x + (w - this.textRenderer.getWidth(MenuKit.ui(label))) / 2, y + 5,
				hovered ? MenuKit.TEXT : MenuKit.TEXT_2);
		hits.add(new Hit(x, y, w, 18, action));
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
		if (mouseX >= panelX() && list != null) {
			list.wheel(vertical);   // anywhere over the panel, as before
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
	}
}
