import javafx.application.Platform;
import javafx.scene.SnapshotParameters;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.effect.BlendMode;
import javafx.scene.image.*;
import javafx.scene.paint.Color;

/** What BlendMode.ADD does on a Canvas: prints premultiplied results of layered translucent fills and images. */
public class ProbeBlend {
	public static void main(String[] args) {
		Platform.startup(() -> {
			Canvas c = new Canvas(60, 10);
			GraphicsContext g = c.getGraphicsContext2D();
			g.setGlobalBlendMode(BlendMode.ADD);
			// one fill, two fills, three
			g.setFill(Color.rgb(200, 100, 0, 0.4));
			g.fillRect(0, 0, 10, 10);
			g.fillRect(10, 0, 10, 10);
			g.fillRect(10, 0, 10, 10);
			g.fillRect(20, 0, 10, 10);
			g.fillRect(20, 0, 10, 10);
			g.fillRect(20, 0, 10, 10);
			WritableImage dot = new WritableImage(1, 1);
			dot.getPixelWriter().setArgb(0, 0, 0x66C86400);
			g.drawImage(dot, 30, 0, 10, 10);
			g.drawImage(dot, 40, 0, 10, 10);
			g.drawImage(dot, 40, 0, 10, 10);
			g.setGlobalAlpha(0.5);
			g.drawImage(dot, 50, 0, 10, 10);
			g.drawImage(dot, 50, 0, 10, 10);
			SnapshotParameters p = new SnapshotParameters();
			p.setFill(Color.TRANSPARENT);
			WritableImage img = c.snapshot(p, null);
			for (int x = 5; x < 60; x += 10) {
				int[] px = new int[1];
				img.getPixelReader().getPixels(x, 5, 1, 1, PixelFormat.getIntArgbPreInstance(), px, 0, 1);
				System.out.println("x" + x + " " + Integer.toHexString(px[0]));
			}
			System.out.flush();
			Runtime.getRuntime().halt(0);
		});
	}
}
