package net.veloclient.velo.client.cosmetics;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;
import net.veloclient.velo.client.VeloClient;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Art that isn't in the mod jar any more (wings, pets, emotes, the title panorama, skyboxes - tools/assets/remote_assets.py):
 * the jar only carries {@code remote-assets.json} (path -> sha256, the store item it belongs to). Files come from the Velo
 * server ({@code /v1/assets/file}, see {@link CosmeticsCatalog#file}) into the cache the launcher shares, and stay there:
 * offline, whatever is cached is used. Everything here answers null while a file is still on its way - ask again next frame.
 * Paths are as under {@code assets/velo-client/} ("textures/gui/title/pano_duel.png"); a file still in the jar (dev
 * checkouts, anything not moved) is used as it is.
 */
public final class RemoteAssets {

	private RemoteAssets() {
	}

	private record Entry(String sha256, String item) {
	}

	private static volatile Map<String, Entry> manifest;
	/** Textures registered from downloads: id -> the cache file they were read from (a preview is replaced by the file). */
	private static final Map<Identifier, String> REGISTERED = new ConcurrentHashMap<>();
	private static final Map<Identifier, Long> FAILED = new ConcurrentHashMap<>();

	private static Map<String, Entry> manifest() {
		Map<String, Entry> m = manifest;
		if (m != null) {
			return m;
		}
		Map<String, Entry> out = new ConcurrentHashMap<>();
		try (InputStream in = RemoteAssets.class.getResourceAsStream("/assets/velo-client/remote-assets.json")) {
			if (in != null) {
				JsonObject json = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
				for (Map.Entry<String, JsonElement> e : json.entrySet()) {
					JsonObject o = e.getValue().getAsJsonObject();
					out.put(e.getKey(), new Entry(o.get("sha256").getAsString(), o.has("item") ? o.get("item").getAsString() : null));
				}
			}
		} catch (Exception e) {
			VeloClient.LOGGER.warn("Couldn't read the remote assets manifest", e);
		}
		manifest = out;
		return out;
	}

	private static String clean(String path) {
		String p = path.startsWith("/") ? path.substring(1) : path;
		return p.startsWith("assets/velo-client/") ? p.substring("assets/velo-client/".length()) : p;
	}

	/** Whether the path is a remote asset (not in the jar). */
	public static boolean remote(String path) {
		return manifest().containsKey(clean(path));
	}

	/** The store item a remote asset belongs to (null: public art or not remote). */
	public static String item(String path) {
		Entry e = manifest().get(clean(path));
		return e == null ? null : e.item();
	}

	/** The downloaded file of a remote asset, or null (downloading - ask again; or not a remote asset). */
	public static Path file(String path) {
		Entry e = manifest().get(clean(path));
		return e == null ? null : CosmeticsCatalog.file(e.sha256());
	}

	/** Opens {@code assets/velo-client/<path>}: the jar's copy, else the downloaded one; null while it's on its way. */
	public static InputStream open(String path) {
		String p = clean(path);
		InputStream jar = RemoteAssets.class.getResourceAsStream("/assets/velo-client/" + p);
		if (jar != null) {
			return jar;
		}
		Path file = file(p);
		try {
			return file == null ? null : Files.newInputStream(file);
		} catch (java.io.IOException e) {
			return null;
		}
	}

	/**
	 * A texture the code knows by its usual id ({@code velo-client:textures/...}): registered under that very id from the
	 * download, so every existing use draws it. Returns the id when it can be drawn, null while it's on its way (draw a
	 * placeholder or nothing). Textures still in the jar come back at once. {@code smooth}: sampled bilinearly. A cosmetic
	 * you don't own shows as the server's small watermarked picture until you do. Render thread.
	 */
	public static Identifier texture(Identifier id, boolean smooth) {
		if (id == null || !"velo-client".equals(id.getNamespace())) {
			return id;
		}
		Entry e = manifest().get(id.getPath());
		if (e == null) {
			return id;
		}
		Path file = CosmeticsCatalog.file(e.sha256(), true);
		String known = REGISTERED.get(id);
		if (file == null) {
			return known != null ? id : null;
		}
		String name = file.getFileName().toString();
		if (name.equals(known)) {
			return id;
		}
		Long failed = FAILED.get(id);
		if (failed != null && System.currentTimeMillis() - failed < 15_000) {
			return known != null ? id : null;
		}
		try {
			NativeImage image = AsyncLoad.poll("remote:" + name, () -> {
				try (InputStream in = Files.newInputStream(file)) {
					return NativeImage.read(in);
				}
			});
			if (image == null) {
				return known != null ? id : null;
			}
			String label = "velo remote " + id.getPath();
			NativeImageBackedTexture texture = smooth ? new AnimatedCapeAsset.SmoothTexture(() -> label, image) : new NativeImageBackedTexture(() -> label, image);
			MinecraftClient.getInstance().getTextureManager().registerTexture(id, texture);
			net.veloclient.velo.client.util.TextureMemory.dropPixelsLater(texture);
			REGISTERED.put(id, name);
			return id;
		} catch (Exception ex) {
			FAILED.put(id, System.currentTimeMillis());
			VeloClient.LOGGER.warn("Couldn't load {}", id, ex);
			return known != null ? id : null;
		}
	}

	/** {@link #texture(Identifier, boolean)} for a path under {@code assets/velo-client/}. */
	public static Identifier texture(String path, boolean smooth) {
		return texture(Identifier.of("velo-client", clean(path)), smooth);
	}

	/** Starts downloading every file of a store item (yours, worn or about to be shown). */
	public static void prefetchItem(String itemId) {
		if (itemId == null) {
			return;
		}
		boolean owned = net.veloclient.velo.client.network.StoreClient.owns(itemId);
		manifest().forEach((path, e) -> {
			if (itemId.equals(e.item())) {
				if (owned) {
					CosmeticsCatalog.dropPreview(e.sha256());
				}
				CosmeticsCatalog.file(e.sha256());
			}
		});
	}

	/** Starts downloading the files of every item you own (wings, pets, emotes - also those not in the server's catalog). */
	public static void prefetchOwned() {
		java.util.Set<String> items = new java.util.HashSet<>();
		manifest().values().forEach(e -> {
			if (e.item() != null) {
				items.add(e.item());
			}
		});
		for (String item : items) {
			if (net.veloclient.velo.client.network.StoreClient.owns(item)) {
				prefetchItem(item);
			}
		}
	}

	/** Starts downloading the public files under a folder (e.g. "textures/gui/title/"). */
	public static void prefetchPublic(String prefix) {
		manifest().forEach((path, e) -> {
			if (e.item() == null && path.startsWith(prefix)) {
				CosmeticsCatalog.file(e.sha256());
			}
		});
	}
}
