package net.veloclient.velo.client.gui;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import net.veloclient.velo.client.gui.widget.SchematicPreviews;
import net.veloclient.velo.client.gui.widget.SchematicViewer;
import net.veloclient.velo.client.gui.widget.VeloButton;
import net.veloclient.velo.client.gui.widget.VeloDraw;
import net.veloclient.velo.client.gui.widget.VeloLabel;
import net.veloclient.velo.client.gui.widget.VeloScrollRegion;
import net.veloclient.velo.client.gui.widget.VeloSchematicSearchTile;
import net.veloclient.velo.client.gui.widget.VeloSchematicTile;
import net.veloclient.velo.client.gui.widget.VeloStyle;
import net.veloclient.velo.client.gui.widget.VeloUi;
import net.veloclient.velo.client.gui.window.VeloWindow;
import net.veloclient.velo.client.schematics.PhantomMarketClient;
import net.veloclient.velo.client.schematics.SchematicFormat;
import net.veloclient.velo.client.schematics.SchematicMatch;
import net.veloclient.velo.client.schematics.SchematicMatchCache;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.stream.Stream;

/**
 * In-game counterpart to the launcher's Schematics tab: browse/add/remove
 * {@code .litematic} (Litematica) or {@code .schem} (WorldEdit) files
 * straight from the r-shift menu, no alt-tabbing to the launcher needed -
 * including the same PhantomMarket "Browse online" search the launcher's
 * Schematics tab has (see {@link PhantomMarketClient}). Defaults to
 * whichever of the two mods is actually loaded this session (falls back to
 * Litematica if neither is, or if both are) - see
 * {@link SchematicFormat#defaultFormat()}.
 */
public final class SchematicsScreen extends VeloWindow implements net.veloclient.velo.client.gui.window.MenuPage {

	@Override
	public String railId() {
		return "schematics";
	}

	@Override
	public int shellMaxContentWidth() {
		return 760;
	}


	/** The narrowest a schematic card gets before there is one column less. */
	private static final int CARD_MIN_WIDTH = 108;
	private static final int SEARCH_TILE_WIDTH = 108;
	private static final int SEARCH_TILE_HEIGHT = 108;
	private static final int TILE_GAP = 8;
	private static final int TOGGLE_ROW_HEIGHT = 20;
	private static final int SEARCH_ROW_HEIGHT = 20;

	/** Kept for the session, so switching tabs or reopening comes back to the same build. */
	private static Path lastSelected;

	private final SchematicViewer viewer = new SchematicViewer();
	/** The detail panel {x, y, w, h}, null while browsing online or with nothing to show. */
	private int[] panel;
	private String panelName = "";
	private String panelFile = "";
	private SchematicPreviews.Entry panelEntry;
	private int panelButtons;
	private boolean empty;
	private int[] gridArea = new int[4];

	private SchematicFormat format = SchematicFormat.defaultFormat();
	private boolean browseMode;
	private String searchQueryText = "";
	private TextFieldWidget searchField;
	private List<PhantomMarketClient.SearchHit> searchResults = List.of();
	private boolean searching;
	private String searchMessage = "Search PhantomMarket, or just press Search to see recent uploads.";

	private VeloScrollRegion scrollRegion;
	private int gridColumns = 1;
	private int currentTileWidth = CARD_MIN_WIDTH;
	private int currentTileHeight = CARD_MIN_WIDTH;
	private Text status = Text.literal("");
	private final Set<String> identifyAttempted = new HashSet<>();

	public SchematicsScreen(Screen parent) {
		super(Text.literal("Mods & Packs"), 860, 500);
		returnTo(parent);
	}

	@Override
	protected void layoutContent() {
		this.clearChildren();

		int toggleY = contentY();
		int toggleWidth = (contentWidth() - 16) / 3;
		addDrawableChild(new VeloButton(contentX(), toggleY, toggleWidth, TOGGLE_ROW_HEIGHT,
				Text.literal("Litematica"), b -> selectFormat(SchematicFormat.LITEMATICA)).selected(format == SchematicFormat.LITEMATICA));
		addDrawableChild(new VeloButton(contentX() + toggleWidth + 8, toggleY, toggleWidth, TOGGLE_ROW_HEIGHT,
				Text.literal("WorldEdit"), b -> selectFormat(SchematicFormat.WORLDEDIT)).selected(format == SchematicFormat.WORLDEDIT));
		addDrawableChild(new VeloButton(contentX() + (toggleWidth + 8) * 2, toggleY, toggleWidth, TOGGLE_ROW_HEIGHT,
				Text.literal("Velo"), b -> selectFormat(SchematicFormat.VELO)).selected(format == SchematicFormat.VELO));

		int areaTop = toggleY + TOGGLE_ROW_HEIGHT + 6;

		if (browseMode) {
			int searchButtonWidth = 70;
			searchField = new TextFieldWidget(this.textRenderer, contentX(), areaTop, contentWidth() - searchButtonWidth - 6, SEARCH_ROW_HEIGHT, Text.literal("Search"));
			searchField.setPlaceholder(net.veloclient.velo.client.gui.widget.VeloUi.placeholder("Search schematics..."));
			searchField.setText(searchQueryText);
			searchField.setChangedListener(s -> searchQueryText = s);
			addDrawableChild(searchField);
			addDrawableChild(new VeloButton(contentX() + contentWidth() - searchButtonWidth, areaTop, searchButtonWidth, SEARCH_ROW_HEIGHT,
					Text.literal(searching ? "..." : "Search"), b -> runSearch()));
			areaTop += SEARCH_ROW_HEIGHT + 6;
			if (searchResults.isEmpty()) {
				addDrawableChild(new VeloLabel(contentX(), areaTop, contentWidth(), 22, searchMessage, 0xFFAAAAAA));
				areaTop += 24;
			}
		} else if (!format.modInstalled()) {
			addDrawableChild(new VeloLabel(contentX(), areaTop, contentWidth(), 22,
					format.displayName() + " isn't installed - schematics still save to its folder.", 0xFFDDAA55));
			areaTop += 24;
		}

		int gridHeight = contentBottom() - areaTop - 36;
		List<Path> files = browseMode ? List.of() : listFiles(format.folder(), format.extension());
		empty = !browseMode && files.isEmpty();
		Path selected = files.contains(lastSelected) ? lastSelected : files.isEmpty() ? null : files.get(0);
		int panelWidth = selected == null ? 0 : Math.max(150, Math.min(320, contentWidth() * 42 / 100));
		int listWidth = contentWidth() - (panelWidth == 0 ? 0 : panelWidth + TILE_GAP);
		gridArea = new int[] {contentX(), areaTop, listWidth, gridHeight};
		if (browseMode) {
			currentTileWidth = SEARCH_TILE_WIDTH;
			currentTileHeight = SEARCH_TILE_HEIGHT;
			gridColumns = Math.max(1, (listWidth + TILE_GAP) / (currentTileWidth + TILE_GAP));
		} else {
			// room for the scrollbar beside the cards
			gridColumns = Math.max(1, (listWidth - 8 + TILE_GAP) / (CARD_MIN_WIDTH + TILE_GAP));
			currentTileWidth = (listWidth - 8 - (gridColumns - 1) * TILE_GAP) / gridColumns;
			currentTileHeight = currentTileWidth * 2 / 3 + VeloSchematicTile.TEXT_HEIGHT;
		}
		scrollRegion = new VeloScrollRegion(contentX(), areaTop, listWidth, gridHeight);
		panel = null;

		if (browseMode) {
			for (PhantomMarketClient.SearchHit hit : searchResults) {
				VeloSchematicSearchTile tile = new VeloSchematicSearchTile(0, 0, SEARCH_TILE_WIDTH, SEARCH_TILE_WIDTH, hit,
						() -> openInBrowser(PhantomMarketClient.postUrl(hit.slug())));
				addSelectableChild(tile);
				scrollRegion.addRow(tile);
			}
		} else {
			Path folder = format.folder();
			Map<String, SchematicMatch> matches = SchematicMatchCache.load(folder);
			for (Path file : files) {
				String fileName = file.getFileName().toString();
				SchematicMatch match = matches.get(fileName);
				VeloSchematicTile tile = new VeloSchematicTile(currentTileWidth, currentTileHeight, SchematicPreviews.of(file),
						displayName(file, match), file.equals(selected), () -> {
							lastSelected = file;
							layoutContent();
						});
				addSelectableChild(tile);
				scrollRegion.addRow(tile);
				if (match == null && format != SchematicFormat.VELO && identifyAttempted.add(fileName)) {
					identifyAsync(folder, fileName);
				}
			}
			if (selected != null) {
				layoutPanel(selected, matches.get(selected.getFileName().toString()),
						new int[] {contentX() + listWidth + TILE_GAP, areaTop, panelWidth, gridHeight});
			}
		}

		scrollRegion.layoutGrid(gridColumns, currentTileWidth, currentTileHeight, TILE_GAP);

		int bottomY = contentBottom() - 20;
		int count = browseMode ? 4 : 5;
		int bottomWidth = (contentWidth() - (count - 1) * 8) / count;
		int x = contentX();
		addDrawableChild(new VeloButton(x, bottomY, bottomWidth, 20, Text.literal("Open Folder"), b -> openFolder()));
		x += bottomWidth + 8;
		if (!browseMode) {
			addDrawableChild(new VeloButton(x, bottomY, bottomWidth, 20, Text.literal("+ Import"), b -> pickFile()));
			x += bottomWidth + 8;
		}
		addDrawableChild(new VeloButton(x, bottomY, bottomWidth, 20,
				Text.literal(browseMode ? "My Schematics" : "Browse Online"), b -> toggleBrowseMode()));
		x += bottomWidth + 8;
		VeloButton community = new VeloButton(x, bottomY, bottomWidth, 20, Text.literal("Community"),
				b -> this.client.setScreen(new CommunitySchematicsScreen(this)));
		community.primary();
		addDrawableChild(community);
		x += bottomWidth + 8;
		addDrawableChild(new VeloButton(x, bottomY, bottomWidth, 20, Text.literal("Done"), b -> requestClose()));
	}

	/** The selected schematic on the right: large preview, numbers, what can be done with it. */
	private void layoutPanel(Path file, SchematicMatch match, int[] box) {
		panel = box;
		panelEntry = SchematicPreviews.of(file);
		panelName = displayName(file, match);
		panelFile = format.displayName() + "  \u00b7  " + sizeOf(file);

		boolean loadable = format == SchematicFormat.VELO || format == SchematicFormat.LITEMATICA;
		boolean matched = match != null && match.found();
		// under the viewer and the buttons, which are added after it
		//? if >=26.1 {
		/*addRenderableOnly((context, mouseX, mouseY, delta) -> drawPanel(context));
		*///?} else {
		addDrawable((context, mouseX, mouseY, delta) -> drawPanel(context));
		//?}

		int x = box[0] + 6;
		int width = box[2] - 12;
		int y = box[1] + box[3] - 24;
		String name = panelName;

		// bottom row: convert | view online | remove
		int actions = 1 + (loadable ? 1 : 0) + (matched ? 1 : 0);
		int actionWidth = (width - (actions - 1) * 4) / actions;
		int ax = x;
		if (loadable) {
			addDrawableChild(new VeloButton(ax, y, actionWidth, 18,
					Text.literal(format == SchematicFormat.VELO ? "To Litematic" : "To Velo"), b -> convert(file, name)));
			ax += actionWidth + 4;
		}
		if (matched) {
			addDrawableChild(new VeloButton(ax, y, actionWidth, 18, Text.literal("Online"), b -> openInBrowser(match.postUrl())));
			ax += actionWidth + 4;
		}
		addDrawableChild(new VeloButton(ax, y, x + width - ax, 18, Text.literal("Remove"), b -> confirmRemove(file, name)));
		panelButtons = 24;
		if (loadable) {
			y -= 22;
			// Straight into Redstone Mode: the mode switches on and the schematic hangs on your crosshair to place.
			VeloButton load = new VeloButton(x, y, width, 18, Text.literal("Load in Redstone Mode"), b -> {
				net.veloclient.velo.client.redstone.SchematicIO.loadToClipboard(file);
				this.client.setScreen(null);
			});
			load.primary();
			addDrawableChild(load);
			panelButtons = 46;
		}

		viewer.setX(box[0] + 4);
		viewer.setY(box[1] + 18);
		viewer.setWidth(box[2] - 8);
		viewer.setHeight(Math.max(20, box[3] - 18 - panelButtons - infoHeight(box[3])));
		viewer.show(panelEntry);
		addDrawableChild(viewer);
	}

	/** Two lines of numbers, plus materials when the panel is tall enough. */
	private static int infoHeight(int panelHeight) {
		return 28 + 11 * Math.max(0, Math.min(4, (panelHeight - 190) / 11));
	}

	private void drawPanel(DrawContext context) {
		int x = panel[0];
		int y = panel[1];
		int width = panel[2];
		VeloDraw.fillRounded(context, x, y, width, panel[3], 6, VeloStyle.card());
		VeloDraw.strokeRounded(context, x, y, width, panel[3], 6, VeloStyle.border());
		context.drawTextWithShadow(this.textRenderer, VeloUi.trim(panelName, width - 12), x + 6, y + 6, VeloStyle.text());

		int height = infoHeight(panel[3]);
		int line = y + panel[3] - panelButtons - height + 4;
		SchematicPreviews.Info info = panelEntry.info();
		if (info != null) {
			context.drawTextWithShadow(this.textRenderer, VeloUi.trim(info.summary(), width - 12), x + 6, line, VeloStyle.text());
		}
		context.drawTextWithShadow(this.textRenderer, VeloUi.trim(panelFile, width - 12), x + 6, line + 11, VeloStyle.textMuted());
		if (info == null) {
			return;
		}
		int rows = Math.min(info.materials().size(), (height - 28) / 11);
		for (int i = 0; i < rows; i++) {
			var material = info.materials().get(i);
			String count = String.format(Locale.ROOT, "%,d", material.getValue());
			int countWidth = this.textRenderer.getWidth(count);
			int rowY = line + 25 + i * 11;
			context.drawTextWithShadow(this.textRenderer, VeloUi.trim(material.getKey(), width - 18 - countWidth), x + 6, rowY,
					VeloStyle.textMuted());
			context.drawTextWithShadow(this.textRenderer, count, x + width - 6 - countWidth, rowY, VeloStyle.textMuted());
		}
	}

	private static String displayName(Path file, SchematicMatch match) {
		if (match != null && match.found()) {
			return match.title();
		}
		String fileName = file.getFileName().toString();
		int dot = fileName.lastIndexOf('.');
		return dot > 0 ? fileName.substring(0, dot) : fileName;
	}

	private void confirmRemove(Path file, String name) {
		this.client.setScreen(new VeloConfirmScreen(this, "Delete schematic",
				"Delete \"" + name + "\"? The file is removed from your schematics folder.", "Delete", () -> {
					try {
						Files.deleteIfExists(file);
						status = Text.literal("Removed \"" + name + "\"");
					} catch (IOException e) {
						status = Text.literal("Couldn't remove: " + e.getMessage());
					}
				}));
	}

	/** Share with friends on the other client: .veloschem to .litematic and back. */
	private void convert(Path file, String name) {
		status = Text.literal("Converting \"" + name + "\"...");
		net.veloclient.velo.client.redstone.SchematicIO.convert(file, out -> {
			status = Text.literal(out != null ? "Saved " + out.getFileName() + (format == SchematicFormat.VELO
					? " in schematics/ - send it to friends using Litematica" : " under Velo") : "Couldn't convert \"" + name + "\"");
			layoutContent();
		});
	}

	/** Best-effort, once per filename per screen instance - silently stays a plain filename tile if PhantomMarket doesn't know it or the lookup fails. */
	private void identifyAsync(Path folder, String fileName) {
		Executors.newVirtualThreadPerTaskExecutor().submit(() -> {
			try {
				SchematicMatch match = SchematicMatchCache.identify(fileName);
				Map<String, SchematicMatch> matches = SchematicMatchCache.load(folder);
				matches.put(fileName, match);
				SchematicMatchCache.save(folder, matches);
				MinecraftClient.getInstance().execute(this::layoutContent);
			} catch (IOException ignored) {
				// Network failure - leave uncached so it's retried next time this screen opens.
			}
		});
	}

	private void toggleBrowseMode() {
		browseMode = !browseMode;
		if (browseMode && searchResults.isEmpty() && !searching) {
			runSearch();
		} else {
			layoutContent();
		}
	}

	private void runSearch() {
		if (searching) {
			return;
		}
		searching = true;
		String query = searchQueryText;
		layoutContent();
		Executors.newVirtualThreadPerTaskExecutor().submit(() -> {
			try {
				List<PhantomMarketClient.SearchHit> results = PhantomMarketClient.search(query);
				MinecraftClient.getInstance().execute(() -> {
					searching = false;
					searchResults = results;
					searchMessage = results.isEmpty() ? "No results." : "";
					layoutContent();
				});
			} catch (IOException e) {
				MinecraftClient.getInstance().execute(() -> {
					searching = false;
					searchResults = List.of();
					searchMessage = "Search failed: " + e.getMessage();
					layoutContent();
				});
			}
		});
	}

	/**
	 * Raw OS-specific commands rather than vanilla's own {@code Util}
	 * opener - same reasoning as {@link FileManagerOpener} (see its javadoc):
	 * one less vanilla API surface to keep working across every supported
	 * Minecraft version/mapping set, for a one-off action that doesn't need
	 * anything Minecraft-specific anyway.
	 */
	private void openInBrowser(String url) {
		try {
			String osName = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
			String[] command = osName.contains("win") ? new String[] {"cmd", "/c", "start", "", url}
					: osName.contains("mac") ? new String[] {"open", url}
					: new String[] {"xdg-open", url};
			new ProcessBuilder(command).start();
			status = Text.literal("Opened in your browser - use \"My Schematics > + Import\" once you've downloaded it.");
		} catch (Exception e) {
			status = Text.literal("Couldn't open browser: " + e.getMessage());
		}
	}

	private void selectFormat(SchematicFormat format) {
		this.format = format;
		layoutContent();
	}

	private static List<Path> listFiles(Path folder, String extension) {
		try {
			Files.createDirectories(folder);
		} catch (IOException ignored) {
			// Best-effort - the list below just comes back empty if this fails.
		}
		try (Stream<Path> stream = Files.list(folder)) {
			return stream.filter(Files::isRegularFile)
					.filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(extension))
					.sorted(Comparator.comparing(p -> p.getFileName().toString())).toList();
		} catch (IOException e) {
			return List.of();
		}
	}

	private static String sizeOf(Path file) {
		try {
			long bytes = Files.size(file);
			return bytes >= 1024 * 1024
					? String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0))
					: String.format(Locale.ROOT, "%.0f KB", Math.max(1, bytes / 1024.0));
		} catch (IOException e) {
			return "";
		}
	}

	private void openFolder() {
		Path folder = format.folder();
		try {
			Files.createDirectories(folder);
		} catch (IOException ignored) {
			// FileManagerOpener below reports its own failure if the folder truly can't be reached.
		}
		FileManagerOpener.open(folder.toFile(), s -> status = Text.literal(s));
	}

	private void pickFile() {
		SchematicFormat pickedFormat = this.format;
		status = Text.literal("Opening file picker...");
		Executors.newVirtualThreadPerTaskExecutor().submit(() -> {
			try {
				String extensionNoDot = pickedFormat.extension().substring(1);
				Path file = NativeFileDialog.pickFile("Choose a " + pickedFormat.displayName() + " schematic",
						pickedFormat.displayName() + " schematics", extensionNoDot);
				if (file == null) {
					MinecraftClient.getInstance().execute(() -> status = Text.literal(""));
					return;
				}
				MinecraftClient.getInstance().execute(() -> {
					try {
						Path folder = pickedFormat.folder();
						Files.createDirectories(folder);
						Files.copy(file, folder.resolve(file.getFileName()), StandardCopyOption.REPLACE_EXISTING);
						status = Text.literal("Imported \"" + file.getFileName() + "\"");
						layoutContent();
					} catch (IOException e) {
						status = Text.literal("Import failed: " + e.getMessage());
					}
				});
			} catch (Throwable t) {
				net.veloclient.velo.VeloClient.LOGGER.error("Schematic file picker failed to open", t);
				String message = t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
				MinecraftClient.getInstance().execute(() -> status = Text.literal("File picker failed: " + message));
			}
		});
	}

	/** Schematic files dropped on the window go to the folder their format reads from. */
	private void filesDropped(java.util.List<Path> paths) {
		for (Path file : paths) {
			String name = String.valueOf(file.getFileName());
			String lower = name.toLowerCase(java.util.Locale.ROOT);
			SchematicFormat into = lower.endsWith(this.format.extension()) ? this.format : null;
			for (SchematicFormat other : SchematicFormat.values()) {
				if (into == null && lower.endsWith(other.extension())) {
					into = other;
				}
			}
			if (into == null) {
				status = Text.literal("Not a schematic: " + name);
				continue;
			}
			try {
				Files.createDirectories(into.folder());
				Files.copy(file, into.folder().resolve(name), StandardCopyOption.REPLACE_EXISTING);
				status = Text.literal("Imported \"" + name + "\"");
			} catch (IOException e) {
				status = Text.literal("Import failed: " + e.getMessage());
			}
		}
		layoutContent();
	}

	//? if <26.1 {
	@Override
	public void onFilesDropped(java.util.List<Path> paths) {
		filesDropped(paths);
	}
	//?} else {
	/*@Override
	public void onFilesDrop(java.util.List<Path> paths) {
		filesDropped(paths);
	}
	*///?}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		if (scrollRegion != null && scrollRegion.scroll(mouseX, mouseY, verticalAmount)) {
			scrollRegion.layoutGrid(gridColumns, currentTileWidth, currentTileHeight, TILE_GAP);
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
	}

	@Override
	public void render(DrawContext context, int mouseX, int mouseY, float delta) {
		super.render(context, mouseX, mouseY, delta);
		if (empty) {
			String none = "No schematics yet";
			context.drawTextWithShadow(this.textRenderer, none, gridArea[0] + (gridArea[2] - this.textRenderer.getWidth(none)) / 2,
					gridArea[1] + gridArea[3] / 2 - 4, VeloStyle.textMuted());
		}
		if (scrollRegion != null) {
			scrollRegion.renderRows(context, mouseX, mouseY, delta);
			scrollRegion.renderScrollbarGrid(context, gridColumns, currentTileHeight, TILE_GAP);
		}
		context.drawTextWithShadow(this.textRenderer, status, contentX(), contentBottom() - 32, VeloStyle.text());
	}

	@Override
	protected String[] headerTabs() {
		return net.veloclient.velo.client.gui.window.PageTabs.CONTENT.labels();
	}

	@Override
	protected int headerTab() {
		return 3;
	}

	@Override
	protected void selectHeaderTab(int index) {
		if (index != 3) {
			net.veloclient.velo.client.gui.window.PageTabs.CONTENT.open(this, index);
		}
	}

}
