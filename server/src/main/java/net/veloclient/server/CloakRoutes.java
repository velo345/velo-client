package net.veloclient.server;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import net.veloclient.server.store.StoreService;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The Locker's cloak tabs: your uploads (with their review state) and the Community gallery.
 *
 * <ul>
 *   <li>{@code POST /v1/cape/upload?name=&library=1&shared=0|1} (raw PNG/GIF, bearer) - adds to your uploads; without
 *       {@code library=1} it's also the cloak you show (what 1.6 clients do when they wear an own cloak).</li>
 *   <li>{@code GET /v1/cloaks/mine}, {@code POST /v1/cloaks/rename|share|delete} {hash, name|shared}</li>
 *   <li>{@code GET /v1/cloaks/community?sort=new|popular&q=&offset=&limit=} - approved + shared uploads only (no sign-in
 *       needed, IP rate-limited).</li>
 *   <li>{@code POST /v1/cloaks/report} {hash, reason}</li>
 *   <li>{@code GET /v1/cape/thumb/<hash>} - a small front still for grids.</li>
 *   <li>Staff: {@code GET /v1/staff/cloaks?filter=pending|reported|approved|rejected|animated|all},
 *       {@code POST /v1/staff/cloaks/review} {uuid, hash, action: approve|reject|dismiss|takedown, reason}.</li>
 * </ul>
 *
 * Wearing a Community cloak is a heartbeat with its {@code custom:<hash>} (see {@link CloakUploads#mayWear}).
 */
final class CloakRoutes {

	private CloakRoutes() {
	}

	private static final RateLimiter LIMITS = new RateLimiter();

	private record HashRequest(String hash) {
	}

	private record RenameRequest(String hash, String name) {
	}

	private record ShareRequest(String hash, boolean shared) {
	}

	private record ReportRequest(String hash, String reason) {
	}

	private record Review(String uuid, String hash, String action, String reason) {
	}

	static Map<String, Object> view(CloakUploads.Upload u) {
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("hash", u.hash);
		out.put("capeId", CapeStore.CUSTOM_PREFIX + u.hash);
		out.put("source", u.source);
		out.put("name", u.name);
		out.put("animated", u.animated());
		out.put("status", u.status);
		out.put("reason", u.reason);
		out.put("shared", u.shared);
		out.put("worn", u.wearers.size());
		out.put("at", u.at);
		return out;
	}

	/** The upload route (replaces the one-cloak-per-account handler; old clients send no query and keep working). */
	static void upload(HttpExchange ex, SessionRegistry registry, CapeStore capes, CloakUploads uploads, StoreService store, StaffService staff)
			throws Exception {
		SessionRegistry.Session session = registry.session(JsonHttp.bearerToken(ex));
		if (session == null) {
			JsonHttp.writeError(ex, 401, "Unknown or expired session - re-authenticate");
			return;
		}
		String uuid = session.uuid();
		if (staff != null && staff.banFor(uuid, "capes") != null) {
			JsonHttp.writeError(ex, 403, "You're banned from custom cloaks: " + staff.banFor(uuid, "capes").reason);
			return;
		}
		Map<String, String> query = StoreRoutes.query(ex);
		boolean library = "1".equals(query.get("library"));
		Boolean shared = query.containsKey("shared") ? "1".equals(query.get("shared")) : null;
		byte[] bytes = JsonHttp.readRawBody(ex, CapeStore.MAX_UPLOAD_BYTES);
		String source = CapeStore.sha256(bytes);
		// the same picture again (every start re-checks the library): no new upload, nothing counted
		for (CloakUploads.Upload known : uploads.mine(uuid)) {
			if (source.equals(known.source)) {
				if (!library && !capes.isBanned(known.hash)) {
					capes.assign(uuid, known.stored());
				}
				JsonHttp.writeJson(ex, 200, view(uploads.add(uuid, known.stored(), query.get("name"), null, source)));
				return;
			}
		}
		long wait = LIMITS.tryAcquire(uuid, "upload", new RateLimiter.Window(1, 3_000), new RateLimiter.Window(25, 24 * 3_600_000L));
		if (wait > 0) {
			JsonHttp.writeError(ex, 429, "Too many cloak uploads - try again in " + RateLimiter.describeWait(wait));
			return;
		}
		if (!library) {
			capes.throttle(uuid);
		}
		CapeStore.StoredCape cape = capes.writeNormalized(bytes, store.isPlus(uuid));
		CloakUploads.Upload u;
		try {
			u = uploads.add(uuid, cape, query.get("name"), shared, source);
		} catch (CapeStore.RejectedUpload e) {
			capes.release(cape);
			throw e;
		}
		if (!library) {
			capes.assign(uuid, cape);
		}
		JsonHttp.writeJson(ex, 200, view(u));
	}

	static void register(HttpServer server, SessionRegistry registry, CapeStore capes, CloakUploads uploads, StoreService store,
			SocialService social, ModerationService moderation, StaffService staff) {
		java.util.function.Function<String, String> levelOf = uuid -> store.isOwner(uuid, social.usernameOf(uuid)) ? StaffService.MANAGER : staff.level(uuid);
		SocialRoutes.route(server, registry, "/v1/cloaks/mine", "GET", (ex, me) -> {
			List<Map<String, Object>> list = new ArrayList<>();
			for (CloakUploads.Upload u : uploads.mine(me)) {
				list.add(view(u));
			}
			JsonHttp.writeJson(ex, 200, Map.of("uploads", list, "max", CloakUploads.MAX_PER_ACCOUNT));
		});
		SocialRoutes.route(server, registry, "/v1/cloaks/rename", "POST", (ex, me) -> {
			RenameRequest r = JsonHttp.readBody(ex, RenameRequest.class);
			limit(me, "edit");
			CloakUploads.Upload u = uploads.rename(me, r.hash(), r.name());
			if (u == null) {
				throw new ApiError(404, "No such upload");
			}
			JsonHttp.writeJson(ex, 200, view(u));
		});
		SocialRoutes.route(server, registry, "/v1/cloaks/share", "POST", (ex, me) -> {
			ShareRequest r = JsonHttp.readBody(ex, ShareRequest.class);
			limit(me, "edit");
			CloakUploads.Upload u = uploads.setShared(me, r.hash(), r.shared());
			if (u == null) {
				throw new ApiError(404, "No such upload");
			}
			JsonHttp.writeJson(ex, 200, view(u));
		});
		SocialRoutes.route(server, registry, "/v1/cloaks/delete", "POST", (ex, me) -> {
			HashRequest r = JsonHttp.readBody(ex, HashRequest.class);
			limit(me, "edit");
			JsonHttp.writeJson(ex, 200, Map.of("ok", uploads.delete(me, r.hash())));
		});
		SocialRoutes.route(server, registry, "/v1/cloaks/report", "POST", (ex, me) -> {
			ReportRequest r = JsonHttp.readBody(ex, ReportRequest.class);
			long wait = LIMITS.tryAcquire(me, "report", new RateLimiter.Window(10, 3_600_000), new RateLimiter.Window(30, 24 * 3_600_000L));
			if (wait > 0) {
				throw new ApiError(429, "Too many reports - try again in " + RateLimiter.describeWait(wait));
			}
			boolean added = uploads.report(me, r.hash(), r.reason());
			if (added) {
				moderation.log(social.usernameOf(me), "reported community cloak", r.hash(), r.reason());
			}
			JsonHttp.writeJson(ex, 200, Map.of("ok", true));
		});
		server.createContext("/v1/cloaks/community", exchange -> VeloServerApp.handle(exchange, "GET", ex -> {
			long wait = LIMITS.tryAcquire(WebRoutes.clientIp(ex), "community", new RateLimiter.Window(60, 60_000));
			if (wait > 0) {
				throw new ApiError(429, "Too many requests - try again in " + RateLimiter.describeWait(wait));
			}
			Map<String, String> q = StoreRoutes.query(ex);
			String query = q.getOrDefault("q", "");
			if (query.length() > 40) {
				query = query.substring(0, 40);
			}
			List<CloakUploads.CommunityView> page = uploads.community(q.getOrDefault("sort", "new"), query, parseInt(q.get("offset"), 0),
					parseInt(q.get("limit"), 48), uuid -> {
						String name = social.usernameOf(uuid);
						return name == null || name.equalsIgnoreCase(uuid) ? null : name;   // no bare uuids in the gallery
					}, owner -> staff != null && staff.banFor(owner, "capes") != null);
			ex.getResponseHeaders().set("Cache-Control", "no-store");
			JsonHttp.writeJson(ex, 200, Map.of("cloaks", page, "total", uploads.communityCount()));
		}));
		server.createContext("/v1/cape/thumb/", exchange -> VeloServerApp.handle(exchange, "GET", ex -> {
			String path = ex.getRequestURI().getPath();
			String hash = path.substring(path.lastIndexOf('/') + 1);
			Path thumb = uploads.thumbnail(hash, store::isPlus);
			if (thumb == null) {
				JsonHttp.writeError(ex, 404, "No such cloak");
				return;
			}
			JsonHttp.writeFile(ex, thumb, Files.size(thumb), "image/png", "t" + hash, "public, max-age=31536000, immutable");
		}));

		// ---- staff ----
		SocialRoutes.route(server, registry, "/v1/staff/cloaks", "GET", (ex, me) -> {
			ModerationRoutes.requireTeam(levelOf.apply(me));
			String filter = StoreRoutes.query(ex).getOrDefault("filter", "pending");
			List<Map<String, Object>> list = new ArrayList<>();
			for (CloakUploads.Upload u : uploads.queue(filter)) {
				Map<String, Object> row = view(u);
				row.put("uuid", u.owner);
				row.put("username", social.usernameOf(u.owner));
				row.put("url", "/v1/cape/" + u.hash);
				row.put("thumb", "/v1/cape/thumb/" + u.hash);
				row.put("reviewedBy", u.reviewedBy);
				row.put("reports", u.reporters.size());
				row.put("reportReasons", u.reportReasons);
				row.put("size", Files.exists(capes.file(u.stored())) ? Files.size(capes.file(u.stored())) : -1);
				list.add(row);
			}
			JsonHttp.writeJson(ex, 200, Map.of("cloaks", list, "pending", uploads.count(CloakUploads.PENDING),
					"approved", uploads.count(CloakUploads.APPROVED), "rejected", uploads.count(CloakUploads.REJECTED),
					"reported", uploads.reportedCount(), "total", uploads.size()));
		});
		SocialRoutes.route(server, registry, "/v1/staff/cloaks/review", "POST", (ex, me) -> {
			ModerationRoutes.requireTeam(levelOf.apply(me));
			Review r = JsonHttp.readBody(ex, Review.class);
			String uuid = VeloServerApp.normalizeUuid(r.uuid());
			if (uuid == null || r.hash() == null || !r.hash().matches("[0-9a-f]{64}")) {
				throw new ApiError(400, "uuid and hash are required");
			}
			String by = social.usernameOf(me);
			String action = r.action() == null ? "" : r.action();
			if ("takedown".equals(action)) {
				List<String> owners = uploads.takedown(r.hash());
				moderation.log(by, "took down uploaded cloak", social.usernameOf(uuid) + (owners.size() > 1 ? " +" + (owners.size() - 1) : ""), r.reason());
				JsonHttp.writeJson(ex, 200, Map.of("ok", true));
				return;
			}
			if (!List.of("approve", "reject", "dismiss").contains(action)) {
				throw new ApiError(400, "action must be approve, reject, dismiss or takedown");
			}
			if ("reject".equals(action) && (r.reason() == null || r.reason().isBlank())) {
				throw new ApiError(400, "Give a reason - the player sees it");
			}
			CloakUploads.Upload u = uploads.review(uuid, r.hash(), action, r.reason(), by);
			if (u == null) {
				throw new ApiError(404, "No such upload");
			}
			if ("approve".equals(action)) {
				moderation.markCapeReviewed(u.hash);
			}
			moderation.log(by, action + "d uploaded cloak", social.usernameOf(uuid) + " - " + u.name, r.reason());
			JsonHttp.writeJson(ex, 200, view(u));
		});
	}

	private static void limit(String uuid, String action) throws ApiError {
		long wait = LIMITS.tryAcquire(uuid, action, new RateLimiter.Window(30, 60_000));
		if (wait > 0) {
			throw new ApiError(429, "Too fast - try again in " + RateLimiter.describeWait(wait));
		}
	}

	private static int parseInt(String raw, int fallback) {
		try {
			return raw == null ? fallback : Integer.parseInt(raw);
		} catch (NumberFormatException e) {
			return fallback;
		}
	}
}
