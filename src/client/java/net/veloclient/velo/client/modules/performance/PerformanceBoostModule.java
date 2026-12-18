package net.veloclient.velo.client.modules.performance;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.CloudRenderMode;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.option.GraphicsMode;
//? if <1.21.2 {
/*// (no inactivity FPS limit before 1.21.2)
*///?} else {
import net.minecraft.client.option.InactivityFpsLimit;
//?}
import net.minecraft.particle.ParticlesMode;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.veloclient.velo.module.AbstractModule;
import net.veloclient.velo.module.ConfigField;
import net.veloclient.velo.module.Configurable;
import net.veloclient.velo.module.ModuleCategory;
import net.veloclient.velo.module.SafetyTag;

import java.util.List;

/**
 * Presets plus individually-tunable video settings for FPS, replacing the
 * old single-preset "Performance Mode". The granular sliders/toggles below
 * the preset picker are live views straight onto vanilla's own options -
 * always editable, not gated behind this module's own enable switch - so
 * picking "Max FPS" and then nudging just the view distance back up
 * doesn't require re-toggling anything.
 *
 * <p>A few things worth being upfront about, since some of what's marketed
 * for other clients as distinct named features aren't independently
 * controllable through anything Minecraft actually exposes:
 * <ul>
 *   <li><b>Turbo Entities</b> maps to vanilla's own entity distance scaling -
 *       a real, working lever.</li>
 *   <li><b>Smart culling/occlusion</b> - vanilla already does frustum/chunk
 *       visibility culling itself; there's no further public hook to extend
 *       it (that's what dedicated rendering-engine mods like Sodium rewrite
 *       from scratch), so this doesn't add a separate toggle that would just
 *       do nothing.</li>
 *   <li><b>Animate only visible textures</b> - no vanilla API exposes
 *       per-texture visibility for animation; not implemented rather than
 *       faked.</li>
 *   <li><b>HUD Caching</b> is real and implemented here (see
 *       {@link #hudCachingEnabled}) - it throttles this mod's own expensive
 *       per-frame overlay work (e.g. counting every loaded entity) to about
 *       20 times/second instead of every frame.</li>
 *   <li><b>Dynamic FPS/unfocused capping</b> maps to vanilla's real
 *       inactivity FPS limiter.</li>
 *   <li><b>Memory allocation</b> is a JVM heap size (-Xmx), fixed at launch -
 *       nothing running inside the game can change it live, so it belongs in
 *       the launcher, not here.</li>
 *   <li><b>"Poly Patcher"</b> is another client's own closed-source internal
 *       system - not something that can be integrated.</li>
 *   <li><b>Max FPS preset</b> additionally turns off the options that cost the most frame time
 *       for the least visual difference: smooth lighting, cutout ("fancy") leaves - opaque leaves
 *       are the single biggest win in forests - improved transparency, chunk fade-in, texture
 *       filtering, menu blur, and a shorter weather radius.</li>
 *   <li><b>Adaptive Render Distance</b> watches real FPS and steps the view distance down one
 *       chunk at a time while it stays under the target (and back up to your own setting once
 *       there's headroom), so a heavy area costs chunks instead of frame drops.</li>
 * </ul>
 */
public final class PerformanceBoostModule extends AbstractModule implements Configurable,
		net.veloclient.velo.client.gui.window.ModuleDashboard {

	/**
	 * Read by other modules to throttle expensive per-frame work (e.g. counting every loaded
	 * entity) to ~20Hz instead of every frame. Defaults on: this module itself defaults to
	 * enabled, and a throttle that only engages when someone happens to also flip the "HUD
	 * Caching" toggle otherwise silently never fires for the common case, defeating the point of
	 * shipping it in the first place.
	 */
	public static volatile boolean hudCachingEnabled = true;
	/** See {@link DecoupledPresent}: render as fast as the GPU allows, show the newest frame the display can take. */
	public static volatile boolean decoupledPresent = true;
	/**
	 * Turbo Block Entities: share of each block entity renderer's normal view distance (chests, signs, banners, heads,
	 * shulkers...) that is still drawn; 1 = vanilla. Read by TurboBlockEntitiesMixin.
	 */
	public static volatile double turboBlockEntities = 1.0;

	/**
	 * Velo's own draw-path fixes for work vanilla repeats every frame: skipping GUI layers that
	 * can't overlap a new element, and on Vulkan re-pushing only the descriptor bindings that
	 * changed between draws and dropping redundant vertex/index buffer binds. Same pixels, less
	 * render-thread time. Read by the GuiLayer* and VulkanDrawState mixins.
	 */
	public static volatile boolean fastDrawPath = true;
	// 26.4's Vulkan backend allocates a descriptor set per draw instead of pushing descriptors: the partial push has nothing to patch
	//? if >=26.4 {
	/*public static final boolean NO_PUSH_DESCRIPTORS = true;
	*///?} else {
	public static final boolean NO_PUSH_DESCRIPTORS = false;
	//?}
	/** Velo Turbo master switch (for A/B runs: -Dvelo.renderProfileAB=turbo flips it); each part also has its own. */
	public static volatile boolean turbo = !Boolean.getBoolean("velo.turboOff");
	/** Velo Turbo: skip particles in chunk sections Sodium culled (behind walls, underground). */
	public static volatile boolean turboParticleCull = true;
	/** Velo Turbo: Velo's HUD modules redraw at most 360 times a second, frames in between reuse the draw list. */
	public static volatile boolean hudFrameCache = true;
	/**
	 * Velo Turbo HUD canvas: the HUD in its own texture, one quad per frame (see HudCanvas). Dev-only, no longer a setting
	 * ({@code -Dvelo.hudCanvas=true}): the crosshair (inverting blend) and the vignette
	 * (darkening blend) can't live in a transparent texture, so they were only drawn in the frames that re-recorded the
	 * canvas - in every frame in between they were missing (crosshair blinking, edges flashing dark/light: VELO-215,
	 * VELO-228, VELO-247). 1.6.1 made it opt-in; a player who switched it on still got exactly that flicker.
	 * 2026-12-15: those elements are now handed to every frame that shows the canvas (HudFrameCache.replayLive), so the
	 * in-between frames are the same picture as the recording ones - on by default again; {@code -Dvelo.hudCanvas=false} off.
	 */
	public static volatile boolean hudCanvas = !"false".equals(System.getProperty("velo.hudCanvas"));
	/**
	 * Velo Turbo "Terrain Culling Window" (Sodium 0.9, 26.2+): ms Sodium's culling may stay put while the camera moves a
	 * little; 0 = off. Off by default since 1.6.1: with fast turns / sprinting the reused visibility could miss chunks for a
	 * frame and the sky showed through (flicker reports) - opt-in, under a new label so 1.6.0's saved 60 ms doesn't carry over.
	 */
	public static volatile int terrainReuseMs = Integer.getInteger("velo.terrainWindowMs", 0);
	/** Velo Turbo "Leaf Culling Depth" (Sodium 0.9, 26.2+): leaf faces are only built when a non-leaf is within N blocks; 0 = vanilla. */
	public static volatile int leafCullDepth = Integer.getInteger("velo.leafCullDepth", 0);
	/** Profiling: setupTerrain calls that reused the lists / started a new anchor. */
	public static int terrainReuseFrames;
	public static int terrainReuseAnchors;
	/**
	 * Velo Turbo: incoming packets (chunk batches) spread over frames by a time budget. Off: two A/B rounds while moving
	 * (2026-11-07) showed no change in average FPS or lows - single chunk packets are the slow part and can't be split.
	 */
	public static volatile boolean packetPacing = Boolean.getBoolean("velo.packetPacing");
	/**
	 * Light cosmetics, for weaker PCs: wings keep their wingbeat but drop their extra effects (moving arms, glow,
	 * shine, particles), auras draw fewer particles.
	 */
	public static volatile boolean lightCosmetics = false;
	/**
	 * Velo Turbo "Multi-Core Entity Prep" (26.x): mob render states are extracted on a few helper threads plus the render
	 * thread (see ParallelExtract). Never active with fewer than 4 cores or little RAM; -Dvelo.noParallelExtract=true kills it.
	 * Opt-in (experimental) until a quiet-machine benchmark confirms the adaptive choice: forced on, a crowd while flying
	 * measured slightly slower (2026-12-02). -Dvelo.parallelExtract=true turns it on for tests.
	 */
	public static volatile boolean parallelExtract = Boolean.getBoolean("velo.parallelExtract");
	/**
	 * Velo Turbo "GPU Entities" (26.2): entity models drawn from meshes kept on the graphics card, only part matrices
	 * uploaded per frame (see GpuModelMeshes). Only on known dedicated GPUs and without mods that render entities
	 * themselves; -Dvelo.noGpuEntities=true kills it.
	 */
	public static volatile boolean gpuEntities = !Boolean.getBoolean("velo.noGpuEntities");
	/**
	 * Velo Turbo "GPU Particles" (1.21.10 and newer): the graphics card builds each particle's quad (see GpuParticles). Only on
	 * known dedicated GPUs; -Dvelo.gpuParticles=false kills it.
	 */
	public static volatile boolean gpuParticles = true;
	/** Fewer chunk searches (Sodium up to 0.8): see {@link ChunkSearchPacing}. */
	public static volatile boolean searchPacing = true;
	/** Particle math shared with helper threads (1.21.10/11): see {@link ParallelParticles}. */
	public static volatile boolean particleThreads = true;
	/** Entity light, name tag, size, leash and hand items re-read once per tick (1.21.4+): see {@link MobTickCache}. */
	public static volatile boolean mobTickCache = true;
	/**
	 * Velo Turbo "GPU Spawn Decorations" (26.2, 26.3, 1.21.11; opt-in on 26.1 and 1.21.10): block display entities (what
	 * server spawns are built from) drawn instanced from meshes kept on the graphics card, only a matrix and a light per
	 * display uploaded per frame (see GpuBlockDisplays). Same GPU gate as GPU Entities; -Dvelo.noGpuBlockDisplays=true kills it.
	 */
	public static volatile boolean gpuBlockDisplays = !Boolean.getBoolean("velo.noGpuBlockDisplays");

	private static final List<String> PRESETS = List.of("Auto", "Default", "Max FPS", "Medium Quality", "High Quality");
	/** Quality steps Auto moves through, best first. */
	private static final List<String> AUTO_LEVELS = List.of("High Quality", "Medium Quality", "Max FPS");
	private static final int ADAPTIVE_MIN_DISTANCE = 5;
	private static final int ADAPTIVE_WINDOW_TICKS = 60;

	private GraphicsMode previousGraphics;
	private ParticlesMode previousParticles;
	private Boolean previousEntityShadows;
	private Integer previousViewDistance;
	private Boolean previousVsync;
	private CloudRenderMode previousClouds;
	private Integer previousBiomeBlend;
	//? if <1.21.2 {
	/*private Object previousInactivityLimit;
	*///?} else {
	private InactivityFpsLimit previousInactivityLimit;
	//?}

	// "Default" out of the box: it only turns VSync off and leaves the player's own video settings
	// alone. "High Quality" as the default raised the view distance to 16 (and clouds, shadows,
	// mipmaps...) on every launch, so a fresh install ran heavier than the settings the player chose.
	// New installs start on Auto (2026-11-16): it adapts to the PC - lowers quality only while the FPS drop, never touches
	// the view distance. Saved profiles keep whatever they had ("Default" stays "Default").
	private String preset = "Auto";
	/** Set while the saved profile is applied (fields first, then enable): onEnable must not re-apply the preset then. */
	private long restoredFromProfileNanos;
	private int autoTargetFps = 60;
	private int autoLevel;
	private boolean autoNotify = false;
	private long autoFpsSum;
	private int autoSamples;
	private int autoLow;
	private int autoHigh;
	private long autoCooldownUntil;
	private long autoTicks;
	private boolean dynamicFps = true;
	private String vsyncMode = "Off";

	private boolean adaptiveDistance = false;
	private int targetFps = 90;
	/** The view distance the player actually chose - adaptive mode never goes above it. */
	private int adaptiveBaseline = -1;
	private long fpsSum;
	private int fpsSamples;
	private int lowWindows;
	private int highWindows;

	public PerformanceBoostModule() {
		super("performance-boost", "Performance Boost",
				"Presets and individually tunable settings for maximum FPS.",
				ModuleCategory.PERFORMANCE, SafetyTag.ALWAYS_SAFE, true);
		ClientTickEvents.END_CLIENT_TICK.register(this::tickAdaptiveDistance);
		ClientTickEvents.END_CLIENT_TICK.register(this::tickAuto);
	}

	/**
	 * Averages real FPS over 3-second windows; two slow windows in a row drop the view distance
	 * by one chunk, five fast ones in a row raise it back by one (never above the player's own
	 * choice). Paused in menus and while unfocused, where FPS says nothing about the world.
	 */
	private void tickAdaptiveDistance(MinecraftClient client) {
		//? if <26.1 {
		boolean inMenu = client.currentScreen != null || !client.isWindowFocused();
		//?} else if <26.2 {
		/*boolean inMenu = client.screen != null || !client.isWindowActive();
		*///?} else {
		/*boolean inMenu = client.gui.screen() != null || !client.isWindowActive();
		*///?}
		if (!isEnabled() || !adaptiveDistance || client.world == null || client.player == null || inMenu) {
			fpsSum = 0;
			fpsSamples = 0;
			return;
		}
		GameOptions options = client.options;
		if (adaptiveBaseline < 0) {
			adaptiveBaseline = options.getViewDistance().getValue();
		}
		fpsSum += VideoOptions.currentFps();
		if (++fpsSamples < ADAPTIVE_WINDOW_TICKS) {
			return;
		}
		double average = fpsSum / (double) fpsSamples;
		fpsSum = 0;
		fpsSamples = 0;
		int distance = options.getViewDistance().getValue();
		if (average < targetFps * 0.85) {
			highWindows = 0;
			if (++lowWindows >= 2 && distance > ADAPTIVE_MIN_DISTANCE) {
				options.getViewDistance().setValue(distance - 1);
				rememberAdaptive(adaptiveBaseline, distance - 1);
				refreshRendering();
				lowWindows = 0;
			}
		} else if (average > targetFps * 1.3) {
			lowWindows = 0;
			if (++highWindows >= 5 && distance < adaptiveBaseline) {
				options.getViewDistance().setValue(distance + 1);
				rememberAdaptive(adaptiveBaseline, distance + 1);
				refreshRendering();
				highWindows = 0;
			}
		} else {
			lowWindows = 0;
			highWindows = 0;
		}
	}

	/**
	 * Auto preset: averages FPS over 3-second windows while you're in a world. Three slow windows in
	 * a row (below 90% of the target) step quality down one level; eight fast ones (above 160%)
	 * step it back up. At least 20 seconds between steps so it never flickers between looks.
	 */
	// ---- In-game FPS: the dashboard shows what you get while playing, not the capped menu rate ----
	private static final int[] PLAY_FPS = new int[600]; // last 30 s of play, one sample per tick
	private static int playFpsCount;
	private static int playFpsNext;

	private static void samplePlayFps(MinecraftClient client) {
		//? if <26.1 {
		boolean playing = client.world != null && client.player != null && client.currentScreen == null && client.isWindowFocused();
		//?} else if <26.2 {
		/*boolean playing = client.level != null && client.player != null && client.screen == null && client.isWindowActive();
		*///?} else {
		/*boolean playing = client.level != null && client.player != null && client.gui.screen() == null && client.isWindowActive();
		*///?}
		if (!playing) {
			return;
		}
		PLAY_FPS[playFpsNext] = VideoOptions.currentFps();
		playFpsNext = (playFpsNext + 1) % PLAY_FPS.length;
		playFpsCount = Math.min(PLAY_FPS.length, playFpsCount + 1);
	}

	/** Average FPS over the last 30 s of actual play (no menu open), or -1 before any. */
	public static int averagePlayFps() {
		if (playFpsCount == 0) {
			return -1;
		}
		long sum = 0;
		for (int i = 0; i < playFpsCount; i++) {
			sum += PLAY_FPS[i];
		}
		return (int) (sum / playFpsCount);
	}

	private void tickAuto(MinecraftClient client) {
		samplePlayFps(client);
		autoTicks++;
		//? if <26.1 {
		boolean inMenu = client.currentScreen != null || !client.isWindowFocused();
		//?} else if <26.2 {
		/*boolean inMenu = client.screen != null || !client.isWindowActive();
		*///?} else {
		/*boolean inMenu = client.gui.screen() != null || !client.isWindowActive();
		*///?}
		if (newProfile && isEnabled()) {
			newProfile = false;
			applyNewProfileLook();
		}
		if (!isEnabled() || !preset.equals("Auto") || client.world == null || client.player == null || inMenu) {
			autoFpsSum = 0;
			autoSamples = 0;
			return;
		}
		if (autoLevel == 0 && !autoRestored) {
			autoRestored = true;
			restoreAutoOwn(); // the game was closed while Auto had lowered something
		}
		autoFpsSum += VideoOptions.currentFps();
		if (++autoSamples < ADAPTIVE_WINDOW_TICKS) {
			return;
		}
		double average = autoFpsSum / (double) autoSamples;
		autoFpsSum = 0;
		autoSamples = 0;
		if (autoTicks < autoCooldownUntil) {
			return;
		}
		int next = autoLevel;
		if (average < autoTargetFps * 0.9) {
			autoHigh = 0;
			if (++autoLow >= 3 && autoLevel < AUTO_LEVELS.size() - 1) {
				next = autoLevel + 1;
			}
		} else if (average > autoTargetFps * 1.6) {
			autoLow = 0;
			if (++autoHigh >= 8 && autoLevel > 0) {
				next = autoLevel - 1;
			}
		} else {
			autoLow = 0;
			autoHigh = 0;
		}
		if (next != autoLevel) {
			autoLevel = next;
			autoLow = 0;
			autoHigh = 0;
			autoCooldownUntil = autoTicks + 400;
			applyAutoLevel(); // not the whole preset: that also switches VSync off, which may have been turned on since
			if (autoNotify) {
				net.veloclient.velo.client.social.NotificationOverlay.show(new net.veloclient.velo.client.social.NotificationOverlay.Toast(
						null, null, "Auto graphics: " + AUTO_LEVELS.get(autoLevel), String.format(java.util.Locale.ROOT,
								"Averaging %.0f FPS (target %d).", average, autoTargetFps), 3500, null, null, null));
			}
		}
	}

	/** Puts the view distance back to what the player chose, when adaptive mode stops. */
	private void restoreAdaptiveBaseline() {
		if (adaptiveBaseline > 0) {
			GameOptions options = MinecraftClient.getInstance().options;
			if (options.getViewDistance().getValue() != adaptiveBaseline) {
				options.getViewDistance().setValue(adaptiveBaseline);
				refreshRendering();
			}
			rememberAdaptive(adaptiveBaseline, adaptiveBaseline);
		}
		adaptiveBaseline = -1;
		lowWindows = 0;
		highWindows = 0;
	}

	@Override
	public void onEnable() {
		GameOptions options = MinecraftClient.getInstance().options;
		previousGraphics = options.getPreset().getValue();
		previousParticles = options.getParticles().getValue();
		previousEntityShadows = options.getEntityShadows().getValue();
		previousViewDistance = options.getViewDistance().getValue();
		previousVsync = options.getEnableVsync().getValue();
		previousClouds = options.getCloudRenderMode().getValue();
		previousBiomeBlend = options.getBiomeBlendRadius().getValue();
		//? if <1.21.2 {
		/*previousInactivityLimit = null;
		*///?} else {
		previousInactivityLimit = options.getInactivityFpsLimit().getValue();
		//?}

		boolean start = keepsGameOptions();
		if (start) {
			// the game starting: options.txt already holds what the player set, nothing goes over it
			restoredFromProfileNanos = 0;
			dynamicFps = dynamicFpsOn();
			restoreAdaptiveAfterRestart();
		} else if (restoredFromProfileNanos != 0 && System.nanoTime() - restoredFromProfileNanos < 3_000_000_000L) {
			// Started with the saved profile: its fields already hold exactly what the player set - re-applying the
			// preset here overwrote every tweak made after picking it (view distance, clouds, VSync...) on each start.
			restoredFromProfileNanos = 0;
		} else {
			applyPresetAndRefresh(preset);
		}
		// (Not while profiling: the profiled window has no focus or input, and AFK capping would hold it at 30 FPS.)
		if (start) {
			// the inactivity limit is the game's own setting too
		} else if (dynamicFps && !net.veloclient.velo.client.devtools.RenderProfiler.ENABLED && !Boolean.getBoolean("velo.benchNoAfk")) {
			//? if <1.21.2 {
			/*// 1.21.1 keeps its own background FPS
			*///?} else {
			options.getInactivityFpsLimit().setValue(InactivityFpsLimit.AFK);
			//?}
		} else if (!dynamicFps) {
			// Off means off: vanilla's own default is AFK (30 FPS after a minute without input, 10 after ten), so leaving the
			// option alone kept the limit on even with Dynamic FPS turned off.
			//? if >=1.21.2 {
			options.getInactivityFpsLimit().setValue(InactivityFpsLimit.MINIMIZED);
			//?}
		}
		// applyPreset() above writes straight to the GameOptions values, same as every
		// individual slider/toggle below already does - but unlike those, this path never called
		// refreshRendering() afterward. Vanilla's own video settings screen only actually re-queues
		// terrain (picking up view distance/entity distance/shadows/clouds/biome blend) through a
		// UI change-callback that a direct setValue() call bypasses entirely, so toggling this
		// module off and back on mid-session silently changed the options with no visible FPS
		// difference until something else happened to trigger a refresh - exactly the "doesn't
		// seem to do anything" symptom this was reported as.
		refreshRendering();
	}

	@Override
	public void onDisable() {
		if (previousGraphics == null) {
			return;
		}
		restoreAdaptiveBaseline();
		restoreAutoOwn();
		GameOptions options = MinecraftClient.getInstance().options;
		options.getPreset().setValue(previousGraphics);
		options.getParticles().setValue(previousParticles);
		options.getEntityShadows().setValue(previousEntityShadows);
		options.getViewDistance().setValue(previousViewDistance);
		options.getEnableVsync().setValue(previousVsync);
		options.getCloudRenderMode().setValue(previousClouds);
		options.getBiomeBlendRadius().setValue(previousBiomeBlend);
		//? if <1.21.2 {
		/*//
		*///?} else {
		options.getInactivityFpsLimit().setValue(previousInactivityLimit);
		//?}
		previousGraphics = null;
		// Same reasoning as onEnable() above - restoring the previous values directly needs the
		// same explicit refresh to actually take visible effect again.
		refreshRendering();
	}

	private boolean autoRestored;

	/** Minecraft has never saved options in this game folder: a profile on its first start. */
	private static boolean newProfile;

	/** Like {@link #newProfile}, but stays true: this folder's settings still come from the Velo profile. */
	static boolean freshGameFolder;

	/** The game is starting in a folder with settings of its own: Velo must not write over them. */
	static boolean keepsGameOptions() {
		return net.veloclient.velo.profile.ModuleStateStore.startingUp() && !freshGameFolder;
	}

	private boolean dynamicFpsOn() {
		//? if <1.21.2 {
		/*return dynamicFps;
		*///?} else {
		return MinecraftClient.getInstance().options.getInactivityFpsLimit().getValue() == InactivityFpsLimit.AFK;
		//?}
	}

	private static java.nio.file.Path adaptiveOwnFile() {
		return net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("velo-client").resolve("adaptive-distance-own.txt");
	}

	/** Keeps the player's view distance next to the lowered one, in case the game closes while it is lowered. */
	private static void rememberAdaptive(int own, int lowered) {
		try {
			if (lowered >= own) {
				java.nio.file.Files.deleteIfExists(adaptiveOwnFile());
			} else {
				java.nio.file.Files.createDirectories(adaptiveOwnFile().getParent());
				java.nio.file.Files.writeString(adaptiveOwnFile(), own + " " + lowered);
			}
		} catch (java.io.IOException ignored) {
			// the next change tries again
		}
	}

	/** Gives the own view distance back, unless it was changed since Velo lowered it. */
	private static void restoreAdaptiveAfterRestart() {
		try {
			String[] saved = java.nio.file.Files.readString(adaptiveOwnFile()).strip().split(" ");
			GameOptions options = MinecraftClient.getInstance().options;
			if (options.getViewDistance().getValue() == Integer.parseInt(saved[1])) {
				options.getViewDistance().setValue(Integer.parseInt(saved[0]));
			}
			java.nio.file.Files.delete(adaptiveOwnFile());
		} catch (java.io.IOException | RuntimeException ignored) {
			// none saved
		}
	}

	/** Called from client init, before Minecraft reads (and later saves) options.txt. */
	public static void checkForNewProfile() {
		java.nio.file.Path options = net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir().resolve("options.txt");
		try {
			// the game writes a "version:" line with every save; the launcher's starting values and none at all have none
			newProfile = !java.nio.file.Files.exists(options)
					|| java.nio.file.Files.readString(options, java.nio.charset.StandardCharsets.ISO_8859_1).lines().noneMatch(l -> l.startsWith("version:"));
		} catch (java.io.IOException e) {
			newProfile = false;
		}
		freshGameFolder = newProfile;
	}

	/**
	 * A new profile's starting look: full vanilla graphics, with only the three settings that cost FPS for little to see
	 * turned down (texture filtering, fancy clouds, entity shadows). Existing profiles are never touched.
	 */
	private void applyNewProfileLook() {
		if (preset.equals("High Quality")) {
			return;
		}
		GameOptions options = MinecraftClient.getInstance().options;
		VideoOptions.setTextureFilteringOff();
		options.getEntityShadows().setValue(false);
		if (options.getCloudRenderMode().getValue() == CloudRenderMode.FANCY) {
			options.getCloudRenderMode().setValue(CloudRenderMode.FAST);
		}
		VideoOptions.save();
	}

	private static java.nio.file.Path autoOwnFile() {
		return net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("velo-client").resolve("auto-graphics-own.txt");
	}

	/** The player's own particles, shadows, clouds and entity distance from before Auto lowered them, or null. */
	private static String[] readAutoOwn() {
		try {
			String[] own = java.nio.file.Files.readString(autoOwnFile()).strip().split(" ");
			return own.length == 4 ? own : null;
		} catch (java.io.IOException e) {
			return null;
		}
	}

	private static void forgetAutoOwn() {
		try {
			java.nio.file.Files.deleteIfExists(autoOwnFile());
		} catch (java.io.IOException ignored) {
			// stays until the next try
		}
	}

	private static void restoreAutoOwn() {
		String[] own = readAutoOwn();
		if (own == null) {
			return;
		}
		GameOptions options = MinecraftClient.getInstance().options;
		try {
			options.getParticles().setValue(ParticlesMode.values()[Integer.parseInt(own[0])]);
			options.getEntityShadows().setValue(Boolean.parseBoolean(own[1]));
			options.getCloudRenderMode().setValue(CloudRenderMode.values()[Integer.parseInt(own[2])]);
			options.getEntityDistanceScaling().setValue(Double.parseDouble(own[3]));
		} catch (RuntimeException ignored) {
			// a damaged file: the current settings stay
		}
		forgetAutoOwn();
	}

	/**
	 * Auto never raises anything above what the player set. At full speed their settings stay as they are; while the FPS
	 * are under the target it lowers the four settings that don't rebuild terrain (rebuilding made chunks "reload by
	 * themselves"), and gives the old values back afterwards. They are kept in a file so a restart doesn't lose them.
	 */
	private void applyAutoLevel() {
		if (autoLevel <= 0) {
			restoreAutoOwn();
			return;
		}
		GameOptions options = MinecraftClient.getInstance().options;
		String[] own = readAutoOwn();
		if (own == null) {
			own = new String[] {String.valueOf(options.getParticles().getValue().ordinal()), String.valueOf(options.getEntityShadows().getValue()),
					String.valueOf(options.getCloudRenderMode().getValue().ordinal()), String.valueOf(options.getEntityDistanceScaling().getValue())};
			try {
				java.nio.file.Files.createDirectories(autoOwnFile().getParent());
				java.nio.file.Files.writeString(autoOwnFile(), String.join(" ", own));
			} catch (java.io.IOException e) {
				return; // without a way back, change nothing
			}
		}
		boolean lowest = autoLevel >= AUTO_LEVELS.size() - 1;
		// particles count down in quality (all, decreased, minimal), clouds count up (off, fast, fancy)
		options.getParticles().setValue(ParticlesMode.values()[Math.max(Integer.parseInt(own[0]), lowest ? 2 : 1)]);
		options.getEntityShadows().setValue(false);
		options.getCloudRenderMode().setValue(CloudRenderMode.values()[Math.min(Integer.parseInt(own[2]), lowest ? 0 : 1)]);
		options.getEntityDistanceScaling().setValue(Math.min(Double.parseDouble(own[3]), lowest ? 0.5 : 1.0));
		if (lowest) {
			VideoOptions.setWeatherRadius(3);
		}
	}

	/** Every option that changes block meshes or the block atlas: when one of them changes, the loaded chunks are rebuilt. */
	private static String meshKey() {
		GameOptions options = MinecraftClient.getInstance().options;
		return options.getPreset().getValue() + "|" + options.getBiomeBlendRadius().getValue() + "|" + options.getMipmapLevels().getValue() + "|"
				+ VideoOptions.smoothLighting() + "|" + VideoOptions.fancyLeaves() + "|" + VideoOptions.improvedTransparency();
	}

	/** {@link #applyPreset} plus a chunk rebuild only when a mesh setting actually changed. */
	private void applyPresetAndRefresh(String name) {
		String before = meshKey();
		applyPreset(name);
		if (!before.equals(meshKey())) {
			reloadRendering();
		} else {
			refreshRendering();
		}
	}

	/** Auto's target in sensible steps: 5 FPS up to 300, then 50. */
	private static int roundTarget(double v) {
		return v < 300 ? (int) Math.round(v / 5) * 5 : (int) Math.round(v / 50) * 50;
	}

	private void applyPreset(String name) {
		GameOptions options = MinecraftClient.getInstance().options;
		if (name.equals("Auto")) {
			applyVsyncMode("Off");
			applyAutoLevel();
			return;
		}
		if (name.equals("Default")) {
			restoreAutoOwn(); // "your own settings" includes what Auto had lowered
		} else {
			forgetAutoOwn();
		}
		switch (name) {
			// One fast preset (it used to be two, "Performance" and "Max FPS", that differed only by 2 chunks of view
			// distance - confusing). Distance capped at 8: below that PvP players lose sight of others.
			case "Max FPS", "Performance" -> {
				options.getPreset().setValue(GraphicsMode.FAST);
				options.getParticles().setValue(ParticlesMode.MINIMAL);
				options.getEntityShadows().setValue(false);
				options.getViewDistance().setValue(Math.min(options.getViewDistance().getValue(), 8));
				options.getSimulationDistance().setValue(Math.min(options.getSimulationDistance().getValue(), 8));
				applyVsyncMode("Off");
				options.getCloudRenderMode().setValue(CloudRenderMode.OFF);
				options.getBiomeBlendRadius().setValue(0);
				options.getEntityDistanceScaling().setValue(0.5);
				options.getMipmapLevels().setValue(0);
				applyLowCostRendering();
				VideoOptions.setWeatherRadius(3);
			}
			case "Medium Quality" -> {
				options.getPreset().setValue(GraphicsMode.FAST);
				options.getParticles().setValue(ParticlesMode.DECREASED);
				options.getEntityShadows().setValue(false);
				options.getViewDistance().setValue(Math.max(options.getViewDistance().getValue(), heapSafeDistance(12)));
				applyVsyncMode("Off");
				options.getCloudRenderMode().setValue(CloudRenderMode.FAST);
				options.getBiomeBlendRadius().setValue(2);
				options.getEntityDistanceScaling().setValue(1.0);
				options.getMipmapLevels().setValue(2);
				VideoOptions.setSmoothLighting(true);
				VideoOptions.setFancyLeaves(false);
				VideoOptions.setImprovedTransparency(false);
			}
			case "High Quality" -> {
				options.getPreset().setValue(GraphicsMode.FANCY);
				options.getParticles().setValue(ParticlesMode.ALL);
				options.getEntityShadows().setValue(true);
				options.getViewDistance().setValue(Math.max(options.getViewDistance().getValue(), heapSafeDistance(16)));
				applyVsyncMode("Off");
				options.getCloudRenderMode().setValue(CloudRenderMode.FANCY);
				options.getBiomeBlendRadius().setValue(5);
				options.getEntityDistanceScaling().setValue(1.5);
				options.getMipmapLevels().setValue(4);
				VideoOptions.setSmoothLighting(true);
				VideoOptions.setFancyLeaves(true);
			}
			default -> {
				// "Default" - since this module is enabled out of the box,
				// this preset must not touch graphics mode, particles,
				// shadows, clouds, biome blend, entity distance or mipmaps
				// at all: forcing those to Fancy/All/On unconditionally on
				// every fresh install, regardless of what the player already
				// had configured for their own hardware, was a real bug -
				// it made performance dramatically WORSE than plain vanilla
				// for anyone who had already turned those down. VSync off is
				// the only thing this preset applies, since it's a pure
				// performance lever with no visual-quality tradeoff of its
				// own that every preset (including this one) should have.
				applyVsyncMode("Off");
			}
		}
	}

	/**
	 * The options with the worst cost-to-looks ratio: smooth lighting, cutout ("fancy") leaves -
	 * opaque leaves stop every leaf block's faces being drawn and blended, the biggest single win
	 * in forests - improved transparency, chunk fade-in, texture filtering and menu blur.
	 */
	private static void applyLowCostRendering() {
		VideoOptions.setSmoothLighting(false);
		VideoOptions.setFancyLeaves(false);
		VideoOptions.setImprovedTransparency(false);
		VideoOptions.setChunkFade(0.0);
		VideoOptions.setTextureFilteringOff();
		VideoOptions.setMenuBlur(0);
		VideoOptions.setCloudRange(2);
	}

	@Override
	public List<ConfigField> configFields() {
		GameOptions options = MinecraftClient.getInstance().options;
		List<ConfigField> fields = new java.util.ArrayList<>(List.of(
				new ConfigField.HeaderField("Preset"),
				new ConfigField.ChoiceField("Preset", PRESETS, () -> preset, v -> {
					// saved before the merge: "Performance" is Max FPS now
					preset = v.equals("Performance") ? "Max FPS" : v;
					if (v.equals("Auto")) {
						autoLevel = 0;
					}
					if (isEnabled() && !keepsGameOptions()) {
						applyPresetAndRefresh(preset);
					}
				}),
				// up to 3000 (the top = Unlimited: Auto then always goes for the most frames)
				new ConfigField.SliderField("Auto: Target FPS", 30, 3000, () -> autoTargetFps, v -> autoTargetFps = roundTarget(v),
						v -> roundTarget(v) >= 3000 ? "Unlimited" : roundTarget(v) + " FPS"),
				new ConfigField.ToggleField("Auto: Notify On Quality Change", () -> autoNotify, v -> autoNotify = v),
				new ConfigField.HeaderField("Frame Rate"),
				new ConfigField.SliderField("Max FPS", 10, 260,
						() -> options.getMaxFps().getValue(), v -> options.getMaxFps().setValue((int) v),
						v -> (int) v >= 260 ? "Unlimited" : String.valueOf((int) v)),
				new ConfigField.ChoiceField("VSync Mode", List.of("Off", "On", "Adaptive"),
						() -> !options.getEnableVsync().getValue() ? "Off" : vsyncMode.equals("Adaptive") ? "Adaptive" : "On", v -> {
							if (!keepsGameOptions()) {
								applyVsyncMode(v);
								return;
							}
							// only Adaptive is Velo's own: the game knows just on and off
							vsyncMode = v;
							if (v.equals("Adaptive") && options.getEnableVsync().getValue()) {
								net.veloclient.velo.client.util.Keys.setSwapInterval(-1);
							}
						}),
				new ConfigField.ToggleField("Uncapped Rendering (decoupled present, Vulkan)", () -> decoupledPresent, v -> decoupledPresent = v),
				new ConfigField.ToggleField("Dynamic FPS (throttle when unfocused/AFK)", this::dynamicFpsOn, v -> {
					dynamicFps = v;
					if (isEnabled() && !net.veloclient.velo.client.devtools.RenderProfiler.ENABLED && !Boolean.getBoolean("velo.benchNoAfk")) {
						//? if <1.21.2 {
						/*//
						*///?} else {
						options.getInactivityFpsLimit().setValue(v ? InactivityFpsLimit.AFK : InactivityFpsLimit.MINIMIZED);
						//?}
					}
				}),
				new ConfigField.ToggleField("Throttle Hidden Window (covered / other desktop)",
						() -> net.veloclient.velo.client.util.WindowOcclusion.enabled, v -> net.veloclient.velo.client.util.WindowOcclusion.enabled = v),
				new ConfigField.HeaderField("View Distance"),
				new ConfigField.SliderField("View Distance", 2, 32,
						// while Adaptive Render Distance has lowered it, the profile keeps the player's own value
						() -> adaptiveBaseline > 0 ? adaptiveBaseline : options.getViewDistance().getValue(), v -> {
							options.getViewDistance().setValue((int) v);
							// A manual change is the new ceiling adaptive mode works under.
							if (adaptiveBaseline > 0) {
								adaptiveBaseline = (int) v;
							}
							refreshRendering();
						}, v -> String.valueOf((int) v)),
				new ConfigField.SliderField("Simulation Distance", 5, 32,
						() -> options.getSimulationDistance().getValue(), v -> options.getSimulationDistance().setValue((int) v), v -> String.valueOf((int) v)),
				new ConfigField.ToggleField("Adaptive Render Distance", () -> adaptiveDistance, v -> {
					adaptiveDistance = v;
					if (!v) {
						restoreAdaptiveBaseline();
					}
				}),
				new ConfigField.SliderField("Adaptive Target FPS", 30, 240, () -> targetFps, v -> targetFps = (int) v,
						v -> (int) v + " FPS"),
				new ConfigField.SliderField("Turbo Entities (entity distance)", 0.5, 5.0,
						() -> options.getEntityDistanceScaling().getValue(),
						v -> { options.getEntityDistanceScaling().setValue(v); refreshRendering(); },
						v -> Math.round(v * 100) + "%"),
				new ConfigField.SliderField("Turbo Block Entities (chest, sign & banner distance)", 0.25, 1.0,
						() -> turboBlockEntities, v -> turboBlockEntities = Math.round(v * 20) / 20.0,
						v -> v >= 0.999 ? "Vanilla" : Math.round(v * 100) + "%"),
				new ConfigField.SliderField("Terrain Culling Window (experimental, Sodium, ms)", 0, 150,
						() -> terrainReuseMs, v -> terrainReuseMs = (int) (Math.round(v / 10.0) * 10),
						v -> v < 5 ? "Off" : (int) Math.round(v / 10.0) * 10 + " ms"),
				new ConfigField.SliderField("Leaf Culling Depth (Sodium, canopy layers)", 0, 4,
						() -> leafCullDepth, v -> {
							int depth = (int) Math.round(v);
							if (depth != leafCullDepth) {
								leafCullDepth = depth;
								reloadRendering();
							}
						}, v -> v < 0.5 ? "Off" : (int) Math.round(v) + " layers"),
				new ConfigField.HeaderField("Visuals"),
				new ConfigField.ChoiceField("Particles", List.of("Minimal", "Decreased", "All"),
						() -> particlesLabel(options.getParticles().getValue()),
						v -> { options.getParticles().setValue(particlesFromLabel(v)); refreshRendering(); }),
				new ConfigField.ToggleField("Entity Shadows", () -> options.getEntityShadows().getValue(),
						v -> { options.getEntityShadows().setValue(v); refreshRendering(); }),
				new ConfigField.ToggleField("Clouds", () -> options.getCloudRenderMode().getValue() != CloudRenderMode.OFF,
						v -> {
							// on keeps Fancy clouds Fancy
							CloudRenderMode now = options.getCloudRenderMode().getValue();
							options.getCloudRenderMode().setValue(!v ? CloudRenderMode.OFF : now == CloudRenderMode.OFF ? CloudRenderMode.FAST : now);
							refreshRendering();
						}),
				new ConfigField.ToggleField("Smooth Lighting", VideoOptions::smoothLighting,
						v -> { VideoOptions.setSmoothLighting(v); reloadRendering(); }),
				new ConfigField.ToggleField("Fancy Leaves", VideoOptions::fancyLeaves,
						v -> { VideoOptions.setFancyLeaves(v); reloadRendering(); }),
				new ConfigField.ToggleField("Improved Transparency", VideoOptions::improvedTransparency,
						v -> { VideoOptions.setImprovedTransparency(v); reloadRendering(); }),
				new ConfigField.SliderField("Biome Blend", 0, 7,
						() -> options.getBiomeBlendRadius().getValue(),
						v -> { options.getBiomeBlendRadius().setValue((int) v); reloadRendering(); }, v -> String.valueOf((int) v)),
				new ConfigField.SliderField("Mipmap Levels", 0, 4,
						() -> options.getMipmapLevels().getValue(),
						v -> { options.getMipmapLevels().setValue((int) v); reloadRendering(); }, v -> String.valueOf((int) v)),
				new ConfigField.ToggleField("Chunk Fade-In", () -> VideoOptions.chunkFade() > 0,
						v -> VideoOptions.setChunkFade(v ? 0.75 : 0.0)),
				new ConfigField.HeaderField("Velo Engine"),
				new ConfigField.ToggleField("Fast Draw Path (GUI layering + Vulkan draw state)", () -> fastDrawPath, v -> fastDrawPath = v),
				new ConfigField.ToggleField("Multi-Core Entity Prep (experimental, 26.x, 4+ cores)", () -> parallelExtract, v -> parallelExtract = v),
				new ConfigField.ToggleField("GPU Entities (models drawn on the graphics card)", () -> gpuEntities, v -> gpuEntities = v),
				//? if >=1.21.9 {
				new ConfigField.ToggleField("GPU Particles (built on the graphics card)", () -> gpuParticles, v -> gpuParticles = v),
				//?}
				//? if <26.2 {
				new ConfigField.ToggleField("Fewer Chunk Searches (high FPS)", () -> searchPacing, v -> searchPacing = v),
				//?}
				//? if >=1.21.9 && <26.1 {
				new ConfigField.ToggleField("Particles on Several Cores", () -> particleThreads, v -> particleThreads = v),
				//?}
				//? if >=1.21.4 {
				new ConfigField.ToggleField("Mob Details Once per Tick", () -> mobTickCache, v -> mobTickCache = v),
				//?}
				new ConfigField.ToggleField("GPU Spawn Decorations (instanced on the graphics card)", () -> gpuBlockDisplays, v -> gpuBlockDisplays = v),
				// "HUD Caching" is the one switch for every HUD cache: off = the whole HUD is drawn live every frame
				// (Velo's HUD frame cache and Gnetum's HUD framebuffer included, see HudFrameCache.allowed / HudCacheTuner).
				new ConfigField.ToggleField("HUD Caching (~20Hz overlay updates)", () -> hudCachingEnabled, v -> {
					hudCachingEnabled = v;
					net.veloclient.velo.client.hud.HudFrameCache.invalidate();
				})
));
		if (VideoOptions.hasGraphicsBackendChoice()) {
			fields.add(new ConfigField.ChoiceField("Graphics API (restart)", VideoOptions.graphicsBackends(),
					VideoOptions::graphicsBackend, VideoOptions::setGraphicsBackend));
		}
		// Cosmetics: their own module (detail per player, GPU path) - one click from here.
		fields.add(new ConfigField.HeaderField("Cosmetics"));
		fields.add(new ConfigField.ActionButtonField("Cosmetics Quality...", () -> net.veloclient.velo.module.ModuleRegistry.get("cosmetics-quality")
				.ifPresent(module -> {
					var client = MinecraftClient.getInstance();
					//? if <26.1 {
					var back = client.currentScreen;
					//?} else if <26.2 {
					/*var back = client.screen;
					*///?} else {
					/*var back = client.gui.screen();
					*///?}
					client.setScreen(new net.veloclient.velo.client.gui.window.ModuleConfigScreen(module, () -> client.setScreen(back)));
				})));
		return fields;
	}

	// ---- Dashboard (the big settings window, see ModuleDashboard) ----

	private boolean gpuTimingBefore;

	@Override
	public void dashboardOpened() {
		// vanilla only measures GPU time while something shows it
		gpuTimingBefore = GpuUtilizationModule.showing;
		GpuUtilizationModule.showing = true;
	}

	@Override
	public void dashboardClosed() {
		GpuUtilizationModule.showing = gpuTimingBefore;
	}

	@Override
	public List<Stat> dashboardStats() {
		MinecraftClient client = MinecraftClient.getInstance();
		GameOptions options = client.options;
		// In-game average (menus are capped, so the live number here said nothing about play).
		int avg = averagePlayFps();
		int fps = avg >= 0 ? avg : net.veloclient.velo.client.gui.title.MenuInfo.fps();
		int target = preset.equals("Auto") ? autoTargetFps : adaptiveDistance ? targetFps : 60;
		int fpsColor = fps >= target ? 0xFF4ADE80 : fps >= target * 0.6 ? 0xFFF5B942 : 0xFFF87171;
		int cap = options.getMaxFps().getValue();
		String frame = fps > 0 ? String.format(java.util.Locale.ROOT, "%.1f ms", 1000.0 / fps) : "-";
		double gpu = client.getGpuUtilizationPercentage();
		String gpuText = gpu > 0 ? Math.round(Math.min(100, gpu)) + "%" : "...";
		int gpuColor = gpu > 100 ? 0xFFF87171 : 0xFFF4F4F6;
		String describe = net.veloclient.velo.client.util.GpuInfo.describe();
		String api = describe == null ? "" : describe.contains("Vulkan") ? "Vulkan" : "OpenGL";
		String presetValue = !isEnabled() ? "Off" : preset.replace(" Quality", "");
		return List.of(
				new Stat("In-game FPS", avg >= 0 ? String.valueOf(fps) : "-", avg >= 0 ? "avg 30 s" : "play a bit", fpsColor, -1f, true),
				new Stat("Frame", frame, "", 0xFFF4F4F6),
				new Stat("GPU", gpuText, api, gpuColor, (float) Math.min(1, gpu / 100), false),
				new Stat("View", String.valueOf(options.getViewDistance().getValue()), adaptiveDistance ? "adaptive" : "chunks", 0xFFF4F4F6,
						options.getViewDistance().getValue() / 32f, false),
				new Stat("Preset", presetValue, preset.endsWith(" Quality") && isEnabled() ? "quality" : "", isEnabled() ? 0xFFF4F4F6 : 0xFF9A9AA6));
	}

	@Override
	public String cardChoice() {
		return "Preset";
	}

	@Override
	public String cardBlurb(String option) {
		return switch (option) {
			case "Auto" -> "Holds target FPS";
			case "Default" -> "Your own settings";
			case "Max FPS" -> "Fastest";
			case "Medium Quality" -> "Balanced";
			case "High Quality" -> "Best visuals";
			default -> "";
		};
	}

	@Override
	public int[] cardMeters(String option) {
		return switch (option) {
			case "Auto" -> new int[] {4, 4};
			case "Default" -> new int[] {3, 3};
			case "Max FPS" -> new int[] {5, 1};
			case "Medium Quality" -> new int[] {4, 3};
			case "High Quality" -> new int[] {2, 5};
			default -> null;
		};
	}

	@Override
	public String sectionSummary(String section) {
		GameOptions options = MinecraftClient.getInstance().options;
		return switch (section) {
			case "Preset" -> !isEnabled() ? "Off" : preset.equals("Auto") ? "Auto · " + autoLevelName() : preset;
			case "Frame Rate" -> {
				int cap = options.getMaxFps().getValue();
				yield (cap >= 260 ? "Unlimited" : cap + " FPS") + " · VSync " + vsyncMode;
			}
			case "View Distance" -> options.getViewDistance().getValue() + " chunks" + (adaptiveDistance ? " · adaptive" : "");
			case "Visuals" -> "Particles " + particlesLabel(options.getParticles().getValue());
			case "Velo Engine" -> ((fastDrawPath ? 1 : 0) + (hudCachingEnabled ? 1 : 0)) + " of 2 on";
			case "Cosmetics" -> {
				var module = net.veloclient.velo.module.ModuleRegistry.get("cosmetics-quality").orElse(null);
				if (module == null || !module.isEnabled()) {
					yield "Full detail";
				}
				String mode = "";
				if (module instanceof Configurable configurable) {
					for (ConfigField field : configurable.configFields()) {
						if (field instanceof ConfigField.ChoiceField choice) {
							mode = choice.get().get();
							break;
						}
					}
				}
				yield mode + (net.veloclient.velo.client.cosmetics.render.GpuCosmetics.enabled ? " · GPU" : "");
			}
			default -> null;
		};
	}

	@Override
	public String dashboardTip() {
		if (!isEnabled()) {
			return "Performance Boost is off - the switch at the top right turns it on.";
		}
		GameOptions options = MinecraftClient.getInstance().options;
		// In-game average (menus are capped, so the live number here said nothing about play).
		int avg = averagePlayFps();
		int fps = avg >= 0 ? avg : net.veloclient.velo.client.gui.title.MenuInfo.fps();
		int target = preset.equals("Auto") ? autoTargetFps : adaptiveDistance ? targetFps : 60;
		int distance = options.getViewDistance().getValue();
		if (fps > 0 && fps < target) {
			if (distance > 12 && !adaptiveDistance) {
				return "Below " + target + " FPS: View Distance (" + distance + ") is the biggest gain - try 12, or Adaptive.";
			}
			if (!preset.equals("Auto") && !preset.equals("Max FPS")) {
				return "Below " + target + " FPS: the Auto preset lowers quality only while your FPS drops.";
			}
			return "Still slow? Particles Minimal and Clouds off help on weaker GPUs.";
		}
		if (vsyncMode.equals("On")) {
			return "VSync caps FPS at your monitor's refresh rate - Adaptive avoids the stutter below it.";
		}
		return null;
	}

	/** For the anonymous performance report: "off", a preset's name, or "Auto/<level>". */
	public String telemetryPreset() {
		return !isEnabled() ? "off" : preset.equals("Auto") ? "Auto/" + autoLevelName() : preset;
	}

	private String autoLevelName() {
		return AUTO_LEVELS.get(Math.max(0, Math.min(AUTO_LEVELS.size() - 1, autoLevel))).replace(" Quality", "");
	}

	@Override
	public String cardStatus(String option) {
		if (!option.equals("Auto") || !isEnabled()) {
			return null;
		}
		String level = AUTO_LEVELS.get(Math.max(0, Math.min(AUTO_LEVELS.size() - 1, autoLevel)));
		return "Now: " + level.replace(" Quality", "");
	}

	@Override
	public String sectionHint(String section) {
		return switch (section) {
			case "Preset" -> "Pick a starting point - every setting stays adjustable in the other sections.";
			case "Frame Rate" -> "How many frames are drawn, and when to save power.";
			case "View Distance" -> "How far the world and entities load - the biggest FPS lever.";
			case "Visuals" -> "Vanilla video settings that cost frames.";
			case "Velo Engine" -> "Velo's own rendering speed-ups. Leave them on unless something looks wrong.";
			case "Cosmetics" -> "Cloaks, wings and auras: full detail near you, lighter further away and in crowds.";
			default -> null;
		};
	}

	@Override
	public List<ConfigField> sectionOverride(String section) {
		if (section.equals("Preset")) {
			// The cards, Auto's own settings while Auto runs, and the three settings people change most.
			java.util.Map<String, ConfigField> byLabel = new java.util.HashMap<>();
			for (ConfigField field : configFields()) {
				if (!(field instanceof ConfigField.HeaderField)) { // "Preset" / "View Distance" are section titles too
					byLabel.putIfAbsent(field.label(), field);
				}
			}
			List<ConfigField> fields = new java.util.ArrayList<>();
			fields.add(byLabel.get("Preset"));
			if (preset.equals("Auto")) {
				fields.add(byLabel.get("Auto: Target FPS"));
				fields.add(byLabel.get("Auto: Notify On Quality Change"));
			}
			fields.add(new ConfigField.HeaderField("Quick Settings"));
			fields.add(byLabel.get("Max FPS"));
			fields.add(byLabel.get("View Distance"));
			fields.add(byLabel.get("VSync Mode"));
			fields.add(byLabel.get("Dynamic FPS (throttle when unfocused/AFK)"));
			fields.add(byLabel.get("Throttle Hidden Window (covered / other desktop)"));
			fields.removeIf(java.util.Objects::isNull);
			return fields;
		}
		if (section.equals("Cosmetics")) {
			// Cosmetics Quality's own settings, right here (still saved by that module)
			var module = net.veloclient.velo.module.ModuleRegistry.get("cosmetics-quality").orElse(null);
			if (module instanceof Configurable configurable) {
				List<ConfigField> fields = new java.util.ArrayList<>();
				fields.add(new ConfigField.ToggleField("Cosmetics Quality", module::isEnabled, module::setEnabled));
				fields.addAll(configurable.configFields());
				return fields;
			}
		}
		return null;
	}

	/** Profile hook: marks that the fields were just restored, so the following enable keeps them. Always saved. */
	@Override
	public String extraState() {
		return "1";
	}

	@Override
	public void restoreExtraState(String state) {
		restoredFromProfileNanos = System.nanoTime(); // only the enable right after this restore keeps the fields
	}

	/** The fields that only show one of the game's own settings. */
	private static final java.util.Set<String> GAME_OPTIONS = java.util.Set.of("Max FPS", "Dynamic FPS (throttle when unfocused/AFK)",
			"View Distance", "Simulation Distance", "Turbo Entities (entity distance)", "Particles", "Entity Shadows", "Clouds",
			"Smooth Lighting", "Fancy Leaves", "Improved Transparency", "Biome Blend", "Mipmap Levels", "Chunk Fade-In");

	@Override
	public boolean restoreAtStart(String label) {
		return freshGameFolder || !GAME_OPTIONS.contains(label);
	}

	/** The Graphics API belongs to options.txt (the launcher sets it there) - a profile copy would overwrite the launcher's choice. */
	@Override
	public boolean persistField(String label) {
		return !label.startsWith("Graphics API");
	}

	/**
	 * Vanilla's own video settings screen doesn't just write the new value -
	 * it also pokes the world renderer to actually pick the change up, which
	 * these sliders weren't doing, so a dragged value only visibly took
	 * effect once something else (like re-enabling this module) happened to
	 * trigger a refresh incidentally.
	 */
	private static void refreshRendering() {
		MinecraftClient client = MinecraftClient.getInstance();
		//? if <26.1 {
		if (client.worldRenderer != null) {
			client.worldRenderer.scheduleTerrainUpdate();
		}
		//?} else if <26.2 {
		/*if (client.levelRenderer != null) {
			client.levelRenderer.needsUpdate();
		}
		*///?} else {
		/*// 26.2: allChanged() is the FULL rebuild of every loaded chunk (the old lightweight terrain re-queue is gone). Nothing
		// that comes here needs one: a new view distance is picked up by the renderer itself (it compares the distance each
		// frame); particles, shadows, clouds and entity distance don't touch chunk meshes. Mesh settings use reloadRendering().
		*///?}
	}

	/** Mipmap levels change the texture atlas itself, not just how it's rendered - that needs the heavier full reload, not just a terrain re-queue. */
	/** Rebuilds every loaded chunk (render settings that change block meshes). */
	public static void reloadRendering() {
		MinecraftClient client = MinecraftClient.getInstance();
		//? if <26.1 {
		if (client.worldRenderer != null) {
			client.worldRenderer.reload();
		}
		//?} else if <26.2 {
		/*if (client.levelRenderer != null) {
			client.levelRenderer.allChanged();
		}
		*///?} else {
		/*if (client.levelExtractor != null) {
			client.levelExtractor.allChanged();
		}
		*///?}
	}

	/**
	 * Full VSync (swap interval 1) hard-caps FPS to the display's refresh
	 * rate, which is the "too harsh" tradeoff for tearing that pushes people
	 * to just leave it off. Adaptive VSync (interval -1) still syncs when a
	 * frame is ready in time - avoiding tearing the same way - but stops
	 * syncing instead of stalling when a frame runs late, so it doesn't
	 * impose the same hard ceiling. Vanilla's own VSync option is a plain
	 * on/off that only ever calls {@code glfwSwapInterval} with 0 or 1, so
	 * reaching -1 means calling it directly instead of going through that
	 * option. If the platform/driver doesn't actually support adaptive sync,
	 * GLFW itself falls back to regular VSync rather than erroring.
	 */
	private void applyVsyncMode(String mode) {
		vsyncMode = mode;
		GameOptions options = MinecraftClient.getInstance().options;
		switch (mode) {
			case "On" -> {
				net.veloclient.velo.client.util.Keys.setSwapInterval(1);
				options.getEnableVsync().setValue(true);
			}
			case "Adaptive" -> {
				net.veloclient.velo.client.util.Keys.setSwapInterval(-1);
				options.getEnableVsync().setValue(true);
			}
			default -> {
				net.veloclient.velo.client.util.Keys.setSwapInterval(0);
				options.getEnableVsync().setValue(false);
			}
		}
	}

	/**
	 * The quality presets raise view distance, but chunk data grows with its square: forcing 16 on
	 * a 2-3 GB heap was enough to run the game out of memory. Limit what a preset raises it to by
	 * the heap the launcher gave this session (the player can still pick more by hand).
	 */
	private static int heapSafeDistance(int wanted) {
		long heapMb = Runtime.getRuntime().maxMemory() / (1024 * 1024);
		int cap = heapMb < 3000 ? 10 : heapMb < 4500 ? 12 : heapMb < 6000 ? 16 : 32;
		return Math.min(wanted, cap);
	}

	private static String particlesLabel(ParticlesMode mode) {
		return switch (mode) {
			case MINIMAL -> "Minimal";
			case DECREASED -> "Decreased";
			case ALL -> "All";
		};
	}

	private static ParticlesMode particlesFromLabel(String label) {
		return switch (label) {
			case "Minimal" -> ParticlesMode.MINIMAL;
			case "Decreased" -> ParticlesMode.DECREASED;
			default -> ParticlesMode.ALL;
		};
	}
}
