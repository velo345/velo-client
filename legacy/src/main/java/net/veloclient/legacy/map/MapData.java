package net.veloclient.legacy.map;

import net.veloclient.legacy.VeloLegacy;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * The explored map of one world and dimension, in the modern client's files
 * ({@code worldmap/<world>/<dimension>/<layer>/r.x.z.bin}). Used by the map thread only.
 */
final class MapData {

	static final int SIZE = 256;
	private static final int AREA = SIZE * SIZE;
	private static final int MAGIC = 0x56454C4F;
	private static final int MAX_LOADED = 64;

	static final class Region {
		final int[] rgb = new int[AREA];
		final short[] height = new short[AREA];
		final short[] biome = new short[AREA];
		Path file;
		boolean dirty;
		int version = 1;
	}

	private final Path dir;
	private final LinkedHashMap<String, Region> regions = new LinkedHashMap<>(16, 0.75f, true);
	/** Keys with no file on disk, so drawing an unexplored area doesn't keep asking the disk. */
	private final Map<String, Boolean> missing = new HashMap<>();
	final List<String> biomes = new ArrayList<>();
	private boolean biomesLoaded;
	private boolean biomesDirty;

	MapData(Path root, String world, String dimension) {
		dir = root.resolve(safe(world)).resolve(safe(dimension));
	}

	static String safe(String name) {
		return name.replaceAll("[^A-Za-z0-9._-]+", "_");
	}

	private void loadBiomes() {
		if (biomesLoaded) {
			return;
		}
		biomesLoaded = true;
		try {
			Path f = dir.resolve("biomes.txt");
			if (Files.exists(f)) {
				biomes.addAll(Files.readAllLines(f, StandardCharsets.UTF_8));
			}
		} catch (IOException e) {
			VeloLegacy.LOGGER.warn("Velo: map biome list couldn't be read", e);
		}
	}

	short biomeIndex(String id) {
		loadBiomes();
		int i = biomes.indexOf(id);
		if (i < 0) {
			i = biomes.size();
			biomes.add(id);
			biomesDirty = true;
		}
		return (short) i;
	}

	String biome(int index) {
		loadBiomes();
		return index >= 0 && index < biomes.size() ? biomes.get(index) : "minecraft:plains";
	}

	/** The region of 256x256 blocks; null when it was never explored and {@code create} is off. */
	Region region(String layer, int rx, int rz, boolean create) {
		String key = layer + "/r." + rx + "." + rz + ".bin";
		Region r = regions.get(key);
		if (r != null) {
			return r;
		}
		if (!create && missing.containsKey(key)) {
			return null;
		}
		Path file = dir.resolve(layer).resolve("r." + rx + "." + rz + ".bin");
		r = Files.exists(file) ? read(file) : null;
		if (r == null) {
			if (!create) {
				missing.put(key, true);
				return null;
			}
			r = new Region();
		}
		r.file = file;
		missing.remove(key);
		regions.put(key, r);
		Iterator<Region> oldest = regions.values().iterator();
		while (regions.size() > MAX_LOADED && oldest.hasNext()) {
			Region old = oldest.next();
			if (old.dirty) {
				write(old);
			}
			oldest.remove();
		}
		return r;
	}

	private static Region read(Path file) {
		try (DataInputStream in = new DataInputStream(new GZIPInputStream(new BufferedInputStream(Files.newInputStream(file))))) {
			if (in.readInt() != MAGIC || in.readInt() != 1) {
				throw new IOException("unknown format");
			}
			Region r = new Region();
			byte[] bytes = new byte[AREA * 4];
			in.readFully(bytes);
			ByteBuffer.wrap(bytes).asIntBuffer().get(r.rgb);
			in.readFully(bytes, 0, AREA * 2);
			ByteBuffer.wrap(bytes).asShortBuffer().get(r.height);
			in.readFully(bytes, 0, AREA * 2);
			ByteBuffer.wrap(bytes).asShortBuffer().get(r.biome);
			return r;
		} catch (IOException e) {
			VeloLegacy.LOGGER.warn("Velo: map region {} is unreadable - kept aside", file.getFileName(), e);
			try {
				Files.move(file, file.resolveSibling(file.getFileName() + ".broken"), StandardCopyOption.REPLACE_EXISTING);
			} catch (IOException ignored) {
				// read-only folder
			}
			return null;
		}
	}

	private static void write(Region r) {
		try {
			Files.createDirectories(r.file.getParent());
			Path tmp = r.file.resolveSibling(r.file.getFileName() + ".tmp");
			byte[] bytes = new byte[AREA * 8];
			ByteBuffer b = ByteBuffer.wrap(bytes);
			b.asIntBuffer().put(r.rgb);
			b.position(AREA * 4);
			b.slice().asShortBuffer().put(r.height);
			b.position(AREA * 6);
			b.slice().asShortBuffer().put(r.biome);
			try (DataOutputStream out = new DataOutputStream(new GZIPOutputStream(new BufferedOutputStream(Files.newOutputStream(tmp))))) {
				out.writeInt(MAGIC);
				out.writeInt(1);
				out.write(bytes);
			}
			Files.move(tmp, r.file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			r.dirty = false;
		} catch (IOException e) {
			VeloLegacy.LOGGER.warn("Velo: map region couldn't be saved", e);
		}
	}

	void save() {
		for (Region r : regions.values()) {
			if (r.dirty) {
				write(r);
			}
		}
		if (biomesDirty) {
			try {
				Files.createDirectories(dir);
				Files.write(dir.resolve("biomes.txt"), biomes, StandardCharsets.UTF_8);
				biomesDirty = false;
			} catch (IOException e) {
				VeloLegacy.LOGGER.warn("Velo: map biome list couldn't be saved", e);
			}
		}
	}

	/** The cave layers explored so far (their band numbers). */
	List<Integer> caveBands() {
		List<Integer> out = new ArrayList<>();
		java.io.File[] files = dir.toFile().listFiles();
		if (files != null) {
			for (java.io.File f : files) {
				if (f.getName().startsWith("cave")) {
					try {
						out.add(Integer.parseInt(f.getName().substring(4)));
					} catch (NumberFormatException ignored) {
						// not ours
					}
				}
			}
		}
		return out;
	}
}
