import javafx.animation.*;
import javafx.application.Platform;
import javafx.util.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * How often JavaFX fires the actions of a repeating Timeline: per cycle, at the ends, with autoReverse, and when one
 * pulse jumps over several cycles (the FX thread is blocked for a while). The Rust engine's tests
 * (velo-ui/src/anim.rs) say the same. Run with gate/app/timeline-probe.sh.
 */
public class TimelineProbe {
	static int pulse;
	static final List<String> LOG = new ArrayList<>();

	static Timeline make(String name, int cycles, boolean reverse, int... at) {
		Timeline t = new Timeline();
		for (int ms : at) {
			t.getKeyFrames().add(new KeyFrame(Duration.millis(ms), e -> LOG.add(name + " " + ms + " p" + pulse)));
		}
		if (t.getKeyFrames().stream().noneMatch(k -> k.getTime().toMillis() == 1000)) {
			t.getKeyFrames().add(new KeyFrame(Duration.millis(1000)));
		}
		t.setCycleCount(cycles);
		t.setAutoReverse(reverse);
		t.setOnFinished(e -> LOG.add(name + " finished p" + pulse));
		return t;
	}

	public static void main(String[] args) {
		Platform.startup(() -> {
			new AnimationTimer() {
				@Override
				public void handle(long now) {
					pulse++;
				}
			}.start();
			List<Timeline> all = new ArrayList<>();
			all.add(make("finite3", 3, false, 0, 500, 1000));
			all.add(make("auto4", 4, true, 0, 300, 1000));
			all.add(make("loop", Animation.INDEFINITE, false, 0, 500, 1000));
			all.add(make("endonly", Animation.INDEFINITE, false, 1000));
			all.add(make("autoloop", Animation.INDEFINITE, true, 0, 300, 1000));
			all.forEach(Timeline::play);
			// block the FX thread from 1.2 s to 4.7 s: three and a half cycles go by in one pulse
			PauseTransition block = new PauseTransition(Duration.millis(1200));
			block.setOnFinished(e -> {
				LOG.add("block starts p" + pulse);
				try {
					Thread.sleep(3500);
				} catch (InterruptedException ignored) {
				}
				LOG.add("block ends p" + pulse);
			});
			block.play();
			PauseTransition stop = new PauseTransition(Duration.millis(6300));
			stop.setOnFinished(e -> {
				LOG.forEach(System.out::println);
				Platform.exit();
			});
			stop.play();
		});
	}
}
