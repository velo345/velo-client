package net.veloclient.velo.shaderpack;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * Read-only view of a shader pack: a folder or a zip whose {@code shaders/} directory holds the programs.
 * All paths handed to {@link #read(String)} are absolute pack paths ("/program/final.glsl") relative to that
 * {@code shaders/} root, the same convention the pack format uses for {@code #include}.
 */
public final class PackSource implements AutoCloseable {
	private final String name;
	private final Path root;
	private final FileSystem zipFs;

	private PackSource(String name, Path root, FileSystem zipFs) {
		this.name = name;
		this.root = root;
		this.zipFs = zipFs;
	}

	/** Opens a pack folder or zip. Finds {@code shaders/} at the top or one level down (zips often nest a folder). */
	public static PackSource open(Path folderOrZip) {
		String fileName = folderOrZip.getFileName() == null ? folderOrZip.toString() : folderOrZip.getFileName().toString();
		String name = fileName.toLowerCase().endsWith(".zip") ? fileName.substring(0, fileName.length() - 4) : fileName;
		try {
			if (Files.isDirectory(folderOrZip)) {
				return new PackSource(name, findShadersRoot(folderOrZip), null);
			}
			FileSystem fs = FileSystems.newFileSystem(URI.create("jar:" + folderOrZip.toUri()), Map.of());
			Path shaders;
			try {
				shaders = findShadersRoot(fs.getPath("/"));
			} catch (IOException | RuntimeException e) {
				fs.close();
				throw e;
			}
			return new PackSource(name, shaders, fs);
		} catch (IOException e) {
			throw new UncheckedIOException("Cannot open shader pack " + folderOrZip, e);
		}
	}

	private static Path findShadersRoot(Path top) throws IOException {
		if (top.getFileName() != null && top.getFileName().toString().equals("shaders")) return top;
		Path direct = top.resolve("shaders");
		if (Files.isDirectory(direct)) return direct;
		try (Stream<Path> children = Files.list(top)) {
			for (Path child : children.sorted().toList()) {
				Path nested = child.resolve("shaders");
				if (Files.isDirectory(child) && Files.isDirectory(nested)) return nested;
			}
		}
		throw new IOException("No shaders/ folder in " + top);
	}

	/** Display name: the folder or zip name without the extension. */
	public String name() {
		return name;
	}

	/** Reads a pack file by its absolute pack path ("/lib/x.glsl"); null if it does not exist. */
	public String read(String absPath) {
		Path p = resolve(absPath);
		if (p == null || !Files.isRegularFile(p)) return null;
		try {
			byte[] bytes = Files.readAllBytes(p);
			try {
				// Strict UTF-8 first; some packs are saved as Latin-1 (accents in comments), which must not fail the load.
				return StandardCharsets.UTF_8.newDecoder()
						.onMalformedInput(CodingErrorAction.REPORT)
						.onUnmappableCharacter(CodingErrorAction.REPORT)
						.decode(java.nio.ByteBuffer.wrap(bytes)).toString();
			} catch (CharacterCodingException e) {
				return new String(bytes, StandardCharsets.ISO_8859_1);
			}
		} catch (IOException e) {
			return null;
		}
	}

	/** Reads a pack file's bytes by its absolute pack path; null if it does not exist. */
	public byte[] readBytes(String absPath) {
		Path p = resolve(absPath);
		if (p == null || !Files.isRegularFile(p)) return null;
		try {
			return Files.readAllBytes(p);
		} catch (IOException e) {
			return null;
		}
	}

	/** True when the absolute pack path names an existing file. */
	public boolean exists(String absPath) {
		Path p = resolve(absPath);
		return p != null && Files.isRegularFile(p);
	}

	/**
	 * Program base names ("composite1", "gbuffers_terrain") that have a {@code .vsh}, {@code .fsh}, {@code .gsh} or
	 * {@code .csh} file in {@code worldFolder} (e.g. "world0") or at the root. Programs in the world folder override the
	 * root ones (see {@link #programPath}); pass null or "" for the root only.
	 */
	public List<String> programNames(String worldFolder) {
		TreeSet<String> names = new TreeSet<>();
		collectPrograms(root, names);
		if (worldFolder != null && !worldFolder.isEmpty()) collectPrograms(root.resolve(worldFolder), names);
		return new ArrayList<>(names);
	}

	private static void collectPrograms(Path dir, TreeSet<String> out) {
		if (!Files.isDirectory(dir)) return;
		try (Stream<Path> files = Files.list(dir)) {
			files.forEach(f -> {
				String n = f.getFileName().toString();
				int dot = n.lastIndexOf('.');
				if (dot <= 0) return;
				String ext = n.substring(dot + 1);
				if ((ext.equals("vsh") || ext.equals("fsh") || ext.equals("gsh") || ext.equals("csh")) && Files.isRegularFile(f)) {
					out.add(n.substring(0, dot));
				}
			});
		} catch (IOException ignored) {
			// unreadable folder = no programs from it
		}
	}

	/**
	 * Absolute pack path of a program stage ("vsh", "fsh", "gsh", "csh"), looking in {@code worldFolder} first and then
	 * at the root; null when neither exists.
	 */
	public String programPath(String name, String stageExt, String worldFolder) {
		String file = name + "." + stageExt;
		if (worldFolder != null && !worldFolder.isEmpty()) {
			String p = "/" + worldFolder + "/" + file;
			if (exists(p)) return p;
		}
		String p = "/" + file;
		return exists(p) ? p : null;
	}

	/** True when the world folder (e.g. "world0") exists in this pack. */
	public boolean hasFolder(String folder) {
		Path p = resolve("/" + folder);
		return p != null && Files.isDirectory(p);
	}

	/** Every file below {@code shaders/} as absolute pack paths, sorted (used to collect options). */
	public List<String> allFiles() {
		List<String> out = new ArrayList<>();
		try (Stream<Path> walk = Files.walk(root)) {
			walk.filter(Files::isRegularFile).forEach(f -> out.add("/" + root.relativize(f).toString().replace('\\', '/')));
		} catch (IOException ignored) {
			// partial listing is fine for option collection
		}
		out.sort(null);
		return out;
	}

	private Path resolve(String absPath) {
		if (absPath == null) return null;
		String rel = absPath.replace('\\', '/');
		while (rel.startsWith("/")) rel = rel.substring(1);
		Path p = root.resolve(rel).normalize();
		// never leave the shaders/ root (".." in an include)
		return p.startsWith(root) ? p : null;
	}

	@Override
	public void close() {
		if (zipFs != null) {
			try {
				zipFs.close();
			} catch (IOException ignored) {
				// nothing to recover
			}
		}
	}
}
