package net.veloclient.velo.client.gui;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;
import net.veloclient.velo.client.gui.title.MenuKit;
import net.veloclient.velo.client.gui.widget.VeloDraw;
import net.veloclient.velo.client.gui.widget.VeloScrollRegion;
import net.veloclient.velo.client.gui.widget.VeloStyle;
import net.veloclient.velo.client.gui.widget.VeloUi;
import net.veloclient.velo.client.mods.ModStats;
import net.veloclient.velo.client.mods.ModrinthMods;
import net.veloclient.velo.client.theme.Theme;
import net.veloclient.velo.client.theme.ThemeManager;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.zip.ZipFile;

/**
 * One mod's own page inside the mod screen, the way Modrinth lays a project out: icon, name and numbers on top, the
 * description, gallery and versions below, and a side column with what switching does, what it works with and its links.
 * A mod that isn't on Modrinth shows what its own file says. The screen supplies the buttons and its own side notes.
 */
final class ModPage {

	/** A button on top; without {@code run} it is a status in words. */
	record Action(String label, int tone, int color, Runnable run) {
	}

	/** A block in the side column the screen adds (switching, what it needs). */
	record Note(String heading, String text, int color) {
	}

	private static final int SIDE = 158;

	/** The installed mod's id, or null for a search result. */
	final String modId;
	final ModrinthMods.Found found;
	private final String gameVersion;
	private final Path jar;
	private String title = "";
	private String author = "";
	private String summary = "";
	private String license = "";
	private final Map<String, String> links = new LinkedHashMap<>();

	private String projectId = "";
	private boolean asked;
	private boolean loading;
	private String error = "";
	private JsonObject project;
	private JsonArray versions;
	private MarkdownView body;
	private final Map<Integer, MarkdownView> changelogs = new java.util.HashMap<>();
	private int tab;
	private VeloScrollRegion main;
	private VeloScrollRegion side;
	private int mainHeight;
	private int sideHeight;
	private boolean toTop = true;
	private String enlarged;

	private ModPage(String modId, ModrinthMods.Found found, Path jar, String gameVersion) {
		this.modId = modId;
		this.found = found;
		this.jar = jar;
		this.gameVersion = gameVersion;
	}

	static ModPage installed(String id, String name, String description, Path jar, String gameVersion) {
		ModPage page = new ModPage(id, null, jar, gameVersion);
		page.title = name;
		page.summary = description.replaceAll("\\s+", " ").strip();
		page.readOwnFile();
		return page;
	}

	static ModPage found(ModrinthMods.Found mod, String gameVersion) {
		ModPage page = new ModPage(null, mod, null, gameVersion);
		page.title = mod.title();
		page.author = mod.author();
		page.summary = mod.description().replaceAll("\\s+", " ").strip();
		page.projectId = mod.projectId();
		return page;
	}

	/** Links and license from the loaded mod, or from its jar when the game hasn't loaded it. */
	private void readOwnFile() {
		var loaded = FabricLoader.getInstance().getModContainer(modId).orElse(null);
		if (jar == null && loaded != null) {
			var meta = loaded.getMetadata();
			meta.getContact().asMap().forEach(this::link);
			license = String.join(", ", meta.getLicense());
			return;
		}
		if (jar == null) {
			return;
		}
		try (ZipFile zip = new ZipFile(jar.toFile())) {
			try (InputStream in = zip.getInputStream(zip.getEntry("fabric.mod.json"))) {
				JsonObject info = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
				if (info.has("contact")) {
					info.getAsJsonObject("contact").entrySet().forEach(e -> link(e.getKey(), e.getValue().getAsString()));
				}
				if (info.has("license")) {
					JsonElement l = info.get("license");
					license = l.isJsonArray() ? l.getAsJsonArray().size() == 0 ? "" : l.getAsJsonArray().get(0).getAsString() : l.getAsString();
				}
			}
		} catch (Exception ignored) {
			// no links then
		}
	}

	private void link(String kind, String url) {
		String name = switch (kind) {
			case "homepage" -> "Website";
			case "sources" -> "Source code";
			case "issues" -> "Issues";
			case "discord" -> "Discord";
			case "wiki" -> "Wiki";
			default -> null;
		};
		if (name != null && url != null && url.startsWith("http")) {
			links.put(name, url);
		}
	}

	private void ask() {
		if (asked) {
			return;
		}
		if (projectId.isEmpty()) {
			ModStats.Info info = modId == null ? null : ModStats.of(modId);
			if (info == null || info.projectId().isEmpty()) {
				return;
			}
			projectId = info.projectId();
		}
		asked = true;
		loading = true;
		String id = projectId;
		Thread.ofVirtual().start(() -> {
			JsonObject page = null;
			JsonArray list = null;
			String failed = "";
			try {
				page = ModrinthMods.project(id);
				list = ModrinthMods.versions(id, gameVersion);
			} catch (Exception e) {
				failed = "Couldn't reach Modrinth";
			}
			JsonObject read = page;
			JsonArray found = list;
			String problem = failed;
			MinecraftClient.getInstance().execute(() -> {
				loading = false;
				error = problem;
				project = read;
				versions = found;
				if (read != null) {
					body = new MarkdownView(str(read, "body"));
				}
			});
		});
	}

	private static String str(JsonObject o, String key) {
		return o != null && o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString() : "";
	}

	private static long num(JsonObject o, String key) {
		return o != null && o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsLong() : 0;
	}

	private static String ago(String iso) {
		try {
			return VeloUi.ago(Instant.parse(iso).toEpochMilli());
		} catch (Exception e) {
			return "";
		}
	}

	private static String count(long n) {
		return n >= 1_000_000 ? (n / 100_000) / 10.0 + "M" : n >= 1_000 ? n / 1_000 + "k" : Long.toString(n);
	}

	/** Esc: closes an enlarged picture first. */
	boolean back() {
		if (enlarged == null) {
			return false;
		}
		enlarged = null;
		return true;
	}

	void scroll(double mouseX, double mouseY, double amount) {
		if (side != null && side.scroll(mouseX, mouseY, amount)) {
			return;
		}
		if (main != null) {
			main.wheel(amount * 1.6);
		}
	}

	void render(DrawContext context, TextRenderer textRenderer, int x, int y, int width, int height, int mouseX, int mouseY, List<VeloUi.Hit> hits,
			Runnable close, List<Action> actions, List<Note> notes, Consumer<String> open) {
		ask();
		Theme theme = ThemeManager.active();
		hits.add(VeloUi.pill(context, x, y, 56, 18, "‹ Back", 0, mouseX, mouseY, close));
		// buttons, from the right
		int right = x + width;
		for (Action action : actions) {
			if (action.run() == null) {
				Text label = MenuKit.uiBold(action.label());
				right -= MenuKit.width(textRenderer, label) + 8;
				MenuKit.text(context, textRenderer, label, right, y + 5, action.color());
				continue;
			}
			int w = Math.max(60, VeloUi.pillWidth(action.label(), action.tone()) + 8);
			right -= w;
			hits.add(VeloUi.pill(context, right, y, w, 18, action.label(), action.tone(), mouseX, mouseY, action.run()));
			right -= 6;
		}

		int top = y + 26;
		ModImages.Picture icon = found == null ? ModImages.icon(modId, jar, pixels(44))
				: ModImages.url(found.iconUrl(), pixels(44));
		VeloDraw.fillRounded(context, x, top, 44, 44, 9, 0x22FFFFFF);
		if (icon != null) {
			ModImages.draw(context, icon, x, top, 44, 44);
		}
		int tx = x + 54;
		int textWidth = width - 54;
		ModStats.Info info = modId == null ? null : ModStats.of(modId);
		String who = !author.isEmpty() ? author : info == null ? "" : info.author();
		Text name = MenuKit.fit(textRenderer, MenuKit.title13(title), textWidth - 90);
		MenuKit.text(context, textRenderer, name, tx, top + 1, theme.text());
		if (!who.isEmpty()) {
			int after = tx + MenuKit.width(textRenderer, name) + 8;
			MenuKit.text(context, textRenderer, MenuKit.fit(textRenderer, MenuKit.ui("by " + who), x + width - after), after, top + 3, VeloUi.muted());
		}
		String line = !str(project, "description").isEmpty() ? str(project, "description") : summary;
		MenuKit.text(context, textRenderer, MenuKit.fit(textRenderer, MenuKit.ui(line.isEmpty() ? "No description." : line), textWidth), tx, top + 18,
				VeloUi.withAlpha(theme.text(), 0xC0));
		numbers(context, textRenderer, tx, top + 32, x + width, info);

		int tabsY = top + 52;
		int pictures = project != null && project.has("gallery") ? project.getAsJsonArray("gallery").size() : 0;
		List<String> tabs = new ArrayList<>(List.of("Description"));
		if (pictures > 0) {
			tabs.add("Gallery  " + pictures);
		}
		if (versions != null && versions.size() > 0) {
			tabs.add("Versions");
		}
		int cx = x;
		for (String label : tabs) {
			int index = label.startsWith("Gallery") ? 1 : label.equals("Versions") ? 2 : 0;
			Text text = MenuKit.ui(label);
			int w = MenuKit.width(textRenderer, text) + 20;
			boolean active = tab == index;
			VeloDraw.fillRounded(context, cx, tabsY, w, 18, 9, active ? theme.accentStart()
					: VeloUi.inside(mouseX, mouseY, cx, tabsY, w, 18) ? 0x22FFFFFF : VeloStyle.glassOr(0xFF1C1A1C, 0x14FFFFFF));
			MenuKit.text(context, textRenderer, text, cx + 10, tabsY + 5, active ? theme.onAccent() : theme.text());
			hits.add(new VeloUi.Hit(cx, tabsY, w, 18, () -> {
				tab = index;
				toTop = true;
			}));
			cx += w + 4;
		}

		int bodyTop = tabsY + 26;
		int bodyHeight = Math.max(20, y + height - bodyTop);
		boolean column = width >= 400;
		int mainWidth = column ? width - SIDE - 10 : width;
		main = VeloScrollRegion.manual(main, x, bodyTop, mainWidth, bodyHeight);
		if (toTop) {
			main.setScrollOffset(0);
			toTop = false;
		}
		int offset = main.manualOffset(mainHeight);
		int inner = main.viewportWidth() - 4;
		main.renderScissorStart(context);
		int cy = bodyTop - offset;
		mainHeight = switch (tab) {
			case 1 -> gallery(context, textRenderer, x, cy, inner, bodyTop, bodyTop + bodyHeight, mouseX, mouseY, hits);
			case 2 -> versionList(context, textRenderer, x, cy, inner, bodyTop, bodyTop + bodyHeight, mouseX, mouseY, hits, open);
			default -> description(context, textRenderer, x, cy, inner, bodyTop, bodyTop + bodyHeight, mouseX, mouseY, hits, open);
		};
		main.renderScissorEnd(context);
		main.manualScrollbar(context, mainHeight);

		if (column) {
			sideColumn(context, textRenderer, x + mainWidth + 10, bodyTop, SIDE, bodyHeight, mouseX, mouseY, hits, notes, who, open);
		} else {
			side = null;
		}
		if (enlarged != null) {
			hits.clear();
			VeloDraw.fillRounded(context, x - 4, y - 4, width + 8, height + 8, 10, 0xE8000000);
			ModImages.Picture picture = ModImages.url(enlarged, 1600);
			if (picture != null) {
				ModImages.draw(context, picture, x + 6, y + 6, width - 12, height - 12);
			} else {
				context.drawCenteredTextWithShadow(textRenderer, Text.literal("Loading..."), x + width / 2, y + height / 2, VeloUi.muted());
			}
			hits.add(new VeloUi.Hit(x - 4, y - 4, width + 8, height + 8, () -> enlarged = null));
		}
	}

	private static int pixels(int gui) {
		return gui * Math.max(1, net.veloclient.velo.client.util.ClientCompat.guiScale());
	}

	private void numbers(DrawContext context, TextRenderer textRenderer, int x, int y, int right, ModStats.Info info) {
		long downloads = project != null ? num(project, "downloads") : found != null ? found.downloads() : info != null ? info.downloads() : 0;
		List<String> parts = new ArrayList<>();
		if (downloads > 0) {
			parts.add(count(downloads) + " downloads");
		}
		if (num(project, "followers") > 0) {
			parts.add(count(num(project, "followers")) + " followers");
		}
		if (!str(project, "updated").isEmpty()) {
			parts.add("updated " + ago(str(project, "updated")));
		}
		if (parts.isEmpty()) {
			parts.add(loading ? "Loading from Modrinth..." : "Not on Modrinth");
		}
		Text text = MenuKit.ui(String.join("  ·  ", parts));
		MenuKit.text(context, textRenderer, text, x, y, VeloUi.muted());
		int cx = x + MenuKit.width(textRenderer, text) + 10;
		if (project != null && project.has("categories")) {
			for (JsonElement c : project.getAsJsonArray("categories")) {
				String category = c.getAsString();
				Text label = MenuKit.small(category.substring(0, 1).toUpperCase(Locale.ROOT) + category.substring(1));
				int w = MenuKit.width(textRenderer, label) + 10;
				if (cx + w > right) {
					break;
				}
				VeloDraw.fillRounded(context, cx, y - 2, w, 12, 6, 0x1CFFFFFF);
				MenuKit.text(context, textRenderer, label, cx + 5, y, ThemeManager.active().text());
				cx += w + 4;
			}
		}
	}

	private int description(DrawContext context, TextRenderer textRenderer, int x, int y, int width, int clipTop, int clipBottom, int mouseX,
			int mouseY, List<VeloUi.Hit> hits, Consumer<String> open) {
		if (body != null && !body.empty()) {
			return body.draw(context, textRenderer, x, y + 2, width, clipTop, clipBottom, mouseX, mouseY, hits, open) + 8;
		}
		int cy = y + 2;
		for (Text line : MenuKit.wrap(textRenderer, summary.isEmpty() ? "No description." : summary, MenuKit::ui, width)) {
			MenuKit.text(context, textRenderer, line, x, cy, ThemeManager.active().text());
			cy += 11;
		}
		String note = loading ? "Loading the page from Modrinth..." : !error.isEmpty() ? error : project == null
				? "This mod isn't on Modrinth: this is what its own file says." : "";
		MenuKit.text(context, textRenderer, MenuKit.fit(textRenderer, MenuKit.ui(note), width), x, cy + 8, VeloUi.muted());
		return cy + 20 - y;
	}

	private int gallery(DrawContext context, TextRenderer textRenderer, int x, int y, int width, int clipTop, int clipBottom, int mouseX, int mouseY,
			List<VeloUi.Hit> hits) {
		if (project == null || !project.has("gallery")) {
			return 0;
		}
		int columns = width >= 300 ? 2 : 1;
		int cell = (width - (columns - 1) * 8) / columns;
		int picture = cell * 9 / 16;
		int i = 0;
		boolean mouseIn = mouseY >= clipTop && mouseY < clipBottom;
		for (JsonElement e : project.getAsJsonArray("gallery")) {
			JsonObject entry = e.getAsJsonObject();
			int gx = x + (i % columns) * (cell + 8);
			int gy = y + 2 + (i / columns) * (picture + 20);
			i++;
			if (gy + picture + 20 < clipTop || gy > clipBottom) {
				continue;
			}
			boolean hover = mouseIn && VeloUi.inside(mouseX, mouseY, gx, gy, cell, picture);
			VeloDraw.fillRounded(context, gx, gy, cell, picture, 6, hover ? 0x26FFFFFF : 0x12FFFFFF);
			ModImages.Picture loaded = ModImages.url(str(entry, "url"), pixels(cell));
			if (loaded != null) {
				ModImages.draw(context, loaded, gx + 2, gy + 2, cell - 4, picture - 4);
			}
			MenuKit.text(context, textRenderer, MenuKit.fit(textRenderer, MenuKit.ui(str(entry, "title")), cell), gx, gy + picture + 4, VeloUi.muted());
			if (mouseIn) {
				String full = str(entry, "raw_url").isEmpty() ? str(entry, "url") : str(entry, "raw_url");
				hits.add(new VeloUi.Hit(gx, gy, cell, picture, () -> enlarged = full));
			}
		}
		return 2 + ((i + columns - 1) / columns) * (picture + 20);
	}

	private int versionList(DrawContext context, TextRenderer textRenderer, int x, int y, int width, int clipTop, int clipBottom, int mouseX,
			int mouseY, List<VeloUi.Hit> hits, Consumer<String> open) {
		if (versions == null) {
			return 0;
		}
		Theme theme = ThemeManager.active();
		int cy = y + 2;
		for (int i = 0; i < Math.min(15, versions.size()); i++) {
			JsonObject version = versions.get(i).getAsJsonObject();
			Text number = MenuKit.uiBold(str(version, "version_number"));
			MenuKit.text(context, textRenderer, MenuKit.fit(textRenderer, number, width), x, cy, theme.text());
			String type = str(version, "version_type");
			String facts = type + "  ·  " + ago(str(version, "date_published")) + "  ·  " + count(num(version, "downloads")) + " downloads";
			MenuKit.text(context, textRenderer, MenuKit.fit(textRenderer, MenuKit.ui(facts), width), x, cy + 12,
					type.equals("release") ? VeloUi.muted() : 0xFFFFB347);
			cy += 26;
			MarkdownView log = changelogs.computeIfAbsent(i, k -> new MarkdownView(str(version, "changelog")));
			if (!log.empty()) {
				cy += log.draw(context, textRenderer, x + 6, cy, width - 6, clipTop, clipBottom, mouseX, mouseY, hits, open) + 4;
			}
			context.fill(x, cy + 2, x + width, cy + 3, 0x18FFFFFF);
			cy += 10;
		}
		return cy - y;
	}

	private void sideColumn(DrawContext context, TextRenderer textRenderer, int x, int y, int width, int height, int mouseX, int mouseY,
			List<VeloUi.Hit> hits, List<Note> notes, String who, Consumer<String> open) {
		VeloDraw.fillRounded(context, x, y, width, height, 9, VeloStyle.glassOr(0xFF161416, 0x10FFFFFF));
		side = VeloScrollRegion.manual(side, x, y + 4, width - 2, height - 8);
		int offset = side.manualOffset(sideHeight);
		int inner = width - 24;
		int left = x + 10;
		side.renderScissorStart(context);
		int cy = y + 10 - offset;
		Theme theme = ThemeManager.active();
		for (Note note : notes) {
			cy = heading(context, textRenderer, note.heading(), left, cy);
			cy = words(context, textRenderer, note.text(), left, cy, inner, note.color()) + 8;
		}
		if (project != null) {
			cy = heading(context, textRenderer, "COMPATIBILITY", left, cy);
			if (project.has("game_versions")) {
				JsonArray all = project.getAsJsonArray("game_versions");
				List<String> releases = new ArrayList<>();
				for (int i = all.size() - 1; i >= 0 && releases.size() < 8; i--) {
					if (all.get(i).getAsString().matches("[0-9.]+")) {
						releases.add(all.get(i).getAsString());
					}
				}
				cy = words(context, textRenderer, "Minecraft " + String.join(", ", releases), left, cy, inner, theme.text());
			}
			if (project.has("loaders")) {
				List<String> loaders = new ArrayList<>();
				project.getAsJsonArray("loaders").forEach(l -> loaders.add(l.getAsString().substring(0, 1).toUpperCase(Locale.ROOT) + l.getAsString().substring(1)));
				cy = words(context, textRenderer, String.join(", ", loaders), left, cy, inner, VeloUi.muted());
			}
			cy += 8;
		}
		Map<String, String> all = new LinkedHashMap<>();
		if (project != null) {
			all.put("Modrinth page", "https://modrinth.com/mod/" + str(project, "slug"));
			for (String[] key : new String[][] {{"source_url", "Source code"}, {"issues_url", "Issues"}, {"wiki_url", "Wiki"}, {"discord_url", "Discord"}}) {
				if (str(project, key[0]).startsWith("http")) {
					all.put(key[1], str(project, key[0]));
				}
			}
		}
		links.forEach(all::putIfAbsent);
		if (!all.isEmpty()) {
			cy = heading(context, textRenderer, "LINKS", left, cy);
			boolean mouseIn = mouseY >= y && mouseY < y + height;
			for (Map.Entry<String, String> link : all.entrySet()) {
				boolean hover = mouseIn && VeloUi.inside(mouseX, mouseY, left, cy - 2, inner, 13);
				MenuKit.text(context, textRenderer, MenuKit.ui(link.getKey() + "  ↗"), left, cy, hover ? theme.text() : 0xFF7CB7FF);
				if (mouseIn) {
					hits.add(new VeloUi.Hit(left, cy - 2, inner, 13, () -> open.accept(link.getValue())));
				}
				cy += 13;
			}
			cy += 8;
		}
		String shown = project != null && project.has("license") ? str(project.getAsJsonObject("license"), "name") : "";
		if (shown.isEmpty()) {
			shown = project != null && project.has("license") ? str(project.getAsJsonObject("license"), "id").replace("LicenseRef-", "") : license;
		}
		if (!shown.isEmpty()) {
			cy = heading(context, textRenderer, "LICENSE", left, cy);
			cy = words(context, textRenderer, shown, left, cy, inner, VeloUi.muted()) + 8;
		}
		if (!who.isEmpty()) {
			cy = heading(context, textRenderer, "MADE BY", left, cy);
			cy = words(context, textRenderer, who, left, cy, inner, VeloUi.muted()) + 8;
		}
		side.renderScissorEnd(context);
		sideHeight = cy + offset - y;
		side.manualScrollbar(context, sideHeight);
	}

	private int heading(DrawContext context, TextRenderer textRenderer, String title, int x, int y) {
		MenuKit.text(context, textRenderer, MenuKit.small(title), x, y, VeloUi.muted());
		return y + 12;
	}

	private int words(DrawContext context, TextRenderer textRenderer, String text, int x, int y, int width, int color) {
		for (Text line : MenuKit.wrap(textRenderer, text, MenuKit::ui, width)) {
			MenuKit.text(context, textRenderer, MenuKit.fit(textRenderer, line, width), x, y, color);
			y += 11;
		}
		return y;
	}
}
