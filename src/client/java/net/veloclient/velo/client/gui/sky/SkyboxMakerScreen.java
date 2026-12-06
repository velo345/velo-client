package net.veloclient.velo.client.gui.sky;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import net.veloclient.velo.client.gui.NativeFileDialog;
import net.veloclient.velo.client.gui.VeloConfirmScreen;
import net.veloclient.velo.client.gui.packs.GpuImage;
import net.veloclient.velo.client.gui.packs.PackUi;
import net.veloclient.velo.client.gui.packs.PixelOps;
import net.veloclient.velo.client.gui.title.MenuKit;
import net.veloclient.velo.client.gui.widget.VeloAnim;
import net.veloclient.velo.client.gui.widget.VeloDraw;
import net.veloclient.velo.client.gui.widget.VeloStyle;
import net.veloclient.velo.client.gui.widget.VeloUi;
import net.veloclient.velo.client.gui.window.VeloWindow;
import net.veloclient.velo.client.modules.rendering.SkyboxModule;
import net.veloclient.velo.client.util.Keys;
import net.veloclient.velo.module.ConfigField;

import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The Skybox Maker: a paint program for Custom Skybox panoramas. A big canvas with smooth zoom and panning, soft
 * brush, eraser, smudge and blur brushes, bucket fill, linear and radial gradients, rectangle / lasso / magic wand
 * selections, moving and scaling pieces and imported pictures, layers and a deep undo history.
 *
 * <p>Made for panoramas: guides show the horizon, the compass directions, the sun's path and the stretched areas
 * around straight up and down; the left and right edge are one seam, so brushes wrap around it, the view can put the
 * seam in the middle of the canvas, and a live 3D view shows the sky the way the game will. Every Custom Skybox
 * setting sits in the same window. Saving writes the panorama to .velo-client/skyboxes, where Custom Skybox finds it.
 */
public final class SkyboxMakerScreen extends VeloWindow {

	private enum Tool {
		BRUSH("brush", "Brush", 'B', "A soft round brush. Shift+click draws a straight line from the last point."),
		ERASER("eraser", "Eraser", 'E', "Erases the layer to transparent."),
		SMUDGE("smudge", "Smudge", 'S', "Drags paint along - pulls clouds and glows into wisps."),
		BLUR("blur", "Blur", 'R', "Softens what you paint over."),
		FILL("fill", "Fill", 'G', "Fills an area of similar colour (or the selection)."),
		GRADIENT("gradient", "Gradient", 'D', "Drag: a straight colour transition - zenith to horizon."),
		RADIAL("radial", "Round gradient", 'C', "Drag from the centre outwards: a glow around a point."),
		PICKER("picker", "Color picker", 'I', "Takes a colour from the picture. Alt+click works with every paint tool."),
		SELECT("select", "Rectangle select", 'M', "Drag to select. Shift adds, Alt subtracts."),
		LASSO("lasso", "Lasso", 'L', "Draw around an area to select it. Shift adds, Alt subtracts."),
		WAND("wand", "Magic wand", 'W', "Selects similar colours. Shift adds, Alt subtracts."),
		MOVE("move", "Move", 'V', "Drag the selection (or the whole layer). Corners scale it, Enter places it."),
		HAND("hand", "Hand", 'H', "Drag to pan. Middle mouse or Space+drag pan with any tool too.");

		final String glyph;
		final String label;
		final char key;
		final String hint;

		Tool(String glyph, String label, char key, String hint) {
			this.glyph = glyph;
			this.label = label;
			this.key = key;
			this.hint = hint;
		}

		boolean strokes() {
			return this == BRUSH || this == ERASER || this == SMUDGE || this == BLUR;
		}
	}

	private static final class ToolSettings {
		float size = 60;
		float hardness = 0.5f;
		float opacity = 1f;
		float flow = 1f;
		float tolerance = 0.12f;
		boolean contiguous = true;
		boolean allLayers = true;
		boolean smooth = true;
		boolean toTransparent;
	}

	/** A picture hovering over the canvas until it is placed: an import, or a piece lifted with the Move tool. */
	private static final class Floating {
		int[] px;
		int w;
		int h;
		double cx;
		double cy;
		double sx = 1;
		double sy = 1;
		boolean lifted;
		boolean newLayer;
		String name;
		int[] small;
		int tw;
		int th;
		GpuImage image;
	}

	private enum Drag { NONE, PAINT, SHAPE, SELECT, LASSO, FLOAT_MOVE, FLOAT_SCALE, PAN, SV, HUE, ALPHA, SLIDER, LOOK, SCROLL_H, SCROLL_V }

	private static final int[] SKY_COLORS = {0xFF05070F, 0xFF0B1026, 0xFF1B2A5C, 0xFF2F5FB3, 0xFF6FA8E8, 0xFFBFE0FF, 0xFFFFFFFF, 0xFF2A1140,
			0xFF5A2A82, 0xFFB04A9C, 0xFFFF7EB6, 0xFFFFB37A, 0xFFFF7A3C, 0xFFE0402A, 0xFFFFE08A, 0xFF1F6E63, 0xFF39D6A0, 0xFF000000};
	private static final Deque<Integer> RECENTS = new ArrayDeque<>();
	private static final String[] TABS = {"Color", "Layers", "Sky", "File"};

	private SkyDoc doc = SkyDoc.blank(2048, 1024);
	private SkyTiles tiles;
	private final Map<Tool, ToolSettings> settings = new EnumMap<>(Tool.class);
	private Tool tool = Tool.BRUSH;
	private int primary = 0xFFFFFFFF;
	private int secondary = 0xFF0B1026;
	private float[] hsv = PixelOps.hsv(primary);

	// layout
	private int tbX;
	private int tbY;
	private int optX;
	private int optY;
	private int optW;
	private int vpX;
	private int vpY;
	private int vpW;
	private int vpH;
	private int rpX;
	private int rpY;
	private int rpW;
	private int rpH;
	private int pvH;
	private int svX;
	private int svY;
	private int svW;
	private int svH;
	private int alphaX;
	private int alphaW;

	// view
	private float zoom = -1;
	private float zoomTarget;
	private double zoomAnchorX;
	private double zoomAnchorY;
	private float viewX;
	private float viewY;
	private boolean seamView;
	private boolean repeat = true;
	private boolean wrapPaint = true;
	private boolean guides = true;
	private boolean view3d;
	private long lastFrameNanos;

	// 3D view
	private float yaw;
	private float pitch = 12;
	private float fov = 80;
	private GpuImage previewImage;
	private int[] previewPx;
	private int previewW;
	private int previewH;
	private long previewKey = Long.MIN_VALUE;
	private long previewAt;
	private final SkyView3d.Look look = new SkyView3d.Look();
	private int pvX;
	private int pvY;
	private int pvW;
	private int pvShownH;

	// interaction
	private final List<VeloUi.Hit> hits = new ArrayList<>();
	private List<String> tooltip = List.of();
	private Drag drag = Drag.NONE;
	private PackUi.SliderDrag slider;
	private SkyPaint.Stroke stroke;
	private double strokeEndX = Double.NaN;
	private double strokeEndY;
	private double startX;
	private double startY;
	private double curX;
	private double curY;
	private int dragButton;
	private int selectOp;
	private final List<Float> lassoPoints = new ArrayList<>();
	private double panStartX;
	private double panStartY;
	private float panViewX;
	private float panViewY;
	private Floating floating;
	// a gradient being dragged is painted for real, again and again, as often as the picture size allows
	private boolean shapeDirty;
	private long shapeAt;
	private long shapeCost;
	private int scaleCorner;
	private double grabX;
	private double grabY;
	private int clip0 = Integer.MIN_VALUE;
	private int clip1 = Integer.MAX_VALUE;

	// right panel
	private int tab;
	private final float[] tabScroll = new float[TABS.length];
	private final int[] tabHeight = new int[TABS.length];
	private List<ConfigField> skyFields;
	private List<String> skyNames = List.of();
	private boolean settingsChanged;
	private TextFieldWidget hexField;
	private TextFieldWidget nameField;
	private boolean settingHex;
	private String name = "My Skybox";
	private GpuImage hueImage;
	private GpuImage svImage;
	private float svHue = -1;

	private String status = "";
	private long statusAt;
	private boolean busy;
	private boolean finished;
	private boolean discardConfirmed;

	public SkyboxMakerScreen() {
		super(Text.literal("Skybox Maker"), 1180, 680);
		for (Tool t : Tool.values()) {
			settings.put(t, new ToolSettings());
		}
		settings.get(Tool.BRUSH).flow = 0.7f;
		settings.get(Tool.SMUDGE).size = 70;
		settings.get(Tool.SMUDGE).hardness = 0.25f;
		settings.get(Tool.SMUDGE).opacity = 0.75f;
		settings.get(Tool.BLUR).size = 90;
		settings.get(Tool.BLUR).hardness = 0.25f;
		settings.get(Tool.BLUR).opacity = 0.8f;
		settings.get(Tool.WAND).tolerance = 0.1f;
		if (RECENTS.isEmpty()) {
			RECENTS.add(0xFFFFFFFF);
			RECENTS.add(0xFF0B1026);
		}
		SkyboxModule module = SkyboxModule.get();
		if (module != null && !SkyboxModule.isPreset(module.currentSky()) && SkyboxModule.skyNames().contains(module.currentSky())) {
			// the skybox in use is one of the player's own: open it to keep working on it
			name = module.currentSky();
			openAsBase(name);
		}
	}

	// ---- layout ----

	private void computeLayout() {
		int x = contentX();
		int y = contentY();
		int w = contentWidth();
		int bottom = contentBottom();
		rpW = w >= 900 ? 204 : 176;
		tbX = x;
		tbY = y + 30;
		optX = x + 58;
		optY = y;
		optW = w - 58 - rpW - 12;
		vpX = optX;
		vpY = y + 30;
		vpW = optW;
		vpH = bottom - vpY;
		rpX = x + w - rpW;
		rpY = y;
		rpH = bottom - y;
		pvH = rpW * 9 / 16;
	}

	@Override
	protected void layoutContent() {
		computeLayout();
		this.clearChildren();
		hexField = new TextFieldWidget(this.textRenderer, rpX + 68, rpY + pvH + 39, rpW - 74, 12, Text.literal("Hex"));
		hexField.setDrawsBackground(false);
		hexField.setMaxLength(9);
		hexField.setChangedListener(v -> {
			if (settingHex) {
				return;
			}
			Integer parsed = parseHex(v);
			if (parsed != null) {
				primary = parsed;
				hsv = PixelOps.hsv(primary);
			}
		});
		addDrawableChild(hexField);
		nameField = new TextFieldWidget(this.textRenderer, rpX + 6, rpY + rpH - 37, rpW - 12, 12, Text.literal("Name"));
		nameField.setDrawsBackground(false);
		nameField.setMaxLength(40);
		settingHex = true;
		nameField.setText(name);
		settingHex = false;
		nameField.setChangedListener(v -> {
			if (!settingHex) {
				name = v;
			}
		});
		addDrawableChild(nameField);
		syncHex();
		if (zoom < 0) {
			fitView();
		}
	}

	private void syncHex() {
		if (hexField != null && !hexField.isFocused()) {
			settingHex = true;
			hexField.setText(String.format(Locale.ROOT, "#%06X%s", primary & 0xFFFFFF, (primary >>> 24) == 255 ? "" : String.format(Locale.ROOT, "%02X", primary >>> 24)));
			settingHex = false;
		}
	}

	private static Integer parseHex(String v) {
		String s = v.trim().replace("#", "");
		try {
			if (s.length() == 6) {
				return 0xFF000000 | Integer.parseUnsignedInt(s, 16);
			}
			if (s.length() == 8) {
				int rgb = Integer.parseUnsignedInt(s.substring(0, 6), 16);
				int a = Integer.parseUnsignedInt(s.substring(6), 16);
				return a << 24 | rgb;
			}
		} catch (NumberFormatException ignored) {
			// not a colour yet
		}
		return null;
	}

	private float fitZoom() {
		return Math.max(0.02f, Math.min(vpW * 0.94f / doc.width, vpH * 0.94f / doc.height));
	}

	private void fitView() {
		if (vpW <= 0) {
			return;
		}
		zoom = fitZoom();
		zoomTarget = zoom;
		viewX = vpX + (vpW - doc.width * zoom) / 2f;
		viewY = vpY + (vpH - doc.height * zoom) / 2f;
	}

	private void zoomBy(double mouseX, double mouseY, double steps) {
		float min = fitZoom() * 0.5f;
		zoomTarget = (float) Math.max(min, Math.min(48, zoomTarget * Math.pow(1.25, steps)));
		zoomAnchorX = mouseX;
		zoomAnchorY = mouseY;
	}

	private void setStatus(String s) {
		status = s;
		statusAt = System.currentTimeMillis();
	}

	private ToolSettings ts() {
		return settings.get(tool);
	}

	private int shift() {
		return seamView ? doc.width / 2 : 0;
	}

	/** Brushes and pictures go around the left / right edge (always in the seam view - that is what it is for). */
	private boolean wraps() {
		return wrapPaint || seamView;
	}

	private double imgX(double mouseX) {
		return (mouseX - viewX) / zoom - shift();
	}

	private double imgY(double mouseY) {
		return (mouseY - viewY) / zoom;
	}

	private float scrX(double imageX) {
		return viewX + (float) ((imageX + shift()) * zoom);
	}

	private float scrY(double imageY) {
		return viewY + (float) (imageY * zoom);
	}

	private double turn() {
		SkyboxModule module = SkyboxModule.get();
		return module == null ? 0 : module.look()[0];
	}

	// ---- rendering ----

	@Override
	protected void renderContentLayer(DrawContext context, int mouseX, int mouseY, float delta) {
		PackUi.frame();
		computeLayout();
		hits.clear();
		tooltip = List.of();
		long now = System.nanoTime();
		float dt = lastFrameNanos == 0 ? 0 : Math.min(0.1f, (now - lastFrameNanos) / 1e9f);
		lastFrameNanos = now;
		if (zoom > 0 && Math.abs(zoomTarget - zoom) > zoom * 0.0005f) {
			// smooth zoom towards the wheel's target, keeping the spot under the cursor where it is
			float next = zoom + (zoomTarget - zoom) * (float) (1 - Math.exp(-dt * 20));
			double px = (zoomAnchorX - viewX) / zoom;
			double py = (zoomAnchorY - viewY) / zoom;
			zoom = next;
			viewX = (float) (zoomAnchorX - px * zoom);
			viewY = (float) (zoomAnchorY - py * zoom);
		} else if (zoom > 0) {
			zoom = zoomTarget;
		}
		ensureImages();
		if (drag == Drag.SHAPE && shapeDirty && now - shapeAt > shapeCost * 2) {
			shapeDirty = false;
			applyGradient(false);
			shapeCost = System.nanoTime() - now;
			shapeAt = System.nanoTime();
		}
		drawToolbar(context, mouseX, mouseY);
		drawOptions(context, mouseX, mouseY);
		if (view3d) {
			drawBigView(context, mouseX, mouseY);
		} else {
			drawViewport(context, mouseX, mouseY);
		}
		drawRightPanel(context, mouseX, mouseY);
	}

	@Override
	protected void renderOverlayLayer(DrawContext context, int mouseX, int mouseY, float delta) {
		if (tooltip.isEmpty() || drag != Drag.NONE) {
			return;
		}
		int w = 0;
		List<Text> lines = new ArrayList<>();
		for (int i = 0; i < tooltip.size(); i++) {
			Text line = i == 0 ? MenuKit.uiBold(tooltip.get(i)) : MenuKit.ui(tooltip.get(i));
			lines.add(line);
			w = Math.max(w, this.textRenderer.getWidth(line));
		}
		w += 14;
		int h = lines.size() * 11 + 9;
		int x = Math.max(4, Math.min(mouseX + 10, this.width - w - 4));
		int y = Math.max(4, Math.min(mouseY + 14, this.height - h - 4));
		VeloDraw.shadow(context, x, y, w, h, 6, 8, 3, 0x80000000);
		VeloDraw.fillRounded(context, x, y, w, h, 6, 0xF2141419);
		VeloDraw.strokeRounded(context, x, y, w, h, 6, 0x24FFFFFF);
		for (int i = 0; i < lines.size(); i++) {
			MenuKit.text(context, this.textRenderer, lines.get(i), x + 7, y + 6 + i * 11, i == 0 ? MenuKit.TEXT : MenuKit.TEXT_2);
		}
	}

	private void ensureImages() {
		if (tiles == null) {
			tiles = new SkyTiles(doc);
		}
		if (hueImage == null) {
			hueImage = new GpuImage("skybox maker hue", 1, 96);
			int[] hue = new int[96];
			for (int i = 0; i < 96; i++) {
				hue[i] = PixelOps.fromHsv(i * 360f / 95f, 1, 1, 255);
			}
			hueImage.upload(hue);
		}
		if (svImage == null) {
			svImage = new GpuImage("skybox maker saturation", 48, 48);
		}
		if (svHue != hsv[0]) {
			svHue = hsv[0];
			int[] sv = new int[48 * 48];
			for (int y = 0; y < 48; y++) {
				for (int x = 0; x < 48; x++) {
					sv[y * 48 + x] = PixelOps.fromHsv(svHue, x / 47f, 1 - y / 47f, 255);
				}
			}
			svImage.upload(sv);
		}
	}

	private void hit(VeloUi.Hit h) {
		int y0 = Math.max(h.y(), clip0);
		int y1 = Math.min(h.y() + h.height(), clip1);
		if (y1 > y0 && h.width() > 0) {
			hits.add(y0 == h.y() && y1 == h.y() + h.height() ? h : new VeloUi.Hit(h.x(), y0, h.width(), y1 - y0, h.action()));
		}
	}

	private boolean over(int mouseX, int mouseY, int x, int y, int w, int h) {
		return VeloUi.inside(mouseX, mouseY, x, y, w, h) && mouseY >= clip0 && mouseY < clip1;
	}

	// ---- toolbar ----

	private void drawToolbar(DrawContext context, int mouseX, int mouseY) {
		int size = 22;
		Tool[] tools = Tool.values();
		int rows = (tools.length + 1) / 2;
		VeloDraw.fillRounded(context, tbX - 2, tbY - 2, 54, rows * 24 + 4, 8, 0x0CFFFFFF);
		for (int i = 0; i < tools.length; i++) {
			Tool t = tools[i];
			int x = tbX + (i % 2) * 24 + 2;
			int y = tbY + (i / 2) * 24;
			hit(PackUi.iconButton(context, x, y, size, t.glyph, tool == t, mouseX, mouseY, () -> selectTool(t)));
			if (VeloUi.inside(mouseX, mouseY, x, y, size, size)) {
				tooltip = List.of(t.label + "  (" + t.key + ")", t.hint);
			}
		}
		int y = tbY + rows * 24 + 10;
		VeloDraw.fillRounded(context, tbX + 18, y + 14, 26, 26, 5, 0xFF2C2C33);
		swatch(context, tbX + 18, y + 14, 26, secondary);
		VeloDraw.fillRounded(context, tbX + 4, y, 28, 28, 5, 0xFF2C2C33);
		swatch(context, tbX + 4, y, 28, primary);
		VeloDraw.strokeRounded(context, tbX + 4, y, 28, 28, 5, 0xC0FFFFFF);
		hit(new VeloUi.Hit(tbX, y, 50, 42, this::swapColors));
		if (VeloUi.inside(mouseX, mouseY, tbX, y, 50, 42)) {
			tooltip = List.of("Brush colour / second colour", "Press X to swap. Gradients run from the first to the second.");
		}
		int uy = y + 52;
		hit(PackUi.iconButton(context, tbX + 2, uy, size, "undo", false, mouseX, mouseY, this::undo));
		hit(PackUi.iconButton(context, tbX + 26, uy, size, "redo", false, mouseX, mouseY, this::redo));
		if (VeloUi.inside(mouseX, mouseY, tbX + 2, uy, 46, size)) {
			tooltip = List.of("Undo (Ctrl+Z) / Redo (Ctrl+Y)", doc.undoCount() + " steps back, " + doc.redoCount() + " forward");
		}
	}

	private void swatch(DrawContext context, int x, int y, int s, int c) {
		int half = s / 2;
		context.fill(x + 2, y + 2, x + half, y + half, 0xFF55555E);
		context.fill(x + half, y + half, x + s - 2, y + s - 2, 0xFF55555E);
		context.fill(x + 2, y + half, x + half, y + s - 2, 0xFF3A3A42);
		context.fill(x + half, y + 2, x + s - 2, y + half, 0xFF3A3A42);
		VeloDraw.fillRounded(context, x + 1, y + 1, s - 2, s - 2, 4, c);
	}

	private void selectTool(Tool t) {
		tool = t;
	}

	private void swapColors() {
		int t = primary;
		primary = secondary;
		secondary = t;
		hsv = PixelOps.hsv(primary);
		syncHex();
	}

	private void setPrimary(int c) {
		primary = c;
		hsv = PixelOps.hsv(c);
		syncHex();
	}

	private void rememberColor(int c) {
		RECENTS.remove(c);
		RECENTS.addFirst(c);
		while (RECENTS.size() > 18) {
			RECENTS.removeLast();
		}
	}

	// ---- options bar ----

	private void drawOptions(DrawContext context, int mouseX, int mouseY) {
		int x = optX;
		int y = optY;
		// view switches sit at the right end
		int right = optX + optW;
		int bx = right - 22;
		bx = viewButton(context, bx, y, "fit", false, mouseX, mouseY, this::fitView, "Fit the picture (0)", "Scroll to zoom to the cursor.");
		bx = viewButton(context, bx, y, "globe", view3d, mouseX, mouseY, () -> view3d = !view3d, "3D view (P)",
				"The sky as the game shows it - drag to look around.");
		bx = viewButton(context, bx, y, "compass", guides, mouseX, mouseY, () -> guides = !guides, "Guides (O)",
				"Horizon, compass directions, the sun's path and the stretched areas.");
		bx = viewButton(context, bx, y, "repeat", wraps(), mouseX, mouseY, () -> wrapPaint = !wrapPaint, "Paint around the edge",
				"Brushes and pictures that leave on one side come back in on the other.");
		bx = viewButton(context, bx, y, "tile", repeat, mouseX, mouseY, () -> repeat = !repeat, "Show neighbours",
				"Repeats the picture to the left and right, the way the sky closes up.");
		bx = viewButton(context, bx, y, "seam", seamView, mouseX, mouseY, this::toggleSeamView, "Seam in the middle (F)",
				"Shifts the view by half: the line where left and right meet sits in the middle and can be painted over.");
		String zoomLabel = Math.round(zoom * realScale() * 100) + "%";
		Text zoomText = MenuKit.small(zoomLabel);
		int zw = this.textRenderer.getWidth(zoomText);
		MenuKit.text(context, this.textRenderer, zoomText, bx + 18 - zw, y + 9, MenuKit.TEXT_3);
		int limit = bx + 10 - zw - 8;

		if (floating != null) {
			x = pill(context, x, y, limit, "Place", 1, this::placeFloating, mouseX, mouseY);
			x = pill(context, x, y, limit, "Cancel", 0, this::cancelFloating, mouseX, mouseY);
			x += 6;
			x = pill(context, x, y, limit, "Fill the sky", 0, () -> fitFloating(0), mouseX, mouseY);
			x = pill(context, x, y, limit, "Full width", 0, () -> fitFloating(1), mouseX, mouseY);
			x = pill(context, x, y, limit, "Real size", 0, () -> fitFloating(2), mouseX, mouseY);
			x = pill(context, x, y, limit, "Flip", 0, this::flipFloating, mouseX, mouseY);
			if (x + 150 < limit) {
				MenuKit.text(context, this.textRenderer, MenuKit.small("Drag to move, corners scale (Shift: free)"), x + 6, y + 9, MenuKit.TEXT_3);
			}
			return;
		}
		ToolSettings s = ts();
		switch (tool) {
			case BRUSH, ERASER, SMUDGE, BLUR -> {
				x = inlineSlider(context, x, y, limit, "size", "Size", Math.round(s.size) + " px", Math.sqrt((s.size - 1) / 799.0), 0, 1,
						v -> s.size = (float) (1 + v * v * 799), mouseX, mouseY);
				x = inlineSlider(context, x, y, limit, "hard", "Hardness", Math.round(s.hardness * 100) + "%", s.hardness, 0, 1,
						v -> s.hardness = (float) v, mouseX, mouseY);
				boolean paints = tool == Tool.BRUSH || tool == Tool.ERASER;
				x = inlineSlider(context, x, y, limit, "op", paints ? "Opacity" : "Strength", Math.round(s.opacity * 100) + "%", s.opacity, 0.02, 1,
						v -> s.opacity = (float) v, mouseX, mouseY);
				if (paints) {
					x = inlineSlider(context, x, y, limit, "flow", "Flow", Math.round(s.flow * 100) + "%", s.flow, 0.03, 1, v -> s.flow = (float) v,
							mouseX, mouseY);
				}
			}
			case FILL, WAND -> {
				x = inlineSlider(context, x, y, limit, "tol", "Tolerance", Math.round(s.tolerance * 100) + "%", s.tolerance, 0, 1,
						v -> s.tolerance = (float) v, mouseX, mouseY);
				if (tool == Tool.FILL) {
					x = inlineSlider(context, x, y, limit, "op", "Opacity", Math.round(s.opacity * 100) + "%", s.opacity, 0.02, 1,
							v -> s.opacity = (float) v, mouseX, mouseY);
				}
				x = pill(context, x, y, limit, "Connected", s.contiguous ? 1 : 0, () -> s.contiguous = !s.contiguous, mouseX, mouseY);
				x = pill(context, x, y, limit, "All layers", s.allLayers ? 1 : 0, () -> s.allLayers = !s.allLayers, mouseX, mouseY);
				if (tool == Tool.WAND) {
					x = selectionPills(context, x + 6, y, limit, mouseX, mouseY);
				}
			}
			case GRADIENT, RADIAL -> {
				x = inlineSlider(context, x, y, limit, "op", "Opacity", Math.round(s.opacity * 100) + "%", s.opacity, 0.02, 1,
						v -> s.opacity = (float) v, mouseX, mouseY);
				x = pill(context, x, y, limit, s.toTransparent ? "Colour to clear" : "Colour to second", 0, () -> s.toTransparent = !s.toTransparent,
						mouseX, mouseY);
				x = pill(context, x, y, limit, "Smooth", s.smooth ? 1 : 0, () -> s.smooth = !s.smooth, mouseX, mouseY);
			}
			case SELECT, LASSO, MOVE -> x = selectionPills(context, x, y, limit, mouseX, mouseY);
			default -> {
			}
		}
		if (x + 120 < limit) {
			Text hint = MenuKit.fit(this.textRenderer, MenuKit.small(tool.hint), limit - x - 8);
			MenuKit.text(context, this.textRenderer, hint, x + 6, y + 9, MenuKit.TEXT_3);
		}
	}

	private int selectionPills(DrawContext context, int x, int y, int limit, int mouseX, int mouseY) {
		x = pill(context, x, y, limit, "All", 0, this::selectAll, mouseX, mouseY);
		x = pill(context, x, y, limit, "None", 0, this::deselect, mouseX, mouseY);
		x = pill(context, x, y, limit, "Invert", 0, this::invertSelection, mouseX, mouseY);
		return x;
	}

	private int viewButton(DrawContext context, int x, int y, String glyph, boolean on, int mouseX, int mouseY, Runnable action, String title,
			String hint) {
		hit(PackUi.iconButton(context, x, y + 2, 20, glyph, on, mouseX, mouseY, action));
		if (VeloUi.inside(mouseX, mouseY, x, y + 2, 20, 20)) {
			tooltip = List.of(title, hint);
		}
		return x - 23;
	}

	private int pill(DrawContext context, int x, int y, int limit, String label, int tone, Runnable action, int mouseX, int mouseY) {
		int w = this.textRenderer.getWidth(MenuKit.uiBold(label)) + 14;
		if (x + w > limit) {
			return x;
		}
		hit(PackUi.button(context, x, y + 3, w, 18, label, tone, true, mouseX, mouseY, action));
		return x + w + 3;
	}

	private int inlineSlider(DrawContext context, int x, int y, int limit, String id, String label, String value, double v, double min, double max,
			java.util.function.DoubleConsumer set, int mouseX, int mouseY) {
		int w = 92;
		if (x + w > limit) {
			return x;
		}
		hit(PackUi.slider(context, "sky:" + tool + id, x, y, w, label, value, v, min, max, mouseX, mouseY, slider, set, this::startSlider));
		return x + w + 12;
	}

	private void startSlider(PackUi.SliderDrag s) {
		slider = s;
		drag = Drag.SLIDER;
	}

	private float realScale() {
		MinecraftClient client = MinecraftClient.getInstance();
		return Math.max(0.5f, client.getWindow().getWidth() / (float) Math.max(1, this.width));
	}

	private void toggleSeamView() {
		// keep looking at the same part of the picture
		float before = shift() * zoom;
		seamView = !seamView;
		viewX += before - shift() * zoom;
		if (viewX + doc.width * zoom < vpX + 40 || viewX > vpX + vpW - 40) {
			viewX = vpX + (vpW - doc.width * zoom) / 2f;
		}
	}

	// ---- canvas ----

	private void drawViewport(DrawContext context, int mouseX, int mouseY) {
		VeloDraw.fillRounded(context, vpX, vpY, vpW, vpH, 8, 0xFF16161B);
		context.enableScissor(vpX + 1, vpY + 1, vpX + vpW - 1, vpY + vpH - 1);
		int w = Math.round(doc.width * zoom);
		int h = Math.round(doc.height * zoom);
		int ix = Math.round(viewX);
		int iy = Math.round(viewY);
		VeloDraw.shadow(context, ix, iy, w, h, 2, 10, 3, 0x70000000);
		tiles.sync();
		tiles.draw(context, viewX, viewY, zoom, realScale(), shift(), repeat ? 1 : 0, new int[] {vpX, vpY, vpW, vpH});
		if (floating != null) {
			drawFloating(context);
		}
		if (guides) {
			drawGuides(context, ix, iy, w, h);
		}
		if (drag == Drag.SELECT) {
			float x0 = scrX(Math.min(startX, curX));
			float y0 = scrY(Math.min(startY, curY));
			VeloDraw.strokeRect(context, Math.round(x0), Math.round(y0), Math.max(1, Math.round((float) Math.abs(curX - startX) * zoom)),
					Math.max(1, Math.round((float) Math.abs(curY - startY) * zoom)), 0xFFFFFFFF);
		}
		if (drag == Drag.LASSO && lassoPoints.size() >= 4) {
			for (int i = 2; i < lassoPoints.size(); i += 2) {
				VeloDraw.line(context, scrX(lassoPoints.get(i - 2)), scrY(lassoPoints.get(i - 1)), scrX(lassoPoints.get(i)), scrY(lassoPoints.get(i + 1)),
						1f, 0xFFFFFFFF);
			}
		}
		if (drag == Drag.SHAPE) {
			float x0 = scrX(startX);
			float y0 = scrY(startY);
			float x1 = scrX(curX);
			float y1 = scrY(curY);
			VeloDraw.line(context, x0, y0, x1, y1, 1.5f, 0xFFFFFFFF);
			if (tool == Tool.RADIAL) {
				float r = (float) Math.hypot(x1 - x0, y1 - y0);
				if (r > 2) {
					ring(context, x0, y0, r, 0xA0FFFFFF);
				}
			}
			VeloDraw.fillCircle(context, x0, y0, 4.5f, 0xFFFFFFFF);
			VeloDraw.fillCircle(context, x0, y0, 3.5f, primary | 0xFF000000);
			VeloDraw.fillCircle(context, x1, y1, 4.5f, 0xFFFFFFFF);
			VeloDraw.fillCircle(context, x1, y1, 3.5f, ts().toTransparent ? 0xFF3A3A42 : secondary | 0xFF000000);
		}
		boolean inViewport = VeloUi.inside(mouseX, mouseY, vpX, vpY, vpW, vpH);
		if (tool.strokes() && floating == null && (inViewport && drag == Drag.NONE || drag == Drag.PAINT)) {
			float r = Math.max(1.5f, ts().size / 2f * zoom);
			ring(context, mouseX, mouseY, r + 1, 0x90000000);
			ring(context, mouseX, mouseY, r, 0xE0FFFFFF);
			float inner = r * ts().hardness;
			if (inner > 3 && r - inner > 3) {
				ring(context, mouseX, mouseY, inner, 0x50FFFFFF);
			}
		}
		context.disableScissor();
		drawScrollbars(context, mouseX, mouseY);
		drawStatus(context, mouseX, mouseY, inViewport);
	}

	/** A thin circle; big ones (a large brush zoomed in) are drawn as a polygon of straight pieces. */
	private void ring(DrawContext context, float cx, float cy, float r, int color) {
		if (r <= 120) {
			VeloDraw.strokeArc(context, cx, cy, r, 1f, 0, 360, color);
			return;
		}
		if (r > 6000) {
			return;
		}
		int n = 96;
		float px = cx + r;
		float py = cy;
		for (int i = 1; i <= n; i++) {
			double a = i * 2 * Math.PI / n;
			float x = cx + (float) Math.cos(a) * r;
			float y = cy + (float) Math.sin(a) * r;
			// only the pieces near the viewport
			if (Math.max(px, x) >= vpX && Math.min(px, x) <= vpX + vpW && Math.max(py, y) >= vpY && Math.min(py, y) <= vpY + vpH) {
				VeloDraw.line(context, px, py, x, y, 1f, color);
			}
			px = x;
			py = y;
		}
	}

	private void drawStatus(DrawContext context, int mouseX, int mouseY, boolean inViewport) {
		int px = Math.floorMod((int) Math.floor(imgX(mouseX)), doc.width);
		int py = (int) Math.floor(imgY(mouseY));
		double rawX = (mouseX - viewX) / zoom;
		boolean onImage = inViewport && py >= 0 && py < doc.height && (repeat || (rawX >= 0 && rawX < doc.width));
		String info;
		int chip = 0;
		if (!status.isEmpty() && System.currentTimeMillis() - statusAt < 5000) {
			info = status;
		} else if (onImage) {
			int c = doc.comp[py * doc.width + px];
			double heading = ((px + 0.5) / doc.width - 0.5 - turn()) * 360;
			heading = heading - Math.floor(heading / 360) * 360;
			double elevation = (0.5 - (py + 0.5) / doc.height) * 180;
			info = px + ", " + py + "   " + compass(heading) + " " + Math.round(heading) + "°, " + (elevation >= 0 ? "+" : "") + Math.round(elevation)
					+ "°   " + ((c >>> 24) == 0 ? "clear" : String.format(Locale.ROOT, "#%06X", c & 0xFFFFFF));
			chip = (c >>> 24) == 0 ? 0 : c | 0xFF000000;
		} else {
			info = doc.width + " x " + doc.height + "   " + doc.layers.size() + (doc.layers.size() == 1 ? " layer" : " layers") + (doc.dirty ? "   not saved" : "");
		}
		Text infoText = MenuKit.small(info);
		int iw = this.textRenderer.getWidth(infoText) + 12;
		VeloDraw.fillRounded(context, vpX + 6, vpY + vpH - 24, iw, 13, 4, 0xD0101014);
		MenuKit.text(context, this.textRenderer, infoText, vpX + 12, vpY + vpH - 21, MenuKit.TEXT_2);
		if (chip != 0) {
			VeloDraw.fillRounded(context, vpX + 10 + iw, vpY + vpH - 24, 13, 13, 4, chip);
		}
	}

	private static String compass(double heading) {
		String[] names = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};
		return names[(int) Math.floor((heading + 22.5) / 45) % 8];
	}

	private void drawScrollbars(DrawContext context, int mouseX, int mouseY) {
		float total = doc.width * zoom;
		if (total > vpW) {
			int track = vpW - 16;
			int bar = Math.max(24, Math.round(track * vpW / total));
			float t = Math.max(0, Math.min(1, (vpX - viewX) / (total - vpW)));
			int bx = vpX + 4 + Math.round((track - bar) * t);
			boolean hot = drag == Drag.SCROLL_H || VeloUi.inside(mouseX, mouseY, vpX, vpY + vpH - 8, vpW, 8);
			VeloDraw.fillRounded(context, bx, vpY + vpH - 6, bar, 4, 2, hot ? 0xA0FFFFFF : 0x48FFFFFF);
			hit(new VeloUi.Hit(vpX, vpY + vpH - 8, vpW - 10, 8, () -> {
				drag = Drag.SCROLL_H;
				scrollTo(mouseX, mouseY);
			}));
		}
		float totalY = doc.height * zoom;
		if (totalY > vpH) {
			int track = vpH - 16;
			int bar = Math.max(24, Math.round(track * vpH / totalY));
			float t = Math.max(0, Math.min(1, (vpY - viewY) / (totalY - vpH)));
			int by = vpY + 4 + Math.round((track - bar) * t);
			boolean hot = drag == Drag.SCROLL_V || VeloUi.inside(mouseX, mouseY, vpX + vpW - 8, vpY, 8, vpH);
			VeloDraw.fillRounded(context, vpX + vpW - 6, by, 4, bar, 2, hot ? 0xA0FFFFFF : 0x48FFFFFF);
			hit(new VeloUi.Hit(vpX + vpW - 8, vpY, 8, vpH - 10, () -> {
				drag = Drag.SCROLL_V;
				scrollTo(mouseX, mouseY);
			}));
		}
	}

	private void scrollTo(double mouseX, double mouseY) {
		if (drag == Drag.SCROLL_H) {
			float total = doc.width * zoom;
			float t = (float) Math.max(0, Math.min(1, (mouseX - vpX - 8) / Math.max(1, vpW - 16)));
			viewX = vpX - t * (total - vpW);
		} else if (drag == Drag.SCROLL_V) {
			float total = doc.height * zoom;
			float t = (float) Math.max(0, Math.min(1, (mouseY - vpY - 8) / Math.max(1, vpH - 16)));
			viewY = vpY - t * (total - vpH);
		}
	}

	/** A vertical guide at panorama position u (0..1): its screen x, or -1 when it is outside the viewport. */
	private int guideX(double u, int ix) {
		double x = (u - Math.floor(u)) * doc.width;
		int sx = ix + Math.round((float) (Math.floorMod((long) Math.round(x) + shift(), (long) doc.width) * zoom));
		return sx < vpX || sx >= vpX + vpW ? -1 : sx;
	}

	private void dashV(DrawContext context, int x, int y0, int y1, int color, int dash) {
		y0 = Math.max(y0, vpY);
		y1 = Math.min(y1, vpY + vpH);
		if (dash <= 0) {
			if (y1 > y0) {
				context.fill(x, y0, x + 1, y1, color);
			}
			return;
		}
		for (int y = y0; y < y1; y += dash * 2) {
			context.fill(x, y, x + 1, Math.min(y1, y + dash), color);
		}
	}

	private void label(DrawContext context, String s, int x, int y, int color) {
		Text t = MenuKit.small(s);
		int w = this.textRenderer.getWidth(t);
		VeloDraw.fillRounded(context, x - 3, y - 2, w + 6, 11, 3, 0xA0101014);
		MenuKit.text(context, this.textRenderer, t, x, y, color);
	}

	private void drawGuides(DrawContext context, int ix, int iy, int w, int h) {
		int x0 = Math.max(vpX, ix);
		int x1 = Math.min(vpX + vpW, ix + w);
		if (x1 <= x0) {
			return;
		}
		int top = Math.max(vpY, iy);
		int bottom = Math.min(vpY + vpH, iy + h);
		// the stretched caps: everything in the top / bottom rows ends up squeezed around straight up / down
		int cap = Math.round(h / 6f);
		if (iy + cap > vpY) {
			context.fill(x0, top, x1, Math.min(bottom, iy + cap), 0x1AFF5078);
			label(context, "Straight up - stretched: keep it simple here, the top row is one single point", x0 + 8, Math.max(top, iy) + 5, 0xFFFFB0C0);
		}
		if (iy + h - cap < vpY + vpH) {
			context.fill(x0, Math.max(top, iy + h - cap), x1, bottom, 0x1AFF5078);
			label(context, "Straight down - stretched, and hidden by the ground most of the time", x0 + 8, Math.min(bottom, iy + h) - 14, 0xFFFFB0C0);
		}
		// latitude lines
		for (int deg = -60; deg <= 60; deg += 30) {
			int y = iy + Math.round(h * (0.5f - deg / 180f));
			if (y < vpY || y >= vpY + vpH) {
				continue;
			}
			if (deg == 0) {
				context.fill(x0, y, x1, y + 1, 0xD0FFFFFF);
				label(context, "Horizon", x0 + 8, y - 13, 0xFFFFFFFF);
				label(context, "below: mostly behind terrain", x0 + 8, y + 5, MenuKit.TEXT_2);
			} else {
				for (int x = x0; x < x1; x += 8) {
					context.fill(x, y, Math.min(x1, x + 3), y + 1, 0x50FFFFFF);
				}
				label(context, (deg > 0 ? "+" : "") + deg + "°", x1 - 34, y - 5, MenuKit.TEXT_3);
			}
		}
		// compass: north is the middle of the panorama (turned by the Rotation setting)
		double turn = turn();
		String[] names = {"S", "W", "N", "E"};
		int horizon = iy + h / 2;
		for (int i = 0; i < 4; i++) {
			int gx = guideX(i * 0.25 + turn, ix);
			if (gx < 0) {
				continue;
			}
			boolean sunSide = i == 1 || i == 3;
			dashV(context, gx, iy, iy + h, sunSide ? 0x30FFFFFF : 0x60FFFFFF, 0);
			label(context, names[i], gx - 3, Math.max(top + 18, Math.min(bottom - 30, horizon - 26)), 0xFFFFFFFF);
			if (sunSide) {
				// the sun and the moon rise straight up in the east, pass overhead and sink in the west
				dashV(context, gx + 1, iy, iy + h / 2, 0xE0FFC850, 5);
				dashV(context, gx - 1, iy, iy + h / 2, 0xE0FFC850, 5);
				for (int deg = 0; deg <= 60; deg += 30) {
					float sy = iy + h * (0.5f - deg / 180f);
					if (sy > vpY + 4 && sy < vpY + vpH - 4) {
						VeloDraw.fillCircle(context, gx + 0.5f, sy, 4f, 0xFF101014);
						VeloDraw.fillCircle(context, gx + 0.5f, sy, 3f, 0xFFFFC850);
					}
				}
				label(context, i == 3 ? "Sunrise, moonrise" : "Sunset, moonset", gx + 8, Math.max(top + 18, Math.min(bottom - 30, horizon - 26)), 0xFFFFD890);
			}
		}
		// the seam: where the left and the right edge meet
		int seam = ix + Math.round(shift() * zoom);
		for (int sx : seamView ? new int[] {seam} : new int[] {ix, ix + w - 1}) {
			if (sx >= vpX && sx < vpX + vpW) {
				dashV(context, sx, iy, iy + h, 0xE050D0FF, 3);
			}
		}
		if (seam >= vpX && seam < vpX + vpW - 40) {
			label(context, "Seam", seam + 6, Math.min(bottom - 30, Math.max(top + 18, iy + h - cap - 16)), 0xFF9FE4FF);
		}
	}

	private void drawFloating(DrawContext context) {
		Floating f = floating;
		if (f.image == null) {
			f.image = new GpuImage("skybox maker piece", f.tw, f.th);
			f.image.upload(f.small);
		}
		double w = f.w * f.sx;
		double h = f.h * f.sy;
		int cw = Math.round(doc.width * zoom);
		if (!repeat) {
			// without neighbours shown, a piece hanging over the edge only shows where it lands
			int ix = Math.round(viewX);
			context.enableScissor(Math.max(vpX + 1, ix), vpY + 1, Math.min(vpX + vpW - 1, ix + cw), vpY + vpH - 1);
		}
		for (int copy = wraps() ? -1 : 0; copy <= (wraps() ? 1 : 0); copy++) {
			float x = scrX(f.cx - w / 2) + copy * doc.width * zoom;
			float y = scrY(f.cy - h / 2);
			context.getMatrices().pushMatrix();
			context.getMatrices().translate(x, y);
			context.getMatrices().scale((float) (w * zoom / f.tw), (float) (h * zoom / f.th));
			if (copy == 0) {
				f.image.draw(context, 0, 0, f.tw, f.th);
			} else {
				f.image.drawTinted(context, 0, 0, f.tw, f.th, 0xC0FFFFFF);
			}
			context.getMatrices().popMatrix();
		}
		if (!repeat) {
			context.disableScissor();
		}
		int bx = Math.round(scrX(f.cx - w / 2));
		int by = Math.round(scrY(f.cy - h / 2));
		int bw = Math.max(1, Math.round((float) (w * zoom)));
		int bh = Math.max(1, Math.round((float) (h * zoom)));
		VeloDraw.strokeRect(context, bx - 1, by - 1, bw + 2, bh + 2, 0xB0000000);
		VeloDraw.strokeRect(context, bx, by, bw, bh, 0xFFFFFFFF);
		for (int c = 0; c < 4; c++) {
			int hx = c % 2 == 0 ? bx : bx + bw;
			int hy = c < 2 ? by : by + bh;
			context.fill(hx - 4, hy - 4, hx + 4, hy + 4, 0xFF101014);
			context.fill(hx - 3, hy - 3, hx + 3, hy + 3, 0xFFFFFFFF);
		}
	}

	// ---- 3D view ----

	private void updateLook() {
		SkyboxModule module = SkyboxModule.get();
		if (module == null) {
			return;
		}
		double[] l = module.look();
		look.turn = l[0];
		look.brightness = (float) l[1];
		look.saturation = (float) l[2];
		look.tintR = (float) l[3];
		look.tintG = (float) l[4];
		look.tintB = (float) l[5];
	}

	/** Renders the 3D view into its image when something it shows changed (at most every 40 ms while painting). */
	private void renderView(int w, int h) {
		updateLook();
		Floating f = floating;
		long key = doc.revision * 31 + Float.floatToIntBits(yaw) * 17L + Float.floatToIntBits(pitch) * 13L + Float.floatToIntBits(fov) * 7L
				+ Double.hashCode(look.turn) + Float.floatToIntBits(look.brightness) * 3L + Float.floatToIntBits(look.saturation) * 5L
				+ Float.floatToIntBits(look.tintR + look.tintG * 2 + look.tintB * 4) + (guides ? 1 : 0)
				+ (f == null ? 0 : Double.hashCode(f.cx) + Double.hashCode(f.cy) * 3L + Double.hashCode(f.sx) * 5L + Double.hashCode(f.sy) * 7L + f.px.hashCode());
		boolean resized = previewImage == null || previewW != w || previewH != h;
		if (resized) {
			if (previewImage != null) {
				previewImage.release();
			}
			previewImage = new GpuImage("skybox maker 3d view", w, h);
			previewPx = new int[w * h];
			previewW = w;
			previewH = h;
		}
		long now = System.currentTimeMillis();
		if (!resized && (key == previewKey || (drag == Drag.PAINT && now - previewAt < 40))) {
			return;
		}
		previewKey = key;
		previewAt = now;
		SkyView3d.Overlay overlay = null;
		if (f != null) {
			int dw = doc.width;
			overlay = (x, y) -> {
				double dx = x - f.cx;
				dx -= dw * Math.floor(dx / dw + 0.5);
				double lx = dx / f.sx + f.w / 2.0;
				double ly = (y - f.cy) / f.sy + f.h / 2.0;
				if (lx < 0 || ly < 0 || lx >= f.w || ly >= f.h) {
					return 0;
				}
				return f.small[Math.min(f.th - 1, (int) (ly * f.th / f.h)) * f.tw + Math.min(f.tw - 1, (int) (lx * f.tw / f.w))];
			};
		}
		SkyView3d.render(previewPx, w, h, yaw, pitch, fov, doc, look, overlay, guides);
		previewImage.upload(previewPx);
	}

	private void drawView(DrawContext context, int x, int y, int w, int h, int maxW) {
		float scale = Math.min(realScale(), maxW / (float) w);
		int rw = Math.max(64, Math.round(w * scale));
		int rh = Math.max(36, Math.round(h * scale));
		renderView(rw, rh);
		previewImage.draw(context, x, y, w, h);
		pvX = x;
		pvY = y;
		pvW = w;
		pvShownH = h;
		if (guides) {
			// compass letters where the directions are in the view
			String[] names = {"N", "E", "S", "W"};
			double[][] dirs = {{0, 0, -1}, {1, 0, 0}, {0, 0, 1}, {-1, 0, 0}};
			for (int i = 0; i < 4; i++) {
				float[] p = SkyView3d.project(yaw, pitch, fov, w, h, dirs[i][0], dirs[i][1], dirs[i][2]);
				if (p != null && p[0] > 8 && p[0] < w - 8 && p[1] > 14 && p[1] < h - 4) {
					label(context, names[i], x + Math.round(p[0]) - 3, y + Math.round(p[1]) - 13, 0xFFFFFFFF);
				}
			}
		}
	}

	private void drawBigView(DrawContext context, int mouseX, int mouseY) {
		VeloDraw.fillRounded(context, vpX, vpY, vpW, vpH, 8, 0xFF16161B);
		context.enableScissor(vpX + 1, vpY + 1, vpX + vpW - 1, vpY + vpH - 1);
		drawView(context, vpX + 1, vpY + 1, vpW - 2, vpH - 2, 560);
		context.disableScissor();
		String info = !status.isEmpty() && System.currentTimeMillis() - statusAt < 5000 ? status
				: "Looking " + compass(Math.floorMod(Math.round(yaw), 360)) + ", " + (pitch >= 0 ? "+" : "") + Math.round(pitch) + "°   field of view "
						+ Math.round(fov) + "°   drag to look, scroll to zoom";
		Text infoText = MenuKit.small(info);
		int iw = this.textRenderer.getWidth(infoText) + 12;
		VeloDraw.fillRounded(context, vpX + 6, vpY + vpH - 19, iw, 13, 4, 0xD0101014);
		MenuKit.text(context, this.textRenderer, infoText, vpX + 12, vpY + vpH - 16, MenuKit.TEXT_2);
	}

	// ---- right panel ----

	private void drawRightPanel(DrawContext context, int mouseX, int mouseY) {
		int x = rpX;
		int y = rpY;
		int w = rpW;
		// the small 3D view (or the whole panorama while the big 3D view is open)
		VeloDraw.fillRounded(context, x - 1, y - 1, w + 2, pvH + 2, 6, 0xFF16161B);
		if (view3d) {
			context.enableScissor(x, y, x + w, y + pvH);
			tiles.sync();
			float z = w / (float) doc.width;
			int ph = Math.round(doc.height * z);
			tiles.draw(context, x, y + (pvH - ph) / 2f, z, realScale(), shift(), 0, new int[] {x, y, w, pvH});
			context.disableScissor();
			hit(new VeloUi.Hit(x, y, w, pvH, () -> view3d = false));
			if (VeloUi.inside(mouseX, mouseY, x, y, w, pvH)) {
				tooltip = List.of("Back to the canvas (P)");
			}
		} else {
			drawView(context, x, y, w, pvH, 420);
			hit(new VeloUi.Hit(x, y, w, pvH, () -> drag = Drag.LOOK));
			if (VeloUi.inside(mouseX, mouseY, x, y, w, pvH)) {
				tooltip = List.of("The sky in the game", "Drag to look around, scroll to zoom.", "P opens it large.");
			}
		}
		// tabs
		int tabY = y + pvH + 8;
		int tabW = w / TABS.length;
		VeloDraw.fillRounded(context, x, tabY, w, 16, 6, 0x0DFFFFFF);
		for (int i = 0; i < TABS.length; i++) {
			int tx = x + i * tabW;
			boolean on = tab == i;
			if (on) {
				VeloDraw.fillRounded(context, tx + 1, tabY + 1, tabW - 2, 14, 5, VeloStyle.accent());
			}
			Text label = on ? MenuKit.uiBold(TABS[i]) : MenuKit.ui(TABS[i]);
			MenuKit.text(context, this.textRenderer, label, tx + (tabW - this.textRenderer.getWidth(label)) / 2, tabY + 4,
					on ? VeloStyle.onAccent() : MenuKit.TEXT_2);
			int index = i;
			hit(new VeloUi.Hit(tx, tabY, tabW, 16, () -> switchTab(index)));
		}
		int top = tabY + 22;
		int saveY = rpY + rpH - 18;
		int nameY = saveY - 24;
		int bottom = nameY - 6;
		if (hexField != null) {
			hexField.visible = tab == 0;
		}
		context.enableScissor(x - 2, top - 2, x + w + 2, bottom);
		clip0 = top - 2;
		clip1 = bottom;
		float max = Math.max(0, tabHeight[tab] - (bottom - top));
		tabScroll[tab] = Math.max(0, Math.min(max, tabScroll[tab]));
		int cy = top - Math.round(tabScroll[tab]);
		int end = switch (tab) {
			case 0 -> drawColorTab(context, x, cy, w, mouseX, mouseY);
			case 1 -> drawLayersTab(context, x, cy, w, mouseX, mouseY);
			case 2 -> drawSkyTab(context, x, cy, w, mouseX, mouseY);
			default -> drawFileTab(context, x, cy, w, mouseX, mouseY);
		};
		tabHeight[tab] = end - cy + 4;
		clip0 = Integer.MIN_VALUE;
		clip1 = Integer.MAX_VALUE;
		context.disableScissor();
		if (max > 0) {
			int track = bottom - top;
			int bar = Math.max(16, track * track / Math.max(1, tabHeight[tab]));
			context.fill(x + w + 3, top + Math.round((track - bar) * tabScroll[tab] / max), x + w + 5, top + Math.round((track - bar) * tabScroll[tab] / max) + bar,
					0x50FFFFFF);
		}
		// name + save
		VeloStyle.drawInputField(context, x, nameY, w, 20, nameField != null && nameField.isFocused(), false);
		int half = (w - 4) / 2;
		boolean canUse = SkyboxModule.get() != null;
		hit(PackUi.button(context, x, saveY, half, 18, busy ? "Saving..." : "Save", 0, !busy, mouseX, mouseY, () -> save(false)));
		hit(PackUi.button(context, x + half + 4, saveY, w - half - 4, 18, "Save & use", 1, !busy && canUse, mouseX, mouseY, () -> save(true)));
		if (VeloUi.inside(mouseX, mouseY, x, saveY, w, 18)) {
			tooltip = canUse ? List.of("Save (Ctrl+S) / Save & use (Ctrl+Shift+S)", "Saves the panorama under this name.",
					"\"Save & use\" also turns Custom Skybox on with it.")
					: List.of("Save (Ctrl+S)", "Saves the panorama under this name.", "Custom Skybox itself isn't available on this game version.");
		}
	}

	private void switchTab(int index) {
		tab = index;
		if (index == 2) {
			skyFields = null;
		}
		if (index == 3) {
			skyNames = SkyboxModule.skyNames();
		}
		if (hexField != null) {
			hexField.setFocused(false);
		}
	}

	private int drawColorTab(DrawContext context, int x, int y, int w, int mouseX, int mouseY) {
		// swatch + hex
		VeloDraw.fillRounded(context, x, y, 26, 26, 6, 0xFF2C2C33);
		swatch(context, x, y, 26, primary);
		VeloDraw.fillRounded(context, x + 30, y, 26, 26, 6, 0xFF2C2C33);
		swatch(context, x + 30, y, 26, secondary);
		hit(new VeloUi.Hit(x + 30, y, 26, 26, this::swapColors));
		VeloStyle.drawInputField(context, x + 60, y + 2, w - 60, 22, hexField != null && hexField.isFocused(), false);
		if (hexField != null) {
			hexField.setY(y + 9);
			hexField.visible = y + 9 >= clip0 && y + 21 <= clip1;
		}
		// saturation / brightness square + hue bar
		int sy = y + 32;
		svX = x;
		svY = sy;
		svW = w - 18;
		svH = 92;
		svImage.draw(context, x, sy, svW, svH);
		VeloDraw.strokeRect(context, x, sy, svW, svH, 0x30FFFFFF);
		float kx = x + hsv[1] * svW;
		float ky = sy + (1 - hsv[2]) * svH;
		VeloDraw.strokeArc(context, kx, ky, 4f, 1.5f, 0, 360, 0xFFFFFFFF);
		VeloDraw.strokeArc(context, kx, ky, 5.5f, 1f, 0, 360, 0x80000000);
		hit(new VeloUi.Hit(x, sy, svW, svH, () -> {
			drag = Drag.SV;
			updateColorDrag(mouseX, mouseY);
		}));
		hueImage.draw(context, x + w - 12, sy, 12, svH);
		int hy = sy + Math.round(hsv[0] / 360f * svH);
		VeloDraw.fillRounded(context, x + w - 14, hy - 2, 16, 4, 2, 0xFFFFFFFF);
		hit(new VeloUi.Hit(x + w - 14, sy, 16, svH, () -> {
			drag = Drag.HUE;
			updateColorDrag(mouseX, mouseY);
		}));
		// alpha
		int ay = sy + svH + 6;
		alphaX = x;
		alphaW = w;
		for (int i = 0; i < w; i += 4) {
			context.fill(x + i, ay, Math.min(x + w, x + i + 4), ay + 4, (i / 4) % 2 == 0 ? 0xFF55555E : 0xFF3A3A42);
			context.fill(x + i, ay + 4, Math.min(x + w, x + i + 4), ay + 8, (i / 4) % 2 == 0 ? 0xFF3A3A42 : 0xFF55555E);
		}
		MenuKit.hGradient(context, x, ay, w, 8, primary & 0xFFFFFF, primary | 0xFF000000);
		int axPos = x + Math.round((primary >>> 24) / 255f * w);
		VeloDraw.fillRounded(context, axPos - 2, ay - 2, 4, 12, 2, 0xFFFFFFFF);
		hit(new VeloUi.Hit(x, ay - 2, w, 12, () -> {
			drag = Drag.ALPHA;
			updateColorDrag(mouseX, mouseY);
		}));
		int py = ay + 18;
		PackUi.heading(context, "Sky colours", x, py);
		py = paletteRow(context, x, py + 11, w, SKY_COLORS, mouseX, mouseY);
		PackUi.heading(context, "Used", x, py + 4);
		int[] recents = RECENTS.stream().mapToInt(Integer::intValue).toArray();
		py = paletteRow(context, x, py + 15, w, recents, mouseX, mouseY);
		return py;
	}

	private int paletteRow(DrawContext context, int x, int y, int w, int[] colors, int mouseX, int mouseY) {
		int sw = 14;
		int perRow = Math.max(1, (w + 2) / (sw + 2));
		for (int i = 0; i < colors.length; i++) {
			int c = colors[i];
			int cx = x + (i % perRow) * (sw + 2);
			int cy = y + (i / perRow) * (sw + 2);
			VeloDraw.fillRounded(context, cx, cy, sw, sw, 3, c | 0xFF000000);
			if (over(mouseX, mouseY, cx, cy, sw, sw)) {
				VeloDraw.strokeRounded(context, cx, cy, sw, sw, 3, 0xFFFFFFFF);
				tooltip = List.of(String.format(Locale.ROOT, "#%06X", c & 0xFFFFFF), "Left: brush colour, right: second colour");
			}
			hit(new VeloUi.Hit(cx, cy, sw, sw, () -> {
				if (dragButton == Keys.MOUSE_RIGHT) {
					secondary = c;
				} else {
					setPrimary(c);
				}
			}));
		}
		return y + ((colors.length + perRow - 1) / perRow) * (sw + 2);
	}

	private void updateColorDrag(double mouseX, double mouseY) {
		int alpha = primary >>> 24;
		if (drag == Drag.SV) {
			hsv[1] = (float) Math.max(0, Math.min(1, (mouseX - svX) / svW));
			hsv[2] = (float) Math.max(0, Math.min(1, 1 - (mouseY - svY) / svH));
			primary = PixelOps.fromHsv(hsv[0], hsv[1], hsv[2], alpha);
		} else if (drag == Drag.HUE) {
			hsv[0] = (float) Math.max(0, Math.min(359.9, (mouseY - svY) / svH * 360));
			primary = PixelOps.fromHsv(hsv[0], hsv[1], hsv[2], alpha);
		} else if (drag == Drag.ALPHA) {
			int a = (int) Math.round(Math.max(0, Math.min(1, (mouseX - alphaX) / alphaW)) * 255);
			primary = (primary & 0xFFFFFF) | a << 24;
		}
		syncHex();
	}

	private int drawLayersTab(DrawContext context, int x, int y, int w, int mouseX, int mouseY) {
		int size = 20;
		int bx = x;
		String[][] buttons = {{"plus", "New layer", "An empty layer above this one."}, {"copy", "Duplicate", "A copy of this layer."},
				{"up", "Move up", ""}, {"down", "Move down", ""}, {"merge", "Merge down", "Paints this layer into the one below."},
				{"trash", "Delete layer", ""}};
		Runnable[] actions = {this::addLayer, this::duplicateLayer, () -> moveLayer(1), () -> moveLayer(-1), this::mergeDown, this::deleteLayer};
		for (int i = 0; i < buttons.length; i++) {
			hit(PackUi.iconButton(context, bx, y, size, buttons[i][0], false, mouseX, mouseY, actions[i]));
			if (over(mouseX, mouseY, bx, y, size, size)) {
				tooltip = buttons[i][2].isEmpty() ? List.of(buttons[i][1]) : List.of(buttons[i][1], buttons[i][2]);
			}
			bx += size + 3;
		}
		int ly = y + size + 8;
		for (int i = doc.layers.size() - 1; i >= 0; i--) {
			SkyDoc.Layer layer = doc.layers.get(i);
			boolean on = i == doc.active;
			boolean hovered = over(mouseX, mouseY, x, ly, w, 20);
			VeloDraw.fillRounded(context, x, ly, w, 20, 5, on ? VeloUi.withAlpha(VeloStyle.accent(), 0x40) : hovered ? 0x18FFFFFF : 0x0CFFFFFF);
			if (on) {
				VeloDraw.strokeRounded(context, x, ly, w, 20, 5, VeloUi.withAlpha(VeloStyle.accent(), 0xC0));
			}
			int index = i;
			PackUi.glyph(context, layer.visible ? "eye" : "eye_off", x + 11, ly + 10, 12, layer.visible ? 0xFFFFFFFF : 0xFF6E6E78);
			Text label = MenuKit.fit(this.textRenderer, on ? MenuKit.uiBold(layer.name) : MenuKit.ui(layer.name), w - 60);
			MenuKit.text(context, this.textRenderer, label, x + 24, ly + 6, layer.visible ? MenuKit.TEXT : MenuKit.TEXT_3);
			Text pct = MenuKit.small(Math.round(layer.opacity * 100) + "%");
			MenuKit.text(context, this.textRenderer, pct, x + w - 6 - this.textRenderer.getWidth(pct), ly + 7, MenuKit.TEXT_3);
			hit(new VeloUi.Hit(x + 22, ly, w - 22, 20, () -> {
				settle();
				doc.active = Math.min(index, doc.layers.size() - 1);
			}));
			hit(new VeloUi.Hit(x, ly, 22, 20, () -> {
				layer.visible = !layer.visible;
				doc.changedAll();
			}));
			ly += 23;
		}
		ly += 6;
		SkyDoc.Layer active = doc.layer();
		hit(PackUi.slider(context, "sky:layer-opacity", x, ly, w, "Layer opacity", Math.round(active.opacity * 100) + "%", active.opacity, 0, 1, mouseX,
				mouseY, slider, v -> {
					active.opacity = (float) v;
					doc.changedAll();
				}, this::startSlider));
		ly += 30;
		PackUi.heading(context, "Panorama helpers", x, ly);
		ly += 12;
		ly = wideButton(context, x, ly, w, "Blend the seam", mouseX, mouseY, () -> helper("Blend the seam", () -> SkyPaint.blendSeam(doc, doc.width / 24)),
				"Fades the left and right edge into each other,", "so a picture that doesn't close up gets no hard line.");
		ly = wideButton(context, x, ly, w, "Smooth straight up & down", mouseX, mouseY,
				() -> helper("Smooth the poles", () -> SkyPaint.smoothPoles(doc, doc.height / 10)),
				"Evens out the top and bottom rows - they meet in", "one point of the sky and show a pinched star otherwise.");
		ly = wideButton(context, x, ly, w, "Mirror left-right", mouseX, mouseY, () -> helper("Mirror", () -> SkyPaint.flip(doc)), "Mirrors this layer.", "");
		ly = wideButton(context, x, ly, w, "Brighter", mouseX, mouseY, () -> helper("Brighter", () -> SkyPaint.adjust(doc, c -> scaleColor(c, 1.12f, 1f))),
				"This layer (or the selection) a little brighter.", "");
		ly = wideButton(context, x, ly, w, "Darker", mouseX, mouseY, () -> helper("Darker", () -> SkyPaint.adjust(doc, c -> scaleColor(c, 0.89f, 1f))),
				"This layer (or the selection) a little darker.", "");
		ly = wideButton(context, x, ly, w, "More colour", mouseX, mouseY, () -> helper("More colour", () -> SkyPaint.adjust(doc, c -> scaleColor(c, 1f, 1.15f))),
				"This layer (or the selection) more saturated.", "");
		ly = wideButton(context, x, ly, w, "Less colour", mouseX, mouseY, () -> helper("Less colour", () -> SkyPaint.adjust(doc, c -> scaleColor(c, 1f, 0.85f))),
				"This layer (or the selection) less saturated.", "");
		return ly;
	}

	private static int scaleColor(int c, float brightness, float saturation) {
		float r = (c >> 16) & 0xFF;
		float g = (c >> 8) & 0xFF;
		float b = c & 0xFF;
		float lum = 0.299f * r + 0.587f * g + 0.114f * b;
		r = (lum + (r - lum) * saturation) * brightness;
		g = (lum + (g - lum) * saturation) * brightness;
		b = (lum + (b - lum) * saturation) * brightness;
		return Math.max(0, Math.min(255, Math.round(r))) << 16 | Math.max(0, Math.min(255, Math.round(g))) << 8 | Math.max(0, Math.min(255, Math.round(b)));
	}

	private int wideButton(DrawContext context, int x, int y, int w, String label, int mouseX, int mouseY, Runnable action, String hint1, String hint2) {
		hit(PackUi.button(context, x, y, w, 18, label, 0, true, mouseX, mouseY, action));
		if (over(mouseX, mouseY, x, y, w, 18) && !hint1.isEmpty()) {
			tooltip = hint2.isEmpty() ? List.of(label, hint1) : List.of(label, hint1, hint2);
		}
		return y + 21;
	}

	private int drawSkyTab(DrawContext context, int x, int y, int w, int mouseX, int mouseY) {
		SkyboxModule module = SkyboxModule.get();
		if (module == null) {
			for (Text line : MenuKit.wrap(this.textRenderer, "Custom Skybox isn't available on this game version. You can still paint and save panoramas here.",
					MenuKit::ui, w)) {
				MenuKit.text(context, this.textRenderer, line, x, y, MenuKit.TEXT_2);
				y += 11;
			}
			return y;
		}
		if (skyFields == null) {
			skyFields = module.configFields();
		}
		boolean enabled = module.isEnabled();
		y = toggleRow(context, x, y, w, "Custom Skybox", enabled, () -> {
			module.setEnabled(!enabled);
			settingsChanged = true;
		}, mouseX, mouseY);
		y += 2;
		for (ConfigField field : skyFields) {
			if (field instanceof ConfigField.HeaderField header) {
				y += 6;
				PackUi.heading(context, header.label(), x, y);
				y += 12;
			} else if (field instanceof ConfigField.SliderField f) {
				double v = f.get().getAsDouble();
				hit(PackUi.slider(context, "sky:set:" + f.label(), x, y, w, f.label().replace(" (degrees per minute)", ""), f.format().apply(v), v, f.min(),
						f.max(), mouseX, mouseY, slider, value -> {
							f.set().accept(value);
							settingsChanged = true;
						}, this::startSlider));
				y += 26;
			} else if (field instanceof ConfigField.ToggleField f) {
				boolean on = f.get().getAsBoolean();
				y = toggleRow(context, x, y, w, f.label(), on, () -> {
					f.set().accept(!on);
					settingsChanged = true;
				}, mouseX, mouseY);
			} else if (field instanceof ConfigField.ChoiceField f) {
				MenuKit.text(context, this.textRenderer, MenuKit.ui(f.label()), x, y, MenuKit.TEXT_2);
				y += 11;
				List<String> options = f.options();
				String current = f.get().get();
				int at = Math.max(0, options.indexOf(current));
				hit(PackUi.iconButton(context, x, y, 16, "left", false, mouseX, mouseY, () -> {
					f.set().accept(options.get(Math.floorMod(at - 1, options.size())));
					settingsChanged = true;
				}));
				hit(PackUi.iconButton(context, x + w - 16, y, 16, "right", false, mouseX, mouseY, () -> {
					f.set().accept(options.get(Math.floorMod(at + 1, options.size())));
					settingsChanged = true;
				}));
				Text value = MenuKit.fit(this.textRenderer, MenuKit.uiBold(current), w - 40);
				MenuKit.text(context, this.textRenderer, value, x + (w - this.textRenderer.getWidth(value)) / 2, y + 4, MenuKit.TEXT);
				y += 21;
			} else if (field instanceof ConfigField.ColorField f) {
				int c = f.get().getAsInt() | 0xFF000000;
				MenuKit.text(context, this.textRenderer, MenuKit.ui(f.label()), x, y + 5, MenuKit.TEXT_2);
				VeloDraw.fillRounded(context, x + w - 18, y, 18, 18, 4, c);
				VeloDraw.strokeRounded(context, x + w - 18, y, 18, 18, 4, 0x40FFFFFF);
				int bw = 62;
				hit(PackUi.button(context, x + w - 22 - bw, y, bw, 18, "Brush colour", 0, true, mouseX, mouseY, () -> {
					f.set().accept(primary | 0xFF000000);
					settingsChanged = true;
				}));
				hit(PackUi.button(context, x + w - 22 - bw - 40, y, 37, 18, "Reset", 0, true, mouseX, mouseY, () -> {
					f.set().accept(0xFFFFFFFF);
					settingsChanged = true;
				}));
				if (over(mouseX, mouseY, x, y, w, 18)) {
					tooltip = List.of(f.label(), "Multiplied into the whole panorama.", "\"Brush colour\" takes the colour you paint with.");
				}
				y += 23;
			}
		}
		return y;
	}

	private int toggleRow(DrawContext context, int x, int y, int w, String label, boolean on, Runnable action, int mouseX, int mouseY) {
		boolean hovered = over(mouseX, mouseY, x, y, w, 15);
		MenuKit.text(context, this.textRenderer, MenuKit.ui(label), x, y + 3, hovered ? MenuKit.TEXT : MenuKit.TEXT_2);
		float p = PackUi.hover("sky:toggle:" + label, on);
		MenuKit.toggle(context, x + w - 16, y + 3, p);
		hit(new VeloUi.Hit(x, y, w, 15, action));
		return y + 17;
	}

	private int drawFileTab(DrawContext context, int x, int y, int w, int mouseX, int mouseY) {
		PackUi.heading(context, "Picture", x, y);
		y += 12;
		int half = (w - 4) / 2;
		boolean big = doc.width == 4096;
		hit(PackUi.button(context, x, y, half, 18, "2048 x 1024", big ? 0 : 1, true, mouseX, mouseY, () -> resample(2048, 1024)));
		hit(PackUi.button(context, x + half + 4, y, w - half - 4, 18, "4096 x 2048", big ? 1 : 0, true, mouseX, mouseY, () -> resample(4096, 2048)));
		if (over(mouseX, mouseY, x, y, w, 18)) {
			tooltip = List.of("Picture size", "4096 x 2048 is as sharp as the game shows a skybox,", "and needs four times the memory. Changing it clears undo.");
		}
		y += 22;
		y = wideButton(context, x, y, w, "New sky", mouseX, mouseY, this::newSky, "Starts over with a plain evening sky.", "");
		y += 4;
		PackUi.heading(context, "Bring in", x, y);
		y += 12;
		y = wideButton(context, x, y, w, "Import a picture...", mouseX, mouseY, () -> importPicture(false),
				"PNG or JPG. It lands as a piece you can move and scale", "before it is placed. A 2:1 panorama fills the whole sky.");
		y = wideButton(context, x, y, w, "Import a cube map...", mouseX, mouseY, () -> importPicture(true), "A 4:3 cross of six cube faces,",
				"unfolded into a panorama.");
		y += 4;
		PackUi.heading(context, "Add a skybox as a layer", x, y);
		y += 12;
		for (String sky : skyNames) {
			boolean hovered = over(mouseX, mouseY, x, y, w, 16);
			VeloDraw.fillRounded(context, x, y, w, 16, 4, hovered ? 0x20FFFFFF : 0x0CFFFFFF);
			Text label = MenuKit.fit(this.textRenderer, MenuKit.ui(sky), w - 12);
			MenuKit.text(context, this.textRenderer, label, x + 6, y + 4, hovered ? MenuKit.TEXT : MenuKit.TEXT_2);
			hit(new VeloUi.Hit(x, y, w, 16, () -> addSkyLayer(sky)));
			y += 18;
		}
		y += 4;
		PackUi.heading(context, "Take out", x, y);
		y += 12;
		y = wideButton(context, x, y, w, "Export PNG...", mouseX, mouseY, this::exportPng, "Saves the panorama to a file of your choice.", "");
		return y;
	}

	// ---- layers ----

	private int maxLayers() {
		return doc.width >= 4096 ? 5 : 12;
	}

	/** Places a hovering piece before anything else touches the layers. */
	private void settle() {
		if (floating != null) {
			placeFloating();
		}
	}

	private boolean roomForLayer() {
		if (doc.layers.size() >= maxLayers()) {
			setStatus("That's the most layers this picture size takes - merge some down first");
			return false;
		}
		return true;
	}

	private void addLayer() {
		settle();
		if (!roomForLayer()) {
			return;
		}
		doc.begin("New layer");
		doc.addLayer("Layer " + (doc.layers.size() + 1), null);
		doc.commit();
	}

	private void duplicateLayer() {
		settle();
		if (!roomForLayer()) {
			return;
		}
		SkyDoc.Layer source = doc.layer();
		doc.begin("Duplicate layer");
		SkyDoc.Layer copy = doc.addLayer(source.name + " copy", source.px.clone());
		copy.opacity = source.opacity;
		doc.commit();
		doc.changedAll();
	}

	private void deleteLayer() {
		settle();
		if (doc.layers.size() <= 1) {
			setStatus("A picture needs at least one layer");
			return;
		}
		doc.begin("Delete layer");
		doc.rememberLayers();
		doc.layers.remove(doc.active);
		doc.active = Math.max(0, doc.active - 1);
		doc.commit();
		doc.changedAll();
	}

	private void moveLayer(int by) {
		settle();
		int to = doc.active + by;
		if (to < 0 || to >= doc.layers.size()) {
			return;
		}
		doc.begin("Move layer");
		doc.rememberLayers();
		SkyDoc.Layer layer = doc.layers.remove(doc.active);
		doc.layers.add(to, layer);
		doc.active = to;
		doc.commit();
		doc.changedAll();
	}

	private void mergeDown() {
		settle();
		if (doc.active <= 0) {
			setStatus("There is no layer below this one");
			return;
		}
		SkyDoc.Layer upper = doc.layer();
		SkyDoc.Layer lower = doc.layers.get(doc.active - 1);
		doc.begin("Merge down", lower);
		doc.rememberLayers();
		doc.touch(0, 0, doc.width - 1, doc.height - 1);
		int op = Math.round(upper.opacity * 255);
		int[] src = upper.px;
		int[] dst = lower.px;
		for (int i = 0; i < dst.length; i++) {
			int sa = (src[i] >>> 24) * op / 255;
			if (sa != 0) {
				dst[i] = SkyDoc.over(dst[i], src[i], sa);
			}
		}
		doc.layers.remove(doc.active);
		doc.active--;
		doc.commit();
		doc.changedAll();
	}

	private void helper(String label, Runnable work) {
		settle();
		doc.begin(label);
		work.run();
		doc.commit();
		setStatus(label);
	}

	// ---- selection ----

	private void select(boolean[] mask) {
		settle();
		doc.begin("Select");
		doc.setSelection(mask);
		doc.commit();
	}

	private void selectAll() {
		if (doc.selection != null) {
			select(null);
		}
		setStatus("Everything is selected");
	}

	private void deselect() {
		if (doc.selection != null) {
			select(null);
		}
	}

	private void invertSelection() {
		if (doc.selection == null) {
			return;
		}
		boolean[] inverted = new boolean[doc.selection.length];
		boolean any = false;
		for (int i = 0; i < inverted.length; i++) {
			inverted[i] = !doc.selection[i];
			any |= inverted[i];
		}
		select(any ? inverted : null);
	}

	private int selectionOp() {
		if (Keys.isKeyDown(Keys.LEFT_SHIFT) || Keys.isKeyDown(Keys.RIGHT_SHIFT)) {
			return 1;
		}
		return Keys.isKeyDown(Keys.LEFT_ALT) ? 2 : 0;
	}

	private void clearSelected() {
		settle();
		int w = doc.width;
		int h = doc.height;
		int[] b = doc.selection == null ? new int[] {0, 0, w - 1, h - 1} : SkyPaint.bounds(doc.selection, w, h);
		if (b == null) {
			return;
		}
		doc.begin("Clear");
		doc.touch(b[0], b[1], b[2], b[3]);
		int[] px = doc.layer().px;
		for (int y = b[1]; y <= b[3]; y++) {
			for (int i = y * w + b[0], end = y * w + b[2]; i <= end; i++) {
				if (doc.selected(i)) {
					px[i] = 0;
				}
			}
		}
		doc.changed(b[0], b[1], b[2], b[3]);
		doc.commit();
	}

	// ---- hovering pieces ----

	private Floating makeFloating(int[] px, int w, int h, String label) {
		Floating f = new Floating();
		f.px = px;
		f.w = w;
		f.h = h;
		f.name = label;
		double k = Math.min(1.0, 1024.0 / Math.max(w, h));
		f.tw = Math.max(1, (int) Math.round(w * k));
		f.th = Math.max(1, (int) Math.round(h * k));
		f.small = SkyPaint.fit(px, w, h, f.tw, f.th);
		return f;
	}

	/** Move tool: cuts the selection (or everything painted on the layer) loose so it can be moved and scaled. */
	private boolean liftFloating() {
		if (floating != null) {
			return true;
		}
		int w = doc.width;
		int h = doc.height;
		int[] px = doc.layer().px;
		boolean[] selection = doc.selection;
		int[] b;
		if (selection != null) {
			b = SkyPaint.bounds(selection, w, h);
		} else {
			int minX = w;
			int minY = h;
			int maxX = -1;
			int maxY = -1;
			for (int y = 0; y < h; y++) {
				for (int x = 0, row = y * w; x < w; x++) {
					if ((px[row + x] >>> 24) != 0) {
						minX = Math.min(minX, x);
						maxX = Math.max(maxX, x);
						minY = Math.min(minY, y);
						maxY = y;
					}
				}
			}
			b = maxX < 0 ? null : new int[] {minX, minY, maxX, maxY};
		}
		if (b == null) {
			setStatus("There is nothing to move on this layer");
			return false;
		}
		int fw = b[2] - b[0] + 1;
		int fh = b[3] - b[1] + 1;
		int[] piece = new int[fw * fh];
		doc.begin("Move");
		doc.touch(b[0], b[1], b[2], b[3]);
		for (int y = b[1]; y <= b[3]; y++) {
			for (int x = b[0]; x <= b[2]; x++) {
				int i = y * w + x;
				if (selection == null || selection[i]) {
					piece[(y - b[1]) * fw + (x - b[0])] = px[i];
					px[i] = 0;
				}
			}
		}
		if (selection != null) {
			doc.setSelection(null);
		}
		doc.changed(b[0], b[1], b[2], b[3]);
		Floating f = makeFloating(piece, fw, fh, "Moved piece");
		f.lifted = true;
		f.cx = b[0] + fw / 2.0;
		f.cy = b[1] + fh / 2.0;
		floating = f;
		return true;
	}

	private void placeFloating() {
		Floating f = floating;
		if (f == null) {
			return;
		}
		floating = null;
		if (!f.lifted || !doc.stepOpen()) {
			doc.begin(f.lifted ? "Move" : "Place " + f.name);
			if (f.newLayer && doc.layers.size() < maxLayers()) {
				doc.addLayer(f.name, null);
			}
		}
		SkyPaint.place(doc, f.px, f.w, f.h, f.cx, f.cy, f.sx, f.sy, 1f, wraps());
		doc.commit();
		if (f.image != null) {
			f.image.release();
		}
		setStatus("Placed");
	}

	private void cancelFloating() {
		Floating f = floating;
		if (f == null) {
			return;
		}
		floating = null;
		if (f.lifted) {
			doc.rollback();
		}
		if (f.image != null) {
			f.image.release();
		}
	}

	private void fitFloating(int mode) {
		Floating f = floating;
		if (f == null) {
			return;
		}
		if (mode == 0) {
			f.sx = doc.width / (double) f.w;
			f.sy = doc.height / (double) f.h;
			f.cx = doc.width / 2.0;
			f.cy = doc.height / 2.0;
		} else if (mode == 1) {
			f.sx = doc.width / (double) f.w;
			f.sy = f.sx;
			f.cx = doc.width / 2.0;
		} else {
			f.sx = 1;
			f.sy = 1;
		}
	}

	private void flipFloating() {
		Floating f = floating;
		if (f == null) {
			return;
		}
		mirror(f.px, f.w, f.h);
		f.small = f.small == f.px ? f.px : mirrored(f.small, f.tw, f.th);
		f.px = f.px.clone();   // a new picture for the 3D view's change check
		if (f.small.length == f.px.length && f.tw == f.w) {
			f.small = f.px;
		}
		if (f.image != null) {
			f.image.upload(f.small);
		}
	}

	private static void mirror(int[] px, int w, int h) {
		for (int y = 0; y < h; y++) {
			for (int x = 0, row = y * w; x < w / 2; x++) {
				int t = px[row + x];
				px[row + x] = px[row + w - 1 - x];
				px[row + w - 1 - x] = t;
			}
		}
	}

	private static int[] mirrored(int[] px, int w, int h) {
		int[] out = px.clone();
		mirror(out, w, h);
		return out;
	}

	// ---- files ----

	private static BufferedImage drawn(BufferedImage src, int w, int h) {
		BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		var g = out.createGraphics();
		g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
		g.drawImage(src, 0, 0, w, h, null);
		g.dispose();
		return out;
	}

	/** A picture as ARGB pixels of exactly w x h (halved step by step first, so shrinking stays clean). */
	private static int[] pixels(BufferedImage src, int w, int h) {
		BufferedImage current = src;
		while (current.getWidth() / 2 >= w && current.getHeight() / 2 >= h) {
			current = drawn(current, current.getWidth() / 2, current.getHeight() / 2);
		}
		if (current.getWidth() != w || current.getHeight() != h || current.getType() != BufferedImage.TYPE_INT_ARGB) {
			current = drawn(current, w, h);
		}
		return current.getRGB(0, 0, w, h, null, 0, w);
	}

	private void importPicture(boolean cube) {
		setStatus("Pick a picture...");
		Thread.ofVirtual().start(() -> {
			try {
				Path file = NativeFileDialog.pickPictureFile(cube ? "Pick a cube map (4:3 cross)" : "Pick a picture for the sky");
				if (file == null) {
					MinecraftClient.getInstance().execute(() -> setStatus(""));
					return;
				}
				importFile(file, cube);
			} catch (Exception e) {
				MinecraftClient.getInstance().execute(() -> setStatus("Couldn't import: " + e.getMessage()));
			}
		});
	}

	/** Reads a picture file and hands it over as a hovering piece. Not on the render thread. */
	private void importFile(Path file, boolean cube) {
		MinecraftClient client = MinecraftClient.getInstance();
		try {
			BufferedImage src = javax.imageio.ImageIO.read(file.toFile());
			if (src == null) {
				client.execute(() -> setStatus("That file isn't a picture Velo can read (PNG / JPG)"));
				return;
			}
			if (cube) {
				if (Math.abs(src.getWidth() / (double) src.getHeight() - 4.0 / 3.0) > 0.05) {
					client.execute(() -> setStatus("A cube map cross is 4:3 - this picture isn't"));
					return;
				}
				src = SkyboxModule.toPanorama(src);
			}
			int maxW = doc.width;
			int maxH = doc.height;
			double k = Math.min(1.0, Math.min(maxW / (double) src.getWidth(), maxH / (double) src.getHeight()));
			int w = Math.max(1, (int) Math.round(src.getWidth() * k));
			int h = Math.max(1, (int) Math.round(src.getHeight() * k));
			int[] px = pixels(src, w, h);
			String base = file.getFileName().toString().replaceFirst("\\.[A-Za-z0-9]+$", "");
			String label = base.length() > 24 ? base.substring(0, 24) : base;
			client.execute(() -> {
				settle();
				Floating f = makeFloating(px, w, h, label.isEmpty() ? "Picture" : label);
				f.newLayer = true;
				boolean panorama = Math.abs(w / (double) h - 2.0) < 0.06;
				if (panorama) {
					f.sx = doc.width / (double) w;
					f.sy = doc.height / (double) h;
					f.cx = doc.width / 2.0;
					f.cy = doc.height / 2.0;
				} else {
					double s = Math.min(1.0, Math.min(0.45 * doc.height / h, 0.5 * doc.width / w));
					f.sx = s;
					f.sy = s;
					if (view3d) {
						// where the 3D view is looking
						double u = 0.5 + yaw / 360.0 + turn();
						f.cx = (u - Math.floor(u)) * doc.width;
						f.cy = (0.5 - pitch / 180.0) * doc.height;
					} else {
						f.cx = Math.floorMod(Math.round(imgX(vpX + vpW / 2.0)), (long) doc.width);
						f.cy = imgY(vpY + vpH / 2.0);
					}
					f.cy = Math.max(h * s / 2, Math.min(doc.height - h * s / 2, f.cy));
				}
				floating = f;
				tool = Tool.MOVE;
				setStatus(panorama ? "A panorama: it fills the sky. Enter places it" : "Drag it into place, corners scale it, Enter places it");
			});
		} catch (Exception e) {
			client.execute(() -> setStatus("Couldn't import: " + e.getMessage()));
		}
	}

	private void filesDropped(List<Path> paths) {
		for (Path p : paths) {
			String lower = p.getFileName().toString().toLowerCase(Locale.ROOT);
			if (lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg")) {
				setStatus("Importing " + p.getFileName() + "...");
				Thread.ofVirtual().start(() -> importFile(p, false));
				return;
			}
		}
		setStatus("Drop a PNG or JPG picture");
	}

	//? if <26.1 {
	@Override
	public void onFilesDropped(List<Path> paths) {
		filesDropped(paths);
	}
	//?} else {
	/*@Override
	public void onFilesDrop(List<Path> paths) {
		filesDropped(paths);
	}
	*///?}

	private void addSkyLayer(String sky) {
		settle();
		if (!roomForLayer()) {
			return;
		}
		SkyDoc target = doc;
		setStatus("Loading " + sky + "...");
		Thread.ofVirtual().start(() -> {
			BufferedImage src = SkyboxModule.readSky(sky);
			int[] px = src == null ? null : pixels(src, target.width, target.height);
			MinecraftClient.getInstance().execute(() -> {
				if (px == null) {
					setStatus("Couldn't load " + sky + " (still downloading?)");
					return;
				}
				if (doc != target) {
					return;
				}
				settle();
				doc.begin("Add " + sky);
				doc.addLayer(sky, px);
				doc.commit();
				doc.changedAll();
				setStatus("Added " + sky + " as a layer");
			});
		});
	}

	/** On opening: the player's own skybox that is in use becomes the picture to work on. */
	private void openAsBase(String sky) {
		SkyDoc target = doc;
		Thread.ofVirtual().start(() -> {
			BufferedImage src = SkyboxModule.readSky(sky);
			if (src == null) {
				return;
			}
			int[] px = pixels(src, target.width, target.height);
			MinecraftClient.getInstance().execute(() -> {
				if (doc == target && doc.undoCount() == 0 && !doc.dirty && floating == null) {
					SkyDoc.Layer layer = doc.layers.get(0);
					System.arraycopy(px, 0, layer.px, 0, px.length);
					layer.name = sky;
					doc.changedAll();
					doc.dirty = false;
				}
			});
		});
	}

	private void replaceDoc(SkyDoc next) {
		Floating f = floating;
		floating = null;
		if (f != null && f.image != null) {
			f.image.release();
		}
		if (tiles != null) {
			tiles.release();
			tiles = null;
		}
		doc = next;
		stroke = null;
		drag = Drag.NONE;
		strokeEndX = Double.NaN;
		previewKey = Long.MIN_VALUE;
		fitView();
	}

	private void newSky() {
		if (doc.dirty) {
			this.client.setScreen(new VeloConfirmScreen(this, "New sky", "Start over? What you painted and didn't save is gone then.", "Start over",
					() -> replaceDoc(SkyDoc.blank(doc.width, doc.height))));
			return;
		}
		replaceDoc(SkyDoc.blank(doc.width, doc.height));
	}

	private void resample(int nw, int nh) {
		if (nw == doc.width && nh == doc.height) {
			return;
		}
		settle();
		if (nw >= 4096 && doc.layers.size() > 5) {
			setStatus("Merge down to 5 layers first - the big size needs a lot of memory");
			return;
		}
		SkyDoc next = new SkyDoc(nw, nh);
		for (SkyDoc.Layer layer : doc.layers) {
			SkyDoc.Layer copy = new SkyDoc.Layer(layer.name, SkyPaint.fit(layer.px, doc.width, doc.height, nw, nh));
			copy.visible = layer.visible;
			copy.opacity = layer.opacity;
			next.layers.add(copy);
		}
		next.active = doc.active;
		next.recompose(0, 0, nw - 1, nh - 1);
		next.dirty = doc.dirty;
		replaceDoc(next);
		setStatus("The picture is " + nw + " x " + nh + " now");
	}

	private void save(boolean use) {
		if (busy) {
			return;
		}
		settle();
		SkyDoc saved = doc;
		long revision = doc.revision;
		int w = doc.width;
		int h = doc.height;
		int[] flat = doc.flattened();
		String wanted = name;
		busy = true;
		setStatus("Saving...");
		Thread.ofVirtual().start(() -> {
			MinecraftClient client = MinecraftClient.getInstance();
			try {
				BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
				image.setRGB(0, 0, w, h, flat, 0, w);
				String finalName = SkyboxModule.saveSky(wanted, image);
				client.execute(() -> {
					busy = false;
					if (doc == saved && doc.revision == revision) {
						doc.dirty = false;
					}
					name = finalName;
					if (nameField != null && !nameField.isFocused()) {
						settingHex = true;
						nameField.setText(finalName);
						settingHex = false;
					}
					SkyboxModule module = SkyboxModule.get();
					if (module != null && use) {
						module.useSky(finalName);
						if (!module.isEnabled()) {
							module.setEnabled(true);
						}
						net.veloclient.velo.client.profile.VeloProfileStore.saveActive();
						settingsChanged = false;
					} else if (module != null && finalName.equals(module.currentSky())) {
						module.useSky(finalName);   // the sky in use was saved over: show the new picture
					}
					skyNames = SkyboxModule.skyNames();
					skyFields = null;
					setStatus("Saved \"" + finalName + "\"" + (use && module != null ? " - it is your sky now" : ""));
				});
			} catch (Exception e) {
				client.execute(() -> {
					busy = false;
					setStatus("Couldn't save: " + e.getMessage());
				});
			}
		});
	}

	private void exportPng() {
		settle();
		int w = doc.width;
		int h = doc.height;
		int[] flat = doc.flattened();
		String suggested = SkyboxModule.cleanName(name) + ".png";
		setStatus("Opening file picker...");
		Thread.ofVirtual().start(() -> {
			MinecraftClient client = MinecraftClient.getInstance();
			try {
				Path target = NativeFileDialog.savePngFile("Export the panorama", suggested);
				if (target == null) {
					client.execute(() -> setStatus(""));
					return;
				}
				BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
				image.setRGB(0, 0, w, h, flat, 0, w);
				javax.imageio.ImageIO.write(image, "png", target.toFile());
				client.execute(() -> setStatus("Exported to " + target.getFileName()));
			} catch (Exception e) {
				client.execute(() -> setStatus("Export failed: " + e.getMessage()));
			}
		});
	}

	private void undo() {
		if (floating != null) {
			cancelFloating();
			return;
		}
		String label = doc.undo();
		setStatus(label == null ? "Nothing to undo" : "Undo: " + label);
	}

	private void redo() {
		settle();
		String label = doc.redo();
		setStatus(label == null ? "Nothing to redo" : "Redo: " + label);
	}

	/** Paints the gradient being dragged from scratch (the last try is taken back first); {@code finish} makes it one undo step. */
	private void applyGradient(boolean finish) {
		if (doc.stepOpen()) {
			doc.rollback();
		}
		if (Math.hypot(curX - startX, curY - startY) * zoom < 3 || (tool != Tool.GRADIENT && tool != Tool.RADIAL)) {
			return;
		}
		ToolSettings s = ts();
		doc.begin(tool.label);
		SkyPaint.gradient(doc, startX, startY, curX, curY, primary, s.toTransparent ? primary & 0xFFFFFF : secondary, tool == Tool.RADIAL, s.smooth, s.opacity,
				wraps());
		if (finish) {
			doc.commit();
			rememberColor(primary);
		}
	}

	// ---- input ----

	private void pick(double x, double y, int button) {
		int px = Math.floorMod((int) Math.floor(x), doc.width);
		int py = (int) Math.floor(y);
		if (py < 0 || py >= doc.height) {
			return;
		}
		int c = doc.comp[py * doc.width + px];
		if ((c >>> 24) == 0) {
			return;
		}
		if (button == Keys.MOUSE_RIGHT) {
			secondary = c;
		} else {
			setPrimary(c);
		}
		rememberColor(c);
	}

	@Override
	public boolean mouseClicked(Click click, boolean doubled) {
		double mx = click.x();
		double my = click.y();
		dragButton = click.button();
		for (VeloUi.Hit h : List.copyOf(hits)) {
			if (h.contains(mx, my)) {
				h.action().run();
				panStartX = mx;
				panStartY = my;
				return true;
			}
		}
		if (super.mouseClicked(click, doubled)) {
			return true;
		}
		for (TextFieldWidget field : new TextFieldWidget[] {hexField, nameField}) {
			if (field != null && field.isFocused()) {
				field.setFocused(false);
				setFocused(null);
			}
		}
		if (!VeloUi.inside(mx, my, vpX, vpY, vpW, vpH)) {
			return false;
		}
		if (view3d) {
			drag = Drag.LOOK;
			panStartX = mx;
			panStartY = my;
			return true;
		}
		if (click.button() == Keys.MOUSE_MIDDLE || tool == Tool.HAND || Keys.isKeyDown(Keys.SPACE)) {
			drag = Drag.PAN;
			panStartX = mx;
			panStartY = my;
			panViewX = viewX;
			panViewY = viewY;
			return true;
		}
		double x = imgX(mx);
		double y = imgY(my);
		startX = x;
		startY = y;
		curX = x;
		curY = y;
		if (floating != null) {
			pressFloating(mx, my, x, y);
			return true;
		}
		boolean alt = Keys.isKeyDown(Keys.LEFT_ALT);
		if (tool == Tool.PICKER || (alt && (tool.strokes() || tool == Tool.FILL || tool == Tool.GRADIENT || tool == Tool.RADIAL))) {
			pick(x, y, click.button());
			return true;
		}
		boolean writes = tool.strokes() || tool == Tool.FILL || tool == Tool.GRADIENT || tool == Tool.RADIAL;
		if (writes && !doc.layer().visible) {
			setStatus("This layer is hidden - show it (the eye in Layers) to paint on it");
			return true;
		}
		ToolSettings s = ts();
		int color = click.button() == Keys.MOUSE_RIGHT ? secondary : primary;
		switch (tool) {
			case BRUSH, ERASER, SMUDGE, BLUR -> {
				doc.begin(tool.label);
				SkyPaint.Kind kind = tool == Tool.BRUSH ? SkyPaint.Kind.BRUSH : tool == Tool.ERASER ? SkyPaint.Kind.ERASER
						: tool == Tool.SMUDGE ? SkyPaint.Kind.SMUDGE : SkyPaint.Kind.BLUR;
				stroke = new SkyPaint.Stroke(doc, kind, s.size / 2f, s.hardness, s.opacity, s.flow, color, wraps());
				boolean shift = Keys.isKeyDown(Keys.LEFT_SHIFT) || Keys.isKeyDown(Keys.RIGHT_SHIFT);
				if (shift && !Double.isNaN(strokeEndX)) {
					stroke.start(strokeEndX, strokeEndY);
					stroke.lineTo(x, y);
				} else {
					stroke.start(x, y);
				}
				strokeEndX = x;
				strokeEndY = y;
				drag = Drag.PAINT;
				if (tool == Tool.BRUSH) {
					rememberColor(color);
				}
			}
			case FILL, WAND -> {
				int px = Math.floorMod((int) Math.floor(x), doc.width);
				int py = (int) Math.floor(y);
				if (py < 0 || py >= doc.height) {
					return true;
				}
				boolean[] region = SkyPaint.similar(s.allLayers ? doc.comp : doc.layer().px, doc.width, doc.height, px, py, s.tolerance, s.contiguous,
						wraps());
				if (tool == Tool.FILL) {
					doc.begin("Fill");
					SkyPaint.fill(doc, region, color, s.opacity);
					doc.commit();
					rememberColor(color);
				} else {
					select(SkyPaint.combine(doc.selection, region, selectionOp()));
				}
			}
			case GRADIENT, RADIAL -> {
				drag = Drag.SHAPE;
				shapeDirty = false;
				shapeCost = 0;
			}
			case SELECT -> {
				selectOp = selectionOp();
				drag = Drag.SELECT;
			}
			case LASSO -> {
				selectOp = selectionOp();
				drag = Drag.LASSO;
				lassoPoints.clear();
				lassoPoints.add((float) x);
				lassoPoints.add((float) y);
			}
			case MOVE -> {
				if (liftFloating()) {
					pressFloating(mx, my, x, y);
				}
			}
			default -> {
			}
		}
		return true;
	}

	/** A press while a piece hovers: a corner scales it, its inside moves it, anywhere else places it. */
	private void pressFloating(double mx, double my, double x, double y) {
		Floating f = floating;
		double w = f.w * f.sx;
		double h = f.h * f.sy;
		if (wraps()) {
			// take hold of the copy under the cursor
			f.cx += Math.round((x - f.cx) / doc.width) * (double) doc.width;
		}
		for (int c = 0; c < 4; c++) {
			double hx = scrX(f.cx + (c % 2 == 0 ? -w / 2 : w / 2));
			double hy = scrY(f.cy + (c < 2 ? -h / 2 : h / 2));
			if (Math.abs(mx - hx) <= 6 && Math.abs(my - hy) <= 6) {
				drag = Drag.FLOAT_SCALE;
				scaleCorner = c;
				// the opposite corner stays where it is
				grabX = f.cx + (c % 2 == 0 ? w / 2 : -w / 2);
				grabY = f.cy + (c < 2 ? h / 2 : -h / 2);
				return;
			}
		}
		if (Math.abs(x - f.cx) <= w / 2 && Math.abs(y - f.cy) <= h / 2) {
			drag = Drag.FLOAT_MOVE;
			grabX = x - f.cx;
			grabY = y - f.cy;
			return;
		}
		placeFloating();
	}

	@Override
	public boolean mouseDragged(Click click, double offsetX, double offsetY) {
		double mx = click.x();
		double my = click.y();
		double x = imgX(mx);
		double y = imgY(my);
		switch (drag) {
			case SLIDER -> {
				slider.update(mx);
				return true;
			}
			case SV, HUE, ALPHA -> {
				updateColorDrag(mx, my);
				return true;
			}
			case LOOK -> {
				float degrees = fov / Math.max(40, pvShownH);
				yaw -= (float) (mx - panStartX) * degrees;
				pitch = Math.max(-89, Math.min(89, pitch + (float) (my - panStartY) * degrees));
				panStartX = mx;
				panStartY = my;
				return true;
			}
			case PAN -> {
				viewX = panViewX + (float) (mx - panStartX);
				viewY = panViewY + (float) (my - panStartY);
				return true;
			}
			case SCROLL_H, SCROLL_V -> {
				scrollTo(mx, my);
				return true;
			}
			case PAINT -> {
				if (stroke != null) {
					stroke.lineTo(x, y);
					strokeEndX = x;
					strokeEndY = y;
				}
				return true;
			}
			case SHAPE, SELECT -> {
				curX = x;
				curY = y;
				shapeDirty = true;
				if (drag == Drag.SHAPE && (Keys.isKeyDown(Keys.LEFT_SHIFT) || Keys.isKeyDown(Keys.RIGHT_SHIFT))) {
					// Shift keeps a gradient dead straight
					if (Math.abs(curX - startX) > Math.abs(curY - startY)) {
						curY = startY;
					} else {
						curX = startX;
					}
				}
				return true;
			}
			case LASSO -> {
				int n = lassoPoints.size();
				if (Math.hypot(x - lassoPoints.get(n - 2), y - lassoPoints.get(n - 1)) * zoom >= 1.5) {
					lassoPoints.add((float) x);
					lassoPoints.add((float) y);
				}
				return true;
			}
			case FLOAT_MOVE -> {
				floating.cx = x - grabX;
				floating.cy = y - grabY;
				return true;
			}
			case FLOAT_SCALE -> {
				Floating f = floating;
				double nw = Math.max(4, Math.abs(x - grabX));
				double nh = Math.max(4, Math.abs(y - grabY));
				if (Keys.isKeyDown(Keys.LEFT_SHIFT) || Keys.isKeyDown(Keys.RIGHT_SHIFT)) {
					f.sx = nw / f.w;
					f.sy = nh / f.h;
				} else {
					double s = Math.max(nw / f.w, nh / f.h);
					f.sx = s;
					f.sy = s;
					nw = f.w * s;
					nh = f.h * s;
				}
				f.cx = grabX + (scaleCorner % 2 == 0 ? -nw / 2 : nw / 2);
				f.cy = grabY + (scaleCorner < 2 ? -nh / 2 : nh / 2);
				return true;
			}
			default -> {
			}
		}
		return super.mouseDragged(click, offsetX, offsetY);
	}

	@Override
	public boolean mouseReleased(Click click) {
		Drag was = drag;
		drag = Drag.NONE;
		slider = null;
		saveSettings();
		switch (was) {
			case PAINT -> {
				doc.commit();
				stroke = null;
				return true;
			}
			case SHAPE -> {
				applyGradient(true);
				return true;
			}
			case SELECT -> {
				if (Math.abs(curX - startX) * zoom < 2 && Math.abs(curY - startY) * zoom < 2) {
					if (selectOp == 0) {
						deselect();
					}
					return true;
				}
				boolean[] mask = SkyPaint.rectangle(doc.width, doc.height, (int) Math.floor(Math.min(startX, curX)), (int) Math.floor(Math.min(startY, curY)),
						(int) Math.ceil(Math.max(startX, curX)) - 1, (int) Math.ceil(Math.max(startY, curY)) - 1);
				select(SkyPaint.combine(doc.selection, mask, selectOp));
				return true;
			}
			case LASSO -> {
				if (lassoPoints.size() >= 6) {
					float[] pts = new float[lassoPoints.size()];
					for (int i = 0; i < pts.length; i++) {
						pts[i] = lassoPoints.get(i);
					}
					select(SkyPaint.combine(doc.selection, SkyPaint.polygon(doc.width, doc.height, pts), selectOp));
				}
				lassoPoints.clear();
				return true;
			}
			case FLOAT_MOVE, FLOAT_SCALE, PAN, SV, HUE, ALPHA, SLIDER, LOOK, SCROLL_H, SCROLL_V -> {
				if (was == Drag.SV || was == Drag.HUE) {
					rememberColor(primary);
				}
				return true;
			}
			default -> {
			}
		}
		return super.mouseReleased(click);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		if (VeloUi.inside(mouseX, mouseY, vpX, vpY, vpW, vpH)) {
			if (view3d) {
				fov = (float) Math.max(30, Math.min(120, fov * (verticalAmount > 0 ? 1 / 1.08 : 1.08)));
				return true;
			}
			if ((Keys.isKeyDown(Keys.LEFT_SHIFT) || Keys.isKeyDown(Keys.RIGHT_SHIFT)) && tool.strokes()) {
				resizeBrush(verticalAmount > 0 ? 1 : -1);
				return true;
			}
			zoomBy(mouseX, mouseY, verticalAmount);
			return true;
		}
		if (VeloUi.inside(mouseX, mouseY, rpX, rpY, rpW, pvH)) {
			if (!view3d) {
				fov = (float) Math.max(30, Math.min(120, fov * (verticalAmount > 0 ? 1 / 1.08 : 1.08)));
			}
			return true;
		}
		if (VeloUi.inside(mouseX, mouseY, rpX - 4, rpY + pvH, rpW + 8, rpH - pvH)) {
			tabScroll[tab] -= (float) verticalAmount * 26;
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
	}

	private void resizeBrush(int direction) {
		ToolSettings s = ts();
		float step = Math.max(1, s.size * 0.12f);
		s.size = Math.max(1, Math.min(800, s.size + direction * step));
	}

	@Override
	public boolean keyPressed(net.minecraft.client.input.KeyInput input) {
		for (TextFieldWidget field : new TextFieldWidget[] {hexField, nameField}) {
			if (field != null && field.isFocused()) {
				if (input.key() == Keys.ENTER || input.key() == Keys.KP_ENTER || input.key() == Keys.ESCAPE) {
					field.setFocused(false);
					setFocused(null);
					syncHex();
					return true;
				}
				return super.keyPressed(input);
			}
		}
		int key = input.key();
		boolean ctrl = (input.modifiers() & Keys.MOD_CONTROL) != 0;
		boolean shift = (input.modifiers() & Keys.MOD_SHIFT) != 0;
		if (key == Keys.ESCAPE) {
			if (floating != null) {
				cancelFloating();
				return true;
			}
			if (view3d) {
				view3d = false;
				return true;
			}
			if (doc.selection != null) {
				deselect();
				return true;
			}
			return super.keyPressed(input);
		}
		if (drag != Drag.NONE) {
			return true;   // no shortcuts in the middle of a stroke or a drag
		}
		if (ctrl) {
			if (key == Keys.Z) {
				if (shift) {
					redo();
				} else {
					undo();
				}
				return true;
			}
			if (key == Keys.Y) {
				redo();
				return true;
			}
			if (key == Keys.letter('S')) {
				save(shift);
				return true;
			}
			if (key == Keys.letter('A')) {
				selectAll();
				return true;
			}
			if (key == Keys.letter('D')) {
				deselect();
				return true;
			}
			if (key == Keys.I) {
				invertSelection();
				return true;
			}
			return super.keyPressed(input);
		}
		if (key == Keys.ENTER || key == Keys.KP_ENTER) {
			placeFloating();
			return true;
		}
		if (key == Keys.DELETE || key == Keys.BACKSPACE) {
			if (floating != null) {
				// a lifted piece is simply gone; an import is dropped
				Floating f = floating;
				floating = null;
				if (f.lifted) {
					doc.commit();
				}
				if (f.image != null) {
					f.image.release();
				}
			} else {
				clearSelected();
			}
			return true;
		}
		if (key == Keys.LEFT || key == Keys.RIGHT || key == Keys.UP || key == Keys.DOWN) {
			int dx = key == Keys.LEFT ? -1 : key == Keys.RIGHT ? 1 : 0;
			int dy = key == Keys.UP ? -1 : key == Keys.DOWN ? 1 : 0;
			int step = shift ? 10 : 1;
			if (floating != null) {
				floating.cx += dx * step;
				floating.cy += dy * step;
			} else if (view3d) {
				yaw += dx * 5;
				pitch = Math.max(-89, Math.min(89, pitch - dy * 5));
			} else {
				viewX -= dx * 40;
				viewY -= dy * 40;
			}
			return true;
		}
		if (key == Keys.LEFT_BRACKET || key == Keys.RIGHT_BRACKET) {
			if (tool.strokes()) {
				resizeBrush(key == Keys.RIGHT_BRACKET ? 1 : -1);
			}
			return true;
		}
		if (key == Keys.letter('X')) {
			swapColors();
			return true;
		}
		if (key == Keys.digit(0)) {
			fitView();
			return true;
		}
		if (key == Keys.P) {
			view3d = !view3d;
			return true;
		}
		if (key == Keys.O) {
			guides = !guides;
			return true;
		}
		if (key == Keys.F) {
			toggleSeamView();
			return true;
		}
		for (Tool t : Tool.values()) {
			if (key == Keys.letter(t.key)) {
				if (drag == Drag.NONE) {
					selectTool(t);
				}
				return true;
			}
		}
		return super.keyPressed(input);
	}

	private void saveSettings() {
		if (settingsChanged) {
			settingsChanged = false;
			net.veloclient.velo.client.profile.VeloProfileStore.saveActive();
		}
	}

	@Override
	protected void requestClose() {
		if (!discardConfirmed) {
			settle();
		}
		if (doc.dirty && !discardConfirmed) {
			this.client.setScreen(new VeloConfirmScreen(this, "Not saved", "Close the Skybox Maker without saving this sky?", "Discard", () -> {
				discardConfirmed = true;
				requestClose();
			}));
			return;
		}
		finished = true;
		super.requestClose();
	}

	@Override
	public void removed() {
		saveSettings();
		if (finished) {
			if (tiles != null) {
				tiles.release();
				tiles = null;
			}
			for (GpuImage image : new GpuImage[] {hueImage, svImage, previewImage, floating == null ? null : floating.image}) {
				if (image != null) {
					image.release();
				}
			}
			hueImage = null;
			svImage = null;
			previewImage = null;
		}
		super.removed();
	}
}
