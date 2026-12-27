package net.veloclient.velo.client.lobby;

import com.google.gson.Gson;
import net.veloclient.velo.VeloClient;
import net.veloclient.velo.config.VeloPaths;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/** The captured places on disk: one file per server or world in the Velo config folder, at most {@link #MAX}. Never leaves the computer. */
final class SceneStore {

	static final int MAX = 12;
	private static final String END = ".scene";
	/** Velo's own place, inside the jar: shown until you have played somewhere. */
	static final String BUNDLED = "velo";
	private static final Info BUNDLED_INFO = new Info(BUNDLED, "", false, 1, 0);
	/** What the launcher showed when it started the game (launch/*.scene): a world picked there, or its match-the-server one. */
	private static final String FIXED = "launch-fixed";
	private static final String MATCH = "launch-match";
	private static final long STARTED = System.currentTimeMillis();
	private static final Gson GSON = new Gson();

	/** One stored place without its blocks. */
	record Info(String id, String name, boolean server, long savedAt, int score) {
	}

	private static final class Choice {
		String selected;
		/** 0 off, 1 clear, 2 dusk, 3 misty; null = never chosen. */
		Integer titlePlace;
	}

	private static List<Info> list;
	private static Choice choice;

	private SceneStore() {
	}

	private static Path dir() {
		return VeloPaths.config().resolve("lobby");
	}

	private static Path file(String id) {
		return dir().resolve(id + END);
	}

	private static Path handedOver(String id) {
		return dir().resolve("launch").resolve((FIXED.equals(id) ? "fixed" : "match") + END);
	}

	/** The file name for a server address or world: a hash, so the folder doesn't list where you play. */
	static String id(String key) {
		try {
			byte[] hash = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
			StringBuilder out = new StringBuilder();
			for (int i = 0; i < 10; i++) {
				out.append(String.format("%02x", hash[i]));
			}
			return out.toString();
		} catch (java.security.NoSuchAlgorithmException e) {
			return Integer.toHexString(key.hashCode());
		}
	}

	/** Newest first. */
	static synchronized List<Info> list() {
		if (list == null) {
			List<Info> found = new ArrayList<>();
			if (Files.isDirectory(dir())) {
				try (Stream<Path> files = Files.list(dir())) {
					for (Path p : files.filter(f -> f.getFileName().toString().endsWith(END)).toList()) {
						String file = p.getFileName().toString();
						try (InputStream in = Files.newInputStream(p)) {
							SceneData d = SceneData.readHeader(in);
							found.add(new Info(file.substring(0, file.length() - END.length()), d.name, d.server, d.savedAt, d.score));
						} catch (IOException | RuntimeException broken) {
							// an older format or a damaged file: skipped, replaced by the next capture there
						}
					}
				} catch (IOException e) {
					VeloClient.LOGGER.warn("[Velo] Lobby places unreadable", e);
				}
			}
			found.sort(Comparator.comparingLong(Info::savedAt).reversed());
			list = List.copyOf(found);
		}
		return list;
	}

	static synchronized Info info(String id) {
		if (BUNDLED.equals(id)) {
			return BUNDLED_INFO;
		}
		if (FIXED.equals(id) || MATCH.equals(id)) {
			return Files.isRegularFile(handedOver(id)) ? new Info(id, "", false, STARTED, 0) : null;
		}
		for (Info i : list()) {
			if (i.id().equals(id)) {
				return i;
			}
		}
		return null;
	}

	/** Reads a place, or null when it is missing or damaged. Any thread. */
	static SceneData load(String id) {
		try (InputStream in = BUNDLED.equals(id) ? bundled() : Files.newInputStream(FIXED.equals(id) || MATCH.equals(id) ? handedOver(id) : file(id))) {
			return SceneData.read(in);
		} catch (IOException | RuntimeException e) {
			VeloClient.LOGGER.info("[Velo] Lobby place {} can't be shown: {}", id, e.toString());
			return null;
		}
	}

	private static InputStream bundled() throws IOException {
		InputStream in = SceneStore.class.getResourceAsStream("/assets/velo-client/lobby/default" + END);
		if (in == null) {
			throw new java.io.FileNotFoundException("bundled place");
		}
		return in;
	}

	/** Writes next to the old file and swaps, so a crash never leaves half a scene. Any thread. */
	static synchronized void save(String id, SceneData data) throws IOException {
		Files.createDirectories(dir());
		Path part = dir().resolve(id + ".part");
		try (OutputStream out = Files.newOutputStream(part)) {
			data.write(out);
		}
		Files.move(part, file(id), StandardCopyOption.REPLACE_EXISTING);
		list = null;
		List<Info> all = list();
		int extra = all.size() - MAX;
		for (int i = all.size() - 1; i >= 0 && extra > 0; i--) {
			if (!all.get(i).id().equals(selected())) {
				Files.deleteIfExists(file(all.get(i).id()));
				extra--;
			}
		}
		list = null;
	}

	static synchronized void delete(String id) {
		try {
			Files.deleteIfExists(file(id));
		} catch (IOException e) {
			VeloClient.LOGGER.warn("[Velo] Lobby place not deleted", e);
		}
		list = null;
		if (id.equals(selected())) {
			select(null);
		}
	}

	private static Choice choice() {
		if (choice == null) {
			try {
				choice = GSON.fromJson(Files.readString(dir().resolve("choice.json")), Choice.class);
			} catch (IOException | RuntimeException none) {
				// never chosen
			}
			if (choice == null) {
				choice = new Choice();
			}
		}
		return choice;
	}

	/** The place picked by hand, or null for "the last one played". */
	static synchronized String selected() {
		return choice().selected;
	}

	static synchronized void select(String id) {
		choice().selected = id;
		saveChoice();
	}

	/** How the place looks: 0 off (the normal background), 1 clear, 2 dusk, 3 misty. */
	static synchronized int style() {
		Integer chosen = choice().titlePlace;
		if (chosen == null) {
			// the title stands in the launcher's 3D place, in either menu theme
			return 1;
		}
		return chosen < 0 || chosen > 3 ? 0 : chosen;
	}

	static synchronized void style(int style) {
		choice().titlePlace = style;
		saveChoice();
	}

	private static void saveChoice() {
		try {
			Files.createDirectories(dir());
			Files.writeString(dir().resolve("choice.json"), GSON.toJson(choice));
		} catch (IOException e) {
			VeloClient.LOGGER.warn("[Velo] Lobby choice not saved", e);
		}
	}

	// places that couldn't be read or built this session (id:savedAt): the next one in line is shown instead
	private static final java.util.Set<String> UNUSABLE = new java.util.HashSet<>();

	/** This place failed to load: {@link #current} passes it over until it is captured anew. Any thread. */
	static synchronized void unusable(String id) {
		Info info = info(id);
		if (info != null) {
			UNUSABLE.add(id + ":" + info.savedAt());
		}
	}

	private static boolean shows(String id) {
		Info info = id == null ? null : info(id);
		return info != null && !UNUSABLE.contains(id + ":" + info.savedAt());
	}

	/**
	 * The id to show now, the same place as the launcher's home: the one picked in game; else the launcher's fixed world if
	 * one was chosen there; else the one the launcher handed over; else the launcher's bundled grove. Never null.
	 */
	static synchronized String current() {
		String picked = selected();
		if (shows(picked)) {
			return picked;
		}
		if (shows(FIXED)) {
			return FIXED;
		}
		if (shows(MATCH)) {
			return MATCH;
		}
		return BUNDLED;
	}
}
