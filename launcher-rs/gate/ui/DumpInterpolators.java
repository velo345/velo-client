import javafx.animation.Interpolator;
import net.veloclient.launcher.ui.UiMotion;

/** Samples every interpolator the launcher uses (pure math, no toolkit). */
public class DumpInterpolators {
	public static void main(String[] args) {
		Interpolator[] all = {Interpolator.LINEAR, Interpolator.DISCRETE, Interpolator.EASE_IN, Interpolator.EASE_OUT, Interpolator.EASE_BOTH,
				UiMotion.EASE_OUT, UiMotion.BACK_OUT, UiMotion.BACK_OUT_SOFT, Interpolator.SPLINE(0.4, 0.0, 0.2, 1.0)};
		for (int k = 0; k < all.length; k++) {
			StringBuilder line = new StringBuilder();
			for (int i = 0; i <= 200; i++) {
				line.append(all[k].interpolate(0.0, 1.0, i / 200.0)).append(i < 200 ? " " : "");
			}
			System.out.println(line);
		}
	}
}
