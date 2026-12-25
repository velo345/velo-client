package net.veloclient.server;

import com.sun.net.httpserver.HttpServer;
import net.veloclient.server.store.CosmeticsService;
import net.veloclient.server.store.StoreService;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * The art the game and the launcher fetch instead of carrying it (tools/assets/remote_assets.py, catalog item files):
 * <ul>
 * <li>{@code GET /v1/assets/file/<sha256>} - public art (title panorama, skyboxes, store previews) to anyone; a cosmetic's
 * art with a session ({@code Authorization: Bearer}) when you own it, when some online player wears it (rate-limited) or
 * for the server owner / staff. Anyone else gets a small watermarked picture of an image ({@code X-Velo-Preview: 1},
 * never the file's own bytes) and the full model only of items on sale (the store has to show them).</li>
 * <li>{@code GET /v1/assets/index} - the hashes the server can serve (release check: every file a jar's manifest names).</li>
 * </ul>
 */
final class AssetRoutes {

	private AssetRoutes() {
	}

	private static final RateLimiter SEEN_LIMIT = new RateLimiter();
	private static final RateLimiter.Window[] SEEN_WINDOWS = {new RateLimiter.Window(120, 60_000L), new RateLimiter.Window(1500, 3_600_000L)};
	/** Watermarked previews by sha256 (small PNGs). */
	private static final Map<String, byte[]> PREVIEWS = java.util.Collections.synchronizedMap(new LinkedHashMap<>(64, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<String, byte[]> eldest) {
			return size() > 400;
		}
	});

	/** What online players wear, as store item ids; recomputed at most every 5 s. */
	private static volatile Set<String> worn = Set.of();
	private static volatile long wornAt;

	static void register(HttpServer server, SessionRegistry registry, StoreService store, StaffService staff, CosmeticsService cosmetics) {
		server.createContext("/v1/assets/index", ex -> VeloServerApp.handle(ex, "GET", e -> JsonHttp.writeJson(e, 200, Map.of("sha256", cosmetics.knownFiles()))));
		server.createContext("/v1/assets/file/", ex -> VeloServerApp.handle(ex, "GET", e -> {
			String sha = e.getRequestURI().getPath().substring("/v1/assets/file/".length());
			CosmeticsService.FileAccess access = sha.matches("[0-9a-f]{64}") ? cosmetics.access(sha) : null;
			CosmeticsService.FileRef file = access == null ? null : cosmetics.fileRef(sha);
			if (file == null) {
				JsonHttp.writeError(e, 404, "No such file");
				return;
			}
			if (access.isPublic()) {
				JsonHttp.writeFile(e, file.path(), file.size(), file.contentType(), sha, "public, max-age=31536000, immutable");
				return;
			}
			SessionRegistry.Session session = registry.session(JsonHttp.bearerToken(e));
			if (session == null) {
				JsonHttp.writeError(e, 401, "Sign in to load cosmetics");
				return;
			}
			Set<String> owned = new HashSet<>(store.wallet(session.uuid(), session.username()).owned());
			boolean full = store.isOwner(session.uuid(), session.username()) || staff != null && staff.isStaff(session.uuid())
					|| access.items().stream().anyMatch(owned::contains);
			if (!full && access.items().stream().anyMatch(worn(registry)::contains)) {
				long wait = SEEN_LIMIT.tryAcquire(session.uuid(), "asset", SEEN_WINDOWS);
				if (wait > 0) {
					e.getResponseHeaders().set("Retry-After", String.valueOf(Math.max(1, wait / 1000)));
					JsonHttp.writeError(e, 429, "Too many cosmetics at once - try again shortly");
					return;
				}
				full = true;
			}
			if (full) {
				JsonHttp.writeFile(e, file.path(), file.size(), file.contentType(), sha, "private, max-age=31536000, immutable");
				return;
			}
			if (file.contentType().startsWith("image/")) {
				// a GIF (cloak art) stays a GIF - one still frame - so the client's cloak decoder can show the try-on
				boolean gif = file.contentType().equals("image/gif");
				byte[] preview = preview(sha, cosmetics, gif);
				if (preview != null) {
					e.getResponseHeaders().set("X-Velo-Preview", "1");
					e.getResponseHeaders().set("Content-Type", gif ? "image/gif" : "image/png");
					e.getResponseHeaders().set("Cache-Control", "private, max-age=300");
					e.sendResponseHeaders(200, preview.length);
					try (var out = e.getResponseBody()) {
						out.write(preview);
					}
					return;
				}
			} else if (access.inStore()) {
				// a model of something on sale: the store draws it (with the low-res picture above)
				JsonHttp.writeFile(e, file.path(), file.size(), file.contentType(), sha, "private, max-age=31536000, immutable");
				return;
			}
			JsonHttp.writeError(e, 403, "You don't own this cosmetic");
		}));
	}

	/** Store item ids worn by online players right now (wings, aura, cape, bodywear, pet, shield, the emote being played). */
	static Set<String> worn(SessionRegistry registry) {
		long now = System.currentTimeMillis();
		if (now - wornAt < 5000) {
			return worn;
		}
		Set<String> out = new HashSet<>();
		for (SessionRegistry.OnlineUser user : registry.onlineUsers()) {
			add(out, "wings_", user.wingsId());
			add(out, "aura_", user.auraId());
			add(out, "pet_", user.pet());
			add(out, "shield_", user.shield());
			add(out, "emote_", user.emote());
			if (user.capeId() != null) {
				out.add(user.capeId());
			}
			if (user.wear() != null) {
				for (String part : user.wear().split(",")) {
					add(out, "wear_", part.split(":")[0]);
				}
			}
		}
		worn = Set.copyOf(out);
		wornAt = now;
		return worn;
	}

	private static void add(Set<String> out, String prefix, String value) {
		if (value == null || value.isBlank()) {
			return;
		}
		String id = value.split(";")[0].trim();
		out.add(id.startsWith(prefix) ? id : prefix + id);
	}

	/** A quarter-size (at most 128 px) copy with diagonal watermark stripes, or null when the image can't be read. */
	static byte[] preview(String sha, CosmeticsService cosmetics, boolean gif) {
		byte[] cached = PREVIEWS.get(sha);
		if (cached != null) {
			return cached;
		}
		// one decode at a time: a big picture is tens of MB of heap while it's read (the server has run out of memory before)
		synchronized (DECODE) {
			cached = PREVIEWS.get(sha);
			if (cached != null) {
				return cached;
			}
			return makePreview(sha, cosmetics, gif);
		}
	}

	private static final Object DECODE = new Object();

	private static byte[] makePreview(String sha, CosmeticsService cosmetics, boolean gif) {
		try {
			byte[] bytes = cosmetics.file(sha);
			BufferedImage source = bytes == null ? null : javax.imageio.ImageIO.read(new ByteArrayInputStream(bytes));
			if (source == null) {
				return null;
			}
			double scale = Math.min(0.25, 128.0 / Math.max(source.getWidth(), source.getHeight()));
			int w = Math.max(1, (int) Math.round(source.getWidth() * scale));
			int h = Math.max(1, (int) Math.round(source.getHeight() * scale));
			BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
			Graphics2D g = out.createGraphics();
			g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
			g.drawImage(source, 0, 0, w, h, null);
			// stripes only over painted pixels: a transparent texture stays transparent where it was
			g.setComposite(java.awt.AlphaComposite.SrcAtop);
			g.setColor(new Color(255, 255, 255, 70));
			int step = Math.max(4, Math.max(w, h) / 8);
			g.setStroke(new java.awt.BasicStroke(Math.max(1, step / 4f)));
			for (int d = -h; d < w; d += step) {
				g.drawLine(d, h, d + h, 0);
			}
			g.dispose();
			ByteArrayOutputStream png = new ByteArrayOutputStream();
			if (!gif || !javax.imageio.ImageIO.write(out, "gif", png)) {
				png.reset();
				javax.imageio.ImageIO.write(out, "png", png);
			}
			byte[] result = png.toByteArray();
			PREVIEWS.put(sha, result);
			return result;
		} catch (Exception e) {
			return null;
		}
	}
}
