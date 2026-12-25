package net.veloclient.velo.client.gui;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import net.veloclient.velo.client.gui.title.MenuKit;
import net.veloclient.velo.client.gui.widget.VeloDraw;
import net.veloclient.velo.client.gui.widget.VeloScrollRegion;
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
 * while you play, amber waits for a restart, grey stays - with a search on top. A click
 * opens the mod's own page ({@link ModPage}), which also says what switching it would do. Settings screens, profiles and
 * dropping in new jars are here too. The profile menu on top picks whose mods are shown: the running game's (switched
 * through LiveSwitch) or another launcher profile's, edited as files while the game stays as it is. Several mods can be
 * ticked and switched or removed at once.
 * Without LiveSwitch (or if it misbehaves) {@link VeloModsScreen} takes over.
 */
public final class VeloSwitchboardScreen extends VeloWindow implements net.veloclient.velo.client.gui.window.MenuPage {

	private static final int INSTANT = 0xFF46D68C;
	private static final int RESTART = 0xFFFFB347;
	private static final int LOCKED = 0xFF8B8B96;
	private static final int ROW = 36;
	private static final int SWITCHER = 156;
	private int switcherW = SWITCHER;
	private static final long REFRESH_MILLIS = 3000;


	/** A switch that needs a yes first. */
	private record Asking(LiveSwitchBridge.Entry mod, boolean on, LiveSwitchBridge.Preview preview) {
	}


	private List<LiveSwitchBridge.Entry> mods = List.of();
	private long readAt;
	private boolean liveAvailable;
	private TextFieldWidget searchField;
	private TextFieldWidget profileField;
	private String search = "";
	private VeloScrollRegion listRegion;
	private VeloScrollRegion browseRegion;
	private VeloScrollRegion menuRegion;
	/** The list starts at the top again at the next frame (another filter, profile or search). */
	private boolean toTop;
	private Asking asking;
	/** The profile menu is open. */
	private boolean menu;
	private int menuHeight;
	private final java.util.Map<Path, Integer> modCounts = new java.util.HashMap<>();
	/** The name field for a new set is open in the profile menu. */
	private boolean naming;
	/** A mod's own page, over the list. */
	private ModPage page;
	/** A web link waiting for a yes. */
	private String linkAsked;
	private final java.util.Map<String, Path> runningFiles = new java.util.HashMap<>();
	private long runningStamp;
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
		super(Text.literal("Mods & Packs"), 860, 500);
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
	protected void layoutContent() {
		if (searchField != null) {
			search = searchField.getText();
		}
		this.clearChildren();
		searchField = new TextFieldWidget(this.textRenderer, contentX() + 20, contentY() + 5, 180, 14, Text.literal("Search"));
		searchField.setDrawsBackground(false);
		searchField.setPlaceholder(VeloUi.placeholder(browsing ? "Search Modrinth" : "Search mods"));
		searchField.setText(search);
		searchField.setChangedListener(value -> toTop = true);
		addDrawableChild(searchField);
		profileField = new TextFieldWidget(this.textRenderer, 0, 0, 150, 14, Text.literal("Profile name"));
		profileField.setDrawsBackground(false);
		profileField.setMaxLength(32);
		profileField.setPlaceholder(VeloUi.placeholder("Name this set of mods"));
		profileField.visible = false;
		addDrawableChild(profileField);
		long from = System.nanoTime();
		launcherProfiles = LauncherProfiles.list();
		refresh();
		if (!timed) {
			timed = true;
			net.veloclient.velo.VeloClient.LOGGER.info("[Velo] Mods & Packs opened in {} ms", (System.nanoTime() - from) / 1_000_000);
		}
	}

	private boolean timed;

	@Override
	protected boolean contentReady() {
		return viewing != null || LiveSwitchBridge.scanned() || !LiveSwitchBridge.usable();
	}

	private void refresh() {
		if (viewing == null) {
			mods = LiveSwitchBridge.cached();
			if (!LiveSwitchBridge.current() || LiveSwitchBridge.age() > 1000) {
				LiveSwitchBridge.refreshAsync(() -> {
					if (viewing == null) {
						mods = LiveSwitchBridge.cached();
					}
				});
			}
			// the files behind them, for icons of mods the game hasn't loaded
			FolderRead read = readFolder(gameMods());
			if (read != null && read.stamp() != runningStamp) {
				runningStamp = read.stamp();
				runningFiles.clear();
				read.files().forEach(f -> runningFiles.put(f.mod().id(), f.jar()));
			}
		} else {
			FolderRead read = readFolder(viewing.folder().resolve("mods"));
			if (read != null && read.stamp() != viewStamp) {
				viewStamp = read.stamp();
				viewFiles.clear();
				List<LiveSwitchBridge.Entry> entries = new ArrayList<>();
				for (LauncherProfiles.ModFile file : read.files()) {
					viewFiles.put(file.mod().id(), file.jar());
					entries.add(file.mod());
				}
				mods = entries;
			}
		}
		picked.removeIf(id -> mods.stream().noneMatch(m -> m.id().equals(id)));
		ModStats.ask(viewing == null ? gameMods() : viewing.folder().resolve("mods"));
		liveAvailable = LiveSwitchBridge.live();
		readAt = System.currentTimeMillis();
		profiles = LiveSwitchBridge.profiles();
		activeProfile = LiveSwitchBridge.activeProfile();
	}

	/** What a mods folder held when it was last read; reading opens every jar, so never on the render thread. */
	private record FolderRead(long stamp, List<LauncherProfiles.ModFile> files) {
	}

	private static final java.util.Map<Path, FolderRead> READ = new java.util.concurrent.ConcurrentHashMap<>();
	private static final java.util.Set<Path> READING = java.util.concurrent.ConcurrentHashMap.newKeySet();

	/** The last read of {@code folder} (null before the first one is in); starts another when its files changed. */
	private FolderRead readFolder(Path folder) {
		long stamp = LauncherProfiles.stamp(folder);
		FolderRead kept = READ.get(folder);
		if ((kept == null || kept.stamp() != stamp) && READING.add(folder)) {
			Thread.ofVirtual().start(() -> {
				try {
					long from = System.nanoTime();
					List<LauncherProfiles.ModFile> files = LauncherProfiles.files(folder);
					READ.put(folder, new FolderRead(stamp, files));
					net.veloclient.velo.VeloClient.LOGGER.info("[Velo] Read {} mod files in {} ms (in the background)", files.size(),
							(System.nanoTime() - from) / 1_000_000);
				} finally {
					READING.remove(folder);
				}
				MinecraftClient.getInstance().execute(() -> {
					if (net.veloclient.velo.client.util.ClientCompat.currentScreen() == this) {
						refresh();
					}
				});
			});
		}
		return kept;
	}

	private static Path gameMods() {
		return net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir().resolve("mods");
	}

	private Path jarOf(String id) {
		return viewing == null ? runningFiles.get(id) : viewFiles.get(id);
	}

	private void view(LauncherProfiles.Profile profile) {
		viewing = profile;
		viewStamp = 0;
		viewFiles.clear();
		mods = List.of();
		picked.clear();
		page = null;
		toTop = true;
		refresh();
	}

	private boolean instant(LiveSwitchBridge.Entry mod) {
		return !mod.file() && !mod.locked() && !mod.pending() && mod.live() && liveAvailable;
	}

	private int colorOf(LiveSwitchBridge.Entry mod) {
		return mod.file() ? mod.on() && !mod.locked() ? INSTANT : LOCKED : mod.locked() ? LOCKED : instant(mod) ? INSTANT : RESTART;
	}

	private boolean matches(LiveSwitchBridge.Entry mod, String needle) {
		if (!needle.isEmpty() && !mod.name().toLowerCase(Locale.ROOT).contains(needle) && !mod.id().contains(needle)
				&& !mod.description().toLowerCase(Locale.ROOT).contains(needle)) {
			return false;
		}
		return !mod.library() || !needle.isEmpty();
	}

	private List<LiveSwitchBridge.Entry> shown() {
		String needle = searchField == null ? "" : searchField.getText().strip().toLowerCase(Locale.ROOT);
		List<LiveSwitchBridge.Entry> out = new ArrayList<>();
		for (LiveSwitchBridge.Entry mod : mods) {
			if (matches(mod, needle)) {
				out.add(mod);
			}
		}
		out.sort((a, b) -> a.name().compareToIgnoreCase(b.name()));
		return out;
	}

	// ---- Drawing ----

	private boolean overlay() {
		return asking != null || switchPlan != null || confirmRemove || linkAsked != null;
	}

	@Override
	protected void renderContentLayer(DrawContext context, int mouseX, int mouseY, float delta) {
		if (System.currentTimeMillis() - readAt > REFRESH_MILLIS && !overlay()) {
			refresh();
		}
		// (the screenshot run has no LiveSwitch jar; it draws this page to check its layout and timings)
		if (!LiveSwitchBridge.usable() && System.getProperty("velo.contentShots") == null) {
			this.client.setScreen(new VeloModsScreen(null));
			return;
		}
		hits.clear();
		boolean covered = overlay() || menu;
		// under an overlay nothing behind it reacts to the mouse
		int mx = covered ? -1000 : mouseX;
		int my = covered ? -1000 : mouseY;
		searchField.visible = !covered && page == null;
		profileField.visible = naming && menu && !overlay();
		int x = contentX();
		int y = contentY();
		int width = contentWidth();

		if (page != null) {
			drawPage(context, x, y, width, mx, my);
			drawToast(context, x, width, contentBottom(), mx, my);
			drawOverlays(context, mouseX, mouseY);
			return;
		}
		Theme theme = ThemeManager.active();
		// as wide as the profile's name needs, while the search field keeps room for its hint
		switcherW = Math.max(SWITCHER, Math.min(MenuKit.width(this.textRenderer, MenuKit.uiBold(shownName())) + 56, width - 6 - 190 - 100));
		int searchX = x + switcherW + 6;
		int searchW = browsing ? width - switcherW - 6 - 90 : width - switcherW - 6 - 190;
		searchField.setX(searchX + 20);
		searchField.setY(y + 11);
		VeloStyle.drawInputField(context, searchX, y, searchW, 30, searchField.isFocused(), VeloUi.inside(mx, my, searchX, y, searchW, 30));
		searchField.setWidth(Math.max(20, searchW - 26));
		VeloDraw.searchGlyph(context, searchX + 11f, y + 15f, 10f, VeloUi.muted());
		drawSwitcher(context, x, y, mx, my);
		if (browsing) {
			hits.add(VeloUi.pill(context, searchX + searchW + 6, y + 5, 84, 20, "Back", 0, mx, my, () -> browse(false)));
			drawBrowse(context, x, y + 38, width, contentBottom() - 16, mx, my);
			drawFooter(context, x, width);
			drawToast(context, x, width, contentBottom() - 16, mx, my);
		} else {
			hits.add(VeloUi.pill(context, searchX + searchW + 6, y + 5, 84, 20, "Get mods", 1, mx, my, () -> browse(true)));
			hits.add(VeloUi.pill(context, searchX + searchW + 96, y + 5, 94, 20, "Mods folder", 0, mx, my, () -> FileManagerOpener.open(
					(viewing == null ? gameMods() : viewing.folder().resolve("mods")).toFile(), this::flash)));

			// A second row only when there is something to say about the profile on screen.
			boolean note = viewing != null || LauncherProfiles.using() != null && launcherProfiles.stream().anyMatch(LauncherProfiles.Profile::current);
			if (note) {
				drawViewNote(context, x + 8, y + 38, width - 8, mx, my);
			}
			int top = y + (note ? 64 : 38);
			int bottom = contentBottom() - 16;
			drawList(context, x, top, width, bottom - top, mx, my);
			if (picked.isEmpty()) {
				drawFooter(context, x, width);
			} else {
				drawPicked(context, x, mx, my);
			}
			drawToast(context, x, width, bottom, mx, my);
		}
		if (menu && !overlay()) {
			drawMenu(context, x, y + 33, mouseX, mouseY);
		}
		drawOverlays(context, mouseX, mouseY);
	}

	private void drawOverlays(DrawContext context, int mouseX, int mouseY) {
		if (linkAsked != null) {
			drawLink(context, mouseX, mouseY);
		} else if (confirmRemove) {
			drawRemove(context, mouseX, mouseY);
		} else if (switchPlan != null) {
			drawSwitch(context, mouseX, mouseY);
		} else if (asking != null) {
			drawAsking(context, mouseX, mouseY);
		}
	}

	// ---- A mod's page ----

	private void drawPage(DrawContext context, int x, int y, int width, int mouseX, int mouseY) {
		Theme theme = ThemeManager.active();
		List<ModPage.Action> actions = new ArrayList<>();
		List<ModPage.Note> notes = new ArrayList<>();
		if (page.found != null) {
			ModrinthMods.Found mod = page.found;
			String state = adding.get(mod.projectId());
			if (state == null && target().installed().test(mod.slug())) {
				state = "Installed";
			}
			boolean problem = state != null && !state.equals("Adding...") && !state.equals("Added") && !state.equals("After restart")
					&& !state.equals("Installed");
			if (state == null || problem) {
				actions.add(new ModPage.Action(problem ? "Try again" : "Add", 1, 0, () -> add(mod)));
			} else {
				actions.add(new ModPage.Action(state, 0, state.equals("After restart") ? RESTART : state.equals("Adding...") ? VeloUi.muted() : INSTANT, null));
			}
			if (problem) {
				notes.add(new ModPage.Note("PROBLEM", state, RESTART));
			}
			notes.add(new ModPage.Note("GOES INTO", viewing == null ? "This game" : viewing.name() + " (" + viewing.version() + ")", theme.text()));
		} else {
			LiveSwitchBridge.Entry mod = mods.stream().filter(m -> m.id().equals(page.modId)).findFirst().orElse(null);
			if (mod == null) {
				page = null;
				return;
			}
			if (mod.locked()) {
				actions.add(new ModPage.Action(mod.file() ? "Kept by the launcher" : "Stays on", 0, LOCKED, null));
			} else {
				actions.add(new ModPage.Action(mod.on() ? "Turn off" : "Turn on", mod.on() ? 0 : 1, 0, () -> request(mod, !mod.on())));
				var config = ModConfigs.configFor(mod.id());
				if (config != null && mod.on() && !mod.file()) {
					actions.add(new ModPage.Action("Settings", 1, 0, () -> openSettings(mod)));
				}
				actions.add(new ModPage.Action("Remove", 0, 0, () -> {
					picked.clear();
					picked.add(mod.id());
					confirmRemove = true;
				}));
			}
			StringBuilder switching = new StringBuilder(mod.file() ? mod.locked() ? "The launcher keeps it up to date."
					: "Changes apply when that profile starts."
					: mod.locked() ? (mod.state().equals("LOCKED") ? "Part of the base setup: it stays on." : LiveSwitchBridge.VELOS_REASON)
					: instant(mod) ? "Happens right away, no restart." : "Takes effect after a restart.");
			notes.add(new ModPage.Note("SWITCHING", switching.toString(), colorOf(mod)));
			if (!mod.locked() && !mod.file()) {
				for (String reason : mod.reasons().stream().limit(3).toList()) {
					notes.add(new ModPage.Note("WHY", friendly(reason), VeloUi.muted()));
				}
			}
			notes.add(new ModPage.Note("INSTALLED", mod.version() + "  ·  " + status(mod), theme.text()));
			if (!mod.dependencies().isEmpty()) {
				notes.add(new ModPage.Note("NEEDS", names(mod.dependencies()), theme.text()));
			}
			if (!mod.dependents().isEmpty()) {
				notes.add(new ModPage.Note("NEEDED BY", names(mod.dependents()), theme.text()));
			}
		}
		page.render(context, this.textRenderer, x, y, width, contentBottom() - y, mouseX, mouseY, hits, () -> page = null, actions, notes, this::openLink);
	}

	private void openSettings(LiveSwitchBridge.Entry mod) {
		var config = ModConfigs.configFor(mod.id());
		Screen screen = config == null ? null : config.apply(this);
		if (screen != null) {
			this.client.setScreen(screen);
		} else {
			flash(mod.name() + "'s settings didn't open");
		}
	}

	private void openLink(String url) {
		if (url != null && (url.startsWith("https://") || url.startsWith("http://"))) {
			linkAsked = url;
		}
	}

	private void drawLink(DrawContext context, int mouseX, int mouseY) {
		int[] card = card(context, 124);
		int x = card[0] + 14;
		int w = card[2] - 28;
		MenuKit.text(context, this.textRenderer, MenuKit.uiBold("Open this link in your browser?"), x, card[1] + 14, ThemeManager.active().text());
		String url = linkAsked;
		// no spaces to wrap at: cut into lines by width
		int y = card[1] + 32;
		for (int from = 0, lines = 0; from < url.length() && lines < 4; lines++) {
			int to = url.length();
			while (to > from + 1 && MenuKit.width(this.textRenderer, MenuKit.ui(url.substring(from, to))) > w) {
				to--;
			}
			MenuKit.text(context, this.textRenderer, MenuKit.ui(url.substring(from, to)), x, y, VeloUi.muted());
			y += 11;
			from = to;
		}
		hits.add(VeloUi.pill(context, x, card[1] + 94, 90, 20, "Cancel", 0, mouseX, mouseY, () -> linkAsked = null));
		hits.add(VeloUi.pill(context, x + w - 110, card[1] + 94, 110, 20, "Open", 1, mouseX, mouseY, () -> {
			linkAsked = null;
			VeloUi.openUrl(url);
		}));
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
		page = null;
		found.clear();
		adding.clear();
		toTop = true;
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
			toTop = true;
			ask(0);
		}
		int row = 44;
		int total = found.size() * (row + 3);
		int height = bottom - top;
		browseRegion = VeloScrollRegion.manual(browseRegion, x, top, width, height);
		if (toTop) {
			browseRegion.setScrollOffset(0);
			toTop = false;
		}
		if (found.isEmpty()) {
			context.drawCenteredTextWithShadow(this.textRenderer, Text.literal(!browseError.isEmpty() ? browseError : loading || asked == null ? "Searching..."
					: "Nothing found for " + target().gameVersion() + "."), x + width / 2, top + 30, VeloUi.muted());
			return;
		}
		int offset = browseRegion.manualOffset(total);
		if (more && !loading && offset > total - height - 120) {
			ask(found.size());
		}
		browseRegion.renderScissorStart(context);
		int cursor = top - offset;
		for (ModrinthMods.Found mod : found) {
			if (cursor + row >= top && cursor <= bottom) {
				drawFound(context, mod, x, cursor, browseRegion.viewportWidth(), row, mouseX, mouseY, top, bottom);
			}
			cursor += row + 3;
		}
		browseRegion.renderScissorEnd(context);
		browseRegion.manualScrollbar(context, total);
	}

	private void drawFound(DrawContext context, ModrinthMods.Found mod, int x, int y, int width, int row, int mouseX, int mouseY, int clipTop, int clipBottom) {
		Theme theme = ThemeManager.active();
		boolean visible = mouseY >= clipTop && mouseY < clipBottom;
		VeloDraw.fillRounded(context, x, y, width, row, 7, visible && VeloUi.inside(mouseX, mouseY, x, y, width, row) ? 0x18FFFFFF
				: VeloStyle.glassOr(0xFF1C1A1C, 0x0CFFFFFF));
		drawTile(context, mod.title(), ModImages.url(mod.iconUrl(), 30 * guiScale()), x + 8, y + 7, 30);
		if (visible) {
			hits.add(new VeloUi.Hit(x, y, width, row, () -> page = ModPage.found(mod, target().gameVersion())));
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
		if (state == null || problem) {
			VeloUi.Hit add = VeloUi.pill(context, bx, by, button, 20, problem ? "Try again" : "Add", 1, mouseX, mouseY, () -> add(mod));
			if (visible) {
				hits.add(0, add);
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

	private static int guiScale() {
		return Math.max(1, net.veloclient.velo.client.util.ClientCompat.guiScale());
	}

	/** The picture, or the name's first letter while there is none. */
	private void drawTile(DrawContext context, String name, ModImages.Picture picture, int x, int y, int size) {
		VeloDraw.fillRounded(context, x, y, size, size, Math.max(3, size / 5), picture == null ? 0x22FFFFFF : 0x0EFFFFFF);
		if (picture != null) {
			ModImages.draw(context, picture, x, y, size, size);
			return;
		}
		Text letter = MenuKit.uiBold(name.isEmpty() ? "?" : name.substring(0, 1).toUpperCase(Locale.ROOT));
		MenuKit.text(context, this.textRenderer, letter, x + (size - MenuKit.width(this.textRenderer, letter) + 1) / 2, y + (size - 7) / 2, 0xFFE8E8EE);
	}

	private void drawList(DrawContext context, int x, int top, int width, int height, int mouseX, int mouseY) {
		List<LiveSwitchBridge.Entry> list = shown();
		int total = list.size() * (ROW + 3);
		listRegion = VeloScrollRegion.manual(listRegion, x, top, width, height);
		if (toTop) {
			listRegion.setScrollOffset(0);
			toTop = false;
		}
		if (list.isEmpty()) {
			context.drawCenteredTextWithShadow(this.textRenderer, Text.literal(viewing != null && !READ.containsKey(viewing.folder().resolve("mods")) ? "Reading..." : "No mods here."), x + width / 2, top + 30, VeloUi.muted());
			return;
		}
		int offset = listRegion.manualOffset(total);
		listRegion.renderScissorStart(context);
		int cursor = top - offset;
		for (LiveSwitchBridge.Entry mod : list) {
			if (cursor + ROW >= top && cursor <= top + height) {
				drawRow(context, mod, x, cursor, listRegion.viewportWidth(), mouseX, mouseY, top, top + height);
			}
			cursor += ROW + 3;
		}
		listRegion.renderScissorEnd(context);
		listRegion.manualScrollbar(context, total);
	}

	private void drawRow(DrawContext context, LiveSwitchBridge.Entry mod, int x, int y, int width, int mouseX, int mouseY, int clipTop, int clipBottom) {
		Theme theme = ThemeManager.active();
		boolean visible = mouseY >= clipTop && mouseY < clipBottom;
		boolean hovered = visible && VeloUi.inside(mouseX, mouseY, x, y, width, ROW);
		VeloDraw.fillRounded(context, x, y, width, ROW, 7, picked.contains(mod.id()) ? 0x26FFFFFF : hovered ? 0x18FFFFFF
				: VeloStyle.glassOr(0xFF1C1A1C, 0x0CFFFFFF));
		int color = colorOf(mod);
		VeloDraw.fillRounded(context, x + 2, y + 6, 3, ROW - 12, 1.5f, color);
		boolean ticked = picked.contains(mod.id());
		if (!mod.locked()) {
			VeloDraw.fillRounded(context, x + 11, y + 12, 12, 12, 3, ticked ? theme.accentStart() : 0x30FFFFFF);
			if (ticked) {
				MenuKit.icon(context, "d_check", x + 12, y + 13, 10, theme.onAccent());
			}
		}
		drawTile(context, mod.name(), ModImages.icon(mod.id(), jarOf(mod.id()), 24 * guiScale()), x + 29, y + 6, 24);
		if (visible) {
			hits.add(new VeloUi.Hit(x, y, width, ROW, () -> page = ModPage.installed(mod.id(), mod.name(), mod.description(), jarOf(mod.id()),
					viewing == null ? ModrinthMods.gameVersion() : viewing.version())));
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
			hits.add(0, new VeloUi.Hit(trackX - 3, y, 32, ROW, () -> request(mod, !mod.on())));
		}
		right = trackX - 8;

		var config = ModConfigs.configFor(mod.id());
		if (config != null && on && !mod.file()) {
			VeloUi.Hit open = VeloUi.pill(context, right - 56, y + (ROW - 18) / 2, 56, 18, "Settings", 1, mouseX, mouseY, () -> openSettings(mod));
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

	/** What the coloured edges mean. */
	private void drawFooter(DrawContext context, int x, int width) {
		long waiting = mods.stream().filter(LiveSwitchBridge.Entry::pending).count();
		int y = contentBottom() - 9;
		String[][] legend = viewing != null ? new String[][] {{"On"}, {"Off or locked"}}
				: liveAvailable ? new String[][] {{"Switches instantly"}, {"Needs a restart"}, {"Locked"}}
				: new String[][] {{"Restart mode: changes apply at the next start"}};
		int[] colors = viewing != null ? new int[] {INSTANT, LOCKED} : liveAvailable ? new int[] {INSTANT, RESTART, LOCKED} : new int[] {RESTART};
		if (browsing) {
			// nothing to switch on this page
			legend = new String[0][];
			MenuKit.text(context, this.textRenderer, MenuKit.ui("From Modrinth - click a mod to read about it"), x, y, VeloUi.muted());
		}
		int cx = x;
		for (int i = 0; i < legend.length; i++) {
			VeloDraw.fillRounded(context, cx, y + 1, 6, 6, 3, colors[i]);
			Text label = MenuKit.ui(legend[i][0]);
			MenuKit.text(context, this.textRenderer, label, cx + 10, y, VeloUi.muted());
			cx += MenuKit.width(this.textRenderer, label) + 22;
		}
		if (waiting > 0 && !browsing) {
			MenuKit.text(context, this.textRenderer, MenuKit.ui(waiting + " waiting for a restart"), cx, y, RESTART);
		}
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

	private String shownName() {
		LauncherProfiles.Profile shown = viewing != null ? viewing
				: launcherProfiles.stream().filter(LauncherProfiles.Profile::current).findFirst().orElse(null);
		return shown != null ? shown.name() : activeProfile != null ? activeProfile : "This game";
	}

	/** The button that says whose mods these are and opens the menu. */
	private void drawSwitcher(DrawContext context, int x, int y, int mouseX, int mouseY) {
		Theme theme = ThemeManager.active();
		LauncherProfiles.Profile shownProfile = viewing != null ? viewing
				: launcherProfiles.stream().filter(LauncherProfiles.Profile::current).findFirst().orElse(null);
		String name = shownName();
		String version = shownProfile != null ? shownProfile.version() : ModrinthMods.gameVersion();
		boolean hover = VeloUi.inside(mouseX, mouseY, x, y, switcherW, 30);
		VeloDraw.fillRounded(context, x, y, switcherW, 30, 8, hover || menu ? 0x22FFFFFF : VeloStyle.glassOr(0xFF1C1A1C, 0x14FFFFFF));
		letterTile(context, name, x + 7, y + 6, 18, theme.accentStart(), theme.onAccent());
		MenuKit.text(context, this.textRenderer, MenuKit.fit(this.textRenderer, MenuKit.uiBold(name), switcherW - 56), x + 33, y + 6, theme.text());
		MenuKit.text(context, this.textRenderer, MenuKit.small(version), x + 33, y + 18, VeloUi.muted());
		MenuKit.icon(context, "d_chev_d", x + switcherW - 18, y + 11, 8, VeloUi.muted());
		hits.add(new VeloUi.Hit(x, y, switcherW, 30, this::openMenu));
	}

	private void letterTile(DrawContext context, String name, int x, int y, int size, int ground, int ink) {
		VeloDraw.fillRounded(context, x, y, size, size, 5, ground);
		Text letter = MenuKit.uiBold(name.isEmpty() ? "?" : name.substring(0, 1).toUpperCase(Locale.ROOT));
		MenuKit.text(context, this.textRenderer, letter, x + (size - MenuKit.width(this.textRenderer, letter) + 1) / 2, y + (size - 7) / 2, ink);
	}

	private void openMenu() {
		menu = true;
		naming = false;
		menuRegion = null;
		launcherProfiles = LauncherProfiles.list();
		modCounts.clear();
		for (LauncherProfiles.Profile profile : launcherProfiles) {
			try (var files = java.nio.file.Files.list(profile.folder().resolve("mods"))) {
				modCounts.put(profile.folder(), (int) files.filter(f -> f.getFileName().toString().matches("(?i).*\\.jar(\\.disabled)?")).count());
			} catch (Exception ignored) {
				// no mods folder yet
			}
		}
	}

	private void closeMenu() {
		menu = false;
		naming = false;
	}

	/** Another profile, picked from the menu: Get mods then adds to that one. */
	private void pick(LauncherProfiles.Profile profile) {
		closeMenu();
		view(profile);
		if (browsing) {
			browse(true);
		}
	}

	private void drawMenu(DrawContext context, int x, int y, int mouseX, int mouseY) {
		Theme theme = ThemeManager.active();
		hits.clear();
		int longest = launcherProfiles.stream().mapToInt(p -> MenuKit.width(this.textRenderer, MenuKit.uiBold(p.name()))).max().orElse(0);
		int width = Math.max(230, Math.min(longest + 80, contentWidth()));
		int content = 16 + launcherProfiles.size() * 32 + (profiles.isEmpty() ? 0 : 20 + profiles.size() * 24);
		int footer = 30;
		int height = Math.min(content + footer + 10, contentBottom() - y);
		VeloDraw.fillRounded(context, x, y, width, height, 10, VeloStyle.glassOr(VeloStyle.classicGround(), 0xFF19171C));
		VeloDraw.strokeRounded(context, x, y, width, height, 10, 0x2AFFFFFF);
		int listTop = y + 6;
		int listHeight = Math.max(20, height - footer - 10);
		menuRegion = VeloScrollRegion.manual(menuRegion, x + 6, listTop, width - 12, listHeight);
		int offset = menuRegion.manualOffset(content);
		int rowW = menuRegion.viewportWidth();
		int left = x + 6;
		boolean mouseIn = mouseY >= listTop && mouseY < listTop + listHeight;
		menuRegion.renderScissorStart(context);
		int cy = listTop - offset;
		MenuKit.text(context, this.textRenderer, MenuKit.small(launcherProfiles.isEmpty() ? "NO LAUNCHER PROFILES" : "LAUNCHER PROFILES"), left + 6, cy + 3,
				VeloUi.muted());
		cy += 16;
		for (LauncherProfiles.Profile profile : launcherProfiles) {
			boolean active = profile.current() ? viewing == null : viewing != null && viewing.folder().equals(profile.folder());
			boolean hover = mouseIn && VeloUi.inside(mouseX, mouseY, left, cy, rowW, 30);
			if (active || hover) {
				VeloDraw.fillRounded(context, left, cy, rowW, 30, 7, active ? 0x24FFFFFF : 0x16FFFFFF);
			}
			letterTile(context, profile.name(), left + 7, cy + 5, 20, active ? theme.accentStart() : 0x24FFFFFF, active ? theme.onAccent() : theme.text());
			MenuKit.text(context, this.textRenderer, MenuKit.fit(this.textRenderer, MenuKit.uiBold(profile.name()), rowW - 58), left + 34, cy + 6, theme.text());
			Integer count = modCounts.get(profile.folder());
			String facts = profile.version() + (count == null ? "" : "  ·  " + count + " mods") + (profile.current() ? "  ·  running" : "");
			MenuKit.text(context, this.textRenderer, MenuKit.ui(facts), left + 34, cy + 18, profile.current() ? INSTANT : VeloUi.muted());
			if (active) {
				MenuKit.icon(context, "d_check", left + rowW - 18, cy + 10, 10, theme.text());
			}
			if (mouseIn) {
				hits.add(new VeloUi.Hit(left, cy, rowW, 30, () -> pick(profile.current() ? null : profile)));
			}
			cy += 32;
		}
		if (!profiles.isEmpty()) {
			MenuKit.text(context, this.textRenderer, MenuKit.small("SAVED SETS - APPLY TO THIS GAME"), left + 6, cy + 8, VeloUi.muted());
			cy += 20;
			for (String set : profiles) {
				boolean active = viewing == null && set.equals(activeProfile);
				boolean hover = mouseIn && VeloUi.inside(mouseX, mouseY, left, cy, rowW, 23);
				if (active || hover) {
					VeloDraw.fillRounded(context, left, cy, rowW, 23, 7, active ? 0x24FFFFFF : 0x16FFFFFF);
				}
				MenuKit.text(context, this.textRenderer, MenuKit.fit(this.textRenderer, MenuKit.ui(set), rowW - 44), left + 8, cy + 8, theme.text());
				if (active) {
					MenuKit.icon(context, "d_check", left + rowW - 30, cy + 7, 10, theme.text());
				}
				MenuKit.text(context, this.textRenderer, MenuKit.ui("×"), left + rowW - 12, cy + 8, hover ? theme.text() : VeloUi.muted());
				if (mouseIn) {
					hits.add(new VeloUi.Hit(left + rowW - 18, cy, 18, 23, () -> {
						LiveSwitchBridge.deleteProfile(set);
						refresh();
					}));
					hits.add(new VeloUi.Hit(left, cy, rowW, 23, () -> {
						pick(null);
						flash(LiveSwitchBridge.applyProfile(set));
						refresh();
					}));
				}
				cy += 24;
			}
		}
		menuRegion.renderScissorEnd(context);
		menuRegion.manualScrollbar(context, content);

		int fy = y + height - footer + 2;
		context.fill(x + 8, fy - 3, x + width - 8, fy - 2, 0x1EFFFFFF);
		if (naming) {
			VeloStyle.drawInputField(context, x + 8, fy + 2, width - 76, 20, profileField.isFocused(), VeloUi.inside(mouseX, mouseY, x + 8, fy + 2, width - 76, 20));
			profileField.setX(x + 15);
			profileField.setY(fy + 8);
			profileField.setWidth(width - 90);
			hits.add(VeloUi.pill(context, x + width - 62, fy + 2, 54, 20, "Save", 1, mouseX, mouseY, () -> {
				String name = profileField.getText().strip();
				if (!name.isEmpty() && LiveSwitchBridge.saveProfile(name)) {
					naming = false;
					flash("Saved the mods that are on as " + name);
					refresh();
				}
			}));
		} else {
			hits.add(VeloUi.pill(context, x + 8, fy + 2, width - 16, 20, "+ Save this game's mods as a set", 0, mouseX, mouseY, () -> {
				naming = true;
				profileField.setText("");
			}));
		}
		// a click inside does nothing more, a click anywhere else closes
		hits.add(new VeloUi.Hit(x, y, width, height, () -> {
		}));
		hits.add(new VeloUi.Hit(0, 0, this.width, this.height, this::closeMenu));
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

	/** Under the search: whose mods these are, and the way to use them here or go back. */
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
		if (linkAsked != null || confirmRemove || switchPlan != null || asking != null) {
			linkAsked = null;
			confirmRemove = false;
			switchPlan = null;
			asking = null;
			return;
		}
		if (menu) {
			closeMenu();
			return;
		}
		if (page != null) {
			if (!page.back()) {
				page = null;
			}
			return;
		}
		if (browsing) {
			browse(false);
			return;
		}
		super.requestClose();
	}

	@Override
	public void removed() {
		ModImages.forgetPictures();
		super.removed();
	}

	@Override
	public boolean mouseClicked(Click click, boolean doubled) {
		// the scrollbar first: rows reach right up to it
		if (!overlay() && click.button() == net.veloclient.velo.client.util.Keys.MOUSE_LEFT && VeloScrollRegion.pressScrollbar(this, click.x(), click.y())) {
			return true;
		}
		for (VeloUi.Hit hit : List.copyOf(hits)) {
			if (hit.contains(click.x(), click.y())) {
				hit.action().run();
				return true;
			}
		}
		if (overlay()) {
			return true;
		}
		return super.mouseClicked(click, doubled);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		if (overlay()) {
			return true;
		}
		if (menu) {
			if (menuRegion != null) {
				menuRegion.wheel(verticalAmount);
			}
		} else if (page != null) {
			page.scroll(mouseX, mouseY, verticalAmount);
		} else {
			VeloScrollRegion region = browsing ? browseRegion : listRegion;
			if (region != null) {
				region.wheel(verticalAmount * 1.6);
			}
		}
		return true;
	}

	@Override
	protected String[] headerTabs() {
		return net.veloclient.velo.client.gui.window.PageTabs.CONTENT.labels();
	}

	@Override
	protected int headerTab() {
		return 0;
	}

	@Override
	protected void selectHeaderTab(int index) {
		if (index != 0) {
			net.veloclient.velo.client.gui.window.PageTabs.CONTENT.open(this, index);
		}
	}

}
