package net.veloclient.velo.client.sound;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import net.veloclient.velo.client.gui.packs.PackUi;
import net.veloclient.velo.client.gui.title.MenuKit;
import net.veloclient.velo.client.gui.widget.VeloAnim;
import net.veloclient.velo.client.gui.widget.VeloDraw;
import net.veloclient.velo.client.gui.widget.VeloStyle;
import net.veloclient.velo.client.gui.widget.VeloUi;
import net.veloclient.velo.client.gui.window.VeloWindow;
import net.veloclient.velo.client.modules.qol.SoundVolumeModule;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Sound Volume's editor: every sound the game knows (vanilla, mods, resource packs) with its own 0-200 % slider, sorted
 * into groups with one master slider each, a search over names, ids and subtitles, a preview button per sound and
 * changed sounds highlighted.
 */
public final class SoundVolumeScreen extends VeloWindow {

	private static final int RAIL_W = 168;
	private static final int ROW_H = 30;
	/** Rail pages before the groups. */
	private static final int PAGE_ALL = -1;
	private static final int PAGE_CHANGED = -2;

	private final List<SoundVolumeBridge.Entry> entries;
	private final List<VeloUi.Hit> hits = new ArrayList<>();
	private List<SoundVolumeBridge.Entry> shown = List.of();
	private String shownKey = "";
	private TextFieldWidget search;
	private String query = "";
	private int page = PAGE_ALL;
	private float scroll;
	private float scrollTarget;
	private float maxScroll;
	private final int[] listArea = new int[4];
	private PackUi.SliderDrag slider;
	private long lastRefresh;
	private String previewId;
	private String status = "";
	private long statusAt;
	private List<String> tooltip = List.of();

	public SoundVolumeScreen(Screen parent) {
		super(Text.literal("Sound Volume"), 860, 520);
		returnTo(parent);
		entries = SoundVolumeBridge.list();
	}

	/** Opens the editor over whatever screen is open (module settings, R-Shift...). */
	public static void open() {
		MinecraftClient.getInstance().setScreen(new SoundVolumeScreen(net.veloclient.velo.client.util.ClientCompat.currentScreen()));
	}

	@Override
	protected void layoutContent() {
		this.clearChildren();
		int x = contentX() + RAIL_W + 14;
		search = new TextFieldWidget(this.textRenderer, x + 22, contentY() + 6, searchWidth() - 28, 12, Text.literal("Search"));
		search.setPlaceholder(VeloUi.placeholder("Search sounds - e.g. rain, thunder, creeper"));
		search.setDrawsBackground(false);
		search.setMaxLength(80);
		search.setText(query);
		search.setChangedListener(v -> {
			query = v;
			scrollTarget = 0;
		});
		addDrawableChild(search);
	}

	private int searchWidth() {
		return Math.min(300, (contentWidth() - RAIL_W - 14) / 2);
	}

	private void setStatus(String s) {
		status = s;
		statusAt = System.currentTimeMillis();
	}

	// ---- Data ----

	private List<SoundVolumeBridge.Entry> shownEntries() {
		String key = query + "|" + page + "|" + (page == PAGE_CHANGED ? SoundVolumes.revision() : 0);
		if (key.equals(shownKey)) {
			return shown;
		}
		String q = query.trim().toLowerCase(Locale.ROOT);
		List<SoundVolumeBridge.Entry> out = new ArrayList<>();
		for (SoundVolumeBridge.Entry e : entries) {
			// a search looks through every sound, whatever page is open
			if (q.isEmpty() && page >= 0 && e.group().ordinal() != page) {
				continue;
			}
			if (q.isEmpty() && page == PAGE_CHANGED && SoundVolumes.volume(e.id()) == 100) {
				continue;
			}
			if (!q.isEmpty()) {
				boolean all = true;
				for (String word : q.split("\\s+")) {
					all &= e.search().contains(word);
				}
				if (!all) {
					continue;
				}
			}
			out.add(e);
		}
		shown = out;
		shownKey = key;
		return out;
	}

	private int count(SoundVolumes.Group group) {
		int n = 0;
		for (SoundVolumeBridge.Entry e : entries) {
			if (e.group() == group) {
				n++;
			}
		}
		return n;
	}

	/** Every change switches the module on (sliders on an off module would do nothing) and re-applies playing sounds now and then. */
	private void edited(boolean refreshNow) {
		SoundVolumeModule module = SoundVolumeModule.get();
		if (module != null && !module.isEnabled()) {
			module.setEnabled(true);
			setStatus("Sound Volume is on now.");
		}
		long now = System.currentTimeMillis();
		if (refreshNow || now - lastRefresh > 150) {
			lastRefresh = now;
			SoundVolumeBridge.refreshPlaying();
		}
	}

	private static int snap(double v) {
		return (int) Math.round(v / 5.0) * 5;
	}

	// ---- Drawing ----

	@Override
	protected void renderContentLayer(DrawContext context, int mouseX, int mouseY, float delta) {
		PackUi.frame();
		hits.clear();
		tooltip = List.of();
		int x = contentX();
		int y = contentY();
		int bottom = contentBottom();
		drawRail(context, x, y, RAIL_W, bottom - y, mouseX, mouseY);
		int mainX = x + RAIL_W + 14;
		int mainW = contentWidth() - RAIL_W - 14;

		// Top bar: search, module switch, reset.
		int searchW = searchWidth();
		VeloStyle.drawInputField(context, mainX, y, searchW, 24, search != null && search.isFocused(), VeloUi.inside(mouseX, mouseY, mainX, y, searchW, 24));
		VeloDraw.searchGlyph(context, mainX + 11, y + 12, 10, MenuKit.TEXT_3);
		SoundVolumeModule module = SoundVolumeModule.get();
		boolean on = module != null && module.isEnabled();
		int bx = mainX + mainW - 92;
		hits.add(PackUi.button(context, bx, y + 3, 92, 18, "Reset all", 0, SoundVolumes.anyChange(), mouseX, mouseY, () -> {
			SoundVolumes.resetAll();
			edited(true);
			setStatus("Every sound is back to 100 %.");
		}));
		bx -= 96;
		hits.add(PackUi.button(context, bx, y + 3, 92, 18, on ? "Module on" : "Module off", on ? 1 : 0, module != null, mouseX, mouseY, () -> {
			module.setEnabled(!module.isEnabled());
			SoundVolumeBridge.refreshPlaying();
		}));
		if (VeloUi.inside(mouseX, mouseY, bx, y + 3, 92, 18)) {
			tooltip = List.of("Sound Volume " + (on ? "on" : "off"), on ? "Click to hear every sound as vanilla again" : "Click to use your volumes");
		}

		int top = y + 34;
		int footer = bottom - 24;
		if (page >= 0 && query.isBlank()) {
			top = drawGroupCard(context, mainX, top, mainW, SoundVolumes.Group.values()[page], mouseX, mouseY) + 8;
		}
		drawList(context, mainX, top, mainW, footer - top - 6, mouseX, mouseY);

		// Footer.
		String hint = !status.isEmpty() && System.currentTimeMillis() - statusAt < 6000 ? status
				: "0 % mutes a sound. Above 100 % makes quiet sounds louder, up to the game's full volume.";
		MenuKit.text(context, this.textRenderer, MenuKit.ui(VeloUi.trim(hint, mainW - 90)), mainX, bottom - 13, MenuKit.TEXT_3);
		hits.add(PackUi.button(context, x + contentWidth() - 70, bottom - 19, 70, 19, "Done", 1, true, mouseX, mouseY, this::requestClose));
	}

	@Override
	protected void renderOverlayLayer(DrawContext context, int mouseX, int mouseY, float delta) {
		if (!tooltip.isEmpty() && slider == null) {
			PackUi.tooltip(context, tooltip, mouseX, mouseY, this.width, this.height);
		}
	}

	private void drawRail(DrawContext context, int x, int y, int w, int h, int mouseX, int mouseY) {
		MenuKit.panel(context, x, y, w, h, 8);
		VeloDraw.fillRounded(context, x + 8, y + 8, 28, 28, 6, VeloUi.withAlpha(VeloStyle.accent(), 0x30));
		PackUi.glyph(context, "sound", x + 22, y + 22, 16, MenuKit.TEXT);
		MenuKit.text(context, this.textRenderer, MenuKit.uiBold("Sound Volume"), x + 42, y + 11, MenuKit.TEXT);
		MenuKit.text(context, this.textRenderer, MenuKit.small(entries.size() + " sounds"), x + 42, y + 23, MenuKit.TEXT_3);
		int ry = y + 46;
		ry = railItem(context, x, ry, w, "All sounds", String.valueOf(entries.size()), false, page == PAGE_ALL, mouseX, mouseY, () -> openPage(PAGE_ALL));
		int changed = SoundVolumes.changedCount();
		ry = railItem(context, x, ry, w, "Changed", String.valueOf(changed), changed > 0, page == PAGE_CHANGED, mouseX, mouseY, () -> openPage(PAGE_CHANGED));
		ry += 6;
		PackUi.heading(context, "Groups", x + 14, ry);
		ry += 12;
		for (SoundVolumes.Group group : SoundVolumes.Group.values()) {
			if (ry + 18 > y + h - 4) {
				break;
			}
			int n = count(group);
			if (n == 0) {
				continue;
			}
			int gv = SoundVolumes.groupVolume(group);
			boolean groupChanged = gv != 100 || SoundVolumes.changedCount(group) > 0;
			String right = gv != 100 ? gv + "%" : String.valueOf(n);
			int index = group.ordinal();
			ry = railItem(context, x, ry, w, group.label, right, groupChanged, page == index, mouseX, mouseY, () -> openPage(index));
		}
	}

	private int railItem(DrawContext context, int x, int y, int w, String label, String right, boolean marked, boolean active, int mouseX, int mouseY,
			Runnable action) {
		boolean hovered = VeloUi.inside(mouseX, mouseY, x + 6, y, w - 12, 17);
		float h = PackUi.hover("svrail:" + label, hovered || active);
		if (h > 0.01f) {
			VeloDraw.fillRounded(context, x + 6, y, w - 12, 17, 5, active ? VeloUi.withAlpha(VeloStyle.accent(), 0x40) : VeloUi.withAlpha(0xFFFFFFFF, Math.round(0x14 * h)));
		}
		if (active) {
			VeloDraw.fillRounded(context, x + 6, y + 4, 2, 9, 1, VeloStyle.accent());
		}
		MenuKit.text(context, this.textRenderer, MenuKit.ui(label), x + 14 + Math.round(h * 2), y + 5, active ? MenuKit.TEXT : VeloAnim.lerpArgb(MenuKit.TEXT_2, MenuKit.TEXT, h));
		Text n = MenuKit.small(right);
		MenuKit.text(context, this.textRenderer, n, x + w - 14 - this.textRenderer.getWidth(n), y + 6, marked ? MenuKit.accentText() : MenuKit.TEXT_3);
		hits.add(new VeloUi.Hit(x + 6, y, w - 12, 17, action));
		return y + 19;
	}

	private void openPage(int p) {
		page = p;
		scroll = 0;
		scrollTarget = 0;
		if (!query.isBlank() && search != null) {
			search.setText("");
		}
		restartPageIn();
	}

	/** The group's master slider (multiplies every sound in it) and its reset. Returns the card's bottom. */
	private int drawGroupCard(DrawContext context, int x, int y, int w, SoundVolumes.Group group, int mouseX, int mouseY) {
		int h = 46;
		int gv = SoundVolumes.groupVolume(group);
		boolean changed = gv != 100;
		VeloDraw.fillRounded(context, x, y, w, h, 8, changed ? VeloUi.withAlpha(VeloStyle.accent(), 0x1C) : 0x0CFFFFFF);
		MenuKit.text(context, this.textRenderer, MenuKit.uiBold(group.label + " - all sounds"), x + 12, y + 9, MenuKit.TEXT);
		MenuKit.text(context, this.textRenderer, MenuKit.small("Multiplies every sound below (on top of its own slider)"), x + 12, y + 24, MenuKit.TEXT_3);
		int resetW = 96;
		int sw = Math.min(260, w - 300);
		int sx = x + w - 12 - resetW - 10 - sw;
		hits.add(PackUi.slider(context, "group:" + group.name(), sx, y + 9, sw, "Group volume", gv + "%", gv, 0, SoundVolumes.MAX, mouseX, mouseY, slider,
				v -> {
					SoundVolumes.setGroupVolume(group, snap(v));
					edited(false);
				}, d -> slider = d));
		int groupEdits = SoundVolumes.changedCount(group);
		hits.add(PackUi.button(context, x + w - 12 - resetW, y + 14, resetW, 18, "Reset group", 0, changed || groupEdits > 0, mouseX, mouseY, () -> {
			SoundVolumes.resetGroup(group);
			edited(true);
			setStatus(group.label + ": every sound back to 100 %.");
		}));
		if (VeloUi.inside(mouseX, mouseY, x + w - 12 - resetW, y + 14, resetW, 18)) {
			tooltip = List.of("Reset group", "The group slider and all " + groupEdits + " changed sounds in it back to 100 %");
		}
		return y + h;
	}

	private void drawList(DrawContext context, int x, int y, int w, int h, int mouseX, int mouseY) {
		List<SoundVolumeBridge.Entry> list = shownEntries();
		listArea[0] = x;
		listArea[1] = y;
		listArea[2] = w;
		listArea[3] = h;
		maxScroll = Math.max(0, list.size() * ROW_H - h);
		scrollTarget = Math.max(0, Math.min(maxScroll, scrollTarget));
		scroll += (scrollTarget - scroll) * 0.35f;
		if (Math.abs(scrollTarget - scroll) < 0.5f) {
			scroll = scrollTarget;
		}
		if (list.isEmpty()) {
			String empty = page == PAGE_CHANGED && query.isBlank() ? "Nothing changed yet - every sound plays at 100 %." : "No sound matches \"" + query.trim() + "\".";
			Text t = MenuKit.ui(empty);
			MenuKit.text(context, this.textRenderer, t, x + (w - this.textRenderer.getWidth(t)) / 2, y + 30, MenuKit.TEXT_3);
			return;
		}
		boolean previewOn = previewId != null && SoundVolumeBridge.previewPlaying();
		if (!previewOn) {
			previewId = null;
		}
		context.enableScissor(x, y, x + w, y + h);
		int first = Math.max(0, (int) (scroll / ROW_H));
		int last = Math.min(list.size() - 1, (int) ((scroll + h) / ROW_H));
		boolean listHover = VeloUi.inside(mouseX, mouseY, x, y, w, h);
		for (int i = first; i <= last; i++) {
			SoundVolumeBridge.Entry e = list.get(i);
			int ry = y + i * ROW_H - Math.round(scroll);
			drawRow(context, x, ry, w - 8, e, mouseX, mouseY, listHover, ry >= y && ry + ROW_H - 2 <= y + h);
		}
		context.disableScissor();
		if (maxScroll > 0) {
			int barH = Math.max(20, Math.round(h * h / (float) (list.size() * ROW_H)));
			int barY = y + Math.round((h - barH) * (scroll / maxScroll));
			VeloDraw.fillRounded(context, x + w - 3, barY, 3, barH, 1, 0x40FFFFFF);
		}
	}

	private void drawRow(DrawContext context, int x, int y, int w, SoundVolumeBridge.Entry e, int mouseX, int mouseY, boolean listHover, boolean clickable) {
		int v = SoundVolumes.volume(e.id());
		boolean changed = v != 100;
		boolean hovered = listHover && VeloUi.inside(mouseX, mouseY, x, y, w, ROW_H - 2);
		float hv = PackUi.hover("svrow:" + e.id(), hovered);
		int bg = changed ? VeloUi.withAlpha(VeloStyle.accent(), 0x1E + Math.round(0x10 * hv)) : VeloUi.withAlpha(0xFFFFFFFF, 0x06 + Math.round(0x0C * hv));
		VeloDraw.fillRounded(context, x, y, w, ROW_H - 2, 6, bg);
		if (changed) {
			VeloDraw.fillRounded(context, x + 1, y + 7, 2, ROW_H - 16, 1, VeloStyle.accent());
		}
		// Preview.
		boolean playing = e.id().equals(previewId);
		VeloUi.Hit play = PackUi.iconButton(context, x + 7, y + 5, 18, playing ? "stop" : "play", playing, mouseX, mouseY, () -> togglePreview(e));
		// Names.
		int sliderW = Math.min(220, Math.max(120, w / 3));
		int resetX = x + w - 6 - 18;
		int sliderX = resetX - 12 - sliderW;
		int nameX = x + 32;
		int nameW = sliderX - 14 - nameX;
		MenuKit.text(context, this.textRenderer, MenuKit.fit(this.textRenderer, changed ? MenuKit.uiBold(e.name()) : MenuKit.ui(e.name()), nameW), nameX, y + 5,
				MenuKit.TEXT);
		String second = e.subtitle().isEmpty() ? e.id() : e.subtitle() + "  -  " + e.id();
		MenuKit.text(context, this.textRenderer, MenuKit.fit(this.textRenderer, MenuKit.small(second), nameW), nameX, y + 17, MenuKit.TEXT_3);
		// Slider (0-200 %).
		VeloUi.Hit sliderHit = PackUi.slider(context, "sound:" + e.id(), sliderX, y + 3, sliderW, "", v + "%", v, 0, SoundVolumes.MAX, mouseX, mouseY, slider,
				val -> {
					SoundVolumes.setVolume(e.id(), snap(val));
					edited(false);
				}, d -> slider = d);
		// 100 % mark on the track.
		context.fill(sliderX + sliderW / 2, y + 14, sliderX + sliderW / 2 + 1, y + 20, 0x50FFFFFF);
		VeloUi.Hit reset = null;
		if (changed) {
			reset = PackUi.iconButton(context, resetX, y + 5, 18, "reload", false, mouseX, mouseY, () -> {
				SoundVolumes.setVolume(e.id(), 100);
				edited(true);
			});
		}
		if (!clickable) {
			return;
		}
		hits.add(play);
		hits.add(sliderHit);
		if (reset != null) {
			hits.add(reset);
		}
		if (hovered) {
			if (VeloUi.inside(mouseX, mouseY, x + 7, y + 5, 18, 18)) {
				tooltip = List.of(playing ? "Stop" : "Play", "Plays the sound at the volume you set");
			} else if (reset != null && VeloUi.inside(mouseX, mouseY, resetX, y + 5, 18, 18)) {
				tooltip = List.of("Reset to 100 %");
			} else if (VeloUi.inside(mouseX, mouseY, sliderX, y, sliderW, ROW_H)) {
				int group = SoundVolumes.groupVolume(e.group());
				tooltip = group == 100 ? List.of(e.name(), v + " %")
						: List.of(e.name(), v + " % x " + e.group().label + " group " + group + " % = " + Math.round(v * group / 100f) + " %");
			}
		}
	}

	private void togglePreview(SoundVolumeBridge.Entry e) {
		if (e.id().equals(previewId)) {
			SoundVolumeBridge.stopPreview();
			previewId = null;
			return;
		}
		SoundVolumeModule module = SoundVolumeModule.get();
		boolean on = module != null && module.isEnabled();
		if (on && SoundVolumes.factor(e.id()) <= 0f) {
			setStatus(e.name() + " is muted - raise its slider to hear it.");
			return;
		}
		SoundVolumeBridge.preview(e.id());
		previewId = e.id();
	}

	// ---- Input ----

	@Override
	public boolean mouseClicked(Click click, boolean doubled) {
		for (VeloUi.Hit hit : List.copyOf(hits)) {
			if (hit.contains(click.x(), click.y())) {
				hit.action().run();
				return true;
			}
		}
		return super.mouseClicked(click, doubled);
	}

	@Override
	public boolean mouseDragged(Click click, double offsetX, double offsetY) {
		if (slider != null) {
			slider.update(click.x());
			return true;
		}
		return super.mouseDragged(click, offsetX, offsetY);
	}

	@Override
	public boolean mouseReleased(Click click) {
		if (slider != null) {
			slider = null;
			lastRefresh = 0;
			SoundVolumeBridge.refreshPlaying();
			return true;
		}
		return super.mouseReleased(click);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		if (VeloUi.inside(mouseX, mouseY, listArea[0], listArea[1], listArea[2], listArea[3])) {
			scrollTarget = Math.max(0, Math.min(maxScroll, scrollTarget - (float) verticalAmount * 45));
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
	}

	@Override
	public void removed() {
		SoundVolumeBridge.stopPreview();
		net.veloclient.velo.client.profile.VeloProfileStore.saveActive();
		super.removed();
	}

	/** Dev-only (screenshot tour): a few example values and a page. */
	public void demoForTour() {
		SoundVolumes.setVolume("minecraft:entity.lightning_bolt.thunder", 20);
		SoundVolumes.setVolume("minecraft:weather.rain", 100);
		SoundVolumes.setVolume("minecraft:weather.rain.above", 60);
		SoundVolumes.setGroupVolume(SoundVolumes.Group.WEATHER, 80);
		openPage(SoundVolumes.Group.WEATHER.ordinal());
		edited(true);
		SoundVolumeBridge.preview("minecraft:entity.lightning_bolt.thunder");
		previewId = "minecraft:entity.lightning_bolt.thunder";
		System.out.println("[Velo tour] sound volume: " + entries.size() + " sounds, thunder factor "
				+ SoundVolumes.factor("minecraft:entity.lightning_bolt.thunder") + " (module on: " + SoundVolumes.active() + ")");
	}

	/** Dev-only (screenshot tour). */
	public void searchForTour(String text) {
		if (search != null) {
			search.setText(text);
		}
	}
}
