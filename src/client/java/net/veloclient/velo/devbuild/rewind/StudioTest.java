package net.veloclient.velo.devbuild.rewind;

//? if >=1.21.11 {
import net.minecraft.client.MinecraftClient;
import net.veloclient.velo.client.util.ClientCompat;
import net.veloclient.velo.devbuild.rewind.studio.StudioProject.Item;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;

/**
 * Drives Rewind Studio from outside for checks (-Dvelo.studioTest=&lt;folder&gt;): the lines of "do" in that folder are run one
 * after the other, answers go to "log".
 */
final class StudioTest {

	private static final String DIR = System.getProperty("velo.studioTest");
	private static final ArrayDeque<String> TODO = new ArrayDeque<>();
	private static int wait;
	private static long lastStatus;

	private StudioTest() {
	}

	static void tick() {
		if (DIR == null) {
			return;
		}
		filmFrame();
		glide();
		try {
			Path f = Path.of(DIR, "do");
			if (Files.exists(f)) {
				TODO.addAll(Files.readAllLines(f));
				Files.delete(f);
			}
			while (wait <= 0 && clock() >= until && !TODO.isEmpty()) {
				if (TODO.peek().equals("done") && (StudioExport.busy() || Studio.project != null && (Studio.waiting || Studio.loading(Studio.time)))) {
					if (System.nanoTime() - lastStatus > 5_000_000_000L) {
						lastStatus = System.nanoTime();
						log("  .. " + run(new String[] {"done"}) + " waiting " + Studio.waiting + " | " + StudioExport.debug());
					}
					return;
				}
				String line = TODO.poll().strip();
				if (!line.isEmpty()) {
					try {
						log(line + " -> " + run(line.split(" +")));
					} catch (Throwable e) {
						log(line + " failed: " + e + " " + (e.getStackTrace().length > 0 ? e.getStackTrace()[0] : ""));
						Studio.LOG.warn("Studio test: {}", line, e);
					}
				}
			}
			wait--;
		} catch (Exception e) {
			Studio.LOG.warn("Studio test", e);
		}
	}

	private static long until;
	private static double[] way; // from x y, to x y, start in ns, seconds
	static boolean pointer;

	private static long film; // while filming every frame is 1/60 s, however long it took
	private static Process filming;
	private static int filmed;
	private static boolean rolling;

	static long clock() {
		return film != 0 ? film : System.nanoTime();
	}

	private static void film(String name) throws java.io.IOException {
		if (name.equals("off")) {
			film = 0;
			Process p = filming;
			filming = null;
			until = 0;
			if (p != null) {
				FILM.execute(() -> {
					try {
						p.getOutputStream().close();
						p.waitFor();
						Studio.LOG.info("Studio test: film done {}", filmed);
					} catch (java.io.IOException | InterruptedException e) {
						Studio.LOG.warn("Studio test: film", e);
					}
				});
			}
			return;
		}
		filmed = 0;
		filming = new ProcessBuilder("ffmpeg", "-v", "error", "-y", "-f", "rawvideo", "-pix_fmt", "rgba", "-s", ClientCompat.framebufferWidth() + "x" + ClientCompat.framebufferHeight(),
				"-r", "60", "-i", "-", "-vf", "vflip", "-c:v", "hevc_nvenc", "-preset", "p4", "-cq", "14", "-pix_fmt", "yuv420p", name)
				.redirectErrorStream(true).redirectOutput(Path.of(DIR, "film.log").toFile()).start();
		film = System.nanoTime();
	}

	private static final java.util.concurrent.ExecutorService FILM = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "velo-studio-film");
		t.setDaemon(true);
		return t;
	});
	private static final java.util.concurrent.Semaphore WAITING = new java.util.concurrent.Semaphore(3);

	/** One frame of the film; the clock only moves on when it was taken. */
	private static void filmFrame() {
		Process p = filming;
		if (p == null || Studio.project != null && (Studio.waiting || Studio.loading(Studio.time)) || !WAITING.tryAcquire()) {
			return;
		}
		boolean took = net.veloclient.velo.client.clips.FrameCapture.grab((rgba, w, h) -> FILM.execute(() -> {
			try {
				java.nio.channels.Channels.newChannel(p.getOutputStream()).write(rgba.duplicate().clear().limit(w * h * 4));
				filmed++;
			} catch (java.io.IOException e) {
				Studio.LOG.warn("Studio test: film", e);
			} finally {
				net.veloclient.velo.client.clips.FrameCapture.release(rgba);
				WAITING.release();
			}
		}), 8192);
		if (took) {
			film += 16_666_667L;
			if (rolling) {
				Studio.time = Math.min(Studio.project.length() - 0.02, Studio.time + 1 / 60.0);
			}
		} else {
			WAITING.release();
		}
	}

	/** The pointer on its way, by the clock and not by the frames. */
	private static void glide() {
		if (way == null || !StudioScreen.gui().ui.testing) {
			return;
		}
		double u = Math.min(1, (clock() - way[4]) / 1e9 / way[5]);
		double e = u * u * u * (u * (u * 6 - 15) + 10);
		StudioScreen.gui().ui.mx = way[0] + (way[2] - way[0]) * e;
		StudioScreen.gui().ui.my = way[1] + (way[3] - way[1]) * e;
		if (u >= 1) {
			way = null;
		}
	}

	/** A pointer for recordings without a window. */
	static void pointer(net.minecraft.client.gui.DrawContext c) {
		if (!pointer) {
			return;
		}
		Ui u = StudioScreen.gui().ui;
		double s = u.c.s;
		int x = (int) Math.round(u.mx * s), y = (int) Math.round(u.my * s), h = (int) Math.round((u.down[0] ? 25 : 29) * s);
		for (int pass = 0; pass < 2; pass++) {
			int b = pass == 0 ? (int) Math.ceil(1.6 * s) : 0;
			for (int r = -b; r < h + b; r++) {
				double k = r / (double) h;
				int right = (int) (k < 0.72 ? k * h * 0.92 : Math.max(0, (1 - k) * h * 0.92 / 0.28 * 0.72 * 0.45));
				c.fill(x - b, y + r, x + Math.max(0, right) + b, y + r + 1, pass == 0 ? 0xE0101014 : 0xFFFFFFFF);
			}
		}
	}

	private static long painting;
	private static long longest;
	private static double lastTime = -1;
	private static double back;
	private static double jump;
	private static int frames;
	private static long since;

	/** How long one frame of the editor took. */
	static void painted(long nanos) {
		painting += nanos;
		if (Studio.playing && lastTime >= 0) {
			double step = Studio.time - lastTime;
			back = Math.min(back, step);
			jump = Math.max(jump, step);
		}
		lastTime = Studio.playing ? Studio.time : -1;
		longest = Math.max(longest, nanos);
		frames++;
	}

	private static void log(String s) throws java.io.IOException {
		Files.writeString(Path.of(DIR, "log"), s + "\n", java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
	}

	private static void next(String... lines) {
		for (int i = lines.length - 1; i >= 0; i--) {
			TODO.addFirst(lines[i]);
		}
	}

	private static Item item(String at) {
		return Studio.project.items.get(Integer.parseInt(at));
	}

	private static final java.util.List<Integer> BURST = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
	private static int burst;
	private static int[] burstLast;

	private static Object run(String[] a) throws Exception {
		MinecraftClient mc = MinecraftClient.getInstance();
		return switch (a[0]) {
			case "report" -> net.veloclient.velo.client.report.ReportDetails.collect()
					+ net.veloclient.velo.client.report.SessionEventsFile.previous(); // what a bug report gets attached now
			case "wait" -> wait = Integer.parseInt(a[1]);
			case "done" -> "time " + Studio.time + " " + Studio.message + " | " + StudioPass.problem + " | " + StudioExport.state + " " + StudioExport.message
					+ " " + StudioExport.framesDone() + "/" + StudioExport.framesTotal() + " " + StudioExport.output;
			case "bench" -> { // starts counting, "bench end" says how fast the editor was
				long now = System.nanoTime();
				String out = a.length < 2 ? "" : String.format(java.util.Locale.ROOT, "%.0f fps, editor %.2f ms, longest %.1f ms, playhead steps %.4f to %.4f s", frames * 1e9 / (now - since),
						painting / 1e6 / Math.max(1, frames), longest / 1e6, back, jump);
				back = jump = 0;
				painting = 0;
				longest = 0;
				frames = 0;
				since = now;
				yield out;
			}
			case "new" -> {
				Studio.newProject();
				yield Studio.project.name;
			}
			case "open" -> {
				Studio.openRecording(Path.of(a[1]));
				yield Studio.project.items.size() + " items, " + Studio.project.length() + " s";
			}
			case "add" -> {
				Studio.add(Path.of(a[1]), Double.parseDouble(a[2]), a.length > 3, i -> Studio.LOG.info("Studio test: added {}", i == null ? null : i.name));
				yield "";
			}
			case "text" -> {
				Item i = Studio.addTitle(Double.parseDouble(a[1]), net.veloclient.velo.devbuild.rewind.studio.TypeStyle.designs().get(Integer.parseInt(a[2])));
				i.text.text = String.join(" ", java.util.Arrays.copyOfRange(a, 3, a.length));
				yield i.name;
			}
			case "say" -> { // voice id, seconds, words (_ in a word is a space, | an empty line)
				GuiVoice.speak(String.join(" ", java.util.Arrays.copyOfRange(a, 3, a.length)).replace("|", "\n\n"), a[1], 1, Double.parseDouble(a[2]),
						i -> Studio.LOG.info("Studio test: said {} from {} for {}, words {}", i.name, i.start, i.length, i.speech.words.size()));
				yield "";
			}
			case "listen" -> {
				GuiVoice.listen(Studio.project.items.get(Integer.parseInt(a[1])), GuiVoice.voices().ear(), i -> Studio.LOG.info("Studio test: heard {}", i.speech.text));
				yield "";
			}
			case "captions" -> {
				var i = GuiVoice.subtitles(a.length > 1 ? net.veloclient.velo.devbuild.rewind.studio.Captions.styles().get(a[1].replace('_', ' ')) : null);
				StudioScreen.gui().select(i);
				yield i.captions.lines(Studio.project).size() + " lines";
			}
			case "fit" -> {
				GuiVoice.fit(Studio.project.items.get(Integer.parseInt(a[1])), Double.parseDouble(a[2]));
				Studio.commit();
				yield "";
			}
			case "voice" -> { // waits for nothing: what the voice work is doing
				yield GuiVoice.job == null ? "idle" : GuiVoice.job.what + " " + GuiVoice.job.progress + " " + GuiVoice.job.problem + " " + GuiVoice.job.done;
			}
			case "look" -> {
				var l = new java.util.ArrayList<>(net.veloclient.velo.devbuild.rewind.studio.Look.presets().entrySet());
				var e = l.get(Integer.parseInt(a[2]));
				Studio.addLook(Double.parseDouble(a[1]), e.getKey(), e.getValue());
				yield e.getKey();
			}
			case "items" -> {
				StringBuilder b = new StringBuilder();
				for (Item i : Studio.project.items) {
					b.append("\n  ").append(i.kind).append(' ').append(i.name).append(" lane ").append(i.lane).append(" at ").append(i.start).append(" for ").append(i.length);
				}
				yield b;
			}
			case "set" -> {
				item(a[1]).props.set(a[2], 0, Double.parseDouble(a[3]));
				yield "";
			}
			case "cut" -> {
				Item i = item(a[1]);
				if (i.cut == null) {
					i.cut = net.veloclient.velo.devbuild.rewind.studio.Cut.fresh();
				}
				i.cut.on = true;
				switch (a[2]) {
					case "on" -> i.cut.on = Double.parseDouble(a[3]) > 0;
					case "stay" -> i.cut.stay = Integer.parseInt(a[3]);
					case "back" -> i.cut.back = Integer.parseInt(a[3]);
					case "style" -> i.cut.style(net.veloclient.velo.devbuild.rewind.studio.Cut.styles().get(a[3].replace('_', ' ')));
					default -> i.cut.values.set(a[2], 0, Double.parseDouble(a[3]));
				}
				yield i.cut.style();
			}
			case "flat" -> { // the recording's own background: World, Green_screen, Black ...
				RewindPlayer.current().edits.clip().background = a[1].replace('_', ' ');
				yield "";
			}
			case "cutback" -> {
				Studio.background(item(a[1]), java.nio.file.Path.of(a[2]));
				yield "";
			}
			case "len" -> {
				item(a[1]).length = Double.parseDouble(a[2]);
				item(a[1]).clip = item(a[1]).clip;
				Studio.project.layout();
				yield Studio.project.length();
			}
			case "split" -> Studio.project.split(item(a[1]), Double.parseDouble(a[2])) != null;
			case "del" -> {
				Studio.project.remove(item(a[1]));
				yield Studio.project.length();
			}
			case "trans" -> {
				var t = new net.veloclient.velo.devbuild.rewind.studio.StudioProject.Trans();
				// the preset's name with _ for spaces
				t.look = net.veloclient.velo.devbuild.rewind.studio.Transition.builtIn().get(a[2].replace('_', ' ')).copy();
				t.seconds = Double.parseDouble(a[3]);
				item(a[1]).trans = t;
				Studio.project.layout();
				yield t.look.name + " " + Studio.project.length();
			}
			case "seek" -> {
				Studio.seek(Double.parseDouble(a[1]));
				yield "";
			}
			case "play" -> {
				Studio.play(!Studio.playing);
				yield Studio.playing;
			}
			case "aim" -> { // who the camera follows and where it is
				RewindPlayer r = RewindPlayer.current();
				var id = r == null ? null : StudioCamera.target(r.edits.clip());
				var e = StudioWorld.find(id);
				yield id + " found " + (e == null ? null : java.util.Arrays.toString(StudioWorld.pos(e, 1))) + " camera "
						+ java.util.Arrays.toString(StudioWorld.camera()) + " viewer " + java.util.Arrays.toString(StudioWorld.viewer(1))
						+ " of " + StudioWorld.entities().size() + (r == null ? "" : " self " + r.selfEntityId() + " at " + r.position());
			}
			case "camera" -> Studio.camera = !Studio.camera;
			case "export" -> {
				StudioExport.start(Integer.parseInt(a[1]), Integer.parseInt(a[2]), Integer.parseInt(a[3]), 1);
				yield StudioExport.state;
			}
			case "thumb" -> {
				StudioExport.thumbnail(Integer.parseInt(a[1]), Integer.parseInt(a[2]), Double.parseDouble(a[3]));
				yield StudioExport.state;
			}
			case "commit" -> {
				Studio.commit();
				yield "";
			}
			case "undo" -> {
				Studio.undo(Integer.parseInt(a[1]));
				yield Studio.project.items.size();
			}
			case "close" -> {
				Studio.close();
				yield "";
			}
			case "screen" -> {
				if (a.length > 2 && a[1].equals("locker")) { // "screen locker 2" the Locker on that tab
					mc.setScreen(net.veloclient.velo.client.gui.CapeEquipScreen.open(null, Integer.parseInt(a[2])));
					if (a.length > 3 && ClientCompat.currentScreen() instanceof net.veloclient.velo.client.gui.CapeEquipScreen locker) {
						locker.tryOnForTour(a[3]);
					}
				} else if (a[1].equals("rshift")) { // "screen rshift" the Velo menu, "screen rshift settings" goes on to that window
					if (a.length > 2 && ClientCompat.currentScreen() instanceof net.veloclient.velo.client.gui.drawer.VeloDrawerScreen menu) {
						menu.openForTest(a[2]);
					} else {
						mc.setScreen(new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen());
					}
				} else if (a.length > 1) { // "screen menu" the pause menu, "screen null" none
					mc.setScreen(a[1].equals("menu") ? new net.minecraft.client.gui.screen.GameMenuScreen(true) : null);
				}
				yield ClientCompat.currentScreen();
			}
			case "cmd" -> { // a server command of the singleplayer world
				String line = String.join(" ", java.util.Arrays.copyOfRange(a, 1, a.length));
				//? if <26.1 {
				var server = mc.getServer();
				server.execute(() -> server.getCommandManager().parseAndExecute(server.getCommandSource(), line));
				//?} else {
				/*var server = mc.getSingleplayerServer();
				server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), line));
				*///?}
				yield "";
			}
			case "burst" -> { // name, frames, left top right bottom in percent: which frames in a row look different there
				int n = Integer.parseInt(a[2]);
				BURST.clear();
				burst = 0;
				String[] more = new String[n + 2];
				for (int k = 0; k < n; k++) {
					more[k] = "burst1 " + a[1] + " " + a[3] + " " + a[4] + " " + a[5] + " " + a[6];
				}
				more[n] = "wait 20";
				more[n + 1] = "burst2";
				next(more);
				yield "";
			}
			case "burst1" -> {
				int k = burst++;
				boolean took = net.veloclient.velo.client.clips.FrameCapture.grab((rgba, w, h) -> {
					var px = rgba.duplicate().clear().order(java.nio.ByteOrder.LITTLE_ENDIAN).asIntBuffer();
					int x0 = w * Integer.parseInt(a[2]) / 100, y0 = h * Integer.parseInt(a[3]) / 100;
					int x1 = w * Integer.parseInt(a[4]) / 100, y1 = h * Integer.parseInt(a[5]) / 100;
					int[] now = new int[(x1 - x0) * (y1 - y0)];
					var img = new java.awt.image.BufferedImage(x1 - x0, y1 - y0, java.awt.image.BufferedImage.TYPE_INT_RGB);
					for (int y = y0; y < y1; y++) {
						for (int x = x0; x < x1; x++) {
							int c = px.get((h - 1 - y) * w + x);
							now[(y - y0) * (x1 - x0) + x - x0] = c;
							img.setRGB(x - x0, y - y0, (c & 0xFF) << 16 | c & 0xFF00 | c >> 16 & 0xFF);
						}
					}
					net.veloclient.velo.client.clips.FrameCapture.release(rgba);
					int[] before = burstLast;
					burstLast = now;
					int changed = 0;
					for (int i = 0; k > 0 && before != null && i < Math.min(before.length, now.length); i++) {
						int d = Math.abs((before[i] & 0xFF) - (now[i] & 0xFF)) + Math.abs((before[i] >> 8 & 0xFF) - (now[i] >> 8 & 0xFF))
								+ Math.abs((before[i] >> 16 & 0xFF) - (now[i] >> 16 & 0xFF));
						changed += d > 24 ? 1 : 0;
					}
					BURST.add(changed);
					if (k < 2 || changed > 200 && BURST.stream().filter(b -> b > 200).count() < 6) {
						try {
							javax.imageio.ImageIO.write(img, "png", Path.of(DIR, a[1] + k + ".png").toFile());
						} catch (java.io.IOException e) {
							Studio.LOG.warn("Studio test: no picture", e);
						}
					}
				}, 8192);
				wait = 1;
				yield took ? "" : "missed";
			}
			case "burst2" -> "changed pixels from frame to frame " + BURST;
			case "shot" -> {
				Path to = Path.of(DIR, a[1] + ".png");
				var done = new java.util.concurrent.atomic.AtomicBoolean();
				net.veloclient.velo.client.clips.FrameCapture.grab((rgba, w, h) -> {
					var img = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB);
					var px = rgba.duplicate().clear().order(java.nio.ByteOrder.LITTLE_ENDIAN).asIntBuffer();
					for (int y = 0; y < h; y++) {
						for (int x = 0; x < w; x++) {
							int c = px.get((h - 1 - y) * w + x);
							img.setRGB(x, y, (c & 0xFF) << 16 | c & 0xFF00 | c >> 16 & 0xFF);
						}
					}
					net.veloclient.velo.client.clips.FrameCapture.release(rgba);
					try {
						javax.imageio.ImageIO.write(img, "png", to.toFile());
					} catch (java.io.IOException e) {
						Studio.LOG.warn("Studio test: no picture", e);
					}
				}, 8192);
				wait = 4;
				yield ClientCompat.framebufferWidth() + "x" + ClientCompat.framebufferHeight();
			}
			case "gui" -> {
				if (a.length > 1) {
					StudioScreen.show(null, Path.of(a[1]));
				} else {
					StudioScreen.show(null);
				}
				StudioScreen.gui().ui.testing = true;
				yield "";
			}
			case "go" -> {
				StudioScreen.gui().go(Integer.parseInt(a[1]));
				yield "";
			}
			case "move" -> {
				StudioScreen.gui().ui.mx = Double.parseDouble(a[1]);
				StudioScreen.gui().ui.my = Double.parseDouble(a[2]);
				wait = 2;
				yield "";
			}
			case "pointer" -> pointer = a[1].equals("on");
			case "film" -> {
				film(a[1]);
				yield "";
			}
			case "roll" -> rolling = a[1].equals("on"); // plays in the film's own time
			case "mark" -> System.currentTimeMillis();
			case "ms" -> { // waits by the clock
				until = clock() + Long.parseLong(a[1]) * 1_000_000;
				yield "";
			}
			case "glide" -> { // x, y, ms
				Ui u = StudioScreen.gui().ui;
				way = new double[] {u.mx, u.my, Double.parseDouble(a[1]), Double.parseDouble(a[2]), clock(), Double.parseDouble(a[3]) / 1000};
				until = clock() + Long.parseLong(a[3]) * 1_000_000;
				yield "";
			}
			case "down", "up" -> {
				Ui u = StudioScreen.gui().ui;
				int b = a.length > 1 ? Integer.parseInt(a[1]) : 0;
				u.down[b] = a[0].equals("down");
				(u.down[b] ? u.pressed : u.released)[b] = true;
				wait = 2;
				yield u.down[b] ? "" : "held " + u.active + " at " + u.mx + " " + u.my;
			}
			case "double" -> {
				StudioScreen.gui().ui.doubled = true;
				yield "";
			}
			case "click" -> {
				String b = a.length > 3 ? " " + a[3] : "";
				next("move " + a[1] + " " + a[2], "down" + b, "up" + b);
				yield "";
			}
			case "drag" -> {
				double x = Double.parseDouble(a[1]), y = Double.parseDouble(a[2]), x2 = Double.parseDouble(a[3]), y2 = Double.parseDouble(a[4]);
				var l = new java.util.ArrayList<String>();
				l.add("move " + x + " " + y);
				l.add("down");
				for (int i = 1; i <= 5; i++) {
					l.add("move " + (x + (x2 - x) * i / 5) + " " + (y + (y2 - y) * i / 5));
				}
				l.add("up");
				next(l.toArray(new String[0]));
				yield "";
			}
			case "wheel" -> {
				StudioScreen.gui().ui.wheel += Double.parseDouble(a[1]);
				wait = 2;
				yield "";
			}
			case "ctrl" -> StudioScreen.gui().ui.ctrl = !StudioScreen.gui().ui.ctrl;
			case "shift" -> StudioScreen.gui().ui.shift = !StudioScreen.gui().ui.shift;
			case "key" -> {
				int k = a[1].length() == 1 ? Character.isDigit(a[1].charAt(0)) ? net.veloclient.velo.client.util.Keys.digit(a[1].charAt(0) - '0')
						: net.veloclient.velo.client.util.Keys.letter(a[1].charAt(0)) : net.veloclient.velo.client.util.Keys.class.getField(a[1]).getInt(null);
				StudioScreen.gui().ui.keys.add(k);
				wait = 2;
				yield "";
			}
			case "type" -> {
				StudioScreen.gui().ui.typed.append(String.join(" ", java.util.Arrays.copyOfRange(a, 1, a.length)));
				wait = 2;
				yield "";
			}
			case "cam" -> { // right, up, away from where it is, yaw, pitch: keys at the playhead
				var g = StudioScreen.gui();
				var item = g.sceneItem();
				double[] c = StudioWorld.camera();
				double yaw = Math.toRadians(c[3]);
				double[] n = {Double.parseDouble(a[1]), Double.parseDouble(a[2]), Double.parseDouble(a[3])};
				double[] v = {c[0] - Math.cos(yaw) * n[0] - Math.sin(yaw) * n[2], c[1] + n[1],
						c[2] - Math.sin(yaw) * n[0] + Math.cos(yaw) * n[2], c[3] + Double.parseDouble(a[4]), Double.parseDouble(a[5])};
				String[] ids = {"cam_x", "cam_y", "cam_z", "cam_yaw", "cam_pitch"};
				Target t = StudioGui.tracks(item);
				for (int k = 0; k < 5; k++) {
					t.put(ids[k], t.now(), v[k]);
				}
				item.clip.view = "Path";
				yield java.util.Arrays.toString(v);
			}
			case "style" -> {
				net.veloclient.velo.client.gui.glass.MenuTheme.tourOverride(a[1]);
				yield "";
			}
			case "view" -> { // like cam, but only the free viewer goes there
				Studio.camera = false;
				double[] c = StudioWorld.camera();
				double yaw = Math.toRadians(c[3]);
				double r = Double.parseDouble(a[1]), up = Double.parseDouble(a[2]), far = Double.parseDouble(a[3]);
				StudioWorld.moveViewer(c[0] - Math.cos(yaw) * r - Math.sin(yaw) * far, c[1] + up, c[2] - Math.sin(yaw) * r + Math.cos(yaw) * far,
						c[3] + Double.parseDouble(a[4]), Double.parseDouble(a[5]));
				Studio.touch();
				yield "";
			}
			case "actor" -> { // type or player:name, right, up, away
				var g = StudioScreen.gui();
				boolean player = a[1].startsWith("player:");
				g.library.actor(player ? "minecraft:player" : "minecraft:" + a[1], player ? a[1].substring(7) : null);
				var who = g.picked();
				double[] cam = StudioWorld.camera();
				double yaw = Math.toRadians(cam[3]);
				double right = Double.parseDouble(a[2]);
				double far = Double.parseDouble(a[4]);
				who.props.base.put("x", cam[0] - Math.cos(yaw) * right - Math.sin(yaw) * far);
				who.props.base.put("y", cam[1] + Double.parseDouble(a[3]));
				who.props.base.put("z", cam[2] - Math.sin(yaw) * right + Math.cos(yaw) * far);
				who.props.base.put("yaw", cam[3] + 180);
				yield who.name;
			}
			case "scene" -> { // text words_with_underscores | light | build file, right, up, away
				var g = StudioScreen.gui();
				switch (a[1]) {
					case "text" -> {
						g.library.addType(null);
						((net.veloclient.velo.devbuild.rewind.studio.Scene.Type3D) g.picked()).text.text = a[2].replace('_', ' ');
					}
					case "light" -> g.library.light(net.veloclient.velo.devbuild.rewind.studio.Lamps.preset(a[2].replace('_', ' ')), new double[3]);
					case "fx" -> g.library.effect(net.veloclient.velo.devbuild.rewind.studio.Effects.preset(a[2].replace('_', ' ')), new double[3]);
					case "model" -> g.library.model(java.nio.file.Path.of(a[2]), new double[3]);
					default -> g.library.build(java.nio.file.Path.of(a[2]));
				}
				if (a.length < 6) {
					yield ""; // models come a little later: use "put"
				}
				var who = g.picked();
				double[] cam = StudioWorld.camera();
				double yaw = Math.toRadians(cam[3]);
				double right = Double.parseDouble(a[3]);
				double far = Double.parseDouble(a[5]);
				double x = cam[0] - Math.cos(yaw) * right - Math.sin(yaw) * far;
				double y = cam[1] + Double.parseDouble(a[4]);
				double z = cam[2] - Math.sin(yaw) * right + Math.cos(yaw) * far;
				boolean build = a[1].equals("build");
				who.props.base.put("x", build ? Math.floor(x) : x);
				who.props.base.put("y", build ? Math.floor(y) : y);
				who.props.base.put("z", build ? Math.floor(z) : z);
				if (a[1].equals("text")) {
					who.props.base.put("yaw", cam[3] + 180);
				}
				yield who.name + " " + who.id;
			}
			case "along" -> { // camera | none | the who-th of the ones close by, right up away
				String who = a[1].equals("camera") ? StudioPlace.CAMERA : a[1].equals("none") ? null : (String) StudioScreen.gui().library.near(9).get(Integer.parseInt(a[1]))[2];
				StudioPlace.follow(StudioScreen.gui().picked(), who, Studio.sceneTime());
				if (a.length > 4) {
					for (int k = 0; k < 3; k++) {
						StudioScreen.gui().picked().props.base.put("xyz".substring(k, k + 1), Double.parseDouble(a[k + 2]));
					}
				}
				yield StudioScreen.gui().picked().props.base;
			}
			case "here" -> { // right up away: moves the picked one there, looking at the camera
				var who = StudioScreen.gui().picked();
				double[] cam = StudioWorld.camera();
				double yaw = Math.toRadians(cam[3]);
				double right = Double.parseDouble(a[1]);
				double far = Double.parseDouble(a[3]);
				who.props.base.put("x", cam[0] - Math.cos(yaw) * right - Math.sin(yaw) * far);
				who.props.base.put("y", cam[1] + Double.parseDouble(a[2]));
				who.props.base.put("z", cam[2] - Math.sin(yaw) * right + Math.cos(yaw) * far);
				who.props.base.put("yaw", cam[3] + 180);
				if (who instanceof net.veloclient.velo.devbuild.rewind.studio.Scene.Fx f) {
					StudioEffects.land(Studio.scene(), f, Studio.sceneTime());
				}
				yield who.name + " " + who.props.base;
			}
			case "clip" -> { // the picked model's animation, _ for spaces
				var m = (net.veloclient.velo.devbuild.rewind.studio.Scene.Model) StudioScreen.gui().picked();
				if (a.length > 1) {
					m.clip = a[1].equals("none") ? null : a[1].replace('_', ' ');
				}
				if (a.length > 2) {
					m.clip2 = a[2].replace('_', ' ');
				}
				var now = StudioModels.model(m.file);
				yield StudioModels.message(m.file) + " " + (now == null ? "" : now.faces + " faces " + now.clips.stream().map(c -> c.name + " " + c.length).toList() + java.util.Arrays.toString(now.box));
			}
			case "particles" -> StudioEffects.count();
			case "pick" -> StudioScreen.gui().thing = a[1];
			case "file" -> {
				if (StudioScreen.gui().picked() instanceof net.veloclient.velo.devbuild.rewind.studio.Scene.Fx f) {
					f.file = a[1];
					yield "";
				}
				((net.veloclient.velo.devbuild.rewind.studio.Scene.Light) StudioScreen.gui().picked()).file = a[1];
				yield "";
			}
			case "state" -> { // what the picked build says
				yield StudioScreen.gui().picked() instanceof net.veloclient.velo.devbuild.rewind.studio.Scene.Build b ? StudioScene.state(b) : "-";
			}
			case "pose" -> { // the preset's name
				String name = String.join(" ", java.util.Arrays.copyOfRange(a, 1, a.length));
				var who = (net.veloclient.velo.devbuild.rewind.studio.Scene.Actor) StudioScreen.gui().picked();
				var parts = StudioScene.parts(who);
				for (var p : net.veloclient.velo.devbuild.rewind.studio.Poses.presets(net.veloclient.velo.devbuild.rewind.studio.Poses.body(parts))) {
					if (p.name().equalsIgnoreCase(name)) {
						StudioScreen.gui().library.pose(who, p.values(), parts, Studio.sceneTime(), Target.auto || !who.pose.keys.isEmpty());
						yield parts;
					}
				}
				yield "no such pose for " + parts;
			}
			case "gear" -> {
				((net.veloclient.velo.devbuild.rewind.studio.Scene.Actor) StudioScreen.gui().picked()).gear.put(a[1], a[2]);
				yield "";
			}
			case "put" -> { // a value of the picked thing, "pose:" in front for a limb
				var who = StudioScreen.gui().picked();
				boolean limb = a[1].startsWith("pose:");
				var to = limb ? ((net.veloclient.velo.devbuild.rewind.studio.Scene.Actor) who).pose : who.props;
				String id = limb ? a[1].substring(5) : a[1];
				if (a.length > 3) {
					to.key(id, Double.parseDouble(a[3]), Double.parseDouble(a[2]), "smooth");
				} else {
					to.base.put(id, Double.parseDouble(a[2]));
				}
				yield "";
			}
			case "pull" -> {
				var who = (net.veloclient.velo.devbuild.rewind.studio.Scene.Actor) StudioScreen.gui().picked();
				double[] p = StudioScreen.gui().preview.limb(who, a[1]);
				next("drag " + p[0] + " " + p[1] + " " + (p[0] + Double.parseDouble(a[2])) + " " + (p[1] + Double.parseDouble(a[3])), "wait 5", "posed");
				yield "";
			}
			case "posed" -> ((net.veloclient.velo.devbuild.rewind.studio.Scene.Actor) StudioScreen.gui().picked()).pose.base.toString();
			case "joints" -> {
				var who = (net.veloclient.velo.devbuild.rewind.studio.Scene.Actor) StudioScreen.gui().picked();
				var out = new StringBuilder();
				for (Joint j : StudioScene.joints(who)) {
					double[] m = j.middle();
					double[] at = StudioWorld.project(m[0], m[1], m[2]);
					out.append(j.part()).append(' ').append(at == null ? "-" : String.format(java.util.Locale.ROOT, "%.3f %.3f", at[0], at[1])).append(j.bends() ? " bends; " : "; ");
				}
				yield out;
			}
			case "presets" -> {
				var out = new StringBuilder();
				for (var p : net.veloclient.velo.devbuild.rewind.studio.Poses.presets(net.veloclient.velo.devbuild.rewind.studio.Poses.body(StudioScene.parts((net.veloclient.velo.devbuild.rewind.studio.Scene.Actor) StudioScreen.gui().picked())))) {
					out.append(p.name()).append(", ");
				}
				yield out;
			}
			case "turn" -> { // quarter turns of the picked build
				((net.veloclient.velo.devbuild.rewind.studio.Scene.Build) StudioScreen.gui().picked()).turn = Integer.parseInt(a[1]);
				yield "";
			}
			case "clips" -> { // on | save: the normal clip recorder, which shares its frame reader with the exports
				if (a[1].equals("hq")) {
					net.veloclient.velo.client.clips.ProClipRecorder.configure(true, 60, 2160, 120, 90000, false);
				} else if (a[1].equals("on")) {
					net.veloclient.velo.client.clips.ClipRecorder.configure(true, 30, 720, 20, 0.85f);
				} else {
					net.veloclient.velo.client.clips.ClipRecorder.save("test", null, a.length > 2 ? Double.parseDouble(a[2]) : 0, f -> Studio.LOG.info("Studio test: clip {}", f));
				}
				yield net.veloclient.velo.client.clips.ClipRecorder.active() + " " + net.veloclient.velo.client.clips.ClipRecorder.bufferedSeconds();
			}
			case "quit" -> {
				//? if <26.1 {
				mc.scheduleStop();
				//?} else {
				/*mc.stop();
				*///?}
				yield "";
			}
			default -> "?";
		};
	}
}
//?}
