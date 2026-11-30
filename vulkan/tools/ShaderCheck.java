import java.nio.file.*;
import java.util.*;
import java.util.regex.*;
import net.veloclient.velo.vk.core.*;
import org.lwjgl.system.MemoryUtil;

/** Translates and compiles every vanilla core/post vertex+fragment pair. args: extracted assets root */
public class ShaderCheck {
	public static void main(String[] a) throws Exception {
		Path root = Path.of(a[0], "assets/minecraft/shaders");
		Map<String, String> defines = Map.of("PORTAL_LAYERS", "15");
		int ok = 0, bad = 0;
		try (ShaderCompiler compiler = new ShaderCompiler()) {
			for (Path vsh : Files.walk(root).filter(p -> p.toString().endsWith(".vsh")).sorted().toList()) {
				Path fsh = Path.of(vsh.toString().replace(".vsh", ".fsh"));
				if (!Files.exists(fsh)) continue;
				String vs = Files.readString(vsh);
				List<String> inputs = new ArrayList<>();
				for (Matcher m = Pattern.compile("(?m)^\\s*in\\s+\\w+\\s+(\\w+)\\s*;").matcher(vs); m.find(); ) inputs.add(m.group(1));
				try {
					var program = ShaderTranslator.translate(vs, Files.readString(fsh), id -> {
						String[] p = id.split(":");
						try { return Files.readString(root.resolve("include").resolve(p[1])); } catch (Exception e) { return null; }
					}, defines, inputs);
					MemoryUtil.memFree(compiler.compile(program.vertex(), true, vsh.getFileName().toString()));
					MemoryUtil.memFree(compiler.compile(program.fragment(), false, fsh.getFileName().toString()));
					ok++;
				} catch (Exception e) {
					bad++;
					System.out.println(root.relativize(vsh) + ": " + e.getMessage().lines().limit(2).reduce("", String::concat));
				}
			}
		}
		System.out.println("shader pairs ok " + ok + ", failed " + bad);
	}
}
