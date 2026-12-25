import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import javafx.application.Platform;
import javafx.scene.*;
import javafx.scene.image.*;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import net.veloclient.launcher.data.WingsCatalog;
import net.veloclient.launcher.ui.PlayerSkin3DView;

/**
 * Wings render gate, Java side: the Store's wings showcase for every pair, snapshot right after show() (no pulse, so
 * the first step with dt = 0). examples/wings3d_gate.rs renders the same.
 * usage: DumpWings3D <ids.txt> <skin.png> <out dir>
 */
public class DumpWings3D {
	public static void main(String[] args) {
		Platform.startup(() -> {
			try {
				run(args[0], args[1], args[2]);
			} catch (Throwable t) {
				t.printStackTrace();
			}
			System.out.flush();
			Runtime.getRuntime().halt(0);
		});
	}

	static void run(String ids, String skinFile, String dir) throws Exception {
		File out = new File(dir);
		out.mkdirs();
		byte[] skin = Files.readAllBytes(new File(skinFile).toPath());
		for (String line : Files.readAllLines(new File(ids).toPath())) {
			String[] parts = line.split(" ");
			String id = parts[0];
			int color = parts.length > 1 ? Integer.parseInt(parts[1]) : 0;
			Node viewer = PlayerSkin3DView.createWingsShowcase(skin, false, w -> {
				WingsCatalog.Settings s = WingsCatalog.Settings.DEFAULT;
				if (color != 0) {
					s = new WingsCatalog.Settings(1.15f, 0.05f, 0.02f, 18f, 1f, 1f, color);
				}
				w.settings(s);
				w.show(id);
			});
			int w = 360, h = 420;
			StackPane host = new StackPane(viewer);
			host.setPrefSize(w, h);
			host.setMinSize(w, h);
			host.setMaxSize(w, h);
			Scene scene = new Scene(host, w, h, Color.TRANSPARENT);
			host.applyCss();
			host.layout();
			SnapshotParameters p = new SnapshotParameters();
			p.setFill(Color.TRANSPARENT);
			WritableImage img = viewer.snapshot(p, null);
			int[] px = new int[w * h];
			img.getPixelReader().getPixels(0, 0, w, h, PixelFormat.getIntArgbPreInstance(), px, 0, w);
			String name = color != 0 ? id + "_c" + color : id;
			try (var o = new java.io.DataOutputStream(new java.io.BufferedOutputStream(new java.io.FileOutputStream(new File(out, name + ".raw"))))) {
				for (int v : px) {
					o.writeInt(v);
				}
			}
			javax.imageio.ImageIO.write(javafx.embed.swing.SwingFXUtils.fromFXImage(img, null), "png", new File(out, name + ".png"));
			host.getChildren().clear();
		}
	}
}
