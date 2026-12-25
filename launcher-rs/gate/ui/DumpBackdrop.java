import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import javafx.application.Platform;
import javafx.beans.property.ObjectProperty;
import javafx.scene.image.Image;
import javafx.scene.image.PixelFormat;
import javafx.scene.paint.Color;
import net.veloclient.launcher.ui.glass.Backdrop;
import net.veloclient.launcher.ui.glass.PixelScenes;

/** Runs the real Backdrop's frost code on every scene at two glass strengths and writes the pictures. */
public class DumpBackdrop {
	public static void main(String[] args) {
		Platform.startup(() -> {
			try {
				run(args[0]);
				System.out.flush();
				Runtime.getRuntime().halt(0);
			} catch (Throwable t) {
				t.printStackTrace();
				System.out.flush();
				Runtime.getRuntime().halt(1);
			}
		});
	}

	static Field field(String name) throws Exception {
		Field f = Backdrop.class.getDeclaredField(name);
		f.setAccessible(true);
		return f;
	}

	static Method method(String name, Class<?>... types) throws Exception {
		Method m = Backdrop.class.getDeclaredMethod(name, types);
		m.setAccessible(true);
		return m;
	}

	static void image(DataOutputStream out, Image image) throws Exception {
		int w = (int) image.getWidth(), h = (int) image.getHeight();
		int[] px = new int[w * h];
		image.getPixelReader().getPixels(0, 0, w, h, PixelFormat.getIntArgbInstance(), px, 0, w);
		out.writeInt(w);
		out.writeInt(h);
		for (int p : px) {
			out.writeInt(p);
		}
	}

	@SuppressWarnings("unchecked")
	static void run(String path) throws Exception {
		Backdrop backdrop = new Backdrop();
		try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(java.nio.file.Path.of(path))))) {
			for (PixelScenes.Info info : PixelScenes.ALL) {
				int[] half = (int[]) method("halve", int[].class, int.class, int.class).invoke(null, PixelScenes.render(info.id()).base(), PixelScenes.W, PixelScenes.H);
				Color tint = (Color) method("averageTint", int[].class).invoke(null, (Object) half);
				field("frostSource").set(backdrop, half);
				field("frostW").setInt(backdrop, PixelScenes.W / 2);
				field("frostH").setInt(backdrop, PixelScenes.H / 2);
				((ObjectProperty<Color>) field("tint").get(backdrop)).set(tint);
				out.writeDouble(tint.getRed());
				out.writeDouble(tint.getGreen());
				out.writeDouble(tint.getBlue());
				for (double alpha : new double[] {0.45, 0.62}) {
					field("glassAlpha").setDouble(backdrop, alpha);
					method("rebuildFrost").invoke(backdrop);
					image(out, backdrop.frostedProperty().get());
				}
			}
			for (double alpha : new double[] {0.15, 0.45, 0.85}) {
				image(out, (Image) method("plainFrostImage", double.class).invoke(null, alpha));
			}
		}
	}
}
