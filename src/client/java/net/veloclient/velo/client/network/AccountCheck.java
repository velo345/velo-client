package net.veloclient.velo.client.network;

import net.veloclient.velo.client.social.NotificationOverlay;
import net.veloclient.velo.module.AccountGate;

import java.util.UUID;

/**
 * Velo Client needs a Minecraft account that owns the game. An offline ("cracked") session is recognisable without
 * asking anyone: its uuid is name-based (version 3, {@code OfflinePlayer:<name>}) and its token is a placeholder, while
 * a real Mojang/Microsoft account has a random (version 4) uuid and a long token. Checked at start and every few
 * seconds (the session fixer can switch accounts in game). Development runs are exempt.
 */
public final class AccountCheck {

	private static int ticks;
	private static boolean told;

	private AccountCheck() {
	}

	public static void tick() {
		if (ticks++ % 40 == 0) {
			evaluate();
		}
	}

	public static void evaluate() {
		boolean offline = offlineSession();
		if (AccountGate.set(offline) && offline) {
			net.veloclient.velo.VeloClient.LOGGER.warn("Offline account: Velo Client's modules stay off. Sign in with the Microsoft account that owns Minecraft.");
		}
		if (offline && !told && ticks > 400) {
			told = true;
			NotificationOverlay.show(new NotificationOverlay.Toast(null, null, "Velo Client is off",
					"Sign in with the Microsoft account that owns Minecraft to use it.", 9000, null, null, null));
		}
	}

	private static boolean offlineSession() {
		if (net.fabricmc.loader.api.FabricLoader.getInstance().isDevelopmentEnvironment() || Boolean.getBoolean("velo.allowOffline")) {
			return false;
		}
		try {
			//? if <26.1 {
			net.minecraft.client.session.Session session = net.minecraft.client.MinecraftClient.getInstance().getSession();
			UUID uuid = session.getUuidOrNull();
			//?} else {
			/*net.minecraft.client.User session = net.minecraft.client.Minecraft.getInstance().getUser();
			UUID uuid = session.getProfileId();
			*///?}
			String token = session.getAccessToken();
			return uuid != null && uuid.version() == 3 || token == null || token.length() < 32;
		} catch (RuntimeException e) {
			return false; // can't tell: never lock a player out on a guess
		}
	}
}
