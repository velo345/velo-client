package net.veloclient.velo.dev.pets;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.veloclient.velo.client.gui.CapeEquipScreen;
import net.veloclient.velo.client.gui.title.MenuKit;
import net.veloclient.velo.client.gui.widget.VeloDraw;
import net.veloclient.velo.client.gui.widget.VeloUi;
import net.veloclient.velo.client.gui.window.VeloWindow;

import java.util.ArrayList;
import java.util.List;

/**
 * Locker > Pets (dev build): pick the pet that follows you. The pick is saved where the dev launcher's Locker reads it
 * and goes into the look you have on, like every other slot. The size is right here (a slider pinned under the pets,
 * the Pets module's own "Size" value); tricks and hit reactions are the module's.
 */
public final class PetsLockerScreen extends VeloWindow implements net.veloclient.velo.client.gui.window.MenuPage {

	@Override
	public String railId() {
		return "skins";
	}


	private static final int TILE = 64;
	private static final int TILE_GAP = 8;
	/** The size block pinned under the pets: its small heading and one slider row (like the Wings tab's settings). */
	private static final int SETTINGS_H = 16 + 20;

	/** This tab's index in the Locker (set when it registers). */
	static int tabIndex = -1;

	private record Hit(int x, int y, int w, int h, Runnable action) {
		boolean contains(double mx, double my) {
			return mx >= x && mx < x + w && my >= y && my < y + h;
		}
	}

	private final List<Hit> hits = new ArrayList<>();
	/** The pet on the stage ("" = none). */
	private String selected;
	private String status = "";
	/** The pets list: wheel, a draggable scrollbar (it had none, only the wheel) and eased scrolling. */
	private net.veloclient.velo.client.gui.widget.VeloScrollRegion list;

	/** The size last saved: the profile is written only when it changed. */
	private double savedSize;

	public PetsLockerScreen(Screen parent) {
		super(Text.literal("Locker"), 940, 580);
		returnTo(parent);
		selected = PetsModule.pet();
		savedSize = PetsModule.size();
	}

	/** Adds the Pets tab to the Locker. */
	public static void register() {
		// Pets in the Store: their own tab, every card a turntable preview.
		net.veloclient.velo.client.gui.store.StoreScreen.registerPage("Pets", null, (store, w, h) -> {
			java.util.List<net.minecraft.client.gui.widget.ClickableWidget> cards = new ArrayList<>();
			for (var item : PetStore.shown()) {
				cards.add(new VeloPetCard(w, h, item, () -> MinecraftClient.getInstance().setScreen(new PetDetailScreen(store, item))));
			}
			return cards;
		});
		tabIndex = CapeEquipScreen.registerTab(new CapeEquipScreen.ExtraTab("Pets", "PET", "paw",
				() -> PetsModule.pet().isEmpty() ? "None" : PetsModule.PETS.getOrDefault(PetsModule.pet(), "None"), PetsLockerScreen::new));
	}

	@Override
	protected String[] headerTabs() {
		// the kinds are the cards above the catalog (launcher layout)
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
		// right of the kinds column, like every other Locker tab (it sat under the kinds and overlapped them)
		stageX();
		return CapeEquipScreen.rightX();
	}

	/** Top of the pinned size block (the pets scroll above it). */
	private int settingsTop() {
		// inside the catalog panel's padding: the slider's track sits 2.5 px above its bottom, so the block goes 2 px
		// lower for the track to keep the same inset from the panel's edge as on the left and right
		stageX();
		return contentBottom() - (CapeEquipScreen.rightTop() - contentY()) - SETTINGS_H + 2;
	}

	@Override
	protected boolean hasStage() {
		return true;
	}

	@Override
	protected void layoutContent() {
		this.clearChildren();
		int px = panelX();
		int pw = CapeEquipScreen.rightW();
		addDrawableChild(new net.veloclient.velo.client.gui.widget.VeloSlider(px, settingsTop() + 16, pw, 20, "Size", PetsModule.SIZE_MIN,
				PetsModule.SIZE_MAX, PetsModule::size, PetsModule::setSize, PetsModule::snapSize, PetsModule::sizeLabel));
		Text reset = Text.literal("Reset");
		int resetW = this.textRenderer.getWidth(reset) + 20;
		addDrawableChild(new net.veloclient.velo.client.gui.widget.VeloButton(px + pw - resetW, settingsTop() - 2, resetW, 14, reset,
				b -> {
					PetsModule.setSize(1.0);
					saveSize();
				}));
	}

	/** Saves the size into the profile (with the module's other settings) once it changed: on letting go of the slider. */
	private void saveSize() {
		if (PetsModule.size() != savedSize) {
			savedSize = PetsModule.size();
			net.veloclient.velo.client.profile.VeloProfileStore.saveActive();
		}
	}

	@Override
	public boolean mouseReleased(Click click) {
		boolean handled = super.mouseReleased(click);
		saveSize();
		return handled;
	}

	@Override
	public void removed() {
		saveSize();
		super.removed();
	}

	/** The tile pictures are 512 px renders (they were 256 px with the pet small in the frame). */
	private static final int THUMB = 512;

	private static Identifier thumb(String id) {
		// from the Velo server (RemoteAssets): null - an empty tile - while it downloads. Sampled smoothly: a rendered
		// picture drawn far smaller than its 512 px, where nearest sampling skipped most of its pixels.
		return net.veloclient.velo.client.cosmetics.RemoteAssets.texture("textures/pets/thumb/" + id + ".png", true);
	}

	private static String name(String id) {
		return id.isEmpty() ? "None" : PetsModule.PETS.getOrDefault(id, id);
	}

	@Override
	protected void renderContentLayer(DrawContext context, int mouseX, int mouseY, float delta) {
		hits.clear();
		CapeEquipScreen.drawSlots(context, this.textRenderer, contentX(), contentY(), tabIndex, mouseX, mouseY);
		CapeEquipScreen.drawLoadouts(context, this.textRenderer, contentX(), contentY(), contentBottom(), mouseX, mouseY);
		renderStage(context, hoveredId != null ? hoveredId : selected);
		hoveredId = null;

		// Launcher layout: the heading and the pets right under the kind cards. One click wears a pet (or puts it away
		// when it's the one you have out), a pet you don't own opens its Store page - no buttons.
		int px = panelX();
		int pw = CapeEquipScreen.rightW();
		int y = CapeEquipScreen.rightTop();
		long owned = PetsModule.PETS.keySet().stream().filter(PetsModule::owns).count();
		Text heading = MenuKit.display("Pets");
		MenuKit.text(context, this.textRenderer, heading, px, y + 1, MenuKit.TEXT);
		MenuKit.text(context, this.textRenderer, MenuKit.small(owned + " OWNED"), px + this.textRenderer.getWidth(heading) + 8, y + 4, MenuKit.TEXT_3);
		String hint = status.isEmpty() ? "Tricks: the Pets module" : status;
		Text hintText = MenuKit.ui(hint);
		MenuKit.text(context, this.textRenderer, MenuKit.fit(this.textRenderer, hintText, pw / 2), px + pw - Math.min(pw / 2, this.textRenderer.getWidth(hintText)),
				y + 2, MenuKit.TEXT_3);
		renderGrid(context, px, pw, y + 20, mouseX, mouseY);
		MenuKit.text(context, this.textRenderer, MenuKit.small("HOW BIG YOUR PET IS"), px, settingsTop() + 1, MenuKit.TEXT_3);
	}

	/** One click: wear it (or put it away if it's out), or its Store page when you don't have it yet. */
	private void pick(String id) {
		selected = id;
		if (!id.isEmpty() && !PetsModule.owns(id)) {
			PetStore.item(id).ifPresent(item -> MinecraftClient.getInstance().setScreen(new PetDetailScreen(this, item)));
			return;
		}
		if (id.equals(PetsModule.pet()) && !id.isEmpty()) {
			PetsModule.setPet("");
			status = name(id) + " put away";
		} else {
			PetsModule.setPet(id);
			status = id.isEmpty() ? "Pet put away" : name(id) + " follows you now";
		}
	}

	private void renderStage(DrawContext context, String selected) {
		int x = stageX();
		int y = contentY();
		int w = CapeEquipScreen.showcaseW();
		int h = CapeEquipScreen.stageBottom() - y;
		VeloDraw.fillRounded(context, x, y, w, h, 8, 0xFF100D0D);
		VeloDraw.strokeRounded(context, x, y, w, h, 8, 0x10FFFFFF);
		if (selected.isEmpty()) {
			String line = "No pet";
			String hint = "Pick one on the right";
			MenuKit.icon(context, "paw", x + w / 2 - 12, y + h / 2 - 30, 24, MenuKit.TEXT_3);
			MenuKit.text(context, this.textRenderer, MenuKit.uiBold(line), x + (w - this.textRenderer.getWidth(MenuKit.uiBold(line))) / 2, y + h / 2 + 2, MenuKit.TEXT_2);
			MenuKit.text(context, this.textRenderer, MenuKit.ui(hint), x + (w - this.textRenderer.getWidth(MenuKit.ui(hint))) / 2, y + h / 2 + 14, MenuKit.TEXT_3);
			return;
		}
		// Drawn at the pet's size (the slider on the right): the largest size fills the stage, so you see it grow and shrink.
		int full = Math.min(w - 20, h - 40);
		shownSize += (float) (PetsModule.size() - shownSize) * 0.25f;
		int size = Math.round(full * shownSize / (float) PetsModule.SIZE_MAX);
		int floor = y + (h + full) / 2 - 8;   // it stands on the same spot at every size
		// The turntable once its sheet is in (the still picture until then). The sheet's frames have their own lit
		// background: its square edges fade into the stage, so a smaller pet doesn't sit in a visible box.
		int fx = x + (w - size) / 2;
		int fy = floor - size;
		if (PetPreviews.draw(context, selected, fx, fy, size, true)) {
			int ring = Math.max(4, size / 4);
			for (int i = 0; i < ring; i++) {
				float k = 1f - i / (float) ring;
				VeloDraw.strokeRect(context, fx + i, fy + i, size - 2 * i, size - 2 * i, VeloUi.withAlpha(0xFF100D0D, Math.round(255 * k * k)));
			}
		} else {
			Identifier picture = thumb(selected);
			if (picture != null) {
				MenuKit.texture(context, picture, fx, fy, size, THUMB);
			}
		}
		String label = name(selected);
		MenuKit.text(context, this.textRenderer, MenuKit.uiBold(label), x + (w - this.textRenderer.getWidth(MenuKit.uiBold(label))) / 2, y + h - 22, MenuKit.TEXT);
	}

	/** The size the stage shows, easing after the slider. */
	private float shownSize = (float) PetsModule.size();

	/** The pet under the mouse: shown on the stage while hovered (launcher behaviour). */
	private String hoveredId;

	private void renderGrid(DrawContext context, int px, int pw, int gy, int mouseX, int mouseY) {
		List<String> ids = new ArrayList<>();
		ids.add("");
		ids.addAll(PetsModule.PETS.keySet());
		int bottom = settingsTop() - 10;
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
		boolean worn = id.equals(PetsModule.pet());
		int accent = MenuKit.accent();
		VeloDraw.fillRounded(context, x, y, TILE, TILE, 8, active ? VeloUi.withAlpha(accent, 0x40) : hovered ? 0xFF1E1E26 : 0xFF15151B);
		if (id.isEmpty()) {
			MenuKit.icon(context, "close", x + TILE / 2 - 9, y + TILE / 2 - 9, 18, MenuKit.TEXT_3);
		} else {
			Identifier picture = thumb(id);
			if (picture != null) {
				MenuKit.texture(context, picture, x + 2, y + 2, TILE - 4, THUMB);
			}
		}
		VeloDraw.strokeRounded(context, x, y, TILE, TILE, 8, active ? VeloUi.withAlpha(accent, 0xC0) : 0x17FFFFFF);
		if (worn) {
			VeloDraw.fillCircle(context, x + 8f, y + 8f, 3f, MenuKit.GREEN);
		}
		if (!id.isEmpty() && !PetsModule.owns(id)) {
			// Not yours yet: dimmed, with what it costs.
			VeloDraw.fillRounded(context, x, y, TILE, TILE, 8, 0x8C0B0B10);
			int price = PetStore.item(id).map(PetStore::price).orElse(0);
			String cost = price > 0 ? net.veloclient.velo.client.gui.widget.VeloUi.trim(String.format(java.util.Locale.ROOT, "%,d", price), TILE) : "Store";
			int cw = this.textRenderer.getWidth(cost) + 8;
			VeloDraw.fillRounded(context, x + (TILE - cw) / 2, y + TILE - 14, cw, 11, 4, 0xE0101016);
			context.drawTextWithShadow(this.textRenderer, cost, x + (TILE - cw) / 2 + 4, y + TILE - 12, 0xFFF4C542);
		}
		String label = MenuKit.fit(this.textRenderer, MenuKit.ui(name(id)), TILE).getString();
		context.drawTextWithShadow(this.textRenderer, label, x + (TILE - this.textRenderer.getWidth(label)) / 2, y + TILE + 3, 0xFFE8E8F0);
		int top = Math.max(y, clipTop);
		int end = Math.min(y + TILE + 14, clipBottom);
		hits.add(new Hit(x, top, TILE, Math.max(0, end - top), () -> pick(id)));
	}

	private void button(DrawContext context, int x, int y, int w, String label, int mouseX, int mouseY, Runnable action) {
		boolean hovered = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + 18;
		VeloDraw.fillRounded(context, x, y, w, 18, 6, hovered ? 0x1AFFFFFF : 0x0DFFFFFF);
		VeloDraw.strokeRounded(context, x, y, w, 18, 6, hovered ? 0x38FFFFFF : 0x17FFFFFF);
		MenuKit.text(context, this.textRenderer, MenuKit.ui(label), x + (w - this.textRenderer.getWidth(MenuKit.ui(label))) / 2, y + 5,
				hovered ? MenuKit.TEXT : MenuKit.TEXT_2);
		hits.add(new Hit(x, y, w, 18, action));
	}

	@Override
	public boolean mouseClicked(Click click, boolean doubled) {
		// the list's scrollbar first: it sits beside the tiles, never under one
		if (click.button() == 0 && net.veloclient.velo.client.gui.widget.VeloScrollRegion.pressScrollbar(this, click.x(), click.y())) {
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
