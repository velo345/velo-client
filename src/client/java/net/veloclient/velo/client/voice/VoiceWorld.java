package net.veloclient.velo.client.voice;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.MinecraftClient;
import net.veloclient.velo.client.pvp.PvpCompat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Where party members are, for 3D voice: every client tick the members found in your current world (by uuid, or by
 * name on offline-mode servers) are stored relative to the camera (x right, y up, -z ahead - OpenAL's listener
 * frame). A member who isn't in your world has no entry, so 3D keeps them silent. Every Minecraft call is here.
 */
public final class VoiceWorld {

	private static volatile Map<String, float[]> relative = Map.of();
	/** Members in your world (for the in-world indicators), uuid -> eye position. */
	private static volatile Map<String, double[]> absolute = Map.of();

	private VoiceWorld() {
	}

	static void register() {
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			try {
				update(client);
			} catch (Throwable t) {
				relative = Map.of();
			}
		});
	}

	static float[] relative(String uuid) {
		return relative.get(uuid);
	}

	/** A party member's eye position in your world {x, y, z}, or null (not here). */
	public static double[] positionOf(String uuid) {
		return absolute.get(uuid);
	}

	private static void update(MinecraftClient client) {
		if (client.player == null || VoiceChat.link() == VoiceChat.Link.OFF) {
			if (!relative.isEmpty()) {
				relative = Map.of();
				absolute = Map.of();
			}
			return;
		}
		List<String> members = memberList();
		if (members.isEmpty()) {
			relative = Map.of();
			absolute = Map.of();
			return;
		}
		double[] cam = PvpCompat.cameraPos();
		float[] rot = PvpCompat.cameraRotation();
		double yaw = Math.toRadians(rot[0]);
		double pitch = Math.toRadians(rot[1]);
		// forward, right and up of the camera in world space (yaw 0 = facing +Z)
		double fx = -Math.sin(yaw) * Math.cos(pitch);
		double fy = -Math.sin(pitch);
		double fz = Math.cos(yaw) * Math.cos(pitch);
		double rx = -Math.cos(yaw);
		double rz = -Math.sin(yaw);
		double ux = -rz * fy;
		double uy = rz * fx - rx * fz;
		double uz = rx * fy;
		String self = VoiceChat.selfUuid();
		Map<String, float[]> rel = new HashMap<>();
		Map<String, double[]> abs = new HashMap<>();
		for (String uuid : members) {
			if (uuid.equals(self)) {
				continue;
			}
			double[] eye = eyeOf(client, uuid, VoiceGame.nameOf(uuid));
			if (eye == null) {
				continue;
			}
			abs.put(uuid, eye);
			double dx = eye[0] - cam[0];
			double dy = eye[1] - cam[1];
			double dz = eye[2] - cam[2];
			rel.put(uuid, new float[] {(float) (dx * rx + dz * rz), (float) (dx * ux + dy * uy + dz * uz), (float) -(dx * fx + dy * fy + dz * fz)});
		}
		relative = rel;
		absolute = abs;
	}

	private static List<String> memberList() {
		var party = net.veloclient.velo.client.network.SocialClient.party();
		if (party == null || !party.has("members")) {
			return List.of();
		}
		List<String> out = new java.util.ArrayList<>();
		for (var e : party.getAsJsonArray("members")) {
			if (e.isJsonObject() && e.getAsJsonObject().has("uuid")) {
				out.add(e.getAsJsonObject().get("uuid").getAsString().replace("-", "").toLowerCase());
			}
		}
		return out;
	}

	private static UUID parse(String uuid) {
		try {
			return UUID.fromString(uuid.replaceFirst("(\\w{8})(\\w{4})(\\w{4})(\\w{4})(\\w{12})", "$1-$2-$3-$4-$5"));
		} catch (IllegalArgumentException e) {
			return null;
		}
	}

	//? if <26.1 {
	private static double[] eyeOf(MinecraftClient client, String uuid, String name) {
		if (client.world == null) {
			return null;
		}
		UUID id = parse(uuid);
		net.minecraft.entity.player.PlayerEntity p = id == null ? null : client.world.getPlayerByUuid(id);
		if (p == null && name != null) {
			for (net.minecraft.entity.player.PlayerEntity other : client.world.getPlayers()) {
				if (other != client.player && name.equalsIgnoreCase(other.getName().getString())) {
					p = other;
					break;
				}
			}
		}
		return p == null || p == client.player ? null : new double[] {p.getX(), p.getEyeY(), p.getZ()};
	}
	//?} else {
	/*private static double[] eyeOf(MinecraftClient client, String uuid, String name) {
		var level = net.minecraft.client.Minecraft.getInstance().level;
		var me = net.minecraft.client.Minecraft.getInstance().player;
		if (level == null) {
			return null;
		}
		UUID id = parse(uuid);
		net.minecraft.world.entity.player.Player p = id == null ? null : level.getPlayerByUUID(id);
		if (p == null && name != null) {
			for (net.minecraft.world.entity.player.Player other : level.players()) {
				if (other != me && name.equalsIgnoreCase(other.getName().getString())) {
					p = other;
					break;
				}
			}
		}
		return p == null || p == me ? null : new double[] {p.getX(), p.getEyeY(), p.getZ()};
	}
	*///?}
}
