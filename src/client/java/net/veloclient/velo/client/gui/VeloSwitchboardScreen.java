package net.veloclient.velo.client.gui;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import net.veloclient.velo.client.gui.title.MenuKit;
import net.veloclient.velo.client.gui.widget.VeloDraw;
import net.veloclient.velo.client.gui.widget.VeloStyle;
import net.veloclient.velo.client.gui.widget.VeloUi;
import net.veloclient.velo.client.gui.window.VeloWindow;
import net.veloclient.velo.client.mods.LauncherProfiles;
import net.veloclient.velo.client.mods.LiveSwitchBridge;
import net.veloclient.velo.client.mods.ModConfigs;
import net.veloclient.velo.client.mods.ModStats;
import net.veloclient.velo.client.mods.ModrinthMods;
import net.veloclient.velo.client.theme.ThemeManager;
import net.veloclient.velo.client.theme.Theme;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The Mods page when LiveSwitch (by urivo) is installed: a switchboard. Every mod carries a coloured edge - green switches
 * while you play, amber waits for a restart, grey stays - with a search on top, filters for exactly those groups, and a
 * side panel that says what switching would do before you do it. Settings screens, profiles and dropping in new jars are
 * here too. The bar on top picks whose mods are shown: the running game's (switched through LiveSwitch) or another launcher
 * profile's, edited as files while the game stays as it is. Several mods can be ticked and switched or removed at once.
 * Without LiveSwitch (or if it misbehaves) {@link VeloModsScreen} takes over.
 */
public final class VeloSwitchboardScreen extends VeloWindow implements net.veloclient.velo.client.gui.window.MenuPage {

	private static final int INSTANT = 0xFF46D68C;
	private static final int RESTART = 0xFFFFB347;
	private static final int LOCKED = 0xFF8B8B96;
	private static final int ROW = 36;
	private static final int PANEL = 214;
	private static final long REFRESH_MILLIS = 3000;

	private enum Filter { ALL, INSTANT, RESTART, OFF, PENDING, LIBRARIES }

	/** A switch that needs a yes first. */
	private record Asking(LiveSwitchBridge.Entry mod, boolean on, LiveSwitchBridge.Preview preview) {
	}

	private static Filter filter = Filter.ALL;
	private static String selected;

	private List<LiveSwitchBridge.Entry> mods = List.of();
	private long readAt;
	private boolean liveAvailable;
	private TextFieldWidget searchField;
	private TextFieldWidget profileField;
	private String search = "";
	private double scroll;
	private Asking asking;
	/** The name field for a new set is open in the profile bar. */
	private boolean naming;
	private int barFirst;
	private List<String> profiles = List.of();
	private String activeProfile;
	private List<LauncherProfiles.Profile> launcherProfiles = List.of();
	/** A launcher profile waiting for a yes, with what switching to it does. */
	private LauncherProfiles.Profile switchTo;
	private LauncherProfiles.Plan switchPlan;
	private String toast = "";
	private Runnable undo;
	private long toastUntil;
	private final List<VeloUi.Hit> hits = new ArrayList<>();

	/** Another launcher profile whose mods are shown and edited, or null for the running game's. */
	private LauncherProfiles.Profile viewing;
	private final java.util.Map<String, Path> viewFiles = new java.util.HashMap<>();
	private long viewStamp;
	/** Ticked mods, by id. */
	private final java.util.Set<String> picked = new java.util.LinkedHashSet<>();
	private boolean confirmRemove;

	// "Get mods": the same window looks through Modrinth instead of the installed mods
	private boolean browsing;
	private final List<ModrinthMods.Found> found = new ArrayList<>();
	private final java.util.Map<String, net.minecraft.util.Identifier> icons = new java.util.concurrent.ConcurrentHashMap<>();
	private final java.util.Set<String> iconAsked = new java.util.HashSet<>();
	/** projectId -> "Adding...", "Added", "After restart", "Installed" or what went wrong. */
	private final java.util.Map<String, String> adding = new java.util.concurrent.ConcurrentHashMap<>();
	private String asked;
	private String typed = "";
	private long typedAt;
	private int generation;
	private boolean loading;
	private boolean more;
	private String browseError = "";

	public VeloSwitchboardScreen(Screen parent) {
		super(Text.literal("Mods"), 760, 470);
		returnTo(parent);
	}

	/** LiveSwitch's own screen (its key, command or button): Velo's opens instead. */
	public static void maybeReplace(MinecraftClient client, Screen screen) {
		if (screen.getClass().getName().equals("dev.liveswitch.client.screen.LiveSwitchScreen") && LiveSwitchBridge.usable()) {
			client.setScreen(new VeloSwitchboardScreen(null));
		}
	}

	@Override
	public String railId() {
		return "mods";
	}

	@Override
	public int shellMaxContentWidth() {
		return 900;
	}

	@Override
	protected void layoutContent() {
		if (searchField != null) {
			search = searchField.getText();
		}
		this.clearChildren();
		searchField = new TextFieldWidget(this.textRenderer, contentX() + 20, contentY() + 5, 180, 14, Text.literal("Search"));
		searchField.setDrawsBackground(false);
		searchField.setPlaceholder(VeloUi.placeholder(browsing ? "Search Modrinth..." : "Search by name, id or what it does..."));
		searchField.setText(search);
		searchField.setChangedListener(value -> scroll = 0);
		addDrawableChild(searchField);
		profileField = new TextFieldWidget(this.textRenderer, 0, 0, 150, 14, Text.literal("Profile name"));
		profileField.setDrawsBackground(false);
		profileField.setMaxLength(32);
		profileField.setPlaceholder(VeloUi.placeholder("Name this set of mods"));
		profileField.visible = false;
		addDrawableChild(profileField);
		launcherProfiles = LauncherProfiles.list();
		refresh();
	}

	private void refresh() {
		if (viewing == null) {
			mods = LiveSwitchBridge.mods();
		} else {
			Path folder = viewing.folder().resolve("mods");
			long stamp = LauncherProfiles.stamp(folder);
			if (stamp != viewStamp) {
				viewStamp = stamp;
				viewFiles.clear();
				List<LiveSwitchBridge.Entry> read = new ArrayList<>();
				for (LauncherProfiles.ModFile file : LauncherProfiles.files(folder)) {
					viewFiles.put(file.mod().id(), file.jar());
					read.add(file.mod());
				}
				mods = read;
			}
		}
		picked.removeIf(id -> mods.stream().noneMatch(m -> m.id().equals(id)));
		ModStats.ask(viewing == null ? net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir().resolve("mods") : viewing.folder().resolve("mods"));
		liveAvailable = LiveSwitchBridge.live();
		readAt = System.currentTimeMillis();
		profiles = LiveSwitchBridge.profiles();
		activeProfile = LiveSwitchBridge.activeProfile();
	}

	private void view(LauncherProfiles.Profile profile) {
		viewing = profile;
		viewStamp = 0;
		mods = List.of();
		picked.clear();
		selected = null;
		scroll = 0;
		if (filter == Filter.INSTANT || filter == Filter.RESTART || filter == Filter.PENDING) {
			filter = Filter.ALL;
		}
		refresh();
	}

	private boolean instant(LiveSwitchBridge.Entry mod) {
		return !mod.file() && !mod.locked() && !mod.pending() && mod.live() && liveAvailable;
	}

	private int colorOf(LiveSwitchBridge.Entry mod) {
		return mod.file() ? mod.on() && !mod.locked() ? INSTANT : LOCKED : mod.locked() ? LOCKED : instant(mod) ? INSTANT : RESTART;
	}

	private boolean matches(LiveSwitchBridge.Entry mod, Filter f, String needle) {
		if (!needle.isEmpty() && !mod.name().toLowerCase(Locale.ROOT).contains(needle) && !mod.id().contains(needle)
				&& !mod.description().toLowerCase(Locale.ROOT).contains(needle)) {
			return false;
		}
		return switch (f) {
			case ALL -> !mod.library() || !needle.isEmpty();
			case INSTANT -> !mod.library() && instant(mod);
			case RESTART -> !mod.library() && !mod.locked() && !instant(mod);
			case OFF -> !mod.on();
			case PENDING -> mod.pending();
			case LIBRARIES -> mod.library();
		};
	}

	private List<LiveSwitchBridge.Entry> shown() {
		String needle = searchField == null ? "" : searchField.getText().strip().toLowerCase(Locale.ROOT);
		List<LiveSwitchBridge.Entry> out = new ArrayList<>();
		for (LiveSwitchBridge.Entry mod : mods) {
			if (matches(mod, filter, needle)) {
				out.add(mod);
			}
		}
		out.sort((a, b) -> a.name().compareToIgnoreCase(b.name()));
		return out;
	}

	// ---- Drawing ----

	@Override
	protected void renderContentLayer(DrawContext context, int mouseX, int mouseY, float delta) {
		if (System.currentTimeMillis() - readAt > REFRESH_MILLIS && asking == null && switchPlan == null && !confirmRemove) {
			refresh();
		}
		if (!LiveSwitchBridge.usable()) {
			this.client.setScreen(new VeloModsScreen(null));
			return;
		}
		hits.clear();
		boolean overlay = asking != null || switchPlan != null || confirmRemove;
		// under an overlay nothing behind it reacts to the mouse
		int mx = overlay ? -1000 : mouseX;
		int my = overlay ? -1000 : mouseY;
		searchField.visible = !overlay;
		profileField.visible = naming && !browsing && !overlay;
		Theme theme = ThemeManager.active();
		int x = contentX();
		int y = contentY();
		int width = contentWidth();

		if (!browsing) {
			drawProfileBar(context, x, y, width, mx, my);
			y += 26;
		}
		searchField.setY(y + 8);
		int searchW = browsing ? width - 90 : width - 190;
		VeloStyle.drawInputField(context, x, y, searchW, 24, searchField.isFocused(), VeloUi.inside(mx, my, x, y, searchW, 24));
		searchField.setWidth(Math.max(20, searchW - 26));
		VeloDraw.searchGlyph(context, x + 11f, y + 12f, 10f, VeloUi.muted());
		if (browsing) {
			hits.add(VeloUi.pill(context, x + searchW + 6, y + 2, 84, 20, "Back", 0, mx, my, () -> browse(false)));
			drawBrowse(context, x, y + 32, width, contentBottom() - 16, mx, my);
			drawFooter(context, x, width);
			drawToast(context, x, width, contentBottom() - 16, mx, my);
			return;
		}
		hits.add(VeloUi.pill(context, x + searchW + 6, y + 2, 84, 20, "Get mods", 1, mx, my, () -> browse(true)));
		hits.add(VeloUi.pill(context, x + searchW + 96, y + 2, 94, 20, "Mods folder", 0, mx, my,
				() -> FileManagerOpener.open(net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir().resolve("mods").toFile(), this::flash)));

		int chipY = y + 32;
		int chipX = x;
		for (Filter f : Filter.values()) {
			if (viewing != null && (f == Filter.INSTANT || f == Filter.RESTART || f == Filter.PENDING)) {
				continue;
			}
			long count = mods.stream().filter(m -> matches(m, f, "")).count();
			String label = switch (f) {
				case ALL -> "All";
				case INSTANT -> "Instant";
				case RESTART -> "Restart";
				case OFF -> "Off";
				case PENDING -> "Waiting";
				case LIBRARIES -> "Libraries";
			} + "  " + count;
			int dot = f == Filter.INSTANT ? INSTANT : f == Filter.RESTART ? RESTART : 0;
			int w = this.textRenderer.getWidth(label) + (dot != 0 ? 28 : 18);
			boolean active = f == filter;
			VeloDraw.fillRounded(context, chipX, chipY, w, 18, 9, active ? theme.accentStart()
					: VeloUi.inside(mx, my, chipX, chipY, w, 18) ? 0x22FFFFFF : VeloStyle.glassOr(0xFF1C1A1C, 0x14FFFFFF));
			if (dot != 0) {
				VeloDraw.fillRounded(context, chipX + 9, chipY + 6, 6, 6, 3, dot);
			}
			context.drawTextWithShadow(this.textRenderer, label, chipX + (dot != 0 ? 19 : 9), chipY + 5, active ? theme.onAccent() : theme.text());
			hits.add(new VeloUi.Hit(chipX, chipY, w, 18, () -> {
				filter = f;
				scroll = 0;
			}));
			chipX += w + 4;
		}

		drawViewNote(context, chipX + 8, chipY, x + width - chipX - 8, mx, my);
		int top = chipY + 26;
		int bottom = contentBottom() - 16;
		boolean panel = width >= 480;
		int listW = panel ? width - PANEL - 8 : width;
		drawList(context, x, top, listW, bottom - top, mx, my);
		if (panel) {
			drawPanel(context, x + listW + 8, top, PANEL, bottom - top, mx, my);
		}
		if (picked.isEmpty()) {
			drawFooter(context, x, width);
		} else {
			drawPicked(context, x, mx, my);
		}
		drawToast(context, x, listW, bottom, mx, my);
		if (confirmRemove) {
			drawRemove(context, mouseX, mouseY);
		} else if (switchPlan != null) {
			drawSwitch(context, mouseX, mouseY);
		} else if (asking != null) {
			drawAsking(context, mouseX, mouseY);
		}
	}

	// ---- Get mods (Modrinth) ----

	private ModrinthMods.Target target() {
		if (viewing == null) {
			return ModrinthMods.running();
		}
		java.util.Set<String> there = java.util.Set.copyOf(viewFiles.keySet());
		return new ModrinthMods.Target(viewing.version(), viewing.folder().resolve("mods"), there::contains);
	}

	private void browse(boolean on) {
		browsing = on;
		found.clear();
		adding.clear();
		scroll = 0;
		search = "";
		searchField = null;
		asked = null;
		typed = "";
		typedAt = 0;
		layoutContent();
	}

	private void ask(int offset) {
		String query = typed;
		int mine = ++generation;
		asked = query;
		loading = true;
		browseError = "";
		String version = target().gameVersion();
		Thread.ofVirtual().start(() -> {
			List<ModrinthMods.Found> page = null;
			String error = "";
			try {
				page = ModrinthMods.search(query, offset, version);
			} catch (Exception e) {
				error = "Couldn't reach Modrinth";
			}
			List<ModrinthMods.Found> result = page;
			String failed = error;
			MinecraftClient.getInstance().execute(() -> {
				if (mine != generation) {
					return;
				}
				loading = false;
				browseError = failed;
				if (offset == 0) {
					found.clear();
				}
				if (result != null) {
					found.addAll(result);
				}
				more = result != null && result.size() == ModrinthMods.PAGE;
			});
		});
	}

	private void drawBrowse(DrawContext context, int x, int top, int width, int bottom, int mouseX, int mouseY) {
		String query = searchField.getText().strip();
		if (!query.equals(typed)) {
			typed = query;
			typedAt = System.currentTimeMillis();
		}
		if (!typed.equals(asked) && System.currentTimeMillis() - typedAt > 350) {
			scroll = 0;
			ask(0);
		}
		int row = 44;
		int total = found.size() * (row + 3);
		int height = bottom - top;
		scroll = Math.max(0, Math.min(scroll, Math.max(0, total - height)));
		if (found.isEmpty()) {
			context.drawCenteredTextWithShadow(this.textRenderer, Text.literal(!browseError.isEmpty() ? browseError : loading || asked == null ? "Searching..."
					: "Nothing found for " + target().gameVersion() + "."), x + width / 2, top + 30, VeloUi.muted());
			return;
		}
		if (more && !loading && scroll > total - height - 80) {
			ask(found.size());
		}
		context.enableScissor(x, top, x + width, bottom);
		int cursor = top - (int) scroll;
		for (ModrinthMods.Found mod : found) {
			if (cursor + row >= top && cursor <= bottom) {
				drawFound(context, mod, x, cursor, width - 6, row, mouseX, mouseY, top, bottom);
			}
			cursor += row + 3;
		}
		context.disableScissor();
	}

	private void drawFound(DrawContext context, ModrinthMods.Found mod, int x, int y, int width, int row, int mouseX, int mouseY, int clipTop, int clipBottom) {
		Theme theme = ThemeManager.active();
		VeloDraw.fillRounded(context, x, y, width, row, 7, VeloStyle.glassOr(0xFF1C1A1C, 0x0CFFFFFF));
		var icon = icons.get(mod.projectId());
		if (icon != null) {
			context.drawTexture(net.minecraft.client.gl.RenderPipelines.GUI_TEXTURED, icon, x + 8, y + 7, 0f, 0f, 30, 30, 30, 30);
		} else {
			VeloDraw.fillRounded(context, x + 8, y + 7, 30, 30, 6, 0x22FFFFFF);
			if (!mod.iconUrl().isEmpty() && iconAsked.add(mod.projectId())) {
				RemoteTextureLoader.load(mod.iconUrl(), id -> icons.put(mod.projectId(), id));
			}
		}
		String state = adding.get(mod.projectId());
		if (state == null && target().installed().test(mod.slug())) {
			state = "Installed";
		}
		int button = 80;
		int textX = x + 46;
		int textW = width - 46 - button - 20;
		MenuKit.text(context, this.textRenderer, MenuKit.fit(this.textRenderer, MenuKit.uiBold(mod.title()), textW), textX, y + 7, theme.text());
		int titleW = Math.min(textW, MenuKit.width(this.textRenderer, MenuKit.uiBold(mod.title())));
		String about = "by " + mod.author() + "  -  " + short_(mod.downloads()) + " downloads";
		if (titleW + 50 < textW) {
			MenuKit.text(context, this.textRenderer, MenuKit.fit(this.textRenderer, MenuKit.ui(about), textW - titleW - 8), textX + titleW + 6, y + 7, VeloUi.muted());
		}
		boolean problem = state != null && !state.equals("Adding...") && !state.equals("Added") && !state.equals("After restart") && !state.equals("Installed");
		MenuKit.text(context, this.textRenderer, MenuKit.fit(this.textRenderer, MenuKit.ui(problem ? state : mod.description().replaceAll("\\s+", " ")), textW), textX, y + 24,
				problem ? RESTART : VeloUi.muted());
		int bx = x + width - button - 8;
		int by = y + (row - 20) / 2;
		boolean visible = mouseY >= clipTop && mouseY < clipBottom;
		if (state == null || problem) {
			VeloUi.Hit add = VeloUi.pill(context, bx, by, button, 20, problem ? "Try again" : "Add", 1, mouseX, mouseY, () -> add(mod));
			if (visible) {
				hits.add(add);
			}
		} else {
			Text label = MenuKit.ui(state);
			MenuKit.text(context, this.textRenderer, label, bx + (button - MenuKit.width(this.textRenderer, label)) / 2, by + 6,
					state.equals("After restart") ? RESTART : state.equals("Adding...") ? VeloUi.muted() : INSTANT);
		}
	}

	private static String short_(long n) {
		return n >= 1_000_000 ? (n / 100_000) / 10.0 + "M" : n >= 1_000 ? n / 1_000 + "k" : Long.toString(n);
	}

	/** Downloads off the render thread; then LiveSwitch takes the files, or they go into the other profile's folder. */
	private void add(ModrinthMods.Found mod) {
		adding.put(mod.projectId(), "Adding...");
		ModrinthMods.Target into = target();
		boolean here = viewing == null;
		String where = here ? "" : viewing.name();
		Thread.ofVirtual().start(() -> {
			List<Path> files;
			try {
				files = ModrinthMods.fetch(mod.projectId(), into);
				if (!here && !files.isEmpty()) {
					java.nio.file.Files.createDirectories(into.mods());
					for (Path file : files) {
						java.nio.file.Files.copy(file, into.mods().resolve(file.getFileName().toString()));
						ModrinthMods.discard(file);
					}
				}
			} catch (Exception e) {
				adding.put(mod.projectId(), e instanceof IllegalStateException ? e.getMessage() : "The download didn't work");
				return;
			}
			MinecraftClient.getInstance().execute(() -> {
				if (files.isEmpty()) {
					adding.put(mod.projectId(), "Installed");
					return;
				}
				if (!here) {
					adding.put(mod.projectId(), "Added");
					viewStamp = 0;
					flash(mod.title() + " added to " + where);
					refresh();
					return;
				}
				String said = LiveSwitchBridge.addJars(files);
				files.forEach(ModrinthMods::discard);
				adding.put(mod.projectId(), said.startsWith("Loaded") && !said.contains("After a restart") ? "Added"
						: said.contains("After a restart") ? "After restart" : said);
				flash(mod.title() + ": " + said);
				refresh();
			});
		});
	}

	private void drawList(DrawContext context, int x, int top, int width, int height, int mouseX, int mouseY) {
		List<LiveSwitchBridge.Entry> list = shown();
		int total = list.size() * (ROW + 3);
		scroll = Math.max(0, Math.min(scroll, Math.max(0, total - height)));
		if (list.isEmpty()) {
			context.drawCenteredTextWithShadow(this.textRenderer, Text.literal(filter == Filter.PENDING ? "Nothing is waiting for a restart."
					: "No mods here."), x + width / 2, top + 30, VeloUi.muted());
			return;
		}
		context.enableScissor(x, top, x + width, top + height);
		int cursor = top - (int) scroll;
		for (LiveSwitchBridge.Entry mod : list) {
			if (cursor + ROW >= top && cursor <= top + height) {
				drawRow(context, mod, x, cursor, width - 6, mouseX, mouseY, top, top + height);
			}
			cursor += ROW + 3;
		}
		context.disableScissor();
		if (total > height) {
			int thumb = Math.max(14, height * height / total);
			int thumbY = top + (int) ((height - thumb) * (scroll / Math.max(1, total - height)));
			context.fill(x + width - 3, thumbY, x + width - 1, thumbY + thumb, VeloUi.withAlpha(ThemeManager.active().accentStart(), 0xAA));
		}
	}

	private void drawRow(DrawContext context, LiveSwitchBridge.Entry mod, int x, int y, int width, int mouseX, int mouseY, int clipTop, int clipBottom) {
		Theme theme = ThemeManager.active();
		boolean visible = mouseY >= clipTop && mouseY < clipBottom;
		boolean hovered = visible && VeloUi.inside(mouseX, mouseY, x, y, width, ROW);
		boolean chosen = mod.id().equals(selected);
		VeloDraw.fillRounded(context, x, y, width, ROW, 7, chosen ? 0x26FFFFFF : hovered ? 0x18FFFFFF : VeloStyle.glassOr(0xFF1C1A1C, 0x0CFFFFFF));
		int color = colorOf(mod);
		VeloDraw.fillRounded(context, x + 2, y + 6, 3, ROW - 12, 1.5f, color);
		boolean ticked = picked.contains(mod.id());
		if (!mod.locked()) {
			VeloDraw.fillRounded(context, x + 11, y + 12, 12, 12, 3, ticked ? theme.accentStart() : 0x30FFFFFF);
			if (ticked) {
				MenuKit.icon(context, "d_check", x + 12, y + 13, 10, theme.onAccent());
			}
		}
		VeloModsScreen.drawIcon(context, mod.name(), null, x + 29, y + 6, 24);
		if (visible) {
			hits.add(new VeloUi.Hit(x, y, width, ROW, () -> selected = mod.id()));
			if (!mod.locked()) {
				hits.add(0, new VeloUi.Hit(x + 6, y + 6, 22, ROW - 12, () -> {
					if (!picked.remove(mod.id())) {
						picked.add(mod.id());
					}
				}));
			}
		}

		int right = x + width - 8;
		int trackX = right - 26;
		int trackY = y + (ROW - 14) / 2;
		boolean on = mod.on();
		int track = mod.locked() ? 0xFF2C2C32 : on ? color : 0xFF3A3A40;
		VeloDraw.fillRounded(context, trackX, trackY, 26, 14, 7, track);
		VeloDraw.fillRounded(context, on ? trackX + 14 : trackX + 2, trackY + 2, 10, 10, 5, mod.locked() ? LOCKED : 0xFFFFFFFF);
		if (visible) {
			hits.add(0, new VeloUi.Hit(trackX - 3, y, 32, ROW, () -> {
				selected = mod.id();
				request(mod, !mod.on());
			}));
		}
		right = trackX - 8;

		var config = ModConfigs.configFor(mod.id());
		if (config != null && on && !mod.file()) {
			VeloUi.Hit open = VeloUi.pill(context, right - 56, y + (ROW - 18) / 2, 56, 18, "Settings", 1, mouseX, mouseY, () -> {
				Screen screen = config.apply(this);
				if (screen != null) {
					this.client.setScreen(screen);
				} else {
					flash(mod.name() + "'s settings didn't open");
				}
			});
			if (visible) {
				hits.add(0, open);
			}
			right -= 62;
		}

		int textX = x + 60;
		int textW = Math.max(40, right - textX - 4);
		int nameColor = on ? theme.text() : VeloUi.muted();
		MenuKit.text(context, this.textRenderer, MenuKit.fit(this.textRenderer, MenuKit.uiBold(mod.name()), textW), textX, y + 6, nameColor);
		int nameW = Math.min(textW, MenuKit.width(this.textRenderer, MenuKit.uiBold(mod.name())));
		if (nameW + 40 < textW) {
			String after = mod.version() + about(mod.id());
			MenuKit.text(context, this.textRenderer, MenuKit.fit(this.textRenderer, MenuKit.ui(after), textW - nameW - 8), textX + nameW + 6, y + 6,
					VeloUi.muted());
		}
		MenuKit.text(context, this.textRenderer, MenuKit.fit(this.textRenderer, MenuKit.ui(status(mod)), textW), textX, y + 20, color);
	}

	/** " - by X - 2.3M downloads", as far as it is known. */
	private static String about(String id) {
		ModStats.Info info = ModStats.of(id);
		if (info == null) {
			return "";
		}
		return (info.author().isEmpty() ? "" : "  -  by " + info.author()) + (info.downloads() > 0 ? "  -  " + short_(info.downloads()) + " downloads" : "");
	}

	private String status(LiveSwitchBridge.Entry mod) {
		if (mod.file()) {
			return mod.locked() ? "Kept up to date by the launcher" : mod.on() ? "On in this profile" : "Off in this profile";
		}
		if (mod.locked()) {
			return mod.state().equals("LOCKED") ? "Always on" : "Used by Velo - switch it in the launcher";
		}
		return switch (mod.state()) {
			case "ON_AFTER_RESTART" -> "Turns on at the next start";
			case "OFF_AFTER_RESTART" -> "Turns off at the next start";
			default -> mod.on() ? (instant(mod) ? "On - switches instantly" : "On - switching needs a restart")
					: (instant(mod) ? "Off - back on instantly" : "Off - back after a restart");
		};
	}

	private void drawPanel(DrawContext context, int x, int y, int width, int height, int mouseX, int mouseY) {
		Theme theme = ThemeManager.active();
		VeloDraw.fillRounded(context, x, y, width, height, 9, VeloStyle.glassOr(0xFF161416, 0x10FFFFFF));
		LiveSwitchBridge.Entry mod = mods.stream().filter(m -> m.id().equals(selected)).findFirst().orElse(null);
		if (mod == null) {
			legend(context, x + 12, y + 14);
			return;
		}
		int inner = width - 24;
		VeloModsScreen.drawIcon(context, mod.name(), null, x + 12, y + 12, 30);
		MenuKit.text(context, this.textRenderer, MenuKit.fit(this.textRenderer, MenuKit.uiBold(mod.name()), inner - 38), x + 50, y + 16, theme.text());
		MenuKit.text(context, this.textRenderer, MenuKit.fit(this.textRenderer, MenuKit.ui(mod.version()), inner - 38), x + 50, y + 30, VeloUi.muted());
		int limit = y + height - 34;
		int cy = y + 52;
		ModStats.Info info = ModStats.of(mod.id());
		if (info != null && !info.author().isEmpty()) {
			cy = paragraph(context, "by " + info.author(), x + 12, cy, inner, 2, theme.text(), limit);
		}
		if (info != null && info.downloads() > 0) {
			cy = paragraph(context, short_(info.downloads()) + " downloads on Modrinth", x + 12, cy, inner, 1, VeloUi.muted(), limit);
		}
		cy += info == null ? 0 : 3;
		cy = paragraph(context, mod.description().isBlank() ? "No description." : mod.description().replace('\n', ' '), x + 12, cy, inner, 3, VeloUi.muted(), limit);
		cy = heading(context, "SWITCHING", x + 12, cy + 4, limit);
		int color = colorOf(mod);
		String first = mod.file() ? mod.locked() ? "The launcher keeps it up to date." : "Changes apply when that profile starts." : mod.locked() ? (mod.state().equals("LOCKED") ? "Part of the base setup: it stays on." : LiveSwitchBridge.VELOS_REASON)
				: instant(mod) ? "Happens right away, no restart." : "Takes effect after a restart.";
		cy = paragraph(context, first, x + 12, cy, inner, 3, color, limit);
		if (!mod.locked() && !mod.file()) {
			for (String reason : mod.reasons().stream().limit(3).toList()) {
				cy = paragraph(context, friendly(reason), x + 12, cy, inner, 3, VeloUi.muted(), limit);
			}
		}
		if (!mod.dependencies().isEmpty()) {
			cy = heading(context, "NEEDS", x + 12, cy + 4, limit);
			cy = paragraph(context, names(mod.dependencies()), x + 12, cy, inner, 2, theme.text(), limit);
		}
		if (!mod.dependents().isEmpty()) {
			cy = heading(context, "NEEDED BY", x + 12, cy + 4, limit);
			paragraph(context, names(mod.dependents()), x + 12, cy, inner, 2, theme.text(), limit);
		}
		if (!mod.locked()) {
			hits.add(VeloUi.pill(context, x + 12, y + height - 28, inner, 20, mod.on() ? "Turn off" : "Turn on", mod.on() ? 0 : 1, mouseX, mouseY,
					() -> request(mod, !mod.on())));
		}
	}

	private void legend(DrawContext context, int x, int y) {
		Theme theme = ThemeManager.active();
		String[][] rows = {{"Instant", "switches while you play"}, {"Restart", "waits for the next start"}, {"Locked", "stays on"}};
		int[] colors = {INSTANT, RESTART, LOCKED};
		for (int i = 0; i < rows.length; i++) {
			VeloDraw.fillRounded(context, x, y + i * 34, 3, 24, 1.5f, colors[i]);
			MenuKit.text(context, this.textRenderer, MenuKit.uiBold(rows[i][0]), x + 10, y + i * 34 + 2, theme.text());
			MenuKit.text(context, this.textRenderer, MenuKit.ui(rows[i][1]), x + 10, y + i * 34 + 14, VeloUi.muted());
		}
		paragraph(context, "Pick a mod to see what switching it does. Drop a .jar onto this window to add one.", x, y + 112, PANEL - 24, 4,
				VeloUi.muted(), y + 220);
	}

	private int heading(DrawContext context, String title, int x, int y, int limit) {
		if (y + 12 <= limit) {
			MenuKit.text(context, this.textRenderer, MenuKit.small(title), x, y, VeloUi.muted());
		}
		return y + 12;
	}

	private int paragraph(DrawContext context, String text, int x, int y, int width, int lines, int color, int limit) {
		var wrapped = MenuKit.wrap(this.textRenderer, text, MenuKit::ui, width);
		for (int i = 0; i < Math.min(lines, wrapped.size()) && y + 10 <= limit; i++) {
			Text line = i == lines - 1 && wrapped.size() > lines ? Text.literal(wrapped.get(i).getString() + "...").setStyle(wrapped.get(i).getStyle())
					: wrapped.get(i);
			MenuKit.text(context, this.textRenderer, MenuKit.fit(this.textRenderer, line, width), x, y, color);
			y += 11;
		}
		return y;
	}

	private String names(List<String> ids) {
		StringBuilder b = new StringBuilder();
		for (String id : ids) {
			b.append(b.isEmpty() ? "" : ", ").append(nameOf(id));
		}
		return b.toString();
	}

	private String nameOf(String id) {
		for (LiveSwitchBridge.Entry mod : mods) {
			if (mod.id().equals(id)) {
				return mod.name();
			}
		}
		return id;
	}

	/** LiveSwitch's reasons in everyday words; one it has that Velo does not know is shown as it is. */
	private String friendly(String reason) {
		String who = "";
		int colon = reason.indexOf(": ");
		if (colon > 0 && !reason.startsWith("mixin:") && !nameOf(reason.substring(0, colon)).equals(reason.substring(0, colon))) {
			who = nameOf(reason.substring(0, colon)) + ": ";
			reason = reason.substring(colon + 2);
		}
		String said = reason.startsWith("adds game content") ? "Adds blocks or items, which only a restart can remove."
				: reason.contains("@Overwrite") ? "Replaces parts of the game's code."
				: reason.contains("unsupported injector") || reason.startsWith("mixin:") ? "Changes the game's code in a way that can't be undone while playing."
				: reason.contains("connection to the server") ? "Switches instantly from the main menu."
				: reason.equals("agent not loaded") ? "Live switching isn't available in this game."
				: reason.equals("uses mixins") ? "Changes the game's code, so it loads at start."
				: reason.equals("uses an access widener") ? "Opens up parts of the game, so it loads at start."
				: reason.equals("contains nested jars") ? "Brings other mods along, so it loads at start."
				: reason.startsWith("could not be checked") ? "Couldn't be checked, so it switches with a restart."
				: reason;
		return who + said;
	}

	private void drawFooter(DrawContext context, int x, int width) {
		long waiting = mods.stream().filter(LiveSwitchBridge.Entry::pending).count();
		int y = contentBottom() - 9;
		VeloDraw.fillRounded(context, x, y + 1, 6, 6, 3, liveAvailable ? INSTANT : RESTART);
		String line = (liveAvailable ? "Live switching" : "Restart mode: changes apply at the next start")
				+ (waiting > 0 ? "  -  " + waiting + " waiting for a restart" : "");
		MenuKit.text(context, this.textRenderer, MenuKit.ui(line), x + 11, y, VeloUi.muted());
		Text credit = MenuKit.ui("LiveSwitch by urivo");
		MenuKit.text(context, this.textRenderer, credit, x + width - MenuKit.width(this.textRenderer, credit), y, VeloUi.muted());
	}

	private void drawToast(DrawContext context, int x, int width, int bottom, int mouseX, int mouseY) {
		if (System.currentTimeMillis() > toastUntil) {
			return;
		}
		int button = undo != null ? 52 : 0;
		Text text = MenuKit.fit(this.textRenderer, MenuKit.ui(toast), width - button - 30);
		int w = MenuKit.width(this.textRenderer, text) + button + 22;
		int tx = x + (width - w) / 2;
		int ty = bottom - 28;
		VeloDraw.fillRounded(context, tx, ty, w, 22, 11, 0xF0141216);
		MenuKit.text(context, this.textRenderer, text, tx + 11, ty + 7, 0xFFF2F2F6);
		if (undo != null) {
			Runnable back = undo;
			hits.add(0, VeloUi.pill(context, tx + w - button - 3, ty + 3, button, 16, "Undo", 1, mouseX, mouseY, back));
		}
	}

	// ---- Overlays ----

	private int[] card(DrawContext context, int height) {
		hits.clear();
		int x = contentX();
		int y = contentY();
		VeloDraw.fillRounded(context, x - 4, y - 4, contentWidth() + 8, contentBottom() - y + 8, 10, 0xB0000000);
		int w = Math.min(360, contentWidth() - 20);
		int cx = x + (contentWidth() - w) / 2;
		int cy = y + Math.max(0, (contentBottom() - y - height) / 2);
		VeloDraw.fillRounded(context, cx, cy, w, height, 12, VeloStyle.glassOr(VeloStyle.classicGround(), 0xF2141216));
		return new int[] {cx, cy, w};
	}

	private void drawAsking(DrawContext context, int mouseX, int mouseY) {
		Theme theme = ThemeManager.active();
		LiveSwitchBridge.Preview preview = asking.preview();
		int[] card = card(context, 168);
		int x = card[0] + 14;
		int w = card[2] - 28;
		int y = card[1] + 14;
		MenuKit.text(context, this.textRenderer, MenuKit.fit(this.textRenderer, MenuKit.uiBold((asking.on() ? "Turn on " : "Turn off ") + asking.mod().name() + "?"), w),
				x, y, theme.text());
		y += 18;
		int limit = card[1] + 128;
		if (!preview.extra().isEmpty()) {
			y = paragraph(context, (asking.on() ? "Also turns on what it needs: " : "Also turns off what needs it: ") + names(preview.extra()), x, y, w, 4,
					theme.text(), limit) + 4;
		}
		if (preview.mode().equals("RESTART")) {
			y = paragraph(context, "This takes effect after a restart.", x, y, w, 2, RESTART, limit);
			for (String reason : preview.restartReasons().stream().limit(3).toList()) {
				y = paragraph(context, friendly(reason), x, y, w, 2, VeloUi.muted(), limit);
			}
		}
		hits.add(VeloUi.pill(context, x, card[1] + 136, 90, 20, "Cancel", 0, mouseX, mouseY, () -> asking = null));
		hits.add(VeloUi.pill(context, x + w - 110, card[1] + 136, 110, 20, asking.on() ? "Turn on" : "Turn off", 1, mouseX, mouseY, () -> {
			Asking yes = asking;
			asking = null;
			apply(yes.mod(), yes.on());
		}));
	}

	// ---- Profiles: the launcher's own, then saved sets ----

	private record Chip(String label, boolean active, boolean synced, Runnable use, Runnable delete) {
	}

	private List<Chip> chips() {
		List<Chip> chips = new ArrayList<>();
		String mine = ModrinthMods.gameVersion();
		for (LauncherProfiles.Profile profile : launcherProfiles) {
			if (profile.current()) {
				chips.add(new Chip(profile.name(), viewing == null, true, () -> view(null), null));
			} else {
				String label = profile.version().equals(mine) ? profile.name() : profile.name() + " " + profile.version();
				chips.add(new Chip(label, viewing != null && viewing.folder().equals(profile.folder()), true, () -> view(profile), null));
			}
		}
		for (String name : profiles) {
			chips.add(new Chip(name, viewing == null && name.equals(activeProfile), false, () -> {
				view(null);
				flash(LiveSwitchBridge.applyProfile(name));
				refresh();
			}, () -> {
				LiveSwitchBridge.deleteProfile(name);
				refresh();
			}));
		}
		return chips;
	}

	private void drawProfileBar(DrawContext context, int x, int y, int width, int mouseX, int mouseY) {
		Theme theme = ThemeManager.active();
		MenuKit.text(context, this.textRenderer, MenuKit.small("PROFILES"), x, y + 5, VeloUi.muted());
		int cx = x + 54;
		if (naming) {
			VeloStyle.drawInputField(context, cx, y, 180, 18, profileField.isFocused(), VeloUi.inside(mouseX, mouseY, cx, y, 180, 18));
			profileField.setX(cx + 7);
			profileField.setY(y + 5);
			profileField.setWidth(166);
			hits.add(VeloUi.pill(context, cx + 186, y, 52, 18, "Save", 1, mouseX, mouseY, () -> {
				String name = profileField.getText().strip();
				if (!name.isEmpty() && LiveSwitchBridge.saveProfile(name)) {
					naming = false;
					flash("Saved the mods that are on as " + name);
					refresh();
				}
			}));
			hits.add(VeloUi.pill(context, cx + 242, y, 56, 18, "Cancel", 0, mouseX, mouseY, () -> naming = false));
			return;
		}
		List<Chip> chips = chips();
		barFirst = chips.isEmpty() ? 0 : Math.floorMod(barFirst, chips.size());
		int end = x + width - 66;
		int index = barFirst;
		for (; index < chips.size(); index++) {
			Chip chip = chips.get(index);
			Text label = MenuKit.fit(this.textRenderer, MenuKit.ui(chip.label()), 110);
			int w = MenuKit.width(this.textRenderer, label) + (chip.synced() ? 26 : 18) + (chip.delete() != null ? 10 : 0);
			if (cx + w > end - (barFirst > 0 || index < chips.size() - 1 ? 30 : 0)) {
				break;
			}
			boolean hover = VeloUi.inside(mouseX, mouseY, cx, y, w, 18);
			VeloDraw.fillRounded(context, cx, y, w, 18, 9, chip.active() ? theme.accentStart() : hover ? 0x22FFFFFF
					: VeloStyle.glassOr(0xFF1C1A1C, 0x14FFFFFF));
			int color = chip.active() ? theme.onAccent() : theme.text();
			if (chip.synced()) {
				// a small square: this one comes from the launcher
				VeloDraw.fillRounded(context, cx + 9, y + 6, 6, 6, 1.5f, color);
			}
			MenuKit.text(context, this.textRenderer, label, cx + (chip.synced() ? 19 : 9), y + 5, color);
			if (chip.delete() != null) {
				MenuKit.text(context, this.textRenderer, MenuKit.ui("×"), cx + w - 12, y + 5, hover ? color : VeloUi.withAlpha(color, 0x60));
				hits.add(new VeloUi.Hit(cx + w - 16, y, 16, 18, chip.delete()));
			}
			if (chip.use() != null) {
				hits.add(new VeloUi.Hit(cx, y, w, 18, chip.use()));
			}
			cx += w + 4;
		}
		if (index < chips.size() || barFirst > 0) {
			int next = index < chips.size() ? index : 0;
			hits.add(VeloUi.pill(context, cx, y, 24, 18, "»", 0, mouseX, mouseY, () -> barFirst = next));
		}
		hits.add(VeloUi.pill(context, x + width - 60, y, 60, 18, "+ New", 1, mouseX, mouseY, () -> {
			naming = true;
			profileField.setText("");
		}));
	}

	// ---- Launcher profiles ----

	private void planSwitch(LauncherProfiles.Profile profile) {
		List<LiveSwitchBridge.Entry> now = mods;
		flash("Reading " + profile.name() + "...");
		Thread.ofVirtual().start(() -> {
			LauncherProfiles.Plan plan = LauncherProfiles.plan(profile, now);
			MinecraftClient.getInstance().execute(() -> {
				if (plan.nothing()) {
					flash(profile.current() ? "These are this profile's own mods already" : "Same mods as " + profile.name() + " already");
					if (profile.current()) {
						LauncherProfiles.forget();
					}
					return;
				}
				toastUntil = 0;
				switchTo = profile;
				switchPlan = plan;
			});
		});
	}

	private void drawSwitch(DrawContext context, int mouseX, int mouseY) {
		Theme theme = ThemeManager.active();
		int[] card = card(context, 196);
		int x = card[0] + 14;
		int w = card[2] - 28;
		int y = card[1] + 14;
		int limit = card[1] + 156;
		String title = switchTo.current() ? "Back to this profile's own mods?" : "Use the mods of " + switchTo.name() + "?";
		MenuKit.text(context, this.textRenderer, MenuKit.fit(this.textRenderer, MenuKit.uiBold(title), w), x, y, theme.text());
		y += 18;
		if (!switchPlan.on().isEmpty()) {
			y = paragraph(context, "Turns on: " + names(switchPlan.on()), x, y, w, 2, INSTANT, limit) + 2;
		}
		if (!switchPlan.add().isEmpty()) {
			y = paragraph(context, "Adds: " + String.join(", ", switchPlan.addNames()), x, y, w, 2, INSTANT, limit) + 2;
		}
		if (!switchPlan.off().isEmpty()) {
			y = paragraph(context, "Turns off: " + names(switchPlan.off()), x, y, w, 3, RESTART, limit) + 2;
		}
		paragraph(context, "Mods that can't switch while playing follow at the next start. Settings, worlds and packs stay as they are.",
				x, Math.max(y + 2, card[1] + 128), w, 2, VeloUi.muted(), card[1] + 160);
		hits.add(VeloUi.pill(context, x, card[1] + 166, 90, 20, "Cancel", 0, mouseX, mouseY, () -> switchPlan = null));
		hits.add(VeloUi.pill(context, x + w - 110, card[1] + 166, 110, 20, "Switch", 1, mouseX, mouseY, this::doSwitch));
	}

	private void doSwitch() {
		LauncherProfiles.Profile profile = switchTo;
		LauncherProfiles.Plan plan = switchPlan;
		switchPlan = null;
		if (!profile.current()) {
			LauncherProfiles.remember(mods, profile.folder().getFileName().toString());
		}
		int done = 0;
		int later = 0;
		int failed = 0;
		// one at a time: a mod that refuses must not hold back the rest
		for (boolean on : new boolean[] {false, true}) {
			for (String id : on ? plan.on() : plan.off()) {
				LiveSwitchBridge.Result result = LiveSwitchBridge.turn(on, List.of(id));
				if (!result.ok()) {
					failed++;
				} else if (result.mode().equals("LIVE")) {
					done++;
				} else {
					later++;
				}
			}
		}
		String added = plan.add().isEmpty() ? "" : LiveSwitchBridge.addJars(plan.add());
		if (profile.current() && failed == 0) {
			LauncherProfiles.forget();
		}
		refresh();
		flash(done + " switched" + (later > 0 ? ", " + later + " after a restart" : "") + (failed > 0 ? ", " + failed + " stayed" : "")
				+ (added.isEmpty() ? "" : "  -  " + added));
	}

	// ---- Doing it ----

	private void request(LiveSwitchBridge.Entry mod, boolean on) {
		if (mod.locked()) {
			flash(mod.state().equals("LOCKED") ? mod.name() + " stays on" : LiveSwitchBridge.VELOS_REASON);
			return;
		}
		if (mod.file()) {
			String error = setFile(mod.id(), on);
			refresh();
			flash(error != null ? error : mod.name() + (on ? " on" : " off") + " in " + viewing.name());
			return;
		}
		LiveSwitchBridge.Preview preview = LiveSwitchBridge.preview(on, mod.id());
		if (!preview.possible()) {
			flash(preview.problems().isEmpty() ? mod.name() + " can't be switched" : friendly(preview.problems().get(0)));
		} else if (!preview.extra().isEmpty() || preview.mode().equals("RESTART")) {
			asking = new Asking(mod, on, preview);
		} else {
			apply(mod, on);
		}
	}

	private void apply(LiveSwitchBridge.Entry mod, boolean on) {
		LiveSwitchBridge.Result result = LiveSwitchBridge.turn(on, List.of(mod.id()));
		refresh();
		if (!result.ok()) {
			flash(result.errors().isEmpty() ? "That didn't work" : result.errors().get(0));
			return;
		}
		flash(mod.name() + (on ? " on" : " off") + (result.mode().equals("LIVE") ? " - done" : " from the next start"));
		undo = () -> {
			toastUntil = 0;
			apply(mod, !on);
		};
	}

	// ---- Another profile's files ----

	/** Renames the file; when that profile's mods are the ones running here, switches this game too. */
	private String setFile(String id, boolean on) {
		Path jar = viewFiles.get(id);
		String error = jar == null ? "That file is gone" : LauncherProfiles.setOn(jar, on);
		if (error == null && viewing.folder().getFileName().toString().equals(LauncherProfiles.using())
				&& LiveSwitchBridge.mods().stream().anyMatch(m -> m.id().equals(id) && !m.locked() && m.on() != on)) {
			LiveSwitchBridge.turn(on, List.of(id));
		}
		viewStamp = 0;
		return error;
	}

	// ---- Several at once ----

	private void drawPicked(DrawContext context, int x, int mouseX, int mouseY) {
		int y = contentBottom() - 13;
		Text count = MenuKit.uiBold(picked.size() + " selected");
		MenuKit.text(context, this.textRenderer, count, x, y + 4, ThemeManager.active().text());
		int bx = x + MenuKit.width(this.textRenderer, count) + 10;
		hits.add(VeloUi.pill(context, bx, y, 64, 16, "Turn on", 1, mouseX, mouseY, () -> turnPicked(true)));
		hits.add(VeloUi.pill(context, bx + 68, y, 64, 16, "Turn off", 0, mouseX, mouseY, () -> turnPicked(false)));
		hits.add(VeloUi.pill(context, bx + 136, y, 64, 16, "Remove", 0, mouseX, mouseY, () -> confirmRemove = true));
		hits.add(VeloUi.pill(context, bx + 204, y, 76, 16, "Select all", 0, mouseX, mouseY,
				() -> shown().stream().filter(m -> !m.locked()).forEach(m -> picked.add(m.id()))));
		hits.add(VeloUi.pill(context, bx + 284, y, 48, 16, "Clear", 0, mouseX, mouseY, picked::clear));
	}

	private void turnPicked(boolean on) {
		int done = 0;
		int later = 0;
		int stayed = 0;
		// one at a time: a mod that refuses must not hold back the rest
		for (LiveSwitchBridge.Entry mod : List.copyOf(mods)) {
			if (!picked.contains(mod.id()) || mod.locked() || mod.on() == on) {
				continue;
			}
			if (mod.file()) {
				if (setFile(mod.id(), on) == null) {
					done++;
				} else {
					stayed++;
				}
			} else {
				LiveSwitchBridge.Result result = LiveSwitchBridge.turn(on, List.of(mod.id()));
				if (!result.ok()) {
					stayed++;
				} else if (result.mode().equals("LIVE")) {
					done++;
				} else {
					later++;
				}
			}
		}
		picked.clear();
		refresh();
		flash(done + (on ? " turned on" : " turned off") + (later > 0 ? ", " + later + " after a restart" : "")
				+ (stayed > 0 ? ", " + stayed + " stayed" : ""));
	}

	private void drawRemove(DrawContext context, int mouseX, int mouseY) {
		Theme theme = ThemeManager.active();
		int[] card = card(context, 150);
		int x = card[0] + 14;
		int w = card[2] - 28;
		int y = card[1] + 14;
		MenuKit.text(context, this.textRenderer, MenuKit.uiBold("Remove " + picked.size() + (picked.size() == 1 ? " mod?" : " mods?")), x, y, theme.text());
		y = paragraph(context, names(List.copyOf(picked)), x, y + 18, w, 3, theme.text(), card[1] + 90) + 4;
		paragraph(context, "The files move to " + (viewing == null ? "this profile's" : viewing.name() + "'s") + " backups folder, so you can get them back.",
				x, y, w, 2, VeloUi.muted(), card[1] + 112);
		hits.add(VeloUi.pill(context, x, card[1] + 120, 90, 20, "Cancel", 0, mouseX, mouseY, () -> confirmRemove = false));
		hits.add(VeloUi.pill(context, x + w - 110, card[1] + 120, 110, 20, "Remove", 1, mouseX, mouseY, this::removePicked));
	}

	private void removePicked() {
		confirmRemove = false;
		int gone = 0;
		int later = 0;
		for (LiveSwitchBridge.Entry mod : List.copyOf(mods)) {
			if (!picked.contains(mod.id()) || mod.locked()) {
				continue;
			}
			if (mod.file()) {
				Path jar = viewFiles.get(mod.id());
				if (jar != null && LauncherProfiles.remove(jar)) {
					gone++;
				}
				viewStamp = 0;
				continue;
			}
			// the running game's: switched off first, then the file moves (or at the next start, if it is still in use)
			LiveSwitchBridge.Result off = mod.on() ? LiveSwitchBridge.turn(false, List.of(mod.id())) : null;
			if (off != null && !off.ok()) {
				continue;
			}
			Path jar = LauncherProfiles.files(net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir().resolve("mods")).stream()
					.filter(f -> f.mod().id().equals(mod.id())).map(LauncherProfiles.ModFile::jar).findFirst().orElse(null);
			if (jar == null) {
				continue;
			}
			if ((off == null || off.mode().equals("LIVE")) && LauncherProfiles.remove(jar)) {
				gone++;
			} else {
				LauncherProfiles.removeAtNextStart(jar);
				later++;
			}
		}
		picked.clear();
		refresh();
		flash(gone + " removed" + (later > 0 ? ", " + later + " leave at the next start" : ""));
	}

	// ---- What is shown ----

	/** Beside the filters: whose mods these are, and the way to use them here or go back. */
	private void drawViewNote(DrawContext context, int x, int y, int width, int mouseX, int mouseY) {
		String using = LauncherProfiles.using();
		if (viewing != null) {
			boolean same = viewing.version().equals(ModrinthMods.gameVersion());
			boolean inUse = viewing.folder().getFileName().toString().equals(using);
			int button = same && !inUse ? 104 : 0;
			Text note = MenuKit.fit(this.textRenderer, MenuKit.ui(inUse ? "In use in this game too" : "Editing " + viewing.name() + " - this game stays as it is"),
					width - button - 8);
			MenuKit.text(context, this.textRenderer, note, x + width - button - (button > 0 ? 8 : 0) - MenuKit.width(this.textRenderer, note), y + 5, RESTART);
			if (button > 0) {
				LauncherProfiles.Profile profile = viewing;
				hits.add(VeloUi.pill(context, x + width - button, y, button, 18, "Use mods here", 1, mouseX, mouseY, () -> {
					view(null);
					planSwitch(profile);
				}));
			}
		} else if (using != null) {
			launcherProfiles.stream().filter(LauncherProfiles.Profile::current).findFirst().ifPresent(own -> {
				Text note = MenuKit.fit(this.textRenderer, MenuKit.ui("Running with another profile's mods"), width - 90);
				MenuKit.text(context, this.textRenderer, note, x + width - 90 - MenuKit.width(this.textRenderer, note), y + 5, RESTART);
				hits.add(VeloUi.pill(context, x + width - 82, y, 82, 18, "Go back", 1, mouseX, mouseY, () -> planSwitch(own)));
			});
		}
	}

	private void flash(String message) {
		toast = message;
		undo = null;
		toastUntil = System.currentTimeMillis() + 5000;
	}

	private void filesDropped(List<Path> paths) {
		List<Path> jars = paths.stream().filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar")).toList();
		if (jars.isEmpty()) {
			flash("Only .jar files can be added");
			return;
		}
		if (viewing == null) {
			flash(LiveSwitchBridge.addJars(jars));
		} else {
			int added = 0;
			for (Path jar : jars) {
				try {
					java.nio.file.Files.copy(jar, viewing.folder().resolve("mods").resolve(jar.getFileName().toString()));
					added++;
				} catch (Exception e) {
					// already there
				}
			}
			viewStamp = 0;
			flash(added + " added to " + viewing.name());
		}
		refresh();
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

	@Override
	protected void requestClose() {
		if (confirmRemove || switchPlan != null) {
			confirmRemove = false;
			switchPlan = null;
			return;
		}
		if (asking != null || naming) {
			asking = null;
			naming = false;
			return;
		}
		super.requestClose();
	}

	@Override
	public boolean mouseClicked(Click click, boolean doubled) {
		for (VeloUi.Hit hit : List.copyOf(hits)) {
			if (hit.contains(click.x(), click.y())) {
				hit.action().run();
				return true;
			}
		}
		if (asking != null || switchPlan != null || confirmRemove) {
			return true;
		}
		return super.mouseClicked(click, doubled);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		scroll -= verticalAmount * 22;
		return true;
	}
}
