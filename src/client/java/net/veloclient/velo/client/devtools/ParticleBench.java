package net.veloclient.velo.client.devtools;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;

/**
 * Dev-only ({@code -Dvelo.benchParticles=<scale>}): a particle storm around the bench crowd, for particle-heavy scene
 * profiling. Fixed emitters on rings around the crowd centre (campfire smoke, flames, end rods, enchant glyphs, redstone
 * dust, firework sparks, clouds, crits, villager sparkles) plus a burst every second (explosion emitters, a firework
 * burst), spawned client-side with a seeded random so every run sees the same storm. The scale multiplies the per-tick
 * counts (1 = about 9-11k live particles, under the 16384 cap of one particle group). The live count is logged every
 * 5 seconds ("Velo particle bench: N particles"). Combine with {@code -Dvelo.benchCrowd=60 -Dvelo.benchCrowdPlain=true}
 * for a crowded lobby. 1.21.11 and 26.1+.
 */
public final class ParticleBench {

	private static int ticks;
	private static final double SCALE = parseScale();
	private static final java.util.Random RANDOM = new java.util.Random(0x5EEDL);

	private ParticleBench() {
	}

	private static double parseScale() {
		String s = System.getProperty("velo.benchParticles");
		if (s == null) {
			return 0;
		}
		try {
			return Double.parseDouble(s);
		} catch (NumberFormatException e) {
			return 1;
		}
	}

	/** Whole particles this tick for a per-tick rate (the fraction is a deterministic carry). */
	private static final double[] CARRY = new double[16];

	private static int count(int slot, double perTick) {
		CARRY[slot] += perTick * SCALE;
		int n = (int) CARRY[slot];
		CARRY[slot] -= n;
		return n;
	}

	//? if >=26.2 {
	/*private static void shot(net.minecraft.client.Minecraft client, String file) {
		net.minecraft.client.Screenshot.takeScreenshot(client.gameRenderer.mainRenderTarget(), image -> {
			try (image) {
				image.writeToFile(java.nio.file.Path.of(file));
			} catch (Exception e) {
				net.veloclient.velo.VeloClient.LOGGER.warn("particle bench screenshot failed", e);
			}
		});
		net.veloclient.velo.VeloClient.LOGGER.info("Velo particle bench: shot {} (optimisations off: {})", file, net.veloclient.velo.client.util.PerfAB.offPhase);
	}
	*///?} else if >=26.1 {
	/*private static void shot(net.minecraft.client.Minecraft client, String file) {
	}
	*///?}

	public static void register() {
		if (SCALE <= 0) {
			return;
		}
		double cx = Double.parseDouble(System.getProperty("velo.benchCrowdX", "24"));
		double cz = Double.parseDouble(System.getProperty("velo.benchCrowdZ", "8.5"));
		double cy = Double.parseDouble(System.getProperty("velo.benchParticlesY", "101"));
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			//? if >=26.1 {
			/*var level = client.level;
			if (level == null || client.player == null) {
				return;
			}
			ticks++;
			if (ticks < 30) {
				return;
			}
			var types = new net.minecraft.core.particles.ParticleOptions[] {
					net.minecraft.core.particles.ParticleTypes.CAMPFIRE_COSY_SMOKE, net.minecraft.core.particles.ParticleTypes.FLAME,
					net.minecraft.core.particles.ParticleTypes.END_ROD, net.minecraft.core.particles.ParticleTypes.ENCHANT,
					new net.minecraft.core.particles.DustParticleOptions(0xFF2020, 1.0f), net.minecraft.core.particles.ParticleTypes.FIREWORK,
					net.minecraft.core.particles.ParticleTypes.CLOUD, net.minecraft.core.particles.ParticleTypes.CRIT,
					net.minecraft.core.particles.ParticleTypes.HAPPY_VILLAGER, net.minecraft.core.particles.ParticleTypes.POOF};
			// per-tick rates at scale 1 (steady state ~10k live: smoke lives ~15 s, the rest 1-4 s)
			double[] rates = {5, 30, 14, 40, 40, 50, 10, 20, 10, 6};
			for (int t = 0; t < types.length; t++) {
				int n = count(t, rates[t]);
				for (int i = 0; i < n; i++) {
					double a = RANDOM.nextDouble() * Math.PI * 2;
					double r = 3 + RANDOM.nextDouble() * 10;
					double x = cx + Math.cos(a) * r, z = cz + Math.sin(a) * r;
					double y = cy + RANDOM.nextDouble() * 3;
					double vx = (RANDOM.nextDouble() - 0.5) * 0.1, vy = 0.02 + RANDOM.nextDouble() * 0.1, vz = (RANDOM.nextDouble() - 0.5) * 0.1;
					level.addAlwaysVisibleParticle(types[t], x, y, z, vx, vy, vz);
				}
			}
			if (ticks % 20 == 0) {
				// explosions and a firework burst at three spots
				for (int k = 0; k < 3; k++) {
					double a = k * 2.1 + ticks * 0.01;
					double x = cx + Math.cos(a) * 7, z = cz + Math.sin(a) * 7;
					level.addAlwaysVisibleParticle(net.minecraft.core.particles.ParticleTypes.EXPLOSION_EMITTER, x, cy + 2, z, 0, 0, 0);
					for (int i = 0; i < (int) (80 * SCALE); i++) {
						double ax = RANDOM.nextGaussian(), ay = RANDOM.nextGaussian(), az = RANDOM.nextGaussian();
						double len = Math.max(0.001, Math.sqrt(ax * ax + ay * ay + az * az));
						level.addAlwaysVisibleParticle(net.minecraft.core.particles.ParticleTypes.FIREWORK, x, cy + 5, z,
								ax / len * 0.3, ay / len * 0.3, az / len * 0.3);
					}
				}
			}
			if (ticks % 100 == 0) {
				net.veloclient.velo.VeloClient.LOGGER.info("Velo particle bench: {} particles", client.particleEngine.countParticles());
			}
			// -Dvelo.benchParticlesShot=<file prefix>: pixel check of the A/B optimisations (-Dvelo.perfAB=names). The game is frozen
			// (/tick freeze, so the storm and the crowd stand still), then one picture with the optimisations on and one with them off.
			String shot = System.getProperty("velo.benchParticlesShot");
			if (shot != null) {
				int freeze = Integer.getInteger("velo.benchParticlesFreezeAt", 300);
				if (ticks == freeze) {
					client.player.connection.sendCommand("tick freeze");
				} else if (ticks == freeze + 30) {
					net.veloclient.velo.client.util.PerfAB.setManual(false);
				} else if (ticks == freeze + 40) {
					shot(client, shot + "-on.png");
				} else if (ticks == freeze + 50) {
					net.veloclient.velo.client.util.PerfAB.setManual(true);
				} else if (ticks == freeze + 60) {
					shot(client, shot + "-off.png");
				}
			}
			*///?} else if >=1.21.9 {
			var level = client.world;
			if (level == null || client.player == null) {
				return;
			}
			ticks++;
			if (ticks < 30) {
				return;
			}
			var types = new net.minecraft.particle.ParticleEffect[] {
					net.minecraft.particle.ParticleTypes.CAMPFIRE_COSY_SMOKE, net.minecraft.particle.ParticleTypes.FLAME,
					net.minecraft.particle.ParticleTypes.END_ROD, net.minecraft.particle.ParticleTypes.ENCHANT,
					new net.minecraft.particle.DustParticleEffect(0xFF2020, 1.0f), net.minecraft.particle.ParticleTypes.FIREWORK,
					net.minecraft.particle.ParticleTypes.CLOUD, net.minecraft.particle.ParticleTypes.CRIT,
					net.minecraft.particle.ParticleTypes.HAPPY_VILLAGER, net.minecraft.particle.ParticleTypes.POOF};
			double[] rates = {5, 30, 14, 40, 40, 50, 10, 20, 10, 6};
			for (int t = 0; t < types.length; t++) {
				int n = count(t, rates[t]);
				for (int i = 0; i < n; i++) {
					double a = RANDOM.nextDouble() * Math.PI * 2;
					double r = 3 + RANDOM.nextDouble() * 10;
					double x = cx + Math.cos(a) * r, z = cz + Math.sin(a) * r;
					double y = cy + RANDOM.nextDouble() * 3;
					double vx = (RANDOM.nextDouble() - 0.5) * 0.1, vy = 0.02 + RANDOM.nextDouble() * 0.1, vz = (RANDOM.nextDouble() - 0.5) * 0.1;
					level.addImportantParticleClient(types[t], x, y, z, vx, vy, vz);
				}
			}
			if (ticks % 20 == 0) {
				for (int k = 0; k < 3; k++) {
					double a = k * 2.1 + ticks * 0.01;
					double x = cx + Math.cos(a) * 7, z = cz + Math.sin(a) * 7;
					level.addImportantParticleClient(net.minecraft.particle.ParticleTypes.EXPLOSION_EMITTER, x, cy + 2, z, 0, 0, 0);
					for (int i = 0; i < (int) (80 * SCALE); i++) {
						double ax = RANDOM.nextGaussian(), ay = RANDOM.nextGaussian(), az = RANDOM.nextGaussian();
						double len = Math.max(0.001, Math.sqrt(ax * ax + ay * ay + az * az));
						level.addImportantParticleClient(net.minecraft.particle.ParticleTypes.FIREWORK, x, cy + 5, z,
								ax / len * 0.3, ay / len * 0.3, az / len * 0.3);
					}
				}
			}
			if (ticks % 100 == 0) {
				net.veloclient.velo.VeloClient.LOGGER.info("Velo particle bench: {} particles", client.particleManager.getDebugString());
			}
			//?}
		});
	}
}
