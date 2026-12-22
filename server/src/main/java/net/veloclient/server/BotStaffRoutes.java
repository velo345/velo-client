package net.veloclient.server;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import net.veloclient.server.store.StoreService;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The Discord bot's staff commands ({@code /staff ...}). The bot checks the member's staff role on Discord (helper,
 * mod, admin) before it calls these, and logs every action in its staff log channel; the server records each change in
 * the moderation log as well. All need {@code X-Velo-Admin-Token}.
 * <ul>
 * <li>{@code /v1/admin/bot/profile} - a player by Discord id or Minecraft name/UUID: link, Velo+, coins, cosmetics, ban...</li>
 * <li>{@code /v1/admin/bot/ban}, {@code /v1/admin/bot/unban}</li>
 * <li>{@code /v1/admin/bot/refund} - coins, a cosmetic, Velo+ days or the OG badge (give or take back)</li>
 * <li>{@code /v1/admin/bot/report} - the player's newest bug / crash report in full (specs, mods, log)</li>
 * </ul>
 */
final class BotStaffRoutes {

	private BotStaffRoutes() {
	}

	/** Who pressed the button on Discord - for the logs. */
	private record By(String discordId, String name, String level) {
		String label() {
			return (name == null ? "?" : name) + " (discord " + (discordId == null ? "?" : discordId) + ", " + level + ")";
		}
	}

	private record ProfileRequest(String discordId, String target) {
	}

	private record BanRequest(String discordId, String target, List<String> services, int days, String reason, By by) {
	}

	private record RefundRequest(String discordId, String target, String type, String value, boolean revoke, String note, By by) {
	}

	private record ReportRequest(String discordId, String target, boolean includeCrashes) {
	}

	@FunctionalInterface
	private interface Handler {
		void handle(HttpExchange exchange) throws Exception;
	}

	static void register(HttpServer server, SessionRegistry registry, StaffService staff, SocialService social, CapeStore capes, StoreService store,
			DiscordLinks links, ModerationService moderation, OgBadge og, OgBadge creators, java.util.Map<String, OgBadge> partners, ReportService reports, String adminToken) {
		java.util.function.Function<String, String> levelOf = uuid -> store.isOwner(uuid, social.usernameOf(uuid)) ? StaffService.MANAGER : staff.level(uuid);

		post(server, adminToken, "/v1/admin/bot/profile", ex -> {
			ProfileRequest r = JsonHttp.readBody(ex, ProfileRequest.class);
			SocialService.PlayerRef ref = resolve(r.discordId(), r.target(), links, social);
			JsonHttp.writeJson(ex, 200, profile(ref, staff, social, capes, store, links, og, levelOf));
		});

		post(server, adminToken, "/v1/admin/bot/ban", ex -> {
			BanRequest r = JsonHttp.readBody(ex, BanRequest.class);
			SocialService.PlayerRef ref = resolve(r.discordId(), r.target(), links, social);
			if (staff.isStaff(ref.uuid()) || StaffService.rank(levelOf.apply(ref.uuid())) > 0) {
				throw new SocialService.SocialException(403, "Staff can't be banned - remove their staff role first");
			}
			List<String> services = new ArrayList<>();
			for (String s : r.services() == null ? List.<String>of() : r.services()) {
				if (StaffService.SERVICES.contains(s)) {
					services.add(s);
				}
			}
			if (services.isEmpty()) {
				throw new SocialService.SocialException(400, "Pick at least one service: " + String.join(", ", StaffService.SERVICES));
			}
			if (r.days() < 0 || r.days() > 3650) {
				throw new SocialService.SocialException(400, "Days must be 0 (until lifted) to 3650");
			}
			By by = by(r.by());
			String reason = r.reason() == null || r.reason().isBlank() ? "No reason given" : r.reason().strip();
			staff.setBan(ref.uuid(), services, r.days(), reason, "discord:" + by.name());
			if (services.contains("network")) {
				registry.endSessionsOf(ref.uuid());
			}
			moderation.log(by.name() + " (Discord)", "banned " + String.join("/", services) + (r.days() == 0 ? " permanently" : " for " + r.days() + "d"),
					ref.username(), reason);
			JsonHttp.writeJson(ex, 200, profile(ref, staff, social, capes, store, links, og, levelOf));
		});

		post(server, adminToken, "/v1/admin/bot/unban", ex -> {
			BanRequest r = JsonHttp.readBody(ex, BanRequest.class);
			SocialService.PlayerRef ref = resolve(r.discordId(), r.target(), links, social);
			if (!staff.lift(ref.uuid())) {
				throw new SocialService.SocialException(404, ref.username() + " isn't banned");
			}
			moderation.log(by(r.by()).name() + " (Discord)", "lifted the ban of", ref.username(), r.reason());
			JsonHttp.writeJson(ex, 200, profile(ref, staff, social, capes, store, links, og, levelOf));
		});

		post(server, adminToken, "/v1/admin/bot/refund", ex -> {
			RefundRequest r = JsonHttp.readBody(ex, RefundRequest.class);
			SocialService.PlayerRef ref = resolve(r.discordId(), r.target(), links, social);
			By by = by(r.by());
			String actor = "discord:" + by.name() + "/" + by.discordId();
			String note = r.note() == null || r.note().isBlank() ? "Discord refund" : r.note().strip();
			String done;
			var db = store.database();
			switch (r.type() == null ? "" : r.type()) {
				case "coins" -> {
					int amount = parse(r.value(), 1, 10_000_000, "Coins must be 1 to 10,000,000");
					int delta = r.revoke() ? -amount : amount;
					db.touchWallet(ref.uuid(), ref.username());
					if (delta < 0 && db.balance(ref.uuid()) + delta < 0) {
						throw new SocialService.SocialException(400, ref.username() + " only has " + db.balance(ref.uuid()) + " coins");
					}
					db.adjust(ref.uuid(), delta, delta > 0 ? "admin_grant" : "admin_take", note, actor);
					done = (delta > 0 ? "gave " : "took ") + amount + " coins";
				}
				case "item" -> {
					String item = r.value() == null ? "" : r.value().strip();
					if (!store.knownItem(item)) {
						throw new SocialService.SocialException(404, "Unknown cosmetic " + item);
					}
					db.touchWallet(ref.uuid(), ref.username());
					boolean changed = r.revoke() ? db.revokeItem(ref.uuid(), item, actor) : db.grantItem(ref.uuid(), item, actor);
					if (!changed) {
						throw new SocialService.SocialException(409, ref.username() + (r.revoke() ? " doesn't own " : " already owns ") + item);
					}
					done = (r.revoke() ? "took back cosmetic " : "gave cosmetic ") + item;
				}
				case "plus" -> {
					if (r.revoke()) {
						store.endPlus(ref.uuid());
						done = "ended Velo+";
					} else {
						int days = parse(r.value(), 1, 3650, "Days must be 1 to 3650");
						store.grantPlus(ref.uuid(), ref.username(), days, "discord-refund", null, note);
						done = "gave " + days + " days of Velo+";
					}
				}
				case "og" -> {
					if (og == null) {
						throw new SocialService.SocialException(503, "The OG badge isn't available on this server");
					}
					if (!og.setGranted(ref.uuid(), !r.revoke())) {
						throw new SocialService.SocialException(409, r.revoke() ? ref.username() + " has no hand-given OG badge"
								: ref.username() + " already has the OG badge from staff");
					}
					done = r.revoke() ? "took back the OG badge" : "gave the OG badge";
				}
				case "creator" -> {
					if (creators == null) {
						throw new SocialService.SocialException(503, "The creator badge isn't available on this server");
					}
					if (!creators.setGranted(ref.uuid(), !r.revoke())) {
						throw new SocialService.SocialException(409, r.revoke() ? ref.username() + " has no creator badge"
								: ref.username() + " already has the creator badge");
					}
					done = r.revoke() ? "took back the creator badge" : "gave the creator badge";
				}
				case "luckysmp", "mythicempire" -> {
					OgBadge partner = partners.get(r.type());
					if (partner == null) {
						throw new SocialService.SocialException(503, "Partner badges aren't available on this server");
					}
					if (!partner.setGranted(ref.uuid(), !r.revoke())) {
						throw new SocialService.SocialException(409, r.revoke() ? ref.username() + " has no such partner badge"
								: ref.username() + " already has that partner badge");
					}
					done = (r.revoke() ? "took back the " : "gave the ") + r.type() + " partner badge";
				}
				default -> throw new SocialService.SocialException(400, "type must be coins, item, plus, og, creator, luckysmp or mythicempire");
			}
			moderation.log(by.name() + " (Discord)", "refund: " + done + " to", ref.username(), note);
			Map<String, Object> out = new LinkedHashMap<>(profile(ref, staff, social, capes, store, links, og, levelOf));
			out.put("done", done);
			JsonHttp.writeJson(ex, 200, out);
		});

		post(server, adminToken, "/v1/admin/bot/report", ex -> {
			ReportRequest r = JsonHttp.readBody(ex, ReportRequest.class);
			SocialService.PlayerRef ref = resolve(r.discordId(), r.target(), links, social);
			String key = ref.uuid().replace("-", "").toLowerCase(java.util.Locale.ROOT);
			ReportService.Summary newest = null;
			int count = 0;
			for (ReportService.Summary s : reports.list()) {   // newest first
				if (s.uuid() == null || !s.uuid().replace("-", "").toLowerCase(java.util.Locale.ROOT).equals(key) || (s.auto() && !r.includeCrashes())) {
					continue;
				}
				count++;
				if (newest == null) {
					newest = s;
				}
			}
			if (newest == null) {
				throw new SocialService.SocialException(404, ref.username() + " hasn't sent a bug report" + (r.includeCrashes() ? " or crash report" : ""));
			}
			Map<String, Object> out = new LinkedHashMap<>();
			out.put("uuid", ref.uuid());
			out.put("username", ref.username());
			out.put("total", count);
			out.put("report", reports.get(newest.id()));
			JsonHttp.writeJson(ex, 200, out);
		});
	}

	private static By by(By by) {
		return by == null ? new By(null, "unknown", "?") : by;
	}

	private static int parse(String value, int min, int max, String message) throws SocialService.SocialException {
		try {
			int n = Integer.parseInt(value == null ? "" : value.strip());
			if (n >= min && n <= max) {
				return n;
			}
		} catch (NumberFormatException ignored) {
		}
		throw new SocialService.SocialException(400, message);
	}

	/** The player behind a Discord account (must be linked) or a Minecraft name / UUID. */
	private static SocialService.PlayerRef resolve(String discordId, String target, DiscordLinks links, SocialService social) throws SocialService.SocialException {
		if (discordId != null && !discordId.isBlank()) {
			DiscordLinks.Link link = links.byDiscordId(discordId.strip());
			if (link == null) {
				throw new SocialService.SocialException(404, "That Discord account isn't linked to a Minecraft account");
			}
			return new SocialService.PlayerRef(link.uuid(), social.usernameOf(link.uuid()) != null ? social.usernameOf(link.uuid()) : link.username());
		}
		return social.resolvePlayer(target);
	}

	private static Map<String, Object> profile(SocialService.PlayerRef ref, StaffService staff, SocialService social, CapeStore capes, StoreService store,
			DiscordLinks links, OgBadge og, java.util.function.Function<String, String> levelOf) throws Exception {
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("uuid", ref.uuid());
		out.put("username", ref.username());
		DiscordLinks.Link link = links.byUuid(ref.uuid());
		if (link != null) {
			Map<String, Object> d = new LinkedHashMap<>();
			d.put("id", link.discordId());
			d.put("name", link.discordName());
			d.put("linkedAt", link.linkedAt());
			out.put("discord", d);
		}
		out.put("level", levelOf.apply(ref.uuid()));
		SocialService.Activity activity = social.activityOf(ref.uuid());
		out.put("online", activity != null);
		out.put("activity", activity);
		out.put("plus", store.isPlus(ref.uuid()));
		out.put("plusUntil", store.plusUntil(ref.uuid()));
		var db = store.database();
		out.put("balance", db.balance(ref.uuid()));
		out.put("owned", db.ownedItems(ref.uuid()));
		out.put("ledger", db.ledger(ref.uuid(), 8));
		out.put("customCape", capes.hashFor(ref.uuid(), true) != null);
		out.put("ban", staff.ban(ref.uuid()));
		out.put("reportsAgainst", staff.reportsAgainst(ref.uuid()));
		if (og != null) {
			Map<String, Object> o = new LinkedHashMap<>();
			o.put("eligible", og.eligible(ref.uuid()));
			o.put("earned", og.earned(ref.uuid()));
			o.put("granted", og.grantedByStaff(ref.uuid()));
			out.put("og", o);
		}
		return out;
	}

	private static void post(HttpServer server, String adminToken, String path, Handler handler) {
		server.createContext(path, exchange -> VeloServerApp.handle(exchange, "POST", ex -> {
			String header = ex.getRequestHeaders().getFirst("X-Velo-Admin-Token");
			if (adminToken == null || header == null || !java.security.MessageDigest.isEqual(
					adminToken.getBytes(java.nio.charset.StandardCharsets.UTF_8), header.getBytes(java.nio.charset.StandardCharsets.UTF_8))) {
				JsonHttp.writeError(ex, 403, "Forbidden");
				return;
			}
			handler.handle(ex);
		}));
	}
}
