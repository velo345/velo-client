package net.veloclient.velo.client.modules.qol;

//? if <26.1 {
import net.minecraft.network.packet.s2c.play.EntityStatusS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityVelocityUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.ExplosionS2CPacket;
import net.minecraft.network.packet.s2c.play.ParticleS2CPacket;
import net.minecraft.network.packet.s2c.play.PlaySoundS2CPacket;
//?} else {
/*import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
*///?}
import net.veloclient.velo.client.social.NotificationOverlay;
import net.veloclient.velo.module.AbstractModule;
import net.veloclient.velo.module.ConfigField;
import net.veloclient.velo.module.Configurable;
import net.veloclient.velo.module.ModuleCategory;
import net.veloclient.velo.module.SafetyTag;

import java.util.List;

/**
 * Anti Crasher: crash plugins and hostile servers freeze or kill clients with floods of play packets - a particle packet
 * asking for millions of particles, thousands of sounds, entity events (egg / item break effects), velocity updates or
 * explosions per second. This looks at every clientbound play packet on the network thread (before the game applies it)
 * and drops what is far beyond anything a real server sends: oversized particle packets, and per-second budgets for
 * particles, sounds, entity events, velocities and explosions. Default on, quiet; every vector can be switched off.
 */
public final class AntiCrasherModule extends AbstractModule implements Configurable {

	private static volatile AntiCrasherModule instance;

	private boolean particles = true;
	private boolean sounds = true;
	private boolean entityEvents = true;
	private boolean velocities = true;
	private boolean explosions = true;
	private boolean notify;
	private double maxParticlesPerPacket = 1500;
	private double maxParticlesPerSecond = 30000;

	// per-second window, only touched from the network thread of the active connection
	private long windowStart;
	private long particleSum;
	private int soundCount;
	private int eventCount;
	private int velocityCount;
	private int explosionCount;
	private volatile int blockedTotal;
	private long lastReport;
	private int blockedSinceReport;

	public AntiCrasherModule() {
		super("anti-crasher", "Anti Crasher",
				"Blocks packets that crash clients: particle floods, sound and effect spam, velocity and explosion floods - "
						+ "the tricks crash plugins use. Normal play is not affected.",
				ModuleCategory.QOL, SafetyTag.ALWAYS_SAFE, true);
		instance = this;
	}

	/** Network thread: true = drop this packet. */
	public static boolean block(Object packet) {
		AntiCrasherModule m = instance;
		return m != null && m.isEnabled() && m.check(packet);
	}

	private boolean check(Object packet) {
		long now = System.nanoTime();
		if (now - windowStart > 1_000_000_000L) {
			windowStart = now;
			particleSum = 0;
			soundCount = 0;
			eventCount = 0;
			velocityCount = 0;
			explosionCount = 0;
		}
		boolean drop = false;
		String what = null;
		//? if <26.1 {
		if (packet instanceof ParticleS2CPacket p) {
			if (particles) {
				int count = particleCount(p);
				particleSum += Math.max(1, count);
				if (count > maxParticlesPerPacket || count < 0 || particleSum > maxParticlesPerSecond) {
					drop = true;
					what = "particle flood";
				}
			}
		} else if (packet instanceof PlaySoundS2CPacket) {
			drop = sounds && ++soundCount > 400;
			what = "sound flood";
		} else if (packet instanceof EntityStatusS2CPacket) {
			drop = entityEvents && ++eventCount > 1500;
			what = "entity event flood";
		} else if (packet instanceof EntityVelocityUpdateS2CPacket) {
			drop = velocities && ++velocityCount > 1500;
			what = "velocity flood";
		} else if (packet instanceof ExplosionS2CPacket) {
			drop = explosions && ++explosionCount > 40;
			what = "explosion flood";
		}
		//?} else {
		/*if (packet instanceof ClientboundLevelParticlesPacket p) {
			if (particles) {
				int count = particleCount(p);
				particleSum += Math.max(1, count);
				if (count > maxParticlesPerPacket || count < 0 || particleSum > maxParticlesPerSecond) {
					drop = true;
					what = "particle flood";
				}
			}
		} else if (packet instanceof ClientboundSoundPacket) {
			drop = sounds && ++soundCount > 400;
			what = "sound flood";
		} else if (packet instanceof ClientboundEntityEventPacket) {
			drop = entityEvents && ++eventCount > 1500;
			what = "entity event flood";
		} else if (packet instanceof ClientboundSetEntityMotionPacket) {
			drop = velocities && ++velocityCount > 1500;
			what = "velocity flood";
		} else if (packet instanceof ClientboundExplodePacket) {
			drop = explosions && ++explosionCount > 40;
			what = "explosion flood";
		}
		*///?}
		if (drop) {
			blockedTotal++;
			report(what, now);
		}
		return drop;
	}

	//? if <26.1 {
	private static int particleCount(ParticleS2CPacket p) {
		return p.getCount();
	}
	//?} else if >=26.3 {
	/*private static int particleCount(ClientboundLevelParticlesPacket p) {
		return p.count();
	}
	*///?} else {
	/*private static int particleCount(ClientboundLevelParticlesPacket p) {
		return p.getCount();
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
				new ConfigField.ToggleField("Notify When Blocking", () -> notify, v -> notify = v));
	}
}
