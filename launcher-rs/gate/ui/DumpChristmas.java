import java.io.DataOutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import javafx.application.Platform;

/**
 * ChristmasScene gate, Java side: the real class (package-private, reached by reflection) at three sizes - the frame
 * after construction, after the first tick (dt = 1/30, no smoke), and at set times; every pixel of `frame`.
 * usage: DumpChristmas <out.bin>
 */
public class DumpChristmas {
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

	static void run(String file) throws Exception {
		Class<?> c = Class.forName("net.veloclient.launcher.ui.ChristmasScene");
		Constructor<?> ctor = c.getDeclaredConstructor(double.class, double.class);
		ctor.setAccessible(true);
		Field frame = c.getDeclaredField("frame");
		Field t = c.getDeclaredField("t");
		Field nextSmoke = c.getDeclaredField("nextSmoke");
		Method tick = c.getDeclaredMethod("tick");
		Method draw = c.getDeclaredMethod("draw");
		Method ground = c.getDeclaredMethod("playerGroundY");
		for (Field f : new Field[] {frame, t, nextSmoke}) {
			f.setAccessible(true);
		}
		for (Method m : new Method[] {tick, draw, ground}) {
			m.setAccessible(true);
		}
		try (DataOutputStream o = new DataOutputStream(new java.io.BufferedOutputStream(new java.io.FileOutputStream(file)))) {
			double[][] sizes = {{1100, 680}, {600, 400}, {240, 160}, {1920, 1080}};
			for (double[] size : sizes) {
				Object scene = ctor.newInstance(size[0], size[1]);
				dump(o, (int[]) frame.get(scene));
				o.writeDouble((double) ground.invoke(scene));
				nextSmoke.set(scene, 100.0);
				tick.invoke(scene);
				dump(o, (int[]) frame.get(scene));
				for (double time : new double[] {5.3, 9.7, 20.7, 31.3, 47.1, 120.4}) {
					t.set(scene, time);
					draw.invoke(scene);
					dump(o, (int[]) frame.get(scene));
				}
			}
		}
	}

	static void dump(DataOutputStream o, int[] pixels) throws Exception {
		o.writeInt(pixels.length);
		for (int p : pixels) {
			o.writeInt(p);
		}
	}
}
