package net.veloclient.velo.client.modules.performance;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Vulkan by default on 26.2+ for machines that run it well. The game's own option keeps its three values; what changes is
 * what "Default" means: Vulkan first (instead of OpenGL), from the first start, when the machine has a dedicated card and
 * nothing needs OpenGL. "OpenGL" is the player's word and stays. A start or session on Vulkan that really crashes is
 * remembered ({@link net.veloclient.velo.client.util.VulkanState}) and the next start uses OpenGL; closing the window
 * is not a crash. The game itself used to turn "Default" into "OpenGL" for good after any start that didn't finish; that
 * is stopped ({@code VulkanDefaultStartMixin}) and, where its log line proves it happened, undone once.
 */
public final class AutoVulkan {

	private static final String KEY = "preferredGraphicsBackend:";
	/** Mods that need OpenGL on 26.2+ - with any of these "Default" stays OpenGL. */
	private static final List<String> GL_ONLY_MODS = List.of("iris", "oculus", "optifabric", "canvas", "immersive_portals",
			"vulkanmod", "nvidium", "voxy", "distanthorizons", "flashback", "replaymod", "rrls");
	private static final Pattern NVIDIA = Pattern.compile("geforce|rtx|gtx|quadro|tesla|nvidia (a|l|t)\\d");
	// "Radeon RX Vega 8/11" are integrated: only the real Vega cards count. Windows also writes "Radeon (TM) RX 480".
	private static final Pattern AMD = Pattern.compile("radeon( ?\\(tm\\))? (rx(?! ?vega)|pro|vii|r9)|vega (56|64|frontier)");
	private static final Pattern INTEL_ARC = Pattern.compile("arc(\\(tm\\))? (pro )?[ab]\\d{2,3}");
	/** What the game logs when it forces OpenGL on its own after a start that didn't finish. */
	private static final String FORCED_LINE = "forcing preferred graphics API to OpenGL";

	private AutoVulkan() {
	}

	/** True when this GPU name is a dedicated card with a good Vulkan driver. */
	public static boolean goodVulkanGpu(String name) {
		if (name == null) {
			return false;
		}
		String n = name.toLowerCase(Locale.ROOT);
		if (n.contains("llvmpipe") || n.contains("software") || n.contains("microsoft basic") || n.contains("swiftshader")) {
			return false;
		}
		return NVIDIA.matcher(n).find() || AMD.matcher(n).find() || INTEL_ARC.matcher(n).find();
	}

	private static String glOnlyModPresent() {
		var loader = net.fabricmc.loader.api.FabricLoader.getInstance();
		return GL_ONLY_MODS.stream().filter(loader::isModLoaded).filter(mod -> !mod.equals("iris") || !irisRunsOnVulkan())
				.findFirst().orElse(null);
	}

	/** Iris draws shader packs on Vulkan from 1.12.3 on (builds for 26.3 and later). */
	private static boolean irisRunsOnVulkan() {
		try {
			return net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer("iris").orElseThrow().getMetadata().getVersion()
					.compareTo(net.fabricmc.loader.api.Version.parse("1.12.3")) >= 0;
		} catch (Exception e) {
			return false;
		}
	}

	/** Called from client init, before Minecraft reads options.txt: once, gives back "Default" where the game forced OpenGL. */
	public static void beforeOptionsLoad() {
		//? if >=26.2 {
		/*Path game = net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir();
		Path done = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("velo-client").resolve("vulkan-default.txt");
		if (Files.exists(done)) {
			return;
		}
		try {
			Path options = game.resolve("options.txt");
			boolean openGl = Files.exists(options) && Files.readAllLines(options, StandardCharsets.UTF_8).stream()
					.anyMatch(l -> l.startsWith(KEY) && l.contains("opengl"));
			// graphics-api.txt is written by the launcher only when the player (or a fix they clicked) picks an API
			Path launcher = game.resolve("graphics-api.txt");
			boolean picked = Files.exists(launcher) && Files.readString(launcher, StandardCharsets.UTF_8).contains("opengl");
			if (openGl && !picked && forcedByGame(game.resolve("logs"))) {
				writeOptionsBackend("default");
				org.slf4j.LoggerFactory.getLogger("velo-vulkan").info("The game had forced OpenGL after an unfinished start: Graphics API is Default again");
			}
			Files.createDirectories(done.getParent());
			Files.writeString(done, "checked", StandardCharsets.UTF_8);
		} catch (IOException e) {
			org.slf4j.LoggerFactory.getLogger("velo-vulkan").warn("Couldn't check the Graphics API setting: {}", e.toString());
		}
		*///?}
	}

	/** Whether one of the last logs shows the game forcing OpenGL by itself. Only the start of each log is read. */
	static boolean forcedByGame(Path logs) {
		java.io.File[] files = logs.toFile().listFiles((dir, name) -> name.endsWith(".log") || name.endsWith(".log.gz"));
		if (files == null) {
			return false;
		}
		java.util.Arrays.sort(files, java.util.Comparator.comparingLong(java.io.File::lastModified).reversed());
		for (int i = 0; i < Math.min(files.length, 40); i++) {
			try (java.io.InputStream raw = Files.newInputStream(files[i].toPath());
					java.io.InputStream in = files[i].getName().endsWith(".gz") ? new java.util.zip.GZIPInputStream(raw) : raw) {
				if (new String(in.readNBytes(256 * 1024), StandardCharsets.UTF_8).contains(FORCED_LINE)) {
					return true;
				}
			} catch (IOException ignored) {
				// a broken log proves nothing
			}
		}
		return false;
	}

	//? if >=26.2 {
	/*private static net.veloclient.velo.client.util.VulkanState state;
	private static net.minecraft.client.PreferredGraphicsApi answer;
	private static boolean tracked;
	private static boolean marked;
	private static boolean automatic;
	private static int ticks;
	private static long sessionStart;

	// The one place the game asks which APIs to try (PreferredGraphicsApi#getBackendsToTry, before the window is made):
	// what to answer as. Decided once; the answer's own list is then asked for, which must not be changed again.
	public static synchronized net.minecraft.client.PreferredGraphicsApi order(net.minecraft.client.PreferredGraphicsApi wanted) {
		if (answer != null) {
			return null;
		}
		answer = wanted;
		try {
			answer = decide(wanted);
		} catch (Throwable t) {
			org.slf4j.LoggerFactory.getLogger("velo-vulkan").warn("Vulkan check failed", t);
			net.veloclient.velo.client.util.RendererStatus.openGl("error", t.toString());
		}
		return answer;
	}

	private static net.minecraft.client.PreferredGraphicsApi decide(net.minecraft.client.PreferredGraphicsApi wanted) {
		boolean byDefault = wanted == net.minecraft.client.PreferredGraphicsApi.DEFAULT;
		if (wanted == net.minecraft.client.PreferredGraphicsApi.OPENGL) {
			return keep(wanted, "chosen", "OpenGL is chosen under Graphics API");
		}
		if (byDefault) {
			if (Boolean.getBoolean("velo.noAutoVulkan")) {
				return keep(wanted, "property", "turned off with -Dvelo.noAutoVulkan");
			}
			if (System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac")) {
				return keep(wanted, "macos", "not on macOS");
			}
			String mod = glOnlyModPresent();
			if (mod != null) {
				return keep(wanted, "mod:" + mod, mod + " is installed (needs OpenGL)");
			}
		}
		state().choice(byDefault ? "default" : "vulkan");
		String failed = state().begin();
		if (failed != null) {
			return keep(net.minecraft.client.PreferredGraphicsApi.OPENGL, "failed", failed);
		}
		if (byDefault) {
			String[] why = probe();
			if (why != null) {
				return keep(wanted, why[0], why[1]);
			}
			automatic = true;
		}
		tracked = true;
		sessionStart = System.currentTimeMillis();
		// a waiting game (Instant Play) is closed by the launcher at will: nothing is noted until its window shows
		if (!net.veloclient.velo.client.util.ParkedGame.waiting()) {
			mark();
		}
		Runtime.getRuntime().addShutdownHook(new Thread(AutoVulkan::closed, "Velo Vulkan state"));
		return net.minecraft.client.PreferredGraphicsApi.VULKAN;
	}

	private static net.minecraft.client.PreferredGraphicsApi keep(net.minecraft.client.PreferredGraphicsApi api, String reason, String detail) {
		net.veloclient.velo.client.util.RendererStatus.openGl(reason, detail);
		return api;
	}

	// null when a dedicated card with a good driver is there, else {reason, detail}
	private static String[] probe() {
		try (org.lwjgl.system.MemoryStack stack = org.lwjgl.system.MemoryStack.stackPush()) {
			var app = org.lwjgl.vulkan.VkApplicationInfo.calloc(stack).sType$Default().apiVersion(org.lwjgl.vulkan.VK12.VK_API_VERSION_1_2);
			var info = org.lwjgl.vulkan.VkInstanceCreateInfo.calloc(stack).sType$Default().pApplicationInfo(app);
			var pointer = stack.mallocPointer(1);
			int result = org.lwjgl.vulkan.VK10.vkCreateInstance(info, null, pointer);
			if (result != org.lwjgl.vulkan.VK10.VK_SUCCESS) {
				return new String[] {"driver", "no Vulkan 1.2 driver (vkCreateInstance " + result + ")"};
			}
			var instance = new org.lwjgl.vulkan.VkInstance(pointer.get(0), info);
			try {
				var count = stack.mallocInt(1);
				org.lwjgl.vulkan.VK10.vkEnumeratePhysicalDevices(instance, count, null);
				if (count.get(0) == 0) {
					return new String[] {"driver", "no Vulkan graphics card"};
				}
				var devices = stack.mallocPointer(count.get(0));
				org.lwjgl.vulkan.VK10.vkEnumeratePhysicalDevices(instance, count, devices);
				StringBuilder seen = new StringBuilder();
				for (int i = 0; i < devices.capacity(); i++) {
					var props = org.lwjgl.vulkan.VkPhysicalDeviceProperties.malloc(stack);
					org.lwjgl.vulkan.VK10.vkGetPhysicalDeviceProperties(new org.lwjgl.vulkan.VkPhysicalDevice(devices.get(i), instance), props);
					String name = props.deviceNameString();
					if (props.deviceType() == org.lwjgl.vulkan.VK10.VK_PHYSICAL_DEVICE_TYPE_DISCRETE_GPU && goodVulkanGpu(name)
							&& !name.contains("(NVK")) {
						return null;
					}
					seen.append(seen.length() == 0 ? "" : ", ").append(name);
				}
				return new String[] {"gpu", "no dedicated card with a supported driver (" + seen + ")"};
			} finally {
				org.lwjgl.vulkan.VK10.vkDestroyInstance(instance, null);
			}
		} catch (Throwable t) {
			return new String[] {"driver", "Vulkan couldn't be asked: " + t};
		}
	}

	private static net.veloclient.velo.client.util.VulkanState state() {
		if (state == null) {
			var loader = net.fabricmc.loader.api.FabricLoader.getInstance();
			String build = loader.getModContainer("velo-client").map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse("?");
			state = new net.veloclient.velo.client.util.VulkanState(loader.getConfigDir().resolve(net.veloclient.velo.client.util.VulkanState.FILE),
					build, ProcessHandle.current().pid(),
					pid -> ProcessHandle.of(pid).map(p -> p.isAlive() && p.info().command().map(c -> c.contains("java")).orElse(true)).orElse(false),
					false, since -> newer(loader.getGameDir(), "hs_err_pid", since).length > 0);
		}
		return state;
	}

	private static java.io.File[] newer(Path folder, String prefix, long since) {
		java.io.File[] files = folder.toFile().listFiles(f -> f.getName().startsWith(prefix) && f.lastModified() >= since - 1000);
		return files == null ? new java.io.File[0] : files;
	}

	private static void mark() {
		marked = true;
		state().starting();
	}

	private static void tick() {
		if (!tracked || net.veloclient.velo.client.util.ParkedGame.waiting()) {
			return;
		}
		if (!marked) {
			mark();
		}
		if (ticks < 200 && ++ticks == 200) {
			state().drawing();
		}
	}

	// the game is going away: normally, or after it wrote a crash report. Only a report about Vulkan counts.
	private static synchronized void closed() {
		if (tracked && marked) {
			state().closed(true, vulkanCrashReport());
		}
	}

	private static boolean vulkanCrashReport() {
		Path reports = net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir().resolve("crash-reports");
		for (java.io.File report : newer(reports, "crash-", sessionStart)) {
			try {
				if (aboutVulkan(Files.readString(report.toPath(), StandardCharsets.UTF_8))) {
					return true;
				}
			} catch (IOException ignored) {
				// unreadable: no proof
			}
		}
		return false;
	}
	*///?}

	/** Whether a crash report's own error (not its system details, which always name the backend) is about Vulkan. */
	static boolean aboutVulkan(String report) {
		int details = report.indexOf("A detailed walkthrough");
		String error = details < 0 ? report : report.substring(0, details);
		return java.util.stream.Stream.of("VK_ERROR", "DEVICE_LOST", "blaze3d.vulkan", "backend.vulkan", "org.lwjgl.vulkan", "org.lwjgl.util.vma")
				.anyMatch(error::contains);
	}

	/** Called once the game is up (render device exists). */
	public static void onStarted() {
		//? if >=26.2 {
		/*try {
			var device = com.mojang.blaze3d.systems.RenderSystem.tryGetDevice();
			if (device == null) {
				return;
			}
			boolean onVulkan = "vulkan".equalsIgnoreCase(device.getDeviceInfo().backendName());
			if (onVulkan) {
				net.veloclient.velo.client.util.RendererStatus.vulkan();
				net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(client -> tick());
				net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents.CLIENT_STOPPING.register(client -> closed());
				if (automatic) {
					announce();
				}
			} else if (tracked) {
				// the game tried Vulkan and went on with OpenGL by itself: a failed start like any other
				if (!marked) {
					mark();
				}
				state().closed(false, true);
				tracked = false;
				net.veloclient.velo.client.util.RendererStatus.openGl("fallback", "the game couldn't start Vulkan and went on with OpenGL");
			} else if (net.veloclient.velo.client.util.RendererStatus.current().reason().equals("unsupported")) {
				net.veloclient.velo.client.util.RendererStatus.openGl("", "the game chose it");
			}
			irisHint(onVulkan);
		} catch (Throwable t) {
			org.slf4j.LoggerFactory.getLogger("velo-vulkan").warn("Auto Vulkan check failed", t);
		}
		*///?}
	}

	//? if >=26.2 {
	/*// told once per game folder, and not to players the old automatic switch had already told
	private static void announce() {
		Path config = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("velo-client");
		Path told = config.resolve("vulkan-announced.txt");
		if (Files.exists(told) || Files.exists(config.resolve("auto-vulkan.txt"))) {
			return;
		}
		try {
			Files.createDirectories(config);
			Files.writeString(told, "shown", StandardCharsets.UTF_8);
		} catch (IOException ignored) {
			return;
		}
		net.veloclient.velo.client.social.NotificationOverlay.show(new net.veloclient.velo.client.social.NotificationOverlay.Toast(null, null,
				"Running on Vulkan", "Your graphics card runs it well, for more FPS. You can switch to OpenGL in Video Settings.",
				9000, null, null, null));
	}
	*///?}

	//? if >=26.2 {
	/*private static boolean irisHintShown;

	// Vulkan picked by hand with Iris (or another OpenGL-only mod) in the profile: shader packs need OpenGL. Asked once per
	// game folder, on the first title screen - "Switch to OpenGL" sets it for the next start.
	private static void irisHint(boolean onVulkan) {
		if (!onVulkan || glOnlyModPresent() == null) {
			return;
		}
		Path marker = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("velo-client").resolve("iris-opengl-hint.txt");
		if (Files.exists(marker)) {
			return;
		}
		try {
			Files.createDirectories(marker.getParent());
			Files.writeString(marker, "shown", StandardCharsets.UTF_8);
		} catch (IOException ignored) {
			// worst case it's asked again
		}
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (irisHintShown || !(client.gui.screen() instanceof net.minecraft.client.gui.screens.TitleScreen title)) {
				return;
			}
			irisHintShown = true;
			client.gui.setScreen(new net.veloclient.velo.client.gui.VeloConfirmScreen(title, "Shaders need OpenGL",
					"You're running Minecraft on Vulkan, but Iris shader packs only work with OpenGL. Switch to OpenGL so your shaders "
							+ "work? (Applies from the next start - you can change it any time in Video Settings.)",
					"Keep Vulkan", "Switch to OpenGL", () -> {
						client.options.preferredGraphicsBackend().set(net.minecraft.client.PreferredGraphicsApi.OPENGL);
						client.options.save();
						org.slf4j.LoggerFactory.getLogger("velo-client").info("Iris hint: switched to OpenGL for the next start");
						net.veloclient.velo.client.social.NotificationOverlay.show(new net.veloclient.velo.client.social.NotificationOverlay.Toast(null, null,
								"OpenGL from the next start", "Restart Minecraft and your Iris shaders work.", 8000, null, null, null));
					}, 320, 170));
		});
	}
	*///?}

	/** Rewrites the backend line in options.txt directly (the game hasn't loaded it yet). */
	private static void writeOptionsBackend(String value) {
		Path file = net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir().resolve("options.txt");
		try {
			if (!Files.exists(file)) {
				return;
			}
			List<String> lines = new java.util.ArrayList<>(Files.readAllLines(file, StandardCharsets.UTF_8));
			for (int i = 0; i < lines.size(); i++) {
				if (lines.get(i).startsWith(KEY)) {
					lines.set(i, KEY + "\"" + value + "\"");
				}
			}
			Files.write(file, lines, StandardCharsets.UTF_8);
		} catch (IOException ignored) {
			// Left as is - the game's own fallback still applies.
		}
	}
}
