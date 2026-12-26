package net.veloclient.velo.client;

import net.fabricmc.api.ClientModInitializer;
import net.veloclient.velo.VeloClient;
import net.veloclient.velo.client.hud.HudManager;
import net.veloclient.velo.client.keybind.VeloKeybinds;
import net.veloclient.velo.client.cosmetics.render.CapeFeatureRenderer;
import net.veloclient.velo.client.devtools.AnticheatTestController;
import net.veloclient.velo.client.modules.cosmetics.CapeCosmeticsModule;
import net.veloclient.velo.client.modules.cosmetics.KillEffectsModule;
import net.veloclient.velo.client.modules.debug.KeybindConflictCheckerModule;
import net.veloclient.velo.client.modules.debug.LookingAtInspectorModule;
import net.veloclient.velo.client.modules.debug.ModuleProfilerOverlayModule;
import net.veloclient.velo.client.modules.debug.ResourceReloadHotkeyModule;
import net.veloclient.velo.client.modules.hud.ActionBarLogModule;
import net.veloclient.velo.client.modules.hud.ArmorDurabilityModule;
import net.veloclient.velo.client.modules.hud.ClockModule;
import net.veloclient.velo.client.modules.hud.CoordinatesModule;
import net.veloclient.velo.client.modules.hud.FpsCounterModule;
import net.veloclient.velo.client.modules.hud.HeldItemModule;
import net.veloclient.velo.client.modules.hud.KeystrokesModule;
import net.veloclient.velo.client.modules.hud.MinimapModule;
import net.veloclient.velo.client.modules.hud.MouseButtonsModule;
import net.veloclient.velo.client.modules.hud.PingDisplayModule;
import net.veloclient.velo.client.modules.hud.PotionTimersModule;
import net.veloclient.velo.client.modules.hud.ScoreboardHudModule;
import net.veloclient.velo.client.modules.hud.SessionStatsModule;
import net.veloclient.velo.client.modules.hud.WaypointsModule;
import net.veloclient.velo.client.modules.performance.FovModule;
import net.veloclient.velo.client.modules.performance.FrameTimeGraphModule;
import net.veloclient.velo.client.modules.performance.FullBrightModule;
import net.veloclient.velo.client.modules.performance.GpuUtilizationModule;
import net.veloclient.velo.client.modules.performance.InputSamplerModule;
import net.veloclient.velo.client.modules.performance.MemoryMonitorModule;
import net.veloclient.velo.client.modules.performance.ParticleLimiterModule;
import net.veloclient.velo.client.modules.performance.PerformanceBoostModule;
import net.veloclient.velo.client.modules.rendering.MotionBlurModule;
import net.veloclient.velo.client.modules.performance.RenderCullingModule;
import net.veloclient.velo.client.modules.qol.CustomCrosshairModule;
import net.veloclient.velo.client.modules.qol.FreeLookModule;
import net.veloclient.velo.client.modules.qol.NickHiderModule;
import net.veloclient.velo.client.modules.qol.SmallCapsModule;
import net.veloclient.velo.client.modules.qol.ToggleSneakModule;
import net.veloclient.velo.client.modules.qol.ToggleSprintModule;
import net.veloclient.velo.client.modules.qol.ZoomModule;
import net.veloclient.velo.client.modules.queue.BackgroundQueueModule;
import net.veloclient.velo.client.modules.rendering.BlockOutlineModule;
import net.veloclient.velo.client.modules.rendering.TimeWeatherFogModule;
import net.veloclient.velo.client.modules.rendering.TntTimerModule;
import net.veloclient.velo.client.modules.servertools.ChunkBorderOverlayModule;
import net.veloclient.velo.client.modules.servertools.ChunkLoadProfilerModule;
import net.veloclient.velo.client.modules.servertools.ClientLogViewerModule;
import net.veloclient.velo.client.modules.servertools.EntityCountOverlayModule;
import net.veloclient.velo.client.modules.servertools.HitboxVisualizerModule;
import net.veloclient.velo.client.modules.servertools.LightLevelOverlayModule;
import net.veloclient.velo.client.modules.servertools.PacketTrafficMonitorModule;
import net.veloclient.velo.client.modules.servertools.ParticleDebugOverlayModule;
import net.veloclient.velo.client.modules.servertools.TpsTickGraphModule;
import net.veloclient.velo.client.modules.servertools.WorldBorderVisualizerModule;
import net.veloclient.velo.client.modules.utility.AutoReconnectModule;
import net.veloclient.velo.client.modules.utility.CommandKeybindsModule;
import net.veloclient.velo.client.modules.utility.CopyCoordinatesModule;
import net.veloclient.velo.client.modules.utility.SessionAutoFixerModule;
import net.veloclient.velo.client.modules.utility.VeloNetworkModule;
import net.veloclient.velo.module.ModuleRegistry;

/** Client-only entrypoint: registers every built-in module, the keybind and the HUD renderer. */
public final class VeloClientMod implements ClientModInitializer {

	@Override
	public void onInitializeClient() {
		// Instant Play: a waiting (hidden) game watches for the launcher's signal to show its window.
		net.veloclient.velo.client.util.ParkedGame.init();
		// Cosmetics are per Minecraft account: the Velo launcher says which (-Dvelo.account), other launchers via --uuid.
		if (net.veloclient.velo.config.VeloPaths.account() == null) {
			String[] args = net.fabricmc.loader.api.FabricLoader.getInstance().getLaunchArguments(false);
			for (int i = 0; i + 1 < args.length; i++) {
				if ("--uuid".equals(args[i])) {
					net.veloclient.velo.config.VeloPaths.setAccount(args[i + 1]);
				}
			}
		}
		// A Cloud Sync restore waiting for this start goes in before anything reads its settings.
		net.veloclient.velo.client.cloud.CloudSync.applyPendingAtStartup();
		net.veloclient.velo.client.modules.performance.PerformanceBoostModule.checkForNewProfile(); // before anything writes options.txt
		// 26.2+: Vulkan is the default on dedicated GPUs (VulkanDefault*Mixin); here only a forced OpenGL is given back.
		net.veloclient.velo.client.modules.performance.AutoVulkan.beforeOptionsLoad();
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents.CLIENT_STARTED.register(
				client -> net.veloclient.velo.client.modules.performance.AutoVulkan.onStarted());
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(
				client -> net.veloclient.velo.client.modules.performance.MobTickCache.tick());
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(
				net.veloclient.velo.client.report.SpikeRecorder::tick);
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(
				client -> net.veloclient.velo.client.cloud.CloudSync.tick());
		// the place behind the title screen (26.2): remembers your best recent spot while you play
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(
				client -> net.veloclient.velo.client.lobby.Lobby.tick());
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(
				net.veloclient.velo.client.devtools.StartupTimer::tick);
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(
				client -> net.veloclient.velo.client.cosmetics.LockerFileSync.tick());
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(
				client -> net.veloclient.velo.client.report.BugReporter.snapshotTick());
		// the Velo team's questions about this player's bug reports (toast -> answer window)
		// Offline ("cracked") accounts: modules stay off (checked now, then every two seconds).
		net.veloclient.velo.client.network.AccountCheck.evaluate();
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(
				client -> net.veloclient.velo.client.network.AccountCheck.tick());
		net.veloclient.velo.client.report.ReportQuestions.start();
		net.veloclient.velo.client.util.TextureMemory.init();
		// Velo's own GPU pipelines compile while the world loads, not at the first own name tag / cosmetic
		boolean[] pipelinesWarm = {false};
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (client.player == null) {
				pipelinesWarm[0] = false;
			} else if (!pipelinesWarm[0]) {
				pipelinesWarm[0] = true;
				net.veloclient.velo.client.modules.performance.GpuTextMeshes.warm();
				net.veloclient.velo.client.cosmetics.render.GpuCosmetics.warm();
			}
		});
		// AWT windows left open (a file picker, a folder opener - Velo's or another mod's) keep AWT's non-daemon threads alive
		// after the game ends, so Java can't exit and Minecraft's shutdown watchdog writes a "crash" (reports 2026-11-28:
		// AWT-EventQueue-0 / AWT-Shutdown still running). Closing them lets AWT shut itself down.
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
			try {
				if (!java.awt.GraphicsEnvironment.isHeadless()) {
					for (java.awt.Window window : java.awt.Window.getWindows()) {
						window.dispose();
					}
				}
			} catch (Throwable ignored) {
				// no AWT here
			}
		});
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents.CLIENT_STOPPING.register(
				client -> {
					net.veloclient.velo.client.cloud.CloudSync.onStop();
					net.veloclient.velo.profile.VeloProfileManager.flushPending();
				});
		// The launcher's Stop / Relaunch asks the game to close instead of killing it (saves the world).
		net.veloclient.velo.client.util.CloseRequest.register();
		// Velo party voice: join a party and you're in voice (encrypted, through the Velo relay).
		net.veloclient.velo.client.voice.VoiceGame.init();
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents.CLIENT_STOPPING.register(
				client -> net.veloclient.velo.client.voice.VoiceChat.shutdown());
		// Your real ping (tab list row, Ping HUD) - servers often send fake per-player pings.
		net.veloclient.velo.client.util.OwnPing.register();
		// Before any profile loads: saved keybinds convert between GLFW (<26.3) and SDL (26.3+) codes.
		net.veloclient.velo.profile.ModuleStateStore.currentKeyFormat = net.veloclient.velo.client.util.Keys.format();
		net.veloclient.velo.profile.ModuleStateStore.keyConverter = net.veloclient.velo.client.util.Keys::convert;
		//? if <1.21.11 {
		/*net.veloclient.velo.client.render.gizmo.GizmoDrawing.init();
		*///?}
		// Velo is the mod list: mods' Mod Menu settings screens load without Mod Menu installed.
		net.veloclient.velo.client.mods.ModMenuApiShim.install();
		registerModules();
		loadAddons();
		HudManager.register();
		net.veloclient.velo.client.sound.VeloUiSounds.register();
		VeloKeybinds.register();
		net.veloclient.velo.client.keybind.MenuKeySync.register();
		net.veloclient.velo.client.util.ClassWarmup.register();
		net.veloclient.velo.client.util.MemoryTrim.register();
		net.veloclient.velo.client.devtools.SkyboxSmoke.register();
		net.veloclient.velo.client.devtools.DrawerTour.register();
		net.veloclient.velo.client.devtools.UiShots.register();
		net.veloclient.velo.client.devtools.ContentShots.register();
		net.veloclient.velo.client.devtools.IntroShots.register();
		net.veloclient.velo.client.devtools.DrawerBench.register();
		net.veloclient.velo.client.devtools.FullBrightTest.register();
		net.veloclient.velo.client.devtools.PortSmoke.register();
		net.veloclient.velo.client.devtools.LockerSmoke.register();
		net.veloclient.velo.client.devtools.TierTagTest.register();
		net.veloclient.velo.client.util.PerfTelemetry.register();
		net.veloclient.velo.client.util.FontWarmup.register();
		net.veloclient.velo.client.util.StuckButtons.register();
		net.veloclient.velo.client.report.FreezeWatchdog.register();
		net.veloclient.velo.client.report.SessionEvents.register();
		net.veloclient.velo.client.util.MemoryStatsRecorder.start();
		CapeFeatureRenderer.register();
		net.veloclient.velo.client.cosmetics.render.WingsFeatureRenderer.register();
		net.veloclient.velo.client.cosmetics.render.WearFeatureRenderer.register();
		net.veloclient.velo.client.cosmetics.render.AuraFeatureRenderer.register();
		net.veloclient.velo.client.cosmetics.render.EmoteFxRenderer.register();
		net.veloclient.velo.client.cosmetics.render.KillFxRenderer.register();
		net.veloclient.velo.client.network.RewardsReporter.register();
		registerSocialOverlay();
		net.veloclient.velo.client.social.PartyFollow.register();
		net.veloclient.velo.client.social.PartyVoice.register();
		net.veloclient.velo.client.social.PartyCommand.register();
		net.veloclient.velo.client.social.VeloCommands.register();
		net.veloclient.velo.client.gui.title.LastServer.register();
		net.veloclient.velo.client.util.ObfuscatedWarmup.register();
		net.veloclient.velo.client.stats.PlayTimeDays.register();
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(
				client -> {
					net.veloclient.velo.client.cosmetics.AnimatedCapeAsset.tickAll();
					net.veloclient.velo.client.cosmetics.GazeCapes.tick();
					net.veloclient.velo.client.cosmetics.SnowGlobeCapes.tick();
				});
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(
				net.veloclient.velo.client.gui.RemoteTextureLoader::tick);
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(
				net.veloclient.velo.client.util.HeapPressureGuard::tick);
		// PvP trackers and Anti Farm Lag (each does nothing while its modules are off).
		net.veloclient.velo.client.pvp.CombatTracker.register();
		net.veloclient.velo.client.pvp.FightTracker.register();
		net.veloclient.velo.client.clips.AutoClips.register();
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(
				client -> net.veloclient.velo.client.hosting.WorldHosting.tickPending());
		net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents.DISCONNECT.register(
				(handler, client) -> net.veloclient.velo.client.hosting.WorldHosting.onWorldLeft());
		net.veloclient.velo.client.serverpacks.GameSession.register();
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.START_CLIENT_TICK.register(
				client -> net.veloclient.velo.client.modules.pvp.OldAnimationsModule.tick());
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(client -> {
			net.veloclient.velo.client.pvp.CombatTracker.tick();
			net.veloclient.velo.client.pvp.FightTracker.tick();
			net.veloclient.velo.client.serverpacks.GameSession.get().tick(net.veloclient.velo.client.modules.hud.ServerOverlaysModule.active());
			net.veloclient.velo.client.pvp.EnemyTracker.tick();
			net.veloclient.velo.client.pvp.TotemPopTracker.tick();
			net.veloclient.velo.client.modules.performance.AntiFarmLagModule.tickAll();
			net.veloclient.velo.client.modules.pvp.HitColorModule.tickAll();
			net.veloclient.velo.client.modules.debug.BetterF3Module.tickShortcuts();
			net.veloclient.velo.client.modules.pvp.DamageNumbersModule.tickAll();
			net.veloclient.velo.client.pvp.ServerHealth.tick();
			net.veloclient.velo.client.worldmap.PartyLocator.tick();
			net.veloclient.velo.client.social.PartyFollow.tick();
			net.veloclient.velo.client.social.PartyVoice.tick();
		});
		net.veloclient.velo.client.profile.VeloProfileStore.loadActiveDeferred();
		// shader packs: this profile's pack from Video Settings > Shader Packs (or none), after the module profile above
		net.veloclient.velo.client.gui.shaders.ShaderPackSelection.restoreOnFirstTick();
		// Previously only loaded lazily the first time the Crosshair select
		// screen was opened, so the persisted "equipped" crosshair never
		// actually rendered on a fresh launch - CustomCrosshairModule reads
		// CrosshairManager.equipped() every frame, which stayed null until
		// then, until the user opened that screen (which happened to load
		// it) at least once.
		net.veloclient.velo.client.crosshair.CrosshairManager.loadLibrary();
		ModuleRegistry.exportManifest();
		AnticheatTestController.initIfEnabled();
		net.veloclient.velo.client.devtools.ScreenshotTour.initIfRequested();
		//? if >=26.2 {
		/*net.veloclient.velo.client.devtools.TitleShots.initIfRequested();
		*///?}
		net.veloclient.velo.client.devtools.CosmeticsBench.register();
		net.veloclient.velo.client.devtools.CrowdBench.register();
		net.veloclient.velo.client.devtools.SpawnBench.register();
		net.veloclient.velo.client.devtools.BenchScene.register();
		net.veloclient.velo.client.devtools.ParticleBench.register();
		net.veloclient.velo.client.devtools.ShaderBench.register();
		net.veloclient.velo.client.devtools.ServerBench.register();
		net.veloclient.velo.client.devtools.MoveBench.register();
		net.veloclient.velo.client.devtools.SparkBench.register();
		net.veloclient.velo.client.devtools.ModuleABBench.register();
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(
				net.veloclient.velo.client.modules.performance.HudCacheTuner::tick);
		net.veloclient.velo.client.devtools.FarmBench.register();
		net.veloclient.velo.client.devtools.ItemBench.register();
		net.veloclient.velo.client.devtools.QuitBench.register();
		net.veloclient.velo.client.devtools.FontBench.register();
		VeloClient.LOGGER.info("Velo Client ready ({} modules registered)", ModuleRegistry.all().size());
	}

	/**
	 * Runs every installed add-on (see {@link net.veloclient.velo.client.addon.VeloAddon}) - e.g.
	 * the optional "Velo Client Addons" jar with the experimental modules. Before the profile loads,
	 * so their saved state restores like any built-in module's. One broken add-on is logged and
	 * skipped rather than taking the client down with it.
	 */
	private void loadAddons() {
		// The features that started in the dev build (pets, notes, storage, bridge...) register here, like an add-on.
		try {
			Class.forName("net.veloclient.velo.dev.VeloDev").asSubclass(net.veloclient.velo.client.addon.VeloAddon.class)
					.getDeclaredConstructor().newInstance().onVeloInitialize();
			VeloClient.LOGGER.info("Loaded the Velo Client feature modules");
		} catch (ClassNotFoundException missing) {
			// not packed (a stripped-down build)
		} catch (Throwable t) {
			VeloClient.LOGGER.error("Velo Client feature modules failed to initialize", t);
		}
		// Dev builds only (src/dev): features that aren't released yet.
		try {
			Class.forName("net.veloclient.velo.preview.VeloPreview").asSubclass(net.veloclient.velo.client.addon.VeloAddon.class)
					.getDeclaredConstructor().newInstance().onVeloInitialize();
			VeloClient.LOGGER.info("Loaded the guide, menu and interface sound features");
		} catch (ClassNotFoundException missing) {
			// a release build
		} catch (Throwable t) {
			VeloClient.LOGGER.error("Preview features failed to initialize", t);
		}
		for (var container : net.fabricmc.loader.api.FabricLoader.getInstance()
				.getEntrypointContainers(net.veloclient.velo.client.addon.VeloAddon.ENTRYPOINT, net.veloclient.velo.client.addon.VeloAddon.class)) {
			try {
				container.getEntrypoint().onVeloInitialize();
				VeloClient.LOGGER.info("Loaded Velo add-on {}", container.getProvider().getMetadata().getId());
			} catch (Throwable t) {
				VeloClient.LOGGER.error("Velo add-on {} failed to initialize", container.getProvider().getMetadata().getId(), t);
			}
		}
	}

	/**
	 * Friend popups: drawn on the HUD while playing (see HudManager) and on top of every screen,
	 * where the mouse is free so they can be clicked - a click that lands on a popup is consumed
	 * before the screen underneath sees it.
	 */
	/** Options > Skin Customization gets a "Velo Skins" button (manage and switch skins). */
	private static void addSkinsButton(net.minecraft.client.gui.screen.Screen screen, int width) {
		//? if <26.1 {
		boolean skinOptions = screen instanceof net.minecraft.client.gui.screen.option.SkinOptionsScreen;
		//?} else {
		/*boolean skinOptions = screen instanceof net.minecraft.client.gui.screens.options.SkinCustomizationScreen;
		*///?}
		if (!skinOptions) {
			return;
		}
		var button = new net.veloclient.velo.client.gui.widget.VeloButton(width - 112, 6, 106, 20, net.minecraft.text.Text.literal("Velo Skins  >"),
				b -> net.minecraft.client.MinecraftClient.getInstance().setScreen(new net.veloclient.velo.client.gui.VeloSkinsScreen(screen))).primary();
		//? if <26.1 {
		net.fabricmc.fabric.api.client.screen.v1.Screens.getButtons(screen).add(button);
		//?} else {
		/*net.fabricmc.fabric.api.client.screen.v1.Screens.getWidgets(screen).add(button);
		*///?}
	}

	/** First title screen after a crash: offer to send the crash report. */
	private static void offerCrashReport(net.minecraft.client.MinecraftClient client, net.minecraft.client.gui.screen.Screen screen) {
		if (!(screen instanceof net.minecraft.client.gui.screen.TitleScreen)) {
			return;
		}
		java.nio.file.Path crash = net.veloclient.velo.client.report.CrashCheck.pendingCrash();
		if (crash != null) {
			client.execute(() -> client.setScreen(new net.veloclient.velo.client.gui.BugReportScreen(screen, crash)));
		}
	}

	private void registerSocialOverlay() {
		// LiveSwitch leaves the mods Velo depends on alone, also from its own key and commands.
		net.veloclient.velo.client.mods.LiveSwitchBridge.guard();
		net.veloclient.velo.client.mods.LiveSwitchBridge.refreshAsync(null);
		net.veloclient.velo.client.social.SocialNotifications.register();
		// Velo's Statistics and Controls screens replace vanilla's.
		net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
			net.veloclient.velo.client.gui.VeloStatsScreen.maybeReplace(client, screen);
			net.veloclient.velo.client.gui.VeloSwitchboardScreen.maybeReplace(client, screen);
			net.veloclient.velo.client.gui.VeloKeybindsScreen.maybeReplace(client, screen);
			net.veloclient.velo.client.gui.VeloAdvancementsScreen.maybeReplace(client, screen);
			net.veloclient.velo.client.gui.packs.VeloPacksScreen.maybeReplace(client, screen);
			net.veloclient.velo.client.gui.servers.VeloServers.afterInit(client, screen);
			addSkinsButton(screen, scaledWidth);
			net.veloclient.velo.client.gui.shaders.ShaderPacksScreen.addVideoButton(screen, scaledWidth);
			offerCrashReport(client, screen);
		});
		net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
			net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.afterRender(screen).register((s, context, mouseX, mouseY, tickDelta) -> {
				// A resized inventory (Inventory Size): its overlay follows its units, notifications stay in the window's.
				float scale = net.veloclient.velo.client.modules.qol.InventoryScale.of(s);
				//? if <1.21.5 {
				/*int innerX = (int) (mouseX / scale), innerY = (int) (mouseY / scale), outerX = mouseX, outerY = mouseY;
				*///?} else {
				int innerX = mouseX, innerY = mouseY, outerX = (int) (mouseX * scale), outerY = (int) (mouseY * scale);
				//?}
				net.veloclient.velo.client.modules.qol.InventoryScale.overlay(s, context,
						() -> net.veloclient.velo.client.modules.qol.ShulkerPreview.render(s, context, innerX, innerY));
				if (net.veloclient.velo.client.util.MenuWarmup.isLoadingScreen(s)) {
					net.veloclient.velo.client.util.MenuWarmup.afterLoadingFrame(s, context);
				}
				net.veloclient.velo.client.social.NotificationOverlay.renderOverScreen(s, context, outerX, outerY);
			});
			//? if <1.21.5 {
			/*net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents.allowMouseClick(screen).register((s, x, y, button) ->
					!net.veloclient.velo.client.modules.qol.ShulkerPreview.click(s, x, y, button));
			net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents.allowKeyPress(screen).register((s, key, scancode, modifiers) ->
					!(key == net.veloclient.velo.client.util.Keys.ESCAPE && net.veloclient.velo.client.modules.qol.ShulkerPreview.escape(s)));
			net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents.allowMouseClick(screen).register((s, x, y, button) ->
					!net.veloclient.velo.client.social.NotificationOverlay.click(x * net.veloclient.velo.client.modules.qol.InventoryScale.of(s),
							y * net.veloclient.velo.client.modules.qol.InventoryScale.of(s)));
			*///?} else {
			net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents.allowMouseClick(screen).register((s, click) ->
					!net.veloclient.velo.client.modules.qol.ShulkerPreview.click(s, click.x(), click.y(), click.button()));
			net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents.allowKeyPress(screen).register((s, key) ->
					!(key.key() == net.veloclient.velo.client.util.Keys.ESCAPE && net.veloclient.velo.client.modules.qol.ShulkerPreview.escape(s)));
			net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents.allowMouseClick(screen).register((s, click) ->
					!net.veloclient.velo.client.social.NotificationOverlay.click(click.x() * net.veloclient.velo.client.modules.qol.InventoryScale.of(s),
							click.y() * net.veloclient.velo.client.modules.qol.InventoryScale.of(s)));
			//?}
		});
	}

	private void registerModules() {
		// PvP
		ModuleRegistry.register(new net.veloclient.velo.client.modules.pvp.OldAnimationsModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.pvp.TierTaggerModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.pvp.ItemPositionModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.rendering.HoldUpItemsModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.rendering.ParticleSizeModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.rendering.ColorGradingModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.pvp.HitColorModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.pvp.HitParticlesModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.pvp.CooldownsModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.pvp.HealthIndicatorModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.pvp.EnemyEffectsModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.pvp.EnemyHungerModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.pvp.TargetHudModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.pvp.OpponentArmorModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.pvp.ComboCounterModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.pvp.ReachDisplayModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.pvp.PotCounterModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.pvp.DamageNumbersModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.pvp.HitSoundsModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.pvp.AutoGgModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.pvp.HeightLimitModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.pvp.SpeedHudModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.pvp.DirectionHudModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.pvp.ArrowCounterModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.pvp.LowHealthWarningModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.pvp.LowFireModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.pvp.FightRecapModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.qol.ClipsModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.qol.PartyPingModule());
		ModuleRegistry.register(new net.veloclient.velo.client.voice.VoiceChatModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.qol.ChatTweaksModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.qol.ChatTabsModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.qol.ChatShortcutsModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.redstone.HopperSpeedModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.redstone.FastGrowModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.qol.FlySpeedModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.qol.PhantomModule());
		net.veloclient.velo.client.redstone.RedstoneMode.init();
		ModuleRegistry.register(new net.veloclient.velo.client.modules.hud.ServerOverlaysModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.hud.PlayerLevelsModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.servertools.GameModePresetsModule());
		// HUD / QoL (section 6.2)
		ModuleRegistry.register(new net.veloclient.velo.client.modules.hud.HudStyleModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.cosmetics.WingsCosmeticsModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.cosmetics.AuraCosmeticsModule());
		ModuleRegistry.register(new FpsCounterModule());
		ModuleRegistry.register(new PingDisplayModule());
		ModuleRegistry.register(new CoordinatesModule());
		ModuleRegistry.register(new ClockModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.hud.MediaPlayerModule());
		ModuleRegistry.register(new ArmorDurabilityModule());
		ModuleRegistry.register(new PotionTimersModule());
		ModuleRegistry.register(new HeldItemModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.hud.TotemCounterModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.hud.InventoryHudModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.hud.MiniPlayerModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.hud.ModuleListModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.hud.ServerDisplayModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.hud.CustomLinesModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.hud.CustomImageModule());
		// the Video Player became the Velo Browser (same module id: it keeps its on/off state)
		ModuleRegistry.register(new net.veloclient.velo.client.browser.BrowserModule());
		ModuleRegistry.register(new net.veloclient.velo.client.lyrics.LyricsModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.pvp.TotemPopsModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.pvp.NoTotemPopModule());
		ModuleRegistry.register(new KeystrokesModule());
		ModuleRegistry.register(new MouseButtonsModule());
		net.veloclient.velo.client.worldmap.WorldMap.register();
		net.veloclient.velo.client.worldmap.WorldMapKeys.register();
		ModuleRegistry.register(new net.veloclient.velo.client.worldmap.WorldMapModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.hud.HeartsModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.hud.HungerModule());
		net.veloclient.velo.client.util.AppleSkinCompat.vetoFoodOverlays(net.veloclient.velo.client.modules.hud.HungerModule::ownsFoodOverlay);
		ModuleRegistry.register(new net.veloclient.velo.client.modules.hud.ArmorBarModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.hud.XpBarModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.hud.HotbarModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.hud.HotbarLayoutModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.hud.ChatLayoutModule());
		ModuleRegistry.register(new ActionBarLogModule());
		ModuleRegistry.register(new SessionStatsModule());
		ModuleRegistry.register(new WaypointsModule());
		ModuleRegistry.register(new ScoreboardHudModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.hud.BossBarModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.qol.ShulkerPreviewModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.qol.OwnNameTagModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.debug.BetterF3Module());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.servertools.SpawnRadiusModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.servertools.SimulationDistanceModule());
		ModuleRegistry.register(new ToggleSprintModule());
		ModuleRegistry.register(new ToggleSneakModule());
		ModuleRegistry.register(new ZoomModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.qol.CenteredInventoryModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.qol.InventoryScaleModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.performance.C2meModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.performance.AlternateCurrentModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.performance.CosmeticsQualityModule());
		ModuleRegistry.register(new CustomCrosshairModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.qol.AttackIndicatorModule());
		ModuleRegistry.register(new MinimapModule());
		ModuleRegistry.register(new FreeLookModule());
		ModuleRegistry.register(new NickHiderModule());
		ModuleRegistry.register(new SmallCapsModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.qol.FriendsModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.qol.EmojiChatModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.qol.SoundVolumeModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.rendering.HideFoliageModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.rendering.NoBreakParticlesModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.rendering.AntiDeepslateModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.qol.AntiCoordsLeakModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.qol.AntiCrasherModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.performance.SeamlessReloadModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.qol.VeloLoadingScreenModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.rendering.ContainerAnimationsModule());
		//? if >=26.4 {
		/*// 26.4's renderer isn't hosted by the shader stack yet (pass API, parameterised pipelines): an entry that says so
		ModuleRegistry.register(new net.veloclient.velo.client.modules.rendering.VeloShadersInfoModule());
		*///?} else if >=26.2 {
		/*ModuleRegistry.register(new net.veloclient.velo.client.modules.rendering.VeloShadersModule());
		net.veloclient.velo.client.modules.rendering.VeloShadersModule.registerPack();
		// Shader packs on Vulkan (experimental, shaderpack/java): Video Settings > Shader Packs... picks one
		try {
			ModuleRegistry.register((net.veloclient.velo.module.Module) Class.forName("net.veloclient.velo.shaderpack.runtime.ShaderPackModule")
					.getDeclaredConstructor().newInstance());
		} catch (ClassNotFoundException ignored) {
			// release build or another version
		} catch (ReflectiveOperationException | LinkageError e) {
			net.veloclient.velo.VeloClient.LOGGER.warn("Shader packs module unavailable", e);
		}
		*///?} else if >=26.1 {
		/*// Velo Shaders' screen passes (VeloShadersModule.SCREEN_PASSES_ONLY)
		ModuleRegistry.register(new net.veloclient.velo.client.modules.rendering.VeloShadersModule());
		net.veloclient.velo.client.modules.rendering.VeloShadersModule.registerPack();
		// Shader packs on Velo's own Vulkan renderer (dev builds: shaderpack/java261); it refuses packs without that renderer
		try {
			ModuleRegistry.register((net.veloclient.velo.module.Module) Class.forName("net.veloclient.velo.shaderpack.runtime.ShaderPackModule")
					.getDeclaredConstructor().newInstance());
		} catch (ClassNotFoundException ignored) {
			// release build
		} catch (ReflectiveOperationException | LinkageError e) {
			net.veloclient.velo.VeloClient.LOGGER.warn("Shader packs module unavailable", e);
		}
		*///?} else if >=1.21.11 {
		// Velo Shaders' screen passes (VeloShadersModule.SCREEN_PASSES_ONLY)
		ModuleRegistry.register(new net.veloclient.velo.client.modules.rendering.VeloShadersModule());
		net.veloclient.velo.client.modules.rendering.VeloShadersModule.registerPack();
		// Shader packs on Velo's own Vulkan renderer (dev builds: shaderpack/java + java261, Yarn-renamed); refused without it
		try {
			ModuleRegistry.register((net.veloclient.velo.module.Module) Class.forName("net.veloclient.velo.shaderpack.runtime.ShaderPackModule")
					.getDeclaredConstructor().newInstance());
		} catch (ClassNotFoundException ignored) {
			// release build
		} catch (ReflectiveOperationException | LinkageError e) {
			net.veloclient.velo.VeloClient.LOGGER.warn("Shader packs module unavailable", e);
		}
		//?} else {
		/*// no Vulkan renderer that can host them: an entry that says so instead of a missing module
		ModuleRegistry.register(new net.veloclient.velo.client.modules.rendering.VeloShadersInfoModule());
		*///?}

		// Rendering
		ModuleRegistry.register(new TntTimerModule());
		ModuleRegistry.register(new BlockOutlineModule());
		ModuleRegistry.register(new TimeWeatherFogModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.rendering.ClearLiquidsModule());

		// Cosmetics (section 6.5)
		ModuleRegistry.register(new CapeCosmeticsModule());
		ModuleRegistry.register(new KillEffectsModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.cosmetics.EmotesModule());
		ModuleRegistry.register(new VeloNetworkModule());

		// Performance (section 6.1)
		ModuleRegistry.register(new FrameTimeGraphModule());
		ModuleRegistry.register(new MemoryMonitorModule());
		ModuleRegistry.register(new GpuUtilizationModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.performance.CpuUtilizationModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.performance.NetworkTrafficModule(true));
		ModuleRegistry.register(new net.veloclient.velo.client.modules.performance.NetworkTrafficModule(false));
		ModuleRegistry.register(new ParticleLimiterModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.performance.AntiFarmLagModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.performance.TntOptimizerModule());
		if (net.veloclient.velo.client.modules.performance.GpuHeldMeshes.supported()) {
			ModuleRegistry.register(new net.veloclient.velo.client.modules.performance.GpuMeshesModule());
		}
		ModuleRegistry.register(new PerformanceBoostModule());
		ModuleRegistry.register(new RenderCullingModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.performance.ShaderCacheModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.performance.EntityDetailModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.performance.SizeLodModule());
		ModuleRegistry.register(new MotionBlurModule());
		if (net.veloclient.velo.client.modules.rendering.SkyboxModule.supported()) {
			ModuleRegistry.register(new net.veloclient.velo.client.modules.rendering.SkyboxModule());
		}
		ModuleRegistry.register(new FullBrightModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.performance.NoTextureModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.performance.NoLightModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.performance.DistantDetailModule());
		ModuleRegistry.register(new FovModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.rendering.ScreenStretchModule());
		ModuleRegistry.register(new InputSamplerModule());
		ModuleRegistry.register(new net.veloclient.velo.client.modules.performance.LowLatencyModule());

		// Utility
		ModuleRegistry.register(new CopyCoordinatesModule());
		ModuleRegistry.register(new CommandKeybindsModule());
		ModuleRegistry.register(new AutoReconnectModule());
		ModuleRegistry.register(new SessionAutoFixerModule());

		// Server Tools (section 6.3)
		ModuleRegistry.register(new EntityCountOverlayModule());
		ModuleRegistry.register(new ChunkBorderOverlayModule());
		ModuleRegistry.register(new ChunkLoadProfilerModule());
		ModuleRegistry.register(new HitboxVisualizerModule());
		ModuleRegistry.register(new WorldBorderVisualizerModule());
		ModuleRegistry.register(new LightLevelOverlayModule());
		ModuleRegistry.register(new TpsTickGraphModule());
		ModuleRegistry.register(new PacketTrafficMonitorModule());
		ModuleRegistry.register(new ParticleDebugOverlayModule());
		ModuleRegistry.register(new ClientLogViewerModule());
		ModuleRegistry.register(new BackgroundQueueModule());

		// Debug (section 6.4)
		ModuleRegistry.register(new ResourceReloadHotkeyModule());
		ModuleRegistry.register(new KeybindConflictCheckerModule());
		ModuleRegistry.register(new LookingAtInspectorModule());
		ModuleRegistry.register(new ModuleProfilerOverlayModule());
	}
}
