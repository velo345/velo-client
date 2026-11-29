package net.veloclient.launcher.ui;

import javafx.animation.AnimationTimer;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import net.veloclient.launcher.data.LauncherSettings;
import net.veloclient.launcher.data.VeloPaths;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Random;

/**
 * Small surprises in the launcher (owner 2026-11-28):
 * <ul>
 * <li>The Konami code (up up down down left right left right B A) anywhere: the player on Home does a backflip and confetti falls.</li>
 * <li>Between 3 and 4 in the morning a sleepy moon on Home: "Go to bed... one more game?".</li>
 * <li>The player's Velo birthday (a year, or years, after their first start): a party hat on Home for the day.</li>
 * </ul>
 */
public final class EasterEggs {

	private static final KeyCode[] KONAMI = {KeyCode.UP, KeyCode.UP, KeyCode.DOWN, KeyCode.DOWN, KeyCode.LEFT, KeyCode.RIGHT, KeyCode.LEFT,
			KeyCode.RIGHT, KeyCode.B, KeyCode.A};
	private static int progress;

	private EasterEggs() {
	}

	/** Listens for the Konami code on {@code scene} (never consumes a key); {@code onCode} runs when it's typed. */
	public static void watchKonami(Scene scene, Runnable onCode) {
		scene.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
			KeyCode code = e.getCode();
			if (code == KONAMI[progress]) {
				progress++;
				if (progress == KONAMI.length) {
					progress = 0;
					onCode.run();
				}
			} else {
				progress = code == KONAMI[0] ? 1 : 0;
			}
		});
	}

	/** Confetti falling over {@code layer} for a few seconds (a canvas on top, removed when done, never takes clicks). */
	public static void confetti(Pane layer) {
		double w = Math.max(1, layer.getWidth());
		double h = Math.max(1, layer.getHeight());
		Canvas canvas = new Canvas(w, h);
		canvas.setMouseTransparent(true);
		canvas.setManaged(false);
		layer.getChildren().add(canvas);
		Random random = new Random();
		int n = 160;
		double[] x = new double[n], y = new double[n], vx = new double[n], vy = new double[n], spin = new double[n], angle = new double[n];
		Color[] color = new Color[n];
		Color[] palette = {Color.web("#ff4d5e"), Color.web("#ffd34d"), Color.web("#4dd2ff"), Color.web("#7dff8f"), Color.web("#c47dff"), Color.WHITE};
		for (int i = 0; i < n; i++) {
			x[i] = random.nextDouble() * w;
			y[i] = -random.nextDouble() * h * 0.6;
			vx[i] = (random.nextDouble() - 0.5) * 120;
			vy[i] = 140 + random.nextDouble() * 160;
			spin[i] = (random.nextDouble() - 0.5) * 12;
			angle[i] = random.nextDouble() * Math.PI;
			color[i] = palette[random.nextInt(palette.length)];
		}
		long[] start = {0};
		long[] last = {0};
		new AnimationTimer() {
			@Override
			public void handle(long now) {
				if (start[0] == 0) {
					start[0] = now;
					last[0] = now;
				}
				double dt = Math.min(0.05, (now - last[0]) / 1e9);
				last[0] = now;
				double t = (now - start[0]) / 1e9;
				GraphicsContext g = canvas.getGraphicsContext2D();
				g.clearRect(0, 0, w, h);
				double fade = t < 3.2 ? 1 : Math.max(0, 1 - (t - 3.2) / 0.8);
				for (int i = 0; i < n; i++) {
					vx[i] += Math.sin(t * 3 + i) * 20 * dt;
					x[i] += vx[i] * dt;
					y[i] += vy[i] * dt;
					angle[i] += spin[i] * dt;
					g.save();
					g.translate(x[i], y[i]);
					g.rotate(Math.toDegrees(angle[i]));
					g.setGlobalAlpha(fade);
					g.setFill(color[i]);
					// a flat paper strip turning in the air: its width follows the flip
					g.fillRect(-4, -2.5 * Math.abs(Math.cos(angle[i] * 1.7)), 8, 5 * Math.abs(Math.cos(angle[i] * 1.7)) + 0.6);
					g.restore();
				}
				if (t > 4) {
					stop();
					layer.getChildren().remove(canvas);
				}
			}
		}.start();
	}

	/** Between 3:00 and 3:59 at night (local time). */
	public static boolean lateNight() {
		return LocalTime.now().getHour() == 3;
	}

	/** Today is this player's Velo birthday (a whole number of years after their first start, at least one). */
	public static boolean birthday() {
		long first = firstStartedAt();
		if (first <= 0) {
			return false;
		}
		LocalDate start = Instant.ofEpochMilli(first).atZone(ZoneId.systemDefault()).toLocalDate();
		LocalDate today = LocalDate.now();
		return today.getYear() > start.getYear() && today.getMonthValue() == start.getMonthValue() && today.getDayOfMonth() == start.getDayOfMonth();
	}

	/** The first start, remembered once; for players from before this existed: when their Velo config folder was made. */
	private static long firstStartedAt() {
		LauncherSettings.Data data = LauncherSettings.get();
		if (data.firstStartedAt > 0) {
			return data.firstStartedAt;
		}
		long when = System.currentTimeMillis();
		try {
			var attributes = java.nio.file.Files.readAttributes(VeloPaths.config(), java.nio.file.attribute.BasicFileAttributes.class);
			long made = attributes.creationTime().toMillis();
			if (made > 0 && made < when) {
				when = made;
			}
		} catch (Exception ignored) {
			// unknown: from today
		}
		LauncherSettings.Data copy = LauncherSettings.copy(data);
		copy.firstStartedAt = when;
		LauncherSettings.save(copy);
		return when;
	}
}
