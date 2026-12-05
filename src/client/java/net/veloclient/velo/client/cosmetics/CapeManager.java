package net.veloclient.velo.client.cosmetics;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;
import net.veloclient.velo.config.VeloPaths;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Local cape library: import/export {@code .velocape} bundles (a zip of
 * {@code texture.png} + {@code physics.json} + {@code meta.json}, plus an
 * optional {@code elytra.png}), texture registration, and which cape (if
 * any) is currently equipped (design spec section 6.5). The cape texture
 * template is 64x32, matching vanilla's own cape UV layout, since rendering
 * reuses vanilla's {@code PlayerCapeModel} mesh/UV mapping with a
 * swapped-in texture.
 *
 * <p>A lot of real cape art ships with a matching elytra texture bundled
 * into the same image - vanilla's own elytra texture is also 64x32, so a
 * square imported PNG (64x64, or any HD multiple of it) is treated as "cape
 * on top, elytra on the bottom" and split into two separate textures at
 * import time; a 2:1 PNG just stays cape-only, no elytra override at all.
 * Whichever one applies is detected purely from the aspect ratio, no extra UI
 * step needed.
 *
 * <p>HD capes: the template is resolution-independent (the model's UVs are
 * normalized), so an image any multiple of 64x32 renders with the same
 * layout at more detail. Imports are kept at their own resolution up to
 * {@value #MAX_TEXTURE_WIDTH}x{@value #MAX_TEXTURE_WIDTH}/2 ("2K"), resampled
 * onto the nearest multiple of 64 if the source isn't one - earlier versions
 * silently cropped every import to its top-left 64px, which destroyed HD art.
 */
public final class CapeManager {

	public static final int TEXTURE_WIDTH = 64;
	public static final int TEXTURE_HEIGHT = 32;
	/** Largest imported cape width kept as-is ("2K"); anything wider is downscaled to this. */
	public static final int MAX_TEXTURE_WIDTH = 2048;

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Map<String, CapeDefinition> LIBRARY = new LinkedHashMap<>();
	private static final Map<String, Identifier> TEXTURE_CACHE = new LinkedHashMap<>();
	private static final Map<String, Identifier> ELYTRA_TEXTURE_CACHE = new LinkedHashMap<>();
	private static String equippedCapeId;
	private static boolean loaded;
	/** A Store preview cape, shown on the local player instead of the real equipped one while a preview screen is open - see {@link #renderCape()}. */
	private static CapeDefinition previewOverride;

	private CapeManager() {
	}

	/** The library or the equipped cloak changed on disk (launcher Locker, an upload): read both again. */
	public static synchronized void reloadFromDisk() {
		loaded = false;
		loadLibrary();
	}

	/** Only the equipped cloak changed on disk - no need to read every bundle again. */
	public static synchronized void reloadEquipped() {
		if (!loaded) {
			loadLibrary();
			return;
		}
		EquipState state = net.veloclient.velo.config.ConfigManager.load("cosmetics-cape", EquipState.class, new EquipState(null));
		equippedCapeId = state.equippedCapeId();
	}

	/**
	 * Picks up bundles another process (the launcher) wrote since the library was loaded; true when one of them is the
	 * Store item {@code itemId}. Checked before a Store restore imports anything - the launcher and the game both
	 * restored a freshly granted cloak and it showed up twice (1.5.1.1).
	 */
	public static synchronized boolean adoptFromDisk(String itemId) {
		java.util.Set<Path> known = new java.util.HashSet<>();
		LIBRARY.values().forEach(def -> known.add(def.bundleFile()));
		try (var files = Files.list(VeloPaths.capes())) {
			for (Path file : files.filter(p -> p.toString().endsWith(".velocape") && !known.contains(p)).toList()) {
				readBundleMetadata(file).ifPresent(def -> LIBRARY.put(def.id(), def));
			}
		} catch (IOException ignored) {
			// nothing new
		}
		return LIBRARY.values().stream().anyMatch(def -> java.util.Objects.equals(def.sourceItemId(), itemId));
	}

	public static synchronized void loadLibrary() {
		if (loaded) {
			return;
		}
		loaded = true;
		VeloPaths.ensureDirectories();
		LIBRARY.clear();
		try (var files = Files.list(VeloPaths.capes())) {
			for (Path file : files.filter(p -> p.toString().endsWith(".velocape")).toList()) {
				readBundleMetadata(file).ifPresent(def -> LIBRARY.put(def.id(), def));
			}
		} catch (IOException ignored) {
			// No capes directory content yet; library just stays empty.
		}
		EquipState state = net.veloclient.velo.config.ConfigManager.load("cosmetics-cape", EquipState.class, new EquipState(null));
		equippedCapeId = state.equippedCapeId();
	}

	/**
	 * The cloaks this account may wear. Bought Store cloaks are files in the one shared library, so without this a
	 * second account listed (and "wore") the first one's purchases - nobody else saw them, the server refuses them.
	 */
	public static Map<String, CapeDefinition> library() {
		Map<String, CapeDefinition> usable = new LinkedHashMap<>();
		// one per Store item (an older double import stays on disk - another account may wear it - but isn't listed);
		// the worn copy wins
		Map<String, String> itemToId = new java.util.HashMap<>();
		LIBRARY.forEach((id, def) -> {
			if (!usable(def)) {
				return;
			}
			String item = def.sourceItemId();
			if (item != null && !item.isBlank()) {
				String kept = itemToId.get(item);
				if (kept != null) {
					if (!id.equals(equippedCapeId)) {
						return;
					}
					usable.remove(kept);
				}
				itemToId.put(item, id);
			}
			usable.put(id, def);
		});
		return java.util.Collections.unmodifiableMap(usable);
	}

	/** Every bundle on disk, whoever bought it - for the Store restore (which downloads what's missing). */
	public static Map<String, CapeDefinition> allBundles() {
		return Map.copyOf(LIBRARY);
	}

	private static boolean usable(CapeDefinition def) {
		String item = def.sourceItemId();
		if (item == null || item.isBlank()) {
			return true; // the player's own uploaded pictures work on every account
		}
		if (item.startsWith("custom:")) {
			return true; // a Community cloak (worn by reference; the server checks it may be shown)
		}
		if (!net.veloclient.velo.client.network.StoreClient.walletLoaded()) {
			return def.id().equals(equippedCapeId); // until the wallet answers, only what this account had on
		}
		return net.veloclient.velo.client.network.StoreClient.owns(item) || net.veloclient.velo.client.network.StoreClient.isOwner();
	}

	public static Optional<CapeDefinition> equipped() {
		return Optional.ofNullable(equippedCapeId).map(LIBRARY::get).filter(CapeManager::usable);
	}

	/** The Store catalog id of the equipped cape, if it's a purchased Store cape (see {@link CapeDefinition#sourceItemId()}) - what {@code VeloServerClient} publishes to a Velo Client server. */
	public static Optional<String> equippedSourceItemId() {
		return equipped().map(CapeDefinition::sourceItemId).filter(id -> id != null && !id.isBlank());
	}

	/** Sets/clears the Store's temporary preview cape - see {@link #renderCape()}. */
	public static void setPreviewOverride(CapeDefinition definition) {
		previewOverride = definition;
		CosmeticPreviews.noteSet();
	}

	public static void clearPreviewOverride() {
		previewOverride = null;
	}

	/**
	 * Whichever cape should actually be drawn on the local player right now:
	 * a Store item being previewed, if one's active, otherwise the real
	 * equipped cape. {@link net.veloclient.velo.client.cosmetics.render.CapeFeatureRenderer}
	 * and the Wavey Capes compat mixin both render through this instead of
	 * {@link #equipped()} directly, so the Store's 3D preview can show a cape
	 * the player hasn't bought yet without touching their actual equip
	 * state.
	 */
	public static Optional<CapeDefinition> renderCape() {
		// the Cosmetic Cloaks module is the master switch: off = no cloak on you (and in every preview), a Store try-on still shows
		return previewOverride != null ? Optional.of(previewOverride) : moduleOn("cape-cosmetics") ? equipped() : Optional.empty();
	}

	/** A cosmetics module's switch (on when the module isn't there at all). */
	public static boolean moduleOn(String id) {
		return net.veloclient.velo.module.ModuleRegistry.get(id).map(net.veloclient.velo.module.Module::isEnabled).orElse(true);
	}

	public static void equip(String capeId) {
		net.veloclient.velo.client.network.VeloServerClient.syncSoon();
		equippedCapeId = capeId;
		net.veloclient.velo.config.ConfigManager.save("cosmetics-cape", new EquipState(capeId));
		if (capeId != null) {
			LockerVisibility.show("cape");   // equipped means visible: Cosmetic Cloaks on
		}
		Loadouts.changed();
	}

	public static void unequip() {
		equip(null);
	}

	public static void delete(String capeId) {
		CapeDefinition definition = LIBRARY.remove(capeId);
		if (definition == null) {
			return;
		}
		if (capeId.equals(equippedCapeId)) {
			unequip();
		}
		TEXTURE_CACHE.remove(capeId);
		ELYTRA_TEXTURE_CACHE.remove(capeId);
		try {
			Files.deleteIfExists(definition.bundleFile());
		} catch (IOException ignored) {
			// Best-effort cleanup - a stray leftover bundle isn't worth surfacing an error for.
		}
	}

	/** Renames a library cape and/or updates its physics preset in place, rewriting the {@code .velocape} bundle's meta.json/physics.json (texture.png/elytra.png are copied through unchanged). */
	public static void update(String capeId, String newName, CapePhysicsPreset newPreset) throws IOException {
		CapeDefinition existing = LIBRARY.get(capeId);
		if (existing == null) {
			throw new IOException("Unknown cloak id: " + capeId);
		}
		Path tempFile = Files.createTempFile(existing.bundleFile().getParent(), "cape-update-", ".velocape");
		try (ZipInputStream in = new ZipInputStream(Files.newInputStream(existing.bundleFile()));
				ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(tempFile))) {
			ZipEntry entry;
			while ((entry = in.getNextEntry()) != null) {
				out.putNextEntry(new ZipEntry(entry.getName()));
				switch (entry.getName()) {
					case "meta.json" -> out.write(GSON.toJson(new Meta(capeId, newName, existing.sourceItemId(), existing.animated() && existing.sourceItemId() == null)).getBytes(StandardCharsets.UTF_8));
					case "physics.json" -> out.write(GSON.toJson(newPreset).getBytes(StandardCharsets.UTF_8));
					default -> in.transferTo(out);
				}
				out.closeEntry();
			}
		}
		Files.move(tempFile, existing.bundleFile(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
		LIBRARY.put(capeId, new CapeDefinition(capeId, newName, existing.bundleFile(), newPreset, existing.hasElytraTexture(), existing.animated(), existing.sourceItemId()));
	}

	/**
	 * Imports a PNG texture as a new library cape. A 2:1 image is cape-only; a
	 * square (or taller) image is split into a cape texture (top half) and a
	 * matching elytra texture (bottom half) - see the class doc. Any width is
	 * accepted and normalized onto a multiple of {@value #TEXTURE_WIDTH} up to
	 * {@value #MAX_TEXTURE_WIDTH}.
	 */
	public static CapeDefinition importCape(String name, Path pngFile, CapePhysicsPreset preset) throws IOException {
		return importCape(name, pngFile, preset, null);
	}

	/**
	 * A Community cloak (another player's approved upload) into the library: {@code ref} is its {@code custom:<hash>}, kept
	 * as the bundle's {@code sourceItemId} so wearing it publishes that reference - no upload of our own.
	 */
	public static CapeDefinition importCommunity(String name, byte[] bytes, boolean animated, String ref) throws IOException {
		if (animated) {
			return importAnimatedGif(name, new java.io.ByteArrayInputStream(bytes), CapePhysicsPreset.defaults(), ref);
		}
		Path temp = Files.createTempFile("velo-community-cloak", ".png");
		try {
			Files.write(temp, bytes);
			return importCape(name, temp, CapePhysicsPreset.defaults(), ref);
		} finally {
			Files.deleteIfExists(temp);
		}
	}

	private static CapeDefinition importCape(String name, Path pngFile, CapePhysicsPreset preset, String sourceItemId) throws IOException {
		VeloPaths.ensureDirectories();
		String id = UUID.randomUUID().toString();
		Path bundleFile = VeloPaths.capes().resolve(sanitize(name) + "-" + id.substring(0, 8) + ".velocape");

		NativeImage source;
		try (InputStream in = Files.newInputStream(pngFile)) {
			source = NativeImage.read(in);
		}
		int sourceWidth = source.getWidth();
		int sourceHeight = source.getHeight();
		// 2:1 = cape only, 1:1 = cape + elytra. Anything at least 3:4 is treated as combined so a
		// slightly-off hand-made combined sheet still splits instead of squashing the elytra in.
		boolean combined = sourceHeight * 4 >= sourceWidth * 3;
		int targetWidth = Math.clamp(Math.round(sourceWidth / (float) TEXTURE_WIDTH), 1, MAX_TEXTURE_WIDTH / TEXTURE_WIDTH) * TEXTURE_WIDTH;
		int targetHeight = targetWidth / 2;
		int capeSourceHeight = combined ? sourceHeight / 2 : sourceHeight;
		try {
			try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(bundleFile))) {
				zip.putNextEntry(new ZipEntry("texture.png"));
				writeScaledRegion(zip, source, 0, capeSourceHeight, targetWidth, targetHeight);
				zip.closeEntry();

				if (combined) {
					zip.putNextEntry(new ZipEntry("elytra.png"));
					writeScaledRegion(zip, source, capeSourceHeight, sourceHeight - capeSourceHeight, targetWidth, targetHeight);
					zip.closeEntry();
				}

				zip.putNextEntry(new ZipEntry("physics.json"));
				zip.write(GSON.toJson(preset).getBytes(StandardCharsets.UTF_8));
				zip.closeEntry();

				zip.putNextEntry(new ZipEntry("meta.json"));
				zip.write(GSON.toJson(new Meta(id, name, sourceItemId)).getBytes(StandardCharsets.UTF_8));
				zip.closeEntry();
			}
		} finally {
			source.close();
		}
		CapeDefinition definition = new CapeDefinition(id, name, bundleFile, preset, combined, false, sourceItemId);
		LIBRARY.put(id, definition);
		return definition;
	}

	/** Same as {@link #importAnimatedGif(String, InputStream, CapePhysicsPreset, String)} with no Store provenance - a plain shared {@code frames.gif}, not a purchase. */
	public static CapeDefinition importAnimatedGif(String name, InputStream gifBytes, CapePhysicsPreset preset) throws IOException {
		return importAnimatedGif(name, gifBytes, preset, null);
	}

	/**
	 * Imports an animated GIF (a store cape's bundled art, or a shared
	 * {@code frames.gif}) as a new library cape - the animated counterpart of
	 * {@link #importCape}. No elytra split: animated capes are store
	 * cosmetics, not user PNG imports, so there's no combined-texture
	 * convention to honor here. {@code sourceItemId}, if this came from
	 * {@code StorePurchase}, is the {@code StoreItem#id()} bought - see
	 * {@link CapeDefinition#sourceItemId()}.
	 */
	public static CapeDefinition importAnimatedGif(String name, InputStream gifBytes, CapePhysicsPreset preset, String sourceItemId) throws IOException {
		VeloPaths.ensureDirectories();
		String id = UUID.randomUUID().toString();
		Path bundleFile = VeloPaths.capes().resolve(sanitize(name) + "-" + id.substring(0, 8) + ".velocape");

		try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(bundleFile))) {
			zip.putNextEntry(new ZipEntry("frames.gif"));
			gifBytes.transferTo(zip);
			zip.closeEntry();

			zip.putNextEntry(new ZipEntry("physics.json"));
			zip.write(GSON.toJson(preset).getBytes(StandardCharsets.UTF_8));
			zip.closeEntry();

			zip.putNextEntry(new ZipEntry("meta.json"));
			// No Store item: a Velo+ member's own animated cape (shared as custom:<hash>, only while they're Velo+).
			zip.write(GSON.toJson(new Meta(id, name, sourceItemId, sourceItemId == null)).getBytes(StandardCharsets.UTF_8));
			zip.closeEntry();
		}
		CapeDefinition definition = new CapeDefinition(id, name, bundleFile, preset, false, true, sourceItemId);
		LIBRARY.put(id, definition);
		return definition;
	}

	/**
	 * Swaps the art of a library cape bought in the Store for the Store's current art (it was updated on the server):
	 * the bundle keeps its id, name and physics, only {@code frames.gif} is replaced. Before, a library copy stayed on
	 * the art it was bought with while the Store already showed the new one. Render thread (drops the old texture).
	 */
	public static void replaceAnimatedArt(CapeDefinition definition, byte[] gif) throws IOException {
		Path bundle = definition.bundleFile();
		Path temp = bundle.resolveSibling(bundle.getFileName() + ".tmp");
		try (ZipInputStream in = new ZipInputStream(Files.newInputStream(bundle));
				ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(temp))) {
			out.putNextEntry(new ZipEntry("frames.gif"));
			out.write(gif);
			out.closeEntry();
			ZipEntry entry;
			while ((entry = in.getNextEntry()) != null) {
				if (entry.getName().equals("frames.gif")) {
					continue;
				}
				out.putNextEntry(new ZipEntry(entry.getName()));
				in.transferTo(out);
				out.closeEntry();
			}
		}
		Files.move(temp, bundle, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
		AnimatedCapeAsset.forget(definition.id());
		FAILED_AT.remove(definition.id());
	}

	/**
	 * Builds a throwaway, never-saved-to-the-library {@link CapeDefinition}
	 * for the Store's "try before you buy" preview - same bundle shape {@link
	 * #importAnimatedGif} writes, just to a temp file instead of {@link
	 * VeloPaths#capes()}, and never added to {@link #LIBRARY}. Passing the
	 * same {@code id} a Store item's grid tile already used to register its
	 * preview texture (see {@code StoreAssets.preview}) means {@link
	 * #textureIdentifier} finds that texture already cached and never
	 * actually needs to read this temp file back - it exists purely as a
	 * safety net for whichever code path asks first.
	 */
	public static CapeDefinition previewDefinitionFor(String id, String name, InputStream gifBytes, CapePhysicsPreset preset) throws IOException {
		Path tempFile = Files.createTempFile("velo-store-preview-", ".velocape");
		tempFile.toFile().deleteOnExit();
		try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(tempFile))) {
			zip.putNextEntry(new ZipEntry("frames.gif"));
			gifBytes.transferTo(zip);
			zip.closeEntry();

			zip.putNextEntry(new ZipEntry("physics.json"));
			zip.write(GSON.toJson(preset).getBytes(StandardCharsets.UTF_8));
			zip.closeEntry();

			zip.putNextEntry(new ZipEntry("meta.json"));
			zip.write(GSON.toJson(new Meta(id, name, id)).getBytes(StandardCharsets.UTF_8));
			zip.closeEntry();
		}
		return new CapeDefinition(id, name, tempFile, preset, false, true, id);
	}

	/**
	 * Resamples the {@code source} rows {@code [startY, startY + height)} onto a
	 * {@code targetWidth}x{@code targetHeight} image and writes it as a PNG into
	 * {@code out} (via a throwaway temp file - NativeImage only writes to a real
	 * path/file, not a stream). Same size = plain copy; upscaling = nearest
	 * neighbour (keeps pixel art crisp); downscaling = box average (no
	 * shimmering from skipped pixels).
	 */
	private static void writeScaledRegion(java.io.OutputStream out, NativeImage source, int startY, int height,
			int targetWidth, int targetHeight) throws IOException {
		NativeImage region = new NativeImage(targetWidth, targetHeight, false);
		try {
			int sourceWidth = source.getWidth();
			float stepX = sourceWidth / (float) targetWidth;
			float stepY = height / (float) targetHeight;
			for (int y = 0; y < targetHeight; y++) {
				int y0 = startY + (int) (y * stepY);
				int y1 = Math.max(y0 + 1, startY + (int) ((y + 1) * stepY));
				for (int x = 0; x < targetWidth; x++) {
					int x0 = (int) (x * stepX);
					int x1 = Math.max(x0 + 1, (int) ((x + 1) * stepX));
					region.setColorArgb(x, y, stepX > 1f || stepY > 1f
							? averageArgb(source, x0, Math.min(x1, sourceWidth), y0, Math.min(y1, startY + height))
							: source.getColorArgb(Math.min(x0, sourceWidth - 1), Math.min(y0, startY + height - 1)));
				}
			}
			Path tempFile = Files.createTempFile("velo-cape-region-", ".png");
			try {
				region.writeTo(tempFile);
				Files.copy(tempFile, out);
			} finally {
				Files.deleteIfExists(tempFile);
			}
		} finally {
			region.close();
		}
	}

	private static int averageArgb(NativeImage source, int x0, int x1, int y0, int y1) {
		long a = 0, r = 0, g = 0, b = 0;
		int count = 0;
		for (int y = y0; y < y1; y++) {
			for (int x = x0; x < x1; x++) {
				int argb = source.getColorArgb(x, y);
				a += argb >>> 24;
				r += (argb >> 16) & 0xFF;
				g += (argb >> 8) & 0xFF;
				b += argb & 0xFF;
				count++;
			}
		}
		if (count == 0) {
			return 0;
		}
		return (int) (a / count) << 24 | (int) (r / count) << 16 | (int) (g / count) << 8 | (int) (b / count);
	}

	public static void exportCape(String capeId, Path destination) throws IOException {
		CapeDefinition definition = LIBRARY.get(capeId);
		if (definition == null) {
			throw new IOException("Unknown cloak id: " + capeId);
		}
		if (definition.animated()) {
			// Animated capes are Velo Store items - sharing the bundle would hand them out for free.
			throw new IOException("Animated cloaks are Velo Store items and can't be exported");
		}
		Files.copy(definition.bundleFile(), destination, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
	}

	/** Imports a {@code .velocape} bundle someone shared with you. */
	public static CapeDefinition importBundle(Path bundleFile) throws IOException {
		VeloPaths.ensureDirectories();
		if (bundleIsAnimated(bundleFile)) {
			throw new IOException("Animated cloaks are only available from the Velo Store");
		}
		Path copy = VeloPaths.capes().resolve(bundleFile.getFileName());
		Files.copy(bundleFile, copy, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
		return readBundleMetadata(copy).orElseThrow(() -> new IOException("Invalid .velocape bundle: " + bundleFile));
	}

	private static boolean bundleIsAnimated(Path bundleFile) throws IOException {
		try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(bundleFile))) {
			ZipEntry entry;
			while ((entry = zip.getNextEntry()) != null) {
				if (entry.getName().equals("frames.gif")) {
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * Lazily loads and registers the cape's texture with Minecraft's texture
	 * manager, returning its {@link Identifier} - for an animated cape, this
	 * is the one stable identifier {@link AnimatedCapeAsset} keeps updating
	 * in place every frame, not a per-frame identifier, so every caller
	 * (render layer, library tile, Wavey Capes compat) just keeps sampling
	 * whatever they already had.
	 */
	public static Identifier textureIdentifier(CapeDefinition definition) {
		if (definition.animated()) {
			return AnimatedCapeAsset.getOrRegister(definition.id(), () -> openAnimatedSource(definition)).identifier();
		}
		return TEXTURE_CACHE.computeIfAbsent(definition.id(), id -> registerFromBundle(definition, "texture.png", "cape_" + id.replace('-', '_'))
				.orElseThrow(() -> new RuntimeException("Failed to load cloak texture for " + definition.id())));
	}

	private static final java.util.Set<String> LOADING = java.util.concurrent.ConcurrentHashMap.newKeySet();
	/** When a background load last failed (Store art not downloaded yet...) - tried again after a few seconds. */
	private static final Map<String, Long> FAILED_AT = new java.util.concurrent.ConcurrentHashMap<>();
	private static int preloadTicks;

	/**
	 * The cloak you wear (or preview) stays decoded: in first person it isn't drawn, and freeing it after a minute
	 * meant decoding the whole HD GIF again the moment you pressed F5 or opened your inventory.
	 */
	public static boolean pinned(String definitionId) {
		return renderCape().map(d -> d.id().equals(definitionId)).orElse(false);
	}

	/** Called every client tick: starts loading the worn cloak in the background before it's ever drawn. */
	public static void preloadEquipped() {
		if (++preloadTicks % 40 != 0) {
			return;
		}
		renderCape().ifPresent(definition -> {
			try {
				textureIfReady(definition);
			} catch (RuntimeException ignored) {
				// art not there yet: tried again in 2 s
			}
		});
	}
	private static final java.util.concurrent.ExecutorService LOADER = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
		Thread thread = new Thread(r, "Velo cloak loader");
		thread.setDaemon(true);
		return thread;
	});

	/**
	 * The cape's texture if it's ready, else null - and it starts loading off the render thread, so the Locker opens
	 * right away and the capes appear one by one instead of the menu freezing while every bundle is decoded.
	 * Render thread.
	 */
	public static Identifier textureIfReady(CapeDefinition definition) {
		if (definition.animated()) {
			AnimatedCapeAsset existing = AnimatedCapeAsset.existing(definition.id());
			if (existing != null) {
				return existing.identifier();
			}
		} else {
			Identifier cached = TEXTURE_CACHE.get(definition.id());
			if (cached != null) {
				return cached;
			}
		}
		if (!definition.animated() && (definition.bundleFile() == null || !Files.isRegularFile(definition.bundleFile()))) {
			return textureIdentifier(definition);
		}
		Long failed = FAILED_AT.get(definition.id());
		if (failed != null && System.currentTimeMillis() - failed < 5000) {
			return null;
		}
		// Decoding an HD GIF takes hundreds of ms and lots of memory - never on the render thread.
		if (LOADING.add(definition.id())) {
			LOADER.submit(() -> {
				try {
					if (definition.animated()) {
						GifDecoder.Result decoded;
						try (InputStream in = openAnimatedSource(definition)) {
							decoded = GifDecoder.decode(in);
						}
						MinecraftClient.getInstance().execute(() -> {
							try {
								AnimatedCapeAsset.registerDecoded(definition.id(), decoded, true);
							} catch (IOException e) {
								net.veloclient.velo.VeloClient.LOGGER.warn("Couldn't load cloak {}", definition.id(), e);
								return;
							}
							LOADING.remove(definition.id());
						});
					} else {
						NativeImage image = readBundleImage(definition, "texture.png");
						MinecraftClient.getInstance().execute(() -> {
							if (!TEXTURE_CACHE.containsKey(definition.id())) {
								registerPreloadedTexture(definition.id(), image, definition.name());
							} else {
								image.close();
							}
							LOADING.remove(definition.id());
						});
					}
				} catch (Throwable t) {
					// Tried again after a few seconds (Store art may still be downloading), never every frame.
					FAILED_AT.put(definition.id(), System.currentTimeMillis());
					LOADING.remove(definition.id());
					net.veloclient.velo.VeloClient.LOGGER.debug("Couldn't load cloak {} yet", definition.id(), t);
				}
			});
		}
		return null;
	}

	private static final java.util.Map<String, Identifier> STILLS = new java.util.concurrent.ConcurrentHashMap<>();
	private static final java.util.Set<String> STILL_LOADING = java.util.concurrent.ConcurrentHashMap.newKeySet();
	private static final java.util.concurrent.ExecutorService STILL_LOADER = java.util.concurrent.Executors.newFixedThreadPool(2, r -> {
		Thread thread = new Thread(r, "Velo cloak stills");
		thread.setDaemon(true);
		return thread;
	});

	/**
	 * A still picture (first frame) of an animated cloak for the Locker's tiles (2026-11-25, like the launcher): decoding
	 * only the first frame - and keeping it as a small PNG on disk - instead of every frame of every cloak, so the grid fills
	 * in right away. The full animation is only decoded for the tile under the mouse and the worn/selected one. Static
	 * cloaks just use their texture. Render thread; null until ready.
	 */
	public static Identifier stillIfReady(CapeDefinition definition) {
		if (!definition.animated()) {
			return textureIfReady(definition);
		}
		AnimatedCapeAsset full = AnimatedCapeAsset.existing(definition.id());
		if (full != null) {
			return full.identifier();
		}
		Identifier still = STILLS.get(definition.id());
		if (still != null) {
			return still;
		}
		if (STILL_LOADING.add(definition.id())) {
			STILL_LOADER.submit(() -> {
				try {
					Path source = definition.bundleFile();
					String key = source != null && Files.isRegularFile(source)
							? Long.toHexString(Files.getLastModifiedTime(source).toMillis() ^ Files.size(source)) : "store";
					Path cacheFile = net.veloclient.velo.config.VeloPaths.root().resolve("cache").resolve("game-cloak-stills")
							.resolve(definition.id().replaceAll("[^a-zA-Z0-9_.-]", "_") + "-" + key + ".png");
					byte[] png;
					if (Files.isRegularFile(cacheFile)) {
						png = Files.readAllBytes(cacheFile);
					} else {
						java.awt.image.BufferedImage first;
						try (InputStream in = openAnimatedSource(definition)) {
							first = GifDecoder.firstFrame(in);
						}
						java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
						javax.imageio.ImageIO.write(first, "png", out);
						png = out.toByteArray();
						Files.createDirectories(cacheFile.getParent());
						Files.write(cacheFile, png);
					}
					NativeImage image = NativeImage.read(new java.io.ByteArrayInputStream(png));
					MinecraftClient.getInstance().execute(() -> {
						Identifier id = Identifier.of("velo-client", "cloak_still_" + definition.id().toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9_.-]", "_"));
						noteTextureSize(id, image.getWidth(), image.getHeight());
						NativeImageBackedTexture stillTexture = new NativeImageBackedTexture(() -> definition.name(), image);
						MinecraftClient.getInstance().getTextureManager().registerTexture(id, stillTexture);
						net.veloclient.velo.client.util.TextureMemory.dropPixelsLater(stillTexture);
						STILLS.put(definition.id(), id);
					});
				} catch (Throwable t) {
					// no still: the tile falls back to the full animation
					STILL_LOADING.remove(definition.id());
					MinecraftClient.getInstance().execute(() -> STILLS.putIfAbsent(definition.id(), FALLBACK_TO_FULL));
				}
			});
		}
		return null;
	}

	/** Marker: no still could be made, use the animated texture. */
	private static final Identifier FALLBACK_TO_FULL = Identifier.of("velo-client", "cloak_still_none");

	/** For the Locker tiles: the still, or (hovered, worn, picked - or no still possible) the full animation. */
	public static Identifier tileTexture(CapeDefinition definition, boolean animate) {
		if (!definition.animated() || animate) {
			Identifier full = textureIfReady(definition);
			if (full != null || !definition.animated()) {
				return full;
			}
		}
		Identifier still = stillIfReady(definition);
		if (still == FALLBACK_TO_FULL) {
			return textureIfReady(definition);
		}
		return still;
	}

	private static NativeImage readBundleImage(CapeDefinition definition, String entryName) throws IOException {
		try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(definition.bundleFile()))) {
			ZipEntry entry;
			while ((entry = zip.getNextEntry()) != null) {
				if (entry.getName().equals(entryName)) {
					return NativeImage.read(zip);
				}
			}
		}
		throw new IOException("Missing \"" + entryName + "\" in " + definition.bundleFile());
	}

	/**
	 * Where an animated cape's GIF comes from when it has to be decoded (again): a library bundle, another player's downloaded
	 * GIF (a plain file, not a bundle), or - for another player's Store cape, which has no file of its own - the Store's art.
	 * Store capes of other players were freed after a minute out of view and then couldn't be read back (no bundle), so they
	 * stopped showing for the rest of the session.
	 */
	private static InputStream openAnimatedSource(CapeDefinition definition) {
		Path file = definition.bundleFile();
		if (file != null && Files.isRegularFile(file)) {
			if (file.toString().endsWith(".velocape") || file.toString().endsWith(".zip")) {
				return openBundleEntry(definition, "frames.gif");
			}
			try {
				return new java.io.ByteArrayInputStream(Files.readAllBytes(file));
			} catch (IOException e) {
				throw new RuntimeException("Failed to read " + file, e);
			}
		}
		String itemId = definition.sourceItemId() != null ? definition.sourceItemId() : definition.id();
		var item = net.veloclient.velo.client.store.StoreCatalog.byId(itemId)
				.orElseThrow(() -> new RuntimeException("No art for cloak " + itemId + " yet"));
		return net.veloclient.velo.client.store.StoreAssets.openGif(item);
	}

	/** Raw bytes of one bundle entry ({@code texture.png} / {@code frames.gif}) - what Velo Network uploads for a custom cape. */
	public static byte[] readBundleEntryBytes(CapeDefinition definition, String entryName) throws IOException {
		try (InputStream in = openBundleEntry(definition, entryName)) {
			return in.readAllBytes();
		} catch (RuntimeException e) {
			throw new IOException(e.getMessage(), e);
		}
	}

	/**
	 * Registers an already-decoded image as {@code definitionId}'s static cape
	 * texture, so {@link #textureIdentifier} never needs to read a bundle for
	 * it - used for other players' downloaded custom capes, which are decoded
	 * off-thread (see {@link RemoteCapeCache}). Render thread only.
	 */
	public static Identifier registerPreloadedTexture(String definitionId, NativeImage image, String label) {
		return registerPreloadedTexture(definitionId, image, label, false);
	}

	private static final java.util.Map<Identifier, int[]> TEXTURE_SIZES = new java.util.concurrent.ConcurrentHashMap<>();

	/** Remembers a cape texture's real size - cropped HD art (22x17 cape px) and the full 64x32 layout map differently. */
	public static void noteTextureSize(Identifier id, int width, int height) {
		TEXTURE_SIZES.put(id, new int[] {width, height});
	}

	/** {width, height} of a registered cape texture, or null when unknown (then it's the plain 64x32 layout). */
	public static int[] textureSize(Identifier id) {
		return id == null ? null : TEXTURE_SIZES.get(id);
	}

	/** {@code smooth}: sampled bilinearly (painted art, not pixel art). */
	public static Identifier registerPreloadedTexture(String definitionId, NativeImage image, String label, boolean smooth) {
		Identifier identifier = Identifier.of("velo-client", "cape_" + definitionId.replace('-', '_'));
		noteTextureSize(identifier, image.getWidth(), image.getHeight());
		NativeImageBackedTexture texture = smooth ? new AnimatedCapeAsset.SmoothTexture(() -> label, image) : new NativeImageBackedTexture(() -> label, image);
		MinecraftClient.getInstance().getTextureManager().registerTexture(identifier, texture);
		// never re-uploaded: the RAM copy goes once the caller is done with the image (it may still paint the elytra from it)
		net.veloclient.velo.client.util.TextureMemory.dropPixelsLater(texture);
		TEXTURE_CACHE.put(definitionId, identifier);
		return identifier;
	}

	/** Reads one zip entry's full bytes into memory - used for {@code frames.gif}, which {@link GifDecoder} needs as a plain {@link InputStream}, not a {@link net.minecraft.client.texture.NativeImage}. */
	private static InputStream openBundleEntry(CapeDefinition definition, String entryName) {
		try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(definition.bundleFile()))) {
			ZipEntry entry;
			while ((entry = zip.getNextEntry()) != null) {
				if (entry.getName().equals(entryName)) {
					return new java.io.ByteArrayInputStream(zip.readAllBytes());
				}
			}
		} catch (IOException e) {
			throw new RuntimeException("Failed to read \"" + entryName + "\" from " + definition.bundleFile(), e);
		}
		throw new RuntimeException("Missing \"" + entryName + "\" in " + definition.bundleFile());
	}

	/** Lazily loads and registers the cape's bundled elytra texture, if it has one ({@link CapeDefinition#hasElytraTexture()}). */
	public static Optional<Identifier> elytraTextureIdentifier(CapeDefinition definition) {
		if (!definition.hasElytraTexture()) {
			return composedElytra(definition);
		}
		return Optional.of(ELYTRA_TEXTURE_CACHE.computeIfAbsent(definition.id(),
				id -> registerFromBundle(definition, "elytra.png", "cape_elytra_" + id.replace('-', '_'))
						.orElseThrow(() -> new RuntimeException("Failed to load elytra texture for " + definition.id()))));
	}

	/** Elytra textures painted from a cape's own art, for capes that bring no elytra texture of their own (see {@link ElytraArt}). */
	private static final Map<String, Identifier> COMPOSED_ELYTRA = new LinkedHashMap<>();

	private static Optional<Identifier> composedElytra(CapeDefinition definition) {
		var animated = AnimatedCapeAsset.existing(definition.id());
		if (animated != null) {
			return Optional.of(animated.elytraIdentifier());
		}
		if (COMPOSED_ELYTRA.containsKey(definition.id())) {
			return Optional.ofNullable(COMPOSED_ELYTRA.get(definition.id()));
		}
		if (definition.animated()) {
			// Loads in the background; the elytra gets its art once that's done.
			try {
				textureIfReady(definition);
			} catch (RuntimeException ignored) {
				// no art yet
			}
			return Optional.empty();
		}
		if (definition.bundleFile() == null || !Files.isRegularFile(definition.bundleFile())) {
			return Optional.empty();
		}
		try (InputStream in = openBundleEntry(definition, "texture.png")) {
			NativeImage cape = NativeImage.read(in);
			try {
				return Optional.of(registerComposedElytra(definition.id(), cape));
			} finally {
				cape.close();
			}
		} catch (IOException | RuntimeException e) {
			COMPOSED_ELYTRA.put(definition.id(), null);
			return Optional.empty();
		}
	}

	/** Another player's static cape: its elytra texture too (best effort). Render thread. */
	public static void composeElytraFor(String definitionId, NativeImage cape) {
		try {
			registerComposedElytra(definitionId, cape);
		} catch (RuntimeException e) {
			// The elytra just stays vanilla.
		}
	}

	/** Paints and registers the elytra texture for a (static) cape image. Render thread. */
	static Identifier registerComposedElytra(String definitionId, NativeImage cape) {
		NativeImage out = new NativeImage(ElytraArt.WIDTH, ElytraArt.HEIGHT, true);
		ElytraArt.compose(cape, out);
		Identifier identifier = Identifier.of("velo-client", "elytra_" + definitionId.replace('-', '_'));
		NativeImageBackedTexture elytra = new NativeImageBackedTexture(() -> "elytra " + definitionId, out);
		MinecraftClient.getInstance().getTextureManager().registerTexture(identifier, elytra);
		net.veloclient.velo.client.util.TextureMemory.dropPixelsLater(elytra);
		COMPOSED_ELYTRA.put(definitionId, identifier);
		return identifier;
	}

	private static Optional<Identifier> registerFromBundle(CapeDefinition definition, String entryName, String texturePath) {
		Identifier identifier = Identifier.of("velo-client", texturePath);
		try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(definition.bundleFile()))) {
			ZipEntry entry;
			while ((entry = zip.getNextEntry()) != null) {
				if (entry.getName().equals(entryName)) {
					NativeImage image = NativeImage.read(zip);
					noteTextureSize(identifier, image.getWidth(), image.getHeight());
					NativeImageBackedTexture bundled = new NativeImageBackedTexture(() -> definition.name(), image);
					MinecraftClient.getInstance().getTextureManager().registerTexture(identifier, bundled);
					net.veloclient.velo.client.util.TextureMemory.dropPixelsLater(bundled);
					return Optional.of(identifier);
				}
			}
		} catch (IOException e) {
			throw new RuntimeException("Failed to load texture \"" + entryName + "\" for " + definition.id(), e);
		}
		return Optional.empty();
	}

	private static Optional<CapeDefinition> readBundleMetadata(Path bundleFile) {
		Meta meta = null;
		CapePhysicsPreset preset = CapePhysicsPreset.defaults();
		boolean hasElytra = false;
		boolean animated = false;
		// The zip's directory, not a stream: frames.gif comes first in Store bundles (up to 9 MB), and streaming inflated
		// every whole GIF just to reach meta.json - 54 cloaks = 228 MB unpacked on the render thread at every start
		// (profiled 2026-11-24). Only the two small JSON files are read now.
		try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(bundleFile.toFile())) {
			ZipEntry metaEntry = zip.getEntry("meta.json");
			if (metaEntry != null) {
				try (var in = new java.io.InputStreamReader(zip.getInputStream(metaEntry), StandardCharsets.UTF_8)) {
					meta = GSON.fromJson(in, Meta.class);
				}
			}
			ZipEntry physicsEntry = zip.getEntry("physics.json");
			if (physicsEntry != null) {
				try (var in = new java.io.InputStreamReader(zip.getInputStream(physicsEntry), StandardCharsets.UTF_8)) {
					CapePhysicsPreset read = GSON.fromJson(in, CapePhysicsPreset.class);
					if (read != null) {
						preset = read;
					}
				}
			}
			hasElytra = zip.getEntry("elytra.png") != null;
			animated = zip.getEntry("frames.gif") != null;
		} catch (IOException | RuntimeException e) {
			return Optional.empty();
		}
		if (meta == null) {
			return Optional.empty();
		}
		if (animated && meta.sourceItemId() == null && !meta.custom()) {
			// Animated capes come from the Velo Store (which records the item) or a Velo+ member's own GIF import;
			// anything else is a hand-made bundle. (Other players only ever see a custom one while its owner is Velo+.)
			return Optional.empty();
		}
		return Optional.of(new CapeDefinition(meta.id(), meta.name(), bundleFile, preset, hasElytra, animated, meta.sourceItemId()));
	}

	private static String sanitize(String name) {
		return name.toLowerCase().replaceAll("[^a-z0-9_-]+", "-");
	}

	// sourceItemId is absent from meta.json written before this field existed
	// - Gson leaves it null rather than failing to parse, so old bundles just
	// come back as "not a Store cloak" (accurate: they predate Store capes
	// tracking provenance at all).
	private record Meta(String id, String name, String sourceItemId, boolean custom) {
		Meta(String id, String name, String sourceItemId) {
			this(id, name, sourceItemId, false);
		}
	}

	private record EquipState(String equippedCapeId) {
	}
}
