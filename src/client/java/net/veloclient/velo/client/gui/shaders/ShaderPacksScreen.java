package net.veloclient.velo.client.gui.shaders;

import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import net.veloclient.velo.client.gui.title.MenuKit;
import net.veloclient.velo.client.gui.widget.VeloDraw;
import net.veloclient.velo.client.gui.widget.VeloStyle;
import net.veloclient.velo.client.gui.widget.VeloUi;
import net.veloclient.velo.client.gui.window.VeloWindow;
import net.veloclient.velo.client.theme.ThemeManager;

import java.util.ArrayList;
import java.util.List;

/**
 * Video Settings &gt; Shader Packs...: the packs in this profile's shaderpacks folder (zips and folders, where the
 * launcher's Shaders tab installs them) with Off on top. Pick one, Apply (or Done) runs it through the Shader Packs
 * module and remembers it for this profile ({@link ShaderPackSelection}); the module's status line says whether it
 * runs, runs partly, or why not. Velo Shaders turn off while a pack runs (the module does that).
 */
public final class ShaderPacksScreen extends VeloWindow {

	private static final int ROW_H = 22;

	private final List<VeloUi.Hit> hits = new ArrayList<>();
	private List<String> packs = List.of();
	/** "" = Off. */
	private String selected;
	private String applied;
	private long lastScan;
	private String notice = "";
	private long noticeAt;
	private double scroll;
	private int listX;
	private int listY;
	private int listW;
	private int listH;

	public ShaderPacksScreen(Screen parent) {
		super(Text.literal("Mods & Packs"), 860, 500);
		returnTo(parent);
		applied = ShaderPackSelection.saved();
		selected = applied;
	}

	/** Video Settings gets "Shader Packs..." top right where Velo runs packs itself (not with Iris: it has its own). */
	public static void addVideoButton(Screen screen, int width) {
		//? if <26.1 {
		boolean video = screen instanceof net.minecraft.client.gui.screen.option.VideoOptionsScreen;
		//?} else {
		/*boolean video = screen instanceof net.minecraft.client.gui.screens.options.VideoSettingsScreen;
		*///?}
		if (!video || !ShaderPackSelection.available()) {
			return;
		}
		var button = new net.veloclient.velo.client.gui.widget.VeloButton(width - 112, 6, 106, 20, Text.literal("Shader Packs..."),
				b -> net.minecraft.client.MinecraftClient.getInstance().setScreen(new ShaderPacksScreen(screen))).primary();
		//? if <26.1 {
		net.fabricmc.fabric.api.client.screen.v1.Screens.getButtons(screen).add(button);
		//?} else {
		/*net.fabricmc.fabric.api.client.screen.v1.Screens.getWidgets(screen).add(button);
		*///?}
	}

	@Override
	protected void layoutContent() {
		rescan();
	}

	/** The folder again (a pack may have been added or removed meanwhile): a selection that's gone becomes Off. */
	private void rescan() {
		lastScan = System.currentTimeMillis();
		packs = ShaderPackSelection.packs();
		if (!selected.isEmpty() && !packs.contains(selected)) {
			selected = "";
		}
		if (!applied.isEmpty() && !packs.contains(applied)) {
			applied = "";
			ShaderPackSelection.apply("");   // the running pack is gone: back to the normal picture, Off saved
		}
	}

	private int text() {
		return ThemeManager.active().text();
	}

	private void label(DrawContext context, String s, int x, int y, int color) {
		MenuKit.text(context, this.textRenderer, MenuKit.ui(s), x, y, color);
	}

	@Override
	protected void renderContentLayer(DrawContext context, int mouseX, int mouseY, float delta) {
		if (System.currentTimeMillis() - lastScan > 1500) {
			rescan();
		}
		hits.clear();
		int x = contentX();
		int y = contentY();
		int w = contentWidth();
		int bottom = contentBottom();
		int buttonsY = bottom - 20;

		// left: Off + the packs
		listX = x;
		listY = y;
		listW = Math.max(140, (w - 12) * 58 / 100);
		listH = buttonsY - 10 - y;
		VeloDraw.fillRounded(context, listX, listY, listW, listH, 8, VeloUi.withAlpha(0xFFFFFFFF, 0x08));
		VeloDraw.strokeRounded(context, listX, listY, listW, listH, 8, VeloUi.withAlpha(0xFFFFFFFF, 0x14));
		List<String> rows = new ArrayList<>();
		rows.add("");
		rows.addAll(packs);
		int contentH = rows.size() * ROW_H + 8;
		double maxScroll = Math.max(0, contentH - listH);
		scroll = Math.max(0, Math.min(maxScroll, scroll));
		context.enableScissor(listX + 1, listY + 1, listX + listW - 1, listY + listH - 1);
		int ry = listY + 4 - (int) scroll;
		for (String pack : rows) {
			if (ry + ROW_H > listY && ry < listY + listH) {
				boolean sel = pack.equals(selected);
				boolean hover = VeloUi.inside(mouseX, mouseY, listX + 4, ry, listW - 8, ROW_H - 2) && mouseY >= listY && mouseY < listY + listH;
				if (sel) {
					VeloDraw.fillRounded(context, listX + 4, ry, listW - 8, ROW_H - 2, 6, VeloStyle.accent());
				} else if (hover) {
					VeloDraw.fillRounded(context, listX + 4, ry, listW - 8, ROW_H - 2, 6, VeloUi.withAlpha(0xFFFFFFFF, 0x12));
				}
				String name = pack.isEmpty() ? "Off" : display(pack);
				int color = sel ? VeloStyle.onAccent() : pack.isEmpty() ? VeloUi.muted() : text();
				Text t = MenuKit.fit(this.textRenderer, sel ? MenuKit.uiBold(name) : MenuKit.ui(name), listW - 40);
				MenuKit.text(context, this.textRenderer, t, listX + 12, ry + (ROW_H - 2 - 8) / 2, color);
				if (pack.equals(applied) && !pack.isEmpty()) {
					int dotColor = sel ? VeloStyle.onAccent() : 0xFF3BD16F;
					VeloDraw.fillCircle(context, listX + listW - 16, ry + (ROW_H - 2) / 2, 3, dotColor);
				}
				int rowY = ry;
				hits.add(new VeloUi.Hit(listX + 4, Math.max(rowY, listY), listW - 8, Math.min(rowY + ROW_H - 2, listY + listH) - Math.max(rowY, listY),
						() -> selected = pack));
			}
			ry += ROW_H;
		}
		context.disableScissor();
		if (packs.isEmpty()) {
			label(context, "No packs yet.", listX + 12, listY + 4 + ROW_H + 6, VeloUi.muted());
		}

		// right: what's selected, what runs, why not
		int rx = listX + listW + 12;
		int rw = x + w - rx;
		int sy = y + 2;
		MenuKit.text(context, this.textRenderer, MenuKit.small("SELECTED"), rx, sy, VeloUi.muted());
		sy += 11;
		MenuKit.text(context, this.textRenderer, MenuKit.fit(this.textRenderer, MenuKit.uiBold(selected.isEmpty() ? "Off" : display(selected)), rw),
				rx, sy, text());
		sy += 16;
		MenuKit.text(context, this.textRenderer, MenuKit.small("STATUS"), rx, sy, VeloUi.muted());
		sy += 11;
		for (Text line : MenuKit.wrap(this.textRenderer, statusLine(), MenuKit::ui, rw)) {
			if (sy > buttonsY - 40) {
				break;
			}
			MenuKit.text(context, this.textRenderer, line, rx, sy, statusColor());
			sy += 10;
		}
		sy += 6;
		if (sy < buttonsY - 30) {
			for (Text line : MenuKit.wrap(this.textRenderer, "Experimental: packs run on the Vulkan renderer. Velo Shaders turn off while a pack runs.",
					MenuKit::ui, rw)) {
				if (sy > buttonsY - 14) {
					break;
				}
				MenuKit.text(context, this.textRenderer, line, rx, sy, VeloUi.muted());
				sy += 10;
			}
		}

		// buttons: Browse, Import, Open Folder left; Apply, Done right
		int bx = x;
		String browse = "Browse Online";
		int bw = VeloUi.pillWidth(browse, 1) + 8;
		hits.add(VeloUi.pill(context, bx, buttonsY, bw, 20, browse, 1, mouseX, mouseY,
				() -> this.client.setScreen(new net.veloclient.velo.client.gui.packs.PackLibraryScreen(this, true))));
		bx += bw + 6;
		String add = "+ Import";
		int iw = VeloUi.pillWidth(add, 0) + 8;
		hits.add(VeloUi.pill(context, bx, buttonsY, iw, 20, add, 0, mouseX, mouseY, this::pickFile));
		bx += iw + 6;
		String folder = "Open Folder";
		int fw = VeloUi.pillWidth(folder, 0) + 8;
		hits.add(VeloUi.pill(context, bx, buttonsY, fw, 20, folder, 0, mouseX, mouseY, this::openFolder));
		if (!notice.isEmpty() && System.currentTimeMillis() - noticeAt < 6000) {
			MenuKit.text(context, this.textRenderer, MenuKit.fit(this.textRenderer, MenuKit.ui(notice), w), x, buttonsY - 9, VeloUi.muted());
		}
		String done = "Done";
		int dw = Math.max(64, VeloUi.pillWidth(done, 1) + 8);
		hits.add(VeloUi.pill(context, x + w - dw, buttonsY, dw, 20, done, 1, mouseX, mouseY, () -> {
			applyNow();
			this.close();
		}));
		String apply = "Apply";
		int aw = Math.max(64, VeloUi.pillWidth(apply, 0) + 8);
		boolean dirty = !selected.equals(applied);
		hits.add(VeloUi.pill(context, x + w - dw - 6 - aw, buttonsY, aw, 20, apply, dirty ? 1 : 0, mouseX, mouseY, this::applyNow));
	}

	private void applyNow() {
		if (!selected.isEmpty() && !ShaderPackSelection.packs().contains(selected)) {
			selected = "";
		}
		ShaderPackSelection.apply(selected);
		applied = selected;
	}

	private static String display(String pack) {
		return pack.toLowerCase(java.util.Locale.ROOT).endsWith(".zip") ? pack.substring(0, pack.length() - 4) : pack;
	}

	private String statusLine() {
		if (!selected.equals(applied)) {
			return selected.isEmpty() ? "Apply to turn shader packs off." : "Apply to run " + display(selected) + ".";
		}
		if (applied.isEmpty()) {
			return "Off - the normal picture (Velo Shaders, if on).";
		}
		String s = ShaderPackSelection.status();
		return s.isEmpty() ? "Starting..." : s;
	}

	private int statusColor() {
		String s = statusLine();
		if (s.startsWith("Not running")) {
			return 0xFFFF8A8A;
		}
		if (s.startsWith("Running (partial)")) {
			return 0xFFE0A040;
		}
		if (s.startsWith("Running")) {
			return 0xFF3BD16F;
		}
		return text();
	}

	private void pickFile() {
		java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor().submit(() -> {
			try {
				java.nio.file.Path file = net.veloclient.velo.client.gui.NativeFileDialog.pickFile("Choose a shader pack", "Shader packs", "zip");
				if (file != null) {
					net.minecraft.client.MinecraftClient.getInstance().execute(() -> add(List.of(file)));
				}
			} catch (Throwable t) {
				net.veloclient.velo.VeloClient.LOGGER.warn("Shader packs: the file picker failed", t);
				net.minecraft.client.MinecraftClient.getInstance().execute(() -> say("File picker failed - drop the .zip on this window instead."));
			}
		});
	}

	/** Copies picked or dropped .zip packs into the shaderpacks folder and selects the last one. */
	private void add(List<java.nio.file.Path> files) {
		for (java.nio.file.Path file : files) {
			String name = String.valueOf(file.getFileName());
			if (!name.toLowerCase(java.util.Locale.ROOT).endsWith(".zip")) {
				say("Shader packs are .zip files: " + name);
				continue;
			}
			try {
				java.nio.file.Path dir = ShaderPackSelection.folder();
				java.nio.file.Files.createDirectories(dir);
				java.nio.file.Path target = dir.resolve(name);
				if (!java.nio.file.Files.exists(target)) {
					java.nio.file.Files.copy(file, target);
				}
				selected = name;
				say("Added " + display(name));
			} catch (java.io.IOException e) {
				say("Couldn't add " + name + ": " + e.getMessage());
			}
		}
		rescan();
	}

	private void say(String text) {
		notice = text;
		noticeAt = System.currentTimeMillis();
	}

	//? if <26.1 {
	@Override
	public void onFilesDropped(List<java.nio.file.Path> paths) {
		add(paths);
	}
	//?} else {
	/*@Override
	public void onFilesDrop(List<java.nio.file.Path> paths) {
		add(paths);
	}
	*///?}

	private void openFolder() {
		try {
			java.nio.file.Files.createDirectories(ShaderPackSelection.folder());
			net.veloclient.velo.client.gui.FileManagerOpener.open(ShaderPackSelection.folder().toFile(), msg -> { });
		} catch (Exception e) {
			net.veloclient.velo.VeloClient.LOGGER.warn("Shader packs: can't open the folder", e);
		}
	}

	// ---- input ----

	@Override
	public boolean mouseClicked(Click click, boolean doubled) {
		for (VeloUi.Hit hit : List.copyOf(hits)) {
			if (hit.contains(click.x(), click.y())) {
				hit.action().run();
				net.veloclient.velo.client.sound.VeloUiSounds.click(1.0f);
				return true;
			}
		}
		return super.mouseClicked(click, doubled);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		if (VeloUi.inside(mouseX, mouseY, listX, listY, listW, listH)) {
			scroll -= verticalAmount * ROW_H;
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
	}

	@Override
	protected String[] headerTabs() {
		return net.veloclient.velo.client.gui.window.PageTabs.CONTENT.labels();
	}

	@Override
	protected int headerTab() {
		return 2;
	}

	@Override
	protected void selectHeaderTab(int index) {
		if (index != 2) {
			net.veloclient.velo.client.gui.window.PageTabs.CONTENT.open(this, index);
		}
	}

}
