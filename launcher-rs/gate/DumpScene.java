import java.io.DataOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import net.veloclient.launcher.ui.glass.PixelScenes;

/** Writes a pixel scene's base picture (1280x800, big-endian ARGB ints) for the Rust side. */
public class DumpScene {
	public static void main(String[] args) throws Exception {
		int[] base = PixelScenes.render(args[0]).base();
		try (DataOutputStream out = new DataOutputStream(new java.io.BufferedOutputStream(Files.newOutputStream(Path.of(args[1]))))) {
			for (int argb : base) {
				out.writeInt(argb);
			}
		}
	}
}
