package net.veloclient.velo.client.gui;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.veloclient.velo.client.gui.title.MenuKit;
import net.veloclient.velo.client.gui.widget.VeloAnim;
import net.veloclient.velo.client.gui.widget.VeloDraw;
import net.veloclient.velo.client.gui.widget.VeloStyle;
import net.veloclient.velo.client.gui.widget.VeloUi;
import net.veloclient.velo.client.gui.window.VeloWindow;
import net.veloclient.velo.client.skins.SkinLibrary;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;

/**
 * Manage and switch skins in game (Options > Skin Customization > Velo Skins): every saved skin as a
 * card, equip with one click (uploads it to your Minecraft account), add from a username/UUID or a
 * PNG. Same library as the launcher's profile page.
 */
public final class VeloSkinsScreen extends VeloWindow implements net.veloclient.velo.client.gui.window.MenuPage {

	@Override
	protected boolean sceneLayout() {
		return true; // on the title screen the whole Locker is the windowless title layout, never one tab in a window
	}

	@Override
	public String railId() {
		return "skins";
	}


	private static final Map<String, Identifier> TEXTURES = new HashMap<>();
	private static final int CARD_H = 108;
	private static final int CARD_GAP = 8;

	private final List<VeloUi.Hit> hits = new ArrayList<>();
	private TextFieldWidget playerBox;
	private String status = "";
	private boolean busy;
	/** The skins list: wheel, a draggable scrollbar (it had none, only the wheel) and eased scrolling. */
	private net.veloclient.velo.client.gui.widget.VeloScrollRegion list;
/** The last clicked skin that isn't on the account yet (render thread only, like the rest of these). */
	private static SkinLibrary.Skin wanted;
	/** The skin being uploaded (or waiting for its turn). */
	private static boolean uploading;
	private static long uploadedAt;
	private static String applyNote = "";
	/** What you wore before the clicks, to go back to when an upload fails. */
	private static Identifier keptTexture;
	private static boolean keptSlim;
	/** Mojang rate-limits skin changes: clicks in between only replace the skin that is next. */
	private static final long UPLOAD_GAP_MS = 6000;
	private net.minecraft.client.gui.widget.ClickableWidget preview;

	public VeloSkinsScreen(Screen parent) {
		super(Text.literal("Locker"), 940, 580);
		returnTo(parent);
		onClosed(net.veloclient.velo.client.skins.SkinTryOn::clear);
	}

	// The Locker's Skin tab: the other tabs are CapeEquipScreen.

	@Override
	protected String[] headerTabs() {
		// kinds are the cards above the catalog (launcher layout)
		return new String[0];
	}

	@Override
	protected int headerTab() {
		return 0;
	}

	@Override
	protected void selectHeaderTab(int index) {
		if (index != 0) {
			net.veloclient.velo.client.skins.SkinTryOn.clear();
			this.client.setScreen(CapeEquipScreen.open(returnScreen(), index));
		}
	}

	private int showcaseX() {
		CapeEquipScreen.frame(contentX(), contentY(), contentWidth(), contentBottom());
		return CapeEquipScreen.stageX();
	}

	private int gridX() {
		showcaseX();
		return CapeEquipScreen.rightX();
	}

	private int gridW() {
		gridX();
		return CapeEquipScreen.rightW();
	}

	/** The toolbar under the heading: username box, Add, then arms + Import PNG on the right. */
	private int toolbarY() {
		CapeEquipScreen.frame(contentX(), contentY(), contentWidth(), contentBottom());
		return CapeEquipScreen.rightTop() + 22;
	}

	private int fieldWidth() {
		return gridW();
	}

	@Override
	public int stageFloor() {
		return CapeEquipScreen.stageBottom() - 30;
	}

	@Override
	protected boolean hasStage() {
		return true;
	}

	@Override
	protected void layoutContent() {
		this.clearChildren();
		String previous = playerBox != null ? playerBox.getText() : "";
		playerBox = new TextFieldWidget(this.textRenderer, gridX() + 22, toolbarY() + 8, fieldWidth() - 72, 12, Text.literal("Player"));
		playerBox.setPlaceholder(net.veloclient.velo.client.gui.widget.VeloUi.placeholder("Name or UUID"));
		playerBox.setDrawsBackground(false);
		playerBox.setText(previous);
		addDrawableChild(playerBox);
		int x = showcaseX() + 6;
		int y = contentY() + 6;
		int w = CapeEquipScreen.showcaseW() - 12;
		int h = CapeEquipScreen.stageBottom() - contentY() - 12;
		// Only where the real player can't stand on the stage: you, drawn.
		preview = new net.veloclient.velo.client.gui.widget.EntityPreviewWidget(x, y, w, h).noStage().zoom(1.35f).spin(0f, 20f);
		addDrawableChild(preview);
	}

	@Override
	protected boolean sceneStandsPlayer() {
		return liveStage();
	}

	/** One click: the skin is on you at once and goes to your account. Fast clicking uploads only the last one. */
	private static void apply(SkinLibrary.Skin skin) {
		Identifier tex = texture(skin);
		if (tex == null) {
			applyNote = "Couldn't read " + skin.name();
			return;
		}
		if (!uploading) {
			keptTexture = net.veloclient.velo.client.skins.SkinTryOn.equippedTexture();
			keptSlim = net.veloclient.velo.client.skins.SkinTryOn.equippedSlim();
		}
		net.veloclient.velo.client.skins.SkinTryOn.setEquipped(tex, skin.slim());
		wanted = skin;
		applyNote = "Applying " + skin.name() + "...";
		if (!uploading) {
			uploadNext();
		}
	}

	private static void uploadNext() {
		SkinLibrary.Skin next = wanted;
		if (next == null || next.id().equals(SkinLibrary.equippedId())) {
			wanted = null;
			uploading = false;
			applyNote = "";
			return;
		}
		uploading = true;
		long wait = uploadedAt + UPLOAD_GAP_MS - System.currentTimeMillis();
		if (wait > 0) {
			java.util.concurrent.CompletableFuture.delayedExecutor(wait, java.util.concurrent.TimeUnit.MILLISECONDS)
					.execute(() -> MinecraftClient.getInstance().execute(VeloSkinsScreen::uploadNext));
			return;
		}
		wanted = null;
		uploadedAt = System.currentTimeMillis();
		Executors.newVirtualThreadPerTaskExecutor().submit(() -> {
			String failed = null;
			try {
				upload(next);
			} catch (Exception e) {
				failed = e.getMessage() == null ? "Something went wrong" : e.getMessage();
			}
			String error = failed;
			MinecraftClient.getInstance().execute(() -> uploaded(next, error));
		});
	}

	private static void uploaded(SkinLibrary.Skin skin, String error) {
		if (error == null) {
			keptTexture = texture(skin);
			keptSlim = skin.slim();
		}
		if (wanted != null) {
			// clicked on meanwhile: keep showing that one while it waits for its turn
			net.veloclient.velo.client.skins.SkinTryOn.setEquipped(texture(wanted), wanted.slim());
			uploadNext();
			return;
		}
		uploading = false;
		if (error == null) {
			applyNote = "Skin changed - others see it once you rejoin.";
		} else {
			net.veloclient.velo.client.skins.SkinTryOn.setEquipped(keptTexture, keptSlim);
			applyNote = error;
		}
	}

	/** Dev-only (screenshot tour): wears the Locker's equipped skin on your own player, like after equipping it. */
	public static void wearEquippedForTour() {
		String id = SkinLibrary.equippedId();
		SkinLibrary.all().stream().filter(skin -> skin.id().equals(id)).findFirst()
				.ifPresent(skin -> net.veloclient.velo.client.skins.SkinTryOn.setEquipped(texture(skin), skin.slim()));
	}

	private static Identifier texture(SkinLibrary.Skin skin) {
		return TEXTURES.computeIfAbsent(skin.id(), id -> {
			try (var in = Files.newInputStream(SkinLibrary.png(skin))) {
				NativeImage image = modernize(NativeImage.read(in));
				Identifier tex = Identifier.of("velo-client", "skin_" + id);
				MinecraftClient.getInstance().getTextureManager().registerTexture(tex, new NativeImageBackedTexture(() -> "skin " + id, image));
				return tex;
			} catch (Exception e) {
				return null;
			}
		});
	}

	/**
	 * Loads a skin the way vanilla does: an old 64x32 skin becomes the 64x64 layout (mirrored left limbs, see-through hat
	 * if it was fully opaque), and the base layer is made fully opaque - skins with half-transparent pixels there
	 * otherwise render patchy, as if the shading were off.
	 */
	private static NativeImage modernize(NativeImage source) {
		NativeImage image = source.getHeight() == 32 ? upgrade(source) : source;
		if (image.getWidth() == 64 && image.getHeight() == 64) {
			opaque(image, 0, 0, 32, 16);
			opaque(image, 0, 16, 64, 32);
			opaque(image, 16, 48, 48, 64);
		}
		return image;
	}

	private static void opaque(NativeImage image, int x1, int y1, int x2, int y2) {
		for (int y = y1; y < y2; y++) {
			for (int x = x1; x < x2; x++) {
				image.setColorArgb(x, y, image.getColorArgb(x, y) | 0xFF000000);
			}
		}
	}

	private static NativeImage upgrade(NativeImage source) {
		NativeImage image = new NativeImage(64, 64, true);
		for (int y = 0; y < 32; y++) {
			for (int x = 0; x < 64; x++) {
				image.setColorArgb(x, y, source.getColorArgb(x, y));
			}
		}
		source.close();
		copy(image, 4, 16, 16, 32, 4, 4);
		copy(image, 8, 16, 16, 32, 4, 4);
		copy(image, 0, 20, 24, 32, 4, 12);
		copy(image, 4, 20, 16, 32, 4, 12);
		copy(image, 8, 20, 8, 32, 4, 12);
		copy(image, 12, 20, 16, 32, 4, 12);
		copy(image, 44, 16, -8, 32, 4, 4);
		copy(image, 48, 16, -8, 32, 4, 4);
		copy(image, 40, 20, 0, 32, 4, 12);
		copy(image, 44, 20, -8, 32, 4, 12);
		copy(image, 48, 20, -16, 32, 4, 12);
		copy(image, 52, 20, -8, 32, 4, 12);
		boolean hatHasAlpha = false;
		for (int y = 0; y < 16 && !hatHasAlpha; y++) {
			for (int x = 32; x < 64; x++) {
				if ((image.getColorArgb(x, y) >>> 24) < 128) {
					hatHasAlpha = true;
					break;
				}
			}
		}
		if (!hatHasAlpha) {
			for (int y = 0; y < 16; y++) {
				for (int x = 32; x < 64; x++) {
					image.setColorArgb(x, y, 0);
				}
			}
		}
		return image;
	}

	/** Horizontally mirrored copy of a w x h block, offset by (dx, dy). */
	private static void copy(NativeImage image, int x, int y, int dx, int dy, int w, int h) {
		for (int j = 0; j < h; j++) {
			for (int i = 0; i < w; i++) {
				image.setColorArgb(x + dx + (w - 1 - i), y + dy + j, image.getColorArgb(x + i, y + j));
			}
		}
	}

	@Override
	protected void renderContentLayer(DrawContext context, int mouseX, int mouseY, float delta) {
		hits.clear();
		float push = panelPush();
		CapeEquipScreen.drawSlots(context, this.textRenderer, contentX(), contentY(), 0, mouseX, mouseY);
		CapeEquipScreen.drawLoadouts(context, this.textRenderer, contentX(), contentY(), contentBottom(), mouseX, mouseY);
		context.getMatrices().pushMatrix();
		context.getMatrices().translate(-push, 0f);
		renderGrid(context, mouseX, mouseY);
		context.getMatrices().popMatrix();
		if (preview != null) {
			((net.veloclient.velo.client.gui.widget.EntityPreviewWidget) preview).show(!liveStage());
		}
		CapeEquipScreen.drawArmorToggle(context, this.textRenderer, mouseX, mouseY);
	}

	/** Heading, toolbar and the skin cards. */
	private void renderGrid(DrawContext context, int mouseX, int mouseY) {
		int x = gridX();
		int width = gridW();
		List<SkinLibrary.Skin> library = SkinLibrary.all();
		Text heading = MenuKit.display("Skins");
		MenuKit.text(context, this.textRenderer, heading, x, CapeEquipScreen.rightTop() + 1, MenuKit.TEXT);
		// Toolbar: the username box with Add inside it, then Import PNG on its own line.
		int ty = toolbarY();
		int fw = fieldWidth();
		boolean focused = playerBox != null && playerBox.isFocused();
		VeloStyle.drawInputField(context, x, ty, fw, 24, focused, MenuKit.inside(mouseX, mouseY, x, ty, fw, 24));
		MenuKit.icon(context, "friends", x + 7, ty + 7, 10, MenuKit.TEXT_3);
		boolean addHover = MenuKit.inside(mouseX, mouseY, x + fw - 43, ty + 3, 40, 18);
		VeloDraw.fillRounded(context, x + fw - 43, ty + 3, 40, 18, 6, addHover ? 0xFFFFFFFF : 0xFFF5F6F9);
		Text add = MenuKit.uiBold("Add");
		MenuKit.text(context, this.textRenderer, add, x + fw - 23 - this.textRenderer.getWidth(add) / 2, ty + 8, 0xFF16171A);
		hits.add(new VeloUi.Hit(x + fw - 43, ty + 3, 40, 18, this::addPlayer));
		int ty2 = ty + 28;
		hits.add(button(context, x, ty2, width, "Import PNG", false, mouseX, mouseY, this::importPng));

		// Cards: "your account" first, then the library.
		List<SkinLibrary.Skin> skins = new ArrayList<>();
		skins.add(null);
		skins.addAll(library);
		String equipped = SkinLibrary.equippedId();
		int top = ty2 + 34;
		int bottom = contentBottom() - 16;
		list = net.veloclient.velo.client.gui.widget.VeloScrollRegion.manual(list, x, top, width, bottom - top);
		int columns = Math.max(2, (width + CARD_GAP) / (96 + CARD_GAP));
		int rows = (skins.size() + columns - 1) / columns;
		int contentH = rows * (CARD_H + CARD_GAP) - CARD_GAP;
		// the cards fill the row - and leave the scrollbar its strip once there's something to scroll
		int cardsW = contentH > bottom - top ? list.viewportWidth() : width;
		int cardW = (cardsW - (columns - 1) * CARD_GAP) / columns;
		int scroll = list.manualOffset(contentH);
		context.enableScissor(x, top, x + width, bottom);
		for (int i = 0; i < skins.size(); i++) {
			SkinLibrary.Skin skin = skins.get(i);
			int cx = x + (i % columns) * (cardW + CARD_GAP);
			int cy = top + (i / columns) * (CARD_H + CARD_GAP) - scroll;
			if (cy + CARD_H < top || cy > bottom) {
				continue;
			}
			boolean hovered = VeloUi.inside(mouseX, mouseY, cx, cy, cardW, CARD_H) && mouseY >= top && mouseY < bottom;
			boolean isEquipped = skin != null && skin.id().equals(equipped);
			boolean pending = skin != null && wanted != null && skin.id().equals(wanted.id());
			boolean selected = pending || wanted == null && isEquipped;
			float t = MenuKit.hover(skin == null ? "skin:current" : "skin:" + skin.id(), hovered);
			int edge = selected ? MenuKit.accent() : VeloAnim.lerpArgb(0x17FFFFFF, 0x38FFFFFF, t);
			VeloDraw.fillRounded(context, cx, cy, cardW, CARD_H, 9, net.veloclient.velo.client.gui.widget.VeloStyle.glassOr(VeloAnim.lerpArgb(0xFF18191B, 0xFF212225, t), VeloAnim.lerpArgb(0x12FFFFFF, 0x22FFFFFF, t)));
			if (selected && !net.veloclient.velo.client.gui.widget.VeloStyle.glass()) {
				VeloDraw.fillRounded(context, cx, cy, cardW, CARD_H, 9, VeloUi.withAlpha(MenuKit.accent(), 0x14));
			}
			VeloDraw.strokeRounded(context, cx, cy, cardW, CARD_H, 9, edge);
			// The skin, flat front view, on a soft stage.
			VeloDraw.fillRounded(context, cx + 6, cy + 6, cardW - 12, 82, 7, net.veloclient.velo.client.gui.widget.VeloStyle.glassOr(0xFF0E0E12, 0x1E000000));
			Identifier tex = skin == null ? net.veloclient.velo.client.gui.widget.SkinModelPreview.currentTexture() : texture(skin);
			boolean slim = skin == null ? net.veloclient.velo.client.gui.widget.SkinModelPreview.currentSlim() : skin.slim();
			if (tex != null) {
				drawFront(context, tex, slim, cx + cardW / 2 - 16, cy + 6 + 9 - Math.round(2 * t), 2);
			}
			String name = skin == null ? "Your account" : skin.name();
			MenuKit.text(context, this.textRenderer, MenuKit.fit(this.textRenderer, MenuKit.uiBold(name), cardW - 16), cx + 8, cy + 95, MenuKit.TEXT);
			if (isEquipped) {
				Text tag = MenuKit.small("EQUIPPED");
				int tw = this.textRenderer.getWidth(tag) + 10;
				VeloDraw.fillRounded(context, cx + cardW - tw - 10, cy + 12, tw, 12, 4, VeloUi.withAlpha(MenuKit.accent(), 0xD0));
				MenuKit.text(context, this.textRenderer, tag, cx + cardW - tw - 5, cy + 14, MenuKit.onAccent());
			}
			int ay = Math.max(cy, top);
			int ah = Math.min(cy + CARD_H, bottom) - ay;
			if (skin == null) {
				// Keep a copy of what your account wears, so you can switch back later.
				if (hovered) {
					hits.add(cornerBadge(context, cx + cardW - 26, cy + 12, "+", false, mouseX, mouseY, () -> {
						if (!busy) {
							saveCurrent();
						}
					}));
				}
				continue;
			}
			if (hovered && !isEquipped) {
				hits.add(cornerBadge(context, cx + cardW - 26, cy + 12, "x", true, mouseX, mouseY, () ->
						this.client.setScreen(new VeloConfirmScreen(this, "Delete \"" + skin.name() + "\"?",
								"It's removed from your skin library (your current Minecraft skin stays).", "Delete", () -> {
									try {
										SkinLibrary.delete(skin);
									} catch (Exception e) {
										status = "Couldn't delete: " + e.getMessage();
									}
								}))));
			}
			hits.add(new VeloUi.Hit(cx, ay, cardW, ah, () -> apply(skin)));
		}
		context.disableScissor();
		list.manualScrollbar(context, contentH);
		MenuKit.text(context, this.textRenderer, MenuKit.fit(this.textRenderer, MenuKit.ui(applyNote.isEmpty() ? status : applyNote), width), x, contentBottom() - 9, MenuKit.TEXT_3);
	}

	/** Round badge in a card's corner: + (save a copy) or × (delete). */
	private VeloUi.Hit cornerBadge(DrawContext context, int x, int y, String kind, boolean danger, int mouseX, int mouseY, Runnable action) {
		boolean hover = VeloUi.inside(mouseX, mouseY, x, y, 16, 16);
		VeloDraw.fillCircle(context, x + 8f, y + 8f, 8f, hover ? (danger ? 0xFFFF4D5A : MenuKit.accent()) : 0xE0202027);
		int ink = hover && !danger ? MenuKit.onAccent() : 0xFFFFFFFF;   // never a white sign on a white accent
		if (kind.equals("x")) {
			VeloDraw.cross(context, x + 8f, y + 8f, 4f, 1.2f, ink);
		} else {
			context.fill(x + 4, y + 7, x + 12, y + 9, ink);
			context.fill(x + 7, y + 4, x + 9, y + 12, ink);
		}
		return new VeloUi.Hit(x, y, 16, 16, action);
	}

	/** A 24px toolbar button (accent or quiet). */
	private VeloUi.Hit button(DrawContext context, int x, int y, int w, String label, boolean primary, int mouseX, int mouseY, Runnable action) {
		boolean hover = VeloUi.inside(mouseX, mouseY, x, y, w, 24);
		int fill = primary ? (hover ? 0xFFFFFFFF : 0xFFF5F6F9) : hover ? 0x1AFFFFFF : 0x0DFFFFFF;
		VeloDraw.fillRounded(context, x, y, w, 24, 7, fill);
		if (!primary) {
			VeloDraw.strokeRounded(context, x, y, w, 24, 7, hover ? 0x38FFFFFF : 0x17FFFFFF);
		}
		Text t = MenuKit.uiBold(label);
		MenuKit.text(context, this.textRenderer, t, x + (w - this.textRenderer.getWidth(t)) / 2, y + 8, primary ? 0xFF16171A : MenuKit.TEXT);
		return new VeloUi.Hit(x, y, w, 24, action);
	}

	/** Copies your current skin into the library (so you can switch back to it later). */
	private void saveCurrent() {
		busy = true;
		applyNote = "";
		status = "Saving your current skin...";
		//? if <26.1 {
		String name = MinecraftClient.getInstance().getSession().getUsername();
		//?} else {
		/*String name = net.minecraft.client.Minecraft.getInstance().getUser().getName();
		*///?}
		Executors.newVirtualThreadPerTaskExecutor().submit(() -> {
			try {
				SkinLibrary.Skin skin = SkinLibrary.addFromPlayer(name);
				done("Saved your current skin as \"" + skin.name() + "\".");
			} catch (Exception e) {
				done(e.getMessage());
			}
		});
	}

	/** Flat front view of a 64x64 skin texture at {@code scale} GUI px per skin pixel (16x32 skin px). */
	private static void drawFront(DrawContext context, Identifier tex, boolean slim, int x, int y, int scale) {
		int armW = slim ? 3 : 4;
		int texH = 64;
		part(context, tex, 8, 8, 8, 8, x + 4 * scale, y, scale, texH);
		part(context, tex, 20, 20, 8, 12, x + 4 * scale, y + 8 * scale, scale, texH);
		part(context, tex, 44, 20, armW, 12, x + (4 - armW) * scale, y + 8 * scale, scale, texH);
		part(context, tex, 4, 20, 4, 12, x + 4 * scale, y + 20 * scale, scale, texH);
		part(context, tex, 36, 52, armW, 12, x + 12 * scale, y + 8 * scale, scale, texH);
		part(context, tex, 20, 52, 4, 12, x + 8 * scale, y + 20 * scale, scale, texH);
		// Second layer (hat, jacket, sleeves, pants).
		part(context, tex, 40, 8, 8, 8, x + 4 * scale, y, scale, texH);
		part(context, tex, 20, 36, 8, 12, x + 4 * scale, y + 8 * scale, scale, texH);
		part(context, tex, 44, 36, armW, 12, x + (4 - armW) * scale, y + 8 * scale, scale, texH);
		part(context, tex, 52, 52, armW, 12, x + 12 * scale, y + 8 * scale, scale, texH);
		part(context, tex, 4, 36, 4, 12, x + 4 * scale, y + 20 * scale, scale, texH);
		part(context, tex, 4, 52, 4, 12, x + 8 * scale, y + 20 * scale, scale, texH);
	}

	private static void part(DrawContext context, Identifier tex, int u, int v, int w, int h, int x, int y, int scale, int texH) {
		context.drawTexture(RenderPipelines.GUI_TEXTURED, tex, x, y, (float) u, (float) v, w * scale, h * scale, w, h, 64, texH);
	}

	private void addPlayer() {
		applyNote = "";
		String query = playerBox.getText().trim();
		if (query.isEmpty() || busy) {
			status = "Type a username or UUID first.";
			return;
		}
		busy = true;
		status = "Looking up " + query + "...";
		Executors.newVirtualThreadPerTaskExecutor().submit(() -> {
			try {
				SkinLibrary.Skin skin = SkinLibrary.addFromPlayer(query);
				done("Added " + skin.name() + "'s skin.");
				MinecraftClient.getInstance().execute(() -> playerBox.setText(""));
			} catch (Exception e) {
				done(e.getMessage());
			}
		});
	}

	private void importPng() {
		Executors.newVirtualThreadPerTaskExecutor().submit(() -> {
			try {
				Path file = NativeFileDialog.pickPngFile("Choose a skin PNG (64x64)");
				if (file == null) {
					return;
				}
				String name = file.getFileName().toString().replaceFirst("\\.png$", "");
				byte[] png = Files.readAllBytes(file);
				SkinLibrary.Skin skin = SkinLibrary.addPng(name, png, slimArms(png));
				done("Added " + skin.name() + ".");
			} catch (Exception e) {
				done("Import failed: " + e.getMessage());
			}
		});
	}

	/** Slim arms leave the fourth column of the right arm empty, so the PNG says which model it is for. */
	private static boolean slimArms(byte[] png) {
		try (NativeImage image = NativeImage.read(new java.io.ByteArrayInputStream(png))) {
			return image.getWidth() == 64 && image.getHeight() == 64 && (image.getColorArgb(54, 20) >>> 24) == 0;
		} catch (java.io.IOException e) {
			return false; // addPng says what is wrong with the file
		}
	}

	/**
	 * Puts {@code skin} on your Minecraft account (blocking - call it off the render thread) and shows it on you right
	 * away; others see it once you rejoin. Used by this screen and by loadouts.
	 */
	public static void upload(SkinLibrary.Skin skin) throws Exception {
		String token = SkinLibrary.gameAccessToken();
		SkinLibrary.equip(skin, token);
		//? if <26.1 {
		var profileId = MinecraftClient.getInstance().getSession().getUuidOrNull();
		//?} else {
		/*var profileId = net.minecraft.client.Minecraft.getInstance().getUser().getProfileId();
		*///?}
		if (profileId != null) {
			PlayerHeads.update(profileId.toString(), Files.readAllBytes(SkinLibrary.png(skin)));
		}
		MinecraftClient.getInstance().execute(() -> {
			// Wear it right away: the server only sends your new profile when you rejoin.
			net.veloclient.velo.client.skins.SkinTryOn.setEquipped(texture(skin), skin.slim());
			net.veloclient.velo.client.gui.widget.SkinModelPreview.refreshCurrent();
		});
	}

	private void done(String message) {
		MinecraftClient.getInstance().execute(() -> {
			busy = false;
			status = message == null ? "Something went wrong" : message;
		});
	}

	@Override
	public boolean mouseClicked(Click click, boolean doubled) {
		// the list's scrollbar first: it sits beside the cards, never under one
		if (click.button() == net.veloclient.velo.client.util.Keys.MOUSE_LEFT && net.veloclient.velo.client.gui.widget.VeloScrollRegion.pressScrollbar(this, click.x(), click.y())) {
			return true;
		}
		if (CapeEquipScreen.loadoutClick(click.x(), click.y(), click.button(), contentX(), contentY(), contentBottom())) {
			return true;
		}
		int slot = CapeEquipScreen.slotAt((int) click.x(), (int) click.y(), contentX(), contentY());
		if (slot > 0) {
			selectHeaderTab(slot);
			return true;
		}
		for (VeloUi.Hit hit : List.copyOf(hits)) {
			if (hit.contains(click.x(), click.y())) {
				hit.action().run();
				return true;
			}
		}
		return super.mouseClicked(click, doubled);
	}

	@Override
	public boolean keyPressed(net.minecraft.client.input.KeyInput input) {
		if (playerBox != null && playerBox.isFocused() && (input.key() == net.veloclient.velo.client.util.Keys.ENTER
				|| input.key() == net.veloclient.velo.client.util.Keys.KP_ENTER)) {
			addPlayer();
			return true;
		}
		return super.keyPressed(input);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		if (mouseX < gridX() || mouseX > gridX() + gridW()) {
			// Over the stage: zoom the preview.
			return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
		}
		if (list != null) {
			list.scroll(mouseX, mouseY, verticalAmount);
		}
		return true;
	}
}
