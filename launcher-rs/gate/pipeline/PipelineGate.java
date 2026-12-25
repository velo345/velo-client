package net.veloclient.launcher.launch;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.stream.Stream;

/**
 * Java side of gate/pipeline: the Java launcher's native-hop bridge (launch/NativeHop.java), run for real against the zips
 * package-native.sh made. In the package of NativeHop so it reaches what is package-private.
 *   PipelineGate install <zip> <version>     unpack like the Rust updater does; prints the resulting tree
 *   PipelineGate hop [args...]               NativeHop.hop with the system properties of the run (-Djpackage.app-path, -Dvelo.engine ...)
 *   PipelineGate engine                      the engine this run resolves to
 * Output: one line "@@{json}".
 */
public final class PipelineGate {

	public static void main(String[] args) throws Exception {
		JsonObject out = new JsonObject();
		out.addProperty("root", NativeHop.root().toString());
		switch (args[0]) {
			case "install" -> {
				try {
					NativeHop.installZip(Path.of(args[1]), args[2], s -> { });
					out.addProperty("ok", true);
					out.add("tree", tree(NativeHop.root()));
				} catch (Exception e) {
					out.addProperty("ok", false);
					out.addProperty("error", e.getMessage());
				}
			}
			case "hop" -> {
				String[] rest = java.util.Arrays.copyOfRange(args, 1, args.length);
				out.addProperty("hopped", NativeHop.hop(rest));
				out.add("tree", tree(NativeHop.root()));
				out.addProperty("engineFile", Files.exists(net.veloclient.launcher.data.VeloPaths.root().resolve("launcher-engine"))
						? Files.readString(net.veloclient.launcher.data.VeloPaths.root().resolve("launcher-engine")) : "");
				Thread.sleep(700); // the child writes its arguments
			}
			case "engine" -> out.addProperty("engine", NativeHop.engine().name());
			default -> throw new IllegalArgumentException(args[0]);
		}
		System.out.println("@@" + out);
	}

	/** Every file under root: path -> size, sha256, executable. */
	private static JsonObject tree(Path root) throws Exception {
		JsonObject files = new JsonObject();
		if (!Files.exists(root)) {
			return files;
		}
		try (Stream<Path> walk = Files.walk(root)) {
			for (Path p : walk.filter(Files::isRegularFile).sorted().toList()) {
				JsonObject f = new JsonObject();
				f.addProperty("size", Files.size(p));
				f.addProperty("sha256", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(p))));
				f.addProperty("exec", Files.isExecutable(p));
				files.add(root.relativize(p).toString().replace('\\', '/'), f);
			}
		}
		return files;
	}
}
