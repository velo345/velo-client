import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import net.veloclient.launcher.ui.glass.PixelScenes;

/** Every pixel scene's five layers (big-endian ARGB, a 0 byte for a missing layer), for velo-ui's `examples/pixels`. */
public class DumpPixels {
	public static void main(String[] args) throws Exception {
		try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(Path.of(args[0]))))) {
			for (PixelScenes.Info info : PixelScenes.ALL) {
				PixelScenes.Scene s = PixelScenes.render(info.id());
				for (int[] layer : new int[][] {s.base(), s.twinkleA(), s.twinkleB(), s.shooting(), s.drift()}) {
					out.writeByte(layer == null ? 0 : 1);
					if (layer != null) {
						for (int argb : layer) {
							out.writeInt(argb);
						}
					}
				}
			}
		}
	}
}
