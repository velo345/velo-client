package net.veloclient.velo.client.lobby;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * One captured place: the blocks around a good spot with their light and biome colours, a coarse ring of the land
 * further out, the time of day and where to stand. Plain arrays, no game types, so it reads and writes on any thread.
 * Holds no player names, chat, sign text or coordinates.
 */
final class SceneData {

	static final int MAGIC = 0x56454C4F;
	static final int VERSION = 1;
	/** Blocks along x and z, and up. */
	static final int SIZE = 96;
	static final int HEIGHT = 96;
	static final int LAYER = SIZE * SIZE;
	/** Biome colours are kept every 2 blocks. */
	static final int TINTS = SIZE / 2;
	/** The far ring: FAR x FAR cells of 2x2 blocks, the detailed area in its middle. */
	static final int FAR = 208;
	static final int CELL = 2;
	/** Where the far ring starts, in blocks relative to the area's corner. */
	static final int FAR_START = (SIZE - FAR * CELL) / 2;
	static final short NO_HEIGHT = Short.MIN_VALUE;

	static final int OVERWORLD = 0, NETHER = 1, END = 2;
	static final int GRASS = 0, FOLIAGE = 1, DRY_FOLIAGE = 2, WATER = 3;

	String name = "";
	boolean server;
	long savedAt;
	int score;
	int dimension;
	/** 0-23999, 6000 = noon. */
	int time = 6000;
	int moonPhase;
	/** Feet position inside the area, and the way the camera looks (game yaw in degrees). */
	float x = SIZE / 2f, y = 40, z = SIZE / 2f, yaw;

	/** Block states as text ("minecraft:oak_log[axis=y]"); 0 is air. */
	String[] palette = {"minecraft:air"};
	/** Palette index per block: y * LAYER + z * SIZE + x. */
	final short[] blocks = new short[LAYER * HEIGHT];
	/** Block light in the high half, sky light in the low half. */
	final byte[] light = new byte[LAYER * HEIGHT];
	final int[][] tints = new int[4][TINTS * TINTS];

	/** Top block's height per far cell (area coordinates, may be negative), its state and its colour. */
	final short[] farY = new short[FAR * FAR];
	final short[] farBlock = new short[FAR * FAR];
	final int[] farTint = new int[FAR * FAR];

	/** Far cells whose chunk wasn't loaded while copying; not stored. */
	final java.util.BitSet unseen = new java.util.BitSet();

	/**
	 * Only a few chunks around you are loaded, so the far ring would end in void right behind them: the known land is
	 * carried on into the unseen cells, mirrored at its edge (continuous there, no stretched streaks). A world that is
	 * mostly void where it was loaded (skyblock, the End) stays as it is. Returns how many cells were filled.
	 */
	int continueFar() {
		int seen = FAR * FAR - unseen.cardinality(), voids = 0;
		for (int i = unseen.nextClearBit(0); i < FAR * FAR; i = unseen.nextClearBit(i + 1)) {
			voids += farY[i] == NO_HEIGHT ? 1 : 0;
		}
		if (seen == 0 || voids > seen / 4) {
			return 0;
		}
		int mx = Math.floorDiv((int) x - FAR_START, CELL), mz = Math.floorDiv((int) z - FAR_START, CELL);
		int filled = 0;
		for (int i = unseen.nextSetBit(0); i >= 0; i = unseen.nextSetBit(i + 1)) {
			double dx = i % FAR - mx, dz = i / FAR - mz, dist = Math.hypot(dx, dz);
			if (dist < 1) {
				continue;
			}
			dx /= dist;
			dz /= dist;
			// the edge of what was loaded, on the line from you to this cell
			double edge = dist;
			while (edge >= 0 && !known(mx + dx * edge, mz + dz * edge)) {
				edge--;
			}
			if (edge < 0) {
				continue;
			}
			double back = edge < 1 ? edge : Math.abs(Math.IEEEremainder(2 * edge - dist, 2 * edge));
			int from = cell(mx + dx * back, mz + dz * back);
			if (from < 0 || unseen.get(from) || farY[from] == NO_HEIGHT) {
				from = cell(mx + dx * edge, mz + dz * edge);
			}
			if (from >= 0 && farY[from] != NO_HEIGHT) {
				farY[i] = farY[from];
				farBlock[i] = farBlock[from];
				farTint[i] = farTint[from];
				filled++;
			}
		}
		return filled;
	}

	private static int cell(double cx, double cz) {
		int x = (int) Math.round(cx), z = (int) Math.round(cz);
		return x < 0 || z < 0 || x >= FAR || z >= FAR ? -1 : z * FAR + x;
	}

	private boolean known(double cx, double cz) {
		int i = cell(cx, cz);
		return i >= 0 && !unseen.get(i);
	}

	static boolean inside(int x, int y, int z) {
		return (x | y | z) >= 0 && x < SIZE && z < SIZE && y < HEIGHT;
	}

	static int index(int x, int y, int z) {
		return y * LAYER + z * SIZE + x;
	}

	int farIndex(int x, int z) {
		int cx = Math.floorDiv(x - FAR_START, CELL), cz = Math.floorDiv(z - FAR_START, CELL);
		return cx < 0 || cz < 0 || cx >= FAR || cz >= FAR ? -1 : cz * FAR + cx;
	}

	/** Biome colour at a block, blended between the stored samples. */
	int tint(int kind, int x, int z) {
		float fx = Math.max(0, Math.min(TINTS - 1.001f, x / 2f)), fz = Math.max(0, Math.min(TINTS - 1.001f, z / 2f));
		int x0 = (int) fx, z0 = (int) fz;
		float tx = fx - x0, tz = fz - z0;
		int[] t = tints[kind];
		int a = t[z0 * TINTS + x0], b = t[z0 * TINTS + x0 + 1], c = t[(z0 + 1) * TINTS + x0], d = t[(z0 + 1) * TINTS + x0 + 1];
		int out = 0xFF000000;
		for (int shift = 0; shift <= 16; shift += 8) {
			float top = (a >> shift & 255) * (1 - tx) + (b >> shift & 255) * tx;
			float low = (c >> shift & 255) * (1 - tx) + (d >> shift & 255) * tx;
			out |= Math.round(top * (1 - tz) + low * tz) << shift;
		}
		return out;
	}

	void write(OutputStream raw) throws IOException {
		try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(raw, 16384), 65536))) {
			header(out);
			out.writeInt(dimension);
			out.writeInt(time);
			out.writeInt(moonPhase);
			out.writeFloat(x);
			out.writeFloat(y);
			out.writeFloat(z);
			out.writeFloat(yaw);
			out.writeInt(palette.length);
			for (String state : palette) {
				out.writeUTF(state);
			}
			// high and low bytes apart: compresses much better
			for (short b : blocks) {
				out.writeByte(b >> 8);
			}
			for (short b : blocks) {
				out.writeByte(b);
			}
			out.write(light);
			for (int[] kind : tints) {
				for (int c : kind) {
					out.writeInt(c);
				}
			}
			for (short v : farY) {
				out.writeShort(v);
			}
			for (short v : farBlock) {
				out.writeShort(v);
			}
			for (int v : farTint) {
				out.writeInt(v);
			}
			out.writeInt(MAGIC);
		}
	}

	private void header(DataOutputStream out) throws IOException {
		out.writeInt(MAGIC);
		out.writeInt(VERSION);
		out.writeUTF(name);
		out.writeBoolean(server);
		out.writeLong(savedAt);
		out.writeInt(score);
	}

	private static SceneData header(DataInputStream in) throws IOException {
		if (in.readInt() != MAGIC || in.readInt() != VERSION) {
			throw new IOException("not a scene of this version");
		}
		SceneData d = new SceneData();
		d.name = in.readUTF();
		d.server = in.readBoolean();
		d.savedAt = in.readLong();
		d.score = in.readInt();
		return d;
	}

	/** Everything, checked: a damaged file throws instead of giving a broken scene. */
	static SceneData read(InputStream raw) throws IOException {
		try (DataInputStream in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(raw, 16384), 65536))) {
			SceneData d = header(in);
			d.dimension = in.readInt();
			d.time = Math.floorMod(in.readInt(), 24000);
			d.moonPhase = in.readInt() & 7;
			d.x = in.readFloat();
			d.y = in.readFloat();
			d.z = in.readFloat();
			d.yaw = in.readFloat();
			if (!(d.x >= 1 && d.x < SIZE - 1 && d.z >= 1 && d.z < SIZE - 1 && d.y >= 1 && d.y < HEIGHT - 3) || !Float.isFinite(d.yaw)) {
				throw new IOException("bad spot");
			}
			int states = in.readInt();
			if (states < 1 || states > 30000) {
				throw new IOException("bad palette");
			}
			d.palette = new String[states];
			for (int i = 0; i < states; i++) {
				d.palette[i] = in.readUTF();
			}
			byte[] high = in.readNBytes(d.blocks.length), low = in.readNBytes(d.blocks.length);
			if (low.length != d.blocks.length) {
				throw new IOException("cut short");
			}
			for (int i = 0; i < high.length; i++) {
				d.blocks[i] = (short) (high[i] << 8 | low[i] & 255);
				check(d.blocks[i], states);
			}
			in.readFully(d.light);
			for (int[] kind : d.tints) {
				for (int i = 0; i < kind.length; i++) {
					kind[i] = in.readInt();
				}
			}
			for (int i = 0; i < d.farY.length; i++) {
				d.farY[i] = in.readShort();
			}
			for (int i = 0; i < d.farBlock.length; i++) {
				d.farBlock[i] = in.readShort();
				check(d.farBlock[i], states);
			}
			for (int i = 0; i < d.farTint.length; i++) {
				d.farTint[i] = in.readInt();
			}
			if (in.readInt() != MAGIC) {
				throw new IOException("cut short");
			}
			return d;
		}
	}

	private static void check(int state, int states) throws IOException {
		if (state < 0 || state >= states) {
			throw new IOException("bad block");
		}
	}

	/** Only name, time and score, for the picker. */
	static SceneData readHeader(InputStream raw) throws IOException {
		try (DataInputStream in = new DataInputStream(new GZIPInputStream(raw, 512))) {
			return header(in);
		}
	}
}
