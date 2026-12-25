package net.veloclient.launcher.sandbox;

import javafx.application.Platform;
import javafx.scene.image.Image;

import java.io.PrintStream;
import java.util.Map;

/** Prints what the Java generators make (noise, chunks, structures, dungeons, textures) for the Rust side to match. */
public class GenGate {
	static long fnv(long h, long v) {
		h ^= v & 0xFF;
		h *= 0x100000001b3L;
		return h;
	}

	static long fnvInt(long h, int v) {
		for (int i = 0; i < 4; i++) {
			h = fnv(h, v >>> (i * 8));
		}
		return h;
	}

	static long image(Image img) {
		long h = 0xcbf29ce484222325L;
		int w = (int) img.getWidth();
		int ht = (int) img.getHeight();
		h = fnvInt(h, w);
		h = fnvInt(h, ht);
		for (int y = 0; y < ht; y++) {
			for (int x = 0; x < w; x++) {
				h = fnvInt(h, img.getPixelReader().getArgb(x, y));
			}
		}
		return h;
	}

	public static void main(String[] args) throws Exception {
		Platform.startup(() -> {
		});
		PrintStream out = new PrintStream(new java.io.FileOutputStream(args[0]), false, "UTF-8");
		long[] seeds = {1L, 12345L, -987654321L, 8_123_456_789_012_345_678L, 0L};
		for (long seed : seeds) {
			out.println("noise " + seed + " " + World.hash(seed, 17) + " " + World.hash(seed, -5000000000L) + " " + World.noise1(seed, 3.7)
					+ " " + World.noise1(seed, -1234.5678) + " " + World.fractal(seed, 77.7, 3) + " " + World.noise2(seed, 5.5, -9.25)
					+ " " + World.noise2(seed, -1000.1, 333.3));
		}
		for (long seed : seeds) {
			for (int mode = 0; mode < 2; mode++) {
				World w = new World(seed);
				if (mode == 1) {
					w.setCleared(0, true);
					w.setCleared(1, true);
					w.setCleared(2, true);
				}
				long all = 0xcbf29ce484222325L;
				for (int cx = -70; cx <= 50; cx++) {
					long h = 0xcbf29ce484222325L;
					for (int lx = 0; lx < 16; lx++) {
						for (int y = 0; y < 128; y++) {
							h = fnvInt(h, w.get(cx * 16 + lx, y));
						}
					}
					all = fnvInt(all, (int) h);
					all = fnvInt(all, (int) (h >>> 32));
					if (cx % 10 == 0) {
						out.println("chunk " + seed + " " + mode + " " + cx + " " + Long.toHexString(h));
					}
				}
				out.println("chunks " + seed + " " + mode + " " + Long.toHexString(all));
				long dh = 0xcbf29ce484222325L;
				long bh = 0xcbf29ce484222325L;
				long wh = 0xcbf29ce484222325L;
				for (int x = -1200; x < 800; x++) {
					dh = fnvInt(dh, w.decorAt(x, w.surface(x) - 1));
					dh = fnvInt(dh, w.decorAt(x, w.surface(x) + 20 + (x & 31)));
					bh = fnvInt(bh, w.biome(x));
					bh = fnvInt(bh, w.surface(x));
					bh = fnvInt(bh, w.isTree(x) ? w.treeTop(x) : -1);
					wh = fnvInt(wh, w.wallAt(x, w.surface(x) + (x & 63) - 4));
					double[] bw = w.biomeWeights(x);
					out.print("");
					bh = fnvInt(bh, (int) (bw[1] * 1e6));
				}
				out.println("decor " + seed + " " + mode + " " + Long.toHexString(dh) + " biome " + Long.toHexString(bh) + " wall " + Long.toHexString(wh));
			}
			World w = new World(seed);
			StringBuilder sb = new StringBuilder("structs " + seed);
			for (int r = -8; r <= 8; r++) {
				World.Structure s = w.structureFor(r);
				sb.append(" [").append(r).append(' ').append(s.type()).append(' ').append(s.x0()).append(' ').append(s.width()).append(' ')
						.append(s.ground()).append(' ').append(s.seed()).append(' ').append(s.smithy());
				for (int[] h : s.houses()) {
					sb.append(' ').append(h[0]).append(':').append(h[1]);
				}
				sb.append(']');
			}
			out.println(sb);
			out.println("gates " + seed + " " + w.gateX(0) + "," + w.gateY(0) + " " + w.gateX(1) + "," + w.gateY(1) + " " + w.gateX(2) + "," + w.gateY(2));
			for (int i = 0; i < 3; i++) {
				Dungeon d = new Dungeon(seed, i);
				long h = 0xcbf29ce484222325L;
				for (int y = 0; y < d.heightTiles; y++) {
					for (int x = 0; x < d.width; x++) {
						h = fnvInt(h, d.get(x, y));
						h = fnvInt(h, d.decorAt(x, y));
					}
				}
				StringBuilder s = new StringBuilder("dungeon " + seed + " " + i + " " + Long.toHexString(h) + " " + d.riddle + " start " + d.startX + "," + d.startY
						+ " plaque " + d.plaqueX + "," + d.plaqueY + " target " + d.targetX + "," + d.targetY + " glyph");
				for (int g : d.glyphTarget) {
					s.append(' ').append(g);
				}
				s.append(" rune");
				for (int g : d.runeSymbol) {
					s.append(' ').append(g);
				}
				s.append(" puzzle");
				for (int[] p : d.puzzle) {
					s.append(' ').append(p[0]).append(',').append(p[1]);
				}
				s.append(" doors");
				for (int[] p : d.doors) {
					s.append(' ').append(p[0]).append(',').append(p[1]).append(',').append(p[2]);
				}
				s.append(" traps");
				for (int[] p : d.traps) {
					s.append(' ').append(p[0]).append(',').append(p[1]).append(',').append(p[2]).append(',').append(p[3]);
				}
				s.append(" spawns");
				for (int[] p : d.spawns) {
					s.append(' ').append(p[0]).append(',').append(p[1]).append(',').append(p[2]);
				}
				s.append(" boss ").append(d.bossX).append(',').append(d.bossY).append(" arena ").append(d.arenaX0).append(',').append(d.arenaX1).append(',')
						.append(d.arenaY0).append(',').append(d.arenaY1);
				out.println(s);
			}
		}
		for (int id = 0; id < 256; id++) {
			if (!Items.known(id) && id != 0) {
				continue;
			}
			StringBuilder s = new StringBuilder("item " + id + " " + Items.name(id) + "|" + Items.maxStack(id) + "|" + Items.hardness(id) + "|" + Items.needsTier(id)
					+ "|" + Items.pickTier(id) + "|" + Items.damage(id) + "|" + Items.bow(id) + "|" + Items.defense(id) + "|" + Items.glow(id) + "|" + Items.solid(id)
					+ "|" + Items.clear(id) + "|" + Items.tone(id) + "|" + Items.text(id) + " icon " + Long.toHexString(image(Items.icon(id))));
			if (id < 64 && id > 0) {
				s.append(" wall ").append(Long.toHexString(image(Items.wall(id))));
				s.append(" t1 ").append(Long.toHexString(image(Items.tile(id, 1, 0))));
				s.append(" t2 ").append(Long.toHexString(image(Items.tile(id, 2, 0))));
			}
			out.println(s);
		}
		for (int k = 0; k < 14; k++) {
			out.println("decorimg " + k + " " + Long.toHexString(image(Items.decor(k))));
		}
		for (int b = 0; b < 3; b++) {
			for (int v = 0; v < 3; v++) {
				out.println("canopy " + b + " " + v + " " + Long.toHexString(image(Items.canopy(b, v))));
			}
		}
		for (int c = 0; c < 4; c++) {
			out.println("crack " + c + " " + Long.toHexString(image(Items.crack(c))));
		}
		int n = 0;
		for (Items.Recipe r : Items.RECIPES) {
			StringBuilder s = new StringBuilder("recipe " + n++ + " " + r.result().id() + "x" + r.result().count() + " " + r.station());
			for (Items.Stack st : r.needs()) {
				s.append(' ').append(st.id()).append('x').append(st.count());
			}
			out.println(s);
		}
		for (int kind = 0; kind <= 14; kind++) {
			int nf = kind == Actors.VILLAGER ? 23 : MobArt.frames(kind);
			for (int f = 0; f < nf; f++) {
				if (kind == Actors.VILLAGER && f % 10 > 2) {
					continue;
				}
				out.println("mobart " + kind + " " + f + " " + Long.toHexString(image(MobArt.frame(kind, f, false))) + " "
						+ Long.toHexString(image(MobArt.frame(kind, f, true))));
			}
		}
		String[] parts = {"warden", "golem", "herald"};
		for (String part : parts) {
			for (int f : new int[] {0, 1, 2, 3, 10, 11, 12, 13}) {
				out.println("bossart " + part + " " + f + " " + Long.toHexString(image(BossArt.get(part, f, false))) + " " + Long.toHexString(image(BossArt.get(part, f, true))));
			}
		}
		for (String part : new String[] {"warden_sword", "golem_arm", "herald_hand"}) {
			out.println("bossart " + part + " 0 " + Long.toHexString(image(BossArt.get(part, 0, false))) + " " + Long.toHexString(image(BossArt.get(part, 0, true))));
		}
		out.close();
		Platform.exit();
		System.exit(0);
	}
}
