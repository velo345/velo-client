package net.veloclient.velo.client.cosmetics.killfx;

import net.veloclient.velo.client.cosmetics.aura.AuraEffects;
import net.veloclient.velo.client.cosmetics.aura.AuraEffects.Out;
import net.veloclient.velo.client.cosmetics.aura.AuraEffects.Settings;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static net.veloclient.velo.client.cosmetics.aura.AuraEffects.*;

/**
 * The Store's kill effects - one-shot animations played where someone died, plain Java like {@link AuraEffects} (the
 * launcher compiles this file too, for its previews). A {@link Burst} is one playing effect: it runs a short
 * timeline (flash, shockwaves, debris...) and draws itself with the auras' sprites, beams and quads, relative to the
 * victim's feet (y up, blocks). Recoloured the auras' way ({@link Settings#color()}); size, speed and density are
 * unused. Each kind has its own sound ({@link #sound}).
 */
public final class KillFxEffects {

	public enum Kind {
		/** The body bursts into glowing crystal shards that fly out, bounce and fade. */
		SHATTER,
		/** A target ring locks on, then a beam from the sky slams down and scorches the ground. */
		ORBITAL,
		/** A black hole opens, swallows everything around it and collapses with a bang. */
		BLACKHOLE,
		/** Flames burst and a phoenix of fire rises from the ashes, wings beating. */
		PHOENIX,
		/** A scythe slashes twice and the soul is torn out of its chains, rising away. */
		REAPER,
		/** The body breaks up into pixels that glitch and float away, with binary rain and scan lines. */
		GLITCH,
		/** A star collapses, then explodes - rays, shock shells and a glowing nebula. */
		SUPERNOVA,
		/** Ice spikes erupt round the body, freeze it in a crystal and shatter. */
		FROSTBITE,
		/** A burning meteor streaks down and smashes a crater, throwing rocks and smoke. */
		METEOR,
		/** A whirlwind spins up out of the ground, lifting debris, and blows apart. */
		TORNADO,
		/** A gravestone rises out of the ground among candles and flowers. */
		GRAVE,
		/** Three forked lightning bolts strike and arcs crawl over the ground. */
		THUNDER,
		/** Shadow tendrils burst out of the ground and drag the body down into dark smoke, red eyes watching. */
		SHADOW,
		/** Three katana slashes cross in a flash and the body bursts into cherry blossoms. */
		KATANA,
		/** 7-7-7 pops up and a fountain of coins rains down. */
		JACKPOT,
		/** The body breaks into chunky cubes that burst apart, bounce over the ground and blink out. */
		VOXELBREAK,
		/** Three block pieces drop into place on the spot, the rows flash and clear one by one. */
		LINECLEAR,
		/** A cube charges, shoots up on a dotted trail and bursts into a square of cubes. */
		CUBEROCKET,
		/** A blocky "GG" spins up out of the ground, swings to a stop and comes apart square by square. */
		GG,
		/** The body's cubes are pulled in a spiral into one spinning cube, which squeezes and pops into eight. */
		VORTEX,
		/** A bomb whistles down and a pixel mushroom cloud swells up, glows out and breaks into puffs of smoke. */
		NUKE,
		/** Pillars of pixel fire burst out of the ground and a laughing skull rises out of the flames. */
		HELLFIRE,
		/** A giant flytrap shoots up under your victim, snaps shut, chews and spits out the crumbs. */
		MANEATER,
		/** A pixel wave swells up, curls over and crashes down on your victim in a fountain of foam. */
		TSUNAMI,
		/** Three quick slashes, a heartbeat of silence, then one huge cut. */
		COMBO,
		/** A mallet as tall as a house slams down and stars circle over the spot. */
		BONK,
		/** A storm cloud strikes again and again and ends in one big blast. */
		ZAPPED,
		/** A saucer lowers its beam, drops off a cow and is gone. */
		ABDUCTED,
		/** An arcade ship drops in, opens fire and takes the points. */
		HIGHSCORE,
		/** Light falls from the sky and their soul flies up in it, with wings, a halo and a smile. */
		ASCENDED,
		/** Three katana cuts, the blade gleams, and cherry petals burst out. */
		SAMURAI,
		/** A slot machine stops on 7 7 7 and spits out its coins. */
		SEVENS,
		/** A shark shoots up out of the ground and snaps its jaws shut. */
		SHARK,
		/** Swords rain from the sky, a huge one last. */
		SWORDRAIN,
		/** A volcano pushes up, erupts and sinks away. */
		VOLCANO,
		/** Four tentacles break out of the ground and slam down together. */
		KRAKEN,
		/** Rockets whistle up and burst in the sky. */
		FIREWORKS
	}

	private static final float TAU = (float) (Math.PI * 2);

	private KillFxEffects() {
	}

	public static Kind kind(String id) {
		return switch (id) {
			case "shatter" -> Kind.SHATTER;
			case "orbital" -> Kind.ORBITAL;
			case "blackhole" -> Kind.BLACKHOLE;
			case "phoenix" -> Kind.PHOENIX;
			case "reaper" -> Kind.REAPER;
			case "glitch" -> Kind.GLITCH;
			case "supernova" -> Kind.SUPERNOVA;
			case "frostbite" -> Kind.FROSTBITE;
			case "meteor" -> Kind.METEOR;
			case "tornado" -> Kind.TORNADO;
			case "grave" -> Kind.GRAVE;
			case "thunder" -> Kind.THUNDER;
			case "shadow" -> Kind.SHADOW;
			case "katana" -> Kind.KATANA;
			case "jackpot" -> Kind.JACKPOT;
			case "voxelbreak" -> Kind.VOXELBREAK;
			case "lineclear" -> Kind.LINECLEAR;
			case "cuberocket" -> Kind.CUBEROCKET;
			case "gg" -> Kind.GG;
			case "vortex" -> Kind.VORTEX;
			case "nuke" -> Kind.NUKE;
			case "hellfire" -> Kind.HELLFIRE;
			case "maneater" -> Kind.MANEATER;
			case "tsunami" -> Kind.TSUNAMI;
			case "combo" -> Kind.COMBO;
			case "bonk" -> Kind.BONK;
			case "zapped" -> Kind.ZAPPED;
			case "abducted" -> Kind.ABDUCTED;
			case "highscore" -> Kind.HIGHSCORE;
			case "ascended" -> Kind.ASCENDED;
			case "samurai" -> Kind.SAMURAI;
			case "sevens" -> Kind.SEVENS;
			case "shark" -> Kind.SHARK;
			case "swordrain" -> Kind.SWORDRAIN;
			case "volcano" -> Kind.VOLCANO;
			case "kraken" -> Kind.KRAKEN;
			case "fireworks" -> Kind.FIREWORKS;
			default -> null;
		};
	}

	/** The sound event id (assets/velo-client/sounds.json, made by tools/cosmetics/killfx/make_sounds.py). */
	public static String sound(Kind kind) {
		return "velo-client:killfx." + kind.name().toLowerCase(java.util.Locale.ROOT);
	}

	/** The effect's own two colours. */
	public static int[] defaults(Kind kind) {
		return switch (kind) {
			case SHATTER -> new int[] {0xE6F7FF, 0x5CC8FF};
			case ORBITAL -> new int[] {0xF0FBFF, 0xFF4D3D};
			case BLACKHOLE -> new int[] {0xE2B8FF, 0x7A2BFF};
			case PHOENIX -> new int[] {0xFFE17A, 0xFF4A1C};
			case REAPER -> new int[] {0xC8FFEA, 0x1FCF8A};
			case GLITCH -> new int[] {0x3FF0FF, 0xFF3FD8};
			case SUPERNOVA -> new int[] {0xFFF4D6, 0xFF7A3D};
			case FROSTBITE -> new int[] {0xF0FAFF, 0x5CB8FF};
			case METEOR -> new int[] {0xFFD27A, 0xFF4A1C};
			case TORNADO -> new int[] {0xE4F2FF, 0x8FA8C8};
			case GRAVE -> new int[] {0xD8DCE6, 0x8C7CFF};
			case THUNDER -> new int[] {0xF4F8FF, 0x6F8CFF};
			case SHADOW -> new int[] {0x2A1638, 0xFF2A4A};
			case KATANA -> new int[] {0xFFFFFF, 0xFF7FB3};
			case JACKPOT -> new int[] {0xFFF1A8, 0xFFB52E};
			case VOXELBREAK -> new int[] {0xDFFFF4, 0x25C7A0};
			case LINECLEAR -> new int[] {0x35D6F2, 0xA85CF0};
			case CUBEROCKET -> new int[] {0xFFE86B, 0xFF4FA0};
			case GG -> new int[] {0xFFF27A, 0xFFA21F};
			case VORTEX -> new int[] {0xD7B8FF, 0x6A35E8};
			case NUKE -> new int[] {0xFFF3B0, 0xF0621A};
			case HELLFIRE -> new int[] {0xFFE872, 0xE8401C};
			case MANEATER -> new int[] {0xFF5C8A, 0xC42A5C};
			case TSUNAMI -> new int[] {0x8FE0FF, 0x1C6CD0};
			case COMBO -> new int[] {0xFF5C8A, 0xC81E50};
			case BONK -> new int[] {0xFFC22E, 0xD23A3A};
			case ZAPPED -> new int[] {0x68B4FF, 0x3450E0};
			case ABDUCTED -> new int[] {0x5CFF9A, 0xB9C2DA};
			case HIGHSCORE -> new int[] {0x5CFF6A, 0xFF7A1C};
			case ASCENDED -> new int[] {0xFFF3A0, 0xFFD23A};
			case SAMURAI -> new int[] {0xFFE0EE, 0xF05A96};
			case SEVENS -> new int[] {0xFFF3B0, 0xE8303A};
			case SHARK -> new int[] {0x8FE0FF, 0x4E7396};
			case SWORDRAIN -> new int[] {0xD6DEEE, 0x3EA8FF};
			case VOLCANO -> new int[] {0xFFE872, 0xE8401C};
			case KRAKEN -> new int[] {0xBE7CF0, 0x8A44C8};
			case FIREWORKS -> new int[] {0xFFB52E, 0xE8408A};
		};
	}

	/** The colour shown for an effect on cards (or the chosen one). */
	public static int accent(Kind kind, Settings s) {
		return AuraEffects.color(defaults(kind), s, 0.7f, 0, 0);
	}

	/** How long an effect runs (its last particles may linger a little longer). */
	public static float duration(Kind kind) {
		return switch (kind) {
			case PHOENIX, REAPER, SUPERNOVA, GRAVE, TORNADO -> 2.6f;
			case BLACKHOLE, GG -> 2.4f;
			case LINECLEAR, VORTEX -> 2.3f;
			case CUBEROCKET -> 2.1f;
			case NUKE -> 2.5f;
			case HELLFIRE -> 2.2f;
			case MANEATER -> 2.2f;
			case TSUNAMI -> 1.9f;
			case COMBO -> 1.2f;
			case BONK -> 2.1f;
			case ZAPPED -> 2.0f;
			case ABDUCTED -> 2.4f;
			case HIGHSCORE -> 2.1f;
			case ASCENDED -> 2.4f;
			case SAMURAI -> 2.2f;
			case SEVENS -> 2.7f;
			case SHARK -> 1.5f;
			case SWORDRAIN -> 2.0f;
			case VOLCANO -> 2.4f;
			case KRAKEN -> 1.9f;
			case FIREWORKS -> 2.1f;
			default -> 2.2f;
		};
	}

	/** Where a preview camera should look (blocks up) and how much further back than usual it stands - for tall effects. */
	public static float[] previewFraming(Kind kind) {
		return switch (kind) {
			case PHOENIX -> new float[] {2.7f, 1.55f};
			case SUPERNOVA, TORNADO -> new float[] {1.6f, 1.3f};
			case JACKPOT, GRAVE -> new float[] {1.4f, 1f};
			case CUBEROCKET -> new float[] {1.9f, 1.3f};
			case NUKE -> new float[] {2.3f, 1.45f};
			case HELLFIRE -> new float[] {2.0f, 1.25f};
			case MANEATER -> new float[] {1.5f, 1.1f};
			case TSUNAMI -> new float[] {1.7f, 1.2f};
			case COMBO -> new float[] {1.3f, 1.1f};
			case BONK -> new float[] {1.6f, 1.15f};
			case ZAPPED -> new float[] {1.8f, 1.2f};
			case ABDUCTED -> new float[] {2.4f, 1.5f};
			case HIGHSCORE -> new float[] {1.9f, 1.25f};
			case ASCENDED -> new float[] {1.9f, 1.3f};
			case SAMURAI -> new float[] {1.5f, 1.1f};
			case SEVENS -> new float[] {1.9f, 1.25f};
			case SHARK -> new float[] {1.8f, 1.2f};
			case SWORDRAIN -> new float[] {1.7f, 1.2f};
			case VOLCANO -> new float[] {2.2f, 1.4f};
			case KRAKEN -> new float[] {1.7f, 1.25f};
			case FIREWORKS -> new float[] {2.5f, 1.5f};
			case VOXELBREAK, LINECLEAR, GG, VORTEX -> new float[] {1.2f, 1f};
			default -> new float[] {1.6f, 1f};
		};
	}

	/** The moment that shows an effect best (seconds in) - for still pictures of it. */
	public static float highlight(Kind kind) {
		return switch (kind) {
			case SHATTER, KATANA -> 0.25f;
			case THUNDER -> 0.12f;
			case ORBITAL -> 0.55f;
			case SUPERNOVA, METEOR -> 0.65f;
			case REAPER -> 0.6f;
			case PHOENIX -> 1.6f;
			case GRAVE -> 1.2f;
			case VOXELBREAK -> 0.45f;
			case LINECLEAR -> 0.68f;
			case CUBEROCKET, VORTEX -> 0.95f;
			case GG -> 0.9f;
			case NUKE -> 1.0f;
			case HELLFIRE -> 1.05f;
			case MANEATER -> 0.4f;
			case TSUNAMI -> 0.62f;
			case COMBO -> 0.7f;
			case BONK -> 0.62f;
			case ZAPPED -> 0.4f;
			case ABDUCTED -> 0.8f;
			case HIGHSCORE -> 0.82f;
			case ASCENDED -> 1.1f;
			case SAMURAI -> 0.62f;
			case SEVENS -> 1.35f;
			case SHARK -> 0.34f;
			case SWORDRAIN -> 0.85f;
			case VOLCANO -> 1.0f;
			case KRAKEN -> 0.6f;
			case FIREWORKS -> 0.95f;
			default -> 1.0f;
		};
	}

	private static float sin(float a) {
		return (float) Math.sin(a);
	}

	private static float cos(float a) {
		return (float) Math.cos(a);
	}

	private static float clamp01(float x) {
		return Math.max(0, Math.min(1, x));
	}

	private static float ease(float x) {
		x = clamp01(x);
		return x * x * (3 - 2 * x);
	}

	private static float easeOut(float x) {
		x = clamp01(x);
		return 1 - (1 - x) * (1 - x) * (1 - x);
	}

	/** 0 before {@code from}, then 1 fading to 0 over {@code length}. */
	private static float fadeAfter(float t, float from, float length) {
		return t < from ? 0 : clamp01(1 - (t - from) / length);
	}

	/** A particle, relative to the victim's feet. */
	private static final class P {
		float x;
		float y;
		float z;
		float vx;
		float vy;
		float vz;
		float age;
		float life;
		float size;
		float rot;
		float spin;
		float seed;
		int role;
		float gravity;
		float drag;
		boolean bounce;
		/** The voxel effects' cubes: tipped by this much, still until {@code hold}, where between the two colours, which piece. */
		float tilt;
		float hold;
		float tone;
		int pick;
	}

	/** Particle roles. */
	private static final int SHARD_BIT = 1;
	private static final int SPARK = 2;
	private static final int SMOKE_PUFF = 3;
	private static final int EMBER = 4;
	private static final int INFALL = 5;
	private static final int FEATHER_BIT = 6;
	private static final int PIXEL_BIT = 7;
	private static final int BINARY = 8;
	private static final int SNOW = 9;
	private static final int WISP = 10;
	private static final int CHAIN = 11;
	private static final int ROCK = 12;
	private static final int SPIRAL = 13;
	private static final int DIRT = 14;
	private static final int FOG = 15;
	private static final int DARK = 16;
	private static final int PETAL_BIT = 17;
	private static final int COIN_BIT = 18;
	private static final int VOXEL = 19;

	/** One playing kill effect. Not thread-safe - one thread updates and draws it. */
	public static final class Burst {
		private final Kind kind;
		private final Random random;
		private final long seed;
		private final List<P> particles = new ArrayList<>();
		private float time;
		private float before;
		/** Towards whoever watches (x, z), for things that face you (gravestone, slashes, 7-7-7). */
		private float faceX = 0;
		private float faceZ = 1;

		public Burst(Kind kind, long seed) {
			this.kind = kind;
			this.seed = seed;
			this.random = new Random(seed);
		}

		public Kind kind() {
			return kind;
		}

		/** Turns the parts that face the viewer towards (dx, dz) from the victim. */
		public Burst facing(double dx, double dz) {
			turn(dx, dz);
			return this;
		}

		private void turn(double dx, double dz) {
			double l = Math.sqrt(dx * dx + dz * dz);
			if (l > 1e-4) {
				faceX = (float) (dx / l);
				faceZ = (float) (dz / l);
			}
		}

		/**
		 * A card facing the viewer, centred at (x, y, z), {@code w} x {@code h}, turned by {@code rot} in its plane;
		 * {@code mirrored} for the atlas cells drawn mirrored (the code glyphs).
		 */
		private void card(Out out, float x, float y, float z, float w, float h, float rot, int cell, int rgb, float alpha) {
			card(out, x, y, z, w, h, rot, cell, rgb, alpha, false);
		}

		private void card(Out out, float x, float y, float z, float w, float h, float rot, int cell, int rgb, float alpha, boolean mirrored) {
			// The viewer's right and up.
			float rx = faceZ * (mirrored ? -1 : 1);
			float rz = -faceX * (mirrored ? -1 : 1);
			float c = cos(rot);
			float sn = sin(rot);
			// Half-axes across (u) and up (v), turned in the card's plane.
			float ux = rx * c * w / 2;
			float uy = sn * w / 2;
			float uz = rz * c * w / 2;
			float vx = -rx * sn * h / 2;
			float vy = c * h / 2;
			float vz = -rz * sn * h / 2;
			out.quad(new float[] {x - ux + vx, y - uy + vy, z - uz + vz, x - ux - vx, y - uy - vy, z - uz - vz, x + ux - vx, y + uy - vy, z + uz - vz,
					x + ux + vx, y + uy + vy, z + uz + vz}, cell, rgb, alpha);
		}

		public float time() {
			return time;
		}

		public boolean done() {
			return time > duration(kind) + 0.6f || time > duration(kind) && particles.isEmpty();
		}

		private float rnd(float min, float max) {
			return min + random.nextFloat() * (max - min);
		}

		/** True once, on the step that passes {@code mark}. */
		private boolean at(float mark) {
			return before < mark && time >= mark || mark == 0 && before == 0 && time > 0 && !started;
		}

		private boolean started;

		private P add(float x, float y, float z, float life, float size, int role) {
			P p = new P();
			p.x = x;
			p.y = y;
			p.z = z;
			p.life = life;
			p.size = size;
			p.role = role;
			p.seed = random.nextFloat();
			if (particles.size() < 600) {
				particles.add(p);
			}
			return p;
		}

		private int color(Settings s, float f, float hue) {
			return AuraEffects.color(defaults(kind), s, f, hue, time);
		}

		/** Advances by {@code dt} seconds. */
		public void update(float dt, Settings s) {
			if (dt <= 0) {
				return;
			}
			before = time;
			time += dt;
			timeline(s);
			started = true;
			for (int i = particles.size() - 1; i >= 0; i--) {
				P p = particles.get(i);
				p.age += dt;
				if (p.age >= p.life) {
					particles.remove(i);
					continue;
				}
				move(p, dt);
			}
		}

		private void move(P p, float t) {
			if (p.role == VOXEL) {
				if (p.age < p.hold) {
					return;
				}
				p.vy -= p.gravity * t;
				p.x += p.vx * t;
				p.y += p.vy * t;
				p.z += p.vz * t;
				if (p.y <= p.size && p.vy < 0) {
					p.y = p.size;
					if (p.vy > -1.4f) {
						// Lying still: slid to a stop, flat on a side.
						p.vy = 0;
						float k = Math.max(0, 1 - 9 * t);
						p.vx *= k;
						p.vz *= k;
						p.spin *= k;
						float flat = Math.round(p.tilt / (TAU / 4)) * (TAU / 4);
						p.tilt += (flat - p.tilt) * Math.min(1, 14 * t);
					} else {
						p.vy = -p.vy * 0.42f;
						p.vx *= 0.5f;
						p.vz *= 0.5f;
						p.spin *= 0.5f;
					}
				} else {
					p.tilt += p.spin * 0.8f * t;
				}
				p.rot += p.spin * t;
				return;
			}
			if (p.role == INFALL) {
				// Pulled into the middle (1 block up), faster as it gets closer, swirling round.
				float dx = -p.x;
				float dy = 1.0f - p.y;
				float dz = -p.z;
				float d = Math.max(0.05f, (float) Math.sqrt(dx * dx + dy * dy + dz * dz));
				if (d < 0.12f) {
					p.age = p.life;
					return;
				}
				float pull = (kind == Kind.SUPERNOVA ? 9 : 5) / (0.3f + d);
				p.vx += (dx / d * pull - dz / d * 2.5f) * t;
				p.vy += dy / d * pull * t;
				p.vz += (dz / d * pull + dx / d * 2.5f) * t;
				p.vx *= 1 - 1.2f * t;
				p.vy *= 1 - 1.2f * t;
				p.vz *= 1 - 1.2f * t;
			}
			if (p.role == WISP) {
				// Spiralling up round the middle.
				float w = 2.2f * t;
				float x = p.x * cos(w) - p.z * sin(w);
				p.z = p.x * sin(w) + p.z * cos(w);
				p.x = x;
			}
			if (p.role == SPIRAL) {
				// Whirled round and up the funnel, held at its width for that height.
				float r = (float) Math.sqrt(p.x * p.x + p.z * p.z);
				float a = (float) Math.atan2(p.z, p.x) + 7 * t;
				float want = 0.25f + 0.4f * p.y;
				if (time > 1.9f) {
					want += (time - 1.9f) * 4;
				}
				r += (want - r) * Math.min(1, 3 * t);
				p.x = r * cos(a);
				p.z = r * sin(a);
				p.y += p.vy * t;
				p.rot += p.spin * t;
				return;
			}
			if (p.role == PETAL_BIT && p.age > 0.6f) {
				p.vx += sin(p.age * 2.3f + p.seed * 20) * 0.6f * t;
				p.vz += cos(p.age * 1.9f + p.seed * 13) * 0.6f * t;
			}
			if (p.role == SNOW || p.role == FEATHER_BIT) {
				p.vx = sin(p.age * 2.1f + p.seed * 20) * 0.25f;
				p.vz = cos(p.age * 1.7f + p.seed * 13) * 0.25f;
			}
			if (p.role == PIXEL_BIT && p.age < p.spin) {
				// Glitch pixels hold still until their delay runs out.
				return;
			}
			p.vy -= p.gravity * t;
			if (p.drag > 0) {
				float k = Math.max(0, 1 - p.drag * t);
				p.vx *= k;
				p.vy *= k;
				p.vz *= k;
			}
			p.x += p.vx * t;
			p.y += p.vy * t;
			p.z += p.vz * t;
			if (p.bounce && p.y < 0.02f && p.vy < 0) {
				p.y = 0.02f;
				p.vy = -p.vy * 0.35f;
				p.vx *= 0.6f;
				p.vz *= 0.6f;
				p.spin *= 0.5f;
			}
			if (p.role == SHARD_BIT || p.role == FEATHER_BIT || p.role == ROCK || p.role == PETAL_BIT) {
				p.rot += p.spin * t + (p.role == ROCK && p.y > 0.05f ? 6 * t : 0);
			}
		}

		// ---- Timelines: what spawns when ----

		private void timeline(Settings s) {
			switch (kind) {
				case SHATTER -> {
					if (at(0)) {
						for (int k = 0; k < 60; k++) {
							float a = rnd(0, TAU);
							float r = rnd(0, 0.3f);
							P p = add(r * cos(a), rnd(0.1f, 1.8f), r * sin(a), rnd(1.6f, 2.3f), rnd(0.1f, 0.22f), SHARD_BIT);
							float v = rnd(1.6f, 3.8f);
							p.vx = cos(a) * v;
							p.vz = sin(a) * v;
							p.vy = rnd(1f, 3.8f);
							p.gravity = 9.8f;
							p.bounce = true;
							p.drag = 0.4f;
							p.spin = rnd(-14, 14);
							p.rot = rnd(0, TAU);
						}
						sparks(30, 0.9f, 3.5f, 0.9f);
					}
				}
				case ORBITAL -> {
					if (at(0.38f)) {
						sparks(50, 0.1f, 6f, 1.3f);
						for (int k = 0; k < 18; k++) {
							float a = rnd(0, TAU);
							float r = rnd(0.2f, 1.4f);
							P p = add(r * cos(a), 0.15f, r * sin(a), rnd(1.4f, 2.2f), rnd(0.35f, 0.6f), SMOKE_PUFF);
							p.vy = rnd(0.3f, 0.8f);
							p.vx = cos(a) * rnd(0.3f, 0.8f);
							p.vz = sin(a) * rnd(0.3f, 0.8f);
							p.drag = 1.2f;
							p.rot = rnd(0, TAU);
						}
					}
					if (time > 0.38f && time < 1.4f) {
						embers(s, 30, 1.2f);
					}
				}
				case BLACKHOLE -> {
					if (time < 1.6f) {
						for (int k = 0; k < (int) (time * 120) - (int) (before * 120); k++) {
							float u = rnd(-1, 1);
							float a = rnd(0, TAU);
							float rr = (float) Math.sqrt(1 - u * u);
							float d = rnd(2.2f, 3.4f);
							P p = add(rr * cos(a) * d, 1.0f + u * d * 0.6f, rr * sin(a) * d, 2f, rnd(0.04f, 0.08f), INFALL);
							p.vx = -rr * sin(a) * 1.2f;
							p.vz = rr * cos(a) * 1.2f;
						}
					}
					if (at(1.75f)) {
						sparks(40, 1.0f, 5f, 1.2f);
					}
				}
				case PHOENIX -> {
					if (at(0)) {
						for (int k = 0; k < 30; k++) {
							float a = rnd(0, TAU);
							P p = add(rnd(-0.2f, 0.2f), rnd(0.1f, 0.6f), rnd(-0.2f, 0.2f), rnd(0.6f, 1.1f), rnd(0.1f, 0.2f), EMBER);
							float v = rnd(1f, 2.5f);
							p.vx = cos(a) * v;
							p.vz = sin(a) * v;
							p.vy = rnd(0.5f, 2f);
							p.drag = 2f;
						}
					}
					if (at(PHOENIX_RISE)) {
						sparks(60, 1.3f, 6f, 1.1f);
					}
					if (time > PHOENIX_RISE && time < PHOENIX_GONE) {
						// Embers and now and then a burning feather falling from the bird.
						float[] b = phoenixAt(time);
						int n = (int) (time * 70) - (int) (before * 70);
						for (int k = 0; k < n; k++) {
							P p = add(b[0] + rnd(-0.9f, 0.9f), b[1] + rnd(-0.6f, 0.3f), b[2] + rnd(-0.9f, 0.9f), rnd(0.6f, 1.2f), rnd(0.05f, 0.11f), EMBER);
							p.vy = -rnd(0.2f, 0.9f);
							p.drag = 1f;
						}
						if ((int) (time * 7) != (int) (before * 7)) {
							P p = add(b[0] + rnd(-0.8f, 0.8f), b[1], b[2] + rnd(-0.8f, 0.8f), rnd(1.6f, 2.2f), rnd(0.14f, 0.2f), FEATHER_BIT);
							p.vy = -0.7f;
							p.spin = rnd(-3, 3);
						}
					}
					if (at(PHOENIX_GONE)) {
						// It bursts into sparks high above.
						float[] b = phoenixAt(PHOENIX_GONE);
						for (int k = 0; k < 70; k++) {
							float u = rnd(-1, 1);
							float a = rnd(0, TAU);
							float rr = (float) Math.sqrt(1 - u * u);
							P p = add(b[0], b[1], b[2], rnd(0.7f, 1.3f), rnd(0.05f, 0.09f), SPARK);
							float v = rnd(2f, 5f);
							p.vx = rr * cos(a) * v;
							p.vy = u * v;
							p.vz = rr * sin(a) * v;
							p.gravity = 3f;
							p.drag = 1.4f;
						}
					}
				}
				case REAPER -> {
					if (time > 0.3f && time < 2.2f) {
						int n = (int) (time * 18) - (int) (before * 18);
						for (int k = 0; k < n; k++) {
							float a = rnd(0, TAU);
							float r = rnd(0.5f, 1.1f);
							P p = add(r * cos(a), rnd(0, 0.4f), r * sin(a), rnd(1.4f, 2f), rnd(0.05f, 0.09f), WISP);
							p.vy = rnd(0.8f, 1.4f);
						}
					}
					if (at(0.95f)) {
						// The chains snap: their links fall.
						for (int c = 0; c < 2; c++) {
							for (int k = 0; k < 7; k++) {
								float[] q = chainPoint(c, k / 7f, 0.95f);
								P p = add(q[0], q[1], q[2], rnd(0.8f, 1.2f), 0.06f, CHAIN);
								p.vx = rnd(-0.8f, 0.8f);
								p.vy = rnd(0.5f, 1.5f);
								p.vz = rnd(-0.8f, 0.8f);
								p.gravity = 9f;
								p.bounce = true;
								p.rot = c * 0.5f + k * 0.4f;
							}
						}
					}
				}
				case GLITCH -> {
					if (at(0)) {
						// The body as pixels: legs, body, arms, head.
						float[][] boxes = {{-0.25f, 0, -0.12f, 0.25f, 0.75f, 0.12f}, {-0.25f, 0.75f, -0.12f, 0.25f, 1.5f, 0.12f},
								{-0.5f, 0.75f, -0.12f, -0.25f, 1.5f, 0.12f}, {0.25f, 0.75f, -0.12f, 0.5f, 1.5f, 0.12f}, {-0.25f, 1.5f, -0.25f, 0.25f, 2f, 0.25f}};
						for (float[] b : boxes) {
							for (float x = b[0] + 0.0625f; x < b[3]; x += 0.125f) {
								for (float y = b[1] + 0.0625f; y < b[4]; y += 0.125f) {
									for (float z = b[2] + 0.0625f; z < b[5]; z += 0.125f) {
										if (random.nextFloat() > 0.55f) {
											continue;
										}
										P p = add(x, y, z, rnd(1.4f, 2.1f), 0.06f, PIXEL_BIT);
										// Top first: the body dissolves from the head down.
										p.spin = (2.1f - y) * 0.35f + rnd(0, 0.15f);
										p.vx = rnd(-0.5f, 0.5f);
										p.vy = rnd(0.6f, 1.6f);
										p.vz = rnd(-0.5f, 0.5f);
										p.life += p.spin;
									}
								}
							}
						}
					}
					if (time < 1.6f) {
						int n = (int) (time * 26) - (int) (before * 26);
						for (int k = 0; k < n; k++) {
							float a = rnd(0, TAU);
							float r = rnd(0.5f, 1.1f);
							P p = add(r * cos(a), rnd(1.8f, 2.6f), r * sin(a), rnd(0.8f, 1.2f), 0.1f, BINARY);
							p.vy = -rnd(1.5f, 2.5f);
							p.rot = a;
						}
					}
				}
				case SUPERNOVA -> {
					if (time < 0.45f) {
						int n = (int) (time * 220) - (int) (before * 220);
						for (int k = 0; k < n; k++) {
							float u = rnd(-1, 1);
							float a = rnd(0, TAU);
							float rr = (float) Math.sqrt(1 - u * u);
							float d = rnd(1.4f, 2.2f);
							add(rr * cos(a) * d, 1.0f + u * d * 0.7f, rr * sin(a) * d, 0.5f, rnd(0.04f, 0.07f), INFALL);
						}
					}
					if (at(0.45f)) {
						sparks(70, 1.0f, 7f, 1.6f);
						for (int k = 0; k < 14; k++) {
							float u = rnd(-0.6f, 0.6f);
							float a = rnd(0, TAU);
							P p = add(0, 1, 0, rnd(1.6f, 2.2f), rnd(0.5f, 0.9f), SMOKE_PUFF);
							float v = rnd(1.2f, 2.4f);
							p.vx = cos(a) * v;
							p.vy = u * v;
							p.vz = sin(a) * v;
							p.drag = 2f;
							p.rot = rnd(0, TAU);
						}
					}
				}
				case FROSTBITE -> {
					if (at(1.3f)) {
						for (int k = 0; k < 34; k++) {
							float a = rnd(0, TAU);
							float r = rnd(0.1f, 1.2f);
							P p = add(r * cos(a), rnd(0.1f, 1.8f), r * sin(a), rnd(1.2f, 1.8f), rnd(0.06f, 0.14f), SHARD_BIT);
							float v = rnd(1.5f, 4f);
							p.vx = cos(a) * v;
							p.vz = sin(a) * v;
							p.vy = rnd(1f, 3f);
							p.gravity = 9.8f;
							p.bounce = true;
							p.drag = 0.5f;
							p.spin = rnd(-12, 12);
							p.rot = rnd(0, TAU);
						}
						for (int k = 0; k < 10; k++) {
							float a = rnd(0, TAU);
							P p = add(rnd(-0.4f, 0.4f), rnd(0.2f, 1.6f), rnd(-0.4f, 0.4f), rnd(1.4f, 2f), rnd(0.4f, 0.7f), SMOKE_PUFF);
							p.vx = cos(a) * rnd(0.4f, 1f);
							p.vz = sin(a) * rnd(0.4f, 1f);
							p.vy = 0.2f;
							p.drag = 1.5f;
							p.rot = rnd(0, TAU);
						}
						sparks(30, 1.0f, 3f, 0.8f);
					}
					int n = (int) (time * 20) - (int) (before * 20);
					for (int k = 0; k < n && time < 2.4f; k++) {
						float a = rnd(0, TAU);
						float r = rnd(0, 1.4f);
						P p = add(r * cos(a), rnd(2f, 2.6f), r * sin(a), rnd(1.8f, 2.6f), rnd(0.03f, 0.05f), SNOW);
						p.vy = -rnd(0.4f, 0.7f);
					}
				}
				case METEOR -> {
					if (time < METEOR_HIT) {
						float[] m = meteorAt(time);
						int n = (int) (time * 90) - (int) (before * 90);
						for (int k = 0; k < n; k++) {
							P p = add(m[0] + rnd(-0.15f, 0.15f), m[1] + rnd(-0.15f, 0.15f), m[2] + rnd(-0.15f, 0.15f), rnd(0.4f, 0.9f), rnd(0.08f, 0.16f), EMBER);
							p.vy = rnd(-0.3f, 0.3f);
							p.drag = 1f;
						}
						if ((int) (time * 30) != (int) (before * 30)) {
							P p = add(m[0], m[1], m[2], rnd(0.9f, 1.4f), rnd(0.3f, 0.5f), DARK);
							p.vy = 0.2f;
							p.rot = rnd(0, TAU);
						}
					}
					if (at(METEOR_HIT)) {
						for (int k = 0; k < 34; k++) {
							float a = rnd(0, TAU);
							P p = add(rnd(-0.3f, 0.3f), 0.3f, rnd(-0.3f, 0.3f), rnd(1.4f, 2.1f), rnd(0.06f, 0.13f), ROCK);
							float v = rnd(2f, 5f);
							p.vx = cos(a) * v;
							p.vz = sin(a) * v;
							p.vy = rnd(2.5f, 6f);
							p.gravity = 11f;
							p.bounce = true;
							p.rot = rnd(0, TAU);
						}
						sparks(50, 0.3f, 6f, 1.2f);
						for (int k = 0; k < 18; k++) {
							float a = rnd(0, TAU);
							P p = add(rnd(-0.4f, 0.4f), rnd(0.2f, 0.8f), rnd(-0.4f, 0.4f), rnd(1.5f, 2.2f), rnd(0.45f, 0.8f), DARK);
							p.vx = cos(a) * rnd(0.6f, 1.6f);
							p.vz = sin(a) * rnd(0.6f, 1.6f);
							p.vy = rnd(0.5f, 1.4f);
							p.drag = 1.6f;
							p.rot = rnd(0, TAU);
						}
					}
				}
				case TORNADO -> {
					if (time < 2.0f) {
						int n = (int) (time * 45) - (int) (before * 45);
						for (int k = 0; k < n; k++) {
							float a = rnd(0, TAU);
							float r = rnd(0.3f, 1.1f);
							P p = add(r * cos(a), 0.05f, r * sin(a), rnd(1.3f, 2f), rnd(0.04f, 0.09f), SPIRAL);
							p.vy = rnd(1.2f, 2.2f);
							p.rot = rnd(0, TAU);
							p.spin = rnd(-8, 8);
						}
						if ((int) (time * 14) != (int) (before * 14)) {
							float a = rnd(0, TAU);
							P p = add(0.6f * cos(a), 0.1f, 0.6f * sin(a), rnd(1f, 1.5f), rnd(0.35f, 0.55f), FOG);
							p.vx = cos(a) * 0.8f;
							p.vz = sin(a) * 0.8f;
							p.drag = 1.2f;
							p.rot = rnd(0, TAU);
						}
					}
				}
				case GRAVE -> {
					if (at(0)) {
						for (int k = 0; k < 30; k++) {
							float a = rnd(0, TAU);
							P p = add(rnd(-0.3f, 0.3f), 0.05f, rnd(-0.3f, 0.3f), rnd(0.8f, 1.3f), rnd(0.04f, 0.08f), DIRT);
							float v = rnd(0.5f, 1.8f);
							p.vx = cos(a) * v;
							p.vz = sin(a) * v;
							p.vy = rnd(1.5f, 3.5f);
							p.gravity = 9.8f;
							p.bounce = true;
						}
					}
					if (time < 2.2f && (int) (time * 8) != (int) (before * 8)) {
						float a = rnd(0, TAU);
						float r = rnd(0.3f, 1.2f);
						P p = add(r * cos(a), 0.1f, r * sin(a), rnd(1.6f, 2.2f), rnd(0.4f, 0.7f), FOG);
						p.vx = rnd(-0.2f, 0.2f);
						p.vz = rnd(-0.2f, 0.2f);
						p.rot = rnd(0, TAU);
					}
				}
				case THUNDER -> {
					for (int i = 0; i < 3; i++) {
						if (at(STRIKES[i])) {
							float[] g = strikeAt(i);
							sparksAt(g[0], g[1], 26, 4.5f, 0.9f);
						}
					}
				}
				case SHADOW -> {
					if (time < 1.7f) {
						int n = (int) (time * 16) - (int) (before * 16);
						for (int k = 0; k < n; k++) {
							float a = rnd(0, TAU);
							float r = rnd(0, 0.8f);
							P p = add(r * cos(a), rnd(0, 0.5f), r * sin(a), rnd(1.2f, 1.8f), rnd(0.45f, 0.8f), DARK);
							p.vy = rnd(0.3f, 0.8f);
							p.vx = cos(a) * 0.3f;
							p.vz = sin(a) * 0.3f;
							p.drag = 0.8f;
							p.rot = rnd(0, TAU);
						}
					}
				}
				case KATANA -> {
					if (at(0.34f)) {
						for (int k = 0; k < 75; k++) {
							float a = rnd(0, TAU);
							P p = add(rnd(-0.25f, 0.25f), rnd(0.2f, 1.8f), rnd(-0.25f, 0.25f), rnd(1.9f, 2.5f), rnd(0.06f, 0.1f), PETAL_BIT);
							float v = rnd(1f, 3.2f);
							p.vx = cos(a) * v;
							p.vz = sin(a) * v;
							p.vy = rnd(0.5f, 2.5f);
							p.gravity = 1.2f;
							p.drag = 1.8f;
							p.rot = rnd(0, TAU);
							p.spin = rnd(-6, 6);
						}
					}
				}
				case JACKPOT -> {
					if (time > 0.3f && time < 1.3f) {
						int n = (int) (time * 60) - (int) (before * 60);
						for (int k = 0; k < n; k++) {
							float a = rnd(0, TAU);
							P p = add(rnd(-0.15f, 0.15f), 1.2f, rnd(-0.15f, 0.15f), rnd(1.4f, 2f), rnd(0.09f, 0.13f), COIN_BIT);
							float v = rnd(0.4f, 1.8f);
							p.vx = cos(a) * v;
							p.vz = sin(a) * v;
							p.vy = rnd(3.5f, 5.5f);
							p.gravity = 9.8f;
							p.bounce = true;
							p.spin = rnd(8, 16);
						}
					}
					if (at(0.3f)) {
						sparks(40, 1.2f, 4f, 1f);
					}
				}
				case VOXELBREAK -> {
					if (at(0)) {
						breakBody();
					}
				}
				case LINECLEAR -> lineClearCrumbs();
				case CUBEROCKET, GG, VORTEX, HELLFIRE, ZAPPED, ABDUCTED, ASCENDED, SAMURAI, SEVENS, SHARK, FIREWORKS -> {
				}
				case NUKE -> {
					if (at(0.36f)) {
						crumbs(16, 0.5f, 5f, 0.09f);
					}
				}
				case MANEATER -> {
					if (at(1.52f)) {
						crumbs(7, 1.9f, 3f, 0.08f);
					}
				}
				case TSUNAMI -> {
					if (at(0.74f)) {
						crumbs(18, 0.6f, 4.5f, 0.07f);
					}
				}
				case COMBO -> {
					if (at(0.66f)) {
						crumbs(12, 1f, 3f, 0.06f);
					}
				}
				case BONK -> {
					if (at(0.38f)) {
						crumbs(10, 0.1f, 3f, 0.07f);
					}
				}
				case HIGHSCORE -> {
					if (at(0.66f)) {
						crumbs(12, 1f, 4f, 0.09f);
					}
				}
				case SWORDRAIN -> {
					if (at(0.8f)) {
						crumbs(16, 0.1f, 4.5f, 0.08f);
					}
				}
				case VOLCANO -> {
					if (at(0.4f)) {
						crumbs(12, 2.2f, 4f, 0.08f);
					}
				}
				case KRAKEN -> {
					if (at(0.86f)) {
						crumbs(16, 0.2f, 4.5f, 0.08f);
					}
				}
			}
		}

		private void sparks(int n, float y, float speed, float life) {
			for (int k = 0; k < n; k++) {
				float u = rnd(-0.4f, 1f);
				float a = rnd(0, TAU);
				float rr = (float) Math.sqrt(1 - u * u);
				P p = add(0, y, 0, rnd(life * 0.6f, life), rnd(0.04f, 0.08f), SPARK);
				float v = rnd(speed * 0.4f, speed);
				p.vx = rr * cos(a) * v;
				p.vy = u * v;
				p.vz = rr * sin(a) * v;
				p.gravity = 4f;
				p.drag = 1.4f;
			}
		}

		private void embers(Settings s, int perSecond, float radius) {
			int n = (int) (time * perSecond) - (int) (before * perSecond);
			for (int k = 0; k < n; k++) {
				float a = rnd(0, TAU);
				float r = rnd(0, radius);
				P p = add(r * cos(a), rnd(0, 0.3f), r * sin(a), rnd(0.8f, 1.4f), rnd(0.03f, 0.06f), EMBER);
				p.vy = rnd(0.8f, 1.8f);
			}
		}

		// ---- Drawing ----

		/** Draws the effect around the victim's feet. */
		public void draw(Settings s, Out out) {
			switch (kind) {
				case SHATTER -> drawShatter(s, out);
				case ORBITAL -> drawOrbital(s, out);
				case BLACKHOLE -> drawBlackHole(s, out);
				case PHOENIX -> drawPhoenix(s, out);
				case REAPER -> drawReaper(s, out);
				case GLITCH -> drawGlitch(s, out);
				case SUPERNOVA -> drawSupernova(s, out);
				case FROSTBITE -> drawFrostbite(s, out);
				case METEOR -> drawMeteor(s, out);
				case TORNADO -> drawTornado(s, out);
				case GRAVE -> drawGrave(s, out);
				case THUNDER -> drawThunder(s, out);
				case SHADOW -> drawShadow(s, out);
				case KATANA -> drawKatana(s, out);
				case JACKPOT -> drawJackpot(s, out);
				case VOXELBREAK -> {
				}
				case LINECLEAR -> drawLineClear(s, out);
				case CUBEROCKET -> drawCubeRocket(s, out);
				case GG -> drawGg(s, out);
				case VORTEX -> drawVortex(s, out);
				case NUKE -> drawNuke(s, out);
				case HELLFIRE -> drawHellfire(s, out);
				case MANEATER -> drawManeater(s, out);
				case TSUNAMI -> drawTsunami(s, out);
				case COMBO -> drawCombo(s, out);
				case BONK -> drawBonk(s, out);
				case ZAPPED -> drawZapped(s, out);
				case ABDUCTED -> drawAbducted(s, out);
				case HIGHSCORE -> drawHighscore(s, out);
				case ASCENDED -> drawAscended(s, out);
				case SAMURAI -> drawSamurai(s, out);
				case SEVENS -> drawSevens(s, out);
				case SHARK -> drawShark(s, out);
				case SWORDRAIN -> drawSwordrain(s, out);
				case VOLCANO -> drawVolcano(s, out);
				case KRAKEN -> drawKraken(s, out);
				case FIREWORKS -> drawFireworks(s, out);
			}
			for (P p : particles) {
				drawParticle(p, s, out);
			}
			drawVoxels(out);
		}

		private void drawParticle(P p, Settings s, Out out) {
			float f = p.age / p.life;
			float fade = clamp01(Math.min(p.age * 8, (p.life - p.age) * 2.5f));
			switch (p.role) {
				case SHARD_BIT -> {
					int c = color(s, p.seed * 0.8f, p.seed);
					out.sprite(p.x, p.y, p.z, p.size * 1.8f, c, fade * 0.18f, GLOW);
					out.sprite(p.x, p.y, p.z, p.size, mix(c, 0xFFFFFF, 0.2f), fade, SHARD | UPRIGHT, p.rot);
				}
				case SPARK -> {
					int c = mix(0xFFFFFF, color(s, 0.4f + 0.6f * f, p.seed), Math.min(1, p.age * 4));
					out.beam(p.x, p.y, p.z, p.x - p.vx * 0.05f, p.y - p.vy * 0.05f, p.z - p.vz * 0.05f, p.size * 0.7f, c, (1 - f) * 0.6f);
					out.sprite(p.x, p.y, p.z, p.size * (1 - 0.5f * f), c, 1 - f, SPARKLE);
				}
				case SMOKE_PUFF -> {
					int c = kind == Kind.ORBITAL ? mix(color(s, 0.6f, p.seed), 0x1A1A1E, 0.8f)
							: kind == Kind.FROSTBITE ? mix(color(s, 0f, p.seed), 0xFFFFFF, 0.5f) : color(s, 0.4f + 0.6f * f, p.seed);
					float alpha = kind == Kind.ORBITAL ? 0.55f : 0.3f;
					out.sprite(p.x, p.y, p.z, p.size * (0.6f + 0.8f * f), c, fade * alpha * (1 - f), SMOKE, p.rot + p.age * 0.5f);
				}
				case EMBER -> {
					int c = color(s, Math.min(1, f * 1.3f), p.seed);
					out.sprite(p.x, p.y, p.z, p.size * (1 - 0.5f * f), c, (float) Math.pow(1 - f, 1.2) * (0.7f + 0.3f * sin(p.age * 30 + p.seed * 40)), GLOW);
				}
				case INFALL -> {
					int c = color(s, 0.3f + 0.5f * p.seed, p.seed);
					float a = clamp01(p.age * 5);
					out.beam(p.x, p.y, p.z, p.x - p.vx * 0.06f, p.y - p.vy * 0.06f, p.z - p.vz * 0.06f, p.size * 0.8f, c, a * 0.55f);
					out.sprite(p.x, p.y, p.z, p.size, mix(c, 0xFFFFFF, 0.3f), a, GLOW);
				}
				case FEATHER_BIT -> card(out, p.x, p.y, p.z, p.size, p.size * 2, p.rot, AuraEffects.cell(FEATHER), color(s, 0.3f, p.seed), fade);
				case PIXEL_BIT -> {
					boolean going = p.age >= p.spin;
					float g = going ? (p.age - p.spin) / (p.life - p.spin) : 0;
					// Snapped to a coarse grid, jittering - and split into its colours.
					float jx = going && ((int) (p.age * 20 + p.seed * 7)) % 3 == 0 ? 0.04f : 0;
					float a = going ? 1 - g : 1;
					float split = 0.025f + 0.04f * g;
					int c0 = color(s, 0f, p.seed);
					int c1 = color(s, 1f, p.seed);
					out.sprite(p.x + jx - split, p.y, p.z, p.size, c0, a * 0.7f, PIXEL);
					out.sprite(p.x + jx + split, p.y, p.z, p.size, c1, a * 0.7f, PIXEL);
					out.sprite(p.x + jx, p.y, p.z, p.size * 0.8f, 0xFFFFFF, a * (going ? 0.5f : 0.85f), PIXEL);
				}
				case BINARY -> {
					int g = ((int) (p.seed * 2 + p.age * 8)) % 2;
					float nx = cos(p.rot);
					float nz = sin(p.rot);
					out.panel(p.x, p.y, p.z, 0.14f, 0.14f, nx, nz, CELL_GLYPH + g, color(s, p.seed, p.seed), fade * 0.9f);
					out.panel(p.x, p.y, p.z, 0.14f, 0.14f, -nz, nx, CELL_GLYPH + g, color(s, p.seed, p.seed), fade * 0.7f);
				}
				case SNOW -> out.sprite(p.x, p.y, p.z, p.size, color(s, 0.1f, p.seed), fade * 0.9f, p.seed < 0.4f ? STAR : GLOW);
				case WISP -> out.sprite(p.x, p.y, p.z, p.size * (1 - 0.4f * f), color(s, 0.3f + 0.6f * f, p.seed), fade * (0.6f + 0.4f * sin(p.age * 12 + p.seed * 30)), GLOW);
				case CHAIN -> out.sprite(p.x, p.y, p.z, p.size, color(s, 0.6f, 0), fade * 0.9f, HALO | UPRIGHT, p.rot);
				case ROCK -> {
					// Glowing hot as it flies, cooling to dark rock.
					int c = mix(mix(color(s, 0.5f, p.seed), 0xFFFFFF, 0.2f), 0x2A2420, clamp01(p.age * 1.4f));
					out.sprite(p.x, p.y, p.z, p.size, c, fade, PIXEL, p.rot);
					if (p.age < 0.5f) {
						out.sprite(p.x, p.y, p.z, p.size * 2.5f, color(s, 0.8f, p.seed), 0.4f * (1 - p.age * 2), GLOW);
					}
				}
				case SPIRAL -> out.sprite(p.x, p.y, p.z, p.size, mix(color(s, 0.6f, p.seed), 0x5A5048, 0.4f), fade, PIXEL, p.rot);
				case DIRT -> out.sprite(p.x, p.y, p.z, p.size, 0x4A3826, fade, PIXEL, p.rot);
				case FOG -> out.sprite(p.x, p.y, p.z, p.size * (0.7f + 0.6f * f), mix(color(s, 0f, p.seed), 0xFFFFFF, 0.3f), fade * 0.22f * (1 - f),
						SMOKE, p.rot + p.age * 0.3f);
				case DARK -> out.sprite(p.x, p.y, p.z, p.size * (0.6f + 0.7f * f), mix(color(s, 0f, p.seed), 0x000000, kind == Kind.METEOR ? 0.75f : 0.3f),
						fade * 0.65f * (1 - f * 0.7f), SMOKE, p.rot + p.age * 0.4f);
				case PETAL_BIT -> out.sprite(p.x, p.y, p.z, p.size, color(s, 0.3f + 0.7f * p.seed, p.seed), fade, PETAL | UPRIGHT, p.rot);
				case COIN_BIT -> {
					// Spinning: seen edge-on now and then.
					float flip = Math.abs(cos(p.age * p.spin));
					int c = mix(color(s, 1f, p.seed), color(s, 0f, p.seed), flip * 0.5f);
					card(out, p.x, p.y, p.z, p.size * 2 * Math.max(0.12f, flip), p.size * 2, 0, AuraEffects.cell(COIN), c, fade);
				}
				case VOXEL -> {
					if (shows(p.age, p.life, 0.3f)) {
						// Drawn in a little before it flies, flashing white as it goes.
						float k = p.age < p.hold ? ease(p.age / p.hold) * 0.14f : 0;
						int c = kind == Kind.LINECLEAR ? pieceColor(s, p.pick) : color(s, p.tone, p.seed);
						c = mix(c, 0xFFFFFF, p.hold > 0 ? clamp01(1 - Math.abs(p.age - p.hold) * 7) * 0.85f : 0);
						float half = p.size * (p.age > p.life - 0.3f ? 0.8f : 1);
						voxel(out, p.x * (1 - k), 0.9f + (p.y - 0.9f) * (1 - k), p.z * (1 - k), half, half, half, p.rot, p.tilt, c);
					}
				}
				default -> {
				}
			}
		}

		/** A shockwave: a flat ring growing from r0 to r1 between t0 and t0 + length. */
		private void ring(Out out, float y, float t0, float length, float r0, float r1, int rgb, float alpha) {
			if (time < t0 || time > t0 + length) {
				return;
			}
			float f = (time - t0) / length;
			float r = r0 + (r1 - r0) * easeOut(f);
			out.sprite(0, y, 0, r / 0.74f, rgb, alpha * (float) Math.pow(1 - f, 1.3), HALO | FLAT);
		}

		/** A flash: a big glow fading out. */
		private void flash(Out out, float y, float t0, float length, float size, int rgb, float alpha) {
			float a = fadeAfter(time, t0, length);
			if (a > 0) {
				out.sprite(0, y, 0, size * (0.6f + 0.4f * (1 - a)), rgb, alpha * a, GLOW);
			}
		}

		private void drawShatter(Settings s, Out out) {
			flash(out, 0.9f, 0, 0.35f, 2.4f, mix(color(s, 0.2f, 0), 0xFFFFFF, 0.5f), 1f);
			float b = fadeAfter(time, 0, 0.45f);
			if (b > 0) {
				out.sprite(0, 0.9f, 0, 2.2f * (1.2f - b), mix(color(s, 0f, 0), 0xFFFFFF, 0.5f), b, BURST, time * 2);
			}
			ring(out, 0.05f, 0, 0.5f, 0.2f, 3.2f, color(s, 0.4f, 0), 0.95f);
			ring(out, 0.9f, 0.02f, 0.4f, 0.2f, 2.4f, color(s, 0f, 0), 0.7f);
			float g = fadeAfter(time, 0, 1.4f);
			out.sprite(0, 0.03f, 0, 1.6f, color(s, 0.8f, 0), 0.35f * g, DISC);
		}

		private void drawOrbital(Settings s, Out out) {
			int c0 = color(s, 0f, 0);
			int c1 = color(s, 1f, 0);
			float strike = 0.38f;
			if (time < strike) {
				// Locking on: a ring closing in, crosshair ticks blinking, a thin guide beam from the sky.
				float f = time / strike;
				float r = 1.6f - 1.1f * ease(f);
				float blink = (int) (time * 16) % 2 == 0 ? 1 : 0.5f;
				out.sprite(0, 0.05f, 0, r / 0.74f, c1, 0.9f * blink, HALO | FLAT);
				float spin = time * 4;
				for (int k = 0; k < 4; k++) {
					float a = spin + k * TAU / 4;
					out.beam((r + 0.1f) * cos(a), 0.05f, (r + 0.1f) * sin(a), (r + 0.45f) * cos(a), 0.05f, (r + 0.45f) * sin(a), 0.06f, c1, 0.9f * blink);
				}
				out.beam(0, 40, 0, 0, 0.05f, 0, 0.05f + 0.1f * f, c1, 0.25f + 0.5f * f);
				return;
			}
			float t = time - strike;
			// The beam: a wide glow round a white core, narrowing as it fades.
			float beam = fadeAfter(t, 0, 0.9f);
			if (beam > 0) {
				float wob = 1 + 0.08f * sin(t * 60);
				out.beam(0, 48, 0, 0, 0, 0, 2.2f * beam * wob, c1, 0.45f * beam);
				out.beam(0, 48, 0, 0, 0, 0, 0.9f * beam * wob, mix(c1, c0, 0.5f), 0.8f * beam);
				out.beam(0, 48, 0, 0, 0, 0, 0.35f * beam, 0xFFFFFF, beam);
			}
			flash(out, 0.3f, strike, 0.35f, 3.2f, mix(c1, 0xFFFFFF, 0.5f), 1f);
			ring(out, 0.05f, strike, 0.6f, 0.3f, 4.2f, mix(c1, 0xFFFFFF, 0.3f), 1f);
			ring(out, 0.06f, strike + 0.12f, 0.7f, 0.2f, 3f, c1, 0.7f);
			// The scorch: cracks glowing, then cooling.
			float scorch = t < 0.1f ? t / 0.1f : fadeAfter(t, 0.6f, 1.4f);
			out.sprite(0, 0.035f, 0, 1.7f, mix(c1, 0xFFB060, 0.3f), scorch, CRACKS | FLAT, 0.7f);
			out.sprite(0, 0.03f, 0, 1.5f, c1, 0.4f * scorch, DISC);
		}

		private void drawBlackHole(Settings s, Out out) {
			float grow = ease(time / 0.3f);
			float collapse = time < 1.6f ? 1 : 1 - ease((time - 1.6f) / 0.15f);
			float r = 0.55f * grow * collapse;
			int rim = color(s, 0.5f, 0);
			if (r > 0.01f) {
				// Glowing lensing halo, then the dark middle drawn over it.
				out.sprite(0, 1, 0, r * 3.2f, color(s, 1f, 0), 0.5f, GLOW);
				out.sprite(0, 1, 0, r * 1.4f / 0.74f, mix(rim, 0xFFFFFF, 0.3f), 0.9f, HALO | UPRIGHT, time * 0.5f);
				out.sprite(0, 1, 0, r * 1.25f, 0x050208, 0.97f, GLOW);
				out.sprite(0, 1, 0, r * 1.0f, 0x000000, 1f, GLOW);
				// The accretion disc: streaks racing round a tilted ring.
				int n = 48;
				for (int k = 0; k < n; k++) {
					float th = k * TAU / n + time * (6 + (k % 3));
					float rr = r * (1.8f + 0.5f * ((k * 7) % 5) / 4f);
					float x = rr * cos(th);
					float z = rr * sin(th);
					float y = 1 - z * 0.35f;
					float x2 = rr * cos(th - 0.25f);
					float z2 = rr * sin(th - 0.25f);
					int c = color(s, ((k * 3) % 7) / 6f, k / (float) n);
					out.beam(x, y, z * 0.94f, x2, 1 - z2 * 0.35f, z2 * 0.94f, 0.05f, c, 0.85f);
				}
			}
			out.sprite(0, 0.03f, 0, 2.2f, color(s, 1f, 0), 0.3f * grow * collapse, DISC);
			// The bang when it's gone.
			flash(out, 1, 1.75f, 0.35f, 2.6f, mix(rim, 0xFFFFFF, 0.6f), 1f);
			float b = fadeAfter(time, 1.75f, 0.5f);
			if (b > 0) {
				out.sprite(0, 1, 0, 1.8f * (1.3f - b), mix(rim, 0xFFFFFF, 0.4f), b, BURST, time);
			}
			ring(out, 1, 1.75f, 0.5f, 0.2f, 3f, rim, 0.9f);
			ring(out, 0.05f, 1.78f, 0.6f, 0.2f, 3.5f, rim, 0.7f);
		}

		private static final float PHOENIX_RISE = 0.45f;
		private static final float PHOENIX_GONE = 2.25f;

		/** Where the phoenix is at {@code t}: bursting out of the fire column, then soaring up. */
		private static float[] phoenixAt(float t) {
			float rise = easeOut((t - PHOENIX_RISE) / (PHOENIX_GONE - PHOENIX_RISE));
			return new float[] {0.12f * sin(t * 2.5f), 1.3f + rise * 3.4f, 0.12f * cos(t * 2.1f)};
		}

		/** One great wing: its root, which way it reaches ({@code w}, unit) and the wing's up ({@code h}). */
		private void phoenixWing(Out out, float[] root, float[] w, float[] h, float span, float len, int rgb, float alpha) {
			float tx = w[0] * span * 2;
			float ty = w[1] * span * 2;
			float tz = w[2] * span * 2;
			float ax = root[0] + h[0] * 0.65f * len;
			float ay = root[1] + h[1] * 0.65f * len;
			float az = root[2] + h[2] * 0.65f * len;
			float bx = root[0] - h[0] * 1.35f * len;
			float by = root[1] - h[1] * 1.35f * len;
			float bz = root[2] - h[2] * 1.35f * len;
			out.quad(new float[] {ax, ay, az, bx, by, bz, bx + tx, by + ty, bz + tz, ax + tx, ay + ty, az + tz}, AuraEffects.cell(BIRD_WING), rgb, alpha);
		}

		private void drawPhoenix(Settings s, Out out) {
			int hot = mix(color(s, 0f, 0), 0xFFFFFF, 0.35f);
			// Rebirth: a ring of flames and a spiral column of fire roaring up out of the body.
			ring(out, 0.05f, 0, 0.6f, 0.2f, 2.6f, color(s, 0.6f, 0), 0.9f);
			float ground = time < 0.15f ? time / 0.15f : fadeAfter(time, 0.7f, 1.2f);
			for (int k = 0; k < 16; k++) {
				float a = k * TAU / 16;
				float h = (0.2f + 0.09f * sin(time * 14 + k * 2)) * ground;
				out.sprite(0.75f * cos(a), h * 0.8f, 0.75f * sin(a), h, color(s, 0.3f + 0.4f * ((k % 3) / 2f), k / 16f), 0.9f * ground, FLAME | UPRIGHT);
			}
			out.sprite(0, 0.03f, 0, 1.8f, color(s, 0.8f, 0), 0.45f * ground, DISC);
			float column = time < PHOENIX_RISE ? easeOut(time / PHOENIX_RISE) : fadeAfter(time, PHOENIX_RISE, 0.35f);
			if (column > 0) {
				float height = 2.8f * (time < PHOENIX_RISE ? column : 1);
				for (int i = 0; i < 34; i++) {
					float f = i / 34f;
					float a = f * 11 + time * 9;
					float r = 0.5f * (1 - f * 0.45f);
					float flick = 0.85f + 0.15f * sin(time * 25 + i * 3);
					out.sprite(r * cos(a), f * height, r * sin(a), 0.32f * (1 - f * 0.4f) * flick, color(s, 0.2f + 0.6f * f, f), 0.9f * column, FLAME | UPRIGHT);
				}
				out.beam(0, 0, 0, 0, height, 0, 1.4f, color(s, 0.5f, 0), 0.35f * column);
				out.beam(0, 0, 0, 0, height * 0.9f, 0, 0.45f, hot, 0.8f * column);
			}
			flash(out, 1.4f, PHOENIX_RISE, 0.35f, 3f, hot, 1f);
			if (time < PHOENIX_RISE) {
				return;
			}
			float alpha = time < PHOENIX_GONE ? clamp01((time - PHOENIX_RISE) * 8) : fadeAfter(time, PHOENIX_GONE, 0.12f);
			if (alpha <= 0) {
				return;
			}
			float[] b = phoenixAt(time);
			float yaw = time * 0.9f;
			float sx = cos(yaw);
			float sz = sin(yaw);
			// Its fiery glow.
			out.sprite(b[0], b[1], b[2], 2.4f, color(s, 0.7f, 0), 0.3f * alpha, GLOW);
			// Wings beating: a quick down-stroke, a slower lift, mostly spread wide.
			float beat = time * 8.5f;
			float flap = 0.25f + 0.6f * sin(beat) * (sin(beat) > 0 ? 0.8f : 1.1f);
			float span = 1.25f;
			float len = 0.75f;
			float[] root = {b[0], b[1] + 0.15f, b[2]};
			for (int side = -1; side <= 1; side += 2) {
				float[] w = {sx * side * cos(flap), sin(flap), sz * side * cos(flap)};
				// The wing's up: straight up, kept square to where it reaches.
				float dot = w[1];
				float[] h = {-w[0] * dot, 1 - w[1] * dot, -w[2] * dot};
				float hl = (float) Math.sqrt(h[0] * h[0] + h[1] * h[1] + h[2] * h[2]);
				h[0] /= hl;
				h[1] /= hl;
				h[2] /= hl;
				phoenixWing(out, root, w, h, span * 1.08f, len * 1.12f, color(s, 0.85f, 0), 0.35f * alpha);
				phoenixWing(out, root, w, h, span, len, color(s, 0.4f, 0), 0.95f * alpha);
				phoenixWing(out, root, w, h, span * 0.9f, len * 0.85f, hot, 0.35f * alpha);
				// Flames licking off the leading edge.
				for (int k = 2; k <= 7; k++) {
					float f = k / 7f;
					float px = root[0] + w[0] * span * 2 * f * 0.92f + h[0] * 0.18f * len;
					float py = root[1] + w[1] * span * 2 * f * 0.92f + h[1] * 0.18f * len;
					float pz = root[2] + w[2] * span * 2 * f * 0.92f + h[2] * 0.18f * len;
					float flick = 0.8f + 0.2f * sin(time * 22 + k * 3 + side);
					out.sprite(px, py + 0.06f, pz, (0.14f - 0.05f * f) * flick, color(s, 0.15f + 0.4f * f, 0), 0.75f * alpha, FLAME | UPRIGHT);
				}
			}
			// The tail: three broad streams of fire flowing down and swaying, a long feather at the end of each.
			for (int k = -1; k <= 1; k++) {
				float[] prev = {b[0], b[1] - 0.35f, b[2]};
				for (int j = 1; j <= 10; j++) {
					float f = j / 10f;
					float spread = k * 0.07f * j;
					float sway = 0.05f * j * sin(time * 4 + j * 0.45f + k * 1.3f);
					float[] q = {b[0] + sx * (spread + sway), b[1] - 0.35f - j * 0.16f, b[2] + sz * (spread + sway)};
					out.beam(prev[0], prev[1], prev[2], q[0], q[1], q[2], 0.55f * (1 - f * 0.5f), color(s, 0.55f + 0.35f * f, 0), 0.22f * alpha);
					out.beam(prev[0], prev[1], prev[2], q[0], q[1], q[2], 0.2f * (1 - f * 0.55f), mix(color(s, 0.25f + 0.5f * f, 0), 0xFFFFFF, 0.25f), 0.8f * alpha);
					if (j % 3 == 0) {
						out.sprite(q[0], q[1], q[2], 0.14f, color(s, 0.3f + 0.4f * f, 0), 0.7f * alpha, FLAME | UPRIGHT);
					}
					prev = q;
				}
				card(out, prev[0], prev[1] - 0.22f, prev[2], 0.26f, 0.5f, (float) Math.PI + k * 0.25f, AuraEffects.cell(FEATHER), color(s, 0.5f, 0), 0.95f * alpha);
				out.sprite(prev[0], prev[1] - 0.32f, prev[2], 0.1f, hot, 0.9f * alpha, GLOW);
			}
			// The body: a full chest tapering down, white-hot inside.
			for (int k = 0; k < 5; k++) {
				float f = k / 4f;
				out.sprite(b[0], b[1] + 0.3f - f * 0.75f, b[2], 0.5f - 0.2f * f, color(s, 0.2f + 0.3f * f, 0), 0.75f * alpha, GLOW);
			}
			out.beam(b[0], b[1] - 0.45f, b[2], b[0], b[1] + 0.35f, b[2], 0.3f, color(s, 0.25f, 0), 0.8f * alpha);
			out.beam(b[0], b[1] - 0.4f, b[2], b[0], b[1] + 0.32f, b[2], 0.14f, hot, alpha);
			// The head: a flame-shaped head with burning eyes, a crest of fire streaming back.
			float hy = b[1] + 0.62f;
			out.sprite(b[0], hy, b[2], 0.45f, color(s, 0.3f, 0), 0.45f * alpha, GLOW);
			card(out, b[0], hy + 0.05f, b[2], 0.32f, 0.42f, 0, AuraEffects.cell(FLAME), mix(color(s, 0.1f, 0), 0xFFFFFF, 0.3f), alpha);
			for (int side = -1; side <= 1; side += 2) {
				out.sprite(b[0] + faceZ * side * 0.06f + faceX * 0.12f, hy, b[2] - faceX * side * 0.06f + faceZ * 0.12f, 0.035f, 0xFFFFFF, alpha, SPARKLE);
			}
			for (int k = 0; k < 3; k++) {
				float lift = 0.18f + 0.1f * k;
				float wave = 0.05f * sin(time * 9 + k);
				float[] tip = {b[0] - faceX * (0.3f + 0.08f * k) + wave * faceZ, hy + lift, b[2] - faceZ * (0.3f + 0.08f * k) - wave * faceX};
				out.beam(b[0], hy + 0.1f, b[2], tip[0], tip[1], tip[2], 0.07f - 0.015f * k, color(s, 0.3f + 0.2f * k, 0), 0.85f * alpha);
				out.sprite(tip[0], tip[1], tip[2], 0.08f, color(s, 0.4f + 0.2f * k, 0), 0.8f * alpha, FLAME | UPRIGHT);
			}
		}

		/** A point on chain {@code c} at {@code f} (0 at the ground, 1 at the soul) at {@code t}. */
		private static float[] chainPoint(int c, float f, float t) {
			float a = c == 0 ? 0.6f : 0.6f + (float) Math.PI;
			float[] soul = soulAt(t);
			float gx = 1.1f * cos(a);
			float gz = 1.1f * sin(a);
			float sag = 0.25f * sin((float) Math.PI * f);
			return new float[] {gx + (soul[0] - gx) * f, 0.02f + (soul[1] - 0.02f) * f - sag, gz + (soul[2] - gz) * f};
		}

		private static float[] soulAt(float t) {
			float rise = t < 0.95f ? ease((t - 0.25f) / 0.7f) * 0.5f : 0.5f + easeOut((t - 0.95f) / 1.5f) * 2.6f;
			return new float[] {0.12f * sin(t * 5), 1.0f + Math.max(0, rise), 0};
		}

		private void drawReaper(Settings s, Out out) {
			int c0 = color(s, 0f, 0);
			int c1 = color(s, 1f, 0);
			// Two scythe slashes crossing.
			for (int k = 0; k < 2; k++) {
				float t0 = k * 0.13f;
				float f = (time - t0) / 0.3f;
				if (f >= 0 && f <= 1) {
					float rot = (k == 0 ? -1.4f : 1.4f) + (k == 0 ? 2.6f : -2.6f) * easeOut(f);
					out.sprite(0, 1.0f, 0, 1.75f, mix(c0, 0xFFFFFF, 0.4f), (1 - f) * 1.0f, SLASH | UPRIGHT, rot);
					out.sprite(0, 1.0f, 0, 1.95f, c1, (1 - f) * 0.6f, SLASH | UPRIGHT, rot - 0.1f);
				}
			}
			flash(out, 1, 0.05f, 0.3f, 1.6f, c1, 0.8f);
			// The rune circle on the ground.
			float g = clamp01(time * 4) * fadeAfter(time, 1.6f, 1f);
			out.sprite(0, 0.04f, 0, 1.2f / 0.74f, c1, 0.8f * g, HALO | FLAT);
			out.sprite(0, 0.045f, 0, 0.75f / 0.74f, c0, 0.6f * g, HALO | FLAT);
			out.sprite(0, 0.035f, 0, 1.4f, mix(c1, 0x0A1A12, 0.4f), 0.7f * g, CRACKS | FLAT, time * 0.3f);
			out.sprite(0, 0.03f, 0, 1.6f, c1, 0.3f * g, DISC);
			if (time < 0.25f) {
				return;
			}
			// The soul, held by two chains until they snap, then rising away.
			float[] soul = soulAt(time);
			float a = time < 2.1f ? clamp01((time - 0.25f) * 4) : fadeAfter(time, 2.1f, 0.5f);
			if (time < 0.95f) {
				for (int c = 0; c < 2; c++) {
					for (int k = 0; k < 7; k++) {
						float[] q = chainPoint(c, (k + 0.5f) / 7f, time);
						out.sprite(q[0], q[1], q[2], 0.06f, mix(c1, 0xFFFFFF, 0.2f), 0.9f, HALO | UPRIGHT, c * 0.5f + k * 0.4f);
					}
				}
			}
			for (int k = 1; k <= 6; k++) {
				float[] q = soulAt(time - k * 0.05f);
				out.sprite(q[0], q[1] - 0.15f, q[2], 0.25f + k * 0.04f, c1, 0.25f * a * (1 - k / 7f), SMOKE, k + time);
			}
			out.sprite(soul[0], soul[1], soul[2], 0.85f, c1, 0.35f * a, GLOW);
			out.sprite(soul[0], soul[1], soul[2], 0.55f, mix(c0, 0xFFFFFF, 0.3f), 0.95f * a, GHOST | UPRIGHT, 0.15f * sin(time * 4));
		}

		private void drawGlitch(Settings s, Out out) {
			int c0 = color(s, 0f, 0);
			int c1 = color(s, 1f, 0);
			flash(out, 1, 0, 0.12f, 1.4f, 0xFFFFFF, 0.8f);
			// Glitch bars flickering at random heights, scan rings sweeping up.
			Random bars = new Random(seed * 31 + (long) (time * 16));
			float on = time < 1.2f ? 1 : fadeAfter(time, 1.2f, 0.6f);
			for (int k = 0; k < 6; k++) {
				float y = bars.nextFloat() * 2.2f;
				float a = bars.nextFloat() * TAU;
				float len = 0.4f + bars.nextFloat() * 0.9f;
				float x0 = cos(a) * 0.6f;
				float z0 = sin(a) * 0.6f;
				out.beam(x0 - sin(a) * len, y, z0 + cos(a) * len, x0 + sin(a) * len, y, z0 - cos(a) * len, 0.05f, k % 2 == 0 ? c0 : c1, 0.8f * on);
			}
			for (int k = 0; k < 2; k++) {
				float f = (time * 1.4f + k * 0.5f) % 1f;
				out.sprite(0, f * 2.2f, 0, 0.7f / 0.74f, k == 0 ? c0 : c1, (float) Math.sin(Math.PI * f) * 0.8f * on, HALO | FLAT);
			}
			out.sprite(0, 0.03f, 0, 1.4f, c0, 0.25f * on, DISC);
		}

		private void drawSupernova(Settings s, Out out) {
			float boom = 0.45f;
			if (time < boom) {
				// The star: shrinking, pulsing hotter.
				float f = time / boom;
				float pulse = 0.85f + 0.15f * sin(time * 50);
				out.sprite(0, 1, 0, (0.7f - 0.45f * f) * pulse, mix(color(s, 0.2f, 0), 0xFFFFFF, 0.3f + 0.6f * f), 1f, GLOW);
				out.sprite(0, 1, 0, 1.4f * (1 - 0.5f * f), color(s, 0.6f, 0), 0.4f, GLOW);
				out.sprite(0, 1, 0, 0.5f + 0.3f * f, 0xFFFFFF, 0.6f * f, SPARKLE, time * 3);
				return;
			}
			float t = time - boom;
			flash(out, 1, boom, 0.5f, 4.5f, 0xFFFFFF, 1f);
			float b = fadeAfter(t, 0, 1f);
			if (b > 0) {
				out.sprite(0, 1, 0, 3.6f * easeOut(t / 0.4f), mix(color(s, 0.1f, 0), 0xFFFFFF, 0.4f), b, BURST, t * 0.6f);
			}
			// Rays shooting out in every direction.
			Random rays = new Random(seed);
			float reach = easeOut(t / 0.7f) * 4.5f;
			float ra = t < 0.15f ? 1 : fadeAfter(t, 0.15f, 0.9f);
			for (int k = 0; k < 36 && ra > 0; k++) {
				float u = rays.nextFloat() * 2 - 1;
				float a = rays.nextFloat() * TAU;
				float rr = (float) Math.sqrt(1 - u * u);
				float len = reach * (0.6f + 0.4f * rays.nextFloat());
				float dx = rr * cos(a);
				float dz = rr * sin(a);
				out.beam(dx * len * 0.3f, 1 + u * len * 0.3f, dz * len * 0.3f, dx * len, 1 + u * len, dz * len, 0.08f, color(s, rays.nextFloat(), k), 0.8f * ra);
			}
			// Shock shells: a flat ring and two crossed upright ones.
			ring(out, 1, boom, 0.8f, 0.3f, 4.5f, color(s, 0.3f, 0), 1f);
			ring(out, 0.05f, boom + 0.1f, 0.9f, 0.3f, 5f, color(s, 0.7f, 0), 0.8f);
			if (t < 0.7f) {
				float f = t / 0.7f;
				out.sprite(0, 1, 0, (0.3f + 3.5f * easeOut(f)) / 0.74f, color(s, 0.5f, 0), 0.7f * (1 - f), HALO | UPRIGHT, t);
			}
			// The glowing remnant.
			float rem = t < 0.3f ? 1 : fadeAfter(t, 0.3f, 1.8f);
			out.sprite(0, 1, 0, 0.8f, color(s, 0.9f, 0), 0.6f * rem, GLOW);
			out.sprite(0, 0.03f, 0, 3f, color(s, 0.8f, 0), 0.35f * rem, DISC);
		}

		private void drawFrostbite(Settings s, Out out) {
			int c0 = color(s, 0f, 0);
			int c1 = color(s, 1f, 0);
			float shatter = 1.3f;
			// Frost spreading over the ground.
			float frost = time < 1.6f ? easeOut(time / 0.4f) : fadeAfter(time, 1.6f, 0.8f);
			out.sprite(0, 0.035f, 0, 1.9f * frost, mix(c0, c1, 0.3f), 0.85f * frost, CRACKS | FLAT, 1.3f);
			out.sprite(0, 0.03f, 0, 2.2f * frost, c1, 0.35f * frost, DISC);
			if (time < shatter) {
				// Ice spikes erupting round the body, overshooting a little.
				Random spikes = new Random(seed);
				for (int k = 0; k < 14; k++) {
					float a = spikes.nextFloat() * TAU;
					float r = 0.45f + spikes.nextFloat() * 0.85f;
					float delay = spikes.nextFloat() * 0.15f;
					float full = 0.45f + spikes.nextFloat() * 0.45f;
					float g = clamp01((time - delay) / 0.18f);
					float h = full * (g < 1 ? easeOut(g) * 1.15f : 1 + 0.15f * (float) Math.exp(-(time - delay - 0.18f) * 12));
					if (h > 0.01f) {
						out.sprite(r * cos(a), h * 0.95f, r * sin(a), h, mix(c0, c1, spikes.nextFloat()), 0.95f, SHARD | UPRIGHT, (spikes.nextFloat() - 0.5f) * 0.5f);
					}
				}
				// The body frozen in a crystal.
				float tomb = clamp01((time - 0.15f) * 5);
				if (tomb > 0) {
					out.sprite(0, 1.0f, 0, 1.3f * (0.8f + 0.2f * tomb), mix(c0, c1, 0.4f), 0.5f * tomb, SHARD | UPRIGHT);
					out.sprite(0, 1.0f, 0, 1.6f, c1, 0.2f * tomb, GLOW);
				}
			}
			flash(out, 1, shatter, 0.3f, 2.4f, mix(c0, 0xFFFFFF, 0.5f), 1f);
			ring(out, 0.05f, shatter, 0.5f, 0.3f, 3f, c1, 0.9f);
			ring(out, 1.0f, shatter, 0.45f, 0.2f, 2.2f, c0, 0.7f);
		}

		// ---- Meteor, Tornado, Grave, Thunder, Shadow, Katana, Jackpot ----

		private static final float METEOR_HIT = 0.5f;
		private static final float[] STRIKES = {0f, 0.22f, 0.5f};

		/** The meteor coming down at a slant, faster and faster, hitting the feet at {@link #METEOR_HIT}. */
		private static float[] meteorAt(float t) {
			float f = (float) Math.pow(clamp01(t / METEOR_HIT), 1.4);
			return new float[] {-5f + 5f * f, 10f - 9.8f * f, -2.5f + 2.5f * f};
		}

		/** Where lightning strike {@code i} hits (x, z). */
		private float[] strikeAt(int i) {
			if (i == 0) {
				return new float[] {0, 0};
			}
			Random r = new Random(seed * 13 + i);
			float a = r.nextFloat() * TAU;
			float d = 0.9f + r.nextFloat() * 0.6f;
			return new float[] {d * cos(a), d * sin(a)};
		}

		private void sparksAt(float x, float z, int n, float speed, float life) {
			for (int k = 0; k < n; k++) {
				float a = rnd(0, TAU);
				P p = add(x, 0.1f, z, rnd(life * 0.6f, life), rnd(0.04f, 0.07f), SPARK);
				float v = rnd(speed * 0.4f, speed);
				p.vx = cos(a) * v * 0.7f;
				p.vy = rnd(0.4f, 1f) * v;
				p.vz = sin(a) * v * 0.7f;
				p.gravity = 6f;
				p.drag = 1.2f;
			}
		}

		private void drawMeteor(Settings s, Out out) {
			int c0 = color(s, 0f, 0);
			int c1 = color(s, 1f, 0);
			if (time < METEOR_HIT) {
				float[] m = meteorAt(time);
				float[] back = meteorAt(Math.max(0, time - 0.12f));
				float dx = m[0] - back[0];
				float dy = m[1] - back[1];
				float dz = m[2] - back[2];
				float l = Math.max(1e-4f, (float) Math.sqrt(dx * dx + dy * dy + dz * dz));
				float tx = m[0] - dx / l * 2.6f;
				float ty = m[1] - dy / l * 2.6f;
				float tz = m[2] - dz / l * 2.6f;
				out.beam(m[0], m[1], m[2], tx, ty, tz, 0.9f, c1, 0.45f);
				out.beam(m[0], m[1], m[2], m[0] - dx / l * 1.4f, m[1] - dy / l * 1.4f, m[2] - dz / l * 1.4f, 0.4f, c0, 0.8f);
				out.sprite(m[0], m[1], m[2], 1.1f, c1, 0.55f, GLOW);
				out.sprite(m[0], m[1], m[2], 0.45f, mix(c0, 0xFFFFFF, 0.5f), 1f, GLOW);
				out.sprite(m[0], m[1], m[2], 0.28f, 0x2A1E18, 0.9f, PIXEL, time * 9);
				// Its glow on the ground, growing as it comes.
				float f = time / METEOR_HIT;
				out.sprite(0, 0.04f, 0, 0.6f + 1.4f * f, c1, 0.5f * f * f, DISC);
				return;
			}
			float t = time - METEOR_HIT;
			flash(out, 0.6f, METEOR_HIT, 0.4f, 4f, mix(c0, 0xFFFFFF, 0.5f), 1f);
			float fire = fadeAfter(t, 0, 0.8f);
			if (fire > 0) {
				for (int k = 0; k < 5; k++) {
					float a = k * TAU / 5 + 0.4f;
					float r = 0.5f * easeOut(t / 0.3f);
					out.sprite(r * cos(a), 0.4f + 0.5f * easeOut(t / 0.4f), r * sin(a), (0.7f + 0.9f * easeOut(t / 0.5f)), color(s, 0.3f + 0.15f * k, k),
							0.7f * fire, GLOW);
				}
				out.sprite(0, 0.6f, 0, 2.4f * (1.2f - fire), mix(c0, 0xFFFFFF, 0.3f), fire, BURST, t);
			}
			ring(out, 0.05f, METEOR_HIT, 0.55f, 0.3f, 4f, c1, 1f);
			ring(out, 0.06f, METEOR_HIT + 0.1f, 0.6f, 0.2f, 2.8f, c0, 0.7f);
			// The crater: cracks glowing like lava, cooling to dark.
			float cool = clamp01(t / 1.6f);
			float a = t < 0.05f ? t / 0.05f : fadeAfter(t, 1.1f, 0.9f);
			out.sprite(0, 0.035f, 0, 1.9f, mix(mix(c1, 0xFFE0A0, 0.3f), 0x3A1A10, cool), a, CRACKS | FLAT, 0.4f);
			out.sprite(0, 0.03f, 0, 1.4f, c1, 0.5f * a * (1 - cool), DISC);
		}

		private void drawTornado(Settings s, Out out) {
			float grow = easeOut(time / 0.35f);
			float end = 1.9f;
			float spread = time > end ? 1 + (time - end) * 3 : 1;
			float alpha = time > end ? fadeAfter(time, end, 0.7f) : 1;
			for (int k = 0; k < 11; k++) {
				float y = k * 0.3f * grow;
				float r = (0.22f + 0.13f * k) * grow * spread;
				float cx = 0.15f * sin(time * 3 + k * 0.5f);
				float cz = 0.15f * cos(time * 2.6f + k * 0.4f);
				float spin = time * (9 - k * 0.4f) + k * 1.3f;
				int c = color(s, k / 10f, k);
				// Three streaks per ring, racing round.
				for (int arc = 0; arc < 3; arc++) {
					float a0 = spin + arc * TAU / 3;
					for (int j = 0; j < 4; j++) {
						float a1 = a0 + j * 0.28f;
						float a2 = a1 + 0.28f;
						float w = 0.05f + 0.03f * (3 - j);
						out.beam(cx + r * cos(a1), y + 0.05f * j, cz + r * sin(a1), cx + r * cos(a2), y + 0.05f * (j + 1), cz + r * sin(a2), w, c,
								0.55f * alpha * (1 - j / 4f));
					}
				}
				if (k % 3 == 0) {
					out.sprite(cx, y, cz, r * 1.3f, c, 0.1f * alpha, SMOKE, spin * 0.3f);
				}
			}
			out.sprite(0, 0.03f, 0, 1.8f * grow * spread, color(s, 0.8f, 0), 0.3f * alpha, DISC);
			ring(out, 0.05f, 0, 0.6f, 0.2f, 2.4f, color(s, 0.3f, 0), 0.8f);
		}

		private void drawGrave(Settings s, Out out) {
			int stone = color(s, 0f, 0);
			int accent = color(s, 1f, 0);
			// Cracked earth where it comes up.
			float earth = clamp01(time * 6) * (time > 2.1f ? fadeAfter(time, 2.1f, 0.5f) : 1);
			out.sprite(0, 0.035f, 0, 1.3f, 0x2A2018, 0.85f * earth, CRACKS | FLAT, 0.9f);
			out.sprite(0, 0.03f, 0, 1.6f, accent, 0.25f * earth, DISC);
			// The stone rising, settling with a little wobble, and sinking back at the end.
			float rise = easeOut((time - 0.1f) / 0.5f);
			float sink = time > 2.1f ? ease((time - 2.1f) / 0.5f) : 0;
			float h = 1.25f;
			float y = -h / 2 + (h * 0.98f) * rise - h * sink;
			float wobble = 0.08f * (float) Math.exp(-Math.max(0, time - 0.6f) * 5) * sin(time * 30) * (time > 0.55f ? 1 : 0);
			if (rise > 0) {
				// Only the part above ground shows: clip by drawing it once it's up far enough.
				float a = clamp01((y + h / 2) / 0.15f) * (1 - sink);
				card(out, 0, y, 0, 1.0f, h, wobble, AuraEffects.cell(TOMB), stone, 0.95f * a, false);
				card(out, 0, y, 0, 1.4f, h * 1.2f, wobble, AuraEffects.cell(TOMB), accent, 0.18f * a, false);
			}
			// Candles at its sides and flowers at its foot.
			float lit = clamp01((time - 0.55f) * 4) * (1 - sink);
			if (lit > 0) {
				float rx = faceZ;
				float rz = -faceX;
				for (int side = -1; side <= 1; side += 2) {
					float x = rx * side * 0.6f + faceX * 0.15f;
					float z = rz * side * 0.6f + faceZ * 0.15f;
					float flick = 0.85f + 0.15f * sin(time * 17 + side * 4);
					out.beam(x, 0, z, x, 0.18f, z, 0.07f, 0xEDE4D0, 0.9f * lit);
					out.sprite(x, 0.25f, z, 0.07f * flick, 0xFFD27A, lit, FLAME | UPRIGHT);
					out.sprite(x, 0.25f, z, 0.3f, 0xFFB347, 0.35f * lit * flick, GLOW);
				}
				for (int f = 0; f < 3; f++) {
					float off = (f - 1) * 0.22f;
					float x = rx * off + faceX * 0.4f;
					float z = rz * off + faceZ * 0.4f;
					float bloom = clamp01((time - 0.65f - f * 0.08f) * 5) * (1 - sink);
					for (int k = 0; k < 5; k++) {
						float pa = k * TAU / 5 + f;
						out.sprite(x + 0.04f * cos(pa), 0.08f, z + 0.04f * sin(pa), 0.045f * bloom, accent, 0.9f * bloom, PETAL | FLAT, -pa - (float) Math.PI / 2);
					}
					out.sprite(x, 0.09f, z, 0.025f * bloom, 0xFFF4A0, bloom, SPARKLE | FLAT);
				}
			}
		}

		private void bolt(Out out, float x, float z, long boltSeed, float alpha, int glow) {
			Random r = new Random(boltSeed);
			float px = x + (r.nextFloat() - 0.5f) * 3;
			float py = 14;
			float pz = z + (r.nextFloat() - 0.5f) * 3;
			int segs = 14;
			for (int k = 1; k <= segs; k++) {
				float f = k / (float) segs;
				float nx = px + (x - px) / (segs - k + 1) + (k == segs ? 0 : (r.nextFloat() - 0.5f) * 0.6f);
				float ny = 14 * (1 - f);
				float nz = pz + (z - pz) / (segs - k + 1) + (k == segs ? 0 : (r.nextFloat() - 0.5f) * 0.6f);
				out.beam(px, py, pz, nx, ny, nz, 0.45f, glow, 0.5f * alpha);
				out.beam(px, py, pz, nx, ny, nz, 0.09f, 0xFFFFFF, alpha);
				if (k > 3 && k < 11 && r.nextFloat() < 0.3f) {
					// A fork.
					float bx = nx;
					float by = ny;
					float bz = nz;
					float dirx = (r.nextFloat() - 0.5f) * 1.2f;
					float dirz = (r.nextFloat() - 0.5f) * 1.2f;
					for (int j = 0; j < 4; j++) {
						float qx = bx + dirx * 0.5f + (r.nextFloat() - 0.5f) * 0.3f;
						float qy = by - 0.6f;
						float qz = bz + dirz * 0.5f + (r.nextFloat() - 0.5f) * 0.3f;
						out.beam(bx, by, bz, qx, qy, qz, 0.2f, glow, 0.35f * alpha * (1 - j / 4f));
						out.beam(bx, by, bz, qx, qy, qz, 0.04f, 0xFFFFFF, 0.8f * alpha * (1 - j / 4f));
						bx = qx;
						by = qy;
						bz = qz;
					}
				}
				px = nx;
				py = ny;
				pz = nz;
			}
		}

		private void drawThunder(Settings s, Out out) {
			int c0 = color(s, 0f, 0);
			int c1 = color(s, 1f, 0);
			for (int i = 0; i < 3; i++) {
				float t = time - STRIKES[i];
				if (t < 0) {
					continue;
				}
				float[] g = strikeAt(i);
				if (t < 0.2f) {
					// Flickering on and off while it lasts.
					float flick = ((int) (time * 40 + i)) % 3 == 0 ? 0.35f : 1f;
					bolt(out, g[0], g[1], seed * 7 + i * 101 + (long) (t * 12), flick * (1 - t / 0.25f), c1);
				}
				float flash = fadeAfter(t, 0, 0.3f);
				if (flash > 0) {
					out.sprite(g[0], 0.4f, g[1], 2.6f * (1.2f - flash), mix(c1, 0xFFFFFF, 0.5f), flash, GLOW);
				}
				if (t < 0.5f) {
					float f = t / 0.5f;
					out.sprite(g[0], 0.05f, g[1], (0.3f + 2.6f * easeOut(f)) / 0.74f, c1, (1 - f) * 0.9f, HALO | FLAT);
				}
				float scorch = t < 0.05f ? t / 0.05f : fadeAfter(t, 0.8f, 1.2f);
				out.sprite(g[0], 0.035f + i * 0.002f, g[1], 0.9f + 0.3f * (i == 0 ? 1 : 0), mix(c1, c0, 0.4f), scorch, CRACKS | FLAT, i * 2.1f);
			}
			// Arcs crawling over the ground between the strikes.
			float crawl = time < 1.3f ? 1 : fadeAfter(time, 1.3f, 0.5f);
			Random r = new Random(seed * 3 + (long) (time * 24));
			for (int k = 0; k < 5 && crawl > 0; k++) {
				float a = r.nextFloat() * TAU;
				float d0 = r.nextFloat() * 1.4f;
				float px = d0 * cos(a);
				float pz = d0 * sin(a);
				for (int j = 0; j < 4; j++) {
					float qx = px + (r.nextFloat() - 0.5f) * 0.5f;
					float qz = pz + (r.nextFloat() - 0.5f) * 0.5f;
					float y0 = 0.05f + r.nextFloat() * 0.15f;
					out.beam(px, y0, pz, qx, 0.05f + r.nextFloat() * 0.15f, qz, 0.12f, c1, 0.4f * crawl);
					out.beam(px, y0, pz, qx, 0.05f, qz, 0.03f, 0xFFFFFF, 0.9f * crawl);
					px = qx;
					pz = qz;
				}
			}
			out.sprite(0, 0.03f, 0, 2.4f, c1, 0.25f * crawl, DISC);
		}

		private void drawShadow(Settings s, Out out) {
			int dark = color(s, 0f, 0);
			int glow = color(s, 1f, 0);
			float rise = easeOut(time / 0.45f);
			float back = time > 1.5f ? ease((time - 1.5f) / 0.5f) : 0;
			float reach = rise * (1 - back);
			// The dark pool.
			float pool = clamp01(time * 5) * (time > 1.9f ? fadeAfter(time, 1.9f, 0.6f) : 1);
			out.sprite(0, 0.03f, 0, 1.9f, glow, 0.25f * pool, DISC);
			out.sprite(0, 0.035f, 0, 1.4f, mix(dark, 0x000000, 0.5f), 0.9f * pool, GLOW | FLAT);
			out.sprite(0, 0.04f, 0, 1.25f / 0.74f, glow, 0.6f * pool, HALO | FLAT);
			if (reach > 0.01f) {
				Random r = new Random(seed);
				for (int i = 0; i < 8; i++) {
					float a = i * TAU / 8 + r.nextFloat() * 0.5f;
					float length = (1.6f + r.nextFloat() * 0.7f) * reach;
					float bx = 0.95f * cos(a);
					float bz = 0.95f * sin(a);
					float[] prev = {bx, 0.02f, bz};
					for (int k = 1; k <= 10; k++) {
						float u = k / 10f;
						// Up and curling in over the body, waving.
						float inward = 1 - u * 0.85f;
						float wave = 0.12f * sin(time * 6 + i * 1.7f + u * 5) * u;
						float[] q = {bx * inward + -bz * wave, u * length * 0.9f, bz * inward + bx * wave};
						float w = 0.24f * (1 - u * 0.8f);
						out.beam(prev[0], prev[1], prev[2], q[0], q[1], q[2], w * 2.4f, glow, 0.22f);
						out.beam(prev[0], prev[1], prev[2], q[0], q[1], q[2], w, dark, 0.95f);
						prev = q;
					}
				}
			}
			// Red eyes in the smoke.
			float eyes = clamp01((time - 0.4f) * 4) * (time > 1.6f ? fadeAfter(time, 1.6f, 0.3f) : 1);
			float blink = ((int) (time * 3)) % 4 == 3 ? 0.2f : 1;
			if (eyes > 0) {
				float rx = faceZ;
				float rz = -faceX;
				for (int side = -1; side <= 1; side += 2) {
					float x = faceX * 0.45f + rx * side * 0.12f;
					float z = faceZ * 0.45f + rz * side * 0.12f;
					out.sprite(x, 1.35f, z, 0.25f, glow, 0.5f * eyes * blink, GLOW);
					out.sprite(x, 1.35f, z, 0.08f, mix(glow, 0xFFFFFF, 0.4f), eyes * blink, SPARKLE);
				}
			}
		}

		private void drawKatana(Settings s, Out out) {
			int c0 = color(s, 0f, 0);
			int c1 = color(s, 1f, 0);
			float[] angles = {0.55f, -0.6f, 1.45f};
			float rx = faceZ;
			float rz = -faceX;
			for (int k = 0; k < 3; k++) {
				float t = time - k * 0.1f;
				if (t < 0 || t > 0.35f) {
					continue;
				}
				float f = t / 0.35f;
				float len = 1.6f + 0.4f * easeOut(f);
				float dx = rx * cos(angles[k]);
				float dy = sin(angles[k]);
				float dz = rz * cos(angles[k]);
				// Nearer the viewer than the body, so the cut shows across it.
				float cx = faceX * 0.4f;
				float cz = faceZ * 0.4f;
				out.beam(cx - dx * len, 1 - dy * len, cz - dz * len, cx + dx * len, 1 + dy * len, cz + dz * len, 0.35f * (1 - f), c1, 0.6f * (1 - f));
				out.beam(cx - dx * len, 1 - dy * len, cz - dz * len, cx + dx * len, 1 + dy * len, cz + dz * len, 0.06f * (1 - f), c0, 1 - f);
			}
			flash(out, 1, 0.2f, 0.25f, 1.4f, mix(c1, 0xFFFFFF, 0.5f), 0.9f);
			float ting = fadeAfter(time, 0.6f, 0.4f);
			if (ting > 0) {
				out.sprite(faceX * 0.4f, 1.1f, faceZ * 0.4f, 0.5f * (1.3f - ting), 0xFFFFFF, ting, SPARKLE, time * 4);
			}
			ring(out, 0.05f, 0.34f, 0.6f, 0.2f, 2.6f, c1, 0.8f);
		}

		private void drawJackpot(Settings s, Out out) {
			int gold = color(s, 1f, 0);
			int light = color(s, 0f, 0);
			flash(out, 1.2f, 0.28f, 0.35f, 2.2f, mix(light, 0xFFFFFF, 0.4f), 0.9f);
			ring(out, 0.05f, 0.3f, 0.6f, 0.2f, 2.8f, gold, 0.9f);
			// 7 - 7 - 7 popping up above, one after another.
			float rx = faceZ;
			float rz = -faceX;
			float leave = time > 1.6f ? ease((time - 1.6f) / 0.5f) : 0;
			for (int k = 0; k < 3; k++) {
				float t = time - 0.05f - k * 0.1f;
				if (t <= 0) {
					continue;
				}
				float pop = t < 0.15f ? easeOut(t / 0.15f) * 1.25f : 1 + 0.25f * (float) Math.exp(-(t - 0.15f) * 10) * cos((t - 0.15f) * 30);
				float off = (k - 1) * 0.55f;
				float x = rx * off + faceX * 0.3f;
				float z = rz * off + faceZ * 0.3f;
				float y = 2.45f + 0.06f * sin(time * 5 + k) + leave * 0.6f;
				float a = 1 - leave;
				card(out, x, y, z, 0.62f * pop, 0.62f * pop, 0, CELL_GLYPH + 6, gold, 0.35f * a, true);
				card(out, x, y, z, 0.5f * pop, 0.5f * pop, 0, CELL_GLYPH + 6, mix(light, 0xFFFFFF, 0.3f), a, true);
				out.sprite(x, y, z, 0.5f * pop, gold, 0.25f * a, GLOW);
			}
			out.sprite(0, 0.03f, 0, 1.8f, gold, 0.3f * clamp01(time * 3) * (1 - leave), DISC);
		}

		// ---- The voxel effects: Voxel Break, Line Clear, Block Rocket, GG, Cube Vortex ----
		// Real little boxes (the voxel auras' cube), nothing else: crisp, they blink out instead of fading.

		/** A cube of the body: four pixels of a skin. */
		private static final float BODY_CUBE = 0.225f;
		/** Line Clear: a cell of its field, which piece each cell of its three rows (bottom first) belongs to and the pieces' own colours. */
		private static final float LINE_CELL = 0.3f;
		private static final int[] LINE_PIECE = {0, 0, 0, 1, 0, 2, 1, 1, 2, 2, 2, 1};
		private static final int[] LINE_COLORS = {0x35D6F2, 0xF7D038, 0xA85CF0};
		/** When the first piece lands and how much later each next one; when the bottom row clears and each next one. */
		private static final float LINE_LAND = 0.26f;
		private static final float LINE_GAP = 0.2f;
		private static final float LINE_CLEAR = 0.94f;
		private static final float LINE_STEP = 0.26f;
		/** Block Rocket: when it bursts, and how high. */
		private static final float ROCKET_BURST = 0.6f;
		private static final float ROCKET_TOP = 2.7f;
		/** GG: a pixel of the letters, and a G's five rows (five bits each, the left column highest). */
		private static final float GG_PIXEL = 0.1f;
		private static final int[] GG_ROWS = {0x0F, 0x10, 0x17, 0x11, 0x0E};
		/** Cube Vortex: when the middle cube pops. */
		private static final float VORTEX_POP = 1.58f;

		/** This frame's boxes (eight numbers and a colour each), kept until {@link #drawVoxels}. */
		private static final int VOXELS = 128;
		private final float[] voxels = new float[VOXELS * 8];
		private final int[] voxelColors = new int[VOXELS];
		private final float[] voxelFar = new float[VOXELS];
		private final int[] voxelOrder = new int[VOXELS];
		private int voxelCount;
		/** Where the viewer is, from the victim's feet - once {@link #viewer} told. */
		private float viewX;
		private float viewY;
		private float viewZ;
		private boolean viewed;

		/** Where the viewer is now, from the victim's feet (blocks): the voxel effects' boxes are drawn far to near from there. */
		public void viewer(double x, double y, double z) {
			viewX = (float) x;
			viewY = (float) y;
			viewZ = (float) z;
			viewed = true;
			if (kind.ordinal() >= Kind.NUKE.ordinal()) {
				// The drawn pictures keep turning towards whoever watches.
				turn(x, z);
			}
		}

		private void voxel(Out out, float x, float y, float z, float hx, float hy, float hz, float yaw, float tilt, int rgb) {
			if (voxelCount >= VOXELS || hx <= 0.002f || hy <= 0.002f) {
				return;
			}
			int o = voxelCount * 8;
			voxels[o] = x;
			voxels[o + 1] = y;
			voxels[o + 2] = z;
			voxels[o + 3] = hx;
			voxels[o + 4] = hy;
			voxels[o + 5] = hz;
			voxels[o + 6] = yaw;
			voxels[o + 7] = tilt;
			voxelColors[voxelCount] = rgb;
			voxelCount++;
		}

		/**
		 * Draws the frame's boxes, the farthest first: nothing here writes depth, so a box next to another (the letters'
		 * squares, the rows' blocks) must come after the one behind it. Far is measured from the viewer, or about where one stood.
		 */
		private void drawVoxels(Out out) {
			for (int i = 0; i < voxelCount; i++) {
				float dx = voxels[i * 8] - (viewed ? viewX : faceX * 6);
				float dy = voxels[i * 8 + 1] - (viewed ? viewY : 1.7f);
				float dz = voxels[i * 8 + 2] - (viewed ? viewZ : faceZ * 6);
				float far = dx * dx + dy * dy + dz * dz;
				int k = i;
				while (k > 0 && voxelFar[k - 1] < far) {
					voxelFar[k] = voxelFar[k - 1];
					voxelOrder[k] = voxelOrder[k - 1];
					k--;
				}
				voxelFar[k] = far;
				voxelOrder[k] = i;
			}
			for (int i = 0; i < voxelCount; i++) {
				int o = voxelOrder[i] * 8;
				AuraEffects.Emitter.cube(out, voxels[o], voxels[o + 1], voxels[o + 2], voxels[o + 3], voxels[o + 4], voxels[o + 5], voxels[o + 6], voxels[o + 7], BLOCK,
						voxelColors[voxelOrder[i]], 1f);
			}
			voxelCount = 0;
		}

		/** Crisp vanishing: shown until {@code end}, on and off through the last {@code length} seconds. */
		private static boolean shows(float t, float end, float length) {
			return t < end && (t < end - length || (int) ((end - t) * 24) % 2 == 1);
		}

		/** The turn that makes a box face the viewer. */
		private float faceYaw() {
			return (float) Math.atan2(faceX, faceZ);
		}

		/**
		 * The victim as 26 cubes: {across, up, towards the viewer, part (0 head, 1 body and arms, 2 legs)} of cube
		 * {@code i} - two legs and the body three cubes high, an arm each side, a head of eight.
		 */
		private static float[] bodyCube(int i) {
			float u = BODY_CUBE;
			if (i < 6) {
				return new float[] {(i % 2 - 0.5f) * u, (i / 2 + 0.5f) * u, 0f, 2f};
			}
			if (i < 12) {
				return new float[] {((i - 6) % 2 - 0.5f) * u, ((i - 6) / 2 + 3.5f) * u, 0f, 1f};
			}
			if (i < 18) {
				return new float[] {((i - 12) % 2 * 3 - 1.5f) * u, ((i - 12) / 2 + 3.5f) * u, 0f, 1f};
			}
			int j = i - 18;
			return new float[] {(j % 2 - 0.5f) * u, (j / 4 + 6.5f) * u, (j / 2 % 2 - 0.5f) * u, 0f};
		}

		/** Voxel Break: the body's cubes, held a moment, then thrown apart - and a few crumbs. */
		private void breakBody() {
			float yaw = faceYaw();
			for (int i = 0; i < 26; i++) {
				float[] b = bodyCube(i);
				P p = add(faceZ * b[0] + faceX * b[2], b[1], -faceX * b[0] + faceZ * b[2], rnd(1.5f, 2.1f), BODY_CUBE / 2, VOXEL);
				p.hold = 0.16f;
				p.tone = b[3] * 0.5f;
				p.rot = yaw;
				float d = Math.max(0.12f, (float) Math.sqrt(p.x * p.x + p.z * p.z));
				float v = rnd(0.4f, 1f);
				float a = rnd(0, TAU);
				float w = rnd(0.2f, 0.7f);
				p.vx = p.x / d * v + cos(a) * w;
				p.vz = p.z / d * v + sin(a) * w;
				p.vy = rnd(2.2f, 4f) + (p.y - 0.9f) * 1.3f;
				p.gravity = 15f;
				p.spin = rnd(-9, 9);
			}
			for (int k = 0; k < 12; k++) {
				float a = rnd(0, TAU);
				P p = add(rnd(-0.2f, 0.2f), rnd(0.3f, 1.6f), rnd(-0.2f, 0.2f), rnd(0.9f, 1.5f), 0.04f, VOXEL);
				p.hold = 0.16f;
				p.tone = rnd(0, 1);
				float v = rnd(0.9f, 2.1f);
				p.vx = cos(a) * v;
				p.vz = sin(a) * v;
				p.vy = rnd(2.5f, 5f);
				p.gravity = 15f;
				p.spin = rnd(-12, 12);
				p.rot = rnd(0, TAU);
			}
		}

		/** A Line Clear piece's colour: its own, or a shade of the chosen one. */
		private int pieceColor(Settings s, int piece) {
			return s.color() == 0 ? LINE_COLORS[piece] : color(s, piece * 0.5f, piece * 0.31f);
		}

		/** Line Clear's loose bits: dust each side as a piece lands, a crumb from every block of a clearing row. */
		private void lineClearCrumbs() {
			float rx = faceZ;
			float rz = -faceX;
			for (int k = 0; k < 3; k++) {
				if (at(LINE_LAND + k * LINE_GAP)) {
					for (int side = -1; side <= 1; side += 2) {
						for (int n = 0; n < 2; n++) {
							P p = add(rx * side * 0.62f, 0.05f, rz * side * 0.62f, rnd(0.4f, 0.55f), 0.03f, VOXEL);
							float v = side * rnd(0.8f, 2f);
							p.vx = rx * v + faceX * rnd(-0.5f, 0.5f);
							p.vz = rz * v + faceZ * rnd(-0.5f, 0.5f);
							p.vy = rnd(1f, 2.2f);
							p.gravity = 12f;
							p.pick = k;
							p.spin = rnd(-8, 8);
						}
					}
				}
				if (at(LINE_CLEAR + k * LINE_STEP)) {
					for (int col = 0; col < 4; col++) {
						float x = (col - 1.5f) * LINE_CELL;
						P p = add(rx * x, LINE_CELL / 2, rz * x, rnd(0.55f, 0.8f), 0.045f, VOXEL);
						float v = (col - 1.5f) * rnd(0.6f, 1.1f);
						p.vx = rx * v + faceX * rnd(-0.6f, 0.6f);
						p.vz = rz * v + faceZ * rnd(-0.6f, 0.6f);
						p.vy = rnd(2.2f, 3.6f);
						p.gravity = 13f;
						p.pick = LINE_PIECE[k * 4 + col];
						p.spin = rnd(-10, 10);
					}
				}
			}
		}

		private void drawLineClear(Settings s, Out out) {
			float rx = faceZ;
			float rz = -faceX;
			float yaw = faceYaw();
			for (int i = 0; i < 12; i++) {
				int col = i % 4;
				int row = i / 4;
				int piece = LINE_PIECE[i];
				float land = LINE_LAND + piece * LINE_GAP;
				float clear = LINE_CLEAR + row * LINE_STEP;
				// A row goes from its middle outwards.
				float gone = clear + (col == 0 || col == 3 ? 0.06f : 0);
				if (time < land - 0.26f || time >= gone + 0.08f) {
					continue;
				}
				// Falling a whole cell at a time; a row drops into the place of each one cleared under it.
				int above = time < land ? (int) ((land - time) / 0.028f) + 1 : 0;
				int below = 0;
				for (int c = 0; c < row; c++) {
					if (time >= LINE_CLEAR + c * LINE_STEP + 0.15f) {
						below++;
					}
				}
				float squash = time > gone ? 1 - (time - gone) / 0.08f : 1;
				// All three rows flash once they are full, then each again just before it goes.
				boolean white = time >= 0.7f && time < 0.88f && (int) ((time - 0.7f) * 22) % 2 == 0 || time >= clear - 0.09f;
				float h = LINE_CELL * 0.47f;
				float x = (col - 1.5f) * LINE_CELL;
				voxel(out, rx * x, (row - below + above + 0.5f) * LINE_CELL, rz * x, h * squash, h * squash, h, yaw, 0, white ? 0xFFFFFF : pieceColor(s, piece));
			}
		}

		private void drawCubeRocket(Settings s, Out out) {
			float rx = faceZ;
			float rz = -faceX;
			float yaw = faceYaw();
			int c0 = color(s, 0f, 0);
			int c1 = color(s, 1f, 0.5f);
			float launch = 0.18f;
			if (time < ROCKET_BURST + 0.05f) {
				// The cube: ducking, then stretched on its way up, swelling white as it bursts.
				float y = ROCKET_TOP;
				float hx = 0.22f;
				float hy = 0.22f;
				float spin = 0;
				if (time < launch) {
					float k = ease(time / launch);
					hy = 0.15f * (1 - 0.45f * k);
					hx = 0.15f * (1 + 0.3f * k);
					y = 0.45f + hy;
				} else if (time < ROCKET_BURST) {
					float u = (time - launch) / (ROCKET_BURST - launch);
					y = 0.6f + (ROCKET_TOP - 0.6f) * easeOut(u);
					hy = 0.15f * (1 + 0.7f * (1 - u));
					hx = 0.15f * (1 - 0.3f * (1 - u));
					spin = TAU / 2 * easeOut(u);
				}
				voxel(out, 0, y, 0, hx, hy, hx, yaw + spin, 0, time >= ROCKET_BURST ? 0xFFFFFF : c0);
			}
			// Its trail: a cube left every so often, shrinking away.
			for (int i = 0; i < 7; i++) {
				float yi = 0.8f + i * 0.27f;
				float ui = 1 - (float) Math.pow(1 - (yi - 0.6f) / (ROCKET_TOP - 0.6f), 1 / 3.0);
				float age = time - (launch + (ROCKET_BURST - launch) * ui) - 0.03f;
				if (age > 0 && age < 0.4f) {
					float h = 0.05f * (1 - age / 0.4f);
					voxel(out, 0, yi, 0, h, h, h, yaw + i * 0.6f, 0, c1);
				}
			}
			// The burst: a square of sixteen cubes facing you, a smaller square of eight inside, sagging before they blink out.
			for (int i = 0; i < 24; i++) {
				boolean inner = i >= 16;
				int n = inner ? 2 : 4;
				int j = inner ? i - 16 : i;
				int side = j / n;
				float along = -1 + (j % n) * 2f / n;
				float a = side == 0 ? along : side == 1 ? 1 : side == 2 ? -along : -1;
				float b = side == 0 ? 1 : side == 1 ? -along : side == 2 ? -1 : along;
				float from = ROCKET_BURST + (inner ? 0.13f : 0.04f);
				float end = (inner ? 1.45f : 1.7f) + (i * 7 % 16) / 16f * 0.3f;
				if (time < from || !shows(time, end, 0.25f)) {
					continue;
				}
				float r = (inner ? 0.4f : 0.85f) * easeOut((time - from) / 0.38f);
				float sag = time > 1.05f ? (time - 1.05f) * (time - 1.05f) * 0.7f : 0;
				float h = inner ? 0.055f : 0.075f;
				int c = mix(inner ? c0 : c1, 0xFFFFFF, clamp01(1 - (time - from) * 9));
				voxel(out, rx * a * r, ROCKET_TOP + b * r - sag, rz * a * r, h, h, h, yaw + time * 2, 0, c);
			}
		}

		private void drawGg(Settings s, Out out) {
			// Popping up with a bounce, spinning in side-on and swinging to a stop.
			float pop = time < 0.16f ? easeOut(time / 0.16f) * 1.18f : 1 + 0.18f * (float) Math.exp(-(time - 0.16f) * 9) * cos((time - 0.16f) * 24);
			float middle = 0.35f + 1.25f * easeOut(time / 0.28f);
			float yaw = faceYaw() + 1.5f * (float) Math.exp(-time * 3.4f) * cos(time * 10.5f);
			float cy = cos(yaw);
			float sy = sin(yaw);
			for (int i = 0; i < 50; i++) {
				int r = i / 5 % 5;
				int col = i / 25 * 6 + i % 5;
				if ((GG_ROWS[r] >> (4 - i % 5) & 1) == 0) {
					continue;
				}
				// Coming apart from the left, each square lifting off and shrinking.
				float gone = time - 1.3f - col * 0.04f - (col * 3 + r * 5) % 4 * 0.025f;
				if (gone > 0 && !shows(gone, 0.42f, 0.2f)) {
					continue;
				}
				float lift = gone > 0 ? 0.35f * gone + 1.6f * gone * gone : 0;
				float h = GG_PIXEL / 2 * pop * (gone > 0 ? 1 - 0.7f * gone / 0.42f : 1);
				float lx = (col - 5) * GG_PIXEL * pop;
				int c = mix(color(s, r / 4f, col * 0.1f), 0xFFFFFF, clamp01(1 - time * 4.5f));
				voxel(out, cy * lx, middle + (2 - r) * GG_PIXEL * pop + lift, -sy * lx, h, h, Math.min(h, GG_PIXEL * 0.45f), yaw, 0, c);
			}
		}

		private void drawVortex(Settings s, Out out) {
			float yaw = faceYaw();
			int eaten = 0;
			for (int i = 0; i < 26; i++) {
				float[] b = bodyCube(i);
				float u = (time - 0.12f - (i * 7 % 26) / 26f * 0.5f) / 0.7f;
				if (u >= 0.93f) {
					// Inside the middle cube by now.
					eaten++;
					continue;
				}
				u = clamp01(u);
				// Swung out and round, then in - faster the closer it gets.
				float k = u * u;
				float ox = faceZ * b[0] + faceX * b[2];
				float oz = -faceX * b[0] + faceZ * b[2];
				float r = (float) Math.sqrt(ox * ox + oz * oz) * (1 - k) + 0.55f * sin((float) Math.PI * u) * (1 - 0.4f * u);
				float a = (float) Math.atan2(oz, ox) + 6.5f * k;
				float h = BODY_CUBE / 2 * (1 - 0.6f * k);
				voxel(out, r * cos(a), 1f + (b[1] - 1f) * (1 - k), r * sin(a), h, h, h, yaw + 5 * k, 3 * k, color(s, b[3] * 0.4f, i * 0.07f));
			}
			if (time > 0.3f && time < VORTEX_POP) {
				// The middle cube: dark, growing with every cube it takes, squeezed small and flashing white before it pops.
				float h = clamp01((time - 0.3f) / 0.15f) * (0.07f + 0.15f * eaten / 26f);
				boolean white = time > VORTEX_POP - 0.06f;
				h *= white ? 0.75f : time > 1.36f ? 1 - 0.45f * ease((time - 1.36f) / 0.16f) : 1;
				voxel(out, 0, 1f, 0, h, h, h, time * 4, time * 2.6f, white ? 0xFFFFFF : mix(color(s, 1f, 0), 0x000000, 0.35f));
			}
			if (time >= VORTEX_POP) {
				// Eight cubes thrown to the corners.
				float f = time - VORTEX_POP;
				float d = (0.18f + 0.6f * easeOut(f / 0.32f)) * 0.58f;
				float c = cos(yaw + 0.6f);
				float sn = sin(yaw + 0.6f);
				for (int i = 0; i < 8; i++) {
					if (!shows(time, 2f + (i * 3 % 8) / 8f * 0.2f, 0.25f)) {
						continue;
					}
					float x = (i % 2 * 2 - 1) * d;
					float z = (i / 2 % 2 * 2 - 1) * d;
					float y = (i / 4 * 2 - 1) * d;
					int rgb = mix(color(s, i % 2 * 0.7f + 0.15f, i * 0.1f), 0xFFFFFF, clamp01(1 - f * 8));
					voxel(out, x * c + z * sn, 1f + y - 0.5f * f * f, -x * sn + z * c, 0.08f, 0.08f, 0.08f, yaw + f * 3, f * 2, rgb);
				}
			}
		}

		// ---- The pixel effects: drawn frame by frame (tools/cosmetics/killfx_anim_art.py), played on cards facing the viewer ----

		/**
		 * Picture {@code n}, its lower edge at {@code y}, {@code side} to the viewer's right of the middle and {@code front} towards
		 * them; a chosen colour (at {@code f} between its two shades) dyes what may be dyed.
		 */
		private void pic(Settings s, Out out, float side, float y, float front, float w, float h, int n, float f) {
			pic(s, out, side, y, front, w, h, n, f, 0, false);
		}

		private void pic(Settings s, Out out, float side, float y, float front, float w, float h, int n, float f, float rot, boolean flip) {
			float x = faceZ * side + faceX * front;
			float z = -faceX * side + faceZ * front;
			int kept = AuraEffects.keeps(s, n);
			if (kept >= 0) {
				card(out, x, y + h / 2, z, w, h, rot, kept, 0xFFFFFF, 1f, flip);
			}
			card(out, x, y + h / 2, z, w, h, rot, AuraEffects.picture(s, n), AuraEffects.dyes(s, n) ? color(s, f, f) : 0xFFFFFF, 1f, flip);
		}

		/** Which of {@code n} pictures shows, {@code each} seconds apiece from {@code from} on; -1 before and after. */
		private int step(float from, float each, int n) {
			int k = (int) Math.floor((time - from) / each);
			return time < from || k >= n ? -1 : k;
		}

		private void crumbs(int n, float y, float speed, float size) {
			for (int k = 0; k < n; k++) {
				float a = rnd(0, TAU);
				float v = rnd(0.3f, 0.7f) * speed;
				P p = add(0.2f * cos(a), y, 0.2f * sin(a), rnd(0.7f, 1.2f), rnd(0.5f, 1f) * size, VOXEL);
				p.vx = v * cos(a);
				p.vz = v * sin(a);
				p.vy = rnd(0.7f, 1.4f) * speed;
				p.gravity = 15f;
				p.spin = rnd(-9, 9);
				p.tone = p.seed;
			}
		}

		private void drawNuke(Settings s, Out out) {
			float hit = 0.36f;
			if (time < hit) {
				float w = time / hit;
				pic(s, out, 0, 1.2f + 6f * (1 - w * w), 0.1f, 0.85f, 1.7f, K_BOMB, 0.8f);
				return;
			}
			int d = step(hit + 0.04f, 0.09f, 5);
			int n = step(hit + 0.1f, 0.165f, 12);
			if (n >= 0) {
				pic(s, out, 0, 0, 0, 5f, 5f, K_NUKE + n, 0.35f);
			}
			if (d >= 0) {
				pic(s, out, 0, 0, 0.2f, 5.6f, 2.8f, K_DUST + d, 0.5f);
			}
			int b = step(hit, 0.05f, 4);
			if (b >= 0) {
				pic(s, out, 0, -1f, 0.3f, 4.4f, 4.4f, K_BOOM + b, 0.2f);
			}
		}

		private void pillar(Settings s, Out out, float side, float front, float from, float until, float w, float h, boolean flip) {
			int n = step(from, 0.06f, 3);
			if (n < 0 && time >= from) {
				n = time < until ? 3 + (int) ((time - from) * 13) % 4 : step(until, 0.07f, 3) < 0 ? -1 : 7 + step(until, 0.07f, 3);
			}
			if (n >= 0) {
				pic(s, out, side, 0, front, w, h, K_PILLAR + n, 0.4f, 0, flip);
			}
		}

		private void drawHellfire(Settings s, Out out) {
			pillar(s, out, -0.95f, -0.3f, 0.16f, 1.5f, 1.4f, 2.8f, true);
			pillar(s, out, 0.95f, -0.3f, 0.24f, 1.4f, 1.3f, 2.6f, false);
			pillar(s, out, 0, 0.05f, 0.04f, 1.5f, 2.3f, 4.4f, false);
			float t = time - 0.42f;
			if (t > 0 && shows(time, 2.1f, 0.3f)) {
				// Up out of the fire, then laughing: the jaw goes up and down.
				float up = easeOut(t / 0.4f);
				int jaw = t < 0.35f ? 0 : new int[] {1, 2, 2, 1, 0}[(int) ((t - 0.35f) * 15) % 5];
				float shake = t < 0.35f ? 0 : 0.05f * ((int) (time * 15) % 2);
				pic(s, out, 0, 0.4f + 1f * up + shake + 0.25f * t, 0.3f, 1.8f, 2.4f, K_SKULL + jaw, 0.4f);
			}
		}

		private void drawManeater(Settings s, Out out) {
			int n;
			if (time < 0.5f) {
				n = Math.min(4, (int) (time / 0.075f));
			} else if (time < 0.56f) {
				n = 5;
			} else if (time < 1.5f) {
				n = 6 + (int) ((time - 0.56f) * 8) % 3;
			} else if (time < 1.75f) {
				n = 9;
			} else {
				n = time < 1.92f ? 6 : time < 2.02f ? 1 : time < 2.12f ? 0 : -1;
			}
			if (n >= 0) {
				pic(s, out, 0, 0, 0.15f, 3.9f, 3.9f, K_CHOMP + n, 0.4f);
			}
		}

		private void drawTsunami(Settings s, Out out) {
			float hit = 0.74f;
			if (time < hit) {
				int n = Math.min(6, (int) (time / 0.105f));
				pic(s, out, -2f + 2f * ease(time / 0.6f), 0, 0.15f, 4.4f, 4.4f, K_SURF + n, 0.5f);
				return;
			}
			float t = time - hit;
			int n = t < 0.12f ? 0 : t < 0.42f ? 1 : t < 0.72f ? 2 : -1;
			if (n >= 0) {
				pic(s, out, 0, 0, 0.15f, 4.6f, 4.6f * (n == 1 ? 1 - 0.25f * (t - 0.12f) : 1), K_SURF + 7 + n, 0.5f);
			}
		}

		private void drawCombo(Settings s, Out out) {
			for (int k = 0; k < 3; k++) {
				int n = step(0.04f + 0.15f * k, 0.045f, 5);
				if (n >= 0) {
					pic(s, out, 0, k == 2 ? 0.1f : -0.85f, 0.3f + 0.05f * k, 3.3f, 3.3f, K_CUT + n, 0.4f, new float[] {0.3f, -0.2f, -2.3f}[k], k == 1);
				}
			}
			int n = step(0.62f, 0.06f, 5);
			if (n >= 0) {
				pic(s, out, 0, -1.7f, 0.4f, 4.8f, 4.8f, K_CUT + n, 0.6f, -0.45f, false);
			}
			n = step(0.62f, 0.07f, 4);
			if (n >= 0) {
				pic(s, out, 0, -1.2f, 0.5f, 4.6f, 4.6f, K_CLASH + n, 0.4f);
			}
		}

		private void drawBonk(Settings s, Out out) {
			float hit = 0.38f;
			boolean flat = time >= hit;
			int n = time < 0.1f ? 0 : time < 0.28f ? 1 : time < 0.33f ? 2 : time < hit ? 3 : time < 0.8f ? 4 : time < 0.88f ? 3 : time < 0.95f ? 2 : time < 1.02f ? 0 : -1;
			if (n >= 0) {
				// The head lands on the middle; it bounces once.
				float hop = flat && time < 0.55f ? 0.35f * (float) Math.abs(Math.sin((time - hit) / 0.17f * Math.PI)) * (1 - (time - hit) / 0.17f) : 0;
				pic(s, out, 1.13f, hop, 0.2f, 3.6f, 3.6f, K_HAMMER + n, 0.6f);
			}
			int d = step(hit, 0.07f, 5);
			if (d >= 0) {
				pic(s, out, 0, 0, 0.3f, 4.2f, 2.1f, K_DUST + d, 0.5f);
			}
			if (flat && shows(time, 1.05f, 0.15f)) {
				float pop = time - hit < 0.1f ? 0.6f + 7f * (time - hit) : 1.3f - 0.3f * easeOut((time - hit - 0.1f) / 0.12f);
				pic(s, out, -0.2f, 2.7f - 0.75f * pop, 0.5f, 3f * pop, 1.5f * pop, K_BONK, 0.15f, 0.12f, false);
			}
			if (time > 1f && shows(time, 2f, 0.35f)) {
				// Seeing stars.
				for (int k = 0; k < 4; k++) {
					float a = time * 5 + k * TAU / 4;
					pic(s, out, 0.6f * cos(a), 0.55f + 0.12f * sin(a), -0.4f * sin(a), 0.3f, 0.3f, K_STAR, 0);
				}
			}
		}

		private void drawZapped(Settings s, Out out) {
			boolean hot = time > 0.32f && time < 1f;
			int beat = (int) (time * 14);
			if (time < 1.75f || shows(time, 2f, 0.25f)) {
				float in = easeOut(time / 0.25f);
				int c = hot && beat % 3 != 2 ? 3 + beat % 2 : (int) (time * 6) % 3;
				pic(s, out, 0, 2.55f + (1 - in) * 1.2f, 0.1f, 2.3f * in, 2.3f * in, A_CLOUD + c, 0.5f);
			}
			// Every strike bursts on the ground, the last one biggest.
			if (hot) {
				pic(s, out, 0, -0.75f, 0.15f, 1.9f, 1.9f, K_BOOM + beat % 3, 0.5f);
			}
			int b = step(1f, 0.07f, 8);
			if (b >= 0) {
				pic(s, out, 0, -1.1f, 0.25f, 3.4f, 3.4f, K_BOOM + b, 0.5f);
			}
			if (hot) {
				int n = beat % 3;
				pic(s, out, 0.05f, 0.1f, 0.2f, 1.65f, 3.15f, K_STRIKE + n, 0.5f, 0, beat % 2 == 0);
			}
		}

		private void drawAbducted(Settings s, Out out) {
			float in = easeOut(time / 0.32f);
			float gone = Math.max(0, time - 1.75f);
			float side = -4.5f * (1 - in) + 26 * gone * gone;
			float high = 3.1f + 1.5f * (1 - in) + 9 * gone * gone + 0.06f * sin(time * 6);
			boolean lit = time > 0.32f && time < 1.35f;
			if (lit) {
				float w = clamp01((time - 0.32f) / 0.12f) * clamp01((1.35f - time) / 0.1f);
				pic(s, out, 0, 0, -0.1f, 2.3f * w, 3.75f, A_BEAM + (int) (time * 10) % 4, 0.2f);
			}
			float fall = time - 1.45f;
			if (fall > 0 && shows(time, 2.9f, 0.3f)) {
				// Fair is fair: a cow for it.
				float y = 3f - 11 * fall * fall;
				if (y < 0) {
					float t = fall - 0.522f;
					y = Math.max(0, 1.6f * t - 6f * t * t);
				}
				pic(s, out, 0, y - 0.35f, 0.1f, 1.7f, 1.7f, A_COW, 0);
			}
			if (gone < 0.6f) {
				pic(s, out, side, high, 0.2f, 2.9f, 2.9f, A_SAUCER + (int) (time * 10) % 6, 0.2f, gone > 0 ? -0.35f : 0.35f * (1 - in), false);
			}
		}

		private void drawHighscore(Settings s, Out out) {
			float hit = 0.66f;
			float in = easeOut(time / 0.18f);
			float gone = Math.max(0, time - 1.35f);
			float side = time < 0.6f ? 0.7f * sin(time * 11) * in : 0.7f * sin(6.6f) * Math.max(0, 1 - (time - 0.6f) * 5);
			for (int k = 0; k < 4; k++) {
				float t = time - 0.14f - 0.13f * k;
				if (t > 0 && t < 0.13f) {
					float from = 0.7f * sin((0.14f + 0.13f * k) * 11);
					pic(s, out, from * (1 - t / 0.13f), 3f - 13f * t, 0.15f, 0.12f, 0.5f, K_PILLAR + 1, 0.2f);
				} else if (t >= 0.13f && t < 0.2f) {
					pic(s, out, 0.2f * (k % 2 * 2 - 1), 0.75f, 0.2f, 1.1f, 1.1f, K_BOOM + 1, 0.3f);
				}
			}
			int n = step(hit, 0.075f, 8);
			if (n >= 0) {
				pic(s, out, 0, -1.2f, 0.25f, 4.4f, 4.4f, K_BOOM + n, 0.3f);
			}
			float t = time - 1.04f;
			if (t > 0 && shows(time, 2.05f, 0.3f)) {
				float pop = t < 0.08f ? 0.5f + 9 * t : 1.22f - 0.22f * easeOut((t - 0.08f) / 0.12f);
				pic(s, out, 0, 1.3f + 0.5f * easeOut(t / 0.7f), 0.4f, 2.6f * pop, 1.3f * pop, K_SCORE, 0.2f);
			}
			if (gone < 0.5f) {
				pic(s, out, side, 3f + 2.5f * (1 - in) + 14 * gone * gone, 0.1f, 1.15f, 1.15f, A_SHIP + (int) (time * 12) % 3, 0.4f, gone > 0 ? 0 : (float) Math.PI, false);
			}
		}

		private void drawAscended(Settings s, Out out) {
			float w = 2.1f * Math.min(1, (int) (time * 24) / 4f) * Math.min(1, Math.max(0, (int) ((2.35f - time) * 24)) / 4f);
			if (w > 0) {
				for (int k = 0; k < 2; k++) {
					pic(s, out, 0, 4.2f * k, -0.3f, w, 4.2f, K_RAY + (int) (time * 6) % 2, 0.15f);
				}
			}
			float t = time - 0.2f;
			if (t > 0) {
				float up = 0.2f + 0.8f * t + 0.75f * t * t;
				float k = clamp01(t / 0.12f);
				pic(s, out, 0.16f * sin(t * 4), up - 0.5f, 0.1f, 2.5f * k, 2.5f * k, K_ANGEL + (int) (time * 9) % 4, 0.1f);
			}
			for (int k = 0; k < 7; k++) {
				int n = step(0.25f + 0.24f * k, 0.09f, 4);
				if (n >= 0) {
					pic(s, out, 0.95f * sin(k * 2.4f), 0.5f + 0.35f * k + (k * 5 % 3) * 0.3f, 0.25f, 0.5f, 0.5f, K_GLINT + n, 0.1f);
				}
			}
		}

		private void drawSamurai(Settings s, Out out) {
			float[] turn = {0.62f, -0.55f, 1.35f};
			for (int k = 0; k < 3; k++) {
				float from = 0.05f + 0.15f * k;
				int n = step(from, 0.055f, 4);
				if (n >= 0) {
					pic(s, out, 0, -0.6f, 0.3f + 0.04f * k, 5.2f, 3.2f, K_SLASH + n, 0.5f, turn[k], false);
				}
			}
			float t = time - 0.5f;
			if (t < 0) {
				return;
			}
			// Petals burst out, then sail down in a slow whirl.
			for (int k = 0; k < 34; k++) {
				float a = k * 2.4f;
				float far = (0.5f + 1.5f * (k * 7 % 10) / 10f) * easeOut(t / 0.7f);
				float swing = a + 0.9f * t;
				float y = 1f + 1.5f * sin(k * 1.7f) * easeOut(t / 0.5f) - 0.55f * t * t * (0.7f + 0.1f * (k % 5)) + 0.06f * sin(t * 7 + k);
				if (y < 0.05f || t > 1.25f + 0.025f * (k % 17)) {
					continue;
				}
				float size = 0.24f + 0.05f * (k % 4);
				pic(s, out, far * cos(swing), y, far * sin(swing), size, size, K_PETAL + ((int) (time * 8) + k) % 3, 0.3f, a + (int) (time * 8) * 0.5f, k % 2 == 0);
			}
			if (shows(time, 1.75f, 0.25f)) {
				// The blade held up; a gleam runs along it.
				float in = clamp01(t / 0.1f);
				pic(s, out, 0, 0.1f, 0.45f, 2f * in, 2f * in, K_KATANA, 0);
				int g = step(0.72f, 0.07f, 4);
				if (g >= 0) {
					float q = (time - 0.72f) / 0.28f;
					pic(s, out, -0.15f + 0.85f * q, 0.65f + 0.85f * q, 0.6f, 0.9f, 0.9f, K_GLINT + g, 0);
				}
			}
		}

		private void drawSevens(Settings s, Out out) {
			float in = time < 0.14f ? easeOut(time / 0.14f) * 1.12f : 1 + 0.12f * Math.max(0, 1 - (time - 0.14f) / 0.08f);
			float size = 3f * in * clamp01((2.65f - time) / 0.12f);
			float won = time - 1.2f;
			// The machine shakes while its reels spin and jumps when it pays out.
			float shake = time > 0.35f && time < 1.2f ? 0.02f * ((int) (time * 24) % 2) : 0;
			float hop = won > 0 && won < 0.2f ? 0.25f * sin(won / 0.2f * (float) Math.PI) : 0;
			if (size <= 0) {
				return;
			}
			float px = size / 48f;
			int lamps = won > 0 ? (int) (time * 9) % 2 * 2 : (int) (time * 5) % 2 * 2;
			pic(s, out, shake + 3 * px, hop, 0.1f, size, size, K_SLOT + (time > 0.22f && time < 0.5f ? 1 : lamps), 0.6f);
			for (int k = 0; k < 3; k++) {
				float stop = 0.7f + 0.22f * k;
				float drop = 0;
				int n;
				if (time >= stop) {
					n = 0;
					drop = 0.8f * Math.max(0, 1 - (time - stop) / 0.08f) * px;
				} else {
					n = time < 0.35f ? 1 + k % 2 : (int) (time * 22 + k) % 2 == 0 ? 3 : (int) (time * 11 + k) % 3;
				}
				pic(s, out, shake + (12 * k - 12) * px, hop + 19 * px + drop, 0.14f, 12 * px, 12 * px, K_REEL + n, 0);
			}
			if (won > 0) {
				for (int k = 0; k < 40; k++) {
					// Thrown up over the crown to both sides or poured out of the tray - never across the reels; gone where they land.
					float t = won - 0.028f * k;
					if (t <= 0) {
						continue;
					}
					boolean tray = k % 4 == 3;
					float way = k % 2 * 2 - 1;
					float x = tray ? 0.9f * sin(k * 2.4f) * t : way * (0.5f + (1.5f + 1.3f * (k * 3 % 7) / 7f) * t);
					float y = tray ? 0.4f + 1f * t - 6f * t * t : 2.5f + (2f + 1.8f * (k * 3 % 5) / 5f) * t - 6.5f * t * t;
					if (y > 0) {
						pic(s, out, x, y, 0.3f + (tray ? 1.2f * t : 0.6f * cos(k * 2.4f) * t), 0.36f, 0.36f, K_COIN + ((int) (time * 14) + k) % 4, 0);
					}
				}
				if (shows(time, 2.5f, 0.3f)) {
					float pop = won < 0.08f ? 0.5f + 9 * won : 1.22f - 0.22f * easeOut((won - 0.08f) / 0.12f);
					pic(s, out, 0, 3.75f - 0.75f * pop + 0.05f * ((int) (time * 8) % 2), 0.4f, 3f * pop, 1.5f * pop, K_JACKPOT, 0.1f);
				}
			}
		}

		private void drawShark(Settings s, Out out) {
			int n = time < 0.08f ? 0 : time < 0.16f ? 1 : time < 0.42f ? 2 : time < 0.8f ? 3 : time < 0.92f ? 4 : time < 1f ? 0 : -1;
			if (n >= 0) {
				// It shakes what it caught.
				float shake = time > 0.46f && time < 0.8f ? 0.09f * ((int) (time * 18) % 2 * 2 - 1) : 0;
				pic(s, out, shake, 0, 0.15f, 4.2f, 4.2f, K_SHARK + n, 0.7f);
			}
			int w = step(0.96f, 0.17f, 3);
			if (w >= 0) {
				pic(s, out, 0, 0, 0.2f, 3.8f, w == 0 ? 2.6f : 3.4f, K_SURF + 7 + w, 0.4f);
			}
		}

		private void drawSwordrain(Settings s, Out out) {
			float[] sides = {-1.25f, 0.95f, -0.45f, 1.5f, 0.35f, -1.75f, -0.9f};
			float[] fronts = {0.2f, -0.35f, -0.6f, 0.3f, 0.55f, -0.2f, 0.6f};
			for (int k = 0; k < 7; k++) {
				stab(s, out, sides[k], fronts[k], 0.12f + 0.075f * k, 0.9f + 0.1f * (k % 3), 0.16f * sin(k * 2.1f), 1.45f + 0.04f * k);
			}
			stab(s, out, 0, 0.1f, 0.8f, 1.9f, 0, 1.75f);
			int d = step(0.8f, 0.07f, 5);
			if (d >= 0) {
				pic(s, out, 0, 0, 0.35f, 4.8f, 2.4f, K_DUST + d, 0.5f);
			}
		}

		/** A sword {@code w} wide falling in to hit the ground at {@code hit}, gone (after some blinking) at {@code until}. */
		private void stab(Settings s, Out out, float side, float front, float hit, float w, float lean, float until) {
			float t = time - hit;
			if (t < -0.14f || !shows(time, until, 0.2f)) {
				return;
			}
			float high = t < 0 ? -t * 34 : 0;
			// Stuck, it quivers for a moment.
			float quiver = t > 0 && t < 0.25f ? 0.06f * (1 - t / 0.25f) * ((int) (t * 30) % 2 * 2 - 1) : 0;
			pic(s, out, side, high - 0.12f * w, front, w, 2 * w, K_SWORD, 0.9f, lean + quiver, false);
			int g = step(hit, 0.05f, 4);
			if (g >= 0 && w < 1.5f) {
				pic(s, out, side, -0.3f, front + 0.05f, 0.9f, 0.9f, K_GLINT + g, 0);
			}
		}

		private void drawVolcano(Settings s, Out out) {
			float hit = 0.4f;
			int n = time < 0.1f ? 0 : time < 0.22f ? 1 : time < hit ? 2 : time < 0.6f ? 3 : time < 0.85f ? 4 : time < 2.05f ? 5 : time < 2.15f ? 2 : time < 2.25f ? 1 : time < 2.33f ? 0 : -1;
			float size = 4f;
			float top = size * 27 / 48f;
			float shake = time < hit ? 0.04f * ((int) (time * 30) % 2 * 2 - 1) : 0;
			if (time > hit && time < 2f) {
				// The fountain, behind the crater's edge.
				int f = time < hit + 0.18f ? (int) ((time - hit) / 0.06f) : time < 1.8f ? 3 + (int) (time * 13) % 4 : Math.min(9, 7 + (int) ((time - 1.8f) / 0.07f));
				pic(s, out, 0, top - 0.15f, 0.05f, 1.15f, 2.3f, K_PILLAR + f, 0.4f);
			}
			if (n >= 0) {
				pic(s, out, shake, 0, 0.1f, size, size, K_VOLCANO + n, 0.5f);
			}
			for (int k = 0; k < 18; k++) {
				float t = time - hit - 0.07f * k;
				if (t <= 0) {
					continue;
				}
				float y = top + (3.6f + 1.6f * (k * 3 % 5) / 5f) * t - 6f * t * t;
				if (y > 0) {
					float w = 0.32f + 0.1f * (k % 3);
					pic(s, out, 2f * sin(k * 2.4f) * t, y, 0.3f + 1.2f * cos(k * 2.4f) * t, w, w, K_LAVA + ((int) (time * 12) + k) % 2, 0.4f);
				}
			}
			int b = step(hit, 0.055f, 4);
			if (b >= 0) {
				pic(s, out, 0, top - 1.5f, 0.3f, 3f, 3f, K_BOOM + b, 0.3f);
			}
		}

		private void drawKraken(Settings s, Out out) {
			arm(s, out, -0.75f, -0.45f, 0.1f, 3.2f, false);
			arm(s, out, 0.75f, -0.4f, 0.16f, 3.2f, true);
			arm(s, out, -1.15f, 0.25f, 0f, 3.7f, false);
			arm(s, out, 1.15f, 0.3f, 0.06f, 3.7f, true);
			int d = step(0.86f, 0.07f, 5);
			if (d >= 0) {
				pic(s, out, 0, 0, 0.6f, 5f, 2.5f, K_DUST + d, 0.5f);
			}
			int w = step(0.86f, 0.14f, 3);
			if (w >= 0) {
				pic(s, out, 0, 0, 0f, 3.6f, 3.6f, K_SURF + 7 + w, 0.4f);
			}
		}

		/** A tentacle rooted at {@code side}, reaching to the viewer's right (or left, flipped): up, swaying, slammed down, gone. */
		private void arm(Settings s, Out out, float side, float front, float late, float size, boolean flip) {
			float t = time - late;
			int n;
			if (t < 0) {
				return;
			}
			if (time < 0.72f + late / 2) {
				n = t < 0.08f ? 0 : t < 0.16f ? 1 : 2 + (int) (t * 7) % 2;
			} else if (time < 0.82f + late / 2) {
				n = 4;
			} else {
				float u = time - 1.35f - late;
				n = u < 0 ? 5 : u < 0.1f ? 4 : u < 0.2f ? 1 : u < 0.3f ? 0 : -1;
			}
			if (n >= 0) {
				// The root sits 10 of 48 pixels from the picture's edge.
				pic(s, out, side + (flip ? -1 : 1) * size * 14 / 48f, 0, front, size, size, K_TENTACLE + n, 0.7f, 0, flip);
			}
		}

		private void drawFireworks(Settings s, Out out) {
			float[] sides = {-1.05f, 1.15f, -0.2f, 0.1f};
			float[] highs = {2.6f, 3.1f, 3.9f, 2.7f};
			float[] sizes = {2.6f, 2.8f, 3f, 4.6f};
			for (int k = 0; k < 4; k++) {
				float from = k == 3 ? 0.95f : 0.2f * k;
				float t = time - from;
				if (t < 0) {
					continue;
				}
				float fly = 0.36f;
				if (t < fly) {
					float q = easeOut(t / fly);
					pic(s, out, sides[k] * q, (highs[k] - 0.5f) * q, 0.1f, 0.45f, 0.63f, K_ROCKET, 0, 0, false);
					if (q > 0.12f) {
						pic(s, out, sides[k] * (q - 0.12f), (highs[k] - 0.5f) * (q - 0.12f) - 0.2f, 0.05f, 0.3f, 0.3f, K_LAVA + (int) (time * 20) % 2, 0.3f);
					}
					continue;
				}
				int n = t < fly + 0.06f ? 0 : 1 + step(from + fly + 0.06f, k == 3 ? 0.15f : 0.11f, 4);
				if (n == 0 && t >= fly + 0.06f) {
					continue;
				}
				float fall = 0.35f * (t - fly) * (t - fly);
				pic(s, out, sides[k], highs[k] - sizes[k] / 2 - fall, 0.1f + 0.05f * k, sizes[k], sizes[k], K_SHELL + k % 2 * 5 + n, k % 2);
				if (k == 3 && n > 1) {
					// The big one crackles.
					for (int i = 0; i < 9; i++) {
						int g = step(from + fly + 0.22f + 0.035f * i, 0.06f, 4);
						if (g >= 0) {
							float a = i * 2.4f;
							float r = 0.8f + 0.9f * (i * 5 % 9) / 9f;
							pic(s, out, sides[k] + r * cos(a), highs[k] + r * sin(a) - 0.25f - fall, 0.4f, 0.5f, 0.5f, K_GLINT + g, 0.2f);
						}
					}
				}
			}
		}
	}
}
