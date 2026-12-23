package net.veloclient.velo.client.modules.qol;

//? if <26.1 {
import net.minecraft.network.packet.BundlePacket;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.s2c.common.CommonPingS2CPacket;
import net.minecraft.network.packet.s2c.common.CustomPayloadS2CPacket;
import net.minecraft.network.packet.s2c.common.DisconnectS2CPacket;
import net.minecraft.network.packet.s2c.common.KeepAliveS2CPacket;
import net.minecraft.network.packet.s2c.common.ResourcePackSendS2CPacket;
import net.minecraft.network.packet.s2c.play.ChatMessageS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityPositionS2CPacket;
import net.minecraft.network.packet.s2c.play.EntitySpawnS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityStatusS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityVelocityUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.ExplosionS2CPacket;
import net.minecraft.network.packet.s2c.play.GameMessageS2CPacket;
import net.minecraft.network.packet.s2c.play.GameStateChangeS2CPacket;
import net.minecraft.network.packet.s2c.play.OpenScreenS2CPacket;
import net.minecraft.network.packet.s2c.play.ParticleS2CPacket;
import net.minecraft.network.packet.s2c.play.PlaySoundS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import net.minecraft.network.packet.s2c.play.ProfilelessChatMessageS2CPacket;
import net.minecraft.network.packet.s2c.play.SignEditorOpenS2CPacket;
import net.minecraft.network.packet.s2c.play.WorldEventS2CPacket;
//?} else {
/*import net.minecraft.network.protocol.BundlePacket;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import net.minecraft.network.protocol.common.ClientboundKeepAlivePacket;
import net.minecraft.network.protocol.common.ClientboundPingPacket;
import net.minecraft.network.protocol.common.ClientboundResourcePackPushPacket;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundDisguisedChatPacket;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.network.protocol.game.ClientboundGameEventPacket;
import net.minecraft.network.protocol.game.ClientboundLevelEventPacket;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.network.protocol.game.ClientboundOpenScreenPacket;
import net.minecraft.network.protocol.game.ClientboundOpenSignEditorPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerChatPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
*///?}
import net.veloclient.velo.client.social.NotificationOverlay;
import net.veloclient.velo.module.AbstractModule;
import net.veloclient.velo.module.ConfigField;
import net.veloclient.velo.module.Configurable;
import net.veloclient.velo.module.ModuleCategory;
import net.veloclient.velo.module.SafetyTag;

import java.util.HashMap;
import java.util.List;

/**
 * Anti Crasher: crash plugins and hostile servers freeze or kill clients with floods of play packets - a particle packet
 * asking for millions of particles, thousands of sounds, entity events (egg / item break effects), velocity updates,
 * explosions, screens and sign editors, resource pack pushes, chat, entity spawns or world events per second - or with
 * packets carrying NaN / infinite / absurd coordinates. This looks at every clientbound play packet on the network
 * thread (before the game applies it), including every packet inside a bundle, and drops what is far beyond anything a
 * real server sends: per-second budgets per vector, a position sanity check, and a generic per-packet-type flood net.
 * Default on, quiet; every vector can be switched off.
 */
public final class AntiCrasherModule extends AbstractModule implements Configurable {

	private static volatile AntiCrasherModule instance;

	// packet categories (index into LIMITS / NAMES)
	private static final int C_NONE = 0;
	private static final int C_PARTICLE = 1;
	private static final int C_SOUND = 2;
	private static final int C_EVENT = 3;
	private static final int C_VELOCITY = 4;
	private static final int C_EXPLOSION = 5;
	private static final int C_SPAWN = 6;
	private static final int C_WORLD_EVENT = 7;
	private static final int C_SCREEN = 8;
	private static final int C_CHAT = 9;
	private static final int C_STATE = 10;
	private static final int C_PAYLOAD = 11;
	private static final int C_POSITION = 12;
	private static final int C_EXEMPT = 13;
	private static final int CATEGORIES = 14;
	private static final int[] LIMITS = {Integer.MAX_VALUE, 0, 400, 1500, 1500, 40, 5000, 3000, 40, 500, 300, 6000, 12000, 0};
	private static final String[] NAMES = {"packet flood", "particle flood", "sound flood", "entity event flood", "velocity flood",
			"explosion flood", "entity spawn flood", "world event flood", "screen / pack flood", "chat flood", "game state flood",
			"payload flood", "position flood", "packet flood"};
	/** Anything above this per packet type and second is not a server, it is an attack (chunks, light and moves stay far below). */
	private static final int GENERIC_LIMIT = 25000;
	/** Positions must stay below this to be real (the world is 3e7 wide); NaN and infinity fail the comparison too. */
	private static final double MAX_COORD = 3.0E8;

	private boolean particles = true;
	private boolean sounds = true;
	private boolean entityEvents = true;
	private boolean velocities = true;
	private boolean explosions = true;
	private boolean badPositions = true;
	private boolean spawns = true;
	private boolean screens = true;
	private boolean chat = true;
	private boolean generic = true;
	private boolean notify;
	private double maxParticlesPerPacket = 1500;
	private double maxParticlesPerSecond = 30000;

	// per-second window, only touched from the network thread of the active connection
	private long windowStart;
	private final ParticleBudget particleBudget = new ParticleBudget();
	private final int[] counts = new int[CATEGORIES];
	private final HashMap<Class<?>, int[]> perType = new HashMap<>();
	private volatile int blockedTotal;
	private long lastReport;
	private int blockedSinceReport;

	public AntiCrasherModule() {
		super("anti-crasher", "Anti Crasher",
				"Blocks packets that crash clients: particle floods, sound and effect spam, velocity and explosion floods, "
						+ "screen and resource pack spam, NaN positions - the tricks crash plugins use. Normal play is not affected.",
				ModuleCategory.QOL, SafetyTag.ALWAYS_SAFE, true);
		instance = this;
	}

	/** Network thread: true = drop this packet. */
	public static boolean block(Object packet) {
		AntiCrasherModule m = instance;
		return m != null && m.isEnabled() && m.check(packet);
	}

	// synchronized: cheap when uncontended, and the counters stay sane if a second connection ever runs this
	private synchronized boolean check(Object packet) {
		long now = System.nanoTime();
		if (now - windowStart > 1_000_000_000L) {
			windowStart = now;
			particleBudget.reset();
			java.util.Arrays.fill(counts, 0);
			perType.clear();
		}
		// A rejected bundle never renders any of its particles.
		particleBudget.beginPacket();
		String what = inspect(packet);
		if (what != null) {
			blockedTotal++;
			report(what, now);
			return true;
		}
		particleBudget.commitPacket();
		return false;
	}

	/** Returns the name of the violated vector, or null when the packet is fine. A bundle is dropped as a whole. */
	private String inspect(Object packet) {
		if (packet instanceof BundlePacket<?> bundle) {
			//? if <26.1 {
			for (Packet<?> sub : bundle.getPackets()) {
			//?} else {
			/*for (Packet<?> sub : bundle.subPackets()) {
			*///?}
				String what = inspect(sub);
				if (what != null) {
					return what;
				}
			}
			return null;
		}
		int cat = category(packet);
		if (cat == C_EXEMPT) {
			return null;
		}
		if (cat == C_PARTICLE) {
			if (particles) {
				int count = particleCount(packet);
				if (!particleBudget.accept(count, maxParticlesPerPacket, maxParticlesPerSecond)) {
					return NAMES[C_PARTICLE];
				}
			}
			if (badPositions && !finitePosition(packet, cat)) {
				return "bad particle position";
			}
		} else if (cat != C_NONE) {
			if (enabled(cat) && ++counts[cat] > LIMITS[cat]) {
				return NAMES[cat];
			}
			if (badPositions && (cat == C_POSITION || cat == C_EXPLOSION) && !finitePosition(packet, cat)) {
				return "bad position";
			}
		}
		if (generic) {
			int[] c = perType.computeIfAbsent(packet.getClass(), k -> new int[1]);
			if (++c[0] > GENERIC_LIMIT) {
				return NAMES[C_NONE];
			}
		}
		return null;
	}

	private boolean enabled(int cat) {
		return switch (cat) {
			case C_SOUND -> sounds;
			case C_EVENT -> entityEvents;
			case C_VELOCITY -> velocities;
			case C_EXPLOSION -> explosions;
			case C_SPAWN, C_WORLD_EVENT -> spawns;
			case C_SCREEN -> screens;
			case C_CHAT, C_STATE, C_PAYLOAD -> chat;
			case C_POSITION -> badPositions;
			default -> true;
		};
	}

	private static boolean sane(double v) {
		return Math.abs(v) < MAX_COORD;
	}

	private static int category(Object packet) {
		//? if <26.1 {
		if (packet instanceof ParticleS2CPacket) return C_PARTICLE;
		if (packet instanceof PlaySoundS2CPacket) return C_SOUND;
		if (packet instanceof EntityStatusS2CPacket) return C_EVENT;
		if (packet instanceof EntityVelocityUpdateS2CPacket) return C_VELOCITY;
		if (packet instanceof ExplosionS2CPacket) return C_EXPLOSION;
		if (packet instanceof EntitySpawnS2CPacket) return C_SPAWN;
		if (packet instanceof WorldEventS2CPacket) return C_WORLD_EVENT;
		if (packet instanceof OpenScreenS2CPacket || packet instanceof SignEditorOpenS2CPacket
				|| packet instanceof ResourcePackSendS2CPacket) return C_SCREEN;
		if (packet instanceof GameMessageS2CPacket || packet instanceof ChatMessageS2CPacket
				|| packet instanceof ProfilelessChatMessageS2CPacket) return C_CHAT;
		if (packet instanceof GameStateChangeS2CPacket) return C_STATE;
		if (packet instanceof CustomPayloadS2CPacket) return C_PAYLOAD;
		if (packet instanceof EntityPositionS2CPacket || packet instanceof PlayerPositionLookS2CPacket) return C_POSITION;
		if (packet instanceof KeepAliveS2CPacket || packet instanceof CommonPingS2CPacket
				|| packet instanceof DisconnectS2CPacket) return C_EXEMPT;
		//?} else {
		/*if (packet instanceof ClientboundLevelParticlesPacket) return C_PARTICLE;
		if (packet instanceof ClientboundSoundPacket) return C_SOUND;
		if (packet instanceof ClientboundEntityEventPacket) return C_EVENT;
		if (packet instanceof ClientboundSetEntityMotionPacket) return C_VELOCITY;
		if (packet instanceof ClientboundExplodePacket) return C_EXPLOSION;
		if (packet instanceof ClientboundAddEntityPacket) return C_SPAWN;
		if (packet instanceof ClientboundLevelEventPacket) return C_WORLD_EVENT;
		if (packet instanceof ClientboundOpenScreenPacket || packet instanceof ClientboundOpenSignEditorPacket
				|| packet instanceof ClientboundResourcePackPushPacket) return C_SCREEN;
		if (packet instanceof ClientboundSystemChatPacket || packet instanceof ClientboundPlayerChatPacket
				|| packet instanceof ClientboundDisguisedChatPacket) return C_CHAT;
		if (packet instanceof ClientboundGameEventPacket) return C_STATE;
		if (packet instanceof ClientboundCustomPayloadPacket) return C_PAYLOAD;
		if (packet instanceof ClientboundTeleportEntityPacket || packet instanceof ClientboundPlayerPositionPacket) return C_POSITION;
		if (packet instanceof ClientboundKeepAlivePacket || packet instanceof ClientboundPingPacket
				|| packet instanceof ClientboundDisconnectPacket) return C_EXEMPT;
		*///?}
		return C_NONE;
	}

	/** Coordinates of a position, particle or explosion packet are real numbers inside the world. */
	private static boolean finitePosition(Object packet, int cat) {
		//? if <26.1 {
		if (packet instanceof ParticleS2CPacket p) {
			return sane(p.getX()) && sane(p.getY()) && sane(p.getZ());
		}
		//? if <1.21.2 {
		/*if (packet instanceof EntityPositionS2CPacket p) {
			return sane(p.getX()) && sane(p.getY()) && sane(p.getZ());
		}
		if (packet instanceof PlayerPositionLookS2CPacket p) {
			return sane(p.getX()) && sane(p.getY()) && sane(p.getZ());
		}
		if (packet instanceof ExplosionS2CPacket p) {
			return sane(p.getX()) && sane(p.getY()) && sane(p.getZ());
		}
		*///?} else {
		if (packet instanceof EntityPositionS2CPacket p) {
			return sane(p.change().position().x) && sane(p.change().position().y) && sane(p.change().position().z);
		}
		if (packet instanceof PlayerPositionLookS2CPacket p) {
			return sane(p.change().position().x) && sane(p.change().position().y) && sane(p.change().position().z);
		}
		if (packet instanceof ExplosionS2CPacket p) {
			return sane(p.center().x) && sane(p.center().y) && sane(p.center().z);
		}

		//?}
		//?} else {
		/*if (packet instanceof ClientboundLevelParticlesPacket p) {
			return sane(particleX(p)) && sane(particleY(p)) && sane(particleZ(p));
		}
		if (packet instanceof ClientboundTeleportEntityPacket p) {
			return sane(p.change().position().x) && sane(p.change().position().y) && sane(p.change().position().z);
		}
		if (packet instanceof ClientboundPlayerPositionPacket p) {
			return sane(p.change().position().x) && sane(p.change().position().y) && sane(p.change().position().z);
		}
		if (packet instanceof ClientboundExplodePacket p) {
			return sane(p.center().x) && sane(p.center().y) && sane(p.center().z);
		}
		*///?}
		return true;
	}

	//? if <26.1 {
	private static int particleCount(Object p) {
		return p instanceof ParticleS2CPacket q ? q.getCount() : 1;
	}
	//?} else if >=26.3 {
	/*private static int particleCount(Object p) {
		return p instanceof ClientboundLevelParticlesPacket q ? q.count() : 1;
	}
	private static double particleX(ClientboundLevelParticlesPacket p) {
		return p.x();
	}
	private static double particleY(ClientboundLevelParticlesPacket p) {
		return p.y();
	}
	private static double particleZ(ClientboundLevelParticlesPacket p) {
		return p.z();
	}
	*///?} else {
	/*private static int particleCount(Object p) {
		return p instanceof ClientboundLevelParticlesPacket q ? q.getCount() : 1;
	}
	private static double particleX(ClientboundLevelParticlesPacket p) {
		return p.getX();
	}
	private static double particleY(ClientboundLevelParticlesPacket p) {
		return p.getY();
	}
	private static double particleZ(ClientboundLevelParticlesPacket p) {
		return p.getZ();
	}
	*///?}

	private void report(String what, long now) {
		blockedSinceReport++;
		if (now - lastReport < 10_000_000_000L) {
			return;
		}
		lastReport = now;
		int n = blockedSinceReport;
		blockedSinceReport = 0;
		net.veloclient.velo.VeloClient.LOGGER.warn("[Velo] Anti Crasher blocked {} packets ({})", n, what);
		if (notify) {
			NotificationOverlay.show(new NotificationOverlay.Toast(null, null, "Anti Crasher", "Blocked " + n + " packets (" + what + ")",
					3000, null, null, null));
		}
	}

	@Override
	public List<ConfigField> configFields() {
		return List.of(
				new ConfigField.HeaderField("Blocked so far: " + blockedTotal),
				new ConfigField.ToggleField("Particle Floods", () -> particles, v -> particles = v),
				new ConfigField.SliderField("Max Particles Per Packet", 100, 5000, () -> maxParticlesPerPacket, v -> maxParticlesPerPacket = Math.round(v / 50) * 50d,
						v -> String.valueOf((int) v)),
				new ConfigField.SliderField("Max Particles Per Second", 5000, 100000, () -> maxParticlesPerSecond, v -> maxParticlesPerSecond = Math.round(v / 1000) * 1000d,
						v -> String.valueOf((int) v)),
				new ConfigField.ToggleField("Sound Floods", () -> sounds, v -> sounds = v),
				new ConfigField.ToggleField("Entity Effect Floods (Egg Cracking)", () -> entityEvents, v -> entityEvents = v),
				new ConfigField.ToggleField("Velocity Floods", () -> velocities, v -> velocities = v),
				new ConfigField.ToggleField("Explosion Floods", () -> explosions, v -> explosions = v),
				new ConfigField.ToggleField("NaN / Absurd Positions", () -> badPositions, v -> badPositions = v),
				new ConfigField.ToggleField("Entity Spawn / World Event Floods", () -> spawns, v -> spawns = v),
				new ConfigField.ToggleField("Screen / Sign / Resource Pack Spam", () -> screens, v -> screens = v),
				new ConfigField.ToggleField("Chat / Payload / Game State Floods", () -> chat, v -> chat = v),
				new ConfigField.ToggleField("Any Packet Type Flood", () -> generic, v -> generic = v),
				new ConfigField.ToggleField("Notify When Blocking", () -> notify, v -> notify = v));
	}
}
