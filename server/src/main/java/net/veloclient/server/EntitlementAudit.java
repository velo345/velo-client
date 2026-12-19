package net.veloclient.server;

import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Who fetched Velo+ proofs and Addons jars from where. An account used from many addresses in a day is the typical sign
 * of a shared proof or account, so it is flagged (logged once a day, listed for the owner) - never blocked automatically,
 * so a member on mobile data or a VPN isn't locked out. Every Addons download and every flag is appended to
 * {@code data/security/entitlements.jsonl}; proof fetches only count addresses (they happen on every start).
 */
final class EntitlementAudit {

	/** Distinct addresses per account per day before it is flagged. */
	static final int FLAG_DISTINCT_IPS = 5;
	private static final long DAY = 24L * 3600 * 1000;

	private final Path log;
	/** uuid -> (address -> last seen). */
	private final Map<String, Map<String, Long>> seen = new ConcurrentHashMap<>();
	/** uuid -> when it was last flagged (once a day is enough). */
	private final Map<String, Long> flagged = new ConcurrentHashMap<>();
	private final Map<String, String> names = new ConcurrentHashMap<>();

	EntitlementAudit(Path dataDir) {
		this.log = dataDir.resolve("security").resolve("entitlements.jsonl");
	}

	/** Counts one fetch; {@code logIt}: also write it to the log (Addons downloads). */
	void record(String uuid, String username, String ip, String action, String detail, boolean logIt) {
		long now = System.currentTimeMillis();
		names.put(uuid, username == null ? "" : username);
		Map<String, Long> ips = seen.computeIfAbsent(uuid, k -> new ConcurrentHashMap<>());
		ips.put(ip == null ? "?" : ip, now);
		ips.values().removeIf(t -> t < now - DAY);
		if (logIt) {
			write(uuid, username, ip, action, detail);
		}
		if (ips.size() >= FLAG_DISTINCT_IPS) {
			Long last = flagged.get(uuid);
			if (last == null || last < now - DAY) {
				flagged.put(uuid, now);
				System.out.println("[security] " + username + " (" + uuid + ") fetched Velo+ entitlements from " + ips.size()
						+ " addresses in 24 h - shared proof or account?");
				write(uuid, username, ip, "flag", ips.size() + " addresses in 24 h");
			}
		}
	}

	/** A refused or suspicious request worth keeping (e.g. rate limited proof fetches). */
	void note(String uuid, String username, String ip, String action, String detail) {
		write(uuid, username, ip, action, detail);
	}

	/** For the owner: accounts with their distinct addresses in the last day (most first), and which were flagged. */
	List<Map<String, Object>> summary() {
		long now = System.currentTimeMillis();
		List<Map<String, Object>> out = new ArrayList<>();
		seen.forEach((uuid, ips) -> {
			long recent = ips.values().stream().filter(t -> t >= now - DAY).count();
			if (recent == 0) {
				return;
			}
			Map<String, Object> row = new LinkedHashMap<>();
			row.put("uuid", uuid);
			row.put("username", names.getOrDefault(uuid, ""));
			row.put("addresses24h", recent);
			row.put("flagged", flagged.getOrDefault(uuid, 0L) >= now - DAY);
			out.add(row);
		});
		out.sort((a, b) -> Long.compare((Long) b.get("addresses24h"), (Long) a.get("addresses24h")));
		return out;
	}

	private synchronized void write(String uuid, String username, String ip, String action, String detail) {
		JsonObject row = new JsonObject();
		row.addProperty("at", System.currentTimeMillis());
		row.addProperty("uuid", uuid);
		row.addProperty("username", username);
		row.addProperty("ip", ip);
		row.addProperty("action", action);
		row.addProperty("detail", detail);
		try {
			Files.createDirectories(log.getParent());
			Files.writeString(log, row + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
		} catch (IOException e) {
			System.out.println("[security] Couldn't write the entitlement log: " + e.getMessage());
		}
	}
}
