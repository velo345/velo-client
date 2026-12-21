package net.veloclient.legacy.lobby;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * One remembered place on 1.8.9: the land around a good spot as a height field (top of the ground, water level and
 * the colour of the top block per column) and where to stand. Plain arrays, no game types. Holds no names or coordinates.
 */
final class LobbyScene {

	static final int MAGIC = 0x564C4731;
	static final int VERSION = 1;
	/** Columns along x and z; the spot is in the middle. */
	static final int SIZE = 160;
	static final short NO_WATER = Short.MIN_VALUE;

	final short[] top = new short[SIZE * SIZE];
	final short[] water = new short[SIZE * SIZE];
	final int[] rgb = new int[SIZE * SIZE];
	long savedAt;
	int score;
	/** Camera position inside the area and the way it looks (game yaw in degrees). */
	float x = SIZE / 2f, y = 70, z = SIZE / 2f, yaw;

	static Path file() {
		return net.veloclient.legacy.VeloPaths.root().resolve("lobby").resolve("legacy-scene.bin");
	}

	void write(Path file) throws IOException {
		Files.createDirectories(file.getParent());
		Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
		try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(Files.newOutputStream(tmp))))) {
			out.writeInt(MAGIC);
			out.writeInt(VERSION);
			out.writeLong(savedAt);
			out.writeInt(score);
			out.writeFloat(x);
			out.writeFloat(y);
			out.writeFloat(z);
			out.writeFloat(yaw);
			for (int i = 0; i < SIZE * SIZE; i++) {
				out.writeShort(top[i]);
				out.writeShort(water[i]);
				out.writeInt(rgb[i]);
			}
		}
		Files.move(tmp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
	}

	static LobbyScene read(Path file) {
		if (!Files.exists(file)) {
			return null;
		}
		try (DataInputStream in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(Files.newInputStream(file))))) {
			if (in.readInt() != MAGIC || in.readInt() != VERSION) {
				return null;
			}
			LobbyScene s = new LobbyScene();
			s.savedAt = in.readLong();
			s.score = in.readInt();
			s.x = in.readFloat();
			s.y = in.readFloat();
			s.z = in.readFloat();
			s.yaw = in.readFloat();
			for (int i = 0; i < SIZE * SIZE; i++) {
				s.top[i] = in.readShort();
				s.water[i] = in.readShort();
				s.rgb[i] = in.readInt();
			}
			return s;
		} catch (Exception e) {
			return null;
		}
	}
}
