import java.awt.image.BufferedImage;
import java.io.File;
import java.util.List;
import javafx.application.Platform;
import javafx.scene.*;
import javafx.scene.image.*;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import net.veloclient.launcher.data.GifFrames;
import net.veloclient.launcher.ui.PlayerSkin3DView;

/**
 * The 3D player gate, Java side: the real PlayerSkin3DView on synthetic skins and cloaks, snapshot without any pulse
 * (rest pose), premultiplied pixels raw plus PNG. examples/skin3d_gate.rs reads the same inputs.
 * usage: DumpSkin3D <out dir>
 */
public class DumpSkin3D {
	public static void main(String[] args) {
		Platform.startup(() -> {
			try {
				run(args[0]);
			} catch (Throwable t) {
				t.printStackTrace();
			}
			System.out.flush();
			Runtime.getRuntime().halt(0);
		});
	}

	/** Deterministic noise. */
	static int mix(int x, int y, int salt) {
		int h = x * 73856093 ^ y * 19349663 ^ salt * 83492791;
		h ^= h >>> 13;
		return h * 0x5bd1e995;
	}

	static BufferedImage skin(int scale, boolean legacy) {
		int w = 64 * scale, h = (legacy ? 32 : 64) * scale;
		BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				int tx = x / scale, ty = y / scale;
				int block = mix(tx / 4, ty / 4, 7);
				int r = (block >>> 8) & 0xFF, g = (block >>> 16) & 0xFF, b = (block >>> 24) & 0xFF;
				if (((tx + ty) & 1) == 0) {
					r = r * 3 / 4;
					g = g * 3 / 4;
					b = b * 3 / 4;
				}
				// overlay areas (hat, jacket, sleeves, pants): scattered pixels
				boolean overlay = (tx >= 32 && ty < 16) || (ty >= 32 && ty < 48) || (ty >= 48 && (tx < 16 || tx >= 48));
				int a = 255;
				if (overlay && !legacy) {
					a = (mix(tx, ty, 3) >>> 5 & 7) < 2 ? 255 : 0;
				}
				if (legacy && tx >= 32 && ty < 16) {
					a = (mix(tx, ty, 3) >>> 5 & 7) < 2 ? 255 : 0;
				}
				img.setRGB(x, y, a << 24 | r << 16 | g << 8 | b);
			}
		}
		return img;
	}

	static BufferedImage cape(int w, int h) {
		BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				int v = mix(x / Math.max(1, w / 32), y / Math.max(1, w / 32), 11);
				img.setRGB(x, y, 0xFF000000 | (v >>> 8 & 0xFFFFFF));
			}
		}
		return img;
	}

	static byte[] png(BufferedImage img, File f) throws Exception {
		javax.imageio.ImageIO.write(img, "png", f);
		return java.nio.file.Files.readAllBytes(f.toPath());
	}

	static File out;

	static void save(WritableImage img, String name) throws Exception {
		int w = (int) img.getWidth(), h = (int) img.getHeight();
		int[] px = new int[w * h];
		img.getPixelReader().getPixels(0, 0, w, h, PixelFormat.getIntArgbPreInstance(), px, 0, w);
		try (var o = new java.io.DataOutputStream(new java.io.BufferedOutputStream(new java.io.FileOutputStream(new File(out, name + ".raw"))))) {
			for (int p : px) {
				o.writeInt(p);
			}
		}
		javax.imageio.ImageIO.write(javafx.embed.swing.SwingFXUtils.fromFXImage(img, null), "png", new File(out, name + ".png"));
	}

	static void shot(Node viewer, int w, int h, String name) throws Exception {
		StackPane host = new StackPane(viewer);
		host.setPrefSize(w, h);
		host.setMinSize(w, h);
		host.setMaxSize(w, h);
		Scene scene = new Scene(host, w, h, Color.TRANSPARENT);
		host.applyCss();
		host.layout();
		SnapshotParameters p = new SnapshotParameters();
		p.setFill(Color.TRANSPARENT);
		save(viewer.snapshot(p, null), name);
		host.getChildren().clear();
	}

	static void run(String dir) throws Exception {
		out = new File(dir);
		out.mkdirs();
		new File(out, "in").mkdirs();
		byte[] classic = png(skin(1, false), new File(out, "in/skin.png"));
		byte[] hd = png(skin(2, false), new File(out, "in/hd.png"));
		byte[] legacy = png(skin(1, true), new File(out, "in/legacy.png"));
		BufferedImage layout = cape(64, 32);
		BufferedImage region = cape(88, 68);
		png(layout, new File(out, "in/cape.png"));
		png(region, new File(out, "in/region.png"));
		List<GifFrames.Frame> frames = List.of(new GifFrames.Frame(layout, 100));

		shot(PlayerSkin3DView.createViewer(classic, false, null, true, 20, false), 300, 420, "front");
		shot(PlayerSkin3DView.createViewer(classic, true, null, true, 25, false), 300, 420, "slim");
		shot(PlayerSkin3DView.createViewer(hd, false, null, true, 130, false), 300, 420, "hd_side");
		shot(PlayerSkin3DView.createViewer(legacy, false, null, true, 20, false), 220, 300, "legacy");
		shot(PlayerSkin3DView.createViewer(classic, false, frames, true, 150, false), 360, 480, "cape_back");
		shot(PlayerSkin3DView.createViewer(classic, false, List.of(new GifFrames.Frame(region, 100)), true, 180, false), 200, 260, "cape_region");
		shot(PlayerSkin3DView.createViewer(classic, false, null, true, 20, false), 640, 900, "front_large");
		shot(PlayerSkin3DView.createEmoteViewer(classic, false, () -> null), 300, 420, "emote_rest");
		shot(PlayerSkin3DView.createIdleViewer(classic, false, frames, null), 420, 640, "idle");
		PlayerSkin3DView.partyHat = true;
		shot(PlayerSkin3DView.createIdleViewer(classic, true, null, null), 420, 640, "idle_hat");
		PlayerSkin3DView.partyHat = false;
		save((WritableImage) toWritable(PlayerSkin3DView.capeThumbnail(layout, 120, 160)), "thumb");
		save((WritableImage) toWritable(PlayerSkin3DView.capeThumbnail(region, 300, 380)), "thumb_region");
	}

	static Image toWritable(Image image) {
		return image;
	}
}
