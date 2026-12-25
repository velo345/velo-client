package net.veloclient.server;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Every cloak a player uploaded (the Locker's "My Uploads"), with its review state, and the Community gallery made of
 * them. The files themselves live in {@link CapeStore} (content-addressed, shared); this keeps one record per
 * (uploader, image):
 *
 * <ul>
 *   <li>{@code status}: pending (just uploaded) - approved / rejected (staff, with a reason). Rejected only keeps it out
 *       of Community: its uploader still wears it, others still see it on them (as before this existed). A takedown is
 *       {@link CapeStore#removeAndBan}-like: the image is banned and the record goes away.</li>
 *   <li>{@code shared}: the uploader lets others wear it. Community lists only approved + shared uploads.</li>
 *   <li>{@code wearers}: distinct players (not the uploader) who wore it from Community - "Popular".</li>
 * </ul>
 *
 * <p>Stored in {@code cloak-uploads.json} next to {@code capes.json} (which keeps its old format, so an older server
 * jar still reads it). Uploads from before this existed are imported once: not shared (nobody agreed to a gallery),
 * approved when staff had already marked the image reviewed.
 */
final class CloakUploads {

	static final String PENDING = "pending";
	static final String APPROVED = "approved";
	static final String REJECTED = "rejected";

	static final int MAX_PER_ACCOUNT = 30;
	static final int MAX_NAME = 32;
	private static final int THUMB_W = 100;
	private static final int THUMB_H = 160;

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	/** One upload. Mutable on purpose (Gson + in-place review); every change goes through this class under its lock. */
	static final class Upload {
		String owner;
		String hash;
		String type;
		String name;
		long at;
		String status;
		String reason;
		boolean shared;
		/** SHA-256 of the bytes the client sent (PNGs are re-encoded, so it differs from {@link #hash}) - clients match their bundle by it. */
		String source;
		String reviewedBy;
		long reviewedAt;
		List<String> wearers = new ArrayList<>();
		List<String> reporters = new ArrayList<>();
		List<String> reportReasons = new ArrayList<>();

		boolean animated() {
			return "gif".equals(type);
		}

		CapeStore.StoredCape stored() {
			return new CapeStore.StoredCape(hash, type, at);
		}

		boolean inCommunity() {
			return APPROVED.equals(status) && shared;
		}
	}

	private static final class FileData {
		int version = 1;
		boolean migrated;
		boolean reviewedImported;
		List<Upload> uploads = new ArrayList<>();
	}

	private final CapeStore capes;
	private final Path file;
	private final Path thumbs;
	private FileData data;

	CloakUploads(Path dataDirectory, CapeStore capes) throws IOException {
		this.capes = capes;
		this.file = dataDirectory.resolve("cloak-uploads.json");
		this.thumbs = dataDirectory.resolve("cape-thumbs");
		Files.createDirectories(thumbs);
		FileData loaded = Files.exists(file) ? GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), FileData.class) : null;
		data = loaded == null ? new FileData() : loaded;
		for (Upload u : data.uploads) {
			if (u.wearers == null) {
				u.wearers = new ArrayList<>();
			}
			if (u.reporters == null) {
				u.reporters = new ArrayList<>();
			}
			if (u.reportReasons == null) {
				u.reportReasons = new ArrayList<>();
			}
		}
		if (!data.migrated) {
			// the custom cloaks players already have (NPC cloaks from the Bridge panel aren't uploads)
			for (Map.Entry<String, CapeStore.StoredCape> e : capes.all().entrySet()) {
				if (e.getKey().startsWith("npc:") || find(e.getKey(), e.getValue().hash()) != null) {
					continue;
				}
				Upload u = new Upload();
				u.owner = e.getKey();
				u.hash = e.getValue().hash();
				u.type = e.getValue().type();
				u.at = e.getValue().at();
				u.name = "My cloak";
				u.status = PENDING;
				u.shared = false;
				data.uploads.add(u);
			}
			data.migrated = true;
			save();
		}
		capes.uploads(this);
	}

	/** Once: images staff had already kept in the old review list count as approved. */
	synchronized void importReviewed(Predicate<String> reviewed) throws IOException {
		if (data.reviewedImported) {
			return;
		}
		for (Upload u : data.uploads) {
			if (PENDING.equals(u.status) && reviewed.test(u.hash)) {
				u.status = APPROVED;
				u.reviewedBy = "earlier review";
			}
		}
		data.reviewedImported = true;
		save();
	}

	// ---- the uploader ----

	/** A name for display: trimmed, printable, at most {@link #MAX_NAME} characters ("My cloak" when nothing is left). */
	static String cleanName(String raw) {
		if (raw == null) {
			return "My cloak";
		}
		StringBuilder out = new StringBuilder();
		raw.codePoints().forEach(c -> {
			if (Character.isLetterOrDigit(c) || c == ' ' || c == '-' || c == '_' || c == '\'' || c == '.' || c == '!' || c == '&' || c == '+' || c == '(' || c == ')') {
				out.appendCodePoint(c);
			}
		});
		String name = out.toString().replaceAll("\\s+", " ").trim();
		if (name.codePointCount(0, name.length()) > MAX_NAME) {
			name = name.substring(0, name.offsetByCodePoints(0, MAX_NAME)).trim();
		}
		return name.isEmpty() ? "My cloak" : name;
	}

	/**
	 * Adds a written upload to {@code owner}'s library (the same image again just returns its record, renamed when a name
	 * was given). {@code source}: SHA-256 of the bytes as sent.
	 */
	synchronized Upload add(String owner, CapeStore.StoredCape cape, String name, Boolean shared, String source) throws CapeStore.RejectedUpload, IOException {
		Upload existing = find(owner, cape.hash());
		if (existing != null) {
			if (name != null && !name.isBlank()) {
				existing.name = cleanName(name);
			}
			if (source != null && existing.source == null) {
				existing.source = source;
			}
			save();
			return existing;
		}
		if (mine(owner).size() >= MAX_PER_ACCOUNT) {
			throw new CapeStore.RejectedUpload(409, "You have " + MAX_PER_ACCOUNT + " uploaded cloaks - delete one first");
		}
		Upload u = new Upload();
		u.owner = owner;
		u.hash = cape.hash();
		u.type = cape.type();
		u.at = System.currentTimeMillis();
		u.name = cleanName(name);
		u.status = PENDING;
		u.shared = shared == null || shared;
		u.source = source;
		data.uploads.add(u);
		save();
		return u;
	}

	synchronized List<Upload> mine(String owner) {
		List<Upload> out = new ArrayList<>();
		for (Upload u : data.uploads) {
			if (u.owner.equals(owner)) {
				out.add(u);
			}
		}
		out.sort(Comparator.comparingLong((Upload u) -> u.at).reversed());
		return out;
	}

	synchronized Upload find(String owner, String hash) {
		for (Upload u : data.uploads) {
			if (u.owner.equals(owner) && u.hash.equals(hash)) {
				return u;
			}
		}
		return null;
	}

	/** Renames an upload; an approved one goes back to review (the name is public in Community). */
	synchronized Upload rename(String owner, String hash, String name) throws IOException {
		Upload u = find(owner, hash);
		if (u == null) {
			return null;
		}
		String clean = cleanName(name);
		if (!clean.equals(u.name)) {
			u.name = clean;
			if (APPROVED.equals(u.status)) {
				u.status = PENDING;
				u.reason = null;
			}
			save();
		}
		return u;
	}

	synchronized Upload setShared(String owner, String hash, boolean shared) throws IOException {
		Upload u = find(owner, hash);
		if (u != null && u.shared != shared) {
			u.shared = shared;
			save();
		}
		return u;
	}

	/** The uploader deletes it: gone from their uploads and from Community (its file goes when nobody shows it). */
	boolean delete(String owner, String hash) throws IOException {
		Upload u;
		synchronized (this) {   // CapeStore calls back into this class under its own lock: never hold ours while calling it
			u = find(owner, hash);
			if (u == null) {
				return false;
			}
			data.uploads.remove(u);
			save();
		}
		CapeStore.StoredCape assigned = capes.assigned(owner);
		if (assigned != null && assigned.hash().equals(hash)) {
			capes.remove(owner);
		} else {
			capes.release(u.stored());
		}
		return true;
	}

	// ---- wearing ----

	/**
	 * Whether {@code wearer} may show {@code custom:<hash>}: their own upload (animated only while they're Velo+, like
	 * before), or an approved + shared Community cloak (animated ones need the wearer's Velo+).
	 */
	synchronized boolean mayWear(String wearer, String hash, boolean wearerPlus) {
		if (hash == null || capes.isBanned(hash)) {
			return false;
		}
		Upload community = null;
		for (Upload u : data.uploads) {
			if (!u.hash.equals(hash)) {
				continue;
			}
			if (u.owner.equals(wearer)) {
				return !u.animated() || wearerPlus;
			}
			if (u.inCommunity()) {
				community = u;
			}
		}
		return community != null && (!community.animated() || wearerPlus);
	}

	/** Counts {@code wearer} once for the Community cloak {@code hash} (not for its own uploader). */
	synchronized void noteWorn(String wearer, String hash) {
		for (Upload u : data.uploads) {
			if (u.hash.equals(hash) && u.inCommunity() && !u.owner.equals(wearer) && !u.wearers.contains(wearer) && u.wearers.size() < 100_000) {
				u.wearers.add(wearer);
				try {
					save();
				} catch (IOException ignored) {
					// counted again next time
				}
				return;
			}
		}
	}

	/** Some record keeps this file (it must not be deleted). */
	synchronized boolean references(String hash) {
		for (Upload u : data.uploads) {
			if (u.hash.equals(hash)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * The file behind a download, or null: static uploads always, animated ones while the uploader is Velo+ or while
	 * it's in Community (people wear it from there - they mustn't lose it when the uploader's Velo+ ends).
	 */
	synchronized CapeStore.StoredCape servable(String hash, Predicate<String> plusLookup) {
		for (Upload u : data.uploads) {
			if (u.hash.equals(hash) && (!u.animated() || u.inCommunity() || plusLookup.test(u.owner))) {
				return u.stored();
			}
		}
		return null;
	}

	// ---- Community ----

	record CommunityView(String hash, String capeId, String name, boolean animated, String uploader, int worn, long at) {
	}

	/**
	 * Approved + shared uploads, one per image (the first approved), newest or most worn first, filtered by name (and
	 * uploader name) when {@code query} is given. {@code usernames} turns uuids into names.
	 */
	synchronized List<CommunityView> community(String sort, String query, int offset, int limit, java.util.function.Function<String, String> usernames,
			Predicate<String> ownerBlocked) {
		Map<String, Upload> byHash = new LinkedHashMap<>();
		for (Upload u : data.uploads) {
			if (u.inCommunity() && !capes.isBanned(u.hash) && !ownerBlocked.test(u.owner)) {
				byHash.putIfAbsent(u.hash, u);   // the first one stays
			}
		}
		String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
		List<CommunityView> all = new ArrayList<>();
		for (Upload u : byHash.values()) {
			String uploader = usernames.apply(u.owner);
			if (!q.isEmpty() && !u.name.toLowerCase(Locale.ROOT).contains(q) && (uploader == null || !uploader.toLowerCase(Locale.ROOT).contains(q))) {
				continue;
			}
			all.add(new CommunityView(u.hash, CapeStore.CUSTOM_PREFIX + u.hash, u.name, u.animated(), uploader, u.wearers.size(),
					u.reviewedAt > 0 ? u.reviewedAt : u.at));
		}
		Comparator<CommunityView> newest = Comparator.comparingLong(CommunityView::at).reversed();
		all.sort("popular".equals(sort) ? Comparator.comparingInt(CommunityView::worn).reversed().thenComparing(newest) : newest);
		int from = Math.clamp(offset, 0, all.size());
		return all.subList(from, Math.min(all.size(), from + Math.clamp(limit, 1, 120)));
	}

	synchronized int communityCount() {
		Set<String> hashes = new LinkedHashSet<>();
		for (Upload u : data.uploads) {
			if (u.inCommunity() && !capes.isBanned(u.hash)) {
				hashes.add(u.hash);
			}
		}
		return hashes.size();
	}

	/** A player reports a Community cloak; true when it's new. It's back in the staff queue ("reported"). */
	synchronized boolean report(String reporter, String hash, String reason) throws IOException {
		boolean any = false;
		for (Upload u : data.uploads) {
			if (u.hash.equals(hash) && u.inCommunity() && !u.owner.equals(reporter) && !u.reporters.contains(reporter)) {
				u.reporters.add(reporter);
				String why = reason == null ? "" : reason.strip();
				u.reportReasons.add(why.length() > 200 ? why.substring(0, 200) : why);
				while (u.reportReasons.size() > 20) {
					u.reportReasons.removeFirst();
				}
				any = true;
			}
		}
		if (any) {
			save();
		}
		return any;
	}

	// ---- staff ----

	/** pending | reported | approved | rejected | animated | all - newest first, at most 300. */
	synchronized List<Upload> queue(String filter) {
		List<Upload> out = new ArrayList<>();
		for (Upload u : data.uploads) {
			boolean keep = switch (filter) {
				case "all" -> true;
				case "animated" -> u.animated();
				case "reported" -> !u.reporters.isEmpty();
				case "approved" -> APPROVED.equals(u.status);
				case "rejected" -> REJECTED.equals(u.status);
				default -> PENDING.equals(u.status);
			};
			if (keep) {
				out.add(u);
			}
		}
		out.sort(Comparator.comparingLong((Upload u) -> u.at).reversed());
		return out.size() > 300 ? out.subList(0, 300) : out;
	}

	synchronized long count(String status) {
		return data.uploads.stream().filter(u -> status.equals(u.status)).count();
	}

	synchronized long reportedCount() {
		return data.uploads.stream().filter(u -> !u.reporters.isEmpty()).count();
	}

	synchronized int size() {
		return data.uploads.size();
	}

	/** approve | reject (needs a reason) | dismiss (clears reports). Returns the record, or null if there's none. */
	synchronized Upload review(String owner, String hash, String action, String reason, String by) throws IOException {
		Upload u = find(owner, hash);
		if (u == null) {
			return null;
		}
		switch (action) {
			case "approve" -> {
				u.status = APPROVED;
				u.reason = null;
				u.reporters.clear();
				u.reportReasons.clear();
			}
			case "reject" -> {
				u.status = REJECTED;
				String why = reason == null ? "" : reason.strip();
				u.reason = why.isEmpty() ? "Not suitable for Community" : why.length() > 200 ? why.substring(0, 200) : why;
			}
			case "dismiss" -> {
				u.reporters.clear();
				u.reportReasons.clear();
			}
			default -> throw new IllegalArgumentException(action);
		}
		u.reviewedBy = by;
		u.reviewedAt = System.currentTimeMillis();
		save();
		return u;
	}

	/** Takedown: every record of that image goes (from everyone's uploads), the image is banned and its uploaders show the redacted cloak. */
	List<String> takedown(String hash) throws IOException {
		List<String> owners = new ArrayList<>();
		synchronized (this) {
			for (Iterator<Upload> it = data.uploads.iterator(); it.hasNext(); ) {
				Upload u = it.next();
				if (u.hash.equals(hash)) {
					owners.add(u.owner);
					it.remove();
				}
			}
			save();
		}
		capes.ban(hash);
		for (String owner : owners) {
			CapeStore.StoredCape assigned = capes.assigned(owner);
			if (assigned != null && assigned.hash().equals(hash)) {
				capes.removeAndBan(owner);
			} else {
				capes.setRedacted(owner, true);
			}
		}
		Files.deleteIfExists(thumbs.resolve(hash + ".png"));
		capes.release(new CapeStore.StoredCape(hash, "png", 0));
		capes.release(new CapeStore.StoredCape(hash, "gif", 0));
		return owners;
	}

	// ---- thumbnails ----

	/**
	 * A small still of the cloak's front ({@value #THUMB_W}x{@value #THUMB_H}, first frame) for grids - nobody decodes
	 * a 1024 px GIF for a tile. Made once per image, kept on disk; null when the image isn't servable.
	 */
	Path thumbnail(String hash, Predicate<String> plusLookup) throws IOException {
		if (hash == null || !hash.matches("[0-9a-f]{64}")) {
			return null;
		}
		CapeStore.FileRef ref = capes.locate(hash, plusLookup);
		if (ref == null) {
			return null;
		}
		Path out = thumbs.resolve(hash + ".png");
		if (Files.exists(out)) {
			return out;
		}
		BufferedImage first = firstFrame(ref.path());
		if (first == null) {
			return null;
		}
		byte[] png = front(first);
		Path temp = Files.createTempFile(thumbs, "thumb-", ".tmp");
		Files.write(temp, png);
		Files.move(temp, out, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		return out;
	}

	private static BufferedImage firstFrame(Path file) throws IOException {
		try (ImageInputStream in = ImageIO.createImageInputStream(file.toFile())) {
			if (in == null) {
				return null;
			}
			Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
			if (!readers.hasNext()) {
				return null;
			}
			ImageReader reader = readers.next();
			try {
				reader.setInput(in, true, true);
				return reader.read(0);
			} finally {
				reader.dispose();
			}
		}
	}

	/** The front panel of the 64x32 layout - (1,1) 10x16 - scaled to the thumbnail (pixel art stays sharp). */
	static byte[] front(BufferedImage image) throws IOException {
		double unit = image.getWidth() / 64.0;
		int x = (int) Math.round(unit);
		int y = (int) Math.round(unit);
		int w = Math.max(1, (int) Math.round(10 * unit));
		int h = Math.max(1, (int) Math.round(16 * unit));
		w = Math.min(w, image.getWidth() - x);
		h = Math.min(h, image.getHeight() - y);
		BufferedImage crop = image.getSubimage(x, y, w, h);
		BufferedImage out = new BufferedImage(THUMB_W, THUMB_H, BufferedImage.TYPE_INT_ARGB);
		java.awt.Graphics2D g = out.createGraphics();
		// low-res art (vanilla 64x32 and small HD) as crisp blocks, real HD art smoothly
		g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, w >= THUMB_W ? RenderingHints.VALUE_INTERPOLATION_BICUBIC
				: RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
		g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
		g.drawImage(crop, 0, 0, THUMB_W, THUMB_H, null);
		g.dispose();
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		ImageIO.write(out, "png", bytes);
		return bytes.toByteArray();
	}

	private void save() throws IOException {
		Path temp = Files.createTempFile(file.getParent(), "cloak-uploads-", ".json.tmp");
		Files.writeString(temp, GSON.toJson(data), StandardCharsets.UTF_8);
		Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
	}
}
