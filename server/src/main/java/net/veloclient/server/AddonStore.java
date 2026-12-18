package net.veloclient.server;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Pattern;

/**
 * The Velo Client Addons jars, kept on the server for Velo+ members only (never published on GitHub):
 * one per Minecraft version in {@code data/addons/}, uploaded by the owner after a build
 * ({@code tools/release/publish_addons.py}), downloaded by the launcher for members.
 */
final class AddonStore {

	static final int MAX_JAR_BYTES = 80 * 1024 * 1024;
	private static final Pattern MC = Pattern.compile("[0-9a-z.\\-]{1,16}");
	private static final Pattern VERSION = Pattern.compile("[0-9a-zA-Z.+\\-]{1,40}");
	private static final Gson GSON = new GsonBuilder().create();

	record Entry(String mc, String version, String sha256, long size, long uploadedAt) {
	}

	private final Path dir;

	AddonStore(Path dataDir) throws IOException {
		this.dir = dataDir.resolve("addons");
		Files.createDirectories(dir);
	}

	static boolean validMc(String mc) {
		return mc != null && MC.matcher(mc).matches();
	}

	synchronized Entry put(String mc, String version, byte[] jar) throws Exception {
		if (!validMc(mc) || version == null || !VERSION.matcher(version).matches()) {
			throw new IllegalArgumentException("mc and version are required (letters, digits, . + -)");
		}
		// A jar is a zip: PK header - nothing else is stored.
		if (jar.length < 1000 || jar[0] != 'P' || jar[1] != 'K') {
			throw new IllegalArgumentException("That isn't a jar file");
		}
		Entry entry = new Entry(mc, version, HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(jar)), jar.length, System.currentTimeMillis());
		Path tmp = Files.createTempFile(dir, "upload", ".tmp");
		Files.write(tmp, jar);
		Files.move(tmp, dir.resolve(mc + ".jar"), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		Files.writeString(dir.resolve(mc + ".json"), GSON.toJson(entry), StandardCharsets.UTF_8);
		dropLicensed(mc);
		return entry;
	}

	/** Where in a stamped jar the licence sits (the game reads it from there). */
	static final String LICENSE_ENTRY = "META-INF/velo-addons-license";
	/** 1980-01-01, the earliest zip time: the licence entry's fixed timestamp, so stamping is byte-for-byte repeatable. */
	private static final long FIXED_ZIP_TIME = 315_532_800_000L;

	/** One account's stamped copy of a jar. */
	record Licensed(byte[] jar, String sha256, long size) {
	}

	/**
	 * {@code uuid}'s own copy of the jar for {@code mc}: the same classes plus {@value #LICENSE_ENTRY} (signed: uuid, mc,
	 * checksum of the plain jar) and a short licence id in the zip comment. Deterministic, cached on disk until a new jar
	 * is uploaded for that version. Null when there's no jar for {@code mc}.
	 */
	synchronized Licensed licensed(String uuid, String mc, PlusTokens tokens) throws Exception {
		Entry entry = entry(mc);
		byte[] plain = jar(mc);
		if (entry == null || plain == null || uuid == null || !uuid.matches("[0-9a-f]{32}")) {
			return null;
		}
		Path licensedDir = dir.resolve("licensed");
		Path cached = licensedDir.resolve(mc + "-" + entry.sha256().substring(0, 16) + "-" + uuid + ".jar");
		if (Files.exists(cached)) {
			byte[] bytes = Files.readAllBytes(cached);
			return new Licensed(bytes, sha256(bytes), bytes.length);
		}
		byte[] stamped = stamp(plain, tokens.license(uuid, mc, entry.sha256()), licenseId(uuid, entry.sha256()));
		Files.createDirectories(licensedDir);
		Path tmp = Files.createTempFile(licensedDir, "stamp", ".tmp");
		Files.write(tmp, stamped);
		Files.move(tmp, cached, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		return new Licensed(stamped, sha256(stamped), stamped.length);
	}

	/** The id printed in a stamped jar's zip comment: owners find the account behind a leaked jar by recomputing it. */
	static String licenseId(String uuid, String baseSha) throws Exception {
		return sha256((uuid + ":" + baseSha).getBytes(StandardCharsets.UTF_8)).substring(0, 12);
	}

	/** Copies every entry (same order, names, times) and adds the licence; any licence already inside is replaced. */
	static byte[] stamp(byte[] plain, String license, String licenseId) throws IOException {
		java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream(plain.length + 4096);
		try (java.util.zip.ZipInputStream in = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(plain));
				java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(out)) {
			java.util.zip.ZipEntry e;
			java.util.Set<String> seen = new java.util.HashSet<>();
			while ((e = in.getNextEntry()) != null) {
				if (e.getName().equals(LICENSE_ENTRY) || !seen.add(e.getName())) {
					continue;
				}
				java.util.zip.ZipEntry copy = new java.util.zip.ZipEntry(e.getName());
				copy.setTime(e.getTime());
				zip.putNextEntry(copy);
				in.transferTo(zip);
				zip.closeEntry();
			}
			java.util.zip.ZipEntry lic = new java.util.zip.ZipEntry(LICENSE_ENTRY);
			lic.setTime(FIXED_ZIP_TIME);
			zip.putNextEntry(lic);
			zip.write(license.getBytes(StandardCharsets.UTF_8));
			zip.closeEntry();
			zip.setComment("Velo Client Addons - personal copy " + licenseId + " - do not share");
		}
		return out.toByteArray();
	}

	private void dropLicensed(String mc) throws IOException {
		Path licensedDir = dir.resolve("licensed");
		if (!Files.isDirectory(licensedDir)) {
			return;
		}
		try (var files = Files.list(licensedDir)) {
			for (Path p : files.filter(f -> f.getFileName().toString().startsWith(mc + "-")).toList()) {
				Files.deleteIfExists(p);
			}
		}
	}

	private static String sha256(byte[] bytes) throws java.security.NoSuchAlgorithmException {
		return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
	}

	synchronized Entry entry(String mc) throws IOException {
		Path meta = validMc(mc) ? dir.resolve(mc + ".json") : null;
		return meta != null && Files.exists(meta) ? GSON.fromJson(Files.readString(meta, StandardCharsets.UTF_8), Entry.class) : null;
	}

	synchronized byte[] jar(String mc) throws IOException {
		Path jar = validMc(mc) ? dir.resolve(mc + ".jar") : null;
		return jar != null && Files.exists(jar) ? Files.readAllBytes(jar) : null;
	}

	synchronized List<Entry> list() throws IOException {
		List<Entry> out = new ArrayList<>();
		try (var files = Files.list(dir)) {
			for (Path p : files.filter(f -> f.getFileName().toString().endsWith(".json")).toList()) {
				out.add(GSON.fromJson(Files.readString(p, StandardCharsets.UTF_8), Entry.class));
			}
		}
		return out;
	}
}
