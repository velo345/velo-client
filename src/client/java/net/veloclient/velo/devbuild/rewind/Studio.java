package net.veloclient.velo.devbuild.rewind;

//? if >=1.21.11 {
import net.minecraft.client.MinecraftClient;
import net.veloclient.velo.client.clips.FfmpegTool;
import net.veloclient.velo.client.clips.core.ClipTools;
import net.veloclient.velo.client.util.ClientCompat;
import net.veloclient.velo.devbuild.rewind.studio.Anim;
import net.veloclient.velo.devbuild.rewind.studio.ClipTime;
import net.veloclient.velo.devbuild.rewind.studio.Colors;
import net.veloclient.velo.devbuild.rewind.studio.Items;
import net.veloclient.velo.devbuild.rewind.studio.Look;
import net.veloclient.velo.devbuild.rewind.studio.Param;
import net.veloclient.velo.devbuild.rewind.studio.Scene;
import net.veloclient.velo.devbuild.rewind.studio.StudioProject;
import net.veloclient.velo.devbuild.rewind.studio.Transition;
import net.veloclient.velo.devbuild.rewind.studio.StudioProject.Item;
import net.veloclient.velo.devbuild.rewind.studio.StudioProject.Kind;
import net.veloclient.velo.devbuild.rewind.studio.TypeRaster;
import net.veloclient.velo.devbuild.rewind.studio.TypeStyle;
import net.veloclient.velo.devbuild.rewind.studio.VideoSource;

import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Rewind Studio's session: the open project, its clock and what the picture shows at a moment. The game world is the
 * "video" of a recording's item - this keeps the right recording at the right tick under the playhead and lays images,
 * videos, texts, transitions and looks over the finished world frame. Render thread only.
 */
public final class Studio {

	static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("Velo Rewind");

	static StudioProject project;

	/** Whether a project is open: its scene then writes into entity states as they are read. */
	public static boolean editing() {
		return project != null;
	}
	static Path file;
	static double time;
	static boolean playing;
	/** The world isn't where the playhead is yet. */
	static boolean waiting;
	/** The film runs without its sound (while a voice is recorded). */
	static boolean quiet;
	/** The playhead is being dragged: seeks that take long are done less often. */
	static boolean scrubbing;
	/** Paused: look through the clip's camera (off: fly around freely). */
	static boolean camera = true;
	/** Where the frame is shown in the window (x, y, w, h as 0..1); null = the whole window. */
	static double[] view;
	/** Round corners of the picture in heights of the window with the glass editor around it, below 0 = the plain one. */
	static double viewRadius = -1;
	static int viewColor = 0x0B0C10;
	static String message = "";
	static long messageAt;

	private static String liveId;
	private static boolean scrubbed = true;
	private static boolean scheduled;
	private static long lastFrame;
	private static double seekMs;
	private static long seekEnd;
	private static final Map<String, String> BROKEN = new HashMap<>();
	/** How often a recording was started without ever getting into its world. */
	private static final Map<String, Integer> TRIES = new HashMap<>();

	private Studio() {
	}

	// ---- session ----

	static boolean open() {
		return project != null;
	}

	static Path projects() {
		return RewindLibraryScreen.folder().resolve("projects");
	}

	static Path fileFor(Path recording) {
		return recording.resolveSibling(recording.getFileName() + ".vstudio.json");
	}

	private static final java.util.Set<String> FAILED = java.util.concurrent.ConcurrentHashMap.newKeySet();

	/** The studio's parts run inside the game's own frame: a mistake in one is written down once and never ends the game. */
	static void guard(String part, Runnable run) {
		try {
			run.run();
		} catch (RuntimeException | LinkageError | StackOverflowError e) {
			failed(part, e);
		}
	}

	static void failed(String part, Throwable e) {
		StackTraceElement at = e.getStackTrace().length == 0 ? null : e.getStackTrace()[0];
		if (FAILED.add(part + e.getClass() + at)) {
			LOG.error("Rewind Studio: {} failed", part, e);
			say("Something went wrong (" + part + "): " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
		}
	}

	static void say(String text) {
		message = text == null ? "" : text;
		messageAt = System.currentTimeMillis();
	}

	/** A recording's own project: the saved one, or a new one with the clips made in the old editor. */
	static void openRecording(Path recording) {
		Path f = fileFor(recording);
		if (Files.exists(f)) {
			openProject(f);
			return;
		}
		StudioProject p = new StudioProject();
		String n = recording.getFileName().toString();
		p.name = n.endsWith(".vrewind") ? n.substring(0, n.length() - 8) : n;
		try {
			for (Item i : recordingItems(recording)) {
				p.insertMain(i, -1);
			}
		} catch (Exception e) {
			LOG.warn("Rewind Studio: couldn't read {}", recording, e);
			say("Couldn't read the recording: " + e.getMessage());
		}
		begin(p, f);
	}

	static void openProject(Path f) {
		StudioProject p = null;
		try {
			p = StudioProject.load(f);
		} catch (Exception e) {
			LOG.warn("Rewind Studio: {} is broken, trying the backup", f, e);
			try {
				p = StudioProject.load(f.resolveSibling(f.getFileName() + ".bak"));
				say("The project file was damaged - this is the version before the last save");
			} catch (Exception e2) {
				say("Couldn't open the project: " + e.getMessage());
				return;
			}
		}
		begin(p, f);
	}

	static void newProject() {
		StudioProject p = new StudioProject();
		p.name = "Project";
		Path f = null;
		for (int n = 1; f == null || Files.exists(f); n++) {
			p.name = "Project " + n;
			f = projects().resolve(p.name + ".vstudio.json");
		}
		begin(p, f);
	}

	private static void begin(StudioProject p, Path f) {
		if (project != null) {
			close();
		}
		project = p;
		file = f;
		time = 0;
		playing = false;
		// a view left flying last time would start inside the recorded player's head
		camera = true;
		StudioCamera.reset();
		scrubbed = true;
		liveId = null;
		view = null;
		BROKEN.clear();
		TRIES.clear();
		HISTORY.clear();
		HISTORY.add(p.json());
		historyAt = 0;
		dirtySince = 0;
		FfmpegTool.ensure(problem -> {
			if (problem != null && FfmpegTool.binary() == null) {
				say("Videos and export need FFmpeg: " + problem);
			}
		});
	}

	/** Saves and lets go of everything; the replay itself is left by the caller. */
	static void close() {
		if (project == null) {
			return;
		}
		commit();
		save();
		StudioSound.stop();
		project = null;
		liveId = null;
		playing = false;
		view = null;
		RewindApply.previewTick = -1;
		RewindPlayer p = RewindPlayer.current();
		if (p != null) {
			p.edits.override = null;
		}
		MEDIA.values().forEach(Media::close);
		MEDIA.clear();
		STILLS.values().forEach(s -> {
			for (StudioPass.Picture x : s) {
				if (x != null) {
					x.close();
				}
			}
		});
		STILLS.clear();
		BOUNDS.clear();
	}

	// ---- undo, saving ----

	private static final List<String> HISTORY = new ArrayList<>();
	private static int historyAt;
	private static long dirtySince;

	/** After every finished change: remembers it for undo and saves a moment later. */
	static void commit() {
		if (project == null) {
			return;
		}
		project.layout();
		String json = project.json();
		if (!HISTORY.isEmpty() && json.equals(HISTORY.get(historyAt))) {
			return;
		}
		while (HISTORY.size() > historyAt + 1) {
			HISTORY.remove(HISTORY.size() - 1);
		}
		HISTORY.add(json);
		if (HISTORY.size() > 200) {
			HISTORY.remove(0);
		}
		historyAt = HISTORY.size() - 1;
		dirtySince = System.currentTimeMillis();
		touch();
	}

	static boolean canUndo() {
		return historyAt > 0;
	}

	static boolean canRedo() {
		return historyAt < HISTORY.size() - 1;
	}

	static void undo(int by) {
		int to = historyAt + by;
		if (project == null || to < 0 || to >= HISTORY.size()) {
			return;
		}
		historyAt = to;
		project = StudioProject.fromJson(HISTORY.get(to));
		dirtySince = System.currentTimeMillis();
		time = Math.min(time, project.length());
		touch();
	}

	private static void save() {
		if (dirtySince == 0 || file == null) {
			return;
		}
		dirtySince = 0;
		String json = HISTORY.get(historyAt);
		Path to = file;
		Thread t = new Thread(() -> {
			synchronized (HISTORY) {
				try {
					StudioProject.fromJson(json).save(to);
				} catch (Exception e) {
					LOG.warn("Rewind Studio: couldn't save {}", to, e);
					say("Couldn't save: " + e.getMessage());
				}
			}
		}, "Velo Studio save");
		t.start();
	}

	static boolean saved() {
		return dirtySince == 0;
	}

	// ---- the clock ----

	static void seek(double t) {
		if (project == null) {
			return;
		}
		time = Math.max(0, Math.min(project.length(), t));
		touch();
	}

	/** Something under the playhead may have changed: look again where the world has to be. */
	static void touch() {
		scrubbed = true;
	}

	static void play(boolean on) {
		if (project == null || on && project.length() <= 0) {
			return;
		}
		if (on && time >= project.length() - 0.02) {
			time = 0;
		}
		playing = on;
		touch();
	}

	/** The recording's item whose world is loaded right now, or null. */
	static Item live() {
		return project == null || liveId == null ? null : project.item(liveId);
	}

	/** What is put into the scene of the item on screen. */
	static Scene scene() {
		Item i = live();
		return i == null || RewindPlayer.current() == null ? null : i.scene;
	}

	/** The recording's own second on screen, with the part of a tick. */
	static double sceneTime() {
		RewindPlayer p = RewindPlayer.current();
		if (p == null) {
			return 0;
		}
		Item i = live();
		if (i != null && !playing && !StudioExport.active() && RewindApply.previewTick >= 0) {
			return (p.clipStart(i.clip) + RewindApply.previewTick) / 20;
		}
		return (p.position() + partial()) / 20.0;
	}

	/** Where a second of the project is in the recording under it, or -1. */
	static double sceneTime(Item i, double t) {
		RewindPlayer p = RewindPlayer.current();
		return p == null || i == null || i.kind != Kind.REWIND ? -1 : (p.clipStart(i.clip) + ClipTime.of(i).tick(t - i.start)) / 20;
	}

	/** The project second at which an item shows a second of its recording. */
	static double projectTime(Item i, double sceneSecond) {
		RewindPlayer p = RewindPlayer.current();
		return p == null ? i.start : i.start + ClipTime.of(i).seconds(sceneSecond * 20 - p.clipStart(i.clip));
	}

	static Path folder() {
		return RewindLibraryScreen.folder();
	}

	/** The second in the clip on screen, 0 = where the clip starts in its recording. */
	static double sceneTimeInClip() {
		Item i = live();
		RewindPlayer p = RewindPlayer.current();
		return i == null || p == null ? 0 : sceneTime() - p.clipStart(i.clip) / 20.0;
	}

	/** The project second at which an item shows a second of its clip. */
	static double projectOfClip(Item i, double s) {
		return i.start + ClipTime.of(i).seconds(s * 20);
	}

	static double clipOf(Item i, double t) {
		return ClipTime.of(i).tick(t - i.start) / 20;
	}

	/** How far a held world is into its tick, or -1 when that isn't the studio's business. */
	public static float heldPartial() {
		Item i = project == null ? null : live();
		RewindPlayer p = RewindPlayer.current();
		if (i == null || p == null) {
			return -1;
		}
		double tick = StudioExport.active() && RewindApply.previewTick >= 0 ? RewindApply.previewTick : ClipTime.of(i).tick(time - i.start);
		return (float) Math.max(0, Math.min(0.999, tick - p.clipPosition()));
	}

	static float partial() {
		MinecraftClient mc = MinecraftClient.getInstance();
		//? if <26.1 {
		return mc.getRenderTickCounter().getTickProgress(false);
		//?} else {
		/*return mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
		*///?}
	}

	/** Export: whose world a transition between two recordings needs right now. */
	static Item forced;

	static boolean broken(Item i) {
		return i.media != null && BROKEN.containsKey(i.media);
	}

	static Item wanted(StudioProject.Shot s) {
		if (forced != null && s.transition()) {
			return forced;
		}
		boolean a = s.a() != null && s.a().kind == Kind.REWIND;
		boolean b = s.b() != null && s.b().kind == Kind.REWIND;
		if (a && b) {
			return s.mix() < 0.5 ? s.a() : s.b();
		}
		return a ? s.a() : b ? s.b() : null;
	}

	/** Runs on the client thread outside of rendering. */
	private static void later(Runnable r) {
		if (scheduled) {
			return;
		}
		scheduled = true;
		Runnable run = () -> {
			try {
				r.run();
			} catch (Exception e) {
				LOG.warn("Rewind Studio: jump failed", e);
			} finally {
				scheduled = false;
			}
		};
		//? if <26.1 {
		MinecraftClient.getInstance().send(run);
		//?} else {
		/*MinecraftClient.getInstance().schedule(run);
		*///?}
	}

	/** Where a file of the project is now; never null, a lost one is a path that doesn't exist. */
	static Path media(String media) {
		Path f;
		try {
			f = Path.of(media == null ? "missing-file" : media);
		} catch (java.nio.file.InvalidPathException e) {
			return Path.of("missing-file");
		}
		if (!Files.exists(f) && f.getFileName() != null) {
			Path near = RewindLibraryScreen.folder().resolve(f.getFileName().toString());
			if (Files.exists(near)) {
				return near;
			}
			if (file != null && Files.exists(file.resolveSibling(f.getFileName().toString()))) {
				return file.resolveSibling(f.getFileName().toString());
			}
		}
		return f;
	}

	/** Why the recording at the playhead can't be shown, or null. */
	static String trouble() {
		Item want = project == null ? null : wanted(project.shot(time));
		return want == null ? null : BROKEN.get(want.media);
	}

	/** What to say about a recording whose world doesn't load: mostly it is from another version. */
	private static String otherVersion(Path file) {
		try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(file.toFile()); var in = zip.getInputStream(zip.getEntry("meta.json"))) {
			String was = com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject()
					.get("minecraft").getAsString();
			String is = net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer("minecraft").map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse("");
			return was.equals(is) ? "The recording couldn't be opened" : "Recorded in Minecraft " + was + ", it only plays there";
		} catch (Exception e) {
			return "The recording couldn't be opened";
		}
	}

	/** Why an item can't be shown, or null. */
	static String problem(Item i) {
		if (i.media != null && BROKEN.containsKey(i.media)) {
			return BROKEN.get(i.media);
		}
		Media m = MEDIA.get(i.id);
		return m == null ? null : m.problem;
	}

	private static boolean loaded(Item want) {
		MinecraftClient mc = MinecraftClient.getInstance();
		RewindPlayer p = RewindPlayer.current();
		return p != null && want.id.equals(liveId) && p.file().equals(media(want.media)) && net.veloclient.velo.client.util.ClientCompat.inWorld() && mc.player != null;
	}

	private static void activate(Item item, int tick) {
		Path f = media(item.media);
		RewindPlayer p = RewindPlayer.current();
		if (p == null || !p.file().equals(f)) {
			if (!Files.exists(f)) {
				BROKEN.put(item.media, "The recording is missing: " + f.getFileName());
				return;
			}
			p = RewindPlayer.switchTo(f);
			if (p == null) {
				BROKEN.put(item.media, "The recording couldn't be opened");
				return;
			}
		}
		p.edits.override = item.clip;
		liveId = item.id;
		Double speed = item.clip.value("speed", tick);
		p.setSpeed(speed == null ? 1 : speed.floatValue());
		jump(p, p.clipStart(item.clip) + tick);
	}

	private static void jump(RewindPlayer p, int abs) {
		if (p.position() == abs) {
			return;
		}
		long t0 = System.nanoTime();
		p.seekExact(abs);
		seekEnd = System.nanoTime();
		seekMs = (seekEnd - t0) / 1e6;
	}

	/** The world to where the playhead is; true once it is there. */
	static boolean follow(Item want, double at) {
		RewindPlayer p = RewindPlayer.current();
		if (BROKEN.containsKey(want.media)) {
			return true;
		}
		int tick = (int) Math.floor(ClipTime.of(want).tick(Math.max(0, Math.min(want.length, at - want.start))) + 1e-6);
		if (!loaded(want)) {
			if (p != null) {
				p.hold(true);
			}
			later(() -> {
				MinecraftClient mc = MinecraftClient.getInstance();
				RewindPlayer now = RewindPlayer.current();
				boolean loading = now != null && now.file().equals(media(want.media)) && (!net.veloclient.velo.client.util.ClientCompat.inWorld() || mc.player == null);
				if (!loading) {
					if (TRIES.merge(want.media, 1, Integer::sum) > 3) {
						BROKEN.put(want.media, otherVersion(media(want.media)));
						return;
					}
					try {
						activate(want, tick);
					} catch (Exception e) {
						LOG.warn("Rewind Studio: couldn't show {}", want.media, e);
						String why = String.valueOf(e.getMessage());
						BROKEN.put(want.media, why.contains("parse local") || why.contains("egistr") || why.contains("ecod")
								? otherVersion(media(want.media)) : "The recording couldn't be opened");
					}
				}
			});
			return false;
		}
		TRIES.remove(want.media);
		p.edits.override = want.clip;
		if (scrubbed) {
			if (p.clipPosition() != tick) {
				p.hold(true);
				if (!scrubbing || seekMs < 60 || (System.nanoTime() - seekEnd) / 1e6 > seekMs * 2) {
					later(() -> jump(p, p.clipStart(want.clip) + tick));
				}
				return false;
			}
			scrubbed = false;
		}
		return true;
	}

	private static void update(double dt) {
		StudioProject.Shot s = project.shot(time);
		Item want = wanted(s);
		RewindPlayer p = RewindPlayer.current();
		if (want == null || BROKEN.containsKey(want.media)) {
			waiting = false;
			if (p != null) {
				p.hold(true);
			}
			if (playing) {
				time += dt;
			}
		} else if (!follow(want, time)) {
			waiting = true;
			return;
		} else {
			waiting = false;
			ClipTime ct = ClipTime.of(want);
			if (playing) {
				RewindApply.previewTick = -1;
				p.hold(false);
				if (p.clipPosition() >= want.clip.length) {
					time = Math.max(time, want.end());
					touch();
				} else {
					time = want.start + ct.seconds(p.clipPosition() + partial());
				}
				if (project.shot(time).a() != s.a() || wanted(project.shot(time)) != want) {
					touch();
				}
			} else {
				p.hold(true);
				RewindApply.previewTick = camera ? Math.min(want.clip.length, ct.tick(time - want.start)) : -1;
			}
		}
		if (playing && time >= project.length()) {
			time = project.length();
			playing = false;
			touch();
		}
	}

	/** Every frame after the world and before the GUI, also on the title screen. */
	static void beforeGui() {
		guard("playing", Studio::frame);
	}

	private static void frame() {
		net.veloclient.velo.client.clips.FrameCapture.poll();
		long now = StudioTest.clock();
		double dt = Math.min(0.1, (now - lastFrame) / 1e9);
		lastFrame = now;
		if (project == null) {
			return;
		}
		if (dirtySince != 0 && System.currentTimeMillis() - dirtySince > 2000) {
			save();
		}
		if (StudioExport.active()) {
			waiting = false;
			StudioExport.frame();
			return;
		}
		update(dt);
		StudioSound.update(project, time, playing && !waiting && !quiet);
		if (StudioScreen.thumbs() != null) {
			StudioStrips.see(StudioScreen.thumbs());
		}
		draw(time);
	}

	/** Draws a moment over the world and shows it where the editor wants it. */
	static void draw(double t) {
		if (!StudioPass.begin()) {
			return;
		}
		frameRect();
		try {
			compose(t);
			if (StudioExport.active()) {
				boolean clear = StudioExport.poster() && StudioCut.clear();
				if (StudioExport.capture(clear ? 1 : 0) && clear) {
					StudioCut.again = true;
					try {
						compose(t);
					} finally {
						StudioCut.again = false;
					}
					StudioExport.capture(2);
				}
			}
			if (view != null && viewRadius >= 0) {
				StudioPass.glass(view[0], view[1], view[2], view[3], viewRadius, net.veloclient.velo.client.gui.glass.GlassPrefs.accent(),
						0.32 - 0.0018 * net.veloclient.velo.client.gui.glass.GlassPrefs.glass(), net.veloclient.velo.client.gui.glass.GlassPrefs.blur() / 70.0);
			} else if (view != null) {
				StudioPass.fit(view[0], view[1], view[2], view[3], viewColor);
			} else if (StudioPass.fw < 0.999 || StudioPass.fh < 0.999) {
				StudioPass.fit(StudioPass.fx, StudioPass.fy, StudioPass.fw, StudioPass.fh, 0);
			}
		} catch (RuntimeException e) {
			LOG.warn("Rewind Studio: drawing the frame failed", e);
		}
		StudioPass.end();
	}

	static double aspect() {
		return project == null ? 16 / 9.0 : project.width / (double) project.height;
	}

	private static void frameRect() {
		double window = ClientCompat.framebufferWidth() / (double) Math.max(1, ClientCompat.framebufferHeight());
		double a = aspect();
		StudioPass.fw = a >= window ? 1 : a / window;
		StudioPass.fh = a >= window ? window / a : 1;
		StudioPass.fx = (1 - StudioPass.fw) / 2;
		StudioPass.fy = (1 - StudioPass.fh) / 2;
	}

	// ---- the picture ----

	/** Where an item is on the frame: middle (0..1), size in frame heights, degrees. */
	record Bound(Item item, double x, double y, double w, double h, double rot) {
	}

	static final List<Bound> BOUNDS = new ArrayList<>();
	/** The first and last picture of a recording's item: its side of a transition while the other one's world is loaded. */
	private static final Map<String, StudioPass.Picture[]> STILLS = new HashMap<>();
	private static final StudioPass.Picture[] SHOT = new StudioPass.Picture[1];
	private static StudioPass.Picture black;
	private static StudioPass.Picture white;
	/** Export: the other side's true picture for this very frame. */
	static StudioPass.Picture other;

	static double framePixels() {
		return ClientCompat.framebufferHeight() * StudioPass.fh;
	}

	private static void compose(double t) {
		BOUNDS.clear();
		StudioProject.Shot s = project.shot(t);
		Item live = wanted(s);
		boolean there = live != null && live.id.equals(liveId) && !waiting && !BROKEN.containsKey(live.media);
		if (there) {
			world(live, t);
		}
		if (there && !StudioExport.active()) {
			still(live, t);
		}
		if (s.transition()) {
			transition(s, live, t);
		} else if (s.a() == null || s.a().hidden) {
			black();
		} else if (s.a().kind != Kind.REWIND) {
			black();
			item(s.a(), t);
		} else if (BROKEN.containsKey(s.a().media)) {
			black();
		}
		look(s, t);
		for (Item i : project.overlays(t)) {
			if (there && StudioCut.drawn(i)) {
				continue;
			}
			if (i.kind == Kind.LOOK) {
				double[] v = lookValues(i.look, t - i.start);
				fade(v, Math.max(0, Math.min(1, Items.pose(i, t - i.start).alpha)));
				runLook(v, t);
			} else {
				item(i, t);
			}
		}
		if (Look.active(project.look, t)) {
			runLook(lookValues(project.look, t), t);
		}
	}

	/** Whether this moment of a recording is one that a transition keeps: 1 its first picture, 2 its last one. */
	private static int kept(Item i, double t) {
		List<Item> m = project.main();
		int n = m.indexOf(i);
		double before = n > 0 ? StudioProject.overlap(m.get(n - 1), i) : 0;
		double after = n >= 0 && n + 1 < m.size() ? StudioProject.overlap(i, m.get(n + 1)) : 0;
		return before > 0 && t - i.start <= before / 2 + 0.05 ? 1 : after > 0 && i.end() - t <= after / 2 + 0.05 ? 2 : 0;
	}

	private static void still(Item i, double t) {
		int k = kept(i, t);
		if (k > 0) {
			StudioPass.Picture[] p = STILLS.computeIfAbsent(i.id, x -> new StudioPass.Picture[2]);
			p[k - 1] = StudioPass.copyAll(p[k - 1]);
			if (p[k - 1] != null) {
				p[k - 1].pushed = StudioCamera.looking() && push() != null;
			}
		}
	}

	// What belongs to the world itself: its lights and shadows, then whoever is cut out of it.
	private static void world(Item live, double t) {
		if (!StudioCut.again) {
			StudioType.lights();
		}
		StudioCut.apply(live, t);
	}

	/** Export: the other side of a transition as it will be needed later. */
	static StudioPass.Picture tail(Item live, double t) {
		if (!StudioPass.begin()) {
			return StudioPass.copyAll(null);
		}
		frameRect();
		world(live, t);
		StudioPass.Picture p = StudioPass.copyAll(null);
		StudioPass.end();
		return p;
	}

	static double now() {
		return StudioExport.active() ? StudioExport.at() : time;
	}

	/** How a running transition moves the world's camera, see {@link Transition#CAMERA}; null = not at all. */
	static double[] push() {
		if (project == null || !StudioCamera.looking()) {
			return null;
		}
		StudioProject.Shot s = project.shot(now());
		if (!s.transition()) {
			return null;
		}
		Item live = wanted(s);
		return live == null || !live.id.equals(liveId) ? null : Transition.camera(s.b().trans.look.sample(s.mix()), live == s.b());
	}

	/** After the world was drawn, while its depth is still there. */
	public static void afterWorld() {
		guard("depth", Studio::depth);
	}

	private static void depth() {
		StudioPass.geo = null;
		if (project == null || !StudioWorld.here()) {
			return;
		}
		double t = now();
		Item live = wanted(project.shot(t));
		if (live == null || !live.id.equals(liveId) || !deep(live, t)) {
			return;
		}
		double[] g = StudioWorld.geometry(StudioCamera.subject(StudioCamera.target(live.clip), partial()));
		//? if <26.2 {
		boolean reversed = false;
		//?} else {
		/*boolean reversed = true;
		*///?}
		StudioPass.keepDepth(g, 0.05, StudioWorld.far(), reversed);
	}

	private static boolean deep(Item i, double t) {
		if (StudioType.lit() || StudioCut.needs(i, t)) {
			return true;
		}
		StudioProject.Shot s = project.shot(t);
		if (s.transition()) {
			return s.b().trans.look.deep();
		}
		int k = StudioExport.active() ? 0 : kept(i, t);
		List<Item> m = project.main();
		int n = m.indexOf(i);
		return k == 1 && i.trans.look.deep() || k == 2 && m.get(n + 1).trans.look.deep();
	}

	private static void transition(StudioProject.Shot s, Item live, double t) {
		Item a = s.a();
		Item b = s.b();
		double[] v = b.trans.look.sample(s.mix());
		StudioPass.Picture pa = null;
		StudioPass.Picture pb = null;
		StudioPass.Picture da = null;
		StudioPass.Picture db = null;
		double[] ga = null;
		double[] gb = null;
		boolean aLive = a == live;
		boolean bLive = b == live;
		// whether the camera itself makes the move; else the picture does
		boolean aMoves = aLive && StudioCamera.looking();
		boolean bMoves = bLive && StudioCamera.looking();
		if (aLive || bLive) {
			if (aLive) {
				da = StudioPass.DEPTH;
				ga = StudioPass.geo;
			} else {
				db = StudioPass.DEPTH;
				gb = StudioPass.geo;
			}
			Item o = aLive ? b : a;
			if (o.kind == Kind.REWIND) {
				StudioPass.Picture side = other;
				if (side == null) {
					StudioPass.Picture[] st = STILLS.get(o.id);
					side = st == null ? null : st[aLive ? 0 : 1];
				}
				if (side != null) {
					if (aLive) {
						pb = side;
						db = side.depth;
						gb = side.geo;
						bMoves = side == other || side.pushed;
					} else {
						pa = side;
						da = side.depth;
						ga = side.geo;
						aMoves = side == other || side.pushed;
					}
				}
			} else {
				SHOT[0] = StudioPass.copyFrame(SHOT[0]);
				black();
				item(o, t);
				// the world is the copy now, the other side is the frame
				if (aLive) {
					pa = SHOT[0];
				} else {
					pb = SHOT[0];
				}
			}
		} else {
			black();
			item(a, t);
			SHOT[0] = StudioPass.copyFrame(SHOT[0]);
			pa = SHOT[0];
			black();
			item(b, t);
		}
		if (!aMoves) {
			Transition.flat(v, false);
		}
		if (!bMoves) {
			Transition.flat(v, true);
		}
		StudioPass.transition(pa, pb, da, ga, db, gb, b.id.hashCode() % 997 + 1000, v);
	}

	private static void black() {
		flat(false);
	}

	/** The whole frame black or white. */
	static void flat(boolean bright) {
		StudioPass.Picture plain = bright ? white : black;
		if (plain == null) {
			plain = new StudioPass.Picture();
			BufferedImage i = new BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB);
			for (int k = 0; k < 16; k++) {
				i.setRGB(k % 4, k / 4, bright ? 0xFFFFFFFF : 0xFF000000);
			}
			plain.put(i, false);
			if (bright) {
				white = plain;
			} else {
				black = plain;
			}
		}
		StudioPass.Place p = new StudioPass.Place();
		p.w = aspect() + 0.01;
		p.h = 1.01;
		StudioPass.layer(plain, p, aspect());
	}

	static double[] lookValues(Anim a, double t) {
		double[] v = new double[Look.PARAMS.size()];
		for (int i = 0; i < v.length; i++) {
			v[i] = a.get(Look.PARAMS.get(i), t);
		}
		return v;
	}

	private static double[] between(double[] a, double[] b, double x) {
		double[] v = new double[a.length];
		for (int i = 0; i < v.length; i++) {
			v[i] = switch (Look.PARAMS.get(i).type()) {
				case COLOR -> Colors.mix((int) a[i], (int) b[i], x);
				case TOGGLE, CHOICE -> x < 0.5 ? a[i] : b[i];
				default -> a[i] + (b[i] - a[i]) * x;
			};
		}
		return v;
	}

	private static void fade(double[] v, double by) {
		if (by >= 0.999) {
			return;
		}
		for (int i = 0; i < v.length; i++) {
			Param p = Look.PARAMS.get(i);
			if (p.type() == Param.Type.NUMBER || p.type() == Param.Type.ANGLE) {
				v[i] = p.def() + (v[i] - p.def()) * by;
			}
		}
	}

	private static void look(StudioProject.Shot s, double t) {
		boolean a = s.a() != null && Look.active(s.a().look, t - s.a().start);
		boolean b = s.b() != null && Look.active(s.b().look, t - s.b().start);
		if (!a && !b) {
			return;
		}
		double[] v = lookValues(s.a().look, t - s.a().start);
		if (s.transition()) {
			v = between(v, lookValues(s.b().look, t - s.b().start), s.mix());
		}
		runLook(v, t);
	}

	private static void runLook(double[] v, double t) {
		double frame = Math.floor(t * project.fps + 1e-6);
		StudioPass.look(t, (frame * 7.13) % 997, framePixels() / 1080, v);
	}

	// ---- layers ----

	/** What is loaded for an item. */
	static final class Media implements AutoCloseable {
		final StudioPass.Picture picture = new StudioPass.Picture();
		String key;
		String source;
		volatile BufferedImage image;
		volatile boolean loading;
		volatile String problem;
		volatile ClipTools.Info info;
		VideoSource video;
		boolean videoExact;
		long shown = Long.MIN_VALUE;
		double w;
		double h;
		double ox;
		double oy;

		@Override
		public final void close() {
			picture.close();
			if (video != null) {
				video.close();
				video = null;
			}
			image = null;
		}
	}

	private static final Map<String, Media> MEDIA = new HashMap<>();

	/** Whether pictures or videos under the playhead are still being read. */
	static boolean loading(double t) {
		List<Item> all = new ArrayList<>(project.overlays(t));
		StudioProject.Shot s = project.shot(t);
		if (s.a() != null) {
			all.add(s.a());
		}
		if (s.b() != null) {
			all.add(s.b());
		}
		Item back = StudioCut.media(live(), t);
		if (back != null) {
			all.add(back);
		}
		for (Item i : all) {
			if (i.kind == Kind.IMAGE || i.kind == Kind.VIDEO) {
				Media m = MEDIA.get(i.id);
				if (m == null || m.loading || m.problem == null && m.picture.empty()) {
					return true;
				}
			}
		}
		return false;
	}

	/** After an export: the videos go back to their small preview size. */
	static void cleanMedia() {
		MEDIA.entrySet().removeIf(e -> {
			if (project != null && project.item(e.getKey().replace(StudioProject.BACK, "")) != null) {
				return false;
			}
			e.getValue().close();
			return true;
		});
	}

	private static Media mediaOf(Item i) {
		Media m = MEDIA.computeIfAbsent(i.id, k -> new Media());
		if (i.media != null && !i.media.equals(m.source)) {
			m.close();
			m.source = i.media;
			m.problem = null;
			m.info = null;
			m.shown = Long.MIN_VALUE;
			m.loading = true;
			Path f = media(i.media);
			boolean image = i.kind == Kind.IMAGE;
			Thread t = new Thread(() -> {
				try {
					if (!Files.exists(f)) {
						throw new java.io.FileNotFoundException("missing: " + f.getFileName());
					}
					if (image) {
						m.image = readImage(f);
					} else {
						Path ffmpeg = FfmpegTool.binary();
						if (ffmpeg == null) {
							throw new IllegalStateException("FFmpeg isn't ready yet");
						}
						m.info = ClipTools.probe(ffmpeg, f.toString());
						if (m.info == null || m.info.width() <= 0) {
							throw new IllegalStateException("not a video: " + f.getFileName());
						}
					}
				} catch (Throwable e) {
					m.problem = String.valueOf(e.getMessage());
				}
				m.loading = false;
			}, "Velo Studio media");
			t.setDaemon(true);
			t.start();
		}
		return m;
	}

	static BufferedImage readImage(Path f) throws Exception {
		BufferedImage img = javax.imageio.ImageIO.read(f.toFile());
		if (img == null) {
			// WebP and the like: FFmpeg reads what Java can't
			Path ffmpeg = FfmpegTool.binary();
			Path png = Files.createTempFile("velo-studio", ".png");
			try {
				if (ffmpeg != null) {
					new ProcessBuilder(ffmpeg.toString(), "-v", "error", "-nostdin", "-y", "-i", f.toString(), "-frames:v", "1", png.toString())
							.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start().waitFor();
					img = javax.imageio.ImageIO.read(png.toFile());
				}
			} finally {
				Files.deleteIfExists(png);
			}
			if (img == null) {
				throw new IllegalStateException("not a picture: " + f.getFileName());
			}
		}
		double s = Math.min(1, 4096.0 / Math.max(img.getWidth(), img.getHeight()));
		BufferedImage out = new BufferedImage(Math.max(1, (int) (img.getWidth() * s)), Math.max(1, (int) (img.getHeight() * s)), BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = out.createGraphics();
		g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);
		g.drawImage(img, 0, 0, out.getWidth(), out.getHeight(), null);
		g.dispose();
		return out;
	}

	static void item(Item i, double t) {
		double at = t - i.start;
		switch (i.kind) {
			case IMAGE -> {
				Media m = mediaOf(i);
				if (m.image != null && !m.source.equals(m.key)) {
					m.picture.put(m.image, false);
					m.key = m.source;
					m.w = m.image.getWidth();
					m.h = m.image.getHeight();
				}
				place(i, m, at);
			}
			case VIDEO -> {
				Media m = mediaOf(i);
				video(i, m, at);
				place(i, m, at);
			}
			case COLOR -> {
				Media m = MEDIA.computeIfAbsent(i.id, k -> new Media());
				int c1 = (int) i.prop("color", at) & 0xFFFFFF;
				int c2 = (int) i.prop("color2", at) & 0xFFFFFF;
				double angle = i.prop("color_angle", at);
				String key = c1 + "/" + c2 + "/" + Math.round(angle) + "/" + aspect();
				if (!key.equals(m.key)) {
					m.key = key;
					int h = 180;
					int w = (int) Math.max(2, Math.round(h * aspect()));
					BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
					Graphics2D g = img.createGraphics();
					double r = Math.toRadians(angle);
					double half = (Math.abs(Math.cos(r)) * w + Math.abs(Math.sin(r)) * h) / 2;
					double dx = Math.cos(r) * half;
					double dy = Math.sin(r) * half;
					g.setPaint(c1 == c2 ? new Color(c1) : new GradientPaint((float) (w / 2.0 - dx), (float) (h / 2.0 - dy), new Color(c1),
							(float) (w / 2.0 + dx), (float) (h / 2.0 + dy), new Color(c2)));
					g.fillRect(0, 0, w, h);
					g.dispose();
					m.picture.put(img, false);
					m.w = w;
					m.h = h;
				}
				place(i, m, at);
			}
			case TEXT -> text(i, at);
			default -> {
			}
		}
	}

	private static void video(Item i, Media m, double at) {
		ClipTools.Info info = m.info;
		if (info == null) {
			return;
		}
		boolean exact = StudioExport.active();
		if (m.video == null || m.videoExact != exact) {
			if (m.video != null) {
				m.video.close();
			}
			double max = exact ? Math.max(720, project.height * Math.max(1, i.prop("scale", at))) : 720;
			double s = Math.min(1, Math.min(max, 2160) / Math.max(1, info.height()));
			int w = Math.max(2, (int) Math.round(info.width() * s / 2) * 2);
			int h = Math.max(2, (int) Math.round(info.height() * s / 2) * 2);
			double fps = info.fps() > 1 ? Math.min(project.fps, info.fps()) : project.fps;
			m.video = new VideoSource(FfmpegTool.binary(), media(i.media).toString(), w, h, fps);
			m.videoExact = exact;
			m.shown = Long.MIN_VALUE;
			if (i.sourceLength <= 0) {
				i.sourceLength = info.seconds();
			}
		}
		byte[] rgba = m.video.frame(Items.source(i, at), exact);
		if (rgba != null && m.video.shown() != m.shown) {
			m.shown = m.video.shown();
			m.picture.put(rgba, m.video.width, m.video.height);
			m.w = m.video.width;
			m.h = m.video.height;
		}
	}

	private static StudioPass.Place base(Item i, double at) {
		StudioPass.Place p = new StudioPass.Place();
		p.x = 0.5 + i.prop("x", at);
		p.y = 0.5 + i.prop("y", at);
		p.rot = i.prop("rot", at);
		p.opacity = i.prop("opacity", at);
		p.blend = (int) i.prop("blend", at);
		p.bright = i.prop("bright", at);
		p.sat = i.prop("sat", at);
		p.flip = i.prop("flip", at) > 0.5;
		double tx = Math.toRadians(i.prop("tilt_x", at));
		double ty = Math.toRadians(i.prop("tilt_y", at));
		p.tiltX = Math.sin(tx) * 0.6;
		p.tiltY = Math.sin(ty) * 0.6;
		p.turnX = Math.max(0.01, Math.abs(Math.cos(tx)));
		p.turnY = Math.max(0.01, Math.abs(Math.cos(ty)));
		return p;
	}

	private static void place(Item i, Media m, double at) {
		if (m.picture.empty() || m.w <= 0 || m.h <= 0) {
			return;
		}
		double a = aspect();
		StudioPass.Place p = base(i, at);
		Items.Pose pose = Items.pose(i, at);
		boolean back = i.id.endsWith(StudioProject.BACK);
		double fit = a * m.h / m.w;
		// a background covers the frame, everything else fits into it
		double h = (back ? Math.max(1, fit) : Math.min(1, fit)) * i.prop("scale", at) * pose.scale;
		p.h = h;
		p.w = h * m.w / m.h;
		p.x += pose.dx / a;
		p.y += pose.dy;
		p.rot += pose.rot;
		p.opacity *= Math.max(0, Math.min(1, pose.alpha));
		p.blur = pose.blur * 0.05;
		p.radius = i.prop("radius", at);
		p.cropL = i.prop("crop_l", at);
		p.cropT = i.prop("crop_t", at);
		p.cropR = i.prop("crop_r", at);
		p.cropB = i.prop("crop_b", at);
		p.key = i.prop("key", at);
		p.keyColor = (int) i.prop("key_color", at);
		if (!back) {
			BOUNDS.add(new Bound(i, p.x, p.y, p.w, p.h, p.rot));
		}
		StudioPass.layer(m.picture, p, a);
	}

	private static void text(Item i, double at) {
		Media m = MEDIA.computeIfAbsent(i.id, k -> new Media());
		double a = aspect();
		double q = StudioExport.active() || view == null ? 1 : Math.min(1, view[3] / StudioPass.fh * 1.2);
		double frame = framePixels() * q;
		double scale = i.prop("scale", at);
		double size = i.prop("size", at);
		if (scale <= 0.002 || size <= 0) {
			return;
		}
		// sharp at every size without a new picture for every step of a zoom
		double step = Math.pow(1.3, Math.ceil(Math.log(scale) / Math.log(1.3) - 1e-6));
		step = Math.max(0.1, Math.min(6, step));
		double em = Math.max(2, size * frame * step);
		boolean whole = ("All".equals(i.inAnim.unit) && !i.inAnim.type || i.inAnim.none()) && ("All".equals(i.outAnim.unit) && !i.outAnim.type || i.outAnim.none())
				&& i.inAnim.blur == 0 && i.outAnim.blur == 0;
		StudioProject.InOut none = new StudioProject.InOut();
		StudioProject.InOut in = whole ? none : i.inAnim;
		StudioProject.InOut out = whole ? none : i.outAnim;
		TypeStyle style = i.text;
		Anim props = i.props;
		double local = at;
		double length = i.length;
		if (i.captions != null) {
			// every line of the subtitles is a text of its own: it comes, stays and goes in its own time
			var line = i.captions.at(project, i.start + at);
			if (line == null) {
				return;
			}
			local = i.start + at - line.from();
			length = line.to() - line.from();
			style = i.captions.style(i.text, line, i.start + at);
			props = new Anim();
			props.base.putAll(Items.values(i.props, at, TypeStyle.PARAMS));
		}
		boolean moving = TypeRaster.moving(style, props, in, out, local, length);
		String key = StudioProject.GSON.toJson(style) + Items.values(props, local, TypeStyle.PARAMS) + style.shown(props, local, length, time) + style.state() + Math.round(em * 8)
				+ (moving ? "@" + local + StudioProject.GSON.toJson(in) + StudioProject.GSON.toJson(out) : "");
		if (!key.equals(m.key)) {
			m.key = key;
			int maxW = (int) Math.min(8192, frame * a * 2.2);
			int maxH = (int) Math.min(8192, frame * 2.2);
			TypeRaster.Result r = TypeRaster.draw(style, props, in, out, local, length, time, em, maxW, maxH);
			if (r == null) {
				m.w = 0;
			} else {
				m.picture.put(r.image(), moving);
				m.w = r.image().getWidth();
				m.h = r.image().getHeight();
				m.ox = r.x();
				m.oy = r.y();
			}
		}
		if (m.w <= 0) {
			return;
		}
		Items.Pose pose = whole ? Items.pose(i.inAnim, i.outAnim, local, length, 0, 1) : new Items.Pose();
		StudioPass.Place p = base(i, at);
		double k = scale * pose.scale / step / frame;
		p.w = m.w * k;
		p.h = m.h * k;
		p.rot += pose.rot;
		p.opacity *= Math.max(0, Math.min(1, pose.alpha));
		double r = Math.toRadians(p.rot);
		double ox = m.ox * k * (p.flip ? -1 : 1);
		double oy = m.oy * k;
		double emH = size * scale;
		p.x += (pose.dx * emH + Math.cos(r) * ox - Math.sin(r) * oy) / a;
		p.y += pose.dy * emH + Math.sin(r) * ox + Math.cos(r) * oy;
		BOUNDS.add(new Bound(i, p.x, p.y, p.w, p.h, p.rot));
		StudioPass.layer(m.picture, p, a);
	}

	// ---- adding things ----

	private static final Pattern SEGMENT = Pattern.compile("\"config\":\\s*(\\d+),\\s*\"ticks\":\\s*(\\d+)");

	/** One item per clip of a recording (as cut in the old editor, if it was). */
	static List<Item> recordingItems(Path recording) throws Exception {
		List<Integer> ticks = new ArrayList<>();
		try (RewindReader r = new RewindReader(recording)) {
			Matcher m = SEGMENT.matcher(r.meta());
			while (m.find()) {
				ticks.add(Integer.parseInt(m.group(2)));
			}
		}
		RewindEdits edits = RewindEdits.load(recording, ticks.stream().mapToInt(x -> x).toArray());
		String n = recording.getFileName().toString();
		n = n.endsWith(".vrewind") ? n.substring(0, n.length() - 8) : n;
		List<Item> out = new ArrayList<>();
		for (RewindEdits.Clip c : edits.clips) {
			if (c.length < 2 || c.segment >= ticks.size()) {
				continue;
			}
			Item i = new Item();
			i.kind = Kind.REWIND;
			i.media = recording.toAbsolutePath().toString();
			i.clip = c;
			i.scene = new Scene();
			i.sourceLength = ticks.get(c.segment) / 20.0;
			i.name = edits.clips.size() > 1 ? n + " - " + c.name : n;
			i.length = ClipTime.of(i).seconds();
			out.add(i);
		}
		return out;
	}

	static final List<String> IMAGES = List.of("png", "jpg", "jpeg", "bmp", "webp");
	static final List<String> VIDEOS = List.of("mp4", "mov", "mkv", "webm", "avi", "m4v", "gif");
	static final List<String> SOUNDS = List.of("mp3", "wav", "ogg", "flac", "m4a", "aac", "opus");

	/** A picture or video behind the players of a recording. */
	static void background(Item to, Path f) {
		Kind k = kindOf(f);
		if (k != Kind.IMAGE && k != Kind.VIDEO) {
			say("Choose a picture or a video");
			return;
		}
		Item m = new Item();
		m.kind = k;
		m.media = f.toAbsolutePath().toString();
		String n = f.getFileName().toString();
		m.name = n.contains(".") ? n.substring(0, n.lastIndexOf('.')) : n;
		m.muted = true;
		if (to.cut == null) {
			to.cut = net.veloclient.velo.devbuild.rewind.studio.Cut.fresh();
		}
		to.cut.on = true;
		to.cut.back = net.veloclient.velo.devbuild.rewind.studio.Cut.MEDIA;
		to.cut.media = m;
		commit();
	}

	static Kind kindOf(Path f) {
		String n = f.getFileName().toString().toLowerCase(Locale.ROOT);
		String ext = n.substring(n.lastIndexOf('.') + 1);
		return ext.equals("vrewind") ? Kind.REWIND : IMAGES.contains(ext) ? Kind.IMAGE : VIDEOS.contains(ext) ? Kind.VIDEO : SOUNDS.contains(ext) ? Kind.AUDIO : null;
	}

	/**
	 * Puts a file into the project; reading its length happens in the background.
	 *
	 * @param onMain on the main track (at the playhead's nearest cut) instead of over it
	 */
	static void add(Path f, double t, boolean onMain, Consumer<Item> done) {
		Kind kind = kindOf(f);
		if (kind == null) {
			say("Can't use " + f.getFileName());
			return;
		}
		StudioProject p = project;
		MinecraftClient mc = MinecraftClient.getInstance();
		Thread th = new Thread(() -> {
			List<Item> items = new ArrayList<>();
			try {
				if (kind == Kind.REWIND) {
					items.addAll(recordingItems(f));
				} else {
					Item i = new Item();
					i.kind = kind;
					i.media = f.toAbsolutePath().toString();
					String n = f.getFileName().toString();
					i.name = n.contains(".") ? n.substring(0, n.lastIndexOf('.')) : n;
					if (kind != Kind.IMAGE) {
						Path ffmpeg = FfmpegTool.binary();
						if (ffmpeg == null) {
							throw new IllegalStateException("FFmpeg isn't ready yet");
						}
						double seconds = kind == Kind.AUDIO ? ClipTools.seconds(ffmpeg, f.toString()) : ClipTools.probe(ffmpeg, f.toString()).seconds();
						if (seconds <= 0 && kind != Kind.VIDEO) {
							throw new IllegalStateException("FFmpeg can't read it");
						}
						i.sourceLength = Math.max(0.1, seconds);
						i.length = i.sourceLength;
					}
					items.add(i);
				}
			} catch (Exception e) {
				LOG.warn("Rewind Studio: couldn't add {}", f, e);
				say("Couldn't add " + f.getFileName() + ": " + e.getMessage());
				return;
			}
			mc.execute(() -> {
				if (project != p && (project == null || file == null)) {
					return;
				}
				double at = t;
				for (Item i : items) {
					if (kind == Kind.AUDIO) {
						project.insertFree(i, at, -1);
					} else if (kind == Kind.REWIND || onMain) {
						project.insertMain(i, at);
						at = at < 0 ? at : i.end() + 0.001;
					} else {
						project.insertFree(i, at, 1);
					}
				}
				commit();
				if (done != null && !items.isEmpty()) {
					done.accept(items.get(0));
				}
			});
		}, "Velo Studio add");
		th.setDaemon(true);
		th.start();
	}

	static Item addTitle(double t, TypeStyle.Design design) {
		Item i = new Item();
		i.kind = Kind.TEXT;
		i.name = "Title";
		i.text = new TypeStyle();
		i.length = 3;
		if (design != null) {
			TypeStyle.apply(design, i.text, i.props);
		}
		i.inAnim = Items.moves().get("Fade").copy();
		i.outAnim = Items.moves().get("Fade").copy();
		project.insertFree(i, t, 1);
		commit();
		return i;
	}

	static Item addLook(double t, String name, Map<String, Double> preset) {
		Item i = new Item();
		i.kind = Kind.LOOK;
		i.name = name;
		i.length = 3;
		Look.apply(i.look, preset);
		project.insertFree(i, t, 1);
		commit();
		return i;
	}

	static Item addColor(double t, boolean onMain) {
		Item i = new Item();
		i.kind = Kind.COLOR;
		i.name = "Color";
		i.length = 3;
		if (onMain) {
			project.insertMain(i, t);
		} else {
			project.insertFree(i, t, 1);
		}
		commit();
		return i;
	}
}
//?}
