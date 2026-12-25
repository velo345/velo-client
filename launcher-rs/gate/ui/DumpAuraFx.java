import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Random;
import javafx.application.Platform;
import javafx.scene.SnapshotParameters;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.image.*;
import javafx.scene.paint.Color;
import net.veloclient.launcher.ui.AuraFx;
import net.veloclient.velo.client.cosmetics.aura.AuraEffects;
import net.veloclient.velo.client.cosmetics.killfx.KillFxEffects;

/**
 * AuraFx pixel gate, Java side: AuraFx's own project / draw / silhouette on a seeded emitter (a still as `snapshot`
 * frames it, additive, and the live card's normal blending), and `killFxSnapshot`. usage: DumpAuraFx <out dir>
 */
public class DumpAuraFx {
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

	static File out;

	static void save(WritableImage img, String name) throws Exception {
		int w = (int) img.getWidth(), h = (int) img.getHeight();
		int[] px = new int[w * h];
		img.getPixelReader().getPixels(0, 0, w, h, PixelFormat.getIntArgbPreInstance(), px, 0, w);
		try (var o = new java.io.DataOutputStream(new java.io.BufferedOutputStream(new java.io.FileOutputStream(new File(out, name + ".raw"))))) {
			for (int v : px) {
				o.writeInt(v);
			}
		}
		javax.imageio.ImageIO.write(javafx.embed.swing.SwingFXUtils.fromFXImage(img, null), "png", new File(out, name + ".png"));
	}

	static void run(String dir) throws Exception {
		out = new File(dir);
		out.mkdirs();
		Field random = AuraEffects.Emitter.class.getDeclaredField("random");
		random.setAccessible(true);
		Method project = AuraFx.class.getDeclaredMethod("project", AuraEffects.Emitter.class, AuraEffects.Settings.class, double.class, double.class,
				double.class, double.class, double.class);
		Method draw = AuraFx.class.getDeclaredMethod("draw", GraphicsContext.class, List.class, double.class, boolean.class, boolean.class);
		Method silhouette = AuraFx.class.getDeclaredMethod("silhouette", GraphicsContext.class, double.class, double.class, double.class);
		Method drop = AuraFx.class.getDeclaredMethod("drop", AuraEffects.Kind.class, double.class);
		for (Method m : new Method[] {project, draw, silhouette, drop}) {
			m.setAccessible(true);
		}
		for (AuraEffects.Kind kind : AuraEffects.Kind.values()) {
			for (boolean additive : new boolean[] {true, false}) {
				double width = 220, height = 180;
				AuraEffects.Settings settings = AuraEffects.Settings.DEFAULT;
				AuraEffects.Emitter emitter = new AuraEffects.Emitter(kind);
				((Random) random.get(emitter)).setSeed(99 + kind.ordinal());
				for (int i = 0; i < 90; i++) {
					emitter.update(1 / 30f, settings, 0, 0, 0);
				}
				double focal = (height / 2) / Math.tan(Math.toRadians(15));
				double distance = 95;
				double cy = height / 2 - 6 + (double) drop.invoke(null, kind, height);
				Canvas canvas = new Canvas(width, height);
				Object sprites = project.invoke(null, emitter, settings, width / 2, cy, focal, distance, 0.5);
				GraphicsContext g = canvas.getGraphicsContext2D();
				draw.invoke(null, g, sprites, distance, false, additive);
				silhouette.invoke(null, g, width / 2, cy, focal / distance);
				draw.invoke(null, g, sprites, distance, true, additive);
				SnapshotParameters params = new SnapshotParameters();
				params.setFill(Color.TRANSPARENT);
				save(canvas.snapshot(params, null), "aura_" + kind.name() + (additive ? "" : "_live"));
			}
		}
		for (KillFxEffects.Kind kind : KillFxEffects.Kind.values()) {
			Image image = AuraFx.killFxSnapshot(kind, AuraEffects.Settings.DEFAULT, 200, 160);
			WritableImage copy = new WritableImage(image.getPixelReader(), 200, 160);
			save(copy, "kill_" + kind.name());
		}
	}
}
