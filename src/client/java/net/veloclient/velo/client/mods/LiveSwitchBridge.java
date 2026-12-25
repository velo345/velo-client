package net.veloclient.velo.client.mods;

import net.fabricmc.loader.api.FabricLoader;
import net.veloclient.velo.VeloClient;

import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * LiveSwitch by urivo (preinstalled with Velo, turns mods on and off while the game runs). Velo only talks to its public
 * API ({@code dev.liveswitch.api}), and by reflection: the mod is not part of this repository, may be missing, and gets
 * its own updates. Anything unexpected - another API version, an exception - switches Velo's use of it off for the
 * session and the plain Mods page takes over. All calls on the render thread, except the mod list: LiveSwitch reads every
 * jar in the mods folder for it, so pages use the snapshot from {@link #refreshAsync}.
 */
public final class LiveSwitchBridge {

	private static final int API_VERSION = 1;

	/** Mods Velo itself works with: it decides things about them at start, so they only change from the launcher. */
	private static final Set<String> VELOS_OWN = Set.of("velo-client", "velo-addons", "sodium", "iris", "vulkanmod", "nvidium",
			"liveswitch", "distanthorizons", "essential", "essential-container", "essential-loader", "gnetum", "immediatelyfast", "ixeris");

	public static final String VELOS_REASON = "Velo works with this mod - switch it in the launcher while the game is closed.";

	/** {@code file}: read from another profile's mods folder, not part of the running game. */
	public record Entry(String id, String name, String version, String description, String state, boolean live, List<String> reasons,
			boolean library, List<String> dependencies, List<String> dependents, boolean file) {

		/** Whether it is on once everything pending has happened. */
		public boolean on() {
			return state.equals("ON") || state.equals("ON_AFTER_RESTART") || state.equals("LOCKED");
		}

		public boolean pending() {
			return state.equals("ON_AFTER_RESTART") || state.equals("OFF_AFTER_RESTART");
		}

		public boolean locked() {
			return state.equals("LOCKED") || !file && VELOS_OWN.contains(id);
		}
	}

	/** What switching would do. {@code mode}: LIVE or RESTART. */
	public record Preview(boolean possible, String mode, List<String> extra, List<String> problems, List<String> restartReasons) {
	}

	public record Result(boolean ok, String mode, List<String> errors) {
	}

	private static Class<?> apiClass;
	private static Object api;
	private static volatile boolean broken;
	private static boolean guarded;

	private LiveSwitchBridge() {
	}

	/** Whether Velo can use LiveSwitch right now. */
	public static boolean usable() {
		if (broken || !FabricLoader.getInstance().isModLoaded("liveswitch")) {
			return false;
		}
		if (api == null) {
			try {
				apiClass = Class.forName("dev.liveswitch.api.LiveSwitchApi");
				int version = apiClass.getField("API_VERSION").getInt(null);
				if (version != API_VERSION) {
					broken = true;
					VeloClient.LOGGER.info("[Velo] LiveSwitch speaks API {} (Velo knows {}): using its own screen", version, API_VERSION);
					return false;
				}
				api = apiClass.getMethod("get").invoke(null);
			} catch (Throwable t) {
				fail(t);
				return false;
			}
		}
		return true;
	}

	/** Asks LiveSwitch to leave the mods Velo depends on alone (also in its own screen and commands). */
	@SuppressWarnings("unchecked")
	public static void guard() {
		if (guarded || !usable()) {
			return;
		}
		guarded = true;
		try {
			Class<?> listener = Class.forName("dev.liveswitch.api.LiveSwitchEvents$BeforeSwitch");
			Object veto = java.lang.reflect.Proxy.newProxyInstance(listener.getClassLoader(), new Class<?>[] {listener}, (proxy, method, args) -> {
				switch (method.getName()) {
					case "check" -> {
						try {
							for (Object id : (List<?>) read(args[0], "modIds")) {
								if (VELOS_OWN.contains(String.valueOf(id))) {
									return VELOS_REASON;
								}
							}
						} catch (Throwable t) {
							VeloClient.LOGGER.warn("[Velo] Couldn't check a LiveSwitch request", t);
						}
						return null;
					}
					case "hashCode" -> {
						return System.identityHashCode(proxy);
					}
					case "equals" -> {
						return proxy == args[0];
					}
					default -> {
						return "Velo LiveSwitch guard";
					}
				}
			});
			Object event = Class.forName("dev.liveswitch.api.LiveSwitchEvents").getField("BEFORE_SWITCH").get(null);
			((net.fabricmc.fabric.api.event.Event<Object>) event).register(veto);
		} catch (Throwable t) {
			fail(t);
		}
	}

	public static boolean live() {
		return (Boolean) ask(false, "isLiveAvailable", new Class<?>[0]);
	}

	/** A scan right now, on this thread: it reads every jar, so only for something the player just clicked. */
	public static List<Entry> mods() {
		try {
			return read((List<?>) ask(List.of(), "mods", new Class<?>[0]));
		} catch (Throwable t) {
			fail(t);
			return List.of();
		}
	}

	// ---- the mod list, off the render thread ----

	private static volatile List<Entry> snapshot = List.of();
	private static volatile long snapshotAt;
	/** Counts switches: a snapshot scanned before the last one is out of date. */
	private static volatile int switches;
	private static volatile int scannedAt = -1;
	private static final java.util.concurrent.atomic.AtomicBoolean SCANNING = new java.util.concurrent.atomic.AtomicBoolean();
	private static final java.util.concurrent.ConcurrentLinkedQueue<Runnable> WAITING = new java.util.concurrent.ConcurrentLinkedQueue<>();

	/** The last scanned list; empty until the first scan is in (see {@link #scanned()}). */
	public static List<Entry> cached() {
		return snapshot;
	}

	public static boolean scanned() {
		return snapshotAt != 0;
	}

	/** Whether {@link #cached()} was scanned after the last switch. */
	public static boolean current() {
		return scannedAt == switches;
	}

	public static long age() {
		return System.currentTimeMillis() - snapshotAt;
	}

	/** Scans in the background; {@code done} runs on the render thread once a list is in (may be null). */
	public static void refreshAsync(Runnable done) {
		if (!usable()) {
			return;
		}
		if (done != null) {
			WAITING.add(done);
		}
		if (!SCANNING.compareAndSet(false, true)) {
			return;
		}
		Thread.ofVirtual().name("velo-liveswitch-scan").start(() -> {
			try {
				int before;
				do {
					before = switches;
					List<Entry> read = read((List<?>) apiClass.getMethod("mods").invoke(api));
					snapshot = read;
					scannedAt = before;
				} while (before != switches);
			} catch (Throwable t) {
				// not fail(): a clash with a switch running right now must not turn LiveSwitch off for the session
				VeloClient.LOGGER.warn("[Velo] Couldn't read LiveSwitch's mod list", t);
				scannedAt = switches;   // keep the old list; try again when it is old, not every frame
			} finally {
				snapshotAt = System.currentTimeMillis();
				SCANNING.set(false);
				net.minecraft.client.MinecraftClient.getInstance().execute(() -> {
					Runnable next;
					while ((next = WAITING.poll()) != null) {
						next.run();
					}
				});
			}
		});
	}

	private static List<Entry> read(List<?> statuses) throws ReflectiveOperationException {
		List<Entry> out = new ArrayList<>(statuses.size());
		for (Object s : statuses) {
			out.add(new Entry(text(s, "id"), text(s, "name"), text(s, "version"), text(s, "description"), String.valueOf(read(s, "state")),
					(Boolean) read(s, "live"), texts(s, "reasons"), (Boolean) read(s, "library"), texts(s, "dependencies"),
					texts(s, "dependents"), false));
		}
		return out;
	}

	public static Preview preview(boolean turnOn, String id) {
		try {
			Object p = ask(null, turnOn ? "previewTurnOn" : "previewTurnOff", new Class<?>[] {Collection.class}, List.of(id));
			if (p != null) {
				return new Preview((Boolean) read(p, "possible"), String.valueOf(read(p, "mode")), texts(p, "extra"), texts(p, "problems"),
						texts(p, "restartReasons"));
			}
		} catch (Throwable t) {
			fail(t);
		}
		return new Preview(false, "RESTART", List.of(), List.of("LiveSwitch didn't answer"), List.of());
	}

	public static Result turn(boolean on, Collection<String> ids) {
		try {
			switches++;
			Object r = ask(null, on ? "turnOn" : "turnOff", new Class<?>[] {Collection.class}, ids);
			if (r != null) {
				return new Result((Boolean) read(r, "ok"), String.valueOf(read(r, "mode")), texts(r, "errors"));
			}
		} catch (Throwable t) {
			fail(t);
		}
		return new Result(false, "RESTART", List.of("LiveSwitch didn't answer"));
	}

	public static List<String> profiles() {
		return strings(ask(List.of(), "profiles", new Class<?>[0]));
	}

	public static String activeProfile() {
		Object active = ask(Optional.empty(), "activeProfile", new Class<?>[0]);
		return active instanceof Optional<?> o ? o.map(String::valueOf).orElse(null) : null;
	}

	public static boolean saveProfile(String name) {
		return (Boolean) ask(false, "saveProfile", new Class<?>[] {String.class}, name);
	}

	public static boolean deleteProfile(String name) {
		return (Boolean) ask(false, "deleteProfile", new Class<?>[] {String.class}, name);
	}

	/** A line saying what applying the profile did. */
	public static String applyProfile(String name) {
		try {
			switches++;
			Object answer = ask(Optional.empty(), "applyProfile", new Class<?>[] {String.class}, name);
			if (answer instanceof Optional<?> o && o.isPresent()) {
				Object r = o.get();
				List<String> errors = texts(r, "errors");
				if (!errors.isEmpty()) {
					return errors.get(0);
				}
				int changed = texts(r, "turnedOff").size() + texts(r, "turnedOn").size();
				return changed == 0 ? name + " is already how the mods are" : name + ": " + changed + " mods switched"
						+ ((Boolean) read(r, "needsRestart") ? " - restart to finish" : "");
			}
		} catch (Throwable t) {
			fail(t);
		}
		return "That profile didn't apply";
	}

	/** A line saying what happened to the dropped jars. */
	public static String addJars(List<Path> jars) {
		try {
			switches++;
			Object r = ask(null, "addJars", new Class<?>[] {List.class}, jars);
			if (r != null) {
				List<String> errors = texts(r, "errors");
				List<String> loaded = texts(r, "loaded");
				List<String> later = texts(r, "afterRestart");
				if (!errors.isEmpty()) {
					return errors.get(0);
				}
				return (loaded.isEmpty() ? "" : "Loaded: " + String.join(", ", loaded) + "  ")
						+ (later.isEmpty() ? "" : "After a restart: " + String.join(", ", later));
			}
		} catch (Throwable t) {
			fail(t);
		}
		return "Those files couldn't be added";
	}

	private static Object ask(Object otherwise, String name, Class<?>[] types, Object... args) {
		if (!usable()) {
			return otherwise;
		}
		try {
			Object answer = apiClass.getMethod(name, types).invoke(api, args);
			return answer == null ? otherwise : answer;
		} catch (Throwable t) {
			fail(t);
			return otherwise;
		}
	}

	private static Object read(Object record, String accessor) throws ReflectiveOperationException {
		Method method = record.getClass().getMethod(accessor);
		return method.invoke(record);
	}

	private static String text(Object record, String accessor) throws ReflectiveOperationException {
		Object value = read(record, accessor);
		return value == null ? "" : value.toString();
	}

	private static List<String> texts(Object record, String accessor) throws ReflectiveOperationException {
		return strings(read(record, accessor));
	}

	private static List<String> strings(Object value) {
		if (!(value instanceof Collection<?> collection)) {
			return List.of();
		}
		List<String> out = new ArrayList<>(collection.size());
		collection.forEach(o -> out.add(String.valueOf(o)));
		return out;
	}

	private static void fail(Throwable t) {
		if (!broken) {
			broken = true;
			VeloClient.LOGGER.warn("[Velo] LiveSwitch didn't behave as expected - Velo leaves it alone for this session", t);
		}
	}
}
