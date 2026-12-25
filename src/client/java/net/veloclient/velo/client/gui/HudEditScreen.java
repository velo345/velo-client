package net.veloclient.velo.client.gui;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import net.veloclient.velo.client.gui.widget.VeloAnim;
import net.veloclient.velo.client.gui.title.MenuKit;
import net.veloclient.velo.client.gui.widget.VeloUi;
import net.veloclient.velo.client.gui.widget.VeloDraw;
import net.veloclient.velo.client.hud.HudManager;
import net.veloclient.velo.client.hud.HudCards;
import net.veloclient.velo.client.hud.HudModule;
import net.veloclient.velo.client.theme.Theme;
import net.veloclient.velo.client.theme.ThemeManager;
import net.veloclient.velo.module.Module;
import net.veloclient.velo.module.ModuleRegistry;

import java.util.ArrayList;
import java.util.List;

/**
 * Live drag-and-drop HUD layout editor (design spec sections 5 and 7):
 * renders behind-the-scenes over the still-visible game world (non-pausing
 * Screen), lets you drag any enabled HUD element to reposition it with
 * snap-to-grid, drag the handle in its bottom-right corner to resize it, and
 * click the small ✕ badge to disable one right there (in a group each member has its own). The instruction banner
 * fades out whenever the mouse is near the top of the screen so it never
 * blocks dragging an element positioned up there.
 */
public final class HudEditScreen extends Screen implements net.veloclient.velo.client.gui.window.ModuleConfigScreen.Reopenable {

	/** Where inside the grab area the resize started, so the size doesn't jump on the first move. */
	private float resizeGrabX;
	private float resizeGrabY;
	private static final int BADGE_SIZE = 12;
	private static final int HANDLE_SIZE = 8;
	private static final int BANNER_HEIGHT = 22;

	private final Screen parent;
	private HudModule dragging;
	private int dragOffsetX;
	private int dragOffsetY;
	private HudModule resizing;
	private float bannerOpacity = 1f;
	private long lastNanos = -1;

	public HudEditScreen(Screen parent) {
		super(Text.literal("Edit HUD Layout"));
		this.parent = parent;
	}

	@Override
	public boolean shouldPause() {
		return false;
	}

	@Override
	protected void init() {
		// The toolbar (HUD Style, Reset, Done) is drawn at the top - nothing sits over the hotbar.
	}

	@Override
	public void reopen() {
	}

	private void resetLayout() {
		// Every HUD element (enabled or not) back to its default spot and size - or just the F3 panels in F3 mode.
		if (redstone()) {
			net.veloclient.velo.client.redstone.RmHud.allPanels().forEach(panel -> panel.position().resetToDefault());
			return;
		}
		var f3 = f3Editing();
		if (f3 != null) {
			f3.allPanels().forEach(panel -> panel.position().resetToDefault());
			return;
		}
		for (Module module : ModuleRegistry.all()) {
			if (module instanceof HudModule hud) {
				hud.position().resetToDefault();
			}
		}
	}

	/** Better F3 on and the F3 screen open: only the F3 panels are editable (press F3 to switch). */
	private static net.veloclient.velo.client.modules.debug.BetterF3Module f3Editing() {
		if (ModuleRegistry.get("better-f3").orElse(null) instanceof net.veloclient.velo.client.modules.debug.BetterF3Module f3
				&& f3.isEnabled() && net.veloclient.velo.client.modules.debug.BetterF3Module.f3Open()) {
			return f3;
		}
		return null;
	}

	/** Redstone Mode on: only its overlay panels are shown and editable. */
	private static boolean redstone() {
		return net.veloclient.velo.client.redstone.RedstoneMode.active();
	}

	private static boolean betterF3On() {
		return ModuleRegistry.get("better-f3").map(Module::isEnabled).orElse(false);
	}

	/** F3 state when F3 went down here, or null - see {@link #keyReleased}. */
	private Boolean f3StateAtPress;

	@Override
	public boolean keyPressed(net.minecraft.client.input.KeyInput input) {
		if (input.key() == net.veloclient.velo.client.util.Keys.F3) {
			f3StateAtPress = net.veloclient.velo.client.modules.debug.BetterF3Module.f3Open();
			return true;
		}
		return velo$superKeyPressed(input);
	}

	/**
	 * F3 toggles on release, and only if nothing else already toggled it: depending on the version
	 * vanilla also flips the debug screen for F3 while some screens are open, and doing it here on
	 * press as well made it flip twice (back to where it was).
	 */
	@Override
	public boolean keyReleased(net.minecraft.client.input.KeyInput input) {
		if (input.key() == net.veloclient.velo.client.util.Keys.F3 && f3StateAtPress != null) {
			if (net.veloclient.velo.client.modules.debug.BetterF3Module.f3Open() == f3StateAtPress) {
				net.veloclient.velo.client.modules.debug.BetterF3Module.toggleF3();
			}
			f3StateAtPress = null;
			dragging = null;
			resizing = null;
			return true;
		}
		return velo$superKeyReleased(input);
	}

	private List<HudModule> enabledHudModules() {
		if (redstone()) {
			List<HudModule> panels = new ArrayList<>();
			for (HudModule panel : net.veloclient.velo.client.redstone.RmHud.allPanels()) {
				if (panel.width() > 0 && panel.height() > 0) {
					panels.add(panel);
				}
			}
			return panels;
		}
		var f3 = f3Editing();
		if (f3 != null) {
			List<HudModule> panels = new ArrayList<>();
			for (HudModule panel : f3.panels()) {
				if (panel.width() > 0 && panel.height() > 0) {
					panels.add(panel);
				}
			}
			return panels;
		}
		List<HudModule> modules = new ArrayList<>();
		for (Module module : ModuleRegistry.all()) {
			// width()/height() of 0 means "nothing to show right now" (e.g.
			// the scoreboard module when the server hasn't set one) rather
			// than a real zero-size element, so it's skipped here instead of
			// showing an empty, meaningless draggable box.
			if (module instanceof HudModule hud && hud.isEnabled() && hud.width() > 0 && hud.height() > 0 && !HudCards.isFollower(hud)) {
				modules.add(hud);
			}
		}
		return modules;
	}

	/** Dev screenshot tour: holds {@code hud} as if dragged so its top-left sits at (x, y); null lets go. */
	public void dragForTour(HudModule hud, int x, int y) {
		dragging = hud;
		if (hud != null) {
			int w = scaledWidth(hud);
			int h = scaledHeight(hud);
			hud.position().set(this.width > w ? x / (float) (this.width - w) : 0f, this.height > h ? y / (float) (this.height - h) : 0f);
			hud.position().setPlaced(true);
		}
	}

	/** Dev screenshot tour: holds {@code hud}'s resize handle at {@code scale}; null lets go. */
	public void resizeForTour(HudModule hud, float scale) {
		resizing = hud;
		if (hud != null) {
			hud.position().setScale(scale);
		}
	}

	/** Dev screenshot tour: {x, y, w, h} of {@code hud} on screen. */
	public int[] areaForTour(HudModule hud) {
		int w = scaledWidth(hud);
		int h = scaledHeight(hud);
		return new int[] {hud.position().resolveX(this.width, w), hud.position().resolveY(this.height, h), w, h};
	}

	private int scaledWidth(HudModule hud) {
		return Math.round(HudCards.width(hud) * hud.position().scale());
	}

	private int scaledHeight(HudModule hud) {
		return Math.round(HudCards.height(hud) * hud.position().scale());
	}

	/** The element under the mouse that the dragged one would join, or null. */
	private HudModule dropTarget(int mouseX, int mouseY) {
		if (dragging == null || redstone() || f3Editing() != null || dragging instanceof net.veloclient.velo.client.hud.AnchoredHud) {
			return null;
		}
		for (HudModule hud : enabledHudModules()) {
			if (hud == dragging || hud instanceof net.veloclient.velo.client.hud.AnchoredHud) {
				continue;
			}
			int w = scaledWidth(hud);
			int h = scaledHeight(hud);
			if (isInside(mouseX, mouseY, hud.position().resolveX(this.width, w), hud.position().resolveY(this.height, h), w, h)) {
				return hud;
			}
		}
		return null;
	}

	/** Where on the target the drop would go: a column when the mouse is over its top or bottom edge. */
	private boolean[] dropSide(HudModule target, int mouseX, int mouseY) {
		int w = scaledWidth(target);
		int h = scaledHeight(target);
		float fx = (mouseX - target.position().resolveX(this.width, w)) / (float) Math.max(1, w) - 0.5f;
		float fy = (mouseY - target.position().resolveY(this.height, h)) / (float) Math.max(1, h) - 0.5f;
		boolean column = HudCards.isCard(target) ? target.position().cardColumn() : Math.abs(fy) > Math.abs(fx) * 0.8f;
		return new boolean[] {column, column ? fy < 0 : fx < 0};
	}

	/** The two elements already as the one card the drop makes, exactly where it will sit. */
	private void mergePreview(DrawContext context, HudModule target, int mouseX, int mouseY, float delta, int accent) {
		boolean[] side = dropSide(target, mouseX, mouseY);
		int[] size = HudCards.joinedSize(target, dragging, side[0]);
		float scale = target.position().scale();
		int w = Math.round(size[0] * scale);
		int h = Math.round(size[1] * scale);
		int x = target.position().resolveX(this.width, w);
		int y = target.position().resolveY(this.height, h);
		float pulse = 0.5f + 0.5f * (float) Math.sin(System.nanoTime() / 1.8e8);
		VeloDraw.fillRounded(context, x - 4, y - 4, w + 8, h + 8, 8, VeloUi.withAlpha(accent, 0x20 + Math.round(0x20 * pulse)));
		context.getMatrices().pushMatrix();
		context.getMatrices().translate(x, y);
		context.getMatrices().scale(scale, scale);
		HudCards.preview(context, target, dragging, side[0], side[1], 0, 0, delta);
		context.getMatrices().popMatrix();
		VeloDraw.strokeRounded(context, x - 4, y - 4, w + 8, h + 8, 8, accent);
		Text hint = MenuKit.uiBold("Release to merge");
		int cw = this.textRenderer.getWidth(hint) + 14;
		int cx = Math.max(2, Math.min(this.width - cw - 2, x + (w - cw) / 2));
		int cy = y - 23 < 36 ? y + h + 8 : y - 23;
		VeloDraw.fillRounded(context, cx, cy, cw, 15, 5, accent);
		MenuKit.text(context, this.textRenderer, hint, cx + 7, cy + 4, MenuKit.onAccent());
	}

	/** The member of a group a right-drag would pull out. */
	private void outlineMember(DrawContext context, HudModule leader, int mouseX, int mouseY, int x, int y) {
		float scale = leader.position().scale();
		HudModule member = HudCards.memberAt(leader, (mouseX - x) / scale, (mouseY - y) / scale);
		int[] box = member == null ? null : HudCards.memberBox(leader, member);
		if (box != null) {
			VeloDraw.strokeRounded(context, x + Math.round(box[0] * scale), y + Math.round(box[1] * scale),
					Math.round(box[2] * scale), Math.round(box[3] * scale), 4, 0xC0FFFFFF);
		}
	}

	/** The member of a group under the mouse, with the corner its own ✕ sits in: {member, x, y}. */
	private record MemberBadge(HudModule member, int x, int y) {
	}

	private MemberBadge memberBadge(HudModule leader, int mouseX, int mouseY, int x, int y) {
		float scale = leader.position().scale();
		HudModule member = HudCards.memberAt(leader, (mouseX - x) / scale, (mouseY - y) / scale);
		int[] box = member == null ? null : HudCards.memberBox(leader, member);
		if (box == null) {
			return null;
		}
		return new MemberBadge(member, x + Math.round((box[0] + box[2]) * scale) - BADGE_SIZE, y + Math.round(box[1] * scale));
	}

	private void drawBadge(DrawContext context, int badgeX, int badgeY, boolean hovered) {
		VeloDraw.fillCircle(context, badgeX + BADGE_SIZE / 2f, badgeY + BADGE_SIZE / 2f, BADGE_SIZE / 2f, hovered ? 0xFFFF4D5A : 0xD0202027);
	}

	/** Mouse wheel over an element or a group: one size step. */
	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
		for (HudModule hud : enabledHudModules()) {
			int w = scaledWidth(hud);
			int h = scaledHeight(hud);
			if (vertical != 0 && isInside((int) mouseX, (int) mouseY, hud.position().resolveX(this.width, w), hud.position().resolveY(this.height, h), w, h)) {
				float step = 1f / Math.max(1, net.veloclient.velo.client.util.ClientCompat.guiScale());
				hud.position().setScale(hud.position().scale() + (vertical > 0 ? step : -step));
				HudCards.sync(hud);
				return true;
			}
		}
		return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
	}

	/** Right button went down on a group member: released without a move it is set down beside the group. */
	private HudModule pulled;
	private int pulledX;
	private int pulledY;

	private final List<net.veloclient.velo.client.gui.widget.VeloUi.Hit> toolbarHits = new ArrayList<>();
	private final java.util.Map<HudModule, Float> hoverAnim = new java.util.HashMap<>();

	// No vanilla blur behind the editor (only the light veil below): the hotbar and chat that Hotbar/Chat Layout move are
	// vanilla's own, drawn behind this screen - blurred they were unreadable while you drag them.
	//? if <26.1 {
	@Override
	public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
	}
	//?} else {
	/*@Override
	public void extractBackground(net.minecraft.client.gui.GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
	}
	*///?}

	@Override
	public void render(DrawContext context, int mouseX, int mouseY, float delta) {
		Theme theme = ThemeManager.active();
		int screenWidth = this.width;
		int screenHeight = this.height;
		net.veloclient.velo.client.hud.HudAutoLayout.update(screenWidth, screenHeight);
		long now = System.nanoTime();
		float dt = lastNanos < 0 ? 0f : Math.min(0.1f, (now - lastNanos) / 1_000_000_000f);
		lastNanos = now;
		int accent = theme.accentStart() | 0xFF000000;

		// A light veil so the elements stand out from the world, and centre guides while something moves.
		context.fill(0, 0, screenWidth, screenHeight, 0x30000000);
		if (dragging != null) {
			context.fill(screenWidth / 2, 0, screenWidth / 2 + 1, screenHeight, VeloUi.withAlpha(accent, 0x50));
			context.fill(0, screenHeight / 2, screenWidth, screenHeight / 2 + 1, VeloUi.withAlpha(accent, 0x50));
		}

		HudModule labelled = null;
		int[] labelBox = null;
		HudModule target = dropTarget(mouseX, mouseY);
		for (HudModule hud : enabledHudModules()) {
			int w = scaledWidth(hud);
			int h = scaledHeight(hud);
			int x = hud.position().resolveX(screenWidth, w);
			int y = hud.position().resolveY(screenHeight, h);
			if (target != null && (hud == target || hud == dragging)) {
				continue;   // shown merged, below
			}
			HudManager.renderScaled(context, hud, screenWidth, screenHeight, delta);

			boolean active = hud == dragging || hud == resizing;
			boolean hovered = active || isInside(mouseX, mouseY, x, y, w, h);
			if (!active && hovered && HudCards.isCard(hud) && dragging == null) {
				outlineMember(context, hud, mouseX, mouseY, x, y);
			}
			float t = VeloAnim.step(hoverAnim.getOrDefault(hud, 0f), hovered ? 1f : 0f, dt * 1.6f);
			hoverAnim.put(hud, t);
			// A quiet outline at rest; the accent and a faint fill on the one you're on.
			if (t > 0.01f) {
				VeloDraw.fillRounded(context, x - 3, y - 3, w + 6, h + 6, 5, VeloUi.withAlpha(accent, Math.round(0x18 * t)));
			}
			VeloDraw.strokeRounded(context, x - 3, y - 3, w + 6, h + 6, 5, VeloAnim.lerpArgb(0x38FFFFFF, accent, t));
			if (hovered) {
				labelled = hud;
				labelBox = new int[] {x, y, w, h};
				if (f3Editing() == null && !redstone()) {
					// The buttons sit inside the box, so they don't vanish on the way there.
					boolean card = HudCards.isCard(hud);
					// a single element hides from its top-right corner; a group splits from its top-left one (two bars)
					int badgeX = card ? x + 1 : x + w - BADGE_SIZE - 1;
					int badgeY = y + 1;
					drawBadge(context, badgeX, badgeY, isInside(mouseX, mouseY, badgeX, badgeY, BADGE_SIZE, BADGE_SIZE));
					if (card) {
						context.fill(badgeX + 3, badgeY + 3, badgeX + 5, badgeY + BADGE_SIZE - 3, 0xFFFFFFFF);
						context.fill(badgeX + BADGE_SIZE - 5, badgeY + 3, badgeX + BADGE_SIZE - 3, badgeY + BADGE_SIZE - 3, 0xFFFFFFFF);
						// and every member of it has its own ✕
						MemberBadge own = active || dragging != null ? null : memberBadge(hud, mouseX, mouseY, x, y);
						if (own != null) {
							drawBadge(context, own.x(), own.y(), isInside(mouseX, mouseY, own.x(), own.y(), BADGE_SIZE, BADGE_SIZE));
							VeloDraw.cross(context, own.x() + BADGE_SIZE / 2f, own.y() + BADGE_SIZE / 2f, 4f, 1.2f, 0xFFFFFFFF);
						}
					} else {
						VeloDraw.cross(context, badgeX + BADGE_SIZE / 2f, badgeY + BADGE_SIZE / 2f, 4f, 1.2f, 0xFFFFFFFF);
					}
				}
				int handleX = x + w - HANDLE_SIZE / 2 + 2;
				int handleY = y + h - HANDLE_SIZE / 2 + 2;
				boolean handleHovered = hud == resizing || onResizeCorner(mouseX, mouseY, x, y, w, h);
				VeloDraw.fillCircle(context, handleX + HANDLE_SIZE / 2f, handleY + HANDLE_SIZE / 2f, handleHovered ? 5f : 4f, accent);
				VeloDraw.fillCircle(context, handleX + HANDLE_SIZE / 2f, handleY + HANDLE_SIZE / 2f, handleHovered ? 2.5f : 2f, 0xFFFFFFFF);
			}
		}
		if (target != null) {
			mergePreview(context, target, mouseX, mouseY, delta, accent);
		}
		// Name and size of the one you're on, in a chip above it (below it at the very top).
		if (labelled != null && target == null) {
			Text name = MenuKit.uiBold(HudCards.isCard(labelled) ? "Group - drag moves all, corner or wheel sizes all, right-drag pulls one out" : labelled.displayName());
			Text size = MenuKit.mono(Math.round(labelled.position().scale() * 100) + "%");
			int cw = this.textRenderer.getWidth(name) + this.textRenderer.getWidth(size) + 22;
			int cx = Math.max(2, Math.min(screenWidth - cw - 2, labelBox[0] - 3));
			int cy = labelBox[1] - 20 < 36 ? labelBox[1] + labelBox[3] + 6 : labelBox[1] - 20;
			VeloDraw.shadow(context, cx, cy, cw, 15, 5, 8, 2, 0x60000000);
			VeloDraw.fillRounded(context, cx, cy, cw, 15, 5, accent);
			// on the accent like the Done button: readable on a white or light accent too
			int ink = MenuKit.onAccent();
			MenuKit.text(context, this.textRenderer, name, cx + 7, cy + 4, ink);
			MenuKit.text(context, this.textRenderer, size, cx + 13 + this.textRenderer.getWidth(name), cy + 5, (ink & 0xFFFFFF) | 0xD0000000);
		}
		super.render(context, mouseX, mouseY, delta);
		drawToolbar(context, mouseX, mouseY, dt, accent);
	}

	private int toolbarY = -1;

	/** Whether a toolbar at this spot would sit over a (non-moving) HUD element. */
	private boolean toolbarCovers(int x, int y, int w, int h) {
		for (HudModule hud : enabledHudModules()) {
			if (hud == dragging || hud == resizing) {
				continue;
			}
			int hw = scaledWidth(hud);
			int hh = scaledHeight(hud);
			int hx = hud.position().resolveX(this.width, hw);
			int hy = hud.position().resolveY(this.height, hh);
			if (hx < x + w + 4 && hx + hw > x - 4 && hy < y + h + 4 && hy + hh > y - 4) {
				return true;
			}
		}
		return false;
	}

	/** Floating toolbar at the top: what you can do, then HUD Style / Reset / Done. Fades back while you drag. */
	private void drawToolbar(DrawContext context, int mouseX, int mouseY, float dt, int accent) {
		toolbarHits.clear();
		bannerOpacity = VeloAnim.step(bannerOpacity, dragging != null || resizing != null ? 0.25f : 1f, dt * 2f);
		int alpha = Math.round(255 * bannerOpacity);
		String hint = redstone() ? "Redstone Mode overlay - drag to move, corner to resize"
				: f3Editing() != null ? "F3 screen - drag to move, corner to resize - F3: back to the HUD"
				: betterF3On() ? "Drag to move  ·  drop onto another to combine  ·  corner to resize  ·  × to hide  ·  F3: edit the F3 screen"
				: "Drag to move  ·  drop onto another to combine  ·  corner to resize  ·  × to hide";
		Text hintText = MenuKit.ui(hint);
		String[] labels = redstone() || f3Editing() != null ? new String[] {"Reset", "Done"} : new String[] {"HUD Style", "Reset", "Done"};
		int buttonsW = 0;
		for (String label : labels) {
			buttonsW += this.textRenderer.getWidth(MenuKit.uiBold(label)) + 18 + 4;
		}
		int w = this.textRenderer.getWidth(hintText) + 24 + buttonsW + 6;
		int h = 24;
		int x = (this.width - w) / 2;
		// Top centre unless HUD elements live there (boss bar, coordinates...); then above the hotbar,
		// then the first free strip from the top down. Kept while it stays free, so it doesn't jump around.
		if (dragging == null && resizing == null && (toolbarY < 0 || toolbarCovers(x, toolbarY, w, h))) {
			// Redstone Mode keeps its own toolbar at the top centre: start lower there.
			int[] candidates = redstone() ? new int[] {this.height / 2 - h / 2 + 40, this.height - h - 64, 8} : new int[] {8, this.height - h - 64};
			toolbarY = -1;
			for (int c : candidates) {
				if (!toolbarCovers(x, c, w, h)) {
					toolbarY = c;
					break;
				}
			}
			for (int c = 8; toolbarY < 0 && c < this.height - h - 8; c += 6) {
				if (!toolbarCovers(x, c, w, h)) {
					toolbarY = c;
				}
			}
			if (toolbarY < 0) {
				toolbarY = 8;
			}
		}
		int y = Math.max(8, toolbarY);
		VeloDraw.shadow(context, x, y, w, h, 9, 12, 4, VeloUi.withAlpha(0xFF000000, Math.round(0x80 * bannerOpacity)));
		VeloDraw.fillRounded(context, x, y, w, h, 9, VeloUi.withAlpha(0xFF141419, Math.round(0xEC * bannerOpacity)));
		VeloDraw.strokeRounded(context, x, y, w, h, 9, VeloUi.withAlpha(0xFFFFFFFF, Math.round(0x1C * bannerOpacity)));
		MenuKit.text(context, this.textRenderer, hintText, x + 12, y + 8, VeloUi.withAlpha(0xFFB4B4BE, alpha));
		int bx = x + 12 + this.textRenderer.getWidth(hintText) + 12;
		for (String label : labels) {
			Text t = MenuKit.uiBold(label);
			int bw = this.textRenderer.getWidth(t) + 18;
			boolean primary = label.equals("Done");
			boolean hover = isInside(mouseX, mouseY, bx, y + 3, bw, h - 6);
			int fill = primary ? (hover ? VeloAnim.lerpArgb(accent, 0xFFFFFFFF, 0.15f) : accent) : hover ? 0x22FFFFFF : 0x10FFFFFF;
			VeloDraw.fillRounded(context, bx, y + 3, bw, h - 6, 6, VeloUi.withAlpha(fill, Math.round(((fill >>> 24) & 0xFF) * bannerOpacity)));
			// on the (white, glass) accent the label turns dark - white on white was unreadable
			MenuKit.text(context, this.textRenderer, t, bx + 9, y + 8, VeloUi.withAlpha(primary ? MenuKit.onAccent() : 0xFFFFFFFF, alpha));
			Runnable action = switch (label) {
				case "Done" -> this::leave;
				case "Reset" -> this::resetLayout;
				default -> () -> ModuleRegistry.get("hud-style")
						.ifPresent(m -> this.client.setScreen(new net.veloclient.velo.client.gui.window.ModuleConfigScreen(m, this)));
			};
			toolbarHits.add(new VeloUi.Hit(bx, y + 3, bw, h - 6, action));
			bx += bw + 4;
		}
	}

	private static boolean isInside(int mouseX, int mouseY, int x, int y, int width, int height) {
		return mouseX >= x && mouseX <= x + width && mouseY >= y && mouseY <= y + height;
	}

	@Override
	public boolean mouseClicked(net.minecraft.client.gui.Click click, boolean doubled) {
		for (var hit : List.copyOf(toolbarHits)) {
			if (hit.contains(click.x(), click.y())) {
				hit.action().run();
				return true;
			}
		}
		if (velo$superMouseClicked(click, doubled)) {
			return true;
		}
		int mouseX = (int) click.x();
		int mouseY = (int) click.y();
		for (HudModule hud : enabledHudModules()) {
			int w = scaledWidth(hud);
			int h = scaledHeight(hud);
			int x = hud.position().resolveX(this.width, w);
			int y = hud.position().resolveY(this.height, h);

			if (f3Editing() == null && !redstone() && isInside(mouseX, mouseY, x, y, w, h)) {
				boolean card = HudCards.isCard(hud);
				int badgeX = card ? x + 1 : x + w - BADGE_SIZE - 1;
				if (isInside(mouseX, mouseY, badgeX, y + 1, BADGE_SIZE, BADGE_SIZE)) {
					if (card) {
						HudCards.split(hud, this.width, this.height);
					} else {
						hud.setEnabled(false);
					}
					return true;
				}
				MemberBadge own = card ? memberBadge(hud, mouseX, mouseY, x, y) : null;
				if (own != null && isInside(mouseX, mouseY, own.x(), own.y(), BADGE_SIZE, BADGE_SIZE)) {
					// out of the group first, so switching it on again brings it back as its own element, right there
					HudModule member = own.member();
					HudCards.leave(member, Math.max(0, Math.min(1f, own.x() / (float) this.width)),
							Math.max(0, Math.min(1f, own.y() / (float) this.height)));
					member.setEnabled(false);
					return true;
				}
			}
			if (click.button() == net.veloclient.velo.client.util.Keys.MOUSE_RIGHT && HudCards.isCard(hud) && isInside(mouseX, mouseY, x, y, w, h)) {
				float scale = hud.position().scale();
				HudModule member = HudCards.memberAt(hud, (mouseX - x) / scale, (mouseY - y) / scale);
				if (member != null) {
					// out of the group and straight onto the mouse, from exactly where it sat
					int[] box = HudCards.memberBox(hud, member);
					int left = x + Math.round(box[0] * scale);
					int top = y + Math.round(box[1] * scale);
					int mw = Math.round(box[2] * scale);
					int mh = Math.round(box[3] * scale);
					HudCards.leave(member, this.width > mw ? left / (float) (this.width - mw) : 0f,
							this.height > mh ? top / (float) (this.height - mh) : 0f);
					dragging = member;
					pulled = member;
					pulledX = mouseX;
					pulledY = mouseY;
					dragOffsetX = mouseX - left;
					dragOffsetY = mouseY - top;
				}
				return true;
			}
			if (onResizeCorner(mouseX, mouseY, x, y, w, h)) {
				resizing = hud;
				resizeGrabX = (float) (x + w - mouseX);
				resizeGrabY = (float) (y + h - mouseY);
				return true;
			}
			if (isInside(mouseX, mouseY, x, y, w, h)) {
				dragging = hud;
				dragOffsetX = mouseX - x;
				dragOffsetY = mouseY - y;
				return true;
			}
		}
		return false;
	}

	/**
	 * The resize grab area: a generous square round the bottom-right corner (half inside the element, half outside),
	 * and the last few pixels along the bottom and right edges near it - the old 12 px dot was hard to hit.
	 */
	private static boolean onResizeCorner(double mouseX, double mouseY, int x, int y, int w, int h) {
		int r = 9;
		double cx = x + w, cy = y + h;
		if (Math.abs(mouseX - cx) <= r && Math.abs(mouseY - cy) <= r) {
			return true;
		}
		int edge = Math.min(Math.min(w, h) / 3, 16);
		return mouseX >= cx - edge && mouseX <= cx && mouseY >= cy - edge && mouseY <= cy;
	}

	@Override
	public boolean mouseDragged(net.minecraft.client.gui.Click click, double offsetX, double offsetY) {
		if (resizing != null) {
			int w = scaledWidth(resizing);
			int h = scaledHeight(resizing);
			int x = resizing.position().resolveX(this.width, w);
			int y = resizing.position().resolveY(this.height, h);
			int baseWidth = HudCards.width(resizing);
			int baseHeight = HudCards.height(resizing);
			float fromWidth = baseWidth > 0 ? ((float) click.x() + resizeGrabX - x) / baseWidth : 1f;
			float fromHeight = baseHeight > 0 ? ((float) click.y() + resizeGrabY - y) / baseHeight : 1f;
			resizing.position().setScale(Math.max(fromWidth, fromHeight));
			HudCards.sync(resizing);
			return true;
		}
		if (dragging != null) {
			int newX = (int) click.x() - dragOffsetX;
			int newY = (int) click.y() - dragOffsetY;
			int w = scaledWidth(dragging);
			int h = scaledHeight(dragging);
			float xFraction = this.width > w ? newX / (float) (this.width - w) : 0f;
			float yFraction = this.height > h ? newY / (float) (this.height - h) : 0f;
			dragging.position().set(xFraction, yFraction);
			// Dragged by hand: from now on it stays exactly here instead of auto-stacking.
			dragging.position().setPlaced(true);
			HudCards.sync(dragging);
			return true;
		}
		return velo$superMouseDragged(click, offsetX, offsetY);
	}

	@Override
	public boolean mouseReleased(net.minecraft.client.gui.Click click) {
		if (dragging != null) {
			// no snapping on release: it stays exactly where it was dropped (the 1% grid made it jump)
			HudModule target = dropTarget((int) click.x(), (int) click.y());
			if (pulled == dragging && Math.abs(click.x() - pulledX) < 4 && Math.abs(click.y() - pulledY) < 4) {
				// a plain right-click: set it down below (or above) instead of letting it fall back into the group
				int h = scaledHeight(dragging);
				int top = dragging.position().resolveY(this.height, h);
				int below = top + h * 2 + 6 < this.height ? top + h + 8 : top - h - 8;
				dragging.position().set(dragging.position().resolveX(this.width, scaledWidth(dragging)) / (float) Math.max(1, this.width - scaledWidth(dragging)),
						Math.max(0, below) / (float) Math.max(1, this.height - h));
			} else if (target != null) {
				boolean[] side = dropSide(target, (int) click.x(), (int) click.y());
				HudCards.join(target, dragging, side[0], side[1]);
			}
			dragging = null;
			pulled = null;
			return true;
		}
		if (resizing != null) {
			resizing = null;
			return true;
		}
		return velo$superMouseReleased(click);
	}

	@Override
	public void close() {
		leave();
	}

	/** Saves the layout and goes back to the screen that opened the editor. */
	private void leave() {
		if (redstone()) {
			net.veloclient.velo.client.redstone.RmHud.storePositions();
		}
		net.veloclient.velo.client.profile.VeloProfileStore.saveActive();
		this.client.setScreen(this.parent);
	}

	/** Unlike {@link #close()} (Escape - returns to whatever screen opened this), the panel-toggle keybind should back all the way out to gameplay in one press. */
	public void closeToGame() {
		if (redstone()) {
			net.veloclient.velo.client.redstone.RmHud.storePositions();
		}
		net.veloclient.velo.client.profile.VeloProfileStore.saveActive();
		this.client.setScreen(null);
	}

	// ---- 1.21.1: vanilla input still comes as numbers; the screen uses 1.21.9's event objects ----
	private boolean velo$superKeyPressed(net.minecraft.client.input.KeyInput c) {
		//? if <1.21.5 {
		/*return super.keyPressed(c.key(), c.scancode(), c.modifiers());
		*///?} else {
		return super.keyPressed(c);
		//?}
	}

	private boolean velo$superKeyReleased(net.minecraft.client.input.KeyInput c) {
		//? if <1.21.5 {
		/*return super.keyReleased(c.key(), c.scancode(), c.modifiers());
		*///?} else {
		return super.keyReleased(c);
		//?}
	}

	private boolean velo$superMouseClicked(net.minecraft.client.gui.Click c, boolean d) {
		//? if <1.21.5 {
		/*return super.mouseClicked(c.x(), c.y(), c.button());
		*///?} else {
		return super.mouseClicked(c, d);
		//?}
	}

	private boolean velo$superMouseDragged(net.minecraft.client.gui.Click c, double dx, double dy) {
		//? if <1.21.5 {
		/*return super.mouseDragged(c.x(), c.y(), c.button(), dx, dy);
		*///?} else {
		return super.mouseDragged(c, dx, dy);
		//?}
	}

	private boolean velo$superMouseReleased(net.minecraft.client.gui.Click c) {
		//? if <1.21.5 {
		/*return super.mouseReleased(c.x(), c.y(), c.button());
		*///?} else {
		return super.mouseReleased(c);
		//?}
	}

	//? if <1.21.5 {
	/*@Override
	public boolean mouseClicked(double x, double y, int button) {
		return mouseClicked(new net.veloclient.velo.client.compat.Click(x, y, button), net.veloclient.velo.client.compat.Click.doubled(x, y, button));
	}

	@Override
	public boolean mouseReleased(double x, double y, int button) {
		return mouseReleased(new net.veloclient.velo.client.compat.Click(x, y, button));
	}

	@Override
	public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
		return mouseDragged(new net.veloclient.velo.client.compat.Click(x, y, button), dx, dy);
	}

	@Override
	public boolean keyPressed(int key, int scancode, int modifiers) {
		return keyPressed(new net.veloclient.velo.client.compat.KeyInput(key, scancode, modifiers));
	}

	@Override
	public boolean keyReleased(int key, int scancode, int modifiers) {
		return keyReleased(new net.veloclient.velo.client.compat.KeyInput(key, scancode, modifiers));
	}
	*///?}
}
