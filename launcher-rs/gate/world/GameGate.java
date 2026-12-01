package net.veloclient.launcher.sandbox;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import javafx.application.Platform;
import javafx.scene.SnapshotParameters;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.image.Image;
import javafx.scene.image.WritableImage;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.paint.Color;

import java.io.DataOutputStream;
import java.io.PrintStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Drives the real Java arcade with a script and prints the whole state after every tick; velo-world's gate_game
 * example does the same with the Rust port. Usage: GameGate script.txt outdir
 */
public class GameGate {
	static PrintStream out;
	static Path dir;

	// ------------------------------------------------------------------ reflection

	static Field field(Class<?> c, String name) throws Exception {
		for (Class<?> k = c; k != null; k = k.getSuperclass()) {
			try {
				Field f = k.getDeclaredField(name);
				f.setAccessible(true);
				return f;
			} catch (NoSuchFieldException e) {
				// look further up
			}
		}
		throw new NoSuchFieldException(c + "." + name);
	}

	static Object get(Object o, String name) throws Exception {
		return field(o.getClass(), name).get(o);
	}

	static void set(Object o, String name, Object v) throws Exception {
		field(o.getClass(), name).set(o, v);
	}

	static Object call(Object o, String name, Class<?>[] types, Object... args) throws Exception {
		for (Class<?> k = o.getClass(); k != null; k = k.getSuperclass()) {
			try {
				Method m = k.getDeclaredMethod(name, types);
				m.setAccessible(true);
				return m.invoke(o, args);
			} catch (NoSuchMethodException e) {
				// look further up
			}
		}
		throw new NoSuchMethodException(name);
	}

	// ------------------------------------------------------------------ formatting (src/gate_fmt.rs)

	static String d(double v) {
		return String.format("%016x", Double.doubleToLongBits(v));
	}

	static String d(Object o, String name) throws Exception {
		return d(((Number) get(o, name)).doubleValue());
	}

	static int b(boolean v) {
		return v ? 1 : 0;
	}

	static int b(Object o, String name) throws Exception {
		return b((Boolean) get(o, name));
	}

	static long fnv(String s) {
		long h = 0xcbf29ce484222325L;
		for (byte c : s.getBytes(java.nio.charset.StandardCharsets.UTF_8)) {
			h = (h ^ (c & 0xFF)) * 0x100000001b3L;
		}
		return h;
	}

	static String hex(long v) {
		return Long.toHexString(v);
	}

	static String rnd(Object splittable) throws Exception {
		return hex((Long) get(splittable, "seed")) + "," + hex((Long) get(splittable, "gamma"));
	}

	// ------------------------------------------------------------------ dump

	static void dump(Arcade a) throws Exception {
		MiniGame game = (MiniGame) get(a, "game");
		Object timer = get(a, "timerRunning");
		out.println("A time=" + d(a, "time") + " shown=" + b(a, "shown") + " playing=" + b(a, "playing") + " full=" + b(a, "fullscreen") + " game=" + game.id()
				+ " idle=" + d(a, "idleFor") + " settle=" + d(a, "settle") + " out=" + b(a, "toNothing") + " save=" + d(a, "saveDelay") + " timer=" + b((Boolean) timer));
		Object title = get(a, "transitionTitle");
		out.println("X at=" + d(a, "transition") + " nothing=" + b(a, "fromNothing") + " title=" + (title == null ? "-" : title) + " seed=" + get(a, "transitionSeed"));
		Backdrop backdrop = (Backdrop) get(a, "backdrop");
		Color accent = (Color) get(backdrop, "accent");
		ChipAudio audio = (ChipAudio) get(a, "audio");
		out.println("S shake=" + d(a, "shake") + " flash=" + d(a, "flash") + " rnd=" + rnd(get(a, "random")) + " track=" + get(audio, "track") + " trees="
				+ d(backdrop.trees) + " tint=" + d(accent.getRed()) + "," + d(accent.getGreen()) + "," + d(accent.getBlue()));
		List<?> particles = (List<?>) get(a, "particles");
		StringBuilder ps = new StringBuilder();
		for (Object p : particles) {
			Color c = (Color) get(p, "color");
			ps.append(d(p, "x")).append(' ').append(d(p, "y")).append(' ').append(d(p, "vx")).append(' ').append(d(p, "vy")).append(' ').append(d(p, "size")).append(' ')
					.append(d(p, "life")).append(' ').append(d(p, "gravity")).append(' ').append(d(c.getRed())).append(' ').append(d(c.getGreen())).append(' ')
					.append(d(c.getBlue())).append(' ').append(d(c.getOpacity())).append(';');
		}
		out.println("P " + particles.size() + " " + hex(fnv(ps.toString())));
		List<?> voices = (List<?>) get(audio, "voices");
		List<String> v = new ArrayList<>();
		synchronized (voices) {
			for (Object voice : voices) {
				v.add(((float[]) get(voice, "data")).length + ":" + d(voice, "step") + ":" + String.format("%08x", Float.floatToIntBits((Float) get(voice, "gain"))));
			}
			voices.clear();
		}
		out.println("V " + String.join(";", v));
		dumpWorld((WorldGame) get(a, "world"));
		dumpSnake((SnakeGame) get(a, "snake"));
		dumpBlocks((BlockfallGame) get(a, "blocks"));
		dumpSent();
	}

	static void dumpWorld(WorldGame w) throws Exception {
		World world = w.world;
		out.println("W seed=" + world.seed + " cleared=" + b(world.cleared[0]) + b(world.cleared[1]) + b(world.cleared[2]) + " level=" + w.level.id() + " p=" + d(w.px) + "," + d(w.py)
				+ " v=" + d(w, "vx") + "," + d(w, "vy") + " g=" + b(w, "onGround") + " f=" + get(w, "facing") + " walk=" + d(w, "walkPhase") + "," + d(w, "walkAmount") + " coyote="
				+ d(w, "coyote") + " jb=" + d(w, "jumpBuffer") + " keys=" + b(w, "jumpHeld") + b(w, "leftKey") + b(w, "rightKey") + b(w, "downKey") + " air=" + get(w, "airJumps")
				+ " step=" + d(w, "stepTimer"));
		out.println("H hp=" + w.health + "/" + w.maxHealth + " armor=" + w.armor + " inv=" + d(w, "invulnerable") + " since=" + d(w, "sinceHurt") + " regen=" + d(w, "regen") + " dead="
				+ d(w, "deadTimer") + " swing=" + d(w, "swing") + " turn=" + d(w, "turn") + " front=" + d(w, "front") + "," + d(w, "frontTarget") + " buffs=" + d(w, "speedBuff") + ","
				+ d(w, "strengthBuff") + " hazard=" + d(w, "hazardTimer") + " ret=" + d(w, "returnX") + "," + d(w, "returnY"));
		Object announcement = get(w, "announcement");
		out.println("C cam=" + d(w, "camX") + "," + d(w, "camY") + "," + b(w, "camReady") + " mouse=" + d(w, "mouseX") + "," + d(w, "mouseY") + "," + b(w, "mouseLeft") + b(w, "mouseRight")
				+ " mine=" + get(w, "mineX") + "," + get(w, "mineY") + "," + d(w, "mineProgress") + " cd=" + d(w, "useCooldown") + "," + d(w, "pushCooldown") + "," + d(w, "crateClock") + ","
				+ d(w, "attackCooldown") + " sel=" + w.selected + "," + d(w, "selectedShown") + " t=" + d(w, "t") + " save=" + d(w, "saveTimer") + " hint=" + b(w.hintSeen) + "," + d(w, "hintTimer")
				+ " announce=" + (announcement == null ? "-" : announcement) + "," + d(w, "announceTimer") + " ff=" + b(w.friendlyFire) + " track=" + get(w, "biomeTrack") + " motes="
				+ d(w, "moteClock") + " rnd=" + rnd(get(w, "random")));
		List<String> inv = new ArrayList<>();
		for (int i = 0; i < WorldGame.SLOTS; i++) {
			inv.add(w.ids[i] + "x" + w.counts[i]);
		}
		if (get(w, "coop") != null || (Boolean) get(w, "joined")) {
			List<String> remotes = new ArrayList<>();
			for (var e : ((Map<?, ?>) get(w, "remotes")).entrySet()) {
				Object r = e.getValue();
				remotes.add(e.getKey() + "|" + get(r, "name") + "|" + get(r, "level") + "|" + d(r, "x") + "," + d(r, "y") + "|" + d(r, "nx") + "," + d(r, "ny") + "|"
						+ get(r, "facing") + "|" + d(r, "walk") + "|" + d(r, "swing") + "|" + get(r, "held") + "|" + get(r, "armor") + "|" + b(r, "dead") + "|"
						+ d(r, "front") + "|" + d(r, "hurt"));
			}
			out.println("O " + get(w, "coopStatus") + " joined=" + b(w, "joined") + " ff=" + b(w, "friendlyFire") + " net=" + d(w, "netTimer") + " "
					+ String.join(";", remotes));
		}
		out.println("I " + String.join(";", inv));
		List<String> floaters = new ArrayList<>();
		for (Object f : (List<?>) get(w, "floaters")) {
			double[] s = (double[]) get(f, "state");
			floaters.add(get(f, "text") + "|" + get(f, "icon") + "|" + d(s[0]) + "," + d(s[1]) + "," + d(s[2]));
		}
		out.println("F " + String.join(";", floaters));
		List<?> motes = (List<?>) get(w, "motes");
		StringBuilder ms = new StringBuilder();
		for (Object m : motes) {
			ms.append(get(m, "kind")).append(' ').append(d(m, "x")).append(' ').append(d(m, "y")).append(' ').append(d(m, "vx")).append(' ').append(d(m, "vy")).append(' ')
					.append(d(m, "life")).append(' ').append(d(m, "max")).append(' ').append(d(m, "phase")).append(';');
		}
		out.println("M " + motes.size() + " " + hex(fnv(ms.toString())));
		List<String> pickups = new ArrayList<>();
		for (Object o : (List<?>) get(w, "pickups")) {
			WorldGame.Pickup p = (WorldGame.Pickup) o;
			pickups.add(p.pid + " " + p.level + " " + p.id + "x" + p.count + " " + d(p.x) + "," + d(p.y) + " " + d(p.vx) + "," + d(p.vy) + " " + d(p.age) + " " + d(p.wait));
		}
		out.println("K " + String.join(";", pickups));
		Map<?, ?> speech = (Map<?, ?>) get(w, "speech");
		List<String> q = new ArrayList<>();
		for (Object k : new java.util.TreeSet<>(speech.keySet())) {
			double[] s = (double[]) speech.get(k);
			q.add(k + ":" + d(s[0]) + "," + d(s[1]));
		}
		out.println("Q " + String.join(";", q));
		Map<?, ?> sims = (Map<?, ?>) get(w, "sims");
		Map<?, ?> liquids = (Map<?, ?>) get(w, "liquids");
		for (String id : new String[] {"world", "dungeon0", "dungeon1", "dungeon2"}) {
			Sim sim = (Sim) sims.get(id);
			if (sim != null) {
				dumpSim(id, sim);
			}
			Object lq = liquids.get(id);
			if (lq != null) {
				dumpLiquids(id, lq);
			}
			Level level = id.equals("world") ? world : w.dungeons[id.charAt(7) - '0'];
			if (level != null) {
				StringBuilder es = new StringBuilder();
				for (var e : level.edits.entrySet()) {
					es.append(e.getKey()).append('=').append(e.getValue()).append(';');
				}
				boolean beaten = level instanceof Dungeon dg && dg.bossDefeated;
				out.println("E " + id + " " + level.edits.size() + " " + hex(fnv(es.toString())) + " " + b(beaten));
			}
		}
	}

	static void dumpSim(String id, Sim s) throws Exception {
		Actors.Mob boss = s.boss;
		List<String> crumbles = new ArrayList<>();
		for (Object o : (List<?>) get(s, "crumbles")) {
			double[] c = (double[]) o;
			crumbles.add(d(c[0]) + "," + d(c[1]) + "," + d(c[2]) + "," + d(c[3]));
		}
		out.println("Z " + id + " next=" + get(s, "nextId") + " spawn=" + d(s, "spawnTimer") + " trap=" + d(s, "trapClock") + " boss=" + (boss == null ? "-" : boss.id) + " intro="
				+ b(s, "bossIntroduced") + " people=" + d(s, "peopleClock") + " clocks=" + d(s, "minionClock") + "," + d(s, "brazierClock") + "," + d(s, "crystalTimer") + " crumbles="
				+ String.join(";", crumbles) + " rnd=" + rnd(get(s, "random")));
		for (Actors.Mob m : s.mobs) {
			out.println(" m " + m.id + " " + m.kind + " " + d(m.x) + "," + d(m.y) + " " + d(m.vx) + "," + d(m.vy) + " " + m.hp + "/" + m.maxHp + " " + b(m.onGround) + " " + d(m.timer) + " "
					+ d(m.timer2) + " " + d(m.hurt) + " " + d(m.anim) + " f=" + m.facing + " ph=" + m.phase + " mv=" + m.move + "," + d(m.moveT) + " tele=" + d(m.tele) + " n=" + d(m.nx) + ","
					+ d(m.ny) + " life=" + d(m.life) + " home=" + d(m.home) + " vent=" + d(m.vent) + " th=" + d(m.timer2Home));
		}
		for (Actors.Proj p : s.projectiles) {
			out.println(" p " + p.kind + " " + d(p.x) + "," + d(p.y) + " " + d(p.vx) + "," + d(p.vy) + " " + d(p.gravity) + " " + d(p.life) + " " + p.damage + " " + b(p.hostile) + " "
					+ b(p.homing) + " " + d(p.age));
		}
	}

	@SuppressWarnings("unchecked")
	static void dumpLiquids(String id, Object lq) throws Exception {
		Map<Long, Float> amounts = (Map<Long, Float>) get(lq, "amounts");
		java.util.Deque<Long> water = (java.util.Deque<Long>) get(lq, "water");
		java.util.Deque<Long> lava = (java.util.Deque<Long>) get(lq, "lava");
		if (amounts.isEmpty() && water.isEmpty() && lava.isEmpty() && (Double) get(lq, "waterClock") == 0 && (Double) get(lq, "lavaClock") == 0) {
			return;
		}
		StringBuilder a = new StringBuilder();
		for (Long k : new java.util.TreeSet<>(amounts.keySet())) {
			a.append(k).append('=').append(String.format("%08x", Float.floatToIntBits(amounts.get(k)))).append(';');
		}
		StringBuilder ws = new StringBuilder();
		for (Long k : water) {
			ws.append(k).append(';');
		}
		StringBuilder ls = new StringBuilder();
		for (Long k : lava) {
			ls.append(k).append(';');
		}
		out.println("L " + id + " " + amounts.size() + " " + hex(fnv(a.toString())) + " water=" + water.size() + " " + hex(fnv(ws.toString())) + " lava=" + lava.size() + " "
				+ hex(fnv(ls.toString())) + " clocks=" + d(lq, "waterClock") + "," + d(lq, "lavaClock") + "," + d(lq, "scanClock"));
	}

	static String cells(Object list) {
		List<String> s = new ArrayList<>();
		for (Object o : (Iterable<?>) list) {
			int[] c = (int[]) o;
			s.add(c[0] + "," + c[1]);
		}
		return String.join(";", s);
	}

	static void dumpSnake(SnakeGame g) throws Exception {
		int[] food = (int[]) get(g, "food");
		out.println("N " + get(g, "cols") + "x" + get(g, "rows") + " d=" + get(g, "dx") + "," + get(g, "dy") + " timer=" + d(g, "timer") + " grow=" + get(g, "grow") + " food="
				+ (food == null ? "-" : food[0] + "," + food[1]) + " flags=" + b(g, "started") + b(g, "alive") + " dead=" + d(g, "deadFor") + " score=" + get(g, "score") + "," + get(g, "best")
				+ " t=" + d(g, "t") + " body=" + cells(get(g, "body")) + " prev=" + cells(get(g, "previous")) + " turns=" + cells(get(g, "turns")) + " rnd=" + rnd(get(g, "random")));
	}

	static void dumpBlocks(BlockfallGame g) throws Exception {
		int[][] board = (int[][]) get(g, "board");
		StringBuilder bs = new StringBuilder();
		for (int[] row : board) {
			for (int v : row) {
				bs.append(v).append(',');
			}
		}
		List<String> clearing = new ArrayList<>();
		for (Object o : (List<?>) get(g, "clearing")) {
			clearing.add(String.valueOf(o));
		}
		List<String> bag = new ArrayList<>();
		for (Object o : (List<?>) get(g, "bag")) {
			bag.add(String.valueOf(o));
		}
		int[][] piece = (int[][]) get(g, "cells");
		out.println("B type=" + get(g, "type") + "," + get(g, "next") + " at=" + get(g, "px") + "," + get(g, "py") + " fall=" + d(g, "fall") + " lock=" + d(g, "lock") + "," + get(g, "lockMoves")
				+ " keys=" + b(g, "left") + b(g, "right") + b(g, "down") + " repeat=" + d(g, "repeat") + " lines=" + get(g, "lines") + " score=" + get(g, "score") + "," + get(g, "best")
				+ " flags=" + b(g, "started") + b(g, "over") + " over=" + d(g, "overFor") + " clearing=" + String.join(";", clearing) + " " + d(g, "clearTimer") + " t=" + d(g, "t") + " head="
				+ get(g, "sinceHead") + " nuke=" + b(g, "nuke") + " bag=" + String.join(";", bag) + " cells=" + cells(java.util.Arrays.asList(piece)) + " board=" + hex(fnv(bs.toString())));
	}

	// ------------------------------------------------------------------ script

	static Arcade arcade;
	static WorldGame world;
	static long now;
	static String saved = "";

	/** `Arcade.save()` without touching the disk (the gate runs as a tour). */
	static String saveText() throws Exception {
		ChipAudio audio = (ChipAudio) get(arcade, "audio");
		JsonObject o = new JsonObject();
		o.addProperty("game", ((MiniGame) get(arcade, "game")).id());
		o.addProperty("music", audio.musicOn);
		o.addProperty("sounds", audio.sfxOn);
		o.addProperty("musicVolume", audio.musicVolume);
		o.addProperty("soundVolume", audio.sfxVolume);
		JsonObject w = new JsonObject();
		world.save(w);
		o.add("world", w);
		((MiniGame) get(arcade, "snake")).save(o);
		((MiniGame) get(arcade, "blocks")).save(o);
		return o.toString();
	}

	static void load(String text) throws Exception {
		JsonObject in = JsonParser.parseString(text).getAsJsonObject();
		if (in.has("world")) {
			world.load(in.getAsJsonObject("world"));
		}
		((MiniGame) get(arcade, "snake")).load(in);
		((MiniGame) get(arcade, "blocks")).load(in);
	}

	// ------------------------------------------------------------------ the whole arcade, menus included

	static javafx.scene.layout.StackPane shotRoot;

	/** Lays the arcade out in a scene, with pops and fades run out. */
	static void settle() throws Exception {
		Canvas canvas = (Canvas) get(arcade, "canvas");
		double w = canvas.getWidth();
		double h = canvas.getHeight();
		if (shotRoot == null) {
			for (String f : new String[] {"Geist-Regular", "Geist-Medium", "Geist-SemiBold", "Geist-Bold"}) {
				javafx.scene.text.Font.loadFont(GameGate.class.getResourceAsStream("/net/veloclient/launcher/fonts/" + f + ".ttf"), 12);
			}
			shotRoot = new javafx.scene.layout.StackPane(arcade);
			shotRoot.setStyle(net.veloclient.launcher.theme.ThemeTokens.style(net.veloclient.launcher.theme.LauncherThemePresets.VELO_DARK) + " "
					+ net.veloclient.launcher.theme.ThemeTokens.glass(24, 10, 16, net.veloclient.launcher.data.LauncherSettings.get().glassDarkness));
			new javafx.scene.Scene(shotRoot, w, h).getStylesheets()
					.add(GameGate.class.getResource("/net/veloclient/launcher/launcher.css").toExternalForm());
		}
		shotRoot.resize(w, h);
		shotRoot.applyCss();
		shotRoot.layout();
		// pops and fades have run out (transitions get no pulses while the script holds the UI thread)
		((javafx.scene.Node) get(arcade, "hudButtons")).setOpacity((Boolean) get(arcade, "playing") ? 1 : 0);
		for (String cardName : new String[] {"menuCard", "inventoryCard", "tradeFit"}) {
			Object card = get(arcade, cardName);
			if (card instanceof javafx.scene.Group g && !g.getChildren().isEmpty()) {
				card = g.getChildren().get(0);
			}
			if (card instanceof javafx.scene.Node n) {
				n.setOpacity(1);
				n.setScaleX(1);
				n.setScaleY(1);
			}
		}
		for (String layerName : new String[] {"menuLayer", "inventoryLayer", "tradeLayer"}) {
			if (get(arcade, layerName) instanceof javafx.scene.Node n) {
				n.setOpacity(1);
			}
		}
		shotRoot.applyCss();
		shotRoot.layout();
		// a click on a slider's track slides the thumb over with a timeline, which gets no pulses here: put it there
		for (javafx.scene.Node n : shotRoot.lookupAll(".slider")) {
			((javafx.scene.layout.Region) n).requestLayout();
		}
		shotRoot.layout();
	}

	static void shot(String name) throws Exception {
		settle();
		Canvas canvas = (Canvas) get(arcade, "canvas");
		double w = canvas.getWidth();
		double h = canvas.getHeight();
		SnapshotParameters p = new SnapshotParameters();
		p.setFill(Color.TRANSPARENT);
		p.setViewport(new javafx.geometry.Rectangle2D(0, 0, w, h));
		write(dir.resolve(name + ".java.argb"), arcade.snapshot(p, null));
	}

	// ------------------------------------------------------------------ real pointer events

	static Object sceneListener;

	/** What the window would deliver: JavaFX picks the node and runs the controls' own behaviour. */
	static void pointer(String kind, double x, double y, String button) throws Exception {
		settle();
		var scene = shotRoot.getScene();
		if (sceneListener == null) {
			var constructor = Class.forName("javafx.scene.Scene$ScenePeerListener").getDeclaredConstructor(javafx.scene.Scene.class);
			constructor.setAccessible(true);
			sceneListener = constructor.newInstance(scene);
		}
		var event = sceneListener.getClass().getDeclaredMethod("mouseEvent", javafx.event.EventType.class, double.class, double.class, double.class,
				double.class, MouseButton.class, boolean.class, boolean.class, boolean.class, boolean.class, boolean.class, boolean.class, boolean.class,
				boolean.class, boolean.class, boolean.class, boolean.class);
		event.setAccessible(true);
		var type = switch (kind) {
			case "moved" -> MouseEvent.MOUSE_MOVED;
			case "pressed" -> MouseEvent.MOUSE_PRESSED;
			case "released" -> MouseEvent.MOUSE_RELEASED;
			case "dragged" -> MouseEvent.MOUSE_DRAGGED;
			default -> throw new IllegalArgumentException(kind);
		};
		MouseButton b = switch (button) {
			case "primary" -> MouseButton.PRIMARY;
			case "secondary" -> MouseButton.SECONDARY;
			default -> MouseButton.NONE;
		};
		boolean down = kind.equals("pressed") || kind.equals("dragged");
		event.invoke(sceneListener, type, x, y, x, y, b, false, false, false, false, false, false, down && b == MouseButton.PRIMARY, false,
				down && b == MouseButton.SECONDARY, false, false);
	}

	// ------------------------------------------------------------------ co-op without the network

	static Object link;
	static final java.util.TreeMap<String, java.io.ByteArrayOutputStream> sent = new java.util.TreeMap<>();

	@SuppressWarnings("unchecked")
	static java.util.Queue<JsonObject> inbox() throws Exception {
		return (java.util.Queue<JsonObject>) get(link, "inbox");
	}

	static void social(String[] a) throws Exception {
		Class<?> social = Class.forName("net.veloclient.launcher.social.LauncherSocial");
		JsonObject party = null;
		Object state = null;
		if (!a[1].equals("-")) {
			party = new JsonObject();
			party.addProperty("leader", a[2]);
			var members = new com.google.gson.JsonArray();
			for (String uuid : a[4].split(",")) {
				JsonObject member = new JsonObject();
				member.addProperty("uuid", uuid);
				members.add(member);
				// party members' skins must not be looked up anywhere
				var cache = field(RemoteSkins.class, "CACHE");
				@SuppressWarnings("unchecked")
				Map<String, byte[][]> skins = (Map<String, byte[][]>) cache.get(null);
				skins.put(uuid.replace("-", ""), new byte[][] {new byte[0], {0}});
			}
			party.add("members", members);
			var s = new net.veloclient.launcher.social.LauncherSocial.State();
			s.me = new net.veloclient.launcher.social.LauncherSocial.Me();
			s.me.uuid = a[1];
			s.me.username = a[3];
			state = s;
		}
		field(social, "party").set(null, party);
		field(social, "state").set(null, state);
		field(social, "token").set(null, a[1].equals("-") ? null : "gate-token");
		set(world, "coopConnecting", true);
	}

	/** A real Coop object whose streams are in memory; then what the connect thread posts back to the UI thread. */
	static void coopLink(boolean host) throws Exception {
		var constructor = Class.forName("net.veloclient.launcher.sandbox.Coop").getDeclaredConstructor(boolean.class, String.class);
		constructor.setAccessible(true);
		link = constructor.newInstance(host, "gate-token");
		sent.clear();
		if (!host) {
			addPeer("host", "host");
		}
		set(world, "coopConnecting", false);
		set(world, "coop", link);
		if (host) {
			set(world, "coopStatus", "Hosting for your party");
		} else {
			JsonObject hello = new JsonObject();
			hello.addProperty("t", "hello");
			call(link, "send", new Class<?>[] {JsonObject.class}, hello);
			set(world, "coopStatus", "Joining the leader's world...");
		}
	}

	@SuppressWarnings("unchecked")
	static void addPeer(String id, String name) throws Exception {
		var out = sent.computeIfAbsent(id, k -> new java.io.ByteArrayOutputStream());
		java.net.Socket socket = new java.net.Socket() {
			@Override
			public java.io.OutputStream getOutputStream() {
				return out;
			}
		};
		var constructor = Class.forName("net.veloclient.launcher.sandbox.Coop$Peer").getDeclaredConstructor(String.class, String.class,
				java.net.Socket.class);
		constructor.setAccessible(true);
		((Map<String, Object>) get(link, "peers")).put(id, constructor.newInstance(id, name, socket));
	}

	static void dumpSent() {
		for (var e : sent.entrySet()) {
			for (String line : e.getValue().toString(java.nio.charset.StandardCharsets.UTF_8).split("\n")) {
				if (!line.isEmpty()) {
					out.println("N " + e.getKey() + " " + line);
				}
			}
			e.getValue().reset();
		}
	}

	/** Liquids use `new Random()`: give each level's flow a fixed one. */
	@SuppressWarnings("unchecked")
	static void pinLiquids() throws Exception {
		Map<String, Object> liquids = (Map<String, Object>) get(world, "liquids");
		var constructor = Liquids.class.getDeclaredConstructor();
		constructor.setAccessible(true);
		for (String id : new String[] {"world", "dungeon0", "dungeon1", "dungeon2"}) {
			Object lq = liquids.get(id);
			if (lq == null) {
				lq = constructor.newInstance();
				liquids.put(id, lq);
				set(lq, "random", new java.util.Random(5));
			}
		}
	}

	static void frame() throws Exception {
		now += 16_666_667L;
		Canvas canvas = (Canvas) get(arcade, "canvas");
		canvas.getGraphicsContext2D().clearRect(0, 0, canvas.getWidth(), canvas.getHeight());
		if ((Boolean) get(arcade, "timerRunning")) {
			try {
				call(arcade, "frame", new Class<?>[] {long.class}, now);
			} catch (java.lang.reflect.InvocationTargetException e) {
				// what the toolkit does with an exception in AnimationTimer.handle: report it and go on
				out.println("T " + e.getCause().getClass().getSimpleName());
				((GraphicsContext) canvas.getGraphicsContext2D()).setGlobalAlpha(1);
			}
		}
	}

	static void snapshot(String name) throws Exception {
		Canvas canvas = (Canvas) get(arcade, "canvas");
		SnapshotParameters p = new SnapshotParameters();
		p.setFill(Color.TRANSPARENT);
		WritableImage image = canvas.snapshot(p, null);
		write(dir.resolve(name + ".java.argb"), image);
	}

	static void write(Path file, Image image) throws Exception {
		int w = (int) image.getWidth();
		int h = (int) image.getHeight();
		try (DataOutputStream o = new DataOutputStream(new java.io.BufferedOutputStream(Files.newOutputStream(file)))) {
			o.writeInt(w);
			o.writeInt(h);
			for (int y = 0; y < h; y++) {
				for (int x = 0; x < w; x++) {
					o.writeInt(image.getPixelReader().getArgb(x, y));
				}
			}
		}
	}

	static MouseEvent mouse(String kind, double x, double y, String button) {
		var type = switch (kind) {
			case "pressed" -> MouseEvent.MOUSE_PRESSED;
			case "released" -> MouseEvent.MOUSE_RELEASED;
			case "dragged" -> MouseEvent.MOUSE_DRAGGED;
			case "exited" -> MouseEvent.MOUSE_EXITED;
			default -> MouseEvent.MOUSE_MOVED;
		};
		MouseButton b = switch (button) {
			case "primary" -> MouseButton.PRIMARY;
			case "secondary" -> MouseButton.SECONDARY;
			default -> MouseButton.NONE;
		};
		return new MouseEvent(type, x, y, x, y, b, 1, false, false, false, false, b == MouseButton.PRIMARY, false, b == MouseButton.SECONDARY, false, false, false, null);
	}

	static void run(String line) throws Exception {
		String[] a = line.trim().split(" ");
		if (a[0].isEmpty() || a[0].startsWith("#")) {
			return;
		}
		switch (a[0]) {
			case "size" -> {
				Canvas canvas = (Canvas) get(arcade, "canvas");
				canvas.setWidth(Double.parseDouble(a[1]));
				canvas.setHeight(Double.parseDouble(a[2]));
			}
			case "skin" -> arcade.setSkin(a[1].equals("-") ? null : Files.readAllBytes(Path.of(a[1])), Boolean.parseBoolean(a[2]));
			case "seed" -> {
				world.newWorld(Long.parseLong(a[1]));
				pinLiquids();
			}
			case "start" -> arcade.start();
			case "rest" -> arcade.rest();
			case "suspend" -> arcade.suspend();
			case "tick" -> {
				int n = Integer.parseInt(a[1]);
				for (int i = 0; i < n; i++) {
					frame();
					dump(arcade);
				}
			}
			case "skip" -> {
				int n = Integer.parseInt(a[1]);
				for (int i = 0; i < n; i++) {
					frame();
					ChipAudio audio = (ChipAudio) get(arcade, "audio");
					((List<?>) get(audio, "voices")).clear();
				}
				dump(arcade);
			}
			case "key" -> {
				KeyCode code = KeyCode.valueOf(a[1]);
				var type = a[2].equals("down") ? KeyEvent.KEY_PRESSED : KeyEvent.KEY_RELEASED;
				boolean ctrl = a.length > 3 && a[3].equals("ctrl");
				arcade.handleKey(new KeyEvent(type, "", "", code, false, ctrl, false, false));
			}
			case "mouse" -> call(arcade, "onMouse", new Class<?>[] {MouseEvent.class}, mouse(a[1], Double.parseDouble(a[2]), Double.parseDouble(a[3]), a[4]));
			case "scroll" -> {
				double dy = Double.parseDouble(a[1]);
				var e = new javafx.scene.input.ScrollEvent(javafx.scene.input.ScrollEvent.SCROLL, 0, 0, 0, 0, false, false, false, false, false, false, 0, dy, 0, dy,
						javafx.scene.input.ScrollEvent.HorizontalTextScrollUnits.NONE, 0, javafx.scene.input.ScrollEvent.VerticalTextScrollUnits.NONE, 0, 0, null);
				if ((Boolean) get(arcade, "playing") && call(arcade, "overlayOpen", new Class<?>[0]) == null) {
					call(arcade, "input", new Class<?>[0]);
					((MiniGame) get(arcade, "game")).scroll(e);
				}
			}
			case "tour" -> {
				try {
					arcade.tour(a[1]);
				} catch (java.util.ConcurrentModificationException e) {
					// the boss scenes' tourAdvance does not catch the one Sim.update can throw; the scene stays as it was
					out.println("T tour " + e.getClass().getSimpleName());
				}
				pinLiquids();
			}
			case "tp" -> {
				world.px = Double.parseDouble(a[1]);
				world.py = Double.parseDouble(a[2]);
				set(world, "camReady", false);
			}
			case "gate" -> {
				int i = Integer.parseInt(a[1]);
				world.px = world.world.gateX(i) + 2.5;
				world.py = world.world.gateY(i) + 1 - 1e-3;
				set(world, "camReady", false);
			}
			case "tile" -> world.level.set(Integer.parseInt(a[1]), Integer.parseInt(a[2]), Integer.parseInt(a[3]));
			case "give" -> world.give(Integer.parseInt(a[1]), Integer.parseInt(a[2]));
			case "cleared" -> world.world.setCleared(Integer.parseInt(a[1]), true);
			case "health" -> {
				world.maxHealth = Integer.parseInt(a[1]);
				world.health = world.maxHealth;
			}
			case "armor" -> world.armor = Integer.parseInt(a[1]);
			case "select" -> world.select(Integer.parseInt(a[1]));
			case "puzzle" -> {
				// stand next to the n-th piece of the current dungeon's riddle
				Dungeon dg = (Dungeon) world.level;
				int[] piece = dg.puzzle.get(Integer.parseInt(a[1]) % dg.puzzle.size());
				world.px = piece[0] + Double.parseDouble(a[2]);
				world.py = piece[1] + 1 - 1e-3;
				set(world, "camReady", false);
			}
			case "solve" -> {
				Dungeon dg = (Dungeon) world.level;
				for (int i = 0; i < dg.puzzle.size(); i++) {
					int[] p = dg.puzzle.get(i);
					switch (dg.riddle) {
						case LEVERS -> dg.set(p[0], p[1], Items.LEVER_ON);
						case RUNES -> dg.set(p[0], p[1], Items.RUNE_LIT);
						case KEYS -> dg.set(p[0], p[1], Items.AIR);
						case PLATES -> dg.set(p[0], p[1] - 1, Items.CRATE);
						case BRAZIERS -> dg.set(p[0], p[1], Items.BRAZIER_LIT);
						case GLYPHS -> dg.set(p[0], p[1], Items.GLYPH + dg.glyphTarget[i]);
					}
				}
			}
			case "arena" -> {
				Dungeon dg = (Dungeon) world.level;
				world.px = dg.bossX - Double.parseDouble(a[1]);
				world.py = dg.bossY;
				set(world, "camReady", false);
			}
			case "bosshit" -> {
				Map<?, ?> sims = (Map<?, ?>) get(world, "sims");
				Sim sim = (Sim) sims.get(world.level.id());
				if (sim != null && sim.boss != null) {
					int times = Integer.parseInt(a[2]);
					for (int i = 0; i < times && sim.boss != null; i++) {
						sim.hit(sim.boss, Integer.parseInt(a[1]), i % 2 == 0 ? 1 : -1, "local");
					}
				}
			}
			case "mobhit" -> {
				Map<?, ?> sims = (Map<?, ?>) get(world, "sims");
				Sim sim = (Sim) sims.get(world.level.id());
				if (sim != null) {
					for (Actors.Mob m : new ArrayList<>(sim.mobs)) {
						if (!m.boss()) {
							sim.hit(m, Integer.parseInt(a[1]), 1, "local");
						}
					}
				}
			}
			case "menu" -> call(arcade, "toggleMenu", new Class<?>[0]);
			case "inv" -> call(arcade, "toggleInventory", new Class<?>[0]);
			case "slot" -> call(arcade, "clickSlot", new Class<?>[] {int.class, boolean.class}, Integer.parseInt(a[1]), a[2].equals("1"));
			case "recipe" -> {
				if (!world.craft(Items.RECIPES.get(Integer.parseInt(a[1])))) {
					((ChipAudio) get(arcade, "audio")).play("turn");
				}
			}
			case "buy" -> {
				int i = Integer.parseInt(a[1]);
				if (i < world.shop.size()) {
					world.buy(world.shop.get(i));
				}
			}
			case "traderoom" -> {
				world.shop = world.trades();
			}
			case "switch" -> {
				MiniGame next = (MiniGame) get(arcade, a[1].equals("snake") ? "snake" : a[1].equals("blocks") ? "blocks" : "world");
				call(arcade, "switchTo", new Class<?>[] {MiniGame.class}, next);
			}
			case "save" -> {
				saved = saveText();
				out.println("J " + saved);
			}
			case "reload" -> {
				load(saved);
				pinLiquids();
			}
			case "writesave" -> Files.writeString(dir.resolve(a[1]), saveText());
			case "frame" -> {
				// one frame, then a picture of the canvas
				frame();
				dump(arcade);
				snapshot(a[1]);
			}
			case "social" -> social(a);
			case "coop" -> coopLink(a[1].equals("host"));
			case "peer" -> {
				addPeer(a[1], a[2]);
				JsonObject joined = new JsonObject();
				joined.addProperty("t", "_join");
				joined.addProperty("_from", a[1]);
				joined.addProperty("name", a[2]);
				inbox().add(joined);
			}
			case "left" -> {
				((Map<?, ?>) get(link, "peers")).remove(a[1]);
				JsonObject left = new JsonObject();
				left.addProperty("t", "_leave");
				left.addProperty("_from", a[1]);
				inbox().add(left);
			}
			case "recv" -> {
				JsonObject msg = JsonParser.parseString(line.split(" ", 3)[2]).getAsJsonObject();
				msg.addProperty("_from", a[1]);
				inbox().add(msg);
			}
			case "ff" -> call(world, "setFriendlyFire", new Class<?>[] {boolean.class}, a[1].equals("1"));
			case "noconnect" -> set(world, "coopConnecting", true);
			case "shot" -> {
				// one frame, then a picture of the whole arcade as the launcher shows it (canvas and menus)
				frame();
				dump(arcade);
				shot(a[1]);
			}
			case "pointer" -> pointer(a[1], Double.parseDouble(a[2]), Double.parseDouble(a[3]), a[4]);
			default -> throw new IllegalArgumentException(line);
		}
	}

	public static void main(String[] args) throws Exception {
		List<String> script = Files.readAllLines(Path.of(args[0]));
		dir = Path.of(args[1]);
		Files.createDirectories(dir);
		out = new PrintStream(new java.io.BufferedOutputStream(Files.newOutputStream(dir.resolve("java.txt")), 1 << 20), false, "UTF-8");
		CountDownLatch done = new CountDownLatch(1);
		int[] status = {0};
		Platform.startup(() -> {
			try {
				for (String f : new String[] {"Monocraft-Regular", "Monocraft-Bold"}) {
					javafx.scene.text.Font.loadFont(GameGate.class.getResourceAsStream("/net/veloclient/launcher/fonts/" + f + ".ttf"), 12);
				}
				var defaultGen = java.util.SplittableRandom.class.getDeclaredField("defaultGen");
				defaultGen.setAccessible(true);
				((AtomicLong) defaultGen.get(null)).set(0x5EEDL);
				var shuffle = java.util.Collections.class.getDeclaredField("r");
				shuffle.setAccessible(true);
				arcade = new Arcade(Color.web("#D7262D"), Color.web("#0C0A0A"), new Arcade.Host() {
					public void playingChanged(boolean p) {
					}

					public void fullscreenChanged(boolean f) {
					}

					public void openSettings() {
					}
				});
				shuffle.set(null, new java.util.Random(8));
				BlockfallGame blocks = (BlockfallGame) get(arcade, "blocks");
				set(blocks, "chance", new java.util.Random(6));
				set(blocks, "sinceHead", 0);
				call(blocks, "reset", new Class<?>[0]);
				// count as running, so no audio line is opened (the gate only watches which sounds start)
				set(get(arcade, "audio"), "running", true);
				world = (WorldGame) get(arcade, "world");
				for (String line : script) {
					try {
						run(line);
					} catch (Exception e) {
						out.println("script line failed: " + line);
						e.printStackTrace(out);
						status[0] = 1;
						break;
					}
				}
			} catch (Throwable t) {
				t.printStackTrace(out);
				status[0] = 1;
			}
			done.countDown();
		});
		done.await();
		out.close();
		System.exit(status[0]);
	}
}
