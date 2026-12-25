package net.veloclient.velo.client.input;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import net.fabricmc.loader.api.FabricLoader;
import net.veloclient.velo.VeloClient;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the player types and clicks on, for the Controls screen's drawing: the keyboard's size and the mouse's shape,
 * guessed from the names (and on Linux the button list) the operating system gives its input devices, plus what the
 * player actually presses. A guess is never certain, so every part can be chosen by hand and the choice is remembered.
 * Reading the system's device list happens on its own thread; nothing is written to the system and nothing is sent
 * anywhere.
 */
public final class InputDevices {

	public enum Size {
		FULL("Full size"), TKL("TKL"), P75("75%"), P65("65%"), P60("60%");

		public final String label;

		Size(String label) {
			this.label = label;
		}
	}

	public enum MouseKind {
		PLAIN("3 buttons"), SYMMETRIC("Symmetric"), ERGONOMIC("Ergonomic"), MMO("MMO"), TRACKPAD("Trackpad");

		public final String label;

		MouseKind(String label) {
			this.label = label;
		}
	}

	/** One input device as the system describes it; {@code buttons} is 0 when the system doesn't say. */
	public record Device(boolean keyboard, boolean mouse, String name, String id, int buttons) {
	}

	/** What the scan found. Null fields mean "couldn't tell". */
	public record Detected(String keyboard, Size size, boolean laptop, String mouse, MouseKind kind, int buttons) {
		static final Detected NOTHING = new Detected(null, null, false, null, null, 0);
	}

	private static final long RESCAN_NANOS = TimeUnit.SECONDS.toNanos(20);

	private static volatile Detected detected = Detected.NOTHING;
	private static volatile boolean scanning;
	private static long scannedAt;

	// The player's own choices (null = Auto) and what they were seen to press.
	private static Size size;
	private static Boolean iso;
	private static MouseKind mouse;
	private static boolean numpadSeen;
	private static int highestButton;
	private static boolean loaded;

	private InputDevices() {
	}

	// ---- Reading ----

	public static Detected detected() {
		return detected;
	}

	public static boolean scanning() {
		return scanning;
	}

	public static Size chosenSize() {
		load();
		return size;
	}

	public static Boolean chosenIso() {
		load();
		return iso;
	}

	public static MouseKind chosenMouse() {
		load();
		return mouse;
	}

	/** The board to draw: the player's choice, else what was found (a pressed numpad key proves a full size one). */
	public static Size size() {
		load();
		if (size != null) {
			return size;
		}
		if (numpadSeen) {
			return Size.FULL;
		}
		Size found = detected.size();
		return found != null ? found : Size.FULL;
	}

	public static MouseKind mouseKind() {
		load();
		if (mouse != null) {
			return mouse;
		}
		MouseKind found = detected.kind();
		if (found == null) {
			return MouseKind.ERGONOMIC;
		}
		return found == MouseKind.PLAIN && highestButton >= 3 ? MouseKind.SYMMETRIC : found;
	}

	/** The highest mouse button (0 = left) the player has pressed on the Controls screen. */
	public static int highestButton() {
		load();
		return highestButton;
	}

	// ---- Choosing and observing ----

	public static void chooseSize(Size value) {
		load();
		size = value;
		save();
	}

	public static void chooseIso(Boolean value) {
		load();
		iso = value;
		save();
	}

	public static void chooseMouse(MouseKind value) {
		load();
		mouse = value;
		save();
	}

	public static void sawNumpad() {
		load();
		if (!numpadSeen) {
			numpadSeen = true;
			save();
		}
	}

	public static void sawButton(int button) {
		load();
		if (button > highestButton && button < 16) {
			highestButton = button;
			save();
		}
	}

	private static Path file() {
		return FabricLoader.getInstance().getConfigDir().resolve("velo-client").resolve("input-devices.json");
	}

	private static void load() {
		if (loaded) {
			return;
		}
		loaded = true;
		try {
			if (!Files.exists(file())) {
				return;
			}
			JsonObject o = new Gson().fromJson(Files.readString(file(), StandardCharsets.UTF_8), JsonObject.class);
			if (o == null) {
				return;
			}
			size = o.has("size") ? Size.valueOf(o.get("size").getAsString()) : null;
			iso = o.has("iso") ? o.get("iso").getAsBoolean() : null;
			mouse = o.has("mouse") ? MouseKind.valueOf(o.get("mouse").getAsString()) : null;
			numpadSeen = o.has("numpadSeen") && o.get("numpadSeen").getAsBoolean();
			highestButton = o.has("highestButton") ? o.get("highestButton").getAsInt() : 0;
		} catch (Exception ignored) {
			// unreadable: Auto
		}
	}

	private static void save() {
		try {
			JsonObject o = new JsonObject();
			if (size != null) {
				o.addProperty("size", size.name());
			}
			if (iso != null) {
				o.addProperty("iso", iso);
			}
			if (mouse != null) {
				o.addProperty("mouse", mouse.name());
			}
			o.addProperty("numpadSeen", numpadSeen);
			o.addProperty("highestButton", highestButton);
			Files.createDirectories(file().getParent());
			Files.writeString(file(), o.toString(), StandardCharsets.UTF_8);
		} catch (Exception ignored) {
			// not saved this time
		}
	}

	// ---- Scanning ----

	/** Looks at the system's devices again (in the background, at most every 20 seconds). */
	public static synchronized void refresh() {
		long now = System.nanoTime();
		if (scanning || scannedAt != 0 && now - scannedAt < RESCAN_NANOS) {
			return;
		}
		scanning = true;
		scannedAt = now;
		Thread thread = new Thread(() -> {
			try {
				detected = judge(scan());
			} catch (Exception e) {
				VeloClient.LOGGER.debug("[Input] could not list devices", e);
			} finally {
				scanning = false;
			}
		}, "velo-input-devices");
		thread.setDaemon(true);
		thread.setPriority(Thread.MIN_PRIORITY);
		thread.start();
	}

	private static List<Device> scan() throws Exception {
		String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
		if (os.contains("linux")) {
			return parseLinux(Files.readString(Path.of("/proc/bus/input/devices"), StandardCharsets.UTF_8));
		}
		if (os.contains("win")) {
			// Device Manager's own list; the name the USB device reports about itself is the useful one.
			String script = "$ErrorActionPreference='SilentlyContinue';[Console]::OutputEncoding=[Text.Encoding]::UTF8;"
					+ "Get-PnpDevice -PresentOnly -Class Keyboard,Mouse | ForEach-Object { $id=$_.InstanceId; $name=$_.FriendlyName;"
					+ "for($i=0;$i -lt 3;$i++){ $d=(Get-PnpDeviceProperty -InstanceId $id -KeyName DEVPKEY_Device_BusReportedDeviceDesc).Data;"
					+ "if($d -and $id -like 'USB*'){$name=$d;break}; $id=(Get-PnpDeviceProperty -InstanceId $id -KeyName DEVPKEY_Device_Parent).Data };"
					+ "\"$($_.Class)|$name\" }";
			return parseWindows(run("powershell.exe", "-NoProfile", "-NonInteractive", "-Command", script));
		}
		if (os.contains("mac")) {
			return parseMac(run("/usr/sbin/ioreg", "-r", "-c", "IOHIDDevice", "-l", "-w", "0"));
		}
		return List.of();
	}

	private static String run(String... command) throws Exception {
		Process process = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
		process.getOutputStream().close();
		Thread killer = new Thread(() -> {
			try {
				if (!process.waitFor(15, TimeUnit.SECONDS)) {
					process.destroyForcibly();
				}
			} catch (InterruptedException ignored) {
				process.destroyForcibly();
			}
		}, "velo-input-devices-timeout");
		killer.setDaemon(true);
		killer.start();
		StringBuilder out = new StringBuilder();
		try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
			for (String line = reader.readLine(); line != null && out.length() < 2_000_000; line = reader.readLine()) {
				out.append(line).append('\n');
			}
		}
		return out.toString();
	}

	private static final Pattern NAME = Pattern.compile("N: Name=\"(.*)\"");
	private static final Pattern IDS = Pattern.compile("Vendor=([0-9a-f]{4}) Product=([0-9a-f]{4})");

	static List<Device> parseLinux(String text) {
		List<Device> out = new ArrayList<>();
		for (String block : text.split("\n\n")) {
			Matcher name = NAME.matcher(block);
			if (!name.find() || block.contains("Sysfs=/devices/virtual/")) {
				continue;
			}
			Matcher ids = IDS.matcher(block);
			String id = ids.find() ? ids.group(1) + ":" + ids.group(2) : "";
			long[] keys = new long[0];
			String handlers = "";
			for (String line : block.split("\n")) {
				if (line.startsWith("B: KEY=")) {
					String[] words = line.substring(7).trim().split("\\s+");
					keys = new long[words.length];
					for (int i = 0; i < words.length; i++) {
						// printed most significant word first
						keys[words.length - 1 - i] = Long.parseUnsignedLong(words[i], 16);
					}
				} else if (line.startsWith("H: Handlers=")) {
					handlers = line.substring(12);
				}
			}
			// KEY_Q (16), KEY_P (25) and KEY_SPACE (57): a board you can type on, not a power button or hotkey strip.
			boolean keyboard = handlers.contains("kbd") && bit(keys, 16) && bit(keys, 25) && bit(keys, 57);
			String lower = name.group(1).toLowerCase(Locale.ROOT);
			boolean pad = lower.contains("touchpad") || lower.contains("trackpad");
			// BTN_LEFT (0x110) on a mouse handler
			boolean mouse = handlers.contains("mouse") && bit(keys, 0x110) || pad;
			int buttons = 0;
			for (int b = 0x110; b <= 0x117 && mouse && !pad; b++) {
				buttons += bit(keys, b) ? 1 : 0;
			}
			if (keyboard || mouse) {
				out.add(new Device(keyboard, mouse, name.group(1).trim(), id, buttons));
			}
		}
		return out;
	}

	private static boolean bit(long[] words, int bit) {
		return bit / 64 < words.length && (words[bit / 64] >>> (bit % 64) & 1) != 0;
	}

	static List<Device> parseWindows(String text) {
		List<Device> out = new ArrayList<>();
		for (String line : text.split("\n")) {
			int bar = line.indexOf('|');
			if (bar > 0 && bar < line.length() - 1) {
				boolean keyboard = line.startsWith("Keyboard");
				out.add(new Device(keyboard, !keyboard, line.substring(bar + 1).trim(), "", 0));
			}
		}
		return out;
	}

	private static final Pattern MAC_PRODUCT = Pattern.compile("\"Product\" = \"(.*)\"");
	private static final Pattern MAC_USAGE = Pattern.compile("\"PrimaryUsage\" = (\\d+)");
	private static final Pattern MAC_PAGE = Pattern.compile("\"PrimaryUsagePage\" = (\\d+)");

	static List<Device> parseMac(String text) {
		List<Device> out = new ArrayList<>();
		for (String block : text.split("\\+-o ")) {
			Matcher product = MAC_PRODUCT.matcher(block);
			Matcher usage = MAC_USAGE.matcher(block);
			Matcher page = MAC_PAGE.matcher(block);
			if (!product.find() || !usage.find() || !page.find() || !page.group(1).equals("1")) {
				continue;
			}
			String name = product.group(1);
			String lower = name.toLowerCase(Locale.ROOT);
			boolean keyboard = usage.group(1).equals("6");
			boolean pointer = usage.group(1).equals("2") || lower.contains("trackpad");
			if (keyboard || pointer) {
				out.add(new Device(keyboard && !lower.contains("trackpad"), pointer, name, "", 0));
			}
		}
		return out;
	}

	// ---- Judging ----

	/** Names that give a model away, first match wins. Sizes: what the maker sells under that name. */
	private static final Object[][] KEYBOARD_MODELS = {
			{"tkl|tenkeyless|\\b87\\b|\\b80%|g pro (x )?(mechanical )?(gaming )?keyboard|\\bk65\\b(?!.*mini)|keychron (k8|q3|c1)\\b|wooting one", Size.TKL},
			{"\\b60 ?(%|he)|\\b60\\b|huntsman mini|apex pro mini|one ?2 mini|anne pro|poker|ducky mini|sk61|gk61|keychron (k12|q4)\\b|g pro x 60", Size.P60},
			{"\\b65 ?(%|\\b)|keychron (k6|q2)\\b|k70 pro mini|k65 .*mini|blackwidow v3 mini|falchion", Size.P65},
			{"\\b75 ?(%|he|\\b)|keychron (k2|q1|v1)\\b|mx mechanical mini|blackwidow v4 75", Size.P75},
			{"g213|g413|g512|g513|g610|g710|g810|g815|g910|g915|k120|k270|k380|mk\\d{3}|\\bk55\\b|\\bk68\\b|\\bk70\\b|\\bk95\\b|\\bk100\\b|"
					+ "blackwidow|huntsman|ornata|cynosa|apex (3|5|7|pro)|wooting two|keychron (k5|k10|q6)\\b|mx keys(?! mini)", Size.FULL},
	};

	private static final Object[][] MOUSE_MODELS = {
			{"naga|g600\\b|scimitar|aerox 9|\\bmmo\\b", MouseKind.MMO},
			{"g502|g402|g403|g604|g703|g903|g9\\d\\d\\b|mx master|mx anywhere|deathadder|basilisk|cobra|rival|sensei ten|kain|vertical|\\bec\\d", MouseKind.ERGONOMIC},
			{"g pro|superlight|g ?30[345]|g203|g102|viper|orochi|ambidextrous|xlite|atlantis|model o|pulsefire|harpe", MouseKind.SYMMETRIC},
	};

	private static Object modelOf(Object[][] table, String name) {
		String lower = name.toLowerCase(Locale.ROOT);
		for (Object[] row : table) {
			if (Pattern.compile((String) row[0]).matcher(lower).find()) {
				return row[1];
			}
		}
		return null;
	}

	static Detected judge(List<Device> devices) {
		Device board = null;
		int boardScore = -1;
		Device pointer = null;
		int pointerScore = -1;
		for (Device device : devices) {
			String lower = device.name().toLowerCase(Locale.ROOT);
			if (device.keyboard()) {
				// Gaming mice and receivers also present a "keyboard" for their macro buttons: those rank last.
				boolean partOfMouse = lower.contains("mouse") || modelOf(MOUSE_MODELS, lower) != null
						|| devices.stream().anyMatch(d -> d.mouse() && !d.id().isEmpty() && d.id().equals(device.id()) && !lower.contains("keyboard"));
				int score = (partOfMouse ? 0 : 10) + (modelOf(KEYBOARD_MODELS, lower) != null ? 5 : 0) + (lower.contains("keyboard") ? 2 : 0)
						+ (isBuiltIn(lower) ? 0 : 1);
				if (score > boardScore) {
					board = device;
					boardScore = score;
				}
			}
			if (device.mouse()) {
				boolean pad = lower.contains("touchpad") || lower.contains("trackpad");
				int score = (pad ? 0 : 10) + (modelOf(MOUSE_MODELS, lower) != null ? 5 : 0) + (lower.contains("mouse") ? 2 : 0) + device.buttons();
				if (lower.contains("keyboard")) {
					score -= 8;   // a keyboard's media "mouse"
				}
				if (score > pointerScore) {
					pointer = device;
					pointerScore = score;
				}
			}
		}
		Size size = null;
		boolean laptop = false;
		if (board != null) {
			String lower = board.name().toLowerCase(Locale.ROOT);
			laptop = isBuiltIn(lower);
			size = (Size) modelOf(KEYBOARD_MODELS, lower);
		}
		MouseKind kind = null;
		if (pointer != null) {
			String lower = pointer.name().toLowerCase(Locale.ROOT);
			if (lower.contains("touchpad") || lower.contains("trackpad")) {
				kind = MouseKind.TRACKPAD;
			} else {
				kind = (MouseKind) modelOf(MOUSE_MODELS, lower);
				if (kind == null && pointer.buttons() > 0) {
					kind = pointer.buttons() <= 3 ? MouseKind.PLAIN : MouseKind.SYMMETRIC;
				}
			}
		}
		return new Detected(board == null ? null : tidy(board.name()), size, laptop, pointer == null ? null : tidy(pointer.name()), kind,
				pointer == null ? 0 : pointer.buttons());
	}

	private static boolean isBuiltIn(String lower) {
		return lower.contains("at translated") || lower.contains("internal keyboard") || lower.contains("laptop");
	}

	private static String tidy(String name) {
		if (name.toLowerCase(Locale.ROOT).startsWith("at translated")) {
			return "Built-in keyboard";
		}
		return name.replaceAll("(?i)\\b(Keyboard) Keyboard$", "$1").replaceAll("\\s+", " ").trim();
	}
}
