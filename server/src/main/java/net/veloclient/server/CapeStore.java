package net.veloclient.server;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Player-uploaded custom capes - the one piece of server state that IS persisted, since unlike
 * "who's online" an uploaded cape should survive a restart. Each account has at most one custom
 * cape; files are content-addressed ({@code <sha256>.png/.gif}) so clients can cache them forever
 * and verify what they downloaded, and identical uploads share one file.
 *
 * <p>Every upload is decoded with {@link ImageIO} before it's accepted - a PNG is then re-encoded
 * from the decoded pixels (so whatever else was in the original file, metadata chunks or anything
 * crafted, never reaches other players), a GIF is size/frame-count checked frame by frame. The
 * dimension limits match what the mod can render: vanilla's 64x32 cape layout scaled up to
 * 2048x1024 (2x height for the combined cape+elytra layout), and much smaller for animated capes
 * because every frame is held decoded in each viewer's memory.
 *
 * <p>Animated (GIF) custom capes are a Velo+ perk: only members can upload one, and it's only shown
 * (and served) while its owner is a member - otherwise they fall back to no custom cape.
 */
final class CapeStore {

	static final String CUSTOM_PREFIX = "custom:";
	// nginx takes 16 MB on the API; a busy 1024 px animated cloak with many frames gets close to 10 MB.
	static final int MAX_UPLOAD_BYTES = 15 * 1024 * 1024;

	private static final int MAX_STATIC_WIDTH = 2048;
	// Games show animated cloaks at up to 1024 px detail (Store ones too), so more would only cost bandwidth.
	private static final int MAX_ANIMATED_WIDTH = 1024;
	private static final int MAX_ANIMATED_FRAMES = 128;
	/**
	 * Decoded pixel budget for one animated cape, counted on the 22 x 17 corner of the 64 x 32 layout that clients keep
	 * of every frame (the rest is never drawn): 128 frames at 1024 x 512 are ~12M.
	 */
	private static final long MAX_ANIMATED_REGION_PIXELS = 24L * 1024 * 1024;
	private static final long MIN_UPLOAD_INTERVAL_MILLIS = 10_000;

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	/** {@code at}: when it was uploaded (0 for capes from before that was kept). */
	record StoredCape(String hash, String type, long at) {
		String fileName() {
			return hash + "." + type;
		}

		String contentType() {
			return "gif".equals(type) ? "image/gif" : "image/png";
		}
	}

	private final Path directory;
	private final Path indexFile;
	private final Path bannedFile;
	private final java.util.Set<String> bannedHashes = ConcurrentHashMap.newKeySet();
	/** Catalog cloak shown instead of a cloak staff removed (black, "REDACTED"), until the player picks another one. */
	static final String REDACTED_CAPE = "cape_redacted";
	private final Path redactedFile;
	/** Players whose custom cloak staff removed: they show {@link #REDACTED_CAPE} while they'd otherwise show it. */
	private final java.util.Set<String> redactedUuids = ConcurrentHashMap.newKeySet();
	private final Map<String, StoredCape> byUuid = new ConcurrentHashMap<>();
	private final Map<String, Long> lastUploadMillis = new ConcurrentHashMap<>();

	CapeStore(Path dataDirectory) throws IOException {
		this.directory = dataDirectory.resolve("capes");
		this.indexFile = dataDirectory.resolve("capes.json");
		this.bannedFile = dataDirectory.resolve("banned-capes.json");
		this.redactedFile = dataDirectory.resolve("redacted-capes.json");
		Files.createDirectories(directory);
		if (Files.exists(redactedFile)) {
			java.util.List<String> redacted = GSON.fromJson(Files.readString(redactedFile, StandardCharsets.UTF_8),
					new TypeToken<java.util.List<String>>() { }.getType());
			if (redacted != null) {
				redactedUuids.addAll(redacted);
			}
		}
		if (Files.exists(bannedFile)) {
			java.util.List<String> banned = GSON.fromJson(Files.readString(bannedFile, StandardCharsets.UTF_8),
					new TypeToken<java.util.List<String>>() { }.getType());
			if (banned != null) {
				bannedHashes.addAll(banned);
			}
		}
		if (Files.exists(indexFile)) {
			Map<String, StoredCape> loaded = GSON.fromJson(Files.readString(indexFile, StandardCharsets.UTF_8),
					new TypeToken<Map<String, StoredCape>>() { }.getType());
			if (loaded != null) {
				byUuid.putAll(loaded);
			}
		}
	}

	/** Thrown for anything the uploader got wrong (bad format, too big, too frequent) - becomes a 400/429. */
	static final class RejectedUpload extends Exception {
		final int status;

		RejectedUpload(int status, String message) {
			super(message);
			this.status = status;
		}
	}

	/** The custom cape {@code uuid} shows, or null; an animated one only while they're a Velo+ member. */
	String hashFor(String uuid, boolean plus) {
		StoredCape cape = byUuid.get(uuid);
		return cape == null || "gif".equals(cape.type()) && !plus ? null : cape.hash();
	}

	/** Validates, normalizes, stores and assigns {@code bytes} as {@code uuid}'s custom cape; returns its hash. */
	synchronized String store(String uuid, byte[] bytes, boolean plus) throws RejectedUpload, IOException {
		throttle(uuid);
		StoredCape cape = writeNormalized(bytes, plus);
		assign(uuid, cape);
		return cape.hash();
	}

	/** Once per {@link #MIN_UPLOAD_INTERVAL_MILLIS} per account (and per NPC). */
	synchronized void throttle(String uuid) throws RejectedUpload {
		long now = System.currentTimeMillis();
		Long last = lastUploadMillis.get(uuid);
		if (last != null && now - last < MIN_UPLOAD_INTERVAL_MILLIS) {
			throw new RejectedUpload(429, "Uploading too fast - wait a few seconds");
		}
		lastUploadMillis.put(uuid, now);
	}

	/** Makes {@code cape} (already on disk) what {@code uuid} shows - the one-cloak-per-account record old clients rely on. */
	synchronized void assign(String uuid, StoredCape cape) throws IOException {
		StoredCape previous = byUuid.put(uuid, cape);
		saveIndex();
		setRedacted(uuid, false);   // a new, accepted cloak replaces the redacted one
		if (previous != null && !previous.hash().equals(cape.hash())) {
			deleteIfUnreferenced(previous);
		}
	}

	/** Checks, normalizes (a PNG is re-encoded) and writes an upload to disk; nothing is assigned to anyone yet. */
	synchronized StoredCape writeNormalized(byte[] bytes, boolean plus) throws RejectedUpload, IOException {
		long now = System.currentTimeMillis();
		StoredCape cape;
		byte[] normalized;
		if (isGif(bytes)) {
			if (!plus) {
				throw new RejectedUpload(403, "Animated custom cloaks are part of Velo+");
			}
			validateGif(bytes);
			normalized = bytes;
			cape = new StoredCape(sha256(normalized), "gif", now);
		} else if (isPng(bytes)) {
			normalized = reencodePng(bytes);
			cape = new StoredCape(sha256(normalized), "png", now);
		} else {
			throw new RejectedUpload(400, "Only PNG cloaks are supported");
		}

		if (bannedHashes.contains(cape.hash())) {
			throw new RejectedUpload(403, "This cloak was removed by a server admin");
		}
		Path target = directory.resolve(cape.fileName());
		if (!Files.exists(target)) {
			Path temp = Files.createTempFile(directory, "upload-", ".tmp");
			Files.write(temp, normalized);
			Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		}
		return cape;
	}

	/** The account's legacy custom cloak record (what {@link #store} assigned), or null. */
	StoredCape assigned(String uuid) {
		return byUuid.get(uuid);
	}

	Path file(StoredCape cape) {
		return directory.resolve(cape.fileName());
	}

	/** Player uploads (see {@link CloakUploads}) that keep files alive and may be served; set once at start. */
	private volatile CloakUploads uploads;

	void uploads(CloakUploads uploads) {
		this.uploads = uploads;
	}

	/** Bans an exact image (a takedown from the upload review): it can't be uploaded or shown again. */
	synchronized void ban(String hash) throws IOException {
		if (!bannedHashes.add(hash)) {
			return;
		}
		Path temp = Files.createTempFile(bannedFile.getParent(), "banned-", ".json.tmp");
		Files.writeString(temp, GSON.toJson(bannedHashes), StandardCharsets.UTF_8);
		Files.move(temp, bannedFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
	}

	/** Deletes a file nobody uses any more (no account shows it, no upload record keeps it). */
	synchronized void release(StoredCape cape) throws IOException {
		deleteIfUnreferenced(cape);
	}

	/** Moderation removal: also bans the exact image so the same file can't simply be uploaded again. */
	synchronized boolean removeAndBan(String uuid) throws IOException {
		StoredCape cape = byUuid.get(uuid);
		if (cape == null) {
			return false;
		}
		bannedHashes.add(cape.hash());
		setRedacted(uuid, true);
		Path temp = Files.createTempFile(bannedFile.getParent(), "banned-", ".json.tmp");
		Files.writeString(temp, GSON.toJson(bannedHashes), StandardCharsets.UTF_8);
		Files.move(temp, bannedFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		return remove(uuid);
	}

	boolean isBanned(String hash) {
		return hash != null && bannedHashes.contains(hash);
	}

	boolean isRedacted(String uuid) {
		return uuid != null && redactedUuids.contains(uuid);
	}

	/** Marks (or clears) a player whose cloak staff removed; saved so it survives restarts. */
	synchronized void setRedacted(String uuid, boolean redacted) throws IOException {
		if (redacted ? !redactedUuids.add(uuid) : !redactedUuids.remove(uuid)) {
			return;
		}
		Path temp = Files.createTempFile(redactedFile.getParent(), "redacted-", ".json.tmp");
		Files.writeString(temp, GSON.toJson(redactedUuids), StandardCharsets.UTF_8);
		Files.move(temp, redactedFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
	}

	/** Every custom cape by player, for the staff review list. */
	Map<String, StoredCape> all() {
		return Map.copyOf(byUuid);
	}

	long fileSize(StoredCape cape) {
		try {
			return Files.size(directory.resolve(cape.fileName()));
		} catch (IOException e) {
			return -1;
		}
	}

	synchronized boolean remove(String uuid) throws IOException {
		StoredCape removed = byUuid.remove(uuid);
		if (removed == null) {
			return false;
		}
		saveIndex();
		deleteIfUnreferenced(removed);
		return true;
	}

	/** Raw bytes + content type for a stored hash, or null if nobody currently shows that cape. */
	StoredFile read(String hash, java.util.function.Predicate<String> plusLookup) throws IOException {
		if (hash == null || !hash.matches("[0-9a-f]{64}")) {
			return null;
		}
		for (Map.Entry<String, StoredCape> entry : byUuid.entrySet()) {
			StoredCape cape = entry.getValue();
			if (cape.hash().equals(hash) && (!"gif".equals(cape.type()) || plusLookup.test(entry.getKey()))) {
				Path file = directory.resolve(cape.fileName());
				return Files.exists(file) ? new StoredFile(Files.readAllBytes(file), cape.contentType()) : null;
			}
		}
		return null;
	}

	record StoredFile(byte[] bytes, String contentType) {
	}

	/** Where a cape's file is (streamed by the download route), with the same rules as {@link #read}. */
	record FileRef(Path path, String contentType) {
	}

	FileRef locate(String hash, java.util.function.Predicate<String> plusLookup) {
		if (hash == null || !hash.matches("[0-9a-f]{64}") || bannedHashes.contains(hash)) {
			return null;
		}
		CloakUploads library = uploads;
		if (library != null) {
			StoredCape uploaded = library.servable(hash, plusLookup);
			if (uploaded != null) {
				Path file = directory.resolve(uploaded.fileName());
				if (Files.exists(file)) {
					return new FileRef(file, uploaded.contentType());
				}
			}
		}
		for (Map.Entry<String, StoredCape> entry : byUuid.entrySet()) {
			StoredCape cape = entry.getValue();
			if (cape.hash().equals(hash) && (!"gif".equals(cape.type()) || plusLookup.test(entry.getKey()))) {
				Path file = directory.resolve(cape.fileName());
				return Files.exists(file) ? new FileRef(file, cape.contentType()) : null;
			}
		}
		return null;
	}

	private void deleteIfUnreferenced(StoredCape cape) throws IOException {
		CloakUploads library = uploads;
		boolean stillUsed = byUuid.values().stream().anyMatch(c -> c.hash().equals(cape.hash()))
				|| library != null && library.references(cape.hash());
		if (!stillUsed) {
			Files.deleteIfExists(directory.resolve(cape.fileName()));
		}
	}

	private void saveIndex() throws IOException {
		Path temp = Files.createTempFile(indexFile.getParent(), "capes-", ".json.tmp");
		Files.writeString(temp, GSON.toJson(byUuid), StandardCharsets.UTF_8);
		Files.move(temp, indexFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
	}

	/** Cape layout is 2:1 (cape only) or 1:1 (cape on top, elytra below), scaled from vanilla's 64x32. */
	private static void validateDimensions(int width, int height, int maxWidth) throws RejectedUpload {
		if (width < 64 || width > maxWidth || width % 64 != 0) {
			throw new RejectedUpload(400, "Cloak width must be a multiple of 64 between 64 and " + maxWidth + " (got " + width + ")");
		}
		if (height != width / 2 && height != width) {
			throw new RejectedUpload(400, "Cloak must be 2:1 (cloak) or 1:1 (cloak + elytra) - got " + width + "x" + height);
		}
	}

	/** Every frame decodes, same size, within the frame and pixel budget. */
	private static void validateGif(byte[] bytes) throws RejectedUpload {
		try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
			Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName("gif");
			if (!readers.hasNext() || in == null) {
				throw new RejectedUpload(400, "Not a readable GIF");
			}
			ImageReader reader = readers.next();
			try {
				reader.setInput(in, false, false);
				int frames = reader.getNumImages(true);
				if (frames < 1 || frames > MAX_ANIMATED_FRAMES) {
					throw new RejectedUpload(400, "An animated cloak can have 1 to " + MAX_ANIMATED_FRAMES + " frames (got " + frames + ")");
				}
				int width = reader.getWidth(0);
				int height = reader.getHeight(0);
				validateDimensions(width, height, MAX_ANIMATED_WIDTH);
				if ((long) width * height * frames * (22 * 17) > MAX_ANIMATED_REGION_PIXELS * (64 * 32)) {
					throw new RejectedUpload(400, "Animated cloak too big - use fewer frames or a smaller size");
				}
				for (int i = 0; i < frames; i++) {
					reader.read(i);
				}
			} finally {
				reader.dispose();
			}
		} catch (IOException | RuntimeException e) {
			throw new RejectedUpload(400, "Not a readable GIF");
		}
	}

	private static byte[] reencodePng(byte[] bytes) throws RejectedUpload, IOException {
		BufferedImage image;
		try {
			image = ImageIO.read(new ByteArrayInputStream(bytes));
		} catch (IOException | RuntimeException e) {
			throw new RejectedUpload(400, "Not a readable PNG");
		}
		if (image == null) {
			throw new RejectedUpload(400, "Not a readable PNG");
		}
		validateDimensions(image.getWidth(), image.getHeight(), MAX_STATIC_WIDTH);
		BufferedImage argb = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_ARGB);
		argb.getGraphics().drawImage(image, 0, 0, null);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		ImageIO.write(argb, "png", out);
		return out.toByteArray();
	}

	private static boolean isPng(byte[] b) {
		return b.length > 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G';
	}

	private static boolean isGif(byte[] b) {
		return b.length > 6 && b[0] == 'G' && b[1] == 'I' && b[2] == 'F';
	}

	static String sha256(byte[] bytes) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}
}
