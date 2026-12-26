package net.veloclient.velo.client.report;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.veloclient.velo.client.util.ClientCompat;
import net.veloclient.velo.client.util.IrisPack;
import net.veloclient.velo.module.AbstractModule;
import net.veloclient.velo.module.Module;
import net.veloclient.velo.module.ModuleRegistry;
import net.veloclient.velo.profile.ModuleStateStore.ModuleSnapshot;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What happened this session, for bug reports: the last {@link #MAX} events (screens, worlds, window, options, Velo
 * modules and settings, GPU paths that gave up). In memory and, for after a crash, in a small file
 * ({@link SessionEventsFile}); sent only with a report. Watched once a tick with plain compares; something is noted only
 * when it changed.
 */
public final class SessionEvents {

	private static final int MAX = 200;
	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault());

	private static final class Event {
		final long at;
		final String key;
		final String from;
		String line;
		int count = 1;

		Event(long at, String key, String from, String line) {
			this.at = at;
			this.key = key;
			this.from = from;
			this.line = line;
		}
	}

	private static final ArrayDeque<Event> EVENTS = new ArrayDeque<>();
	private static final Map<String, String> GPU_FAILED = new ConcurrentHashMap<>();

	private SessionEvents() {
	}

	public static void register() {
		AbstractModule.toggleListener = SessionEvents::toggled;
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(client -> {
			try {
				tick(client);
			} catch (Throwable ignored) {
				// only a note for a report: never worth a crash
			}
		});
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents.CLIENT_STOPPING.register(client -> add(SessionEventsFile.CLOSED));
	}

	/** Notes something that happened. The same line twice in a row is counted, not repeated. */
	public static void add(String line) {
		put(null, null, line);
	}

	// key non-null: replaces the last event if that has the same key (a dragged slider is one event)
	private static void put(String key, String from, String line) {
		note(key, from, ReportScrubber.line(line, 240));
		SessionEventsFile.changed();
	}

	private static void note(String key, String from, String clean) {
		synchronized (EVENTS) {
			Event last = EVENTS.peekLast();
			if (last != null && key != null && key.equals(last.key)) {
				last.line = clean;
				return;
			}
			if (last != null && key == null && last.key == null && last.line.equals(clean)) {
				last.count++;
				return;
			}
			if (EVENTS.size() >= MAX) {
				EVENTS.removeFirst();
			}
			EVENTS.addLast(new Event(System.currentTimeMillis(), key, from, clean));
		}
	}

	/** The value before the run of changes the last event stands for, else {@code before}. */
	private static String from(String key, String before) {
		synchronized (EVENTS) {
			Event last = EVENTS.peekLast();
			return last != null && key.equals(last.key) && last.from != null ? last.from : before;
		}
	}

	static List<String> lines() {
		List<String> out = new ArrayList<>();
		synchronized (EVENTS) {
			for (Event e : EVENTS) {
				out.add(time(e.at) + " " + e.line + (e.count > 1 ? " (x" + e.count + ")" : ""));
			}
		}
		return out;
	}

	static String time(long at) {
		return TIME.format(Instant.ofEpochMilli(at));
	}

	// ---- watched once a tick

	private static volatile boolean started;
	private static Screen screen;
	private static volatile String screenName;
	private static long screenSince;
	private static Object world;
	private static int width;
	private static int height;
	private static boolean fullscreen;
	private static boolean focused;
	private static boolean reloading;
	private static long reloadSince;
	private static boolean shaders;
	private static String shaderPack;
	private static boolean onDisk;
	private static boolean veloShaders;
	private static boolean worldSeen;

	private static void tick(MinecraftClient client) {
		var window = client.getWindow();
		//? if <26.1 {
		boolean nowFocused = client.isWindowFocused();
		Object nowWorld = client.world;
		//?} else {
		/*boolean nowFocused = client.isWindowActive();
		Object nowWorld = client.level;
		*///?}
		int nowWidth = window.getWidth();
		int nowHeight = window.getHeight();
		//? if <26.3 {
		boolean nowFullscreen = window.isFullscreen();
		//?} else {
		/*boolean nowFullscreen = client.options.fullscreen().get();
		*///?}
		boolean nowShaders = IrisPack.inUse();
		boolean nowVelo = net.veloclient.velo.client.modules.rendering.VeloShadersModule.active();
		boolean nowReloading = ClientCompat.reloadingResources();
		if (!started) {
			width = nowWidth;
			height = nowHeight;
			fullscreen = nowFullscreen;
			focused = nowFocused;
			shaders = nowShaders;
			veloShaders = nowVelo;
			add("Game started, window " + width + "x" + height + (fullscreen ? " fullscreen" : "") + (shaders ? ", shader pack on" : ""));
			shaderPack = IrisPack.name();
			if (shaderPack != null) {
				add("Shader pack: " + packName(shaderPack));
			}
			started = true;
		}
		if (!onDisk && !net.veloclient.velo.client.util.ParkedGame.waiting()) { // a waiting game nobody sees leaves no file
			onDisk = true;
			SessionEventsFile.start("Minecraft " + BugReporter.version("minecraft") + ", Velo Client " + BugReporter.version("velo-client")
					+ ", " + net.veloclient.velo.client.util.GpuInfo.full());
		}
		if (nowWorld != world) {
			worldChanged(nowWorld);
		}
		Screen nowScreen = ClientCompat.currentScreen();
		if (nowScreen != screen) {
			screenChanged(nowScreen);
		}
		if (nowFullscreen != fullscreen) {
			fullscreen = nowFullscreen;
			add(fullscreen ? "Fullscreen on" : "Fullscreen off");
		}
		if (nowWidth != width || nowHeight != height) {
			String before = from("window", width + "x" + height);
			width = nowWidth;
			height = nowHeight;
			put("window", before, "Window " + before + " -> " + width + "x" + height);
		}
		if (nowFocused != focused) {
			focused = nowFocused;
			add(focused ? "Window focused" : "Window lost focus");
		}
		if (nowReloading != reloading) {
			reloading = nowReloading;
			if (reloading) {
				reloadSince = System.currentTimeMillis();
				add("Resource reload started");
			} else {
				add("Resource reload done (" + seconds(reloadSince) + ")");
			}
		}
		String nowPack = IrisPack.name();
		if (!Objects.equals(nowPack, shaderPack)) {
			String before = shaderPack;
			shaderPack = nowPack;
			add("Shader pack: " + packName(before) + " -> " + packName(nowPack));
		}
		if (nowShaders != shaders) {
			shaders = nowShaders;
			add(shaders ? "Shader pack drawing" : "Shader pack stopped drawing");
		}
		if (nowVelo != veloShaders) {
			veloShaders = nowVelo;
			add(veloShaders ? "Velo Shaders on" : "Velo Shaders off");
		}
	}

	static String packName(String name) {
		return name == null ? "none" : ReportScrubber.line(name, 80);
	}

	private static String seconds(long since) {
		return (System.currentTimeMillis() - since) / 100 / 10.0 + " s";
	}

	private static String joinedWhere;
	private static String joinedDimension;

	private static void worldChanged(Object now) {
		Object before = world;
		world = now;
		if (now == null) {
			add("Left the world");
			return;
		}
		worldSeen = true;
		String where = where();
		String dimension = String.valueOf(ClientCompat.dimensionId());
		if (before != null && where.equals(joinedWhere)) {
			add("Dimension " + joinedDimension + " -> " + dimension);
		} else {
			add((before == null ? "Joined: " : "Switched to: ") + where + ", " + dimension);
		}
		joinedWhere = where;
		joinedDimension = dimension;
	}

	/** Named like "Where" in the report. */
	private static String where() {
		String address = ClientCompat.currentServerAddress();
		return ClientCompat.isSingleplayer() ? "Singleplayer" : address != null ? "Server " + address : "unknown";
	}

	private static void screenChanged(Screen now) {
		if (screen != null) {
			put("screen " + screenSince, null, "Screen " + screenName + ", closed after " + seconds(screenSince));
		}
		screen = now;
		screenName = screenName(now);
		if (now != null) {
			// two screens in the same millisecond must not share a key
			screenSince = Math.max(System.currentTimeMillis(), screenSince + 1);
			put("screen " + screenSince, null, "Screen " + screenName + " opened");
		}
	}

	/**
	 * The class name. Before 26.1 vanilla's are obfuscated: the usual ones by their readable name, a container by its type,
	 * others by the translation key of their title (never the title itself: a server or player can have written that).
	 */
	static String screenName(Screen s) {
		if (s == null) {
			return "none";
		}
		String name = shortName(s.getClass().getName());
		//? if <26.1 {
		if (name.startsWith("class_")) {
			return s instanceof net.minecraft.client.gui.screen.TitleScreen ? "TitleScreen"
					: s instanceof net.minecraft.client.gui.screen.GameMenuScreen ? "GameMenuScreen"
					: s instanceof net.minecraft.client.gui.screen.ChatScreen ? "ChatScreen"
					: s instanceof net.minecraft.client.gui.screen.DeathScreen ? "DeathScreen"
					: s instanceof net.minecraft.client.gui.screen.DisconnectedScreen ? "DisconnectedScreen"
					: s instanceof net.minecraft.client.gui.screen.multiplayer.ConnectScreen ? "ConnectScreen"
					: s instanceof net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen ? "MultiplayerScreen"
					: s instanceof net.minecraft.client.gui.screen.world.LevelLoadingScreen ? "LevelLoadingScreen"
					: s instanceof net.minecraft.client.gui.screen.option.OptionsScreen ? "OptionsScreen"
					: s instanceof net.minecraft.client.gui.screen.option.VideoOptionsScreen ? "VideoOptionsScreen"
					: s instanceof net.minecraft.client.gui.screen.ingame.InventoryScreen ? "InventoryScreen"
					: s instanceof net.minecraft.client.gui.screen.ingame.CreativeInventoryScreen ? "CreativeInventoryScreen"
					: s instanceof net.minecraft.client.gui.screen.ingame.HandledScreen<?> container ? "container " + containerType(container, name)
					: titleKey(s) != null ? titleKey(s) + " (" + name + ")" : name;
		}
		//?}
		return name;
	}

	//? if <26.1 {
	private static String containerType(net.minecraft.client.gui.screen.ingame.HandledScreen<?> s, String name) {
		try {
			return String.valueOf(net.minecraft.registry.Registries.SCREEN_HANDLER.getId(s.getScreenHandler().getType()));
		} catch (RuntimeException e) {
			return name; // the few without a type say so with an exception
		}
	}

	/** Null when the title is no translation the game knows (a server may put any text where the key belongs). */
	private static String titleKey(Screen s) {
		return s.getTitle() != null && s.getTitle().getContent() instanceof net.minecraft.text.TranslatableTextContent t
				&& t.getKey().length() <= 80 && t.getKey().matches("[A-Za-z0-9_-]+(?:[.][A-Za-z0-9_-]+)+")
				&& net.minecraft.client.resource.language.I18n.hasTranslation(t.getKey()) ? t.getKey() : null;
	}
	//?}

	private static String shortName(String className) {
		return className.substring(className.lastIndexOf('.') + 1);
	}

	// ---- Velo modules and settings

	private static boolean applying;
	private static int appliedToggles;
	private static Map<String, ModuleSnapshot> settings;

	private static void toggled(String id, boolean on) {
		if (applying) {
			appliedToggles++;
			return;
		}
		add("Module " + id + (on ? " on" : " off"));
	}

	/** A whole profile is about to be applied: one event instead of one per module. Followed by {@link #profileApplied}. */
	public static void profileStarts() {
		applying = true;
		appliedToggles = 0;
	}

	/** {@code now}: every module as it is after that. */
	public static void profileApplied(Map<String, ModuleSnapshot> now) {
		applying = false;
		settings = now;
		add("Velo profile applied (" + appliedToggles + " modules switched)");
	}

	/** Every save of the settings: notes what is different from the last one. */
	public static void settingsSaved(Map<String, ModuleSnapshot> now) {
		Map<String, ModuleSnapshot> before = settings;
		settings = now;
		if (before == null) {
			return;
		}
		try {
			int noted = 0;
			for (Map.Entry<String, ModuleSnapshot> e : now.entrySet()) {
				ModuleSnapshot old = before.get(e.getKey());
				Module module = old == null || old.fields().equals(e.getValue().fields()) ? null : ModuleRegistry.get(e.getKey()).orElse(null);
				if (module == null) {
					continue;
				}
				for (Map.Entry<String, Object> field : e.getValue().fields().entrySet()) {
					Object was = old.fields().get(field.getKey());
					if (Objects.equals(was, field.getValue())) {
						continue;
					}
					if (++noted > 15) {
						add("(more settings changed)");
						return;
					}
					String name = e.getKey() + " / " + field.getKey();
					String value = SettingValues.show(module, field.getKey(), field.getValue());
					String first = value == null ? null : from(name, SettingValues.show(module, field.getKey(), was));
					put(name, first, "Setting " + name + (value == null ? " changed" : ": " + first + " -> " + value));
				}
			}
		} catch (Throwable ignored) {
			// a setting that can't be read is no reason to lose a save
		}
	}

	// ---- game options

	/** An option gets a new value (any thread); only the ones {@link GameOptionValues} knows are noted. */
	public static void optionSet(Object option, Object before, Object after) {
		if (!started || Objects.equals(before, after)) {
			return;
		}
		try {
			String name = GameOptionValues.name(option);
			if (name == null) {
				return;
			}
			String who = caller();
			String key = "option " + name + " " + who;
			String first = from(key, GameOptionValues.show(before));
			put(key, first, "Option " + name + ": " + first + " -> " + GameOptionValues.show(after) + ", by " + who);
		} catch (Throwable ignored) {
			// never in the way of the option itself
		}
	}

	/** The nearest class on the stack that isn't the game's: a Velo module, another mod - or else the screen the player is in. */
	private static String caller() {
		String own = SessionEvents.class.getName();
		String found = StackWalker.getInstance().walk(frames -> frames.map(StackWalker.StackFrame::getClassName)
				.filter(n -> !n.equals(own) && !n.startsWith("java.") && !n.startsWith("jdk.") && !n.startsWith("sun.")
						&& !n.startsWith("net.minecraft.") && !n.startsWith("com.mojang.") && !n.startsWith("org.lwjgl.")
						&& !n.startsWith("net.fabricmc.") && !n.startsWith("org.spongepowered.") && !n.startsWith("com.llamalad7."))
				.findFirst().orElse(null));
		// a launcher's own main class sits at the bottom of every stack
		if (found != null && !found.toLowerCase(java.util.Locale.ROOT).contains("launch")) {
			String name = shortName(found);
			int inner = name.indexOf('$');
			return inner > 0 ? name.substring(0, inner) : name;
		}
		return screen != null ? "the player in " + screenName : "Minecraft";
	}

	// ---- GPU paths

	/** One of Velo's GPU paths switched itself off for this session. */
	public static void gpuFailed(String path, Throwable t) {
		try {
			String reason = "unknown";
			if (t != null) {
				StackTraceElement[] stack = t.getStackTrace();
				reason = t.getClass().getSimpleName() + (t.getMessage() == null ? "" : ": " + ReportScrubber.line(t.getMessage(), 140))
						+ (stack.length == 0 ? "" : " at " + shortName(stack[0].getClassName()) + "." + stack[0].getMethodName() + ":" + stack[0].getLineNumber());
			}
			GPU_FAILED.put(path, reason);
			add("GPU path failed: " + path + " - " + reason);
		} catch (Throwable ignored) {
			// the path's own fallback goes on
		}
	}

	static String gpuFailure(String path) {
		return GPU_FAILED.get(path);
	}

	/** Whether a world was entered this session (before that the GPU paths have no state yet). */
	static boolean worldSeen() {
		return worldSeen;
	}

	// ---- position corrections

	private static final long[] CORRECTIONS = new long[64];
	private static int corrections;

	/** The server put the player somewhere (teleport, "moved wrongly"). Network thread. */
	public static void positionCorrected() {
		synchronized (CORRECTIONS) {
			CORRECTIONS[corrections++ & 63] = System.currentTimeMillis();
		}
	}

	static String corrections() {
		synchronized (CORRECTIONS) {
			if (corrections == 0) {
				return "none this session";
			}
			long now = System.currentTimeMillis();
			int recent = 0;
			for (long at : CORRECTIONS) {
				if (at != 0 && now - at <= 10_000) {
					recent++;
				}
			}
			long last = CORRECTIONS[(corrections - 1) & 63];
			return "last at " + time(last) + " (" + (now - last) / 1000 + " s ago), " + recent + (recent == 64 ? "+" : "") + " in the last 10 s, "
					+ corrections + " this session";
		}
	}
}
