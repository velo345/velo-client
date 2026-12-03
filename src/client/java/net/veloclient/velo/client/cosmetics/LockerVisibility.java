package net.veloclient.velo.client.cosmetics;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.veloclient.velo.config.VeloPaths;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * "Equipped" always means "visible": equipping something switches its module (and its "Show Mine" switch) on - in
 * game right away, and for an equip in a launcher through {@code locker-show.json}.
 *
 * <p>Before, the Locker (game or launcher) showed a cloak or wings as equipped while Cosmetic Cloaks / Wings were off,
 * and nothing was drawn. Turning a module off afterwards still hides things - only the equip itself turns it on.
 *
 * <p>{@code config/accounts/<uuid>/locker-show.json} ({slot: millis of the last equip}) is written by the launchers,
 * which can't switch the game's modules themselves - the game may not even be running. The game applies every slot
 * newer than what it already applied ({@code locker-show-applied.json}, written only by the game) at its first check
 * after start (the profile is loaded by then) and whenever the file changes, and saves the active profile, so the
 * switch persists like one flipped by hand.
 */
public final class LockerVisibility {

	public static final String FILE = "locker-show.json";
	private static final String APPLIED = "locker-show-applied.json";

	private LockerVisibility() {
	}

	/** Something of {@code slot} (cape, wings, aura, killfx, pets, emotes) was just equipped in game. */
	public static void show(String slot) {
		if (turnOn(slot)) {
			net.veloclient.velo.client.profile.VeloProfileStore.saveActive();
		}
	}

	/** Applies the launchers' equips this game hasn't applied yet. Client thread. */
	static void applyRequests() {
		JsonObject requests = read(VeloPaths.accountConfig(FILE));
		if (requests.size() == 0) {
			return;
		}
		Path appliedFile = VeloPaths.accountConfig(APPLIED);
		JsonObject applied = read(appliedFile);
		boolean changed = false;
		boolean saveProfile = false;
		for (var entry : requests.entrySet()) {
			long at;
			try {
				at = entry.getValue().getAsLong();
			} catch (RuntimeException e) {
				continue;
			}
			long done = applied.has(entry.getKey()) ? applied.get(entry.getKey()).getAsLong() : 0;
			if (at <= done) {
				continue;
			}
			saveProfile |= turnOn(entry.getKey());
			applied.addProperty(entry.getKey(), at);
			changed = true;
		}
		if (saveProfile) {
			net.veloclient.velo.client.profile.VeloProfileStore.saveActive();
		}
		if (changed) {
			try {
				net.veloclient.velo.config.AtomicFiles.write(appliedFile, applied.toString().getBytes(StandardCharsets.UTF_8));
			} catch (java.io.IOException e) {
				net.veloclient.velo.VeloClient.LOGGER.debug("Couldn't note the applied Locker switches", e);
			}
		}
	}

	/** True when a switch changed. */
	private static boolean turnOn(String slot) {
		String module = switch (slot) {
			case "cape" -> "cape-cosmetics";
			case "wings" -> "wings-cosmetics";
			case "aura" -> "aura-cosmetics";
			case "killfx" -> "kill-effects";
			case "pets" -> "pets";
			case "emotes" -> "emotes";
			default -> null;
		};
		if (module == null) {
			return false;
		}
		boolean changed = net.veloclient.velo.module.ModuleRegistry.get(module).map(m -> {
			if (m.isEnabled()) {
				return false;
			}
			m.setEnabled(true);
			return m.isEnabled(); // a server's Velo Bridge lock keeps it off
		}).orElse(false);
		if ("wings".equals(slot)) {
			changed |= net.veloclient.velo.client.modules.cosmetics.WingsCosmeticsModule.showMineAgain();
		} else if ("aura".equals(slot)) {
			changed |= net.veloclient.velo.client.modules.cosmetics.AuraCosmeticsModule.showMineAgain();
		}
		return changed;
	}

	private static JsonObject read(Path file) {
		try {
			if (Files.exists(file)) {
				var parsed = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
				if (parsed.isJsonObject()) {
					return parsed.getAsJsonObject();
				}
			}
		} catch (Exception ignored) {
			// none
		}
		return new JsonObject();
	}
}
