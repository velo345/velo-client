import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.veloclient.launcher.auth.MinecraftSession;
import net.veloclient.launcher.instance.*;
import net.veloclient.launcher.launch.*;

/**
 * The Java launcher pressing Play on a test profile with a fake session: the game process is read from /proc (its
 * command line, folder and the variables the launcher sets) and killed at once. Prints the profile id and one JSON line.
 * {@code Launch <version> <profile name> [--server a] [--jvm "args"]}
 */
public class Launch {
	public static void main(String[] a) throws Exception {
		String server = null, jvm = null;
		for (int i = 2; i + 1 < a.length; i += 2) {
			if (a[i].equals("--server")) server = a[i + 1];
			if (a[i].equals("--jvm")) jvm = a[i + 1];
		}
		Instance instance = InstanceStore.loadAll().stream().filter(i -> a[1].equals(i.name())).findFirst().orElse(null);
		if (instance == null) {
			instance = InstanceStore.createNew(a[1], a[0], InstanceIcon.builtin("grass"));
		}
		if (jvm != null) {
			instance = instance.withSettings(null, null, jvm);
			InstanceStore.save(instance);
		}
		var session = new MinecraftSession("0", Long.MAX_VALUE, "", "00000000-0000-0000-0000-0000000000ab", "Bench");
		var result = GameLauncher.launch(instance, session, new LaunchProgressListener() {
			public void onPhase(String p) { System.err.println("[phase] " + p); }
			public void onProgress(double f) { }
		}, server);
		Path proc = Path.of("/proc", Long.toString(result.process().pid()));
		List<String> args = split(Files.readAllBytes(proc.resolve("cmdline")));
		var out = new com.google.gson.JsonObject();
		out.addProperty("program", args.get(0));
		var list = new com.google.gson.JsonArray();
		args.subList(1, args.size()).forEach(list::add);
		out.add("args", list);
		out.addProperty("cwd", Files.readSymbolicLink(proc.resolve("cwd")).toString());
		var env = new com.google.gson.JsonObject();
		for (String line : split(Files.readAllBytes(proc.resolve("environ")))) {
			int eq = line.indexOf('=');
			String key = eq < 0 ? line : line.substring(0, eq);
			if (key.startsWith("__GL_") || key.startsWith("MESA_") || key.equals("mesa_glthread")) {
				env.addProperty(key, line.substring(eq + 1));
			}
		}
		out.add("env", env);
		result.process().destroyForcibly();
		System.out.println("[id] " + instance.id());
		System.out.println("[command] " + out);
		System.exit(0);
	}

	private static List<String> split(byte[] zeroSeparated) {
		List<String> out = new ArrayList<>();
		int from = 0;
		for (int i = 0; i < zeroSeparated.length; i++) {
			if (zeroSeparated[i] == 0) {
				out.add(new String(zeroSeparated, from, i - from, StandardCharsets.UTF_8));
				from = i + 1;
			}
		}
		return out;
	}
}
