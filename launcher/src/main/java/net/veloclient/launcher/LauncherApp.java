package net.veloclient.launcher;

import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.ParallelTransition;
import javafx.animation.TranslateTransition;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.effect.DropShadow;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.RadialGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.Polyline;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import javafx.util.Duration;
import net.veloclient.launcher.auth.AuthSession;
import net.veloclient.launcher.auth.MicrosoftAuth;
import net.veloclient.launcher.auth.MinecraftSession;
import net.veloclient.launcher.auth.SkinFetcher;
import net.veloclient.launcher.data.QuickLaunchStore;
import net.veloclient.launcher.data.SavedServer;
import net.veloclient.launcher.data.SavedServerStore;
import net.veloclient.launcher.data.VeloPaths;
import net.veloclient.launcher.instance.BuiltinIcons;
import net.veloclient.launcher.instance.Instance;
import net.veloclient.launcher.instance.InstanceIcon;
import net.veloclient.launcher.instance.InstancePaths;
import net.veloclient.launcher.instance.InstanceStore;
import net.veloclient.launcher.instance.ProfileArchive;
import net.veloclient.launcher.instance.RunningInstanceManager;
import net.veloclient.launcher.launch.FabricApiInstaller;
import net.veloclient.launcher.launch.GameJars;
import net.veloclient.launcher.launch.GameLauncher;
import net.veloclient.launcher.launch.GameVersion;
import net.veloclient.launcher.launch.LaunchProgressListener;
import net.veloclient.launcher.net.ServerPinger;
import net.veloclient.launcher.theme.LauncherTheme;
import net.veloclient.launcher.theme.ThemeStore;
import net.veloclient.launcher.ui.AccountProfileView;
import net.veloclient.launcher.ui.CosmeticsView;
import net.veloclient.launcher.ui.DialogStyling;
import net.veloclient.launcher.ui.ErrorDialog;
import net.veloclient.launcher.ui.IconColorExtractor;
import net.veloclient.launcher.ui.InstanceDetailView;
import net.veloclient.launcher.ui.InstanceEditDialog;
import net.veloclient.launcher.ui.InstanceSettingsDialog;
import net.veloclient.launcher.ui.ParticleBackground;
import net.veloclient.launcher.ui.PlayerHeadView;
import net.veloclient.launcher.ui.PlayerSkin3DView;
import net.veloclient.launcher.ui.RunningInstanceView;
import net.veloclient.launcher.ui.ServerEditDialog;
import net.veloclient.launcher.ui.ServerFaviconCache;
import net.veloclient.launcher.ui.SignInDialog;
import net.veloclient.launcher.ui.ThemeEditorView;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Standalone launcher shell (design spec section 4): a Minecraft-style
 * animated title screen for Home, plus Profiles/Mods/Cosmetics/Server
 * Profiles/Settings/Theme Editor sections behind a sidebar. Reads/writes the
 * exact same {@code ~/.velo-client/} files as the in-game mod (manifest.json,
 * profiles/*.json, config/theme.json), and signs in for real via the
 * Microsoft device-code flow ({@code net.veloclient.launcher.auth}) - see
 * README.md for how the client id is obtained.
 *
 * <p>"Profiles" here means named mod+version loadouts (an {@link Instance}:
 * icon, name, one of the 3 supported Minecraft versions, its own isolated
 * mods folder) - not the in-game mod's {@code ServerProfile} safe-mode
 * presets, which live under the separate "Server Profiles" section
 * ({@link #showServerProfiles()}) and are unrelated.
 *
 * <p>This app *is* the launcher: pressing Play on a profile downloads
 * whatever that Minecraft version + Fabric need (via
 * {@code net.veloclient.launcher.launch}) and starts the JVM directly - it
 * never shells out to or installs into the official Minecraft Launcher.
 */
public final class LauncherApp extends Application {

	/**
	 * Public-client Azure AD application id (design spec section 4's account
	 * sign-in). This value is not a secret - it identifies the app, not the
	 * user - so it's fine to compile it in. Registering your own is free; see
	 * README.md.
	 */
	private static final String MICROSOFT_CLIENT_ID = "6cc50134-1c8d-43dc-9265-e107d0540248";
	private LauncherTheme theme;
	private BorderPane root;
	/** The scene's root: the window ({@link #root}) with room for cards over it, like the first-start import prompt. */
	private StackPane layers;
	private StackPane content;
	/** The page on screen, and the one fading out behind a page switch (see setContent). */
	private Node pageNode;
	private Node leavingPage;
	private javafx.animation.Animation leavingFade;
	private Stage stage;
	private ParticleBackground background;
	private MinecraftSession session;
	/** Which profile the home screen's carousel is showing - an index into {@link #orderedProfilesForHome()}, clamped back to range whenever the profile list changes (e.g. after a delete). */
	private int homeProfileIndex = 0;
	private net.veloclient.launcher.ui.RidgelineView homeScenery;
	private StackPane homePlayerHolder;
	/** The launch target Play currently starts (see {@link #currentTarget()}). */
	private HomeLaunchTarget homeCurrentTarget;

	/** Startup timing (System.nanoTime): main entered, JavaFX start(), window shown (splash), Home built. */
	private static long mainAt;
	private static long startAt;
	private static long shownAt;
	private static long homeAt;
	/** Covers the window while Home is built at startup, then reveals it (see {@link #finishStartup}). */
	private net.veloclient.launcher.ui.LauncherSplash splash;

	private static volatile String cliLaunch;

	public static void main(String[] args) {
		// A newer launcher unpacked by the installer-free update: start that one instead (before any window).
		if (net.veloclient.launcher.launch.AppUpdate.hop(args)) {
			return; // the newer version ran (and has ended)
		}
		mainAt = System.nanoTime();
		LauncherLog.install();
		// Linux: AWT (clipboard, browser fallback) must load the same GTK 3 as JavaFX - mixing in GTK 2 aborts the whole process.
		if (System.getProperty("jdk.gtk.version") == null) {
			System.setProperty("jdk.gtk.version", "3");
		}
		NativeCrashCheck.scan();
		// Under Wayland the compositor already presents tear-free; JavaFX's own vsync on top only makes the
		// NVIDIA driver leak ~4x faster per frame under XWayland (see RenderGate).
		if ("wayland".equalsIgnoreCase(System.getenv("XDG_SESSION_TYPE")) && System.getProperty("prism.vsync") == null) {
			System.setProperty("prism.vsync", "false");
		}
		// Performance mode: half the frames - half the GPU work (and half the driver leak, see RenderGate).
		if (net.veloclient.launcher.data.LauncherSettings.get().performanceMode && System.getProperty("javafx.animation.pulse") == null) {
			System.setProperty("javafx.animation.pulse", "30");
		}
		// --launch <profile id or name>: start that profile right away (scripts, AI agents) - also through a running launcher
		// AI agents add --ai (local API, hidden by the AI Access setting), --hidden / --visible and --ai-port <n>: only that
		// launch gets the AI flags, so a normal copy of the same profile keeps working next to it.
		StringBuilder cliFlags = new StringBuilder();
		for (int i = 0; i < args.length; i++) {
			if (args[i].equals("--launch") && i + 1 < args.length) {
				cliLaunch = args[i + 1];
			} else if (args[i].equals("--ai") || args[i].equals("--hidden") || args[i].equals("--visible")) {
				cliFlags.append(' ').append(args[i]);
			} else if (args[i].equals("--ai-port") && i + 1 < args.length) {
				cliFlags.append(" --ai-port ").append(args[i + 1]);
			}
		}
		if (cliLaunch != null) {
			cliLaunch = cliLaunch + "\t" + cliFlags.toString().strip();
			SingleInstance.message = "launch " + cliLaunch;
		}
		// Started by an update (UpdateService.relaunch): wait until the old launcher process has really ended, then take
		// the single-instance lock - retried for a while, so a slow-closing old launcher can't make this one quit.
		long afterUpdate = -1;
		for (int i = 0; i < args.length - 1; i++) {
			if (args[i].equals("--after-update")) {
				try {
					afterUpdate = Long.parseLong(args[i + 1].strip());
				} catch (NumberFormatException ignored) {
					// not a pid
				}
			}
		}
		if (afterUpdate > 0) {
			net.veloclient.launcher.launch.UpdateService.log("[start] " + AppVersion.VERSION + " started after an update (hop "
					+ System.getProperty("velo.appHop") + "), waiting for the old launcher (pid " + afterUpdate + ")");
			long waitStart = System.currentTimeMillis();
			var old = ProcessHandle.of(afterUpdate);
			if (old.isPresent()) {
				try {
					old.get().onExit().get(30, java.util.concurrent.TimeUnit.SECONDS);
				} catch (Exception e) {
					net.veloclient.launcher.launch.UpdateService.log("[start] old launcher still running after 30 s (" + e + ")");
				}
			}
			net.veloclient.launcher.launch.UpdateService.log("[start] old launcher gone after " + (System.currentTimeMillis() - waitStart) + " ms");
			boolean got = false;
			for (int attempt = 0; attempt < 40 && !got; attempt++) {
				got = SingleInstance.acquire();
				if (!got) {
					try {
						Thread.sleep(250);
					} catch (InterruptedException e) {
						Thread.currentThread().interrupt();
					}
				}
			}
			net.veloclient.launcher.launch.UpdateService.log("[start] single-instance lock " + (got ? "taken" : "still held - starting anyway"));
		} else if (System.getProperty("velo.launcherTour") == null && !SingleInstance.acquire()) {
			LauncherLog.info("Launcher already running - brought it to the front instead of starting a second one");
			System.exit(0);
		}
		ClassPreloader.start();
		launch(args);
	}

	@Override
	public void start(Stage stage) {
		// A Store cloak's art changed on the server and the library copy was swapped: drop its decoded frames, redraw.
		java.util.concurrent.atomic.AtomicBoolean redrawQueued = new java.util.concurrent.atomic.AtomicBoolean();
		net.veloclient.launcher.data.StorePurchase.onArtReplaced = id -> {
			javafx.application.Platform.runLater(() -> net.veloclient.launcher.ui.CosmeticUi.forgetLibraryCape(id));
			if (redrawQueued.compareAndSet(false, true)) {
				// one redraw for a batch of swapped cloaks
				javafx.application.Platform.runLater(() -> javafx.application.Platform.runLater(() -> {
					redrawQueued.set(false);
					if ("home".equals(activePage)) {
						refreshHomePlayer();
					} else if (currentPage != null) {
						currentPage.run();
					}
				}));
			}
		};
		try {
			startLauncher(stage);
		} catch (Throwable error) {
			// Never just not open: say what broke and offer a report.
			error.printStackTrace();
			net.veloclient.launcher.ui.LauncherErrors.showReportDialog(null, error, true);
		}
	}

	private void startLauncher(Stage stage) {
		startAt = System.nanoTime();
		this.stage = stage;
		net.veloclient.launcher.ui.RenderGate.install(stage);
		net.veloclient.launcher.social.SkinHeads.onChange(uuid -> {
			if (session != null && session.uuid() != null && session.uuid().replace("-", "").equalsIgnoreCase(uuid)) {
				refreshAccountBadge();
			}
		});
		VeloPaths.ensureDirectories();
		theme = ThemeStore.load();
		// Registers the "Audiowide" family for Font.font()/CSS -fx-font-family
		// lookups for the rest of this process - loadFont's own return value
		// (a Font at one specific size) isn't otherwise used, the family just
		// needs loading once. Same font as the in-game title screen.
		Font.loadFont(getClass().getResourceAsStream("/net/veloclient/launcher/fonts/Audiowide-Regular.ttf"), 12);
		// 2026-11 redesign: Geist for everything you read and click, Archivo SemiExpanded (bold/extra bold) for headings
		// and Play, Geist Mono for labels and numbers. Static cuts - JavaFX can't pick axes from a variable font. All OFL.
		for (String file : new String[] {"Geist-Regular", "Geist-Medium", "Geist-SemiBold", "Geist-Bold", "GeistMono-Medium",
				"GeistMono-SemiBold", "ArchivoSemiExpanded-Bold", "ArchivoSemiExpanded-ExtraBold", "Monocraft-Regular", "Monocraft-Bold"}) {
			Font loaded = Font.loadFont(getClass().getResourceAsStream("/net/veloclient/launcher/fonts/" + file + ".ttf"), 12);
			if (loaded == null) {
				LauncherLog.warn("Font " + file + " didn't load", null);
			} else if (Boolean.getBoolean("velo.fontDebug")) {
				LauncherLog.info("Font " + file + " -> family '" + loaded.getFamily() + "', name '" + loaded.getName() + "'");
			}
		}

		root = new BorderPane();
		root.getStyleClass().add("root");
		content = new StackPane();
		content.setPadding(new Insets(24, 32, 22, 32));
		// A page taller than the window (Locker on a small screen at 125 % scaling) is centred by the StackPane and
		// spilled over the top bar - painted after it, so it also swallowed every click on the tabs ("no way back").
		javafx.scene.shape.Rectangle contentClip = new javafx.scene.shape.Rectangle();
		contentClip.widthProperty().bind(content.widthProperty());
		contentClip.heightProperty().bind(content.heightProperty());
		content.setClip(contentClip);
		// ...and its minimum height used to grow the whole window layout past the window, so `layers` centred it and
		// pushed the top bar above the screen (Locker, unmaximized). The page area takes what's left, never more.
		content.setMinSize(0, 0);
		// A page bigger than the space (small window, the sidebar beside it) overflows to the right/bottom and gets clipped
		// there - centred, it lost its title and left edge instead (2026-11).
		content.setAlignment(Pos.TOP_LEFT);

		// 2026-11 shell: the sidebar runs the full height on the left; the slim top strip, the page and the launch bar
		// share the column next to it.
		BorderPane column = new BorderPane();
		column.setTop(new javafx.scene.layout.VBox(buildTopBar(), net.veloclient.launcher.ui.OfflineBanner.build(this::retryOnline)));
		column.setCenter(content);
		// 2026-11-25 glass shell: no launch bar along the bottom - Play lives on Home's play card (the bar's parts move there).
		buildLaunchBar();
		column.setMinSize(0, 0);
		navRail = new net.veloclient.launcher.ui.glass.NavRail(new net.veloclient.launcher.ui.glass.NavRail.Host() {
			@Override
			public void navigate(String page) {
				LauncherApp.this.navigate(page);
			}

			@Override
			public void openAccountMenu(Node anchor) {
				showAccountMenu(anchor);
			}
		}, AppVersion.DEV);
		BorderPane.setMargin(navRail, new Insets(16, 0, 16, 16));
		root.setLeft(navRail);
		refreshAccountBadge();
		root.setCenter(column);
		// Home itself is built once the window is up, behind the splash (finishStartup).

		backdrop = new net.veloclient.launcher.ui.glass.Backdrop();
		applyBackdrop();
		// the glass tint follows the scene's colours (blue scenes get blue glass): re-style when it changes
		backdrop.tintProperty().addListener((o, a, b) -> applyTheme());
		layers = new StackPane(backdrop, root);
		warmUp3d();
		net.veloclient.launcher.ui.LauncherErrors.install(layers);
		splash = new net.veloclient.launcher.ui.LauncherSplash(theme, net.veloclient.launcher.ui.UiImages.resource(AppVersion.DEV
				? "/net/veloclient/launcher/images/logo-dev.png" : "/net/veloclient/launcher/images/logo.png", 240, 240), "v" + AppVersion.VERSION);
		root.setOpacity(0);
		layers.getChildren().add(splash);
		Scene scene = new Scene(layers, 1100, 680);
		// easter eggs (2026-11-28): Konami code = backflip + confetti; a party hat on the player's Velo birthday
		net.veloclient.launcher.ui.PlayerSkin3DView.partyHat = net.veloclient.launcher.ui.EasterEggs.birthday();
		net.veloclient.launcher.ui.EasterEggs.watchKonami(scene, () -> {
			if (homePlayerNode != null && homePlayerNode.getScene() != null) {
				net.veloclient.launcher.ui.glass.EmoteWheel.play(homePlayerNode, "backflip");
			}
			net.veloclient.launcher.ui.EasterEggs.confetti(layers);
		});
		// the Velo team's questions about this player's bug reports
		net.veloclient.launcher.ui.ReportQuestionsDialog.watch(stage);
		scene.getStylesheets().add(getClass().getResource("/net/veloclient/launcher/launcher.css").toExternalForm());
		applyTheme();
		net.veloclient.launcher.ui.UiMotion.install(scene);
		net.veloclient.launcher.ui.glass.Glass.watch(scene, () -> layers);
		net.veloclient.launcher.ui.glass.Glass.clearPopupBackdrops();
		net.veloclient.launcher.ui.UiSounds.install(scene);
		net.veloclient.launcher.ui.UiSounds.preload();
		scene.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, ev -> {
			if (ev.getCode() == javafx.scene.input.KeyCode.SHIFT) {
				shiftHeld = true;
			}
		});
		scene.addEventFilter(javafx.scene.input.KeyEvent.KEY_RELEASED, ev -> {
			if (ev.getCode() == javafx.scene.input.KeyCode.SHIFT) {
				shiftHeld = false;
			}
		});
		// Home arcade: WASD / arrows on Home (outside text fields) turn the card into a little game.
		scene.addEventFilter(javafx.scene.input.KeyEvent.ANY, this::arcadeKey);
		// A text field only counts as "typing" when you picked it (click / Tab): JavaFX focuses the first field of the
		// window (the top bar's search) by itself, and WASD on Home then never reached the arcade (owner 2026-11-25).
		scene.addEventFilter(javafx.scene.input.MouseEvent.MOUSE_PRESSED, e -> lastUserFocusAt = System.nanoTime());
		scene.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, e -> {
			if (e.getCode() == javafx.scene.input.KeyCode.TAB) {
				lastUserFocusAt = System.nanoTime();
			}
		});
		scene.focusOwnerProperty().addListener((o, was, now) -> userPickedField = now instanceof javafx.scene.control.TextInputControl
				&& System.nanoTime() - lastUserFocusAt < 400_000_000L);
		scene.getAccelerators().put(new javafx.scene.input.KeyCodeCombination(javafx.scene.input.KeyCode.K, javafx.scene.input.KeyCombination.SHORTCUT_DOWN),
				() -> topBar.openSearch());

		stage.getIcons().add(new Image(getClass().getResourceAsStream(AppVersion.DEV ? "/net/veloclient/launcher/images/logo-dev.png" : "/net/veloclient/launcher/images/logo.png")));
		stage.setTitle(AppVersion.DEV ? "Velo Client Tester" : "Velo Client Launcher");
		// Our own window frame: the top bar is the title bar, with minimize / maximize / close on its right.
		windowChrome = net.veloclient.launcher.ui.WindowChrome.install(stage);
		windowChrome.dragWith(topBar);
		windowChrome.resizeWith(scene);
		Region chromeGap = new Region();
		chromeGap.getStyleClass().add("hairline-v");
		chromeGap.setMinHeight(22);
		chromeGap.setMaxHeight(22);
		HBox.setMargin(chromeGap, new Insets(0, 4, 0, 6));
		windowChrome.controls().getStyleClass().add("top-icons");
		topBar.getChildren().addAll(chromeGap, windowChrome.controls());
		layers.getStyleClass().add("window-frame");
		windowChrome.maximizedProperty().addListener((o, a, max) -> layers.pseudoClassStateChanged(
				javafx.css.PseudoClass.getPseudoClass("maximized"), max));
		stage.setScene(scene);
		// The smallest size every page still lays out cleanly at (checked with the 13-minsize tour steps).
		stage.setMinWidth(MIN_WIDTH);
		stage.setMinHeight(MIN_HEIGHT);
		net.veloclient.launcher.ui.WindowPlacement.restore(stage, 1500, 940, windowChrome);
		// ...but never bigger than the monitor's usable area (small laptop screens, 125-150% Windows scaling).
		net.veloclient.launcher.ui.WindowPlacement.fitMinimumToScreen(stage, MIN_WIDTH, MIN_HEIGHT);
		boolean firstStart = ensureDefaultProfile();
		stage.show();
		net.veloclient.launcher.launch.AppUpdate.started();
		// screens.json from an older build: cleaned up now, not only when the Customize page is opened (VELO-202)
		Thread.ofVirtual().start(net.veloclient.launcher.ui.CustomizeView::migrateAtStart);
		// Instant Play upkeep: starts and renews the waiting game (does nothing while the setting is off)
		net.veloclient.launcher.launch.InstantPlay.watch(() -> session);
		if (AppVersion.DEV) {
			net.veloclient.launcher.ui.TesterLogging.install();
		}
		shownAt = System.nanoTime();
		splash.intro(() -> {
			try {
				finishStartup(firstStart);
				javafx.application.Platform.runLater(() -> NativeCrashCheck.offer(stage));
			} catch (Throwable error) {
				// Never stay stuck on the splash: show whatever got built and say what broke.
				root.setOpacity(1);
				layers.getChildren().remove(splash);
				error.printStackTrace();
				net.veloclient.launcher.ui.LauncherErrors.showReportDialog(null, error, true);
			}
		});
	}

	/** The rest of startup, once the splash is on screen: builds Home, reveals it, then everything that needs it. */
	private void finishStartup(boolean firstStart) {
		showHome();
		net.veloclient.launcher.ui.CosmeticsView.installLoadoutSync();
		homeAt = System.nanoTime();
		splash.reveal(root, () -> {
			layers.getChildren().remove(splash);
			splash = null;
		});
		logStartup();
		if (firstStart) {
			offerClientImport();
		} else if (System.getProperty("velo.launcherTour") == null && (!net.veloclient.launcher.ui.ScreenStyleChoice.chosen()
				|| !net.veloclient.launcher.ui.MenuThemeChoice.chosen())) {
			// players from before the questions existed: asked once whether they want Velo's or Minecraft's menus, then (one
			// dialog after the other) whether Velo's menus should be Glass or Classic
			javafx.animation.PauseTransition later = new javafx.animation.PauseTransition(Duration.seconds(5));
			later.setOnFinished(e -> net.veloclient.launcher.ui.ScreenStyleChoice.askOnce(stage,
					() -> net.veloclient.launcher.ui.MenuThemeChoice.askOnce(stage)));
			later.play();
		}
		installIdleMode();
		// warm the profile icons in the background (the Profiles page and Home's switcher use them)
		Thread.ofVirtual().start(() -> net.veloclient.launcher.instance.BuiltinIcons.warm(32, 34, 40, 44, 48, 64));
		// The version tiles' pictures: rendered once in the background, a while after start (cached for good after).
		javafx.animation.PauseTransition artLater = new javafx.animation.PauseTransition(Duration.seconds(30));
		artLater.setOnFinished(e -> net.veloclient.launcher.ui.VersionArt.prewarm(
				java.util.Arrays.stream(net.veloclient.launcher.launch.GameVersion.values()).map(net.veloclient.launcher.launch.GameVersion::id).toList(),
				() -> !RunningInstanceManager.running().isEmpty()));
		artLater.play();
		// World Hosting: "Relaunch with matching mods" from the game.
		net.veloclient.launcher.party.WorldRelaunch.start(instance -> launchWithProgress(instance, null, new Button(), new ProgressBar(), new Label()),
				(title, text) -> showPlaceholderAlert(title, text));
		// Velo Bridge mod hints: "Remove/Add & relaunch" from the game.
		net.veloclient.launcher.party.ModFixRelaunch.start((instance, server) -> launchWithProgress(instance, server, new Button(), new ProgressBar(), new Label()),
				(title, text) -> showPlaceholderAlert(title, text));
		net.veloclient.launcher.SingleInstance.onLaunch(id -> launchFromCommandLine(id));
		if (cliLaunch != null) {
			launchFromCommandLine(cliLaunch);
		}
		net.veloclient.launcher.SingleInstance.onActivate(() -> Platform.runLater(() -> {
			stage.setIconified(false);
			stage.show();
			stage.toFront();
		}));

		net.veloclient.launcher.social.LauncherSocial.setTokenRefresher(expired -> {
			try {
				MinecraftSession fresh = new MicrosoftAuth(MICROSOFT_CLIENT_ID).signInWithRefreshToken(expired.microsoftRefreshToken());
				AuthSession.save(fresh);
				Platform.runLater(() -> {
					if (session != null && session.uuid().equals(fresh.uuid())) {
						session = fresh;
					}
				});
				return fresh;
			} catch (Exception e) {
				throw new IllegalStateException(e);
			}
		});
		installLockerWatch();
		// After a Doctor fix in the crash dialog, the profile starts again the way it was started (same server).
		net.veloclient.launcher.ui.CrashReportDialog.relaunch = inst -> Platform.runLater(() -> {
			Instance fresh = InstanceStore.loadAll().stream().filter(i -> i.id().equals(inst.id())).findFirst().orElse(inst);
			showHome();
			launchWithProgress(fresh, lastQuickPlay.getOrDefault(fresh.id(), java.util.Optional.empty()).orElse(null),
					launchBar.playButton(), launchBar.progress(), launchBar.statusLabel());
		});
		{
			// Read every profile's mods once in the background, so the Doctor's checks (Play, profile page) are instant.
			Thread.ofVirtual().start(() -> {
				try {
					Thread.sleep(8000);
					if (System.getProperty("velo.launcherTour") == null) {
						net.veloclient.launcher.launch.GameJars.refreshProfiles();
					}
					for (Instance inst : InstanceStore.loadAll()) {
						net.veloclient.launcher.doctor.Doctor.check(inst);
					}
				} catch (Exception ignored) {
					// Only a warm-up.
				}
			});
		}
		// B on Home: the emote wheel, like in game - you emote on Home, and your party sees it on theirs
		stage.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, e -> {
			if (e.getCode() != javafx.scene.input.KeyCode.B || e.isShortcutDown() || e.isShiftDown() || e.isAltDown()
					|| !"home".equals(activePage) || session == null && System.getProperty("velo.tourSkin") == null
					|| stage.getScene().getFocusOwner() instanceof javafx.scene.control.TextInputControl field
							&& (userPickedField || !field.getText().isEmpty())
					|| homeArcade != null && homeArcade.playing()) {
				return;
			}
			if (net.veloclient.launcher.ui.glass.EmoteWheel.isOpen()) {
				e.consume();   // held down: key repeat keeps it open
				return;
			}
			if (layers.getChildren().size() > 2) {
				return;   // a dialog is open
			}
			e.consume();
			net.veloclient.launcher.ui.glass.EmoteWheel.toggle(layers, this::playHomeEmote);
		});
		// letting go of B plays the emote you're pointing at (hold to pick, like in game)
		stage.addEventFilter(javafx.scene.input.KeyEvent.KEY_RELEASED, e -> {
			if (e.getCode() == javafx.scene.input.KeyCode.B && net.veloclient.launcher.ui.glass.EmoteWheel.isOpen()) {
				e.consume();
				net.veloclient.launcher.ui.glass.EmoteWheel.release(layers);
			}
		});
		// Ctrl+Shift+B: report a bug from anywhere.
		stage.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, e -> {
			if (e.getCode() == javafx.scene.input.KeyCode.B && e.isShortcutDown() && e.isShiftDown()) {
				net.veloclient.launcher.ui.BugReportDialog.show(stage);
				e.consume();
			}
		});
		attemptSilentSignIn();
		partyController = new net.veloclient.launcher.party.PartyController(stage, this::currentProfile,
				(instance, server) -> Platform.runLater(() -> {
					showHome();
					launchWithProgress(instance, server, launchBar.playButton(), launchBar.progress(), launchBar.statusLabel());
				}));
		partyController.setOnChange(this::refreshPartyStrip);
		// The Velo+ answer came in (or changed): Home shows the member's own background or the island.
		net.veloclient.launcher.social.StoreApi.onPlusChange(() -> Platform.runLater(() -> {
			// only what Velo+ changes on Home: the name tag (badge, Name Style) and a member's own background - rebuilding
			// all of Home here was one of the "hard refreshes" a moment after start
			applyBackdrop();
			if ("home".equals(activePage)) {
				refreshHomeTag();
			}
		}));
		net.veloclient.launcher.social.LauncherSocial.addListener(event -> {
			if ("web_code".equals(event.type())) {
				// velo-client.com asked for a sign-in code (fromName carries it).
				Platform.runLater(() -> net.veloclient.launcher.ui.WebCodeDialog.show(stage, event.fromName()));
				return;
			}
			if ("staff_code".equals(event.type())) {
				// staff.velo-client.com: the first sign-in of a team member on a new device.
				Platform.runLater(() -> net.veloclient.launcher.ui.WebCodeDialog.showStaff(stage, event.fromName()));
				return;
			}
			if ("og_badge".equals(event.type())) {
				// One of the first players: a thank-you with the OG badge, once.
				Platform.runLater(() -> net.veloclient.launcher.ui.OgBadgeDialog.show(stage));
				return;
			}
			if ("connected".equals(event.type())) {
				// Connected as this account (after start or a switch): its wallet decides what the Locker and Store unlock.
				Platform.runLater(this::refreshOwned);
				Platform.runLater(() -> maybeShowAdvent(0));
				checkSale();
				if (AppVersion.DEV) {
					testerStartup();
				}
				return;
			}
			refreshFriendsBadge();
		});
		// Dev-only: -Dvelo.runPageShot=<png> -Dvelo.runPageLog=<log file> shows a running game's page with that log, saves a shot, exits.
		String runShot = System.getProperty("velo.runPageShot");
		if (runShot != null && !InstanceStore.loadAll().isEmpty()) {
			javafx.animation.PauseTransition later = new javafx.animation.PauseTransition(Duration.seconds(1.5));
			later.setOnFinished(ev -> {
				try {
					Process sleeper = new ProcessBuilder("sleep", "60").start();
					var ri = RunningInstanceManager.register(InstanceStore.loadAll().getFirst(), sleeper,
							java.nio.file.Path.of(System.getProperty("velo.runPageLog")), "luckysmp.net");
					showRunningInstance(ri);
					javafx.animation.PauseTransition shoot = new javafx.animation.PauseTransition(Duration.seconds(2.5));
					shoot.setOnFinished(e2 -> {
						try {
							javax.imageio.ImageIO.write(javafx.embed.swing.SwingFXUtils.fromFXImage(stage.getScene().snapshot(null), null), "png",
									new java.io.File(runShot));
						} catch (Exception ex) {
							LauncherLog.warn("run page shot", ex);
						}
						sleeper.destroy();
						Platform.exit();
					});
					shoot.play();
				} catch (Exception ex) {
					LauncherLog.warn("run page demo", ex);
				}
			});
			later.play();
		}
		if (PROMO) {
			net.veloclient.launcher.ui.PromoCapture.run(stage, java.nio.file.Path.of(System.getProperty("velo.promo")), new net.veloclient.launcher.ui.PromoCapture.App() {
				public void home() {
					showHome();
				}

				public void locker() {
					showCosmetics();
				}

				public void store() {
					showStore();
				}

				public void customize() {
					showCustomize();
				}

				public void library() {
					showLibrary();
				}

				public void profile() {
					Instance instance = currentProfile();
					if (instance != null) {
						showInstanceDetail(instance);
					}
				}

				public javafx.scene.Node[] homeLayers() {
					java.util.List<javafx.scene.Node> out = new java.util.ArrayList<>();
					out.add(backdrop);
					out.add(navRail);
					out.add(topBar);
					out.add(homeLobby);
					if (homeCenter != null && homeCenter.getChildren().size() > 2) {
						out.add(homeCenter.getChildren().get(2));
					}
					if (homeRight != null) {
						out.addAll(homeRight.getChildren());
					}
					return out.toArray(new javafx.scene.Node[0]);
				}
			});
		}
		String demoShot = System.getProperty("velo.launcherDemo");
		if (demoShot != null && !demoShot.isBlank()) {
			runFriendsDemo(java.nio.file.Path.of(demoShot));
		}
		String tourDir = System.getProperty("velo.launcherTour");
		if (tourDir != null && !tourDir.isBlank()) {
			runScreenshotTour(java.nio.file.Path.of(tourDir));
		}
		// Dev-only (-Dvelo.tourPopover=<seconds>): opens the profile switcher that long after start, for a screenshot of the dropdown
		String tourPopover = System.getProperty("velo.tourPopover");
		if (tourPopover != null && !tourPopover.isBlank()) {
			javafx.animation.PauseTransition pop = new javafx.animation.PauseTransition(javafx.util.Duration.seconds(Double.parseDouble(tourPopover)));
			pop.setOnFinished(e -> showProfileSwitcher(launchBar.playButton()));
			pop.play();
		}
		String autoLaunch = System.getProperty("velo.autoLaunch");
		if (autoLaunch != null && !autoLaunch.isBlank()) {
			autoLaunch(autoLaunch, 0);
		}
	}

	/**
	 * Dev-only ({@code -Dvelo.autoLaunch=<profile name or id>}): launches that profile as soon as the account
	 * has loaded, exactly like pressing Play - used to test the game with a real profile's mods (Essential...).
	 * {@code -Dvelo.gameJvmArgs} / {@code -Dvelo.gameArgs} ('|'-separated) are passed on to the game.
	 */
	private void autoLaunch(String target, int attempt) {
		javafx.animation.PauseTransition wait = new javafx.animation.PauseTransition(javafx.util.Duration.seconds(attempt == 0 ? 4 : 2));
		wait.setOnFinished(e -> {
			Instance instance = InstanceStore.loadAll().stream()
					.filter(i -> i.id().equals(target) || i.name().equalsIgnoreCase(target)).findFirst().orElse(null);
			if (instance == null) {
				LauncherLog.info("Auto-launch: no profile called " + target);
				return;
			}
			if (session == null) {
				if (attempt < 30) {
					autoLaunch(target, attempt + 1);
				} else {
					LauncherLog.info("Auto-launch: not signed in");
				}
				return;
			}
			LauncherLog.info("Auto-launch: " + instance.name());
			launchWithProgress(instance, null, launchBar.playButton(), launchBar.progress(), launchBar.statusLabel());
		});
		wait.play();
	}

	/**
	 * Dev-only ({@code -Dvelo.launcherTour=<folder>}): visits the main pages one after another and
	 * saves a snapshot of each, then exits. Navigation only - nothing is changed or launched.
	 */
	private void runScreenshotTour(java.nio.file.Path folder) {
		try {
			java.nio.file.Files.createDirectories(folder);
		} catch (java.io.IOException e) {
			LauncherLog.warn("Tour folder not writable", e);
			return;
		}
		List<Instance> instances = InstanceStore.loadAll();
		List<Object[]> steps = new java.util.ArrayList<>();
		steps.add(new Object[] {"01-home", (Runnable) this::showHome});
		steps.add(new Object[] {"01-home-scrolled", (Runnable) () -> {
			if (pageNode instanceof ScrollPane scroll) {
				scroll.setVvalue(1);
			}
		}});
		steps.add(new Object[] {"01a-library", (Runnable) this::showLibrary});
		steps.add(new Object[] {"01b-news", (Runnable) this::showNews});
		steps.add(new Object[] {"01c-news-post", (Runnable) () -> showNewsPost(net.veloclient.launcher.ui.NewsView.bannerPosts(
				net.veloclient.launcher.social.NewsApi.cachedFeed()).get(0))});
		steps.add(new Object[] {"01d-news-editor", (Runnable) () -> setContent(net.veloclient.launcher.ui.NewsView.editorForTour(newsHost(),
				net.veloclient.launcher.ui.NewsView.bannerPosts(net.veloclient.launcher.social.NewsApi.cachedFeed()).get(0)))});
		if (!instances.isEmpty()) {
			steps.add(new Object[] {"02-profile", (Runnable) () -> showInstanceDetail(instances.get(0))});
		}
		steps.add(new Object[] {"03-settings", (Runnable) this::showSettings});
		for (String customizeTab : List.of("title", "pause", "loading", "glass")) {
			steps.add(new Object[] {"03c-customize-" + customizeTab, (Runnable) () -> {
				net.veloclient.launcher.ui.CustomizeView.tourTab(customizeTab);
				showCustomize();
			}});
		}
		steps.add(new Object[] {"04-cosmetics", (Runnable) this::showCosmetics});
		steps.add(new Object[] {"04g-badges", (Runnable) () -> {
			net.veloclient.launcher.ui.CosmeticsView.showBadgeTab();
			showCosmetics();
		}});
		// every background behind Home (in memory only - nothing saved)
		for (net.veloclient.launcher.ui.glass.PixelScenes.Info info : net.veloclient.launcher.ui.glass.PixelScenes.ALL) {
			steps.add(new Object[] {"30-bg-" + info.id(), (Runnable) () -> {
				backdrop.show(info.id(), null, 0.3, 0.35, true);
				showHome();
			}});
		}
		steps.add(new Object[] {"04b-cosmetics-wings", (Runnable) () -> {
			net.veloclient.launcher.ui.CosmeticsView.showWingsTab();
			showCosmetics();
		}});
		steps.add(new Object[] {"04e-cosmetics-wear", (Runnable) () -> {
			net.veloclient.launcher.ui.CosmeticsView.showWearTab();
			showCosmetics();
		}});
		steps.add(new Object[] {"04f-cosmetics-emotes", (Runnable) () -> {
			net.veloclient.launcher.ui.CosmeticsView.showEmotesTab();
			showCosmetics();
		}});
		steps.add(new Object[] {"04d-cosmetics-skins", (Runnable) () -> {
			net.veloclient.launcher.ui.CosmeticsView.showSkinsTab();
			showCosmetics();
		}});
		steps.add(new Object[] {"05-store", (Runnable) () -> {
			net.veloclient.launcher.ui.StoreView.showFeaturedTab();
			showStore();
		}});
		if (!net.veloclient.launcher.data.StoreCatalog.all().isEmpty()) {
			steps.add(new Object[] {"05b-store-item", (Runnable) () -> showStoreItemDetail(net.veloclient.launcher.data.StoreCatalog.all().get(0))});
		}
		if (!net.veloclient.launcher.data.WingsCatalog.all().isEmpty()) {
			steps.add(new Object[] {"05e-wings", (Runnable) () -> showWingDetail(net.veloclient.launcher.data.WingsCatalog.all().stream()
					.filter(w -> w.id().equals("shadowfang")).findFirst().orElse(net.veloclient.launcher.data.WingsCatalog.all().get(0)))});
		}
		// -Dvelo.tourWings=tentacle,clockwork -> the detail page of each of these pairs (two shots: the animation moves).
		for (String id : System.getProperty("velo.tourWings", "").split(",")) {
			net.veloclient.launcher.data.WingsCatalog.byId(id.trim()).ifPresent(type -> {
				steps.add(new Object[] {"05e-wings-" + type.id(), (Runnable) () -> showWingDetail(type)});
				steps.add(new Object[] {"05e-wings-" + type.id() + "-later", (Runnable) () -> {
				}});
			});
		}
		steps.add(new Object[] {"05h-owner", (Runnable) this::showOwner});
		steps.add(new Object[] {"05i-auras", (Runnable) () -> {
			net.veloclient.launcher.ui.StoreView.showAurasTab();
			showStore();
		}});
		steps.add(new Object[] {"05k-plus", (Runnable) () -> {
			net.veloclient.launcher.ui.StoreView.showPlusTab();
			showStore();
		}});
		steps.add(new Object[] {"05j-aura", (Runnable) () -> showAuraDetail(net.veloclient.launcher.data.AuraCatalog.byId(System.getProperty("velo.tourAura", "storm")).orElseThrow())});
		steps.add(new Object[] {"04c-cosmetics-auras", (Runnable) () -> {
			net.veloclient.launcher.ui.CosmeticsView.showAurasTab();
			showCosmetics();
		}});
		steps.add(new Object[] {"05f-clips", (Runnable) this::showMedia});
		steps.add(new Object[] {"05g-party", (Runnable) this::showParty});
		steps.add(new Object[] {"05d-coins", (Runnable) this::showCoins});
		steps.add(new Object[] {"05c-friends", (Runnable) this::showFriends});
		steps.add(new Object[] {"06-servers", (Runnable) this::showServers});
		steps.add(new Object[] {"07-account", (Runnable) () -> {
			if (session != null) {
				showAccountProfile();
			}
		}});
		steps.add(new Object[] {"08-themes", (Runnable) this::showThemeEditor});
		steps.add(new Object[] {"08b-referrals", (Runnable) this::showReferrals});
		steps.add(new Object[] {"05l-bundles", (Runnable) () -> {
			net.veloclient.launcher.ui.StoreView.showBundlesForTour(false);
			showStore();
		}});
		steps.add(new Object[] {"05m-bundle-page", (Runnable) () -> {
			net.veloclient.launcher.ui.StoreView.showBundlesForTour(true);
			showStore();
		}});
		steps.add(new Object[] {"08c-owner", (Runnable) this::showOwner});
		steps.add(new Object[] {"08d-owner-bundles", (Runnable) () -> {
			net.veloclient.launcher.ui.OwnerView.showBundlesTab(false);
			showOwner();
		}});
		steps.add(new Object[] {"08e-owner-bundle-edit", (Runnable) () -> {
			net.veloclient.launcher.ui.OwnerView.showBundlesTab(true);
			showOwner();
		}});
		steps.add(new Object[] {"09-switch", (Runnable) this::showClientImport});
		steps.add(new Object[] {"09b-firstrun", (Runnable) () -> {
			showHome();
			java.util.List<net.veloclient.launcher.data.ClientImport.Source> found = net.veloclient.launcher.data.ClientImport.detect();
			if (found.isEmpty()) {
				found = java.util.List.of(new net.veloclient.launcher.data.ClientImport.Source("Lunar Client", "Lunar", null, null, "1.21.11", "fabric", null, null),
						new net.veloclient.launcher.data.ClientImport.Source("Minecraft Launcher", "Minecraft", null, null, "1.21.11", "fabric", null, null));
			}
			net.veloclient.launcher.ui.OnboardingView.show(layers, onboardingHost(), found);
		}});
		for (int step = 1; step <= 4; step++) {
			int index = step;
			steps.add(new Object[] {"09c-firstrun-step" + step, (Runnable) () -> {
				layers.getChildren().removeIf(n -> n.getStyleClass().contains("modal-scrim"));
				showHome();
				java.util.List<net.veloclient.launcher.data.ClientImport.Source> found = java.util.List.of(
						new net.veloclient.launcher.data.ClientImport.Source("Lunar Client", "Lunar", null, null, "1.21.11", "fabric", null, null),
						new net.veloclient.launcher.data.ClientImport.Source("Modrinth App", "Modrinth", null, null, "1.21.11", "fabric", null, null));
				net.veloclient.launcher.ui.OnboardingView.showAtStep(layers, onboardingHost(), found, index);
			}});
		}
		steps.add(new Object[] {"09d-menu-look-dialog", (Runnable) () -> {
			layers.getChildren().removeIf(n -> n.getStyleClass().contains("modal-scrim"));
			showHome();
			Platform.runLater(() -> net.veloclient.launcher.ui.MenuThemeChoice.askOnce(stage));
		}});
		steps.add(new Object[] {"10-dialog-profile", (Runnable) () -> Platform.runLater(() -> InstanceEditDialog.show(stage, theme, "New profile", "",
				null, null))});
		steps.add(new Object[] {"10b-dialog-server", (Runnable) () -> Platform.runLater(() -> ServerEditDialog.show(stage, "Add Server", "", "", 25565,
				InstanceStore.loadAll(), null))});
		steps.add(new Object[] {"10c-dialog-confirm", (Runnable) () -> Platform.runLater(() -> {
			Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
			alert.initOwner(stage);
			alert.setHeaderText("Delete \"AsteriaSMP\"?");
			alert.setContentText("Its mods, worlds and settings are removed from this PC. This can't be undone.");
			net.veloclient.launcher.ui.DialogStyling.apply(alert);
			alert.showAndWait();
		})});
		for (String page : List.of("home", "library", "servers", "store", "locker", "settings", "friends")) {
			steps.add(new Object[] {"13-minsize-" + page, (Runnable) () -> {
				stage.setWidth(MIN_WIDTH);
				stage.setHeight(MIN_HEIGHT);
				navigate(page);
			}});
		}
		steps.add(new Object[] {"12-resizetest", (Runnable) () -> {
			// Dev: drags the right edge, then the top edge, with the OS mouse, logging the window bounds.
			javafx.scene.robot.Robot robot = new javafx.scene.robot.Robot();
			javafx.geometry.Rectangle2D vb = javafx.stage.Screen.getPrimary().getVisualBounds();
			stage.setX(vb.getMinX() + 200);
			stage.setY(vb.getMinY() + 150);
			stage.setWidth(1200);
			stage.setHeight(760);
			double[][] plans = {{stage.getX() + stage.getWidth() - 2, stage.getY() + stage.getHeight() / 2, 12, 0},
					{stage.getX() + stage.getWidth() / 2, stage.getY() + 2, 0, -8}};
			new Thread(() -> {
				try {
					for (double[] plan : plans) {
						Platform.runLater(() -> {
							robot.mouseMove(plan[0], plan[1]);
						});
						Thread.sleep(300);
						Platform.runLater(() -> robot.mousePress(javafx.scene.input.MouseButton.PRIMARY));
						Thread.sleep(150);
						for (int i = 1; i <= 8; i++) {
							int k = i;
							Platform.runLater(() -> robot.mouseMove(plan[0] + plan[2] * k, plan[1] + plan[3] * k));
							Thread.sleep(60);
							Platform.runLater(() -> System.out.printf("[resizetest] step %d mouse=%.0f,%.0f stage=%.0f,%.0f %.0fx%.0f%n", k,
									robot.getMouseX(), robot.getMouseY(), stage.getX(), stage.getY(), stage.getWidth(), stage.getHeight()));
						}
						Platform.runLater(() -> robot.mouseRelease(javafx.scene.input.MouseButton.PRIMARY));
						Thread.sleep(300);
					}
				} catch (InterruptedException ignored) {
				}
			}).start();
		}});
		steps.add(new Object[] {"11-navtiming", (Runnable) () -> {
			// Dev: how long each top tab takes to build and lay out (twice: cold, then warm).
			for (int round = 0; round < Integer.getInteger("velo.navRounds", 2); round++) {
				for (String p : List.of("home", "library", "servers", "store", "locker", "news", "clips", "settings")) {
					long t0 = System.nanoTime();
					navigate(p);
					long t1 = System.nanoTime();
					stage.getScene().getRoot().applyCss();
					stage.getScene().getRoot().layout();
					long t2 = System.nanoTime();
					System.out.printf("[navtiming] round %d %-9s build %5.1f ms  css+layout %5.1f ms  nodes %d%n", round, p, (t1 - t0) / 1e6, (t2 - t1) / 1e6,
							countNodes(stage.getScene().getRoot()));
				}
			}
		}});
		// -Dvelo.launcherTourOnly=servers,themes -> only steps whose name contains one of these.
		String only = System.getProperty("velo.launcherTourOnly", "");
		if (!only.isBlank()) {
			List<String> wanted = List.of(only.split(","));
			steps.removeIf(step -> wanted.stream().noneMatch(w -> ((String) step[0]).contains(w.trim())));
		}
		String extra = System.getProperty("velo.launcherTourExtra", "");
		if (extra.contains("crash")) {
			steps.add(new Object[] {"09-crash", (Runnable) () -> net.veloclient.launcher.ui.CrashReportDialog.show(stage,
					new Instance("tour-demo", "AsteriaSMP", "26.2", null, 0), 1, System.currentTimeMillis(), null)});
		}
		if (extra.contains("vibe")) {
			// Promo shots: Home in every theme preset (in memory only, nothing saved), then with a picture behind it.
			for (LauncherTheme preset : net.veloclient.launcher.theme.LauncherThemePresets.all().values()) {
				steps.add(new Object[] {"20-vibe-home-" + preset.name().toLowerCase(java.util.Locale.ROOT).replace(' ', '-'), (Runnable) () -> {
					theme = preset;
					applyTheme();
					showHome();
				}});
			}
			String picture = System.getProperty("velo.tourHomeBg");
			if (picture != null) {
				steps.add(new Object[] {"21-vibe-home-bg", (Runnable) () -> {
					theme = net.veloclient.launcher.theme.LauncherThemePresets.VELO_DARK;
					applyTheme();
					tourHomeBackground = java.nio.file.Path.of(picture);
					showHome();
				}});
			}
			steps.add(new Object[] {"22-vibe-theme-editor", (Runnable) () -> {
				tourHomeBackground = null;
				showThemeEditor();
			}});
		}
		if (extra.contains("signin")) {
			steps.add(new Object[] {"07-signin", (Runnable) () -> net.veloclient.launcher.ui.SignInDialog.demo(stage, theme)});
		}
		if (extra.contains("bugreport")) {
			steps.add(new Object[] {"10d-bugreport", (Runnable) () -> net.veloclient.launcher.ui.BugReportDialog.show(stage)});
		}
		if (extra.contains("update")) {
			// -Dvelo.launcherTourExtra=update[:<version>]: the update pop-up over Home, using that version's news post.
			String tourVersion = extra.contains("update:") ? extra.substring(extra.indexOf("update:") + 7).split(",")[0] : AppVersion.VERSION;
			steps.add(new Object[] {"23-update-popup", (Runnable) () -> {
				showHome();
				updateCard = null;
				showUpdateReady(new net.veloclient.launcher.launch.UpdateService.Release(tourVersion, "", "", true, null, java.util.Map.of()));
			}});
			steps.add(new Object[] {"23b-update-available", (Runnable) () -> {
				if (stage.getScene().getRoot() instanceof javafx.scene.layout.StackPane layers) {
					layers.getChildren().removeIf(n -> n.getStyleClass().contains("update-overlay"));
					var release = new net.veloclient.launcher.launch.UpdateService.Release(tourVersion, "", "", true, null, java.util.Map.of());
					net.veloclient.launcher.ui.UpdatePopup.show(layers, net.veloclient.launcher.ui.UpdatePopup.postFor(newsFeed, tourVersion),
							"UPDATE AVAILABLE", AppVersion.VERSION + "  →  " + tourVersion, "Velo Client " + tourVersion, "",
							"Takes about a minute. Your profiles and settings stay as they are.", updateActions(release, false));
				}
			}});
		}
		if (extra.contains("sale")) {
			// -Dvelo.launcherTourExtra=sale -Dvelo.tourSale=true: the sale strip on Home, the pop-up and the coin packs.
			steps.add(new Object[] {"41-sale-home", (Runnable) () -> {
				saleChecked = false;
				checkSale();
			}});
			steps.add(new Object[] {"41b-sale-coins", (Runnable) () -> {
				layers.getChildren().removeIf(n -> layers.getChildren().indexOf(n) > 0);
				showCoins();
			}});
		}
		if (extra.contains("advent")) {
			// -Dvelo.launcherTourExtra=advent: the Christmas Home and the calendar (demo data - nothing is claimed).
			steps.add(new Object[] {"40-advent-home", (Runnable) this::showHome});
			steps.add(new Object[] {"40b-advent-calendar", (Runnable) () -> {
				try {
					net.veloclient.launcher.ui.AdventCalendar.show(layers, net.veloclient.launcher.social.StoreApi.advent(),
							new net.veloclient.launcher.ui.AdventCalendar.Host() {
								@Override
								public void openLocker() {
								}

								@Override
								public void rewardsChanged() {
								}
							}, null);
				} catch (Exception ex) {
					LauncherLog.warn("Tour advent", ex);
				}
			}});
			steps.add(new Object[] {"40c-advent-present", (Runnable) net.veloclient.launcher.ui.AdventCalendar::tourOpenToday});
			steps.add(new Object[] {"40d-advent-reward", (Runnable) net.veloclient.launcher.ui.AdventCalendar::tourClickGift});
		}
		if (System.getProperty("velo.tourLauncherTour") != null) {
			// -Dvelo.tourLauncherTour=<step>: the launcher tour at that step
			steps.add(new Object[] {"41-launcher-tour", (Runnable) () -> startLauncherTour(Integer.getInteger("velo.tourLauncherTour", 0))});
		}
		if (System.getProperty("velo.tourTesterPage") != null) {
			// -Dvelo.tourTesterPage=plan|report|known|mine: the Tester window on that page (it saves its own picture)
			steps.add(new Object[] {"40-tester", (Runnable) this::showTesting});
		}
		if (extra.contains("arcade")) {
			// -Dvelo.launcherTourExtra=arcade: the Home arcade in each of its states.
			for (String scene : new String[] {"transition", "world", "rest", "cave", "ash", "frost", "village", "outpost", "inventory", "trade", "menu", "dungeon",
					"foundry", "spire", "riddle0", "riddle1", "riddle2", "boss", "boss1", "boss2", "switch", "snake", "blocks", "fullscreen"}) {
				steps.add(new Object[] {"30-arcade-" + scene, (Runnable) () -> {
					if ("transition".equals(scene)) {
						// the real path: a key press on Home, through the scene's filter
						disposeHomeArcade();
						showHome();
						stage.getScene().getRoot().requestFocus();
						stage.getScene().getRoot().applyCss();
						stage.getScene().getRoot().layout();
						javafx.event.Event.fireEvent(stage.getScene().getRoot(), new javafx.scene.input.KeyEvent(
								javafx.scene.input.KeyEvent.KEY_PRESSED, "", "", javafx.scene.input.KeyCode.D, false, false, false, false));
						if (homeArcade == null) {
							LauncherLog.info("TOUR: arcade did not start from a key press; focus=" + stage.getScene().getFocusOwner()
									+ " page=" + activePage + " hero=" + (homeHero != null && homeHero.getScene() != null) + " layers="
									+ layers.getChildren().stream().map(n -> n.getClass().getSimpleName() + "/" + n.getStyleClass() + "/v" + n.isVisible() + "/mt" + n.isMouseTransparent()).toList());
							return;
						}
					} else if (!"rest".equals(scene)) {
						disposeHomeArcade();
						showHome();
						startHomeArcade();
					}
					// -Dvelo.tourSkin=Velo2k: wear a skin from the skin library in the shots
					String tourSkin = System.getProperty("velo.tourSkin");
					if (tourSkin != null) {
						for (var skin : net.veloclient.launcher.data.SkinLibrary.all()) {
							if (skin.name().equalsIgnoreCase(tourSkin)) {
								try {
									homeArcade.setSkin(java.nio.file.Files.readAllBytes(net.veloclient.launcher.data.SkinLibrary.png(skin)), skin.slim());
								} catch (java.io.IOException ignored) {
									// keep the account skin
								}
							}
						}
					}
					homeArcade.tour(scene);
				}});
			}
		}
		if (System.getProperty("velo.launcherFps") != null) {
			startFpsLog();
		}
		if (System.getProperty("velo.fxWatchdog") != null) {
			net.veloclient.launcher.ui.FxStallWatchdog.start();
		}
		runTourStep(folder, steps, 0);
	}

	/**
	 * Logs where the startup time went, once the first frame with the window is out: JVM start to main, main to
	 * JavaFX's start(), building Home, and showing. {@code -Dvelo.startupProbe} exits right after (for measuring).
	 */
	private void logStartup() {
		javafx.animation.AnimationTimer firstFrame = new javafx.animation.AnimationTimer() {
			@Override
			public void handle(long now) {
				stop();
				net.veloclient.launcher.ui.UiSounds.startup();
				long frameAt = System.nanoTime();
				long jvm = ProcessHandle.current().info().startInstant()
						.map(start -> java.time.Duration.between(start, java.time.Instant.now()).toMillis() - (frameAt - mainAt) / 1_000_000).orElse(-1L);
				LauncherLog.info(String.format(java.util.Locale.ROOT,
						"Startup: JVM to main ~%d ms, main to JavaFX %d ms, window (splash) up %d ms later, Home built %d ms after that"
								+ " (incl. intro), first Home frame %d ms later - %d ms after main",
						jvm, (startAt - mainAt) / 1_000_000, (shownAt - startAt) / 1_000_000, (homeAt - shownAt) / 1_000_000,
						(frameAt - homeAt) / 1_000_000, (frameAt - mainAt) / 1_000_000));
				if (System.getProperty("velo.startupProbe") != null) {
					Platform.exit();
					System.exit(0);
				}
			}
		};
		firstFrame.start();
	}

	/** Dev-only (launcher tour): a Home background picture shown without Velo+ or saving anything. */
	private java.nio.file.Path tourHomeBackground;

	/** The tour page being shown (for the dev FPS log). */
	private static volatile String tourPage = "";

	/**
	 * Dev-only ({@code -Dvelo.launcherFps}): logs frames per second and the slowest frame every two
	 * seconds, with the tour page - to compare pages before and after performance work.
	 */
	private static void startFpsLog() {
		new javafx.animation.AnimationTimer() {
			private long windowStart;
			private long last;
			private int frames;
			private long worst;

			@Override
			public void handle(long now) {
				if (last != 0) {
					worst = Math.max(worst, now - last);
				}
				last = now;
				frames++;
				if (windowStart == 0) {
					windowStart = now;
				} else if (now - windowStart >= 2_000_000_000L) {
					LauncherLog.info(String.format(java.util.Locale.ROOT, "FPS %-20s %5.1f fps, worst frame %4.0f ms", tourPage,
							frames / ((now - windowStart) / 1e9), worst / 1e6));
					windowStart = now;
					frames = 0;
					worst = 0;
				}
			}
		}.start();
	}

	private void runTourStep(java.nio.file.Path folder, List<Object[]> steps, int index) {
		if (index >= steps.size()) {
			// -Dvelo.launcherTourStay=40: back to Home and stay open that many seconds (memory after settling).
			long stay = Long.getLong("velo.launcherTourStay", 0);
			if (stay > 0) {
				showHome();
				javafx.animation.PauseTransition linger = new javafx.animation.PauseTransition(Duration.seconds(stay));
				linger.setOnFinished(e -> Platform.exit());
				linger.play();
				return;
			}
			Platform.exit();
			return;
		}
		javafx.animation.PauseTransition wait = new javafx.animation.PauseTransition(Duration.millis(index == 0 ? 2500 : 300));
		wait.setOnFinished(e -> {
			tourPage = (String) steps.get(index)[0];
			long built = System.nanoTime();
			((Runnable) steps.get(index)[1]).run();
			if (System.getProperty("velo.fxWatchdog") != null) {
				LauncherLog.info(String.format(java.util.Locale.ROOT, "PAGE %-20s built in %4.0f ms", tourPage, (System.nanoTime() - built) / 1e6));
			}
			// -Dvelo.launcherTourDwell=8000: stay longer on each page (performance profiling).
			javafx.animation.PauseTransition shoot = new javafx.animation.PauseTransition(Duration.millis(
					Long.getLong("velo.launcherTourDwell", 2600)));
			shoot.setOnFinished(ev -> {
				try {
					javafx.stage.Window target = javafx.stage.Window.getWindows().stream()
							.filter(w -> w.isShowing() && w != stage).reduce((a, b) -> b).orElse(stage);
					// Optional -Dvelo.launcherTourScale=2 for sharper (e.g. website) shots.
					double scale = Double.parseDouble(System.getProperty("velo.launcherTourScale", "1"));
					javafx.scene.SnapshotParameters params = new javafx.scene.SnapshotParameters();
					params.setTransform(javafx.scene.transform.Transform.scale(scale, scale));
					var image = target.getScene().getRoot().snapshot(params, null);
					java.nio.file.Path out = folder.resolve(steps.get(index)[0] + ".png");
					javax.imageio.ImageIO.write(javafx.embed.swing.SwingFXUtils.fromFXImage(image, null), "png", out.toFile());
					if (target != stage) {
						target.hide();
					}
				} catch (Exception ex) {
					LauncherLog.warn("Tour screenshot failed", ex);
				}
				runTourStep(folder, steps, index + 1);
			});
			shoot.play();
		});
		wait.play();
	}

	@Override
	public void stop() {
		if (homeArcade != null) {
			homeArcade.save();
		}
		net.veloclient.launcher.ui.WindowPlacement.save(stage, windowChrome);
		net.veloclient.launcher.launch.InstantPlay.shutdown();
		// Tell the Velo server right away that the launcher went away (friends see it immediately).
		net.veloclient.launcher.social.LauncherSocial.shutdown();
	}

	private static final double MIN_WIDTH = 1240;
	private static final double MIN_HEIGHT = 790;

	/** The launcher's own window frame (move, resize, maximize, the window buttons). */
	private net.veloclient.launcher.ui.WindowChrome windowChrome;

	private void applyTheme() {
		root.setStyle(themeStyle() + " -fx-background-color: transparent;");
		if (layers != null) {
			layers.setStyle(themeStyle());
		}
		// Corners: sizes can't be CSS lookups, so they come as a scaled extra stylesheet
		net.veloclient.launcher.theme.ThemeRadii.apply(theme.cornerRadius());
	}

	private String themeStyle() {
		// grey pages: neutral glass, the same grey as their frost - with Home's (red) tint, panels showed dark red until
		// their glass arrived and then turned grey (rows loading in, every page switch)
		Color tint = backdrop == null ? Color.rgb(24, 10, 16) : backdrop.isPlain() ? Color.rgb(26, 24, 29) : backdrop.tintProperty().get();
		return net.veloclient.launcher.theme.ThemeTokens.style(theme) + " " + net.veloclient.launcher.theme.ThemeTokens.glass(
				(int) Math.round(tint.getRed() * 255), (int) Math.round(tint.getGreen() * 255), (int) Math.round(tint.getBlue() * 255),
				net.veloclient.launcher.data.LauncherSettings.get().glassDarkness);
	}

	/**
	 * The first 3D frame makes JavaFX set up its 3D pipeline (shaders, anti-aliasing buffers) - with the Home player
	 * that cost a frame or two where parts of the window were blank. A 2 px, almost invisible 3D view (and the glow
	 * effect the player's entrance uses) renders once behind the splash, so it's all ready when the player arrives.
	 */
	private void warmUp3d() {
		if (!net.veloclient.launcher.ui.PlayerSkin3DView.supports3d()) {
			return;
		}
		javafx.scene.shape.Box cube = new javafx.scene.shape.Box(1, 1, 1);
		cube.setMaterial(new javafx.scene.paint.PhongMaterial(Color.WHITE));
		javafx.scene.Group group = new javafx.scene.Group(cube, new javafx.scene.AmbientLight(Color.GRAY), new javafx.scene.PointLight(Color.WHITE));
		javafx.scene.SubScene warm = new javafx.scene.SubScene(group, 2, 2, true, javafx.scene.SceneAntialiasing.BALANCED);
		warm.setCamera(new javafx.scene.PerspectiveCamera(true));
		Region glow = new Region();
		glow.setStyle("-fx-background-color: -velo-accent; -fx-effect: dropshadow(gaussian, -velo-accent-glow, 18, 0.4, 0, 0);");
		glow.resize(2, 2);
		javafx.scene.layout.Pane holder = new javafx.scene.layout.Pane(warm, glow);
		holder.setManaged(false);
		holder.setMouseTransparent(true);
		holder.setOpacity(0.02);
		holder.resizeRelocate(0, 0, 4, 4);
		layers.getChildren().add(holder);
		javafx.animation.PauseTransition later = new javafx.animation.PauseTransition(Duration.seconds(25));
		later.setOnFinished(e -> layers.getChildren().remove(holder));
		later.play();
	}

	/** The glass launcher's backdrop: the chosen pixel scene, or (Velo+) the member's own picture. */
	private void applyBackdrop() {
		if (backdrop == null) {
			return;
		}
		var settings = net.veloclient.launcher.data.LauncherSettings.get();
		java.nio.file.Path customFile = "custom".equals(settings.backdrop) && net.veloclient.launcher.social.StoreApi.isPlusCached()
				? net.veloclient.launcher.data.HomeBackground.file() : null;
		String scene = !settings.backdropPicked || "custom".equals(settings.backdrop) || settings.backdrop == null
				? net.veloclient.launcher.ui.glass.PixelScenes.DEFAULT : settings.backdrop;
		if (!settings.backdropPicked) {
			customFile = null;
		}
		backdrop.setGlassAlpha(settings.glassDarkness);
		backdrop.show(scene, customFile, settings.customBlur, settings.customDim, settings.animateHomeBackground);
	}

	private net.veloclient.launcher.ui.glass.Backdrop backdrop;
	private net.veloclient.launcher.ui.glass.NavRail navRail;

	private static String cssColor(int argb) {
		int a = (argb >>> 24) & 0xFF, r = (argb >> 16) & 0xFF, g = (argb >> 8) & 0xFF, b = argb & 0xFF;
		return String.format(java.util.Locale.ROOT, "rgba(%d,%d,%d,%.3f)", r, g, b, a / 255.0);
	}

	// ---- Shell: top bar + launch bar ----

	private net.veloclient.launcher.ui.TopBar topBar;
	private net.veloclient.launcher.ui.LaunchBar launchBar;
	/** Dev (navtiming): nodes under {@code node}. */
	private static int countNodes(javafx.scene.Node node) {
		int n = 1;
		if (node instanceof javafx.scene.Parent parent) {
			for (javafx.scene.Node child : parent.getChildrenUnmodifiable()) {
				n += countNodes(child);
			}
		}
		return n;
	}

	/** The top-bar page the window is on ("home", "store", ...; "" for a sub page like a profile). */
	private String activePage = "home";
	/** The server each profile was last started for (empty = no server) - a Doctor relaunch goes to the same place. */
	private final java.util.Map<String, java.util.Optional<String>> lastQuickPlay = new java.util.concurrent.ConcurrentHashMap<>();

	private net.veloclient.launcher.ui.TopBar buildTopBar() {
		TextField search = net.veloclient.launcher.ui.HomeSearch.create(this::globalSearchEntries);
		topBar = new net.veloclient.launcher.ui.TopBar(new net.veloclient.launcher.ui.TopBar.Host() {
			@Override
			public void navigate(String page) {
				LauncherApp.this.navigate(page);
			}

			@Override
			public void openCoins() {
				showCoins();
			}

			@Override
			public void openFriends() {
				showFriends();
			}

			@Override
			public void openNotifications(Node anchor) {
				showNotifications(anchor);
			}

			@Override
			public void openAccountMenu(Node anchor) {
				showAccountMenu(anchor);
			}
		}, search);
		refreshNews(false);
		net.veloclient.launcher.social.StoreApi.onWalletChanged(() -> Platform.runLater(this::refreshCoins));
		refreshCoins();
		checkForUpdates(null);
		// launchers left open for days still get updates: a quiet check every 3 hours (background download if on)
		if (!periodicUpdateCheck) {
			periodicUpdateCheck = true;
			javafx.animation.Timeline every3h = new javafx.animation.Timeline(new javafx.animation.KeyFrame(javafx.util.Duration.hours(3), e -> {
				if (!launcherUpdateReady) {
					checkForUpdates(null);
				}
			}));
			every3h.setCycleCount(javafx.animation.Animation.INDEFINITE);
			every3h.play();
		}
		refreshAccountBadge();
		refreshFriendsBadge();
		return topBar;
	}

	private static final List<String> TAB_ORDER = List.of("home", "library", "servers", "locker", "store", "friends", "clips", "news", "testing", "customize", "settings");
	/** Set by a top-bar tab click: which side the next page slides in from. */
	private int navDirection;

	private void navigate(String page) {
		int from = TAB_ORDER.indexOf(activePage);
		int to = TAB_ORDER.indexOf(page);
		navDirection = from < 0 || to < 0 || from == to ? 0 : Integer.signum(to - from);
		switch (page) {
			case "home" -> showHome();
			case "library" -> showLibrary();
			case "servers" -> showServers();
			case "store" -> {
				net.veloclient.launcher.ui.StoreView.closeSubpage();
				showStore();
			}
			case "locker" -> showCosmetics();
			case "news" -> showNews();
			case "clips" -> showMedia();
			case "settings" -> showSettings();
			case "customize" -> showCustomize();
			case "friends" -> showFriends();
			case "testing" -> showTesting();
			default -> showHome();
		}
	}

	/** The Velo Client Tester page: builds, what to test, feedback, and (owners) who tests. */
	/** The Testing nav row: the Tester window (2026-11-24 - replaced the in-launcher Testing page). */
	private void showTesting() {
		net.veloclient.launcher.ui.TesterWindow.open(stage, themeStyle());
		net.veloclient.launcher.ui.TesterWindow.toFront();
	}

	private volatile boolean testerChecked;

	/** Tester build, once connected: what's new in this build (once), then a newer build downloaded in the background. */
	private void testerStartup() {
		Platform.runLater(() -> {
			// the Tester window comes up with the launcher, behind it
			if (stage != null && stage.isShowing()) {
				net.veloclient.launcher.ui.TesterWindow.open(stage, themeStyle());
			}
			if (layers != null) {
				net.veloclient.launcher.ui.TestingView.maybeShowWhatsNew(layers, this::showTesting);
			}
		});
		if (testerChecked) {
			return;
		}
		testerChecked = true;
		java.util.concurrent.CompletableFuture.runAsync(() -> {
			var result = net.veloclient.launcher.launch.TesterUpdate.check(text -> { }, p -> { });
			if (result.ready()) {
				Platform.runLater(() -> {
					if (layers != null) {
						net.veloclient.launcher.ui.TestingView.showUpdateReady(layers, net.veloclient.launcher.launch.TesterUpdate.readyVersion(), result.newest());
					}
				});
			}
		});
	}

	private void setActivePage(String page) {
		activePage = page;
		if (topBar != null) {
			topBar.setActive(page);
			if (!"home".equals(page)) {
				topBar.setPromo(null);
			}
		}
		if (navRail != null) {
			navRail.setActive(page);
		}
		if (backdrop != null) {
			boolean plain = !"home".equals(page);
			boolean changed = backdrop.isPlain() != plain;
			backdrop.setPlain(plain);
			backdrop.setPlainTop(0);
			if (changed) {
				// the glass tint follows (grey pages: neutral) - set before the new page is shown, so it never shows the old one
				applyTheme();
			}
		}
	}

	private void refreshCoins() {
		if (topBar != null) {
			boolean known = session != null && net.veloclient.launcher.social.StoreApi.connected() && net.veloclient.launcher.social.StoreApi.balance() >= 0;
			topBar.setCoins(known ? net.veloclient.launcher.social.StoreApi.balance() : -1);
			topBar.setPlus(net.veloclient.launcher.social.StoreApi.isPlusCached());
		}
	}

	/** The top-bar search: profiles and servers (what Home's search offered), every page and common action, and store items. */
	private List<net.veloclient.launcher.ui.HomeSearch.Entry> globalSearchEntries() {
		List<net.veloclient.launcher.ui.HomeSearch.Entry> entries = new java.util.ArrayList<>(homeSearchEntries());
		Object[][] pages = {
				{"Home", "Page", "start", (Runnable) this::showHome, "home"},
				{"Library", "Page · all profiles", "profiles instances", (Runnable) this::showLibrary, "library"},
				{"Servers", "Page", "multiplayer", (Runnable) this::showServers, "server"},
				{"Store", "Page · wings, cloaks, auras", "shop buy cosmetics", (Runnable) this::showStore, "store"},
				{"Velo+", "Store · subscription", "plus membership cloud clips name style", (Runnable) this::showPlus, "crown"},
				{"Get coins", "Store · Velo Coins", "coins buy balance", (Runnable) this::showCoins, "store"},
				{"Locker", "Page · your cosmetics", "cosmetics cloaks capes wings auras equip", (Runnable) this::showCosmetics, "locker"},
				{"Skins", "Locker · change your skin", "skin change upload", (Runnable) this::showSkins, "skin"},
				{"News", "Page", "updates changelog", (Runnable) this::showNews, "news"},
				{"Clips", "Page · recordings & screenshots", "media video screenshots", (Runnable) this::showMedia, "clips"},
				{"Friends", "Page · friends & party", "chat party social", (Runnable) this::showFriends, "friends"},
				{"Invite friends", "Earn Velo Coins", "referral code invite", (Runnable) this::showReferrals, "gift"},
				{"Settings", "Page", "options preferences memory ram", (Runnable) this::showSettings, "settings"},
				{"Customize", "Page · Velo+", "title screen pause menu escape loading screen background buttons font layout customize",
						(Runnable) this::showCustomize, "palette"},
				{"Report a bug", "Send the Velo team a bug report", "bug report problem broken issue feedback",
						(Runnable) () -> net.veloclient.launcher.ui.BugReportDialog.show(stage), "bug"},
				{"Themes", "Settings · colors", "theme colors appearance custom", (Runnable) this::showThemeEditor, "palette"},
				{"Switch from another client", "Import keybinds, servers, mods", "lunar dawn feather modrinth curseforge import", (Runnable) this::showClientImport, "swap"},
				{"New profile", "Create a profile", "create add instance", (Runnable) this::createNewProfile, "plus"},
				{"My profile", "Account", "account player stats", (Runnable) () -> { if (session != null) { showAccountProfile(); } else { beginSignIn(); } }, "user"},
		};
		for (Object[] page : pages) {
			String icon = (String) page[4];
			entries.add(new net.veloclient.launcher.ui.HomeSearch.Entry((String) page[0], (String) page[1], false, (String) page[2],
					(Runnable) page[3], () -> searchIcon(icon)));
		}
		// Store items: everything that's for sale opens its own page.
		for (var wings : net.veloclient.launcher.data.WingsCatalog.all()) {
			if (wings.inStore()) {
				entries.add(new net.veloclient.launcher.ui.HomeSearch.Entry(wings.name(), "Store · Wings", false, "wings store item",
						() -> showWingDetail(wings), () -> searchIcon("wings")));
			}
		}
		for (var cape : net.veloclient.launcher.data.StoreCatalog.all()) {
			if (cape.inStore()) {
				entries.add(new net.veloclient.launcher.ui.HomeSearch.Entry(cape.name(), "Store · Cloak", false, "cloak store item",
						() -> showStoreItemDetail(cape), () -> searchIcon("cape")));
			}
		}
		for (var effect : net.veloclient.launcher.data.KillFxCatalog.all()) {
			if (effect.inStore()) {
				entries.add(new net.veloclient.launcher.ui.HomeSearch.Entry(effect.name(), "Store · Kill effect", false, "kill effect store item",
						() -> showKillFxDetail(effect), () -> searchIcon("aura")));
			}
		}
		for (var aura : net.veloclient.launcher.data.AuraCatalog.all()) {
			if (aura.inStore()) {
				entries.add(new net.veloclient.launcher.ui.HomeSearch.Entry(aura.name(), "Store · Aura", false, "aura store item",
						() -> showAuraDetail(aura), () -> searchIcon("aura")));
			}
		}
		return entries;
	}

	private Node searchIcon(String icon) {
		StackPane box = new StackPane(net.veloclient.launcher.ui.Icons.icon(icon, 17, Color.web("#C9C9D1")));
		box.setStyle("-fx-background-color: rgba(255,255,255,0.06); -fx-background-radius: 8;");
		box.setPrefSize(32, 32);
		return box;
	}

	private net.veloclient.launcher.ui.LaunchBar buildLaunchBar() {
		launchBar = new net.veloclient.launcher.ui.LaunchBar(new net.veloclient.launcher.ui.LaunchBar.Host() {
			@Override
			public void openProfileSwitcher(Node anchor) {
				showProfileSwitcher(anchor);
			}

			@Override
			public void openProfileOptions() {
				Instance instance = currentProfile();
				if (instance != null) {
					showInstanceDetail(instance);
				} else {
					createNewProfile();
				}
			}

			@Override
			public void play(Button trigger, ProgressBar progress, Label status) {
				playCurrent(trigger, progress, status);
			}

			@Override
			public void relaunch() {
				relaunchCurrent();
			}

			@Override
			public void openPlayMenu(Node anchor) {
				showPlayMenu(anchor);
			}
		});
		RunningInstanceManager.running().addListener((javafx.collections.ListChangeListener<RunningInstanceManager.RunningInstance>) c ->
				Platform.runLater(this::refreshLaunchBar));
		refreshLaunchBar();
		return launchBar;
	}

	/** The launch target Play starts (index {@link #homeProfileIndex} into the ordered list), or null without profiles. */
	private HomeLaunchTarget currentTarget() {
		List<HomeLaunchTarget> targets = orderedLaunchTargetsForHome();
		if (targets.isEmpty()) {
			homeCurrentTarget = null;
			return null;
		}
		homeProfileIndex = Math.max(0, Math.min(homeProfileIndex, targets.size() - 1));
		homeCurrentTarget = targets.get(homeProfileIndex);
		return homeCurrentTarget;
	}

	/**
	 * Points the launch bar at {@code instance} (its plain entry) unless it already targets that profile,
	 * so PLAY/CONNECT on a profile's own page never launches some other profile.
	 */
	private void focusLaunchTarget(Instance instance) {
		HomeLaunchTarget current = currentTarget();
		if (current != null && current.instance().id().equals(instance.id())) {
			return;
		}
		List<HomeLaunchTarget> targets = orderedLaunchTargetsForHome();
		for (int i = 0; i < targets.size(); i++) {
			if (!targets.get(i).isServer() && targets.get(i).instance().id().equals(instance.id())) {
				homeProfileIndex = i;
				refreshLaunchBar();
				return;
			}
		}
	}

	private void selectTarget(int index) {
		homeProfileIndex = index;
		homeLaunchOverride = null;
		refreshLaunchBar();
		if ("home".equals(activePage)) {
			showHome();
		}
	}

	private void refreshLaunchBar() {
		if (launchBar == null) {
			return;
		}
		HomeLaunchTarget target = currentTarget();
		if (target == null) {
			ImageView logo = new ImageView(net.veloclient.launcher.ui.UiImages.resource("/net/veloclient/launcher/images/logo.png", 44, 44));
			launchBar.setTarget(new net.veloclient.launcher.ui.LaunchBar.Target(logo, "No profiles yet", "Create one to start playing", "CREATE PROFILE", false));
			launchBar.setRunning(null, null);
			launchBar.setStatus("");
			launchBar.setModsLine("");
			refreshLaunchBarSocial();
			return;
		}
		Instance instance = target.instance();
		String serverName = homeTargetServerName(target);
		String label = session == null ? "SIGN IN" : serverName != null ? "CONNECT" : "PLAY";
		String meta = instance.mcVersion() + " · Fabric" + (net.veloclient.launcher.launch.GraphicsApi.supported(instance.mcVersion())
				? " · " + (net.veloclient.launcher.launch.GraphicsApi.OPENGL.equals(net.veloclient.launcher.launch.GraphicsApi.effective(instance.id(), instance.mcVersion())) ? "OpenGL" : "Vulkan") : "");
		launchBar.setTarget(new net.veloclient.launcher.ui.LaunchBar.Target(buildSidebarIcon(instance, null, 40),
				instance.name(), meta, session == null ? "SIGN IN" : "PLAY", session != null));
		String goes = homeServerFor(target);
		launchBar.setPlaySub(session == null ? "to start playing" : goes == null ? "to the title screen" : "into " + serverNameFor(goes));
		RunningInstanceManager.RunningInstance running = RunningInstanceManager.running().stream()
				.filter(r -> r.instance().id().equals(instance.id())).findFirst().orElse(null);
		launchBar.setRunning(running == null ? null : running.startedAtEpochMillis(), running == null ? null : running::stop,
				running == null ? null : () -> {
					running.kill();
					net.veloclient.launcher.ui.Toasts.show(content, "info", "#ff5c5c", instance.name() + " killed");
				}, running != null && running.wasStopped());
		launchBar.setStatus(running != null ? "" : session == null ? "Signed out" : "Ready");
		long modsInProfile = modCount(instance);
		launchBar.setModsLine(modsInProfile == 1 ? "1 mod" : modsInProfile + " mods");
		refreshLaunchBarSocial();
	}

	/** "Nova and Kirito are on AsteriaSMP" / "3 friends online" next to the profile switcher. */
	private void refreshLaunchBarSocial() {
		// 2026-11: friends online live in the top strip (text, no heads); the launch bar stays uncluttered.
		if (launchBar != null) {
			launchBar.setSocialLine("");
		}
	}

	/**
	 * Relaunch: asks the running game to close (a normal shutdown - worlds and settings are saved), waits until it
	 * has, then starts the same profile again, into the same server if it was on one.
	 */
	private void relaunchCurrent() {
		HomeLaunchTarget target = currentTarget();
		if (target == null || launchBar == null) {
			return;
		}
		RunningInstanceManager.RunningInstance running = RunningInstanceManager.running().stream()
				.filter(r -> r.instance().id().equals(target.instance().id())).findFirst().orElse(null);
		if (running == null) {
			return;
		}
		relaunchRunning(running);
	}

	/** Relaunch one running game (Home's Running card): it saves and closes, then starts again the same way. */
	private void relaunchRunning(RunningInstanceManager.RunningInstance running) {
		if (running == null || launchBar == null) {
			return;
		}
		Instance instance = running.instance();
		String server = running.serverAddress();
		launchBar.setRelaunching(true);
		// Ask, don't kill: the game saves and closes itself; a request that can't be written falls back to stopping it.
		if (!running.requestClose()) {
			running.stop();
		}
		running.process().onExit().orTimeout(60, java.util.concurrent.TimeUnit.SECONDS).whenComplete((process, error) -> Platform.runLater(() -> {
			if (error != null && running.process().isAlive()) {
				// Didn't close within a minute (stuck): leave it to the player rather than force-killing a game that may be saving.
				launchBar.setRelaunching(false);
				showPlaceholderAlert("Couldn't relaunch", "The game is taking long to close. Close it yourself, then press Play.");
				return;
			}
			// The running list drops it on the FX thread after exit; start once that happened.
			Platform.runLater(() -> launchWithProgress(instance, server, launchBar.playButton(), launchBar.progress(), launchBar.statusLabel()));
		}));
	}

	private void playCurrent(Button trigger, ProgressBar progress, Label status) {
		HomeLaunchTarget target = currentTarget();
		if (target == null) {
			createNewProfile();
			return;
		}
		if (session == null) {
			SignInDialog.show(stage, MICROSOFT_CLIENT_ID, newSession -> {
				onSignedIn(newSession);
				refreshLaunchBar();
			}, error -> showPlaceholderAlert("Sign-in failed", error));
			return;
		}
		launchWithProgress(target.instance(), homeServerFor(target), trigger, progress, status);
	}

	/** Above the profile switcher: every launch target (recent servers and profiles), plus Library and New profile. */
	private void showProfileSwitcher(Node anchor) {
		List<HomeLaunchTarget> targets = orderedLaunchTargetsForHome();
		VBox list = new VBox(2);
		javafx.stage.Popup[] popup = new javafx.stage.Popup[1];
		if (!targets.isEmpty()) {
			Label header = new Label("PLAY NEXT");
			header.getStyleClass().add("popover-section");
			list.getChildren().add(header);
		}
		for (int i = 0; i < Math.min(targets.size(), 9); i++) {
			HomeLaunchTarget target = targets.get(i);
			int index = i;
			String serverName = homeTargetServerName(target);
			Label name = new Label(serverName != null ? serverName : target.instance().name());
			name.getStyleClass().add("t-strong");
			Label meta = new Label(serverName != null ? "Server · via " + target.instance().name() : "Fabric " + target.instance().mcVersion());
			meta.getStyleClass().add("t-muted");
			VBox text = new VBox(2, name, meta);
			HBox.setHgrow(text, Priority.ALWAYS);
			HBox row = new HBox(12, buildSidebarIcon(target.instance(), target.serverAddress(), 34), text);
			if (index == homeProfileIndex) {
				row.getChildren().add(net.veloclient.launcher.ui.Icons.icon("check", 16, Color.web("#3DDC97"), 2.4));
				row.getStyleClass().add("popover-row-active");
			}
			row.setAlignment(Pos.CENTER_LEFT);
			row.getStyleClass().add("popover-row");
			row.setOnMouseClicked(e -> {
				popup[0].hide();
				selectTarget(index);
			});
			list.getChildren().add(row);
		}
		Button library = new Button("Library");
		library.setGraphic(net.veloclient.launcher.ui.Icons.icon("library", 15, Color.web("#C9C9D1")));
		library.getStyleClass().add("button-sm");
		library.setOnAction(e -> {
			popup[0].hide();
			showLibrary();
		});
		Button create = new Button("New profile");
		create.setGraphic(net.veloclient.launcher.ui.Icons.icon("plus", 15, Color.web("#C9C9D1")));
		create.getStyleClass().add("button-sm");
		create.setOnAction(e -> {
			popup[0].hide();
			createNewProfile();
		});
		HBox footer = new HBox(8, library, create);
		footer.setPadding(new Insets(8, 4, 2, 4));
		// Only as tall as the room above the dock: the list used to run down over the profile button and the Play button.
		// More profiles than fit scroll inside the popup, the footer buttons stay in view below them.
		javafx.geometry.Bounds anchorBounds = anchor.localToScreen(anchor.getBoundsInLocal());
		double room = anchorBounds == null ? 420 : anchorBounds.getMinY() - stage.getY() - 90;
		double maxList = Math.max(160, Math.min(440, room - 70));
		ScrollPane listScroll = new ScrollPane(list);
		listScroll.setFitToWidth(true);
		listScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
		listScroll.setMaxHeight(maxList);
		listScroll.setPrefViewportHeight(Math.min(maxList, list.prefHeight(300)));
		listScroll.setStyle("-fx-background-color: transparent; -fx-background: transparent;");
		VBox switcher = new VBox(4, listScroll, footer);
		popup[0] = net.veloclient.launcher.ui.Popover.show(anchor, switcher, net.veloclient.launcher.ui.Popover.Side.ABOVE_LEFT, 340);
	}

	/** The Play button's chevron: launch the selected profile straight into one of the saved servers. */
	private void showPlayMenu(Node anchor) {
		HomeLaunchTarget target = currentTarget();
		if (target == null) {
			return;
		}
		Instance instance = target.instance();
		VBox list = new VBox(2);
		javafx.stage.Popup[] popup = new javafx.stage.Popup[1];
		Label header = new Label("PLAY " + instance.name().toUpperCase(java.util.Locale.ROOT) + " INTO");
		header.getStyleClass().add("popover-section");
		list.getChildren().add(header);
		List<SavedServer> servers = SavedServerStore.loadAll();
		list.getChildren().add(playMenuRow(searchIcon("home"), "Title screen", "No server, just the game", () -> {
			popup[0].hide();
			launchWithProgress(instance, null, launchBar.playButton(), launchBar.progress(), launchBar.statusLabel());
		}));
		for (SavedServer server : servers) {
			ImageView favicon = new ImageView();
			favicon.setFitWidth(32);
			favicon.setFitHeight(32);
			ServerFaviconCache.loadInto(favicon, server.host(), server.port(), fallbackServerIcon());
			list.getChildren().add(playMenuRow(favicon, server.name(), server.address(), () -> {
				popup[0].hide();
				launchWithProgress(instance, server.address(), launchBar.playButton(), launchBar.progress(), launchBar.statusLabel());
			}));
		}
		if (servers.isEmpty()) {
			Label hint = new Label("Add servers on the Servers page to join them from here.");
			hint.getStyleClass().add("t-muted");
			hint.setWrapText(true);
			hint.setPadding(new Insets(4, 10, 6, 10));
			list.getChildren().add(hint);
		}
		ScrollPane scroll = new ScrollPane(list);
		scroll.setFitToWidth(true);
		scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
		scroll.setMaxHeight(420);
		scroll.setPrefViewportHeight(Math.min(420, 52.0 * (servers.size() + 1) + 40));
		popup[0] = net.veloclient.launcher.ui.Popover.show(anchor, scroll, net.veloclient.launcher.ui.Popover.Side.ABOVE_RIGHT, 320);
	}

	private HBox playMenuRow(Node icon, String title, String subtitle, Runnable action) {
		Label name = new Label(title);
		name.getStyleClass().add("t-strong");
		Label meta = new Label(subtitle);
		meta.getStyleClass().add("t-muted");
		VBox text = new VBox(2, name, meta);
		HBox row = new HBox(12, icon, text);
		row.setAlignment(Pos.CENTER_LEFT);
		row.getStyleClass().add("popover-row");
		row.setOnMouseClicked(e -> action.run());
		return row;
	}

	/** The bell: update available, unread news, friend requests and messages, running games. */
	private void showNotifications(Node anchor) {
		refreshNotificationDot();
		VBox list = new VBox(2);
		javafx.stage.Popup[] popup = new javafx.stage.Popup[1];
		Label header = new Label("NOTIFICATIONS");
		header.getStyleClass().add("popover-section");
		list.getChildren().add(header);
		if (backgroundUpdating) {
			list.getChildren().add(downloadNotification());
		} else if (readyRelease != null) {
			var ready = readyRelease;
			list.getChildren().add(notificationRow("download", "#3DDC97", "Launcher " + ready.version() + " is ready",
					"Downloaded - click to restart and update", () -> {
						popup[0].hide();
						if (updateCard == null) {
							showUpdateReady(ready);
						}
					}));
		} else if (availableUpdate != null) {
			list.getChildren().add(notificationRow("download", "#3DDC97", "Update ready",
					"Velo Client " + availableUpdate.version() + " - install now", () -> {
						popup[0].hide();
						net.veloclient.launcher.ui.UpdateDialog.show(stage, availableUpdate);
					}));
		}
		var state = net.veloclient.launcher.social.LauncherSocial.snapshot();
		if (state != null && state.incoming != null) {
			for (var request : state.incoming) {
				list.getChildren().add(notificationRow("user-plus", "#5AA9FF", request.username + " wants to be friends", "Open Friends to accept", () -> {
					popup[0].hide();
					showFriends();
				}));
			}
		}
		if (state != null && state.friends != null) {
			for (var friend : state.friends) {
				if (friend.unread > 0) {
					list.getChildren().add(notificationRow("message", "#BCA6FF", friend.username + " sent you " + (friend.unread == 1 ? "a message" : friend.unread + " messages"),
							"Open the chat", () -> {
								popup[0].hide();
								showFriends();
							}));
				}
			}
		}
		int unread = newsFeed == null ? 0 : net.veloclient.launcher.ui.NewsView.unread(newsFeed);
		if (unread > 0) {
			list.getChildren().add(notificationRow("news", "#FF7A7E", unread == 1 ? "1 new post" : unread + " new posts", "Read what's new", () -> {
				popup[0].hide();
				showNews();
			}));
		}
		for (RunningInstanceManager.RunningInstance ri : RunningInstanceManager.running()) {
			list.getChildren().add(notificationRow("play", "#3DDC97", ri.instance().name() + " is running", describeRunningTarget(ri) + " · view log", () -> {
				popup[0].hide();
				showRunningInstance(ri);
			}));
		}
		if (list.getChildren().size() == 1) {
			Label empty = new Label("You're all caught up.");
			empty.getStyleClass().add("t-muted");
			empty.setPadding(new Insets(8, 10, 12, 10));
			list.getChildren().add(empty);
		}
		popup[0] = net.veloclient.launcher.ui.Popover.show(anchor, list, net.veloclient.launcher.ui.Popover.Side.BELOW_RIGHT, 340);
	}

	private HBox notificationRow(String icon, String color, String title, String subtitle, Runnable action) {
		StackPane badge = new StackPane(net.veloclient.launcher.ui.Icons.icon(icon, 16, Color.web(color)));
		badge.setMinSize(32, 32);
		badge.setMaxSize(32, 32);
		badge.setStyle("-fx-background-color: " + color + "22; -fx-background-radius: 9;");
		return playMenuRow(badge, title, subtitle, action);
	}

	private void refreshNotificationDot() {
		if (topBar == null) {
			return;
		}
		var state = net.veloclient.launcher.social.LauncherSocial.snapshot();
		boolean social = state != null && ((state.incoming != null && !state.incoming.isEmpty())
				|| (state.friends != null && state.friends.stream().anyMatch(f -> f.unread > 0)));
		int unread = newsFeed == null ? 0 : net.veloclient.launcher.ui.NewsView.unread(newsFeed);
		topBar.setNotificationDot(availableUpdate != null || backgroundUpdating || readyRelease != null || social || unread > 0);
	}

	/** The account pill: profile, invites, skins, theme, account switching and sign out. */
	private void showAccountMenu(Node anchor) {
		VBox list = new VBox(2);
		javafx.stage.Popup[] popup = new javafx.stage.Popup[1];
		if (session == null) {
			list.getChildren().add(notificationRow("user", "#FF7A7E", "Sign in with Microsoft", "Needed to play and sync cosmetics", () -> {
				popup[0].hide();
				beginSignIn();
			}));
		} else {
			Label name = new Label(session.username());
			name.getStyleClass().add("t-heading");
			Label tier = new Label(net.veloclient.launcher.social.StoreApi.isPlusCached() ? "Velo+ member" : "Velo Client player");
			tier.getStyleClass().add("t-muted");
			HBox headerRow = new HBox(12, net.veloclient.launcher.ui.Heads.head(session.uuid(), session.username(), 40), new VBox(2, name, tier));
			headerRow.setAlignment(Pos.CENTER_LEFT);
			headerRow.setPadding(new Insets(6, 8, 10, 8));
			list.getChildren().add(headerRow);
			list.getChildren().add(menuRow("user", "My profile", () -> {
				popup[0].hide();
				showAccountProfile();
			}));
			list.getChildren().add(menuRow("gift", "Invite friends · earn coins", () -> {
				popup[0].hide();
				showReferrals();
			}));
			list.getChildren().add(menuRow("skin", "Skins", () -> {
				popup[0].hide();
				showSkins();
			}));
		}
		list.getChildren().add(menuRow("palette", "Themes", () -> {
			popup[0].hide();
			showThemeEditor();
		}));
		List<MinecraftSession> accounts = AuthSession.loadAllAccounts();
		if (!accounts.isEmpty()) {
			Label header = new Label("ACCOUNTS");
			header.getStyleClass().add("popover-section");
			list.getChildren().add(header);
			for (MinecraftSession account : accounts) {
				boolean active = session != null && session.uuid().equals(account.uuid());
				Label accountName = new Label(account.username());
				accountName.getStyleClass().add("t-strong");
				HBox.setHgrow(accountName, Priority.ALWAYS);
				accountName.setMaxWidth(Double.MAX_VALUE);
				HBox row = new HBox(10, net.veloclient.launcher.ui.Heads.head(account.uuid(), account.username(), 24), accountName);
				if (active) {
					row.getChildren().add(net.veloclient.launcher.ui.Icons.icon("check", 15, Color.web("#3DDC97"), 2.4));
				}
				row.setAlignment(Pos.CENTER_LEFT);
				row.getStyleClass().add("popover-row");
				row.setOnMouseClicked(e -> {
					popup[0].hide();
					if (!active) {
						switchAccount(account);
					}
				});
				list.getChildren().add(row);
			}
		}
		list.getChildren().add(menuRow("plus", "Add account", () -> {
			popup[0].hide();
			beginSignIn();
		}));
		if (session != null) {
			HBox signOutRow = menuRow("logout", "Sign out", () -> {
				popup[0].hide();
				signOut();
			});
			((Label) signOutRow.getChildren().get(1)).setStyle("-fx-text-fill: -velo-danger;");
			list.getChildren().add(signOutRow);
		}
		popup[0] = net.veloclient.launcher.ui.Popover.show(anchor, list, net.veloclient.launcher.ui.Popover.Side.ABOVE_LEFT, 290);
	}

	private HBox menuRow(String icon, String text, Runnable action) {
		Label label = new Label(text);
		label.getStyleClass().add("t-strong");
		label.setStyle("-fx-font-family: 'Geist Medium';");
		HBox row = new HBox(12, net.veloclient.launcher.ui.Icons.icon(icon, 17, Color.web("#A9A9B3")), label);
		row.setAlignment(Pos.CENTER_LEFT);
		row.getStyleClass().add("popover-row");
		row.setOnMouseClicked(e -> action.run());
		return row;
	}

	private void showRunningInstance(RunningInstanceManager.RunningInstance ri) {
		setActivePage("");
		setContent(RunningInstanceView.build(ri, theme, this::showHome, this::refreshLaunchBar));
	}

	/** "Singleplayer" is the best-effort default when no Quick Play target is known - the launcher can't see what a player does once inside a plain launch (host their own world vs. connect manually elsewhere), only what it launched them into. */
	private String describeRunningTarget(RunningInstanceManager.RunningInstance ri) {
		String address = ri.serverAddress();
		if (address == null) {
			return "Singleplayer";
		}
		return SavedServerStore.loadAll().stream().filter(s -> s.address().equals(address)).findFirst()
				.map(SavedServer::name).orElse(address);
	}

	// ---- Idle mode: the launcher mostly sits in the background while you play ----

	private boolean idle;
	private javafx.animation.PauseTransition idleDelay;

	/**
	 * While the window is minimized - or unfocused with a game running - the launcher drops the
	 * current page (stopping every animation and 3D view on it), empties its image caches and
	 * hands the freed heap back to the OS. Coming back rebuilds the page you were on.
	 */
	private void installIdleMode() {
		idleDelay = new javafx.animation.PauseTransition(Duration.seconds(4));
		idleDelay.setOnFinished(e -> enterIdle());
		Runnable evaluate = () -> {
			boolean background = stage.isIconified() || !stage.isShowing()
					|| (!stage.isFocused() && !RunningInstanceManager.running().isEmpty());
			if (background && !idle) {
				idleDelay.playFromStart();
			} else if (!background) {
				idleDelay.stop();
				if (idle) {
					leaveIdle();
				}
			}
		};
		// Friends see the launcher as online only while it is in front (or was a moment ago).
		Runnable reportActive = () -> net.veloclient.launcher.social.LauncherSocial.setWindowActive(stage.isFocused() && !stage.isIconified());
		stage.iconifiedProperty().addListener((o, a, b) -> reportActive.run());
		stage.focusedProperty().addListener((o, a, b) -> reportActive.run());
		stage.iconifiedProperty().addListener((o, a, b) -> evaluate.run());
		stage.focusedProperty().addListener((o, a, b) -> {
			if (b) {
				checkAccountSkin(); // back from the game, where the skin may have changed
			}
			// Unfocused-with-a-game waits longer: alt-tabbing out for a second shouldn't rebuild pages.
			idleDelay.setDuration(Duration.seconds(stage.isIconified() ? 4 : 45));
			evaluate.run();
		});
		stage.showingProperty().addListener((o, a, b) -> evaluate.run());
		installQuietTrim();
	}

	private long lastInputNanos = System.nanoTime();
	private boolean trimWanted = true;

	/**
	 * In front, too: the heap only shrinks after a collection, so one heavy page (3D views,
	 * big pictures) used to keep the launcher at its peak for as long as it stayed open. Once nobody has touched it for
	 * a few seconds and a good chunk of the heap sits unused, collect - the short pause lands while no one is clicking.
	 */
	private void installQuietTrim() {
		stage.addEventFilter(javafx.scene.input.InputEvent.ANY, e -> lastInputNanos = System.nanoTime());
		javafx.animation.Timeline check = new javafx.animation.Timeline(new javafx.animation.KeyFrame(Duration.seconds(6), e -> {
			if (idle || System.nanoTime() - lastInputNanos < 12_000_000_000L) {
				return;
			}
			long unused = Runtime.getRuntime().freeMemory(); // committed but not in use
			if (trimWanted || unused > 48L * 1024 * 1024) {
				trimWanted = false;
				System.gc();
				Thread.ofVirtual().start(NativeMemory::trim);
			}
		}));
		check.setCycleCount(javafx.animation.Animation.INDEFINITE);
		check.play();
	}

	private void enterIdle() {
		if (idle) {
			return;
		}
		idle = true;
		content.getChildren().clear();
		pageNode = null;
		leavingPage = null;
		net.veloclient.launcher.ui.LauncherCaches.trimAll();
		// A full collection shrinks the heap right away (G1 + MaxHeapFreeRatio, see launcher/build.gradle).
		System.gc();
		Thread.ofVirtual().start(NativeMemory::trim);
		LauncherLog.info("Launcher idle - page released, caches cleared");
	}

	private void leaveIdle() {
		idle = false;
		Runnable page = currentPage;
		(page != null ? page : (Runnable) this::showHome).run();
	}

	private void setContent(Node node) {
		Node previous = pageNode != null && pageNode.getParent() == content ? pageNode : null;
		if (previous == node) {
			return;
		}
		if (leavingPage != null) {
			if (leavingFade != null) {
				leavingFade.stop();
				leavingFade = null;
			}
			content.getChildren().remove(leavingPage);
			leavingPage.setMouseTransparent(false);
			leavingPage.setOpacity(1);
			leavingPage = null;
		}
		// The same page built again (equip, select, edit, a reload finishing): keep where it was scrolled to, no page animation.
		if (homeArcade != null && !"home".equals(activePage)) {
			homeArcade.suspend();
		}
		boolean rebuilt = net.veloclient.launcher.ui.ScrollKeeper.samePage(previous, node);
		List<?> scroll = rebuilt ? net.veloclient.launcher.ui.ScrollKeeper.captureAll(previous) : List.of();
		pageNode = node;
		if (rebuilt || previous == null) {
			content.getChildren().setAll(node);
		} else {
			// 2026-11-26: the old page stays up (frozen, on top, not clickable) through the new page's first frame - that
			// frame is the heavy one (CSS, layout: 150-300 ms for the profile page) and showed an empty window before.
			// Once it's out, the old page fades away while the new one makes its entrance.
			Node leaving = previous;
			leaving.setMouseTransparent(true);
			content.getChildren().setAll(node, leaving);
			leavingPage = leaving;
			net.veloclient.launcher.ui.UiMotion.afterFirstFrame(() -> {
				if (leavingPage != leaving) {
					return;
				}
				javafx.animation.FadeTransition out = new javafx.animation.FadeTransition(Duration.millis(140), leaving);
				out.setToValue(0);
				out.setOnFinished(e -> {
					if (leavingPage != leaving) {
						return;
					}
					content.getChildren().remove(leaving);
					leaving.setMouseTransparent(false);
					leaving.setOpacity(1);
					leavingPage = null;
					leavingFade = null;
				});
				leavingFade = out;
				out.play();
			});
		}
		// glass right away: a frame without it showed every panel in the plain tint first (the flicker on page switches)
		net.veloclient.launcher.ui.glass.Glass.applyNow(node);
		trimWanted = true; // the old page's views and textures are garbage now
		if (rebuilt) {
			net.veloclient.launcher.ui.ScrollKeeper.restoreAll(node, scroll);
		} else {
			net.veloclient.launcher.ui.UiMotion.enterFrom(node, navDirection);
			net.veloclient.launcher.ui.UiMotion.stagger(node);
		}
		navDirection = 0;
	}

	// ---- Home / title screen: one-click launch + the profile carousel ----

	/**
	 * One thing the Home carousel's Play button can one-click launch: either
	 * a profile on its own, or a profile launched straight into a specific
	 * server ({@code serverAddress} non-null) - the same distinction {@link
	 * QuickLaunchStore.Entry} already tracks. Collapsing every quick-launch
	 * entry down to just its {@link Instance} (the old {@code
	 * orderedProfilesForHome()} did exactly this) silently dropped which
	 * server it was a shortcut *into* - a real, confirmed bug where "launch
	 * straight back into the server you last played on" (one of the original
	 * points of this carousel) never actually showed up as its own carousel
	 * entry, only the bare profile did.
	 */
	/** What the home search offers: every profile (and server shortcut in the carousel), and every saved server. */
	private List<net.veloclient.launcher.ui.HomeSearch.Entry> homeSearchEntries() {
		List<net.veloclient.launcher.ui.HomeSearch.Entry> entries = new java.util.ArrayList<>();
		List<HomeLaunchTarget> targets = orderedLaunchTargetsForHome();
		java.util.Set<String> profilesListed = new java.util.HashSet<>();
		for (int i = 0; i < targets.size(); i++) {
			HomeLaunchTarget target = targets.get(i);
			int index = i;
			Instance instance = target.instance();
			if (target.isServer()) {
				entries.add(new net.veloclient.launcher.ui.HomeSearch.Entry(target.serverAddress(), "via " + instance.name() + "  ·  " + instance.mcVersion(),
						true, instance.name() + " " + instance.mcVersion() + " " + target.serverAddress(), () -> jumpToHomeTarget(index),
						() -> buildSidebarIcon(instance, target.serverAddress(), 32)));
			} else if (profilesListed.add(instance.id())) {
				entries.add(new net.veloclient.launcher.ui.HomeSearch.Entry(instance.name(), "Fabric " + instance.mcVersion(), false,
						instance.mcVersion() + " fabric", () -> jumpToHomeTarget(index), () -> renderInstanceIcon(instance, 32)));
			}
		}
		java.util.Map<String, Instance> byId = new java.util.HashMap<>();
		InstanceStore.loadAll().forEach(i -> byId.put(i.id(), i));
		for (SavedServer server : SavedServerStore.loadAll()) {
			Instance profile = server.instanceId() == null ? null : byId.get(server.instanceId());
			String subtitle = server.address() + (profile != null ? "  ·  " + profile.name() + " " + profile.mcVersion() : "");
			entries.add(new net.veloclient.launcher.ui.HomeSearch.Entry(server.name(), subtitle, true,
					server.host() + " " + (profile != null ? profile.name() + " " + profile.mcVersion() : ""), () -> {
						// The carousel entry for this server if there is one, otherwise the Servers page.
						for (int i = 0; i < targets.size(); i++) {
							if (targets.get(i).isServer() && targets.get(i).serverAddress().equalsIgnoreCase(server.address())) {
								jumpToHomeTarget(i);
								return;
							}
						}
						showServers();
					}, () -> buildSidebarIcon(profile, server.address(), 32)));
		}
		return entries;
	}

	private void jumpToHomeTarget(int index) {
		homeProfileIndex = index;
		showHome();
	}

	private record HomeLaunchTarget(Instance instance, String serverAddress) {
		boolean isServer() {
			return serverAddress != null;
		}
	}

	/**
	 * Every recent quick-launch (profile-only or straight-into-a-server, up
	 * to {@link QuickLaunchStore}'s own history cap), most-recent first, then
	 * every other profile that's never been launched at all, ordered newest-
	 * created first - "the last thing you launched" (a plain profile launch
	 * or a server quick-play) is always index 0, exactly what the Play
	 * button should one-click launch again.
	 */
	private List<HomeLaunchTarget> orderedLaunchTargetsForHome() {
		List<Instance> all = InstanceStore.loadAll();
		java.util.Map<String, Instance> byId = new java.util.HashMap<>();
		for (Instance instance : all) {
			byId.put(instance.id(), instance);
		}
		List<HomeLaunchTarget> targets = new java.util.ArrayList<>();
		java.util.Set<String> coveredInstanceIds = new java.util.HashSet<>();
		for (QuickLaunchStore.Entry entry : QuickLaunchStore.loadAll()) {
			Instance instance = byId.get(entry.instanceId());
			if (instance == null) {
				continue; // profile since deleted
			}
			targets.add(new HomeLaunchTarget(instance, entry.serverAddress()));
			// Only a plain launch covers the profile itself - one used to join a server still gets its own
			// plain entry (it used to vanish from the list after the first server launch).
			if (entry.serverAddress() == null || entry.serverAddress().isBlank()) {
				coveredInstanceIds.add(instance.id());
			}
		}
		List<Instance> neverLaunched = new java.util.ArrayList<>();
		for (Instance instance : all) {
			if (!coveredInstanceIds.contains(instance.id())) {
				neverLaunched.add(instance);
			}
		}
		neverLaunched.sort(Comparator.comparingLong(Instance::createdAtEpochMillis).reversed());
		for (Instance instance : neverLaunched) {
			targets.add(new HomeLaunchTarget(instance, null));
		}
		return targets;
	}

	/** The server's saved name (falling back to its address) when {@code target} is a server quick-play shortcut, else null. */
	private String homeTargetServerName(HomeLaunchTarget target) {
		if (!target.isServer()) {
			return null;
		}
		return SavedServerStore.loadAll().stream().filter(s -> s.address().equals(target.serverAddress())).findFirst()
				.map(SavedServer::name).orElse(target.serverAddress());
	}

	/** Home's news column - a bad post must never take Home (or the launcher's start) down with it. */
	private VBox safeWhatsNew() {
		try {
			return buildHomeWhatsNew();
		} catch (RuntimeException error) {
			LauncherLog.warn("Couldn't build What's new", error);
			net.veloclient.launcher.ui.LauncherErrors.offer(error);
			return new VBox();
		}
	}

	private boolean saleChecked;

	/** Once per start: loads the catalog for its sale - Home gets the strip, and a running sale its pop-up once. */
	/** Dev only ({@code -Dvelo.promo=<folder>}): the launcher is being filmed for a promo video. */
	private static final boolean PROMO = System.getProperty("velo.promo") != null;

	private void checkSale() {
		if (PROMO) {
			return;
		}
		if (saleChecked) {
			return;
		}
		saleChecked = true;
		CompletableFuture.supplyAsync(() -> {
			try {
				return net.veloclient.launcher.social.StoreApi.catalog();
			} catch (Exception e) {
				return null;
			}
		}, Executors.newVirtualThreadPerTaskExecutor()).thenAccept(catalog -> Platform.runLater(() -> {
			if (net.veloclient.launcher.ui.SaleUi.sale(catalog) == null) {
				return;
			}
			if ("home".equals(activePage)) {
				// slide the strip in (re-running showHome() rebuilt and re-animated the whole page a second after the 3D
				// player appeared - the "weird refresh")
				insertHomeSale(net.veloclient.launcher.ui.SaleUi.sale(catalog), true);
			}
			net.veloclient.launcher.ui.SaleUi.maybePopup(layers, catalog, this::showCoins, this::showPlus);
		}));
	}

	// ---- Christmas (dev launcher first): the snowy Home and the Advent calendar ----

	/** The pixel-art Christmas Home. Dev builds only for now - promoting means a December check here. */
	/** The winter Home and the advent calendar button: Dec 1-26 for everyone (the dev build always, for testing). */
	private static boolean christmasHome() {
		if (AppVersion.DEV) {
			return true;
		}
		java.time.LocalDate today = java.time.LocalDate.now(java.time.ZoneId.of("Europe/Berlin"));
		return today.getMonth() == java.time.Month.DECEMBER && today.getDayOfMonth() <= 26;
	}

	private boolean adventOpen;
	private String adventCheckedFor;

	/** Home's corner button: opens the calendar any time (today's door or a look at the opened ones). */
	private Node adventButton() {
		Button button = new Button("Advent calendar");
		button.setGraphic(net.veloclient.launcher.ui.Icons.icon("gift", 15, Color.web("#FFD27A")));
		button.setStyle("-fx-font-family: 'Monocraft'; -fx-font-size: 12px; -fx-text-fill: #FFE6A0; -fx-background-color: rgba(8,12,32,0.72);"
				+ "-fx-border-color: rgba(255,210,122,0.55); -fx-border-width: 1; -fx-background-radius: 8; -fx-border-radius: 8; -fx-padding: 7 12 7 10;");
		button.setCursor(javafx.scene.Cursor.HAND);
		StackPane.setAlignment(button, Pos.TOP_RIGHT);
		StackPane.setMargin(button, new Insets(26, 26, 0, 0));
		// level with the news card next to it (it sat 2 px higher, 2026-11-26)
		HBox.setMargin(button, new Insets(2, 0, 0, 0));
		button.setOnAction(e -> showAdvent(true));
		return button;
	}

	/**
	 * After every sign-in / account switch: the calendar opens on its own when today's door is still closed - once per
	 * account and launcher start, and only when nothing else (onboarding, the update pop-up, a dialog) is on top.
	 */
	private void maybeShowAdvent(int attempt) {
		if (!christmasHome() || session == null || adventOpen || System.getProperty("velo.launcherTour") != null) {
			return;
		}
		String account = session.uuid();
		if (account == null || account.equals(adventCheckedFor)) {
			return;
		}
		boolean covered = layers == null || layers.getChildren().size() > 1;
		if (covered) {
			if (attempt < 40) {
				javafx.animation.PauseTransition later = new javafx.animation.PauseTransition(javafx.util.Duration.seconds(3));
				later.setOnFinished(e -> maybeShowAdvent(attempt + 1));
				later.play();
			}
			return;
		}
		adventCheckedFor = account;
		showAdvent(false);
	}

	private void showAdvent(boolean always) {
		if (adventOpen) {
			return;
		}
		adventOpen = true;
		CompletableFuture.supplyAsync(() -> {
			try {
				return net.veloclient.launcher.social.StoreApi.advent();
			} catch (Exception e) {
				LauncherLog.warn("Advent calendar unavailable", e);
				return null;
			}
		}, Executors.newVirtualThreadPerTaskExecutor()).thenAccept(calendar -> Platform.runLater(() -> {
			boolean show = calendar != null && (always ? calendar.has("running") && calendar.get("running").getAsBoolean()
					: net.veloclient.launcher.ui.AdventCalendar.wantsAttention(calendar));
			if (!show) {
				adventOpen = false;
				if (always && homeHero != null) {
					net.veloclient.launcher.ui.Toasts.show(homeHero, "clock", "#9AA3B8", "The Advent calendar opens on December 1");
				}
				return;
			}
			net.veloclient.launcher.ui.AdventCalendar.show(layers, calendar, new net.veloclient.launcher.ui.AdventCalendar.Host() {
				@Override
				public void openLocker() {
					showCosmetics();
				}

				@Override
				public void rewardsChanged() {
					refreshOwned();
				}
			}, () -> adventOpen = false);
		}));
	}

	private void showHome() {
		currentPage = this::showHome;
		setActivePage("home");
		HomeLaunchTarget target = currentTarget();

		// 2026-11-25 glass Home: greeting top left, your 3D player in the middle with the Name Style tag, the play card
		// under it, and a column on the right (news, running games, friends). The pixel backdrop shows all around.
		StackPane hero = new StackPane();
		hero.getStyleClass().add("home-glass");
		hero.setMinSize(0, 0);
		Region fade = new Region();
		fade.setMouseTransparent(true);

		// (no greeting: the owner found "Good morning <name>" pointless - the name tag is on the player already)
		HBox topRow = new HBox();
		topRow.setAlignment(Pos.TOP_RIGHT);
		if (christmasHome() && session != null) {
			topRow.getChildren().add(adventButton());
		}

		StackPane playerStage = homePlayerStage();
		// your party stands beside you, invite slots on the right (game-lobby style)
		Node lobby = session != null || System.getProperty("velo.tourParty") != null
				? net.veloclient.launcher.ui.glass.PartyLobby.wrap(playerStage) : playerStage;
		VBox.setVgrow(lobby, Priority.ALWAYS);

		Node below;
		if (target == null) {
			Button importButton = new Button("Switch from another client");
			importButton.setGraphic(net.veloclient.launcher.ui.Icons.icon("swap", 15, Color.web("#E4E4E8")));
			importButton.getStyleClass().add("home-chip");
			importButton.setOnAction(e -> showClientImport());
			HBox row = new HBox(importButton);
			row.setAlignment(Pos.CENTER);
			below = row;
		} else {
			below = homeLaunchInto(target);
		}
		VBox playCard = launchBar.homeCard(below);
		playCard.setMaxWidth(560);
		playCard.setPrefWidth(560);
		Label footer = new Label("VELO " + AppVersion.VERSION.toUpperCase(java.util.Locale.ROOT) + "  ·  " + (session == null ? "SIGNED OUT" : "READY"));
		footer.getStyleClass().add("home-footer");
		// no version / READY line under the dock (VELO-182); the dock sits a little up, over the player's feet
		footer.setVisible(false);
		footer.setManaged(false);
		VBox playColumn = new VBox(10, playCard, footer);
		playColumn.setAlignment(Pos.TOP_CENTER);
		playColumn.setTranslateY(-22);

		VBox center = new VBox(0, topRow, lobby, playColumn);
		center.setMinWidth(0);
		homeCenter = center;
		homeTopRow = topRow;
		homeLobby = lobby;
		homeFooter = footer;
		com.google.gson.JsonObject sale = net.veloclient.launcher.ui.SaleUi.sale(net.veloclient.launcher.social.StoreApi.cachedCatalog());
		if (sale != null) {
			insertHomeSale(sale, false);
		}
		checkSale();

		VBox right = new VBox(12);
		right.setMinWidth(300);
		right.setPrefWidth(300);
		right.setMaxWidth(300);
		Node news = homeNewsCard();
		if (news != null) {
			right.getChildren().add(news);
		}
		right.getChildren().add(net.veloclient.launcher.ui.glass.HomePanels.running(new net.veloclient.launcher.ui.glass.HomePanels.RunningHost() {
			@Override
			public void show(RunningInstanceManager.RunningInstance running) {
				net.veloclient.launcher.ui.glass.GameWindow.focus(running.process()).thenAccept(ok -> {
					if (!ok) {
						Platform.runLater(() -> showRunningInstance(running));
					}
				});
			}

			@Override
			public void logs(RunningInstanceManager.RunningInstance running) {
				showRunningInstance(running);
			}

			@Override
			public void relaunch(RunningInstanceManager.RunningInstance running) {
				relaunchRunning(running);
			}
		}, target == null ? null : target.instance().name(), launchBar.progress(), launchBar.preparingProperty()));
		right.getChildren().add(net.veloclient.launcher.ui.glass.HomePanels.friends(
				address -> joinFriendServer(address, launchBar.playButton(), launchBar.progress(), launchBar.statusLabel()), this::showFriends));
		// party chat at the bottom of the column while you're in a party (hides itself otherwise)
		homeRight = right;
		homePartyChat = null;
		if (session != null || System.getProperty("velo.tourParty") != null) {
			addHomePartyChat(right);
		}
		ScrollPane rightScroll = new ScrollPane(right);
		rightScroll.setFitToHeight(true);
		rightScroll.setFitToWidth(true);
		rightScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
		rightScroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
		rightScroll.getStyleClass().add("home-right");
		rightScroll.setMinWidth(304);
		rightScroll.setPrefWidth(304);
		rightScroll.setMaxWidth(304);

		HBox layout = new HBox(24, center, rightScroll);
		HBox.setHgrow(center, Priority.ALWAYS);
		// The player and the Play dock sit in the middle of the WHOLE window, not of what is left beside the right column
		// (VELO-182): shifted right by half of what the right column and the rail do not share.
		Runnable centreOnWindow = () -> {
			if (hero.getScene() == null || lobby.getScene() == null) {
				return;
			}
			double left = hero.localToScene(0, 0).getX();
			double shift = Math.max(0, Math.min(110, (rightScroll.getWidth() + 24 - left) / 2));
			lobby.setTranslateX(shift);
			playColumn.setTranslateX(shift);
		};
		hero.widthProperty().addListener((o, a, w) -> centreOnWindow.run());
		hero.sceneProperty().addListener((o, a, scene) -> Platform.runLater(centreOnWindow));
		Platform.runLater(centreOnWindow);
		layout.setPadding(new Insets(0, 0, 4, 0));
		hero.getChildren().addAll(fade, layout);
		homeHero = hero;
		homeHeroText = layout;
		homeHeroFade = fade;
		if (homeArcade != null && homeArcade.playing() && !homeArcade.fullscreen()) {
			hero.getChildren().add(hero.getChildren().indexOf(fade), homeArcade);
			layout.setOpacity(0);
			layout.setMouseTransparent(true);
		}
		setContent(hero);
		refreshLaunchBar();
		maybeStartPendingTour();
	}

	private static java.nio.file.Path tourPendingMarker() {
		return VeloPaths.config().resolve("launcher-tour-pending");
	}

	private javafx.animation.PauseTransition pendingTour;

	/** The launcher tour after the setup guide: on Home, once Home has settled and nothing (import, a dialog) is on top. */
	private void maybeStartPendingTour() {
		if (!Files.exists(tourPendingMarker()) || net.veloclient.launcher.ui.glass.LauncherTour.done()) {
			return;
		}
		if (pendingTour != null) {
			pendingTour.stop();
		}
		pendingTour = new javafx.animation.PauseTransition(Duration.millis(1100));
		pendingTour.setOnFinished(e -> {
			pendingTour = null;
			if (!"home".equals(activePage) || layers.getChildren().size() > 2 || homeArcade != null && homeArcade.playing()) {
				return;   // still busy (setup / import / a dialog): the next Home visit tries again
			}
			try {
				Files.deleteIfExists(tourPendingMarker());
			} catch (java.io.IOException ignored) {
				// shows again next time - harmless
			}
			startLauncherTour(0);
		});
		pendingTour.play();
	}

	/** Home's centre column (the sale strip goes on top of it when the catalog arrives late). */
	private VBox homeCenter;
	/** The parts of the glass Home that depend on the account - an account change updates just these. */
	private HBox homeTopRow;
	private Node homeLobby;
	private Label homeFooter;
	private VBox homeRight;
	private Node[] homePartyChat;

	private void addHomePartyChat(VBox right) {
		Region chatPush = new Region();
		VBox.setVgrow(chatPush, Priority.SOMETIMES);
		Node chat = net.veloclient.launcher.ui.glass.PartyChat.create();
		right.getChildren().addAll(chatPush, chat);
		homePartyChat = new Node[] {chatPush, chat};
	}

	/**
	 * Sign-in, sign-out or account switch while the glass Home is open: only what belongs to the account changes
	 * (name tag, skin, party, footer, advent button) - the window, the right column and the 3D player stay, so
	 * nothing flickers. False when Home isn't the glass Home on screen (the caller re-shows the page then).
	 */
	private boolean refreshHomeForAccount(MinecraftSession before) {
		if (!"home".equals(activePage) || homeCenter == null || homeCenter.getScene() == null || homeLobby == null
				|| homeLobby.getParent() != homeCenter || homeFooter == null || homeRight == null) {
			return false;
		}
		MinecraftSession now = session;
		homeFooter.setText("VELO " + AppVersion.VERSION.toUpperCase(java.util.Locale.ROOT) + "  ·  " + (now == null ? "SIGNED OUT" : "READY"));
		if (homeTopRow != null) {
			homeTopRow.getChildren().clear();
			if (christmasHome() && now != null) {
				homeTopRow.getChildren().add(adventButton());
			}
		}
		boolean party = now != null || System.getProperty("velo.tourParty") != null;
		if (party && homePartyChat == null) {
			addHomePartyChat(homeRight);
			for (Node n : homePartyChat) {
				n.setOpacity(0);
				javafx.animation.FadeTransition in = new javafx.animation.FadeTransition(Duration.millis(260), n);
				in.setToValue(1);
				in.play();
			}
		} else if (!party && homePartyChat != null) {
			homeRight.getChildren().removeAll(homePartyChat);
			homePartyChat = null;
		}
		if (before != null && now != null) {
			// another account: same stage, new name tag and a cross-faded model once the skin is there
			if (!now.username().equals(homeTagName)) {
				homeTagName = now.username();
				if (homeTagColumn != null && !homeTagColumn.getChildren().isEmpty() && homeTagColumn.getChildren().getFirst() == homePlayerSlot) {
					Node tag = net.veloclient.launcher.ui.NameTag.create(homeTagName, net.veloclient.launcher.social.StoreApi.isPlusCached());
					tag.setOpacity(0);
					homeTagColumn.getChildren().addFirst(tag);
					javafx.animation.FadeTransition in = new javafx.animation.FadeTransition(Duration.millis(260), tag);
					in.setToValue(1);
					in.play();
				} else {
					refreshHomeTag();
				}
			}
			CompletableFuture.supplyAsync(() -> SkinFetcher.fetch(now), Executors.newVirtualThreadPerTaskExecutor()).exceptionally(e -> null)
					.thenAccept(skin -> Platform.runLater(() -> {
						if (skin == null || session != now) {
							return;
						}
						homeSkin = skin;
						if (homeArcade != null) {
							homeArcade.setSkin(skin.pngBytes(), skin.slim());
						}
						refreshHomePlayer();
					}));
			return true;
		}
		// signed in for the first time / signed out: there was no player (or there is none now) - swap only the
		// stage in the middle, with a short fade, and let the new player make its usual entrance
		StackPane playerStage = homePlayerStage();
		Node lobby = party ? net.veloclient.launcher.ui.glass.PartyLobby.wrap(playerStage) : playerStage;
		VBox.setVgrow(lobby, Priority.ALWAYS);
		Node old = homeLobby;
		homeLobby = lobby;
		int at = homeCenter.getChildren().indexOf(old);
		lobby.setOpacity(0);
		homeCenter.getChildren().set(at, lobby);
		javafx.animation.FadeTransition in = new javafx.animation.FadeTransition(Duration.millis(320), lobby);
		in.setToValue(1);
		in.play();
		if (now == null) {
			homeSkin = null;
		}
		return true;
	}

	/** The sale strip at the very top - in the top bar's empty space, on Home only. */
	private void insertHomeSale(com.google.gson.JsonObject sale, boolean animate) {
		if (PROMO) {
			return;
		}
		if (sale == null || topBar == null || topBar.hasPromo()) {
			return;
		}
		Node strip = net.veloclient.launcher.ui.SaleUi.banner(sale, this::showCoins, 40);
		strip.getStyleClass().add("home-sale");
		topBar.setPromo(strip);
		if (animate) {
			strip.setOpacity(0);
			strip.setTranslateY(-14);
			javafx.animation.FadeTransition fade = new javafx.animation.FadeTransition(Duration.millis(320), strip);
			fade.setToValue(1);
			javafx.animation.TranslateTransition slide = new javafx.animation.TranslateTransition(Duration.millis(420), strip);
			slide.setToY(0);
			slide.setInterpolator(javafx.animation.Interpolator.SPLINE(0.2, 0.9, 0.2, 1));
			new javafx.animation.ParallelTransition(fade, slide).play();
		}
	}

	/** Where Play goes on Home: null = the target's own choice, "" = the title screen, else a server address. */
	private String homeLaunchOverride;

	/**
	 * "LAUNCH INTO": one row of chips - the title screen, then the servers you played last (the picked one always shows),
	 * and "More" for every other saved server. The picked chip is where Play goes.
	 */
	private Node homeLaunchInto(HomeLaunchTarget target) {
		// (no "LAUNCH INTO" caption any more - owner 2026-11-25: unnecessary; the chips speak for themselves)
		String chosen = homeLaunchOverride != null ? homeLaunchOverride : target.serverAddress() == null ? "" : target.serverAddress();
		// servers in the order you last played them, then the rest of the saved ones
		java.util.LinkedHashMap<String, String> servers = new java.util.LinkedHashMap<>();
		java.util.Map<String, SavedServer> saved = new java.util.LinkedHashMap<>();
		for (SavedServer server : SavedServerStore.loadAll()) {
			saved.put(server.address().toLowerCase(java.util.Locale.ROOT), server);
		}
		QuickLaunchStore.loadAll().stream().filter(e -> e.serverAddress() != null && !e.serverAddress().isBlank())
				.sorted(Comparator.comparingLong(QuickLaunchStore.Entry::lastLaunchedEpochMillis).reversed())
				.forEach(e -> {
					SavedServer known = saved.get(e.serverAddress().toLowerCase(java.util.Locale.ROOT));
					servers.putIfAbsent(e.serverAddress(), known != null ? known.name() : e.serverAddress());
				});
		for (SavedServer server : saved.values()) {
			servers.putIfAbsent(server.address(), server.name());
		}
		java.util.List<String> shown = new java.util.ArrayList<>(servers.keySet().stream().limit(6).toList());
		if (!chosen.isEmpty() && !shown.contains(chosen)) {
			if (shown.size() >= 6) {
				shown.remove(shown.size() - 1);
			}
			shown.add(0, chosen);
			servers.putIfAbsent(chosen, serverNameFor(chosen));
		}
		HBox chips = new HBox(6);
		chips.setAlignment(Pos.CENTER);
		java.util.function.Consumer<String> pick = address -> {
			homeLaunchOverride = address;
			refreshLaunchBar();
			if (chips.getParent() instanceof VBox box) {
				int at = box.getChildren().indexOf(chips);
				Node fresh = homeLaunchInto(currentTarget());
				if (fresh instanceof VBox freshBox && !freshBox.getChildren().isEmpty()) {
					box.getChildren().set(at, freshBox.getChildren().get(0));
				}
			}
		};
		Button titleChip = homeChip("", "Title screen", chosen, pick);
		titleChip.setMinWidth(Region.USE_PREF_SIZE);
		chips.getChildren().add(titleChip);
		for (String address : shown) {
			chips.getChildren().add(homeChip(address, servers.get(address), chosen, pick));
		}
		int more = servers.size() - shown.size();
		Button moreButton = new Button(more > 0 ? "More" : null);
		moreButton.getStyleClass().setAll("button", "home-chip", "home-chip-add");
		moreButton.setGraphic(net.veloclient.launcher.ui.Icons.icon(more > 0 ? "chevron-down" : "plus", 14, Color.WHITE, 2.2));
		moreButton.setContentDisplay(javafx.scene.control.ContentDisplay.RIGHT);
		moreButton.setMinWidth(Region.USE_PREF_SIZE);
		moreButton.setTooltip(new Tooltip(more > 0 ? "All your servers" : "Add a server"));
		moreButton.setOnAction(e -> {
			if (more == 0) {
				showServers();
				return;
			}
			VBox list = new VBox(2);
			javafx.stage.Popup[] popup = new javafx.stage.Popup[1];
			TextField find = new TextField();
			find.setPromptText("Search servers");
			find.getStyleClass().add("topbar-search-field");
			VBox outer = new VBox(8, find);
			Label header = new Label("LAUNCH INTO");
			header.getStyleClass().add("popover-section");
			list.getChildren().add(header);
			java.util.List<HBox> rowsForSearch = new java.util.ArrayList<>();
			for (var entry : servers.entrySet()) {
				String address = entry.getKey();
				ImageView favicon = new ImageView();
				favicon.setFitWidth(28);
				favicon.setFitHeight(28);
				favicon.setSmooth(false);
				SavedServer known = saved.get(address.toLowerCase(java.util.Locale.ROOT));
				ServerFaviconCache.loadInto(favicon, known != null ? known.host() : parseHost(address), known != null ? known.port() : parsePort(address),
						fallbackServerIcon());
				HBox row = playMenuRow(favicon, entry.getValue(), address, () -> {
					popup[0].hide();
					pick.accept(address);
				});
				if (address.equals(chosen)) {
					row.getStyleClass().add("popover-row-active");
				}
				row.setUserData((entry.getValue() + " " + address).toLowerCase(java.util.Locale.ROOT));
				rowsForSearch.add(row);
				list.getChildren().add(row);
			}
			find.textProperty().addListener((o, a, q) -> {
				String query = q.strip().toLowerCase(java.util.Locale.ROOT);
				for (HBox row : rowsForSearch) {
					boolean show = query.isEmpty() || String.valueOf(row.getUserData()).contains(query);
					row.setVisible(show);
					row.setManaged(show);
				}
			});
			// Enter joins the first match
			find.setOnAction(ev -> rowsForSearch.stream().filter(Node::isVisible).findFirst().ifPresent(row -> {
				if (row.getOnMouseClicked() != null) {
					row.getOnMouseClicked().handle(null);
				}
			}));
			Button manage = new Button("Manage servers");
			manage.getStyleClass().add("button-sm");
			manage.setOnAction(ev -> {
				popup[0].hide();
				showServers();
			});
			list.getChildren().add(manage);
			ScrollPane scroll = new ScrollPane(list);
			scroll.setFitToWidth(true);
			scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
			scroll.setMaxHeight(380);
			scroll.setPrefViewportHeight(Math.min(380, 52.0 * servers.size() + 70));
			outer.getChildren().add(scroll);
			popup[0] = net.veloclient.launcher.ui.Popover.show(moreButton, outer, net.veloclient.launcher.ui.Popover.Side.ABOVE_RIGHT, 300);
			// the cursor goes straight into the search (typing a name is quickest with many servers)
			Platform.runLater(find::requestFocus);
		});
		chips.getChildren().add(moreButton);
		VBox box = new VBox(chips);
		box.setPadding(new Insets(4, 0, 2, 0));
		return box;
	}

	private Button homeChip(String address, String name, String chosen, java.util.function.Consumer<String> pick) {
		// servers as their icon only (names overflowed anyway), the name on hover
		Button b = new Button(address.isEmpty() ? name : null);
		b.getStyleClass().setAll("button", "home-chip");
		if (!address.isEmpty()) {
			b.getStyleClass().add("home-chip-icon-only");
			Tooltip tip = new Tooltip(name + "\n" + address);
			tip.setShowDelay(Duration.millis(200));
			b.setTooltip(tip);
		}
		b.setGraphicTextGap(8);
		b.setTextOverrun(javafx.scene.control.OverrunStyle.ELLIPSIS);
		b.setMaxWidth(150);
		if (address.isEmpty()) {
			javafx.scene.Node homeGlyph = net.veloclient.launcher.ui.Icons.icon("home", 13, Color.WHITE, 2.2);
			// The house is bottom-heavy (roof is a thin tip, body is a block), so its bounding-box centre reads
			// as too low inside the disc; lift it half a pixel for optical centring.
			homeGlyph.setTranslateY(-1.0);
			StackPane homeIcon = new StackPane(homeGlyph);
			homeIcon.getStyleClass().add("home-chip-icon");
			b.setGraphic(homeIcon);
		} else {
			ImageView favicon = new ImageView();
			favicon.setFitWidth(24);
			favicon.setFitHeight(24);
			favicon.setSmooth(false);
			ServerFaviconCache.loadInto(favicon, parseHost(address), parsePort(address), fallbackServerIcon());
			StackPane box = new StackPane(favicon);
			Rectangle round = new Rectangle(24, 24);
			round.setArcWidth(24);
			round.setArcHeight(24);
			box.setClip(round);
			b.setGraphic(box);
		}
		if (address.equals(chosen)) {
			b.getStyleClass().add("home-chip-on");
		}
		b.setOnAction(e -> pick.accept(address));
		return b;
	}

	/** The address Play uses on Home right now (null = title screen). */
	private String homeServerFor(HomeLaunchTarget target) {
		if (homeLaunchOverride != null) {
			return homeLaunchOverride.isEmpty() ? null : homeLaunchOverride;
		}
		return target == null ? null : target.serverAddress();
	}

	private String serverNameFor(String address) {
		if (address == null) {
			return null;
		}
		for (SavedServer server : SavedServerStore.loadAll()) {
			if (address.equalsIgnoreCase(server.address())) {
				return server.name();
			}
		}
		return address;
	}

	private Node homeNewsCard() {
		List<com.google.gson.JsonObject> posts = newsFeed == null ? List.of() : net.veloclient.launcher.ui.NewsView.bannerPosts(newsFeed);
		if (posts.isEmpty()) {
			return null;
		}
		Node lead = net.veloclient.launcher.ui.NewsView.homeLeadCard(posts.get(0), this::showNewsPost);
		if (lead instanceof javafx.scene.layout.Region region) {
			region.setMaxHeight(240);
		}
		return lead;
	}

	/** Home's 3D player: the idle model with your cosmetics, your Name Style tag above it, a soft shadow under it. */
	private Node homePlayerNode;
	private String homePlayerKey;
	private boolean homePlayerShown;

	private StackPane homePlayerStage() {
		StackPane stage = new StackPane();
		stage.getStyleClass().add("home-stage");
		stage.setMinHeight(0);
		Region shadow = new Region();
		shadow.getStyleClass().add("home-player-shadow");
		shadow.setMouseTransparent(true);
		shadow.setMaxSize(240, 30);
		StackPane.setAlignment(shadow, Pos.BOTTOM_CENTER);
		StackPane.setMargin(shadow, new Insets(0, 0, 8, 0));
		StackPane slot = new StackPane();
		slot.setMaxWidth(460);
		slot.setMinSize(0, 0);
		VBox column = new VBox(4);
		column.setAlignment(Pos.BOTTOM_CENTER);
		column.setMinHeight(0);
		// Dev (screenshot tour, signed out): -Dvelo.tourSkin=<png> [-Dvelo.tourName=...] puts a player on Home anyway.
		String tourSkin = session == null ? System.getProperty("velo.tourSkin") : null;
		String tagName = session != null ? session.username() : tourSkin != null ? System.getProperty("velo.tourName", "Velo2k") : null;
		Node tag = tagName == null ? null : net.veloclient.launcher.ui.NameTag.create(tagName, net.veloclient.launcher.social.StoreApi.isPlusCached());
		if (tag != null) {
			column.getChildren().add(tag);
		}
		homeTagColumn = column;
		homeTagName = tagName;
		homePlayerSlot = slot;
		VBox.setVgrow(slot, Priority.ALWAYS);
		column.getChildren().add(slot);
		stage.getChildren().addAll(shadow, column);
		if (net.veloclient.launcher.ui.EasterEggs.lateNight()) {
			// 3 AM: a sleepy moon in the corner (easter egg)
			javafx.scene.shape.Shape moon = javafx.scene.shape.Shape.subtract(new javafx.scene.shape.Circle(9, 9, 9),
					new javafx.scene.shape.Circle(14, 5, 8));
			moon.setFill(javafx.scene.paint.Color.web("#ffe9a8"));
			moon.setEffect(new javafx.scene.effect.DropShadow(12, javafx.scene.paint.Color.web("#ffe9a888")));
			Label sleepy = new Label("Go to bed... one more game?");
			sleepy.getStyleClass().add("t-muted");
			HBox late = new HBox(8, moon, sleepy);
			late.setAlignment(Pos.CENTER_LEFT);
			late.setMouseTransparent(true);
			late.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
			late.setOpacity(0.85);
			StackPane.setAlignment(late, Pos.TOP_LEFT);
			StackPane.setMargin(late, new Insets(14, 0, 0, 16));
			stage.getChildren().add(late);
		}
		javafx.animation.Timeline bob = new javafx.animation.Timeline(
				new javafx.animation.KeyFrame(Duration.ZERO, new javafx.animation.KeyValue(shadow.scaleXProperty(), 1, javafx.animation.Interpolator.EASE_BOTH),
						new javafx.animation.KeyValue(shadow.opacityProperty(), 0.7, javafx.animation.Interpolator.EASE_BOTH)),
				new javafx.animation.KeyFrame(Duration.seconds(2.5), new javafx.animation.KeyValue(shadow.scaleXProperty(), 0.92, javafx.animation.Interpolator.EASE_BOTH),
						new javafx.animation.KeyValue(shadow.opacityProperty(), 0.55, javafx.animation.Interpolator.EASE_BOTH)));
		bob.setAutoReverse(true);
		bob.setCycleCount(javafx.animation.Animation.INDEFINITE);
		net.veloclient.launcher.ui.RenderGate.gate(bob);
		stage.sceneProperty().addListener((o, a, scene) -> {
			if (scene == null) {
				bob.stop();
			} else {
				bob.play();
			}
		});
		if (session == null && tourSkin == null) {
			return stage;
		}
		MinecraftSession who = session;
		CompletableFuture.supplyAsync(() -> {
			if (who == null) {
				try {
					return new SkinFetcher.SkinData(java.nio.file.Files.readAllBytes(java.nio.file.Path.of(tourSkin)), Boolean.getBoolean("velo.tourSlim"));
				} catch (java.io.IOException e) {
					return null;
				}
			}
			return SkinFetcher.fetch(who);
		}, Executors.newVirtualThreadPerTaskExecutor()).exceptionally(e -> null)
				.thenAccept(skin -> Platform.runLater(() -> {
					if (skin == null) {
						return;
					}
					homeSkin = skin;
					if (homeArcade != null) {
						homeArcade.setSkin(skin.pngBytes(), skin.slim());
					}
					String key = java.util.Arrays.hashCode(skin.pngBytes()) + ":" + skin.slim() + ":" + equippedKey();
					if (homePlayerNode != null && key.equals(homePlayerKey)) {
						slot.getChildren().setAll(homePlayerNode);
						homePlayerNode.setOpacity(1);
						homePlayerNode.setScaleX(1);
						homePlayerNode.setScaleY(1);
						homePlayerNode.setTranslateY(0);
						if (tag != null) {
							tag.setOpacity(1);
						}
						return;
					}
					Runnable build = () -> net.veloclient.launcher.ui.DressedPlayer.buildIdle(skin, node -> {
						if (node == null) {
							return;
						}
						homePlayerNode = node;
						homePlayerKey = key;
						if (node instanceof Region region) {
							region.setMinSize(0, 0);
						}
						slot.getChildren().setAll(node);
						net.veloclient.launcher.ui.glass.PlayerEntrance.play(stage, node, tag);
						// dev (screenshot tours): -Dvelo.tourEmote=<id> plays an emote, -Dvelo.tourWheel=true opens the wheel
						if (System.getProperty("velo.tourEmote") != null || Boolean.getBoolean("velo.tourWheel")) {
							javafx.animation.PauseTransition later = new javafx.animation.PauseTransition(Duration.millis(1400));
							later.setOnFinished(e -> {
								if (Boolean.getBoolean("velo.tourWheel")) {
									net.veloclient.launcher.ui.glass.EmoteWheel.toggle(layers, this::playHomeEmote);
								} else {
									javafx.animation.Timeline again = new javafx.animation.Timeline(new javafx.animation.KeyFrame(Duration.millis(2500),
											ev -> net.veloclient.launcher.ui.glass.EmoteWheel.play(node, System.getProperty("velo.tourEmote"))));
									again.setCycleCount(javafx.animation.Animation.INDEFINITE);
									net.veloclient.launcher.ui.glass.EmoteWheel.play(node, System.getProperty("velo.tourEmote"));
									again.play();
								}
							});
							later.play();
						}
					});
					if (!homePlayerShown) {
						// the first time: the launcher appears first, the 3D player is built a moment later
						homePlayerShown = true;
						if (tag != null) {
							tag.setOpacity(0);
						}
						javafx.animation.PauseTransition later = new javafx.animation.PauseTransition(Duration.millis(700));
						later.setOnFinished(e -> build.run());
						later.play();
					} else {
						build.run();
					}
				}));
		return stage;
	}

	private VBox homeTagColumn;
	private String homeTagName;
	private StackPane homePlayerSlot;

	/** Plays emote {@code id} on your Home player and tells your party (they see it on their Home). */
	private void playHomeEmote(String id) {
		if (id == null) {
			return;
		}
		net.veloclient.launcher.ui.glass.EmoteWheel.play(homePlayerNode, id);
		if (net.veloclient.launcher.social.LauncherSocial.party() != null) {
			net.veloclient.launcher.social.LauncherSocial.partyEmote(id);
		}
	}

	/** Swaps Home's name tag for a fresh one (Velo+ badge / Name Style changed), cross-faded. */
	private void refreshHomeTag() {
		if (homeTagColumn == null || homeTagName == null || homeTagColumn.getChildren().isEmpty()) {
			return;
		}
		Node old = homeTagColumn.getChildren().getFirst();
		if (old == homePlayerSlot) {
			return;
		}
		Node fresh = net.veloclient.launcher.ui.NameTag.create(homeTagName, net.veloclient.launcher.social.StoreApi.isPlusCached());
		fresh.setOpacity(0);
		homeTagColumn.getChildren().set(0, fresh);
		javafx.animation.FadeTransition in = new javafx.animation.FadeTransition(Duration.millis(260), fresh);
		in.setToValue(1);
		in.play();
	}

	/** Rebuilds only Home's 3D player (cosmetics changed) and cross-fades it in - the rest of Home stays as it is. */
	private void refreshHomePlayer() {
		StackPane slot = homePlayerSlot;
		if (slot == null || homeSkin == null || slot.getScene() == null) {
			return;
		}
		String key = java.util.Arrays.hashCode(homeSkin.pngBytes()) + ":" + homeSkin.slim() + ":" + equippedKey();
		if (key.equals(homePlayerKey)) {
			return;
		}
		net.veloclient.launcher.ui.DressedPlayer.buildIdle(homeSkin, node -> {
			if (node == null || slot.getScene() == null) {
				return;
			}
			if (node instanceof Region region) {
				region.setMinSize(0, 0);
			}
			Node old = slot.getChildren().isEmpty() ? null : slot.getChildren().getFirst();
			homePlayerNode = node;
			homePlayerKey = key;
			node.setOpacity(0);
			slot.getChildren().add(node);
			javafx.animation.FadeTransition in = new javafx.animation.FadeTransition(Duration.millis(320), node);
			in.setToValue(1);
			in.setOnFinished(e -> {
				if (old != null) {
					slot.getChildren().remove(old);
				}
			});
			in.play();
		});
	}

	/** What the Home player wears (a different one rebuilds the model). */
	private static String equippedKey() {
		try {
			return net.veloclient.launcher.data.CapeLibrary.equippedCapeId().orElse("") + "|" + net.veloclient.launcher.data.WingsCatalog.equipped() + "|"
					+ net.veloclient.launcher.data.AuraCatalog.equipped();
		} catch (RuntimeException e) {
			return "";
		}
	}

	/** Velo+ Customize: title screen, pause menu, loading screen and the Home background. */
	private void showCustomize() {
		currentPage = this::showCustomize;
		setActivePage("customize");
		setContent(net.veloclient.launcher.ui.CustomizeView.build(new net.veloclient.launcher.ui.CustomizeView.Host() {
			@Override
			public boolean plus() {
				return net.veloclient.launcher.social.StoreApi.isPlusCached();
			}

			@Override
			public void openPlus() {
				showPlus();
			}

			@Override
			public Node themeEditor() {
				return ThemeEditorView.build(new ThemeEditorView.Host() {
					@Override
					public LauncherTheme activeTheme() {
						return theme;
					}

					@Override
					public void setActiveTheme(LauncherTheme newTheme) {
						theme = newTheme;
						ThemeStore.save(theme);
						applyTheme();
					}

					@Override
					public void rebuild() {
						showCustomize();
					}

					@Override
					public double glassDarkness() {
						return (net.veloclient.launcher.data.LauncherSettings.get().glassDarkness - 0.15) / 0.7;
					}

					@Override
					public void setGlassDarkness(double value) {
						var data = net.veloclient.launcher.data.LauncherSettings.get();
						data.glassDarkness = 0.15 + value * 0.7;
						net.veloclient.launcher.data.LauncherSettings.save(data);
						if (backdrop != null) {
							backdrop.setGlassAlpha(data.glassDarkness);
						}
						applyTheme();
					}
				});
			}

			@Override
			public Color accent() {
				return accentColor();
			}

			@Override
			public javafx.stage.Window window() {
				return stage;
			}

		}));
	}

	/** Settings > Appearance: the launcher background - the pixel scenes, Velo+ Custom, and how dark the glass is. */
	private Node homeBackgroundRow() {
		Label title = new Label("Background");
		title.getStyleClass().add("t-strong");
		Label hint = new Label("Animated pixel art behind the whole launcher, or your own picture or GIF with Velo+");
		hint.getStyleClass().add("t-muted");
		VBox box = new VBox(4, title, hint);
		box.setPadding(new Insets(4, 0, 8, 0));
		box.getChildren().add(net.veloclient.launcher.ui.glass.BackdropPicker.build(new net.veloclient.launcher.ui.glass.BackdropPicker.Host() {
			@Override
			public String current() {
				var data = net.veloclient.launcher.data.LauncherSettings.get();
				return data.backdrop == null || !data.backdropPicked ? net.veloclient.launcher.ui.glass.PixelScenes.DEFAULT : data.backdrop;
			}

			@Override
			public boolean plus() {
				return net.veloclient.launcher.social.StoreApi.isPlusCached();
			}

			@Override
			public void pick(String id) {
				var data = net.veloclient.launcher.data.LauncherSettings.get();
				data.backdrop = id;
				data.backdropPicked = true;
				net.veloclient.launcher.data.LauncherSettings.save(data);
				applyBackdrop();
				currentPage.run();
			}

			@Override
			public void custom() {
				if (!plus()) {
					showPlus();
					return;
				}
				javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
				chooser.setTitle("Launcher background");
				chooser.getExtensionFilters().add(new javafx.stage.FileChooser.ExtensionFilter("Pictures and GIFs", "*.png", "*.jpg", "*.jpeg", "*.gif", "*.webp", "*.bmp"));
				java.io.File file = chooser.showOpenDialog(stage);
				if (file == null) {
					if (net.veloclient.launcher.data.HomeBackground.file() != null) {
						pick("custom");
					}
					return;
				}
				try {
					net.veloclient.launcher.data.HomeBackground.set(file.toPath());
					pick("custom");
				} catch (Exception ex) {
					net.veloclient.launcher.ui.Toasts.show(content, ex.getMessage());
				}
			}

			@Override
			public double glassDarkness() {
				return (net.veloclient.launcher.data.LauncherSettings.get().glassDarkness - 0.15) / 0.7;
			}

			@Override
			public void setGlassDarkness(double value) {
				var data = net.veloclient.launcher.data.LauncherSettings.get();
				data.glassDarkness = 0.15 + value * 0.7;
				net.veloclient.launcher.data.LauncherSettings.save(data);
				if (backdrop != null) {
					backdrop.setGlassAlpha(data.glassDarkness);
				}
				applyTheme();
			}

			@Override
			public double customBlur() {
				return net.veloclient.launcher.data.LauncherSettings.get().customBlur;
			}

			@Override
			public double customDim() {
				return net.veloclient.launcher.data.LauncherSettings.get().customDim;
			}

			@Override
			public void setCustom(double blur, double dim) {
				var data = net.veloclient.launcher.data.LauncherSettings.get();
				data.customBlur = blur;
				data.customDim = dim;
				net.veloclient.launcher.data.LauncherSettings.save(data);
				applyBackdrop(); // a custom picture always re-applies, with the new blur and dim
			}
		}));
		return box;
	}

	/** The big "continue playing" card: the selected profile over the 3D island, with your player standing on it. */
	private StackPane buildHomeHero(HomeLaunchTarget target) {
		StackPane hero = new StackPane();
		hero.getStyleClass().add("hero");
		hero.setMinSize(0, 300);
		Rectangle clip = new Rectangle();
		clip.setArcWidth(28);
		clip.setArcHeight(28);
		clip.widthProperty().bind(hero.widthProperty());
		clip.heightProperty().bind(hero.heightProperty());
		hero.setClip(clip);

		// Velo+: your own picture or GIF fills the whole card instead of the Ridgeline (and the player standing on it).
		java.nio.file.Path customBackground = tourHomeBackground != null ? tourHomeBackground
				: net.veloclient.launcher.social.StoreApi.isPlusCached() ? net.veloclient.launcher.data.HomeBackground.file() : null;
		if (customBackground != null) {
			net.veloclient.launcher.ui.CoverImageView cover = new net.veloclient.launcher.ui.CoverImageView(
					new javafx.scene.image.Image(customBackground.toUri().toString(), true));
			cover.setMouseTransparent(true);
			cover.prefWidthProperty().bind(hero.widthProperty());
			cover.prefHeightProperty().bind(hero.heightProperty());
			hero.getChildren().add(cover);
		} else {
		// 2026-11: the blocky Ridgeline at dusk (2D, animated) with your skin standing flat on the front ridge.
		if (homeScenery == null) {
			homeScenery = new net.veloclient.launcher.ui.RidgelineView();
		}
		homeScenery.setTheme(accentColor(), Color.web(cssColor(theme.background())));
		homeScenery.setWinter(christmasHome());
		homeScenery.setAnimated(net.veloclient.launcher.data.LauncherSettings.get().animateHomeBackground);
		hero.getChildren().add(homeScenery);
		loadHomePlayerModel();
		}

		Region fade = new Region();
		fade.setMouseTransparent(true);
		fade.setStyle(christmasHome() && customBackground == null
				? "-fx-background-color: linear-gradient(to right, rgba(5,8,22,0.9) 0%, rgba(5,8,22,0.62) 36%, transparent 62%);"
				: "-fx-background-color: linear-gradient(to right, rgba(12,9,9,0.94) 0%, rgba(12,9,9,0.72) 36%, transparent 64%);");
		hero.getChildren().add(fade);
		if (christmasHome() && session != null) {
			hero.getChildren().add(adventButton());
		}

		VBox text = new VBox(18);
		text.setAlignment(Pos.BOTTOM_LEFT);
		text.setPadding(new Insets(32, 36, 34, 36));
		text.setMaxWidth(540);
		text.setPickOnBounds(false);
		StackPane.setAlignment(text, Pos.BOTTOM_LEFT);
		if (target == null) {
			Label over = new Label("WELCOME TO VELO");
			over.getStyleClass().add("t-overline");
			Label title = new Label("Create your first profile");
			title.getStyleClass().add("t-display");
			title.setWrapText(true);
			Label sub = new Label("A profile is a Minecraft version with its own mods, packs and settings.");
			sub.getStyleClass().add("t-body");
			sub.setWrapText(true);
			Button create = new Button("New profile");
			create.setGraphic(net.veloclient.launcher.ui.Icons.icon("plus", 16, Color.WHITE));
			create.getStyleClass().addAll("primary-button", "button-lg");
			create.setOnAction(e -> createNewProfile());
			Button importButton = new Button("Switch from another client");
			importButton.setGraphic(net.veloclient.launcher.ui.Icons.icon("swap", 16, Color.web("#C9C9D1")));
			importButton.getStyleClass().add("button-lg");
			importButton.setOnAction(e -> showClientImport());
			text.getChildren().addAll(over, title, sub, new HBox(10, create, importButton));
		} else {
			Instance instance = target.instance();
			String serverName = homeTargetServerName(target);
			boolean running = RunningInstanceManager.running().stream().anyMatch(r -> r.instance().id().equals(instance.id()));
			Label over = new Label(running ? "RUNNING NOW" : QuickLaunchStore.loadAll().isEmpty() ? "READY TO PLAY" : "CONTINUE PLAYING");
			over.getStyleClass().add("t-overline");
			Node smallIcon = buildSidebarIcon(instance, target.serverAddress(), 22);
			HBox overRow = new HBox(10, smallIcon, over);
			overRow.setAlignment(Pos.CENTER_LEFT);
			Label name = new Label(serverName != null ? serverName : instance.name());
			name.getStyleClass().addAll("t-display", "hero-title");
			name.setMinWidth(0);
			Label meta = new Label(serverName != null ? "through your " + instance.name() + " profile" : homeDetailsLine(instance, null));
			meta.getStyleClass().add("hero-sub");
			VBox head = new VBox(12, overRow, name, meta);

			// A quiet stat line instead of chips: label over value, hairline between the columns.
			HBox stats = new HBox();
			stats.getStyleClass().add("hero-stats");
			if (target.isServer()) {
				Label players = heroStat(stats, "PLAYERS", "…", true);
				Label ping = heroStat(stats, "PING", "…", false);
				pingHomeStats(target.serverAddress(), players, ping);
			} else {
				heroStat(stats, "MODS", String.valueOf(modCount(instance)), false);
			}
			Long millis = net.veloclient.launcher.data.PlayTimeStore.get().millisByProfile.get(instance.id());
			heroStat(stats, "PLAYED", millis == null || millis < 60_000 ? "–" : millis >= 3_600_000 ? millis / 3_600_000 + " h" : millis / 60_000 + " min", false);
			heroStat(stats, "VERSION", instance.mcVersion(), false);
			Label onVelo = heroStat(stats, "ON VELO · TODAY", "…", true);
			fillVeloLiveStats(onVelo);
			text.getChildren().addAll(head, stats);
			Node party = homePartyLine();
			if (party != null) {
				text.getChildren().add(party);
			}
		}
		hero.getChildren().add(text);
		homeHero = hero;
		homeHeroText = text;
		homeHeroFade = fade;
		if (homeArcade != null && homeArcade.playing() && !homeArcade.fullscreen()) {
			hero.getChildren().add(hero.getChildren().indexOf(fade), homeArcade);
			if (homeScenery != null) {
				homeScenery.setSuspended(true);
			}
			if (homeArcade.playing()) {
				text.setOpacity(0);
				text.setMouseTransparent(true);
				fade.setOpacity(0);
			}
		}
		return hero;
	}

	/** One column of Home's stat line; returns the value label (for values that arrive later, like the ping). */
	private Label heroStat(HBox stats, String label, String value, boolean live) {
		Label caption = new Label(label);
		caption.getStyleClass().add("hero-stat-label");
		Label shown = new Label(value);
		shown.getStyleClass().add("hero-stat-value");
		if (live) {
			Region square = new Region();
			square.getStyleClass().addAll("status-square", "status-square-off");
			shown.setGraphic(square);
			shown.setGraphicTextGap(8);
		}
		VBox cell = new VBox(8, caption, shown);
		cell.getStyleClass().add(stats.getChildren().isEmpty() ? "hero-stat-first" : "hero-stat");
		HBox.setHgrow(cell, Priority.ALWAYS);
		cell.setMaxWidth(Double.MAX_VALUE);
		stats.getChildren().add(cell);
		return shown;
	}

	private static long modCount(Instance instance) {
		try (var stream = java.nio.file.Files.list(net.veloclient.launcher.instance.InstancePaths.modsDir(instance.id()))) {
			return stream.map(p -> p.getFileName().toString())
					.filter(n -> n.endsWith(".jar") && !n.startsWith("velo-client-") && !n.startsWith("fabric-api-")).count();
		} catch (java.io.IOException e) {
			return 0;
		}
	}

	private static volatile long[] veloLive;   // {online, today, fetchedAt}

	/** Home's "ON VELO · TODAY" column: players in game on Velo right now and today's players (server, cached 30 s). */
	private void fillVeloLiveStats(Label shown) {
		long[] cached = veloLive;
		if (cached != null) {
			showVeloLive(shown, cached);
			if (System.currentTimeMillis() - cached[2] < 30_000) {
				return;
			}
		}
		CompletableFuture.supplyAsync(() -> {
			try {
				com.google.gson.JsonObject o = net.veloclient.launcher.social.StoreApi.liveStats();
				return new long[] {o.get("online").getAsLong(), o.get("today").getAsLong(), System.currentTimeMillis()};
			} catch (Exception e) {
				return null;
			}
		}, Executors.newVirtualThreadPerTaskExecutor()).thenAccept(result -> Platform.runLater(() -> {
			if (result == null) {
				if (veloLive == null && shown.getParent() instanceof Region cell && cell.getParent() instanceof HBox row) {
					row.getChildren().remove(cell);   // server not reachable (offline / older server): drop the column
				}
				return;
			}
			veloLive = result;
			showVeloLive(shown, result);
		}));
	}

	private static void showVeloLive(Label shown, long[] live) {
		java.text.NumberFormat f = java.text.NumberFormat.getIntegerInstance(java.util.Locale.US);
		shown.setText(f.format(live[0]) + " · " + f.format(Math.max(live[0], live[1])));
		if (shown.getGraphic() instanceof Region square) {
			square.getStyleClass().remove("status-square-off");
		}
	}

	/** Fills Home's PLAYERS and PING columns from a background ping. */
	private void pingHomeStats(String address, Label players, Label ping) {
		String host = parseHost(address);
		int port = parsePort(address);
		CompletableFuture.supplyAsync(() -> {
			try {
				return net.veloclient.launcher.net.ServerPinger.ping(host, port);
			} catch (Exception e) {
				return null;
			}
		}, Executors.newVirtualThreadPerTaskExecutor()).thenAccept(result -> Platform.runLater(() -> {
			if (result == null) {
				players.setText("Offline");
				ping.setText("–");
				return;
			}
			players.setText(java.text.NumberFormat.getIntegerInstance(java.util.Locale.US).format(result.onlinePlayers()));
			((Region) players.getGraphic()).getStyleClass().remove("status-square-off");
			ping.setText(result.latencyMillis() + " ms");
			if (result.latencyMillis() >= 120) {
				ping.setStyle("-fx-text-fill: #FF6B6F;");
			} else if (result.latencyMillis() >= 60) {
				ping.setStyle("-fx-text-fill: #F2B64C;");
			}
		}));
	}

	/** "In a party with Velo2k" with the members' heads, or null when you're not in one. */
	private Node homePartyLine() {
		com.google.gson.JsonObject party = net.veloclient.launcher.social.LauncherSocial.party();
		if (party == null || !party.has("members")) {
			return null;
		}
		HBox heads = new HBox(-5);
		List<String> others = new java.util.ArrayList<>();
		for (var element : party.getAsJsonArray("members")) {
			com.google.gson.JsonObject member = element.getAsJsonObject();
			String uuid = member.has("uuid") ? member.get("uuid").getAsString() : "";
			String memberName = member.has("name") ? member.get("name").getAsString() : "";
			if (heads.getChildren().size() < 4) {
				Node face = net.veloclient.launcher.ui.Heads.head(uuid, memberName, 22);
				StackPane ring = new StackPane(face);
				ring.getStyleClass().add("hero-party-head");
				heads.getChildren().add(ring);
			}
			if (session == null || !uuid.replace("-", "").equalsIgnoreCase(session.uuid().replace("-", ""))) {
				others.add(memberName);
			}
		}
		Label line = new Label(others.isEmpty() ? "Your party is ready" : others.size() == 1 ? "In a party with " + others.get(0)
				: "In a party with " + others.get(0) + " and " + (others.size() - 1) + " more");
		line.getStyleClass().add("hero-sub");
		Label open = new Label("Open party");
		open.getStyleClass().add("t-link");
		open.setOnMouseClicked(e -> showParty());
		HBox row = new HBox(10, heads, line, open);
		row.setAlignment(Pos.CENTER_LEFT);
		return row;
	}

	private String playedLine(Instance instance) {
		Long millis = net.veloclient.launcher.data.PlayTimeStore.get().millisByProfile.get(instance.id());
		if (millis == null || millis < 60_000) {
			return "";
		}
		long hours = millis / 3_600_000;
		return "  ·  " + (hours > 0 ? hours + " h played" : (millis / 60_000) + " min played");
	}

	/** Pings the hero's server in the background and fills in "1,204 online" with a green dot. */
	private void pingHomePill(String address, Label pill, Region dot) {
		String host = parseHost(address);
		int port = parsePort(address);
		CompletableFuture.supplyAsync(() -> {
			try {
				return net.veloclient.launcher.net.ServerPinger.ping(host, port);
			} catch (Exception e) {
				return null;
			}
		}, Executors.newVirtualThreadPerTaskExecutor()).thenAccept(result -> Platform.runLater(() -> {
			if (result == null) {
				pill.setText(address + "  ·  offline");
				return;
			}
			dot.setStyle("");
			pill.getStyleClass().remove("pill-grey");
			pill.getStyleClass().add("pill-green");
			pill.setText(address + "  ·  " + java.text.NumberFormat.getIntegerInstance(java.util.Locale.US).format(result.onlinePlayers()) + " online");
		}));
	}

	/** "Party · 2" pill on Home while you're in a party; opens the party. */
	private Node homePartyPill() {
		com.google.gson.JsonObject party = net.veloclient.launcher.social.LauncherSocial.party();
		if (party == null) {
			return null;
		}
		int count = party.getAsJsonArray("members").size();
		boolean lead = net.veloclient.launcher.social.LauncherSocial.isPartyLeader();
		Button pill = new Button("Party · " + count + (lead ? " · you lead" : ""));
		pill.getStyleClass().addAll("pill", "pill-blue");
		pill.setStyle("-fx-border-width: 0; -fx-cursor: hand;");
		pill.setOnAction(e -> showParty());
		return pill;
	}

	/** Right of the hero: the newest post as a big card, then two smaller ones. */
	private VBox buildHomeWhatsNew() {
		VBox column = new VBox(12);
		column.setMinWidth(340);
		column.setPrefWidth(380);
		column.setMaxWidth(400);
		Label title = new Label("What's new");
		title.getStyleClass().add("t-heading");
		Label all = new Label("All news");
		all.getStyleClass().add("t-link");
		all.setOnMouseClicked(e -> showNews());
		Region spacer = new Region();
		HBox.setHgrow(spacer, Priority.ALWAYS);
		HBox header = new HBox(title, spacer, all);
		header.setAlignment(Pos.BASELINE_LEFT);
		column.getChildren().add(header);
		List<com.google.gson.JsonObject> posts = newsFeed == null ? List.of() : net.veloclient.launcher.ui.NewsView.bannerPosts(newsFeed);
		if (posts.isEmpty()) {
			Label none = new Label("News shows up here once you're online.");
			none.getStyleClass().add("t-muted");
			column.getChildren().add(none);
			return column;
		}
		Node lead = net.veloclient.launcher.ui.NewsView.homeLeadCard(posts.get(0), this::showNewsPost);
		VBox.setVgrow(lead, Priority.ALWAYS);
		column.getChildren().add(lead);
		VBox rows = new VBox();
		rows.getStyleClass().add("card");
		for (int i = 1; i < Math.min(3, posts.size()); i++) {
			rows.getChildren().add(net.veloclient.launcher.ui.NewsView.homeRow(posts.get(i), this::showNewsPost));
		}
		if (!rows.getChildren().isEmpty()) {
			column.getChildren().add(rows);
		}
		return column;
	}

	/** "Jump back in": the most recent launch targets as tiles (click picks it for Play, the round button plays it). */
	private VBox buildHomeRecent(List<HomeLaunchTarget> targets) {
		Label title = new Label("Jump back in");
		title.getStyleClass().add("t-heading");
		Label library = new Label("Library");
		library.getStyleClass().add("t-link");
		library.setOnMouseClicked(e -> showLibrary());
		Region spacer = new Region();
		HBox.setHgrow(spacer, Priority.ALWAYS);
		HBox header = new HBox(title, spacer, library);
		header.setAlignment(Pos.BASELINE_LEFT);

		javafx.scene.layout.GridPane grid = new javafx.scene.layout.GridPane();
		grid.setHgap(16);
		int columns = 5;
		for (int c = 0; c < columns; c++) {
			javafx.scene.layout.ColumnConstraints constraint = new javafx.scene.layout.ColumnConstraints();
			constraint.setPercentWidth(100.0 / columns);
			constraint.setHgrow(Priority.ALWAYS);
			grid.getColumnConstraints().add(constraint);
		}
		int shown = Math.min(columns - 1, targets.size());
		for (int i = 0; i < shown; i++) {
			grid.add(homeTargetTile(targets.get(i), i), i, 0);
		}
		VBox add = new VBox(8);
		add.getStyleClass().add("dashed-tile");
		add.setAlignment(Pos.CENTER);
		add.setPrefHeight(150);
		StackPane plus = new StackPane(net.veloclient.launcher.ui.Icons.icon("plus", 18, Color.web("#C9C9D1")));
		plus.setStyle("-fx-background-color: -velo-surface-2; -fx-background-radius: 99;");
		plus.setMinSize(38, 38);
		plus.setMaxSize(38, 38);
		Label addTitle = new Label("New profile");
		addTitle.getStyleClass().add("t-strong");
		Label addSub = new Label("or import from Lunar, Modrinth...");
		addSub.getStyleClass().add("t-muted");
		add.getChildren().addAll(plus, addTitle, addSub);
		add.setOnMouseClicked(e -> createNewProfile());
		grid.add(add, shown, 0);
		// room for the hover lift (tiles scale up a little): without it the grown border was cut off at the edges
		grid.setPadding(new Insets(4, 4, 6, 4));
		header.setPadding(new Insets(0, 4, 0, 4));
		VBox box = new VBox(8, header, grid);
		return box;
	}

	private StackPane homeTargetTile(HomeLaunchTarget target, int index) {
		Instance instance = target.instance();
		String serverName = homeTargetServerName(target);
		Node icon = buildSidebarIcon(instance, target.serverAddress(), 40);

		StackPane art = new StackPane();
		art.setPrefHeight(86);
		art.setMinHeight(86);
		Color tint = net.veloclient.launcher.ui.IconColorExtractor.fromNode(icon, accentColor());
		art.setStyle("-fx-background-color: linear-gradient(to bottom right, " + webColor(tint.deriveColor(0, 1, 0.55, 0.9)) + ", "
				+ webColor(tint.deriveColor(0, 1, 0.18, 0.9)) + "); -fx-background-radius: 14 14 0 0;");
		Node bigIcon = buildSidebarIcon(instance, target.serverAddress(), 54);
		bigIcon.setOpacity(0.9);
		art.getChildren().add(bigIcon);
		StackPane play = new StackPane(net.veloclient.launcher.ui.Icons.icon("play", 15, Color.WHITE));
		play.getStyleClass().add("tile-play");
		play.setOpacity(0);
		play.setScaleX(0.85);
		play.setScaleY(0.85);
		StackPane.setAlignment(play, Pos.BOTTOM_RIGHT);
		StackPane.setMargin(play, new Insets(0, 10, -21, 0));
		art.getChildren().add(play);
		play.setOnMouseClicked(e -> {
			e.consume();
			homeProfileIndex = index;
			refreshLaunchBar();
			playCurrent(launchBar.playButton(), launchBar.progress(), launchBar.statusLabel());
		});

		Label name = new Label(serverName != null ? serverName : instance.name());
		name.getStyleClass().add("t-strong");
		name.setStyle("-fx-font-size: 14px;");
		Label meta = new Label(serverName != null ? "via " + instance.name() : "Fabric " + instance.mcVersion());
		meta.getStyleClass().add("t-muted");
		VBox text = new VBox(2, name, meta);
		text.setPadding(new Insets(12, 14, 14, 14));
		VBox body = new VBox(art, text);
		StackPane tile = new StackPane(body);
		tile.getStyleClass().addAll("tile", "motion-card");
		if (index == homeProfileIndex) {
			tile.setStyle("-fx-border-color: -velo-accent-line;");
		}
		tile.setOnMouseEntered(e -> fadeTo(play, 1));
		tile.setOnMouseExited(e -> fadeTo(play, 0));
		tile.setOnMouseClicked(e -> {
			if (e.getButton() == javafx.scene.input.MouseButton.PRIMARY) {
				selectTarget(index);
			}
		});
		Tooltip.install(tile, new Tooltip("Pick " + name.getText() + " for Play"));
		ContextMenu menu = new ContextMenu();
		menu.getItems().addAll(profileMenuItems(instance));
		tile.setOnContextMenuRequested(e -> menu.show(tile, e.getScreenX(), e.getScreenY()));
		return tile;
	}

	private static void fadeTo(Node node, double opacity) {
		javafx.animation.FadeTransition fade = new javafx.animation.FadeTransition(Duration.millis(160), node);
		fade.setToValue(opacity);
		javafx.animation.ScaleTransition scale = new javafx.animation.ScaleTransition(Duration.millis(200), node);
		scale.setToX(opacity > 0 ? 1 : 0.85);
		scale.setToY(opacity > 0 ? 1 : 0.85);
		scale.setInterpolator(net.veloclient.launcher.ui.UiMotion.EASE_OUT);
		fade.play();
		scale.play();
	}

	private static String webColor(Color c) {
		return String.format(java.util.Locale.ROOT, "rgba(%d,%d,%d,%.2f)", (int) (c.getRed() * 255), (int) (c.getGreen() * 255), (int) (c.getBlue() * 255), c.getOpacity());
	}

	private void openFolder(java.nio.file.Path folder) {
		try {
			Files.createDirectories(folder);
			String os = System.getProperty("os.name").toLowerCase(java.util.Locale.ROOT);
			String[] command = os.contains("win") ? new String[] {"explorer", folder.toString()}
					: os.contains("mac") ? new String[] {"open", folder.toString()} : new String[] {"xdg-open", folder.toString()};
			new ProcessBuilder(command).start();
		} catch (java.io.IOException e) {
			LauncherLog.warn("Couldn't open " + folder, e);
		}
	}

	// ---- Home arcade (2026-11 gimmick): the Home card turns into a little side-scroller / Snake / Blockfall ----

	private net.veloclient.launcher.sandbox.Arcade homeArcade;
	private StackPane homeHero;
	private Node homeHeroText;
	private Node homeHeroFade;
	private volatile SkinFetcher.SkinData homeSkin;

	private long lastUserFocusAt;
	private boolean userPickedField;

	private void arcadeKey(javafx.scene.input.KeyEvent event) {
		javafx.scene.Node focus = stage.getScene().getFocusOwner();
		boolean typing = focus instanceof javafx.scene.control.TextInputControl field
				&& (userPickedField || !field.getText().isEmpty());
		if (homeArcade != null && homeArcade.playing()) {
			if (typing) {
				return;
			}
			if (homeArcade.handleKey(event)) {
				event.consume();
			}
			return;
		}
		if (event.getEventType() != javafx.scene.input.KeyEvent.KEY_PRESSED || typing || !"home".equals(activePage)
				|| homeHero == null || homeHero.getScene() == null || event.isShortcutDown() || event.isAltDown()
				|| event.isControlDown() || event.isMetaDown() || !net.veloclient.launcher.sandbox.Arcade.isStartKey(event.getCode())) {
			return;
		}
		// not while something sits over the page (update pop-up, dialogs drawn in the window, the splash)
		for (Node layer : layers.getChildren()) {
			if (layer != backdrop && layer != root && layer != homeArcade && layer.isVisible() && !layer.isMouseTransparent()) {
				return;
			}
		}
		startHomeArcade();
		homeArcade.handleKey(event);
		event.consume();
	}

	private boolean arcadeWatchesWindow;

	private void startHomeArcade() {
		if (!arcadeWatchesWindow) {
			arcadeWatchesWindow = true;
			stage.iconifiedProperty().addListener((o, was, minimized) -> {
				if (minimized && homeArcade != null) {
					homeArcade.suspend();
				}
			});
		}
		if (homeArcade == null) {
			homeArcade = new net.veloclient.launcher.sandbox.Arcade(accentColor(), Color.web(cssColor(theme.background())),
					new net.veloclient.launcher.sandbox.Arcade.Host() {
						@Override
						public void playingChanged(boolean playing) {
							arcadePlayingChanged(playing);
						}

						@Override
						public void fullscreenChanged(boolean fullscreen) {
							arcadeFullscreen(fullscreen);
						}

						@Override
						public void openSettings() {
							showSettings();
						}
					});
			SkinFetcher.SkinData skin = homeSkin;
			if (skin != null) {
				homeArcade.setSkin(skin.pngBytes(), skin.slim());
			}
		}
		if (homeArcade.getParent() != homeHero && homeHero != null && !homeArcade.fullscreen()) {
			if (homeArcade.getParent() instanceof javafx.scene.layout.Pane old) {
				old.getChildren().remove(homeArcade);
			}
			int at = homeHeroFade != null ? homeHero.getChildren().indexOf(homeHeroFade) : -1;
			homeHero.getChildren().add(at < 0 ? homeHero.getChildren().size() : at, homeArcade);
		}
		homeArcade.start();
		// only the game: it takes the whole window and the launcher around it steps back (owner 2026-11-25)
		homeArcade.enterFullscreen();
	}

	/** The card's text slides away while you play and comes back when you stop. */
	private void arcadePlayingChanged(boolean playing) {
		if (homeScenery != null) {
			homeScenery.setSuspended(playing);
		}
		Node text = homeHeroText;
		Node fade = homeHeroFade;
		if (text == null || fade == null) {
			return;
		}
		javafx.animation.TranslateTransition slide = new javafx.animation.TranslateTransition(Duration.millis(playing ? 280 : 460), text);
		javafx.animation.FadeTransition textFade = new javafx.animation.FadeTransition(Duration.millis(playing ? 220 : 420), text);
		javafx.animation.FadeTransition shade = new javafx.animation.FadeTransition(Duration.millis(playing ? 260 : 520), fade);
		if (playing) {
			slide.setToX(-46);
			slide.setInterpolator(javafx.animation.Interpolator.EASE_IN);
			textFade.setToValue(0);
			shade.setToValue(0);
			text.setMouseTransparent(true);
		} else {
			text.setTranslateX(-30);
			slide.setToX(0);
			slide.setInterpolator(javafx.animation.Interpolator.SPLINE(0.2, 0.8, 0.25, 1));
			textFade.setToValue(1);
			shade.setToValue(1);
			slide.setDelay(Duration.millis(380));
			textFade.setDelay(Duration.millis(380));
			shade.setDelay(Duration.millis(300));
			text.setMouseTransparent(false);
		}
		new javafx.animation.ParallelTransition(slide, textFade, shade).play();
	}

	/** Fullscreen: the arcade leaves the card and covers the whole window. */
	private void arcadeFullscreen(boolean fullscreen) {
		net.veloclient.launcher.sandbox.Arcade arcade = homeArcade;
		if (arcade == null) {
			return;
		}
		if (arcade.getParent() instanceof javafx.scene.layout.Pane parent) {
			parent.getChildren().remove(arcade);
		}
		// the whole launcher UI steps back while the game has the window, and comes back with it
		if (root != null) {
			javafx.animation.FadeTransition gui = new javafx.animation.FadeTransition(Duration.millis(fullscreen ? 260 : 380), root);
			gui.setToValue(fullscreen ? 0 : 1);
			javafx.animation.ScaleTransition guiScale = new javafx.animation.ScaleTransition(Duration.millis(fullscreen ? 300 : 420), root);
			guiScale.setToX(fullscreen ? 0.965 : 1);
			guiScale.setToY(fullscreen ? 0.965 : 1);
			guiScale.setInterpolator(fullscreen ? javafx.animation.Interpolator.EASE_IN : javafx.animation.Interpolator.SPLINE(0.2, 0.8, 0.25, 1));
			root.setMouseTransparent(fullscreen);
			new javafx.animation.ParallelTransition(gui, guiScale).play();
		}
		if (fullscreen) {
			layers.getChildren().add(arcade);
		} else if (homeHero != null) {
			int at = homeHeroFade != null ? homeHero.getChildren().indexOf(homeHeroFade) : -1;
			homeHero.getChildren().add(at < 0 ? homeHero.getChildren().size() : at, arcade);
		}
		arcade.setOpacity(0.4);
		arcade.setScaleX(0.97);
		arcade.setScaleY(0.97);
		javafx.animation.FadeTransition in = new javafx.animation.FadeTransition(Duration.millis(220), arcade);
		in.setToValue(1);
		javafx.animation.ScaleTransition grow = new javafx.animation.ScaleTransition(Duration.millis(300), arcade);
		grow.setToX(1);
		grow.setToY(1);
		grow.setInterpolator(net.veloclient.launcher.ui.UiMotion.BACK_OUT_SOFT);
		new javafx.animation.ParallelTransition(in, grow).play();
	}

	/**
	 * Minimize on launch, but only once Minecraft's window is really there (2026-11): the launcher stays up through
	 * the whole start (the arcade is right there), and goes down when the game's log says the window/renderer started.
	 */
	private void minimizeWhenGameWindowOpens(GameLauncher.LaunchResult result) {
		Thread watcher = new Thread(() -> {
			long deadline = System.currentTimeMillis() + 150_000;
			long read = 0;
			String[] markers = {"Backend library:", "LWJGL Version:", "Created: ", "Sound engine started", "OpenAL initialized",
					"Reloading ResourceManager"};
			try {
				while (System.currentTimeMillis() < deadline && result.process().isAlive()) {
					java.nio.file.Path log = result.logFile();
					if (log != null && Files.exists(log)) {
						long size = Files.size(log);
						if (size > read) {
							try (java.io.RandomAccessFile file = new java.io.RandomAccessFile(log.toFile(), "r")) {
								file.seek(Math.max(0, read - 64));
								byte[] chunk = new byte[(int) Math.min(size - Math.max(0, read - 64), 4 * 1024 * 1024)];
								file.readFully(chunk);
								String text = new String(chunk, java.nio.charset.StandardCharsets.UTF_8);
								read = size;
								for (String marker : markers) {
									if (text.contains(marker)) {
										Thread.sleep(700); // the window maps a moment after the line
										Platform.runLater(() -> {
											if (result.process().isAlive()) {
												stage.setIconified(true);
											}
										});
										return;
									}
								}
							}
						}
					}
					Thread.sleep(400);
				}
				if (result.process().isAlive()) {
					Platform.runLater(() -> stage.setIconified(true));
				}
			} catch (Exception e) {
				Platform.runLater(() -> stage.setIconified(true));
			}
		}, "velo-minimize-when-shown");
		watcher.setDaemon(true);
		watcher.start();
	}

	/** A game launches: save the arcade and drop it entirely (loop, audio line, textures, world) - it reloads from disk later. */
	private void disposeHomeArcade() {
		net.veloclient.launcher.sandbox.Arcade arcade = homeArcade;
		if (arcade == null) {
			return;
		}
		boolean wasPlaying = arcade.playing();
		arcade.dispose();
		homeArcade = null;
		if (arcade.getParent() instanceof javafx.scene.layout.Pane parent) {
			parent.getChildren().remove(arcade);
		}
		if (homeScenery != null) {
			homeScenery.setSuspended(false);
		}
		if (wasPlaying) {
			arcadePlayingChanged(false);
		}
		trimWanted = true;
	}

	/** The signed-in account's skin, drawn flat onto Home's Ridgeline (loaded off the UI thread). */
	private void loadHomePlayerModel() {
		net.veloclient.launcher.ui.RidgelineView scenery = homeScenery;
		if (session == null || scenery == null) {
			return;
		}
		CompletableFuture.supplyAsync(() -> {
			SkinFetcher.SkinData skin = SkinFetcher.fetch(session);
			homeSkin = skin;
			if (skin != null) {
				Platform.runLater(() -> {
					if (homeArcade != null) {
						homeArcade.setSkin(skin.pngBytes(), skin.slim());
					}
				});
			}
			return skin == null ? null : net.veloclient.launcher.ui.FlatSkin.render(skin.pngBytes(), skin.slim(), false, 5);
		}, Executors.newVirtualThreadPerTaskExecutor()).exceptionally(e -> null).thenAccept(image -> Platform.runLater(() -> {
			if (image == null) {
				scenery.setPlayer(null);
				return;
			}
			javafx.scene.image.ImageView flat = new javafx.scene.image.ImageView(image);
			flat.setSmooth(false);
			// Dusk grade: a touch darker, with a thin warm rim on the sky side (the red horizon behind).
			javafx.scene.effect.DropShadow rim = new javafx.scene.effect.DropShadow(javafx.scene.effect.BlurType.ONE_PASS_BOX, Color.rgb(255, 110, 96, 0.28), 0, 0, 1, 0);
			rim.setInput(new javafx.scene.effect.ColorAdjust(0, -0.05, -0.08, 0));
			flat.setEffect(rim);
			scenery.setPlayer(flat);
		}));
	}

	/** A rasterized image of {@code instance}'s icon - a custom icon loads directly, a built-in (vector-drawn) one is snapshotted. */
	private Image homeProfileIconImage(Instance instance) {
		if (instance.icon().kind() == InstanceIcon.Kind.CUSTOM) {
			var iconFile = InstancePaths.iconFile(instance.id());
			if (Files.exists(iconFile)) {
				return new Image(iconFile.toUri().toString(), 480, 480, true, false);
			}
		}
		Node rendered = renderInstanceIcon(instance, 480);
		rendered.applyCss();
		if (rendered instanceof javafx.scene.Parent parent) {
			parent.layout();
		}
		javafx.scene.SnapshotParameters params = new javafx.scene.SnapshotParameters();
		params.setFill(Color.TRANSPARENT);
		return rendered.snapshot(params, null);
	}

	/** "Fabric 26.2 · 12 mods" (+ "via <profile>" for a server shortcut). */
	private String homeDetailsLine(Instance instance, String serverName) {
		long mods = 0;
		try (var stream = java.nio.file.Files.list(net.veloclient.launcher.instance.InstancePaths.modsDir(instance.id()))) {
			mods = stream.map(p -> p.getFileName().toString())
					.filter(n -> n.endsWith(".jar") && !n.startsWith("velo-client-") && !n.startsWith("fabric-api-")).count();
		} catch (java.io.IOException ignored) {
			// No mods folder yet.
		}
		String line = "Fabric " + instance.mcVersion() + "  ·  " + (mods == 1 ? "1 mod" : mods + " mods");
		return serverName != null ? line + "  ·  via " + instance.name() : line;
	}

	/** Every less frequent profile action, for "⋯" buttons and right-click menus. */
	private List<MenuItem> profileMenuItems(Instance instance) {
		MenuItem edit = new MenuItem("Rename & change icon");
		edit.setOnAction(e -> editInstance(instance));
		MenuItem memory = new MenuItem("Memory & Java settings");
		memory.setOnAction(e -> InstanceSettingsDialog.show(stage, instance).ifPresent(updated -> {
			InstanceStore.save(updated);
			currentPage.run();
		}));
		MenuItem duplicate = new MenuItem("Duplicate profile");
		duplicate.setOnAction(e -> duplicateInstance(instance));
		MenuItem export = new MenuItem("Export as .zip");
		export.setOnAction(e -> exportInstance(instance));
		MenuItem delete = new MenuItem("Delete profile");
		delete.getStyleClass().add("menu-item-danger");
		delete.setOnAction(e -> confirmDeleteInstance(instance));
		MenuItem shareCode = new MenuItem("Share as code");
		shareCode.setOnAction(e -> net.veloclient.launcher.ui.ProfileCodeDialog.showShare(stage, instance));
		return List.of(edit, memory, new SeparatorMenuItem(), duplicate, shareCode, export, new SeparatorMenuItem(), delete);
	}

	private Button profileMenu(Instance instance) {
		Button more = new Button();
		more.setGraphic(net.veloclient.launcher.ui.Icons.icon("more", 18, Color.web("#E4E4E8"), 3));
		more.getStyleClass().addAll("glass-button", "icon-button");
		more.setTooltip(new Tooltip("More profile options"));
		ContextMenu menu = new ContextMenu();
		menu.getItems().addAll(profileMenuItems(instance));
		more.setOnAction(e -> menu.show(more, javafx.geometry.Side.BOTTOM, 0, 6));
		return more;
	}

	/** The account pill in the top bar: name and head (initial until the skin loads). */
	private void refreshAccountBadge() {
		if (topBar == null) {
			return;
		}
		MinecraftSession shown = session;
		if (shown == null) {
			StackPane icon = new StackPane(net.veloclient.launcher.ui.Icons.icon("user", 16, Color.WHITE));
			icon.setStyle("-fx-background-color: -velo-accent;");
			topBar.setAccount("Sign in", icon);
			if (navRail != null) {
				StackPane railIcon = new StackPane(net.veloclient.launcher.ui.Icons.icon("user", 16, Color.WHITE));
				railIcon.setStyle("-fx-background-color: -velo-accent;");
				railIcon.getStyleClass().add("on-accent-icon");
				navRail.setAccount(railIcon);
			}
			return;
		}
		topBar.setAccount(shown.username(), net.veloclient.launcher.ui.Heads.head(shown.uuid(), shown.username(), 32));
		if (navRail != null) {
			navRail.setAccount(net.veloclient.launcher.ui.Heads.head(shown.uuid(), shown.username(), 32));
		}
		checkAccountSkin();
	}

	/**
	 * Asks Mojang for the account's current skin (it may have changed in-game, in the Locker or on
	 * minecraft.net); a different one replaces the cached head and redraws the badge via
	 * SkinHeads.onChange. At most every 20 s - it runs on every redraw, window focus and game exit.
	 */
	private void checkAccountSkin() {
		MinecraftSession shown = session;
		if (shown == null || shown.uuid() == null) {
			return;
		}
		long now = System.currentTimeMillis();
		Long last = skinCheckedAt.get(shown.uuid());
		if (last != null && now - last < 20_000) {
			return;
		}
		skinCheckedAt.put(shown.uuid(), now);
		CompletableFuture.runAsync(() -> SkinFetcher.fetch(shown), Executors.newVirtualThreadPerTaskExecutor());
	}

	private final java.util.Map<String, Long> skinCheckedAt = new java.util.concurrent.ConcurrentHashMap<>();

	/** The last page shown, so an account switch can redraw it with the new account. */
	private Runnable currentPage = this::showHome;

	/** Re-shows the open page after the account changed (home model, profile, cosmetics, store...). */
	private void refreshForAccountChange() {
		refreshForAccountChange(null);
	}

	private void refreshForAccountChange(MinecraftSession before) {
		refreshAccountBadge();
		refreshLaunchBar();
		refreshCoins();
		if (refreshHomeForAccount(before)) {
			return;
		}
		Runnable page = currentPage;
		if (page != null) {
			page.run();
		}
	}

	private void showAccountProfile() {
		currentPage = this::showAccountProfile;
		setContent((Node) AccountProfileView.build(new AccountProfileView.Host() {
			@Override
			public Stage owner() {
				return stage;
			}

			@Override
			public void reload() {
				// The sidebar head and the Home model show the new skin too.
				refreshAccountBadge();
				showAccountProfile();
			}

			@Override
			public void withFreshSession(java.util.function.Consumer<MinecraftSession> action) {
				requireSignedIn(action);
			}

			@Override
			public LauncherTheme theme() {
				return theme;
			}

			@Override
			public MinecraftSession session() {
				return session;
			}

			@Override
			public void signOut() {
				// LauncherApp.this.signOut() already navigates home itself
				// (and, per its own doc, switches straight into another
				// saved account if one remains rather than always landing
				// on "not signed in").
				LauncherApp.this.signOut();
			}

			@Override
			public void goBack() {
				showHome();
			}

			@Override
			public void openLocker() {
				showSkins();
			}

			@Override
			public void openReferrals() {
				showReferrals();
			}
		}));
		setActivePage("");
	}

	private void showServers() {
		currentPage = this::showServers;
		setActivePage("servers");
		Label title = new Label("Servers");
		title.getStyleClass().add("page-title");
		List<SavedServer> servers = SavedServerStore.loadAll();
		Label sub = new Label(servers.size() + (servers.size() == 1 ? " saved server" : " saved servers") + " with live status");
		sub.getStyleClass().add("page-subtitle");
		VBox heading = new VBox(2, title);
		TextField search = new TextField();
		search.setPromptText("Search your servers");
		search.getStyleClass().add("topbar-search-field");
		search.setPrefWidth(220);
		Button refreshAll = new Button();
		refreshAll.setGraphic(net.veloclient.launcher.ui.Icons.icon("refresh", 16, Color.web("#E4E4E8")));
		refreshAll.getStyleClass().addAll("glass-button", "icon-only");
		refreshAll.setTooltip(new Tooltip("Refresh all"));
		Button addButton = new Button("Add server");
		addButton.setGraphic(net.veloclient.launcher.ui.Icons.icon("plus", 15, Color.WHITE, 2.4));
		addButton.getStyleClass().add("accent-pill");
		addButton.setOnAction(e -> ServerEditDialog.show(stage, "Add Server", "", "", 25565, InstanceStore.loadAll(), null)
				.ifPresent(result -> {
					SavedServerStore.add(result.name(), result.host(), result.port(), result.instanceId());
					showServers();
				}));
		Region toolbarSpacer = new Region();
		HBox.setHgrow(toolbarSpacer, Priority.ALWAYS);
		HBox header = new HBox(10, heading, toolbarSpacer, search, refreshAll, addButton);
		header.setAlignment(Pos.BOTTOM_LEFT);

		VBox list = new VBox(10);
		List<Runnable> refreshers = new ArrayList<>();
		List<Node[]> rows = new ArrayList<>();
		if (servers.isEmpty()) {
			VBox empty = new VBox(10);
			empty.getStyleClass().add("dashed-tile");
			empty.setAlignment(Pos.CENTER);
			empty.setPadding(new Insets(48));
			Label emptyTitle = new Label("No servers yet");
			emptyTitle.getStyleClass().add("t-heading");
			Label hint = new Label("Add the servers you play on - you'll see who's online and can launch straight into them.");
			hint.getStyleClass().add("t-muted");
			empty.getChildren().addAll(emptyTitle, hint);
			empty.setOnMouseClicked(e -> addButton.fire());
			list.getChildren().add(empty);
		}
		// 2026-11-25 glass: the page title row with search / refresh / add, partners & discovery under it, then your
		// servers (live status, Join) in their own section.
		header.setAlignment(Pos.CENTER_LEFT);
		Label yours = new Label("Your servers");
		yours.getStyleClass().add("panel-title");
		Label yoursNote = new Label(sub.getText().toUpperCase(java.util.Locale.ROOT));
		yoursNote.getStyleClass().add("home-card-note");
		Region yoursPush = new Region();
		HBox.setHgrow(yoursPush, Priority.ALWAYS);
		HBox yoursHead = new HBox(yours, yoursPush, yoursNote);
		yoursHead.setAlignment(Pos.CENTER_LEFT);
		yoursHead.setPadding(new Insets(14, 4, 2, 4));
		list.getChildren().add(0, yoursHead);
		list.getChildren().add(0, net.veloclient.launcher.ui.DiscoverView.build(discoverJoiner()));
		for (SavedServer server : servers) {
			Node row = buildServerRow(server, refreshers);
			rows.add(new Node[] {row});
			row.setUserData((server.name() + " " + server.address()).toLowerCase(java.util.Locale.ROOT));
			list.getChildren().add(row);
		}
		search.textProperty().addListener((obs, was, now) -> {
			String q = now.trim().toLowerCase(java.util.Locale.ROOT);
			for (Node[] r : rows) {
				boolean show = q.isEmpty() || String.valueOf(r[0].getUserData()).contains(q);
				r[0].setVisible(show);
				r[0].setManaged(show);
			}
		});
		refreshAll.setOnAction(e -> refreshers.forEach(Runnable::run));
		ScrollPane scroll = new ScrollPane(list);
		scroll.setFitToWidth(true);
		scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
		HBox.setHgrow(scroll, Priority.ALWAYS);
		VBox aside = serversAside();
		HBox body = new HBox(18, scroll, aside);
		body.widthProperty().addListener((o, a, w) -> {
			boolean wide = w.doubleValue() > 1000;
			aside.setVisible(wide);
			aside.setManaged(wide);
		});
		VBox.setVgrow(body, Priority.ALWAYS);
		VBox page = new VBox(18, header, body);
		page.getStyleClass().add("page");
		setContent(page);
	}

	/** Right of the server list: which friends are playing where (with Join), and how Quick Play works. */
	private VBox serversAside() {
		VBox friends = net.veloclient.launcher.ui.glass.HomePanels.friends(
				address -> joinFriendServer(address, launchBar.playButton(), launchBar.progress(), launchBar.statusLabel()), this::showFriends);
		Label tipTitle = new Label("Quick Play");
		tipTitle.getStyleClass().add("home-card-title");
		Label tip = new Label("Each server launches with the profile you pick under its name. On Home, the chips under Play join any saved server directly.");
		tip.getStyleClass().add("home-card-empty");
		tip.setWrapText(true);
		VBox tipCard = new VBox(6, tipTitle, tip);
		tipCard.setPadding(new Insets(16));
		net.veloclient.launcher.ui.glass.Glass.install(tipCard, 22);
		VBox aside = new VBox(12, friends, tipCard);
		aside.setMinWidth(300);
		aside.setPrefWidth(300);
		aside.setMaxWidth(300);
		return aside;
	}

	private Node buildServerRow(SavedServer server, List<Runnable> refreshers) {
		// 2026-11 row: crisp pixel favicon | name, version, "via <profile>" and the MOTD as Minecraft draws it |
		// PLAYERS and PING side by side | edit, more, Join.
		ImageView serverIconView = new ImageView(fallbackServerIcon());
		serverIconView.setFitWidth(56);
		serverIconView.setFitHeight(56);
		serverIconView.setSmooth(false);
		StackPane serverIconHolder = new StackPane(serverIconView);
		serverIconHolder.getStyleClass().add("server-icon");
		serverIconHolder.setMinSize(56, 56);
		serverIconHolder.setMaxSize(56, 56);
		javafx.scene.shape.Rectangle iconClip = new javafx.scene.shape.Rectangle(56, 56);
		iconClip.setArcWidth(12);
		iconClip.setArcHeight(12);
		serverIconHolder.setClip(iconClip);

		Label name = new Label(server.name());
		name.getStyleClass().add("server-name");
		name.setMinWidth(Region.USE_PREF_SIZE);
		Label version = new Label("");
		version.getStyleClass().add("server-version");
		version.setMinWidth(0);
		List<Instance> instances = InstanceStore.loadAll();
		Instance[] chosen = {instances.stream().filter(i -> i.id().equals(server.instanceId())).findFirst().orElse(null)};
		MenuButton via = new MenuButton();
		via.getStyleClass().add("server-via");
		Runnable[] refreshConnect = new Runnable[1];
		Runnable showVia = () -> via.setText(chosen[0] == null ? "Choose a profile" : "via " + chosen[0].name());
		for (Instance instance : instances) {
			MenuItem item = new MenuItem(instance.name() + "  ·  " + instance.mcVersion());
			item.setOnAction(e -> {
				chosen[0] = instance;
				SavedServerStore.update(new SavedServer(server.id(), server.name(), server.host(), server.port(), instance.id()));
				showVia.run();
				refreshConnect[0].run();
			});
			via.getItems().add(item);
		}
		showVia.run();
		HBox titleRow = new HBox(10, name, version, via);
		titleRow.setAlignment(Pos.CENTER_LEFT);
		javafx.scene.text.TextFlow motd = new javafx.scene.text.TextFlow(pingingText());
		motd.getStyleClass().add("server-motd");
		motd.setMaxHeight(40);
		motd.setLineSpacing(1);
		VBox info = new VBox(7, titleRow, motd);
		HBox.setHgrow(info, Priority.ALWAYS);
		info.setMinWidth(160);

		Label players = new Label("…");
		Label ping = new Label("…");
		HBox pingBars = new HBox(2);
		pingBars.setAlignment(Pos.BOTTOM_LEFT);
		for (int h : new int[] {3, 5, 8, 11}) {
			Region bar = new Region();
			bar.getStyleClass().add("ping-bar");
			bar.setMinSize(2, h);
			bar.setMaxSize(2, h);
			pingBars.getChildren().add(bar);
		}
		HBox stats = new HBox(6, serverStat("PLAYERS", net.veloclient.launcher.ui.Icons.icon("user", 11, Color.web("#8A8486"), 2.2), players, 104),
				serverStat("PING", pingBars, ping, 84));

		ProgressBar progressBar = new ProgressBar(0);
		progressBar.setMaxWidth(Double.MAX_VALUE);
		progressBar.setVisible(false);
		progressBar.setManaged(false);
		Label launchStatus = new Label();
		launchStatus.getStyleClass().add("version-tag");
		launchStatus.setTextFill(textColor());
		launchStatus.setVisible(false);
		launchStatus.setManaged(false);
		launchStatus.setWrapText(true);

		Button connect = new Button("Join");
		connect.getStyleClass().add("server-join");
		connect.setMinWidth(Region.USE_PREF_SIZE);
		refreshConnect[0] = () -> {
			if (chosen[0] == null) {
				connect.setDisable(true);
				connect.setText("Join");
				connect.setTooltip(new Tooltip("Choose which profile to launch with first."));
			} else if (session == null) {
				connect.setDisable(false);
				connect.setText("Sign in");
				connect.setTooltip(new Tooltip("Sign in with your Microsoft account first."));
			} else {
				connect.setDisable(false);
				connect.setText("Join");
				connect.setTooltip(new Tooltip("Launch " + chosen[0].name() + " straight into " + server.name()));
			}
		};
		refreshConnect[0].run();
		connect.setOnAction(e -> {
			Instance instance = chosen[0];
			if (instance == null) {
				via.show();
				return;
			}
			if (session == null) {
				SignInDialog.show(stage, MICROSOFT_CLIENT_ID, newSession -> { onSignedIn(newSession); showServers(); },
						error -> showPlaceholderAlert("Sign-in failed", error));
				return;
			}
			launchWithProgress(instance, server.address(), connect, progressBar, launchStatus);
		});

		Runnable refresh = () -> {
			motd.getChildren().setAll(pingingText());
			pingInto(server, motd, players, ping, pingBars, version, serverIconView);
		};
		refreshers.add(refresh);

		Runnable edit = () -> ServerEditDialog.show(stage, "Edit Server", server.name(), server.host(), server.port(),
				InstanceStore.loadAll(), server.instanceId())
				.ifPresent(result -> {
					SavedServerStore.update(new SavedServer(server.id(), result.name(), result.host(), result.port(), result.instanceId()));
					showServers();
				});
		Button editButton = new Button();
		editButton.setGraphic(net.veloclient.launcher.ui.Icons.icon("edit", 16, Color.web("#C9C2C3")));
		editButton.getStyleClass().addAll("icon-button", "icon-button-flat");
		editButton.setTooltip(new Tooltip("Edit server"));
		editButton.setOnAction(e -> edit.run());
		Button more = new Button();
		more.setGraphic(net.veloclient.launcher.ui.Icons.icon("more", 18, Color.web("#C9C2C3"), 3));
		more.getStyleClass().addAll("icon-button", "icon-button-flat");
		more.setTooltip(new Tooltip("More"));
		ContextMenu menu = new ContextMenu();
		MenuItem copyItem = new MenuItem("Copy address");
		copyItem.setOnAction(e -> {
			javafx.scene.input.ClipboardContent content = new javafx.scene.input.ClipboardContent();
			content.putString(server.address());
			javafx.scene.input.Clipboard.getSystemClipboard().setContent(content);
		});
		MenuItem refreshItem = new MenuItem("Refresh status");
		refreshItem.setOnAction(e -> refresh.run());
		MenuItem removeItem = new MenuItem("Remove");
		removeItem.setOnAction(e -> {
			javafx.scene.control.Alert alert = new javafx.scene.control.Alert(javafx.scene.control.Alert.AlertType.CONFIRMATION);
			alert.initOwner(stage);
			alert.setTitle("Remove server?");
			alert.setHeaderText("Remove \"" + server.name() + "\"?");
			alert.setContentText("It's only removed from this list - you can add it again any time.");
			net.veloclient.launcher.ui.DialogStyling.apply(alert);
			if (alert.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).isPresent()) {
				SavedServerStore.remove(server);
				showServers();
			}
		});
		menu.getItems().addAll(copyItem, refreshItem, new javafx.scene.control.SeparatorMenuItem(), removeItem);
		more.setOnAction(e -> menu.show(more, javafx.geometry.Side.BOTTOM, 0, 4));

		HBox actions = new HBox(4, editButton, more, connect);
		actions.setAlignment(Pos.CENTER_RIGHT);
		HBox.setMargin(connect, new Insets(0, 0, 0, 6));
		HBox row = new HBox(16, serverIconHolder, info, stats, actions);
		row.setAlignment(Pos.CENTER_LEFT);
		VBox card = new VBox(8, row, progressBar, launchStatus);
		card.getStyleClass().add("server-card");
		card.setOnMouseClicked(e -> {
			if (e.getClickCount() == 2) {
				connect.fire();
			}
		});
		refresh.run();
		return card;
	}

	/** One labelled box of a server row: small icon + caption over the value. */
	private static VBox serverStat(String caption, Node icon, Label value, double width) {
		Label label = new Label(caption);
		label.getStyleClass().add("server-stat-label");
		label.setGraphic(icon);
		label.setGraphicTextGap(6);
		value.getStyleClass().add("server-stat-value");
		VBox box = new VBox(6, label, value);
		box.getStyleClass().add("server-stat");
		// At least this wide, wider when the value needs it ("2,104 / 15,000").
		box.setMinWidth(Region.USE_PREF_SIZE);
		box.prefWidthProperty().bind(javafx.beans.binding.Bindings.createDoubleBinding(
				() -> Math.max(width, value.prefWidth(-1) + 22), value.textProperty(), value.graphicProperty()));
		box.setMaxHeight(Region.USE_PREF_SIZE);
		return box;
	}

	private void pingInto(SavedServer server, javafx.scene.text.TextFlow motd, Label players, Label ping, HBox pingBars, Label version, ImageView iconView) {
		players.setText("…");
		ping.setText("…");
		ping.getStyleClass().removeAll("server-ping-good", "server-ping-ok", "server-ping-bad", "server-dim");
		players.getStyleClass().remove("server-dim");
		paintPingBars(pingBars, 0, null);
		CompletableFuture
				.supplyAsync(() -> {
					try {
						return ServerPinger.ping(server.host(), server.port());
					} catch (Exception e) {
						return e;
					}
				}, Executors.newVirtualThreadPerTaskExecutor())
				.thenAccept(result -> Platform.runLater(() -> {
					if (result instanceof ServerPinger.PingResult p) {
						boolean hasMotd = !net.veloclient.launcher.net.MotdText.plainText(p.motd()).isBlank();
						motd.getChildren().setAll(hasMotd ? motdTexts(p.motd()) : List.of());
						motd.setVisible(hasMotd);
						motd.setManaged(hasMotd);
						players.setText(String.format(java.util.Locale.ROOT, "%,d", p.onlinePlayers()));
						Label max = new Label(String.format(java.util.Locale.ROOT, " / %,d", p.maxPlayers()));
						max.getStyleClass().add("server-stat-max");
						players.setGraphic(max);
						players.setContentDisplay(javafx.scene.control.ContentDisplay.RIGHT);
						players.setGraphicTextGap(0);
						long ms = p.latencyMillis();
						ping.setText(ms + " ms");
						String quality = ms < 60 ? "server-ping-good" : ms < 120 ? "server-ping-ok" : "server-ping-bad";
						ping.getStyleClass().add(quality);
						paintPingBars(pingBars, ms < 60 ? 4 : ms < 120 ? 3 : 2, ms < 60 ? "#7FEBBE" : ms < 120 ? "#F2B64C" : "#FF6B6F");
						version.setText(p.versionName());
						applyServerFavicon(iconView, p.faviconPngBase64());
					} else {
						javafx.scene.text.Text offline = new javafx.scene.text.Text("Can't connect to server");
						offline.setFill(Color.web("#AA0000"));
						offline.setStyle("-fx-font-family: 'Monocraft'; -fx-font-size: 13px;");
						motd.getChildren().setAll(offline);
						players.setText("Offline");
						players.setGraphic(null);
						players.getStyleClass().add("server-dim");
						ping.setText("–");
						ping.getStyleClass().add("server-dim");
						iconView.setOpacity(0.45);
					}
				}));
	}

	private static void paintPingBars(HBox bars, int lit, String color) {
		for (int i = 0; i < bars.getChildren().size(); i++) {
			bars.getChildren().get(i).setStyle("-fx-background-color: " + (i < lit ? color : "rgba(244,239,238,0.2)") + ";");
		}
	}

	/** The server list's per-row icon before a real favicon has (or ever) arrives - the app's own logo, same fallback style as installed-mod rows elsewhere in the launcher. */
	private Image fallbackServerIcon() {
		return net.veloclient.launcher.ui.UiImages.resource("/net/veloclient/launcher/images/logo.png", 36, 36);
	}

	/** Decodes a Server List Ping favicon (raw base64 PNG payload, no data-URI prefix) into {@code iconView}; leaves the current (fallback) image alone if it's missing or fails to decode. */
	private void applyServerFavicon(ImageView iconView, String faviconPngBase64) {
		if (faviconPngBase64 == null || faviconPngBase64.isBlank()) {
			return;
		}
		try {
			byte[] bytes = java.util.Base64.getDecoder().decode(faviconPngBase64);
			// Favicons are 64 px pixel art: decode at full size, the view scales it without smoothing (crisp pixels).
			Image image = new Image(new java.io.ByteArrayInputStream(bytes));
			if (!image.isError()) {
				iconView.setImage(image);
			}
		} catch (IllegalArgumentException ignored) {
			// Malformed base64 - keep the fallback icon.
		}
	}

	private javafx.scene.text.Text pingingText() {
		javafx.scene.text.Text text = new javafx.scene.text.Text("Pinging...");
		text.setFill(textColor());
		return text;
	}

	/** Renders each MOTD segment as its own styled {@code Text} run - real color/bold/italic/underline/strikethrough, matching how it actually looks in vanilla's multiplayer screen instead of a flat wall of white text. */
	private List<javafx.scene.text.Text> motdTexts(List<net.veloclient.launcher.net.MotdText.Segment> segments) {
		List<javafx.scene.text.Text> texts = new java.util.ArrayList<>();
		for (net.veloclient.launcher.net.MotdText.Segment segment : segments) {
			javafx.scene.text.Text text = new javafx.scene.text.Text(segment.text());
			text.setFill(Color.rgb((segment.argbColor() >> 16) & 0xFF, (segment.argbColor() >> 8) & 0xFF, segment.argbColor() & 0xFF));
			// Inline style, not setFont: the root's -fx-font-family is inherited through CSS and beats fonts set in code.
			text.setStyle("-fx-font-family: 'Monocraft'; -fx-font-size: 13px; -fx-font-weight: " + (segment.bold() ? "bold" : "normal")
					+ "; -fx-font-style: " + (segment.italic() ? "italic" : "normal") + ";");
			// Minecraft draws every glyph with a shadow in the same colour at a quarter of the brightness.
			int rgb = segment.argbColor();
			text.setEffect(new javafx.scene.effect.DropShadow(javafx.scene.effect.BlurType.ONE_PASS_BOX,
					Color.rgb(((rgb >> 16) & 0xFF) >> 2, ((rgb >> 8) & 0xFF) >> 2, (rgb & 0xFF) >> 2), 0, 0, 1.5, 1.5));
			text.setUnderline(segment.underlined());
			text.setStrikethrough(segment.strikethrough());
			texts.add(text);
		}
		return texts;
	}

	// ---- Sign-in ----

	/**
	 * The game's Locker writes the same files: what you equip in-game (or a cloak added there, or a bought one landing
	 * in the library) shows up here without reopening the page. Equip changes made while this window has focus came
	 * from this window itself - its own page already redrew - so only library changes redraw then.
	 */
	private void installLockerWatch() {
		String[] files = {"cosmetics-cape.json", "cosmetics-wings.json", "cosmetics-aura.json", "cosmetics-wear.json",
				"cosmetics-killfx.json", "cosmetics-emotes.json", "name-style.json", "loadout-active.txt"};
		long[] last = {Long.MIN_VALUE, Long.MIN_VALUE};
		String[] lastAccount = {null};
		// The file checks run on their own thread: on the FX thread they kept a 700 ms Timeline going (pulses) and were
		// the launcher's biggest allocator while idle. The FX thread only hears about real changes.
		java.util.concurrent.ScheduledExecutorService watcher = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
			Thread t = new Thread(r, "velo-locker-watch");
			t.setDaemon(true);
			t.setPriority(Thread.MIN_PRIORITY);
			return t;
		});
		watcher.scheduleWithFixedDelay(() -> {
			String account = net.veloclient.launcher.data.VeloPaths.account();
			boolean fresh = last[0] == Long.MIN_VALUE || !java.util.Objects.equals(account, lastAccount[0]);
			// By content (LockerFiles): the launcher's own writes are known, so only the game's (or another launcher's)
			// count. This used to skip every equip change that arrived while this window had focus - click back into
			// the launcher within a second of equipping in game and the change was lost until the page was reopened.
			boolean equipChanged = false;
			for (String name : files) {
				java.nio.file.Path file = net.veloclient.launcher.data.VeloPaths.accountConfig(name);
				if (fresh) {
					net.veloclient.launcher.data.LockerFiles.baseline(file);
				} else {
					equipChanged |= net.veloclient.launcher.data.LockerFiles.changed(file);
				}
			}
			long capes = 0;
			try (var list = java.nio.file.Files.list(VeloPaths.capes())) {
				for (java.nio.file.Path p : list.filter(p -> p.toString().endsWith(".velocape")).sorted().toList()) {
					capes = capes * 31 + p.getFileName().hashCode() + lockerStamp(p);
				}
			} catch (Exception ignored) {
				// No library yet.
			}
			boolean libraryChanged = !fresh && capes != last[1];
			last[0] = 0;
			last[1] = capes;
			lastAccount[0] = account;
			if (libraryChanged || equipChanged) {
				Platform.runLater(() -> {
					if ("home".equals(activePage)) {
						// only the 3D player changes - swapped in place
						refreshHomePlayer();
					} else if (currentPage != null && "locker".equals(activePage)) {
						currentPage.run();
					}
				});
			}
		}, 0, 1000, java.util.concurrent.TimeUnit.MILLISECONDS);
	}

	private static long lockerStamp(java.nio.file.Path file) {
		try {
			return java.nio.file.Files.exists(file) ? java.nio.file.Files.getLastModifiedTime(file).toMillis() ^ java.nio.file.Files.size(file) << 40 : 0;
		} catch (Exception e) {
			return -1;
		}
	}

	/** The offline banner's "Try again": checks now; back online, the account refreshes and the page loads again. */
	private void retryOnline() {
		Executors.newVirtualThreadPerTaskExecutor().submit(() -> {
			boolean online = Connectivity.checkNow();
			Platform.runLater(() -> {
				if (online && session != null && session.isAccessTokenExpired()) {
					requireSignedIn(s -> { });
				}
				if (!Connectivity.offline() && currentPage != null) {
					currentPage.run();
				}
			});
		});
	}

	private void attemptSilentSignIn() {
		Optional<MinecraftSession> cached = AuthSession.loadCached();
		if (cached.isEmpty()) {
			return;
		}
		// Pages built before the refresh finishes already read this account's Locker files.
		net.veloclient.launcher.data.VeloPaths.setAccount(cached.get().uuid());
		Executors.newVirtualThreadPerTaskExecutor().submit(() -> {
			try {
				MinecraftSession restored = cached.get();
				if (restored.isAccessTokenExpired()) {
					var auth = new net.veloclient.launcher.auth.MicrosoftAuth(MICROSOFT_CLIENT_ID);
					restored = auth.signInWithRefreshToken(restored.microsoftRefreshToken());
					AuthSession.save(restored);
				}
				MinecraftSession finalSession = restored;
				Platform.runLater(() -> onSignedIn(finalSession));
			} catch (Exception e) {
				LauncherLog.warn("Silent sign-in failed", e);
				if (!Connectivity.accountDead(e)) {
					// Offline, rate-limited or a Microsoft/Xbox/Mojang hiccup: stay signed in with the saved account
					// (it refreshes on Play / once we're online). Only a refused refresh token signs the account out.
					if (Connectivity.keepAccount(e)) {
						Connectivity.reportFailure(e);
					}
					MinecraftSession saved = cached.get();
					Platform.runLater(() -> onSignedIn(saved));
					return;
				}
				// Only this account's refresh token is actually dead - drop
				// just that one rather than every saved account, and fall
				// back to whichever other one (if any) is now active.
				String deadUuid = cached.get().uuid();
				Platform.runLater(() -> {
					Optional<MinecraftSession> next = AuthSession.remove(deadUuid);
					if (next.isPresent()) {
						this.session = next.get();
						net.veloclient.launcher.social.LauncherSocial.setSession(this.session);
						refreshAccountBadge();
					}
				});
			}
		});
	}

	private void beginSignIn() {
		SignInDialog.show(stage, MICROSOFT_CLIENT_ID,
				this::onSignedIn,
				error -> showPlaceholderAlert("Sign-in failed", error));
	}

	private void onSignedIn(MinecraftSession newSession) {
		MinecraftSession before = this.session;
		this.session = newSession;
		AuthSession.save(newSession);
		net.veloclient.launcher.social.LauncherSocial.setSession(newSession);
		redeemPendingReferralSoon();
		// The sidebar's account badge is built once in buildSidebar() and
		// never touched by showHome() (which only rebuilds the title-screen
		// content) - always refreshing it here (not just in the "else"
		// branch that only ran when Home *wasn't* showing) fixes a real,
		// confirmed bug where signing in while already on Home left the
		// sidebar stuck on "Not signed in" even though session was set and
		// everything else (the account switcher dropdown, Home's own Play
		// button) correctly saw the new session.
		refreshForAccountChange(before);
	}

	/** Signs out of the current account only - switches straight into another saved account if one remains, otherwise drops back to "not signed in". */
	private void signOut() {
		if (session == null) {
			showHome();
			return;
		}
		MinecraftSession before = session;
		Optional<MinecraftSession> next = AuthSession.remove(session.uuid());
		session = next.orElse(null);
		net.veloclient.launcher.social.LauncherSocial.setSession(session);
		if ("home".equals(activePage)) {
			refreshForAccountChange(before);
		} else {
			refreshAccountBadge();
			refreshCoins();
			showHome();
		}
	}

	/** Switches to an already-saved account (from the account switcher dropdown) - no re-authentication needed unless its token has since expired. */
	private void switchAccount(MinecraftSession target) {
		MinecraftSession before = this.session;
		AuthSession.switchTo(target.uuid());
		this.session = target;
		net.veloclient.launcher.social.LauncherSocial.setSession(target);
		refreshForAccountChange(before);
	}

	// ---- Friends ----

	private void showFriends() {
		currentPage = this::showFriends;
		Node friendsNode = (net.veloclient.launcher.ui.FriendsView.build(new net.veloclient.launcher.ui.FriendsView.Host() {
			@Override
			public LauncherTheme theme() {
				return theme;
			}

			@Override
			public MinecraftSession session() {
				return session;
			}

			@Override
			public void signIn() {
				beginSignIn();
			}

			@Override
			public void joinServer(String address, Button trigger, ProgressBar progress, Label status) {
				joinFriendServer(address, trigger, progress, status);
			}

			@Override
			public void badgeChanged() {
				refreshFriendsBadge();
			}
		}));
		// Friends and chat on the left, the party always next to them (it used to be a separate tab).
		Node party = net.veloclient.launcher.ui.PartyView.build(this::currentProfile);
		ScrollPane partyScroll = new ScrollPane(party);
		partyScroll.setFitToWidth(true);
		partyScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
		partyScroll.setMinWidth(320);
		partyScroll.setPrefWidth(360);
		partyScroll.setMaxWidth(380);
		Label partyTitle = new Label("Party");
		partyTitle.getStyleClass().add("t-title-sm");
		VBox partyColumn = new VBox(14, partyTitle, partyScroll);
		VBox.setVgrow(partyScroll, Priority.ALWAYS);
		partyColumn.setPadding(new Insets(0, 0, 0, 24));
		partyColumn.setStyle("-fx-border-color: transparent transparent transparent -velo-hairline; -fx-border-width: 0 0 0 1;");
		HBox.setHgrow(friendsNode, Priority.ALWAYS);
		HBox page = new HBox(24, friendsNode, partyColumn);
		page.getStyleClass().add("page");
		page.widthProperty().addListener((o, a, w) -> {
			boolean wide = w.doubleValue() > 980 || Boolean.TRUE.equals(friendsTabParty);
			partyColumn.setVisible(wide);
			partyColumn.setManaged(wide);
		});
		friendsTabParty = null;
		setContent(page);
		setActivePage("friends");
	}

	private void clickFriendRow(int index) {
		var rows = new java.util.ArrayList<>(root.lookupAll(".friend-row"));
		rows.removeIf(row -> !(row instanceof javafx.scene.layout.Region r) || r.getOnMouseClicked() == null);
		LauncherLog.info("flicker: click friend row " + index + " of " + rows.size());
		if (index < rows.size()) {
			rows.get(index).getOnMouseClicked().handle(null);
		}
	}

	/** Dev-only: fills the Friends tab with sample data, saves a screenshot of the window and quits. */
	private void runFriendsDemo(java.nio.file.Path output) {
		var state = new net.veloclient.launcher.social.LauncherSocial.State();
		state.me = new net.veloclient.launcher.social.LauncherSocial.Me();
		state.me.uuid = session != null ? session.uuid() : "00000000000000000000000000000000";
		state.me.username = session != null ? session.username() : "You";
		String[][] rows = {
				{"069a79f444e94726a5befca90e38aaf5", "Notch", "server", "play.hypixel.net"},
				{"853c80ef3c3749fdaa49938b674adae6", "jeb_", "singleplayer", "Survival Island"},
				{"61699b2ed3274a019f1e0ea8c3f06bc6", "Dinnerbone", "launcher", null},
				{"e6b5c088068044df9e1b9bf11792291b", "Grumm", null, null}};
		java.util.List<net.veloclient.launcher.social.LauncherSocial.Friend> friends = new java.util.ArrayList<>();
		for (String[] row : rows) {
			var friend = new net.veloclient.launcher.social.LauncherSocial.Friend();
			friend.uuid = row[0];
			friend.username = row[1];
			friend.online = row[2] != null;
			if (row[2] != null) {
				friend.activity = new net.veloclient.launcher.social.LauncherSocial.Activity();
				friend.activity.kind = row[2];
				friend.activity.detail = row[3];
			}
			friend.lastSeen = System.currentTimeMillis() - 3 * 3600_000L;
			friend.unread = row[1].equals("jeb_") ? 2 : 0;
			friends.add(friend);
		}
		state.friends = friends;
		var request = new net.veloclient.launcher.social.LauncherSocial.Request();
		request.uuid = "7125ba8b1c864508b92bb5c042ccfe2b";
		request.username = "KrisJelbring";
		request.time = System.currentTimeMillis() - 300_000;
		state.incoming = java.util.List.of(request);
		long now = System.currentTimeMillis();
		java.util.List<net.veloclient.launcher.social.LauncherSocial.Message> chat = new java.util.ArrayList<>();
		String[][] lines = {{rows[0][0], "yo, you on tonight?"}, {state.me.uuid, "yeah, just finishing my base"},
				{rows[0][0], "nice - I'm in the bedwars queue on hypixel, join me when you're done"}};
		for (int i = 0; i < lines.length; i++) {
			var message = new net.veloclient.launcher.social.LauncherSocial.Message();
			message.id = i;
			message.from = lines[i][0];
			message.to = lines[i][0].equals(state.me.uuid) ? rows[0][0] : state.me.uuid;
			message.text = lines[i][1];
			message.time = now - (lines.length - i) * 120_000L;
			message.kind = "text";
			chat.add(message);
		}
		net.veloclient.launcher.social.LauncherSocial.loadDemo(state, java.util.Map.of(rows[0][0], chat));
		javafx.animation.PauseTransition open = new javafx.animation.PauseTransition(Duration.seconds(1));
		open.setOnFinished(e -> {
			if ("settings".equals(System.getProperty("velo.launcherDemoPage"))) {
				showSettings();
				javafx.animation.PauseTransition shoot = new javafx.animation.PauseTransition(Duration.seconds(2));
				shoot.setOnFinished(ev -> {
					try {
						var image = stage.getScene().snapshot(null);
						javax.imageio.ImageIO.write(javafx.embed.swing.SwingFXUtils.fromFXImage(image, null), "png", output.toFile());
					} catch (Exception ex) {
						LauncherLog.warn("Settings demo screenshot failed", ex);
					}
					Platform.exit();
				});
				shoot.play();
				return;
			}
			String pageDir = System.getProperty("velo.pageFlicker");
			if (pageDir != null) {
				// Dev-only: Home -> profile (Mods & packs) -> Profiles -> Home, a snapshot every frame (page transitions).
				showHome();
				long t0 = System.nanoTime();
				java.util.concurrent.atomic.AtomicInteger n = new java.util.concurrent.atomic.AtomicInteger();
				Runnable[] grab = new Runnable[1];
				if (Boolean.getBoolean("velo.pageFlickerTimes")) {
					// frame times only (no snapshots): which frames of a page switch are slow
					new javafx.animation.AnimationTimer() {
						long last;

						@Override
						public void handle(long now) {
							long ms = (now - t0) / 1_000_000;
							if (last != 0 && now - last > 25_000_000L) {
								System.out.println("[pageFlicker] slow frame at " + ms + " ms: " + (now - last) / 1_000_000 + " ms");
							}
							last = now;
							if (ms > 5200) {
								stop();
								Platform.exit();
							}
						}
					}.start();
					grab[0] = () -> {
					};
				} else grab[0] = () -> {
					if (System.nanoTime() - t0 > 5_200_000_000L) {
						Platform.exit();
						return;
					}
					javafx.scene.SnapshotParameters params = new javafx.scene.SnapshotParameters();
					params.setTransform(javafx.scene.transform.Transform.scale(0.4, 0.4));
					var shot = javafx.embed.swing.SwingFXUtils.fromFXImage(stage.getScene().getRoot().snapshot(params, null), null);
					int index = n.getAndIncrement();
					long ms = (System.nanoTime() - t0) / 1_000_000;
					Thread.ofVirtual().start(() -> {
						try {
							javax.imageio.ImageIO.write(shot, "png", java.nio.file.Path.of(pageDir, String.format("f%03d_%04d.png", index, ms)).toFile());
						} catch (Exception ex) {
							LauncherLog.warn("page frame", ex);
						}
					});
					Platform.runLater(grab[0]);
				};
				javafx.animation.Timeline clicks = new javafx.animation.Timeline(
						new javafx.animation.KeyFrame(Duration.millis(1500), ev -> {
							Instance instance = currentProfile();
							if (instance != null) {
								showInstanceDetail(instance);
							}
						}),
						new javafx.animation.KeyFrame(Duration.millis(2900), ev -> showLibrary()),
						new javafx.animation.KeyFrame(Duration.millis(4100), ev -> showHome()));
				clicks.play();
				javafx.animation.PauseTransition startGrab = new javafx.animation.PauseTransition(Duration.millis(1200));
				startGrab.setOnFinished(ev -> grab[0].run());
				startGrab.play();
				return;
			}
			showFriends();
			String flickerDir = System.getProperty("velo.friendsFlicker");
			if (flickerDir != null) {
				// Dev-only: open a chat, switch friends twice, and snapshot every frame meanwhile (finding the flicker).
				java.util.concurrent.atomic.AtomicInteger n = new java.util.concurrent.atomic.AtomicInteger();
				long t0 = System.nanoTime();
				Runnable[] grab = new Runnable[1];
				grab[0] = () -> {
					if (System.nanoTime() - t0 > 4_000_000_000L) {
						Platform.exit();
						return;
					}
					javafx.scene.SnapshotParameters params = new javafx.scene.SnapshotParameters();
					params.setTransform(javafx.scene.transform.Transform.scale(0.4, 0.4));
					var shot = javafx.embed.swing.SwingFXUtils.fromFXImage(stage.getScene().getRoot().snapshot(params, null), null);
					int index = n.getAndIncrement();
					long ms = (System.nanoTime() - t0) / 1_000_000;
					Thread.ofVirtual().start(() -> {
						try {
							javax.imageio.ImageIO.write(shot, "png", java.nio.file.Path.of(flickerDir, String.format("f%03d_%04d.png", index, ms)).toFile());
						} catch (Exception ex) {
							LauncherLog.warn("flicker frame", ex);
						}
					});
					Platform.runLater(grab[0]);
				};
				javafx.animation.Timeline clicks = new javafx.animation.Timeline(
						new javafx.animation.KeyFrame(Duration.millis(700), ev -> clickFriendRow(0)),
						new javafx.animation.KeyFrame(Duration.millis(1900), ev -> clickFriendRow(1)),
						new javafx.animation.KeyFrame(Duration.millis(3000), ev -> clickFriendRow(0)));
				clicks.play();
				javafx.animation.PauseTransition startGrab = new javafx.animation.PauseTransition(Duration.millis(400));
				startGrab.setOnFinished(ev -> grab[0].run());
				startGrab.play();
				return;
			}
			// Select the first friend by clicking their row, like a user would.
			// A ScrollPane's content only joins the scene graph after layout, so look the row up a beat later.
			javafx.animation.PauseTransition select = new javafx.animation.PauseTransition(Duration.millis(600));
			select.setOnFinished(ev -> root.lookupAll(".friend-row").stream().findFirst()
					.filter(row -> row.getOnMouseClicked() != null)
					.ifPresent(row -> row.getOnMouseClicked().handle(null)));
			select.play();
			javafx.animation.PauseTransition shoot = new javafx.animation.PauseTransition(Duration.seconds(4));
			shoot.setOnFinished(ev -> {
				try {
					var image = stage.getScene().snapshot(null);
					javax.imageio.ImageIO.write(javafx.embed.swing.SwingFXUtils.fromFXImage(image, null), "png", output.toFile());
					LauncherLog.info("Friends demo screenshot saved to " + output);
				} catch (Exception ex) {
					LauncherLog.warn("Friends demo screenshot failed", ex);
				}
				Platform.exit();
			});
			shoot.play();
		});
		open.play();
	}

	/** "Join" on a friend: the most recently launched profile (else the newest one), straight into their server. */
	/**
	 * A world hosted with Velo: leave a note for the game ({@code config/pending-world-join.json}, it joins once signed
	 * in) and launch a profile of that Minecraft version.
	 */
	private net.veloclient.launcher.ui.DiscoverView.Joiner discoverJoiner() {
		return new net.veloclient.launcher.ui.DiscoverView.Joiner() {
			@Override
			public void server(String address, Button trigger) {
				joinFriendServer(address, trigger, new ProgressBar(), new Label());
			}

			@Override
			public void world(String worldId, String version, Button trigger) {
				joinHostedWorld(worldId, version, trigger);
			}

			@Override
			public void preview(String itemId) {
				if (itemId.startsWith(net.veloclient.launcher.data.AuraCatalog.ITEM_PREFIX)) {
					net.veloclient.launcher.data.AuraCatalog.byId(itemId.substring(net.veloclient.launcher.data.AuraCatalog.ITEM_PREFIX.length()))
							.ifPresent(type -> showAuraDetail(type));
					return;
				}
				var known = net.veloclient.launcher.data.StoreCatalog.byId(itemId);
				if (known.isPresent()) {
					showStoreItemDetail(known.get());
					return;
				}
				// A partner's cloak isn't in the public catalog: its page is built from the item itself.
				String base = net.veloclient.launcher.social.LauncherSocial.baseUrl();
				if (base == null) {
					return;
				}
				Thread.ofVirtual().name("velo-reward-preview").start(() -> {
					try {
						String body = java.net.http.HttpClient.newHttpClient().send(java.net.http.HttpRequest.newBuilder(
								java.net.URI.create(base + "/v1/cosmetics/item?id=" + java.net.URLEncoder.encode(itemId, java.nio.charset.StandardCharsets.UTF_8))).build(),
								java.net.http.HttpResponse.BodyHandlers.ofString()).body();
						com.google.gson.JsonObject o = com.google.gson.JsonParser.parseString(body).getAsJsonObject();
						String sha = o.has("files") && o.getAsJsonObject("files").has("gif") ? o.getAsJsonObject("files").get("gif").getAsString() : null;
						var item = new net.veloclient.launcher.data.StoreItem(itemId, o.has("name") ? o.get("name").getAsString() : itemId,
								o.has("description") && !o.get("description").isJsonNull() ? o.get("description").getAsString() : "", 0, null, sha, false);
						javafx.application.Platform.runLater(() -> showStoreItemDetail(item));
					} catch (Exception e) {
						net.veloclient.launcher.LauncherLog.info("Reward preview failed: " + e.getMessage());
					}
				});
			}
		};
	}

	private void joinHostedWorld(String worldId, String version, Button trigger) {
		List<HomeLaunchTarget> targets = orderedLaunchTargetsForHome();
		if (targets.isEmpty()) {
			showPlaceholderAlert("No profile yet", "Create a profile on the Home screen first.");
			return;
		}
		Instance instance = targets.stream().map(HomeLaunchTarget::instance).filter(i -> version.equals(i.mcVersion())).findFirst()
				.orElse(null);
		if (instance == null) {
			showPlaceholderAlert("Needs Minecraft " + version, "That world runs Minecraft " + version + " - make a " + version + " profile to join it.");
			return;
		}
		try {
			com.google.gson.JsonObject note = new com.google.gson.JsonObject();
			note.addProperty("world", worldId);
			note.addProperty("at", System.currentTimeMillis());
			java.nio.file.Files.createDirectories(net.veloclient.launcher.data.VeloPaths.config());
			java.nio.file.Files.writeString(net.veloclient.launcher.data.VeloPaths.config().resolve("pending-world-join.json"), note.toString());
		} catch (java.io.IOException e) {
			showPlaceholderAlert("Couldn't join", e.getMessage());
			return;
		}
		launchWithProgress(instance, null, trigger, new ProgressBar(), new Label());
	}

	private void joinFriendServer(String address, Button trigger, ProgressBar progress, Label status) {
		List<HomeLaunchTarget> targets = orderedLaunchTargetsForHome();
		if (targets.isEmpty()) {
			showPlaceholderAlert("No profile yet", "Create a profile on the Home screen first - Join launches it straight into your friend's server.");
			return;
		}
		launchWithProgress(targets.get(0).instance(), address, trigger, progress, status);
	}

	// ---- News ----

	/** Last news feed (cached or fresh) - drives the Home banner and the sidebar's "new" badge. */
	private com.google.gson.JsonObject newsFeed;

	/** Loads the feed in the background (cached copy first), then updates the badge and, on Home, the banner. */
	private void refreshNews(boolean rebuildHome) {
		if (newsFeed == null) {
			newsFeed = net.veloclient.launcher.social.NewsApi.cachedFeed();
			updateNewsBadge();
		}
		CompletableFuture.runAsync(() -> {
			try {
				com.google.gson.JsonObject fresh = net.veloclient.launcher.social.NewsApi.feed();
				Platform.runLater(() -> {
					boolean changed = newsFeed == null || !newsFeed.equals(fresh);
					newsFeed = fresh;
					updateNewsBadge();
					if (changed && rebuildHome && "home".equals(activePage)) {
						showHome();
					}
				});
			} catch (net.veloclient.launcher.social.NewsApi.NewsError ignored) {
				// Offline - keep the cached copy.
			}
		});
	}

	private void updateNewsBadge() {
		if (topBar == null) {
			return;
		}
		topBar.setNewsCount(newsFeed == null ? 0 : net.veloclient.launcher.ui.NewsView.unread(newsFeed));
		if (navRail != null) {
			navRail.setDot("news", newsFeed != null && net.veloclient.launcher.ui.NewsView.unread(newsFeed) > 0);
		}
		refreshNotificationDot();
	}

	private void showNews() {
		currentPage = this::showNews;
		setContent(net.veloclient.launcher.ui.NewsView.build(newsHost()));
		setActivePage("news");
		// Opening News counts as seeing what's there now - the fresh feed confirms it once it arrives (host.seen()).
		if (newsFeed != null) {
			net.veloclient.launcher.ui.NewsView.markSeen(newsFeed);
		}
		updateNewsBadge();
	}

	private void showNewsPost(com.google.gson.JsonObject post) {
		currentPage = this::showNews;
		net.veloclient.launcher.ui.NewsView.markSeen(newsFeed, post);
		updateNewsBadge();
		setContent(net.veloclient.launcher.ui.NewsView.postPage(newsHost(), post, newsFeed));
		setActivePage("news");
	}

	private net.veloclient.launcher.ui.NewsView.Host newsHost() {
		return new net.veloclient.launcher.ui.NewsView.Host() {
			@Override
			public Stage owner() {
				return stage;
			}

			@Override
			public void show(javafx.scene.Node page) {
				setContent(page);
			}

			@Override
			public void openNews() {
				showNews();
			}

			@Override
			public boolean signedIn() {
				return net.veloclient.launcher.social.LauncherSocial.sessionToken() != null;
			}

			@Override
			public void seen(com.google.gson.JsonObject feed) {
				newsFeed = feed;
				updateNewsBadge();
			}
		};
	}

	/** Unread messages + pending requests on the top bar's Friends button, plus the launch bar's friends line. */
	private void refreshFriendsBadge() {
		if (topBar == null) {
			return;
		}
		topBar.setFriendsCount(net.veloclient.launcher.social.LauncherSocial.badgeCount());
		if (navRail != null) {
			navRail.setDot("friends", net.veloclient.launcher.social.LauncherSocial.badgeCount() > 0);
		}
		var socialState = net.veloclient.launcher.social.LauncherSocial.snapshot();
		topBar.setFriendsOnline(socialState == null || socialState.friends == null || session == null ? 0
				: (int) socialState.friends.stream().filter(f -> f.online).count());
		refreshNotificationDot();
		refreshLaunchBarSocial();
	}

	private void showPlaceholderAlert(String title, String message) {
		Alert alert = new Alert(Alert.AlertType.INFORMATION);
		alert.initOwner(stage);
		alert.setTitle(title);
		alert.setHeaderText(title);
		alert.setContentText(message);
		net.veloclient.launcher.ui.DialogStyling.apply(alert);
		alert.showAndWait();
	}

	// ---- Cosmetics (capes) ----

	private void showCosmetics() {
		currentPage = this::showCosmetics;
		setContent(CosmeticsView.build(stage, new CosmeticsView.Host() {
			@Override
			public LauncherTheme activeTheme() {
				return theme;
			}

			@Override
			public void rebuild() {
				showCosmetics();
			}

			@Override
			public MinecraftSession session() {
				return session;
			}

			@Override
			public void openStore() {
				showStore();
			}

			@Override
			public void withFreshSession(java.util.function.Consumer<MinecraftSession> action) {
				requireSignedIn(action);
			}
		}));
		setActivePage("locker");
		refreshWingsCatalog();
		refreshOwned();
	}

	/**
	 * Fetches what you own again (the owner may just have given you something) and shows the page
	 * again if it changed and you're still on it.
	 */
	private void refreshOwned() {
		Runnable page = currentPage;
		java.util.Set<String> before = net.veloclient.launcher.social.StoreApi.owned();
		boolean loadedBefore = net.veloclient.launcher.social.StoreApi.walletLoaded();
		java.util.concurrent.CompletableFuture.runAsync(() -> {
			try {
				net.veloclient.launcher.social.StoreApi.wallet();
				net.veloclient.launcher.data.StorePurchase.restoreMissing();
			} catch (net.veloclient.launcher.social.StoreApi.StoreError ignored) {
				return;
			}
			if (!loadedBefore || !net.veloclient.launcher.social.StoreApi.owned().equals(before)) {
				// The catalog lists owned testing items too.
				net.veloclient.launcher.data.WingsCatalog.refresh();
				javafx.application.Platform.runLater(() -> {
					if (currentPage == page) {
						page.run();
					}
				});
			}
		}, java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor());
	}

	/**
	 * Fetches the server's wings catalog (new pairs, prices, what's for sale) in the background and
	 * shows the page again if it changed and you're still on it.
	 */
	private void refreshWingsCatalog() {
		Runnable page = currentPage;
		java.util.concurrent.CompletableFuture.runAsync(() -> {
			if (net.veloclient.launcher.data.WingsCatalog.refresh()) {
				net.veloclient.launcher.ui.UiImages.forgetWings();
				javafx.application.Platform.runLater(() -> {
					if (currentPage == page) {
						page.run();
					}
				});
			}
		}, java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor());
	}

	// ---- Store ----

	private void showAuraDetail(net.veloclient.launcher.data.AuraCatalog.AuraType type) {
		setActivePage("store");
		currentPage = () -> showAuraDetail(type);
		setContent(net.veloclient.launcher.ui.AuraDetailView.build(new net.veloclient.launcher.ui.AuraDetailView.Host() {
			@Override
			public void openCoins() {
				showCoins();
			}

			@Override
			public MinecraftSession session() {
				return session;
			}

			@Override
			public void goBack() {
				showStore();
			}
		}, type));
		setActivePage("store");
	}

	private void showKillFxDetail(net.veloclient.launcher.data.KillFxCatalog.KillFxType type) {
		setActivePage("store");
		currentPage = () -> showKillFxDetail(type);
		setContent(net.veloclient.launcher.ui.KillFxDetailView.build(new net.veloclient.launcher.ui.KillFxDetailView.Host() {
			@Override
			public void openCoins() {
				showCoins();
			}

			@Override
			public MinecraftSession session() {
				return session;
			}

			@Override
			public void goBack() {
				showStore();
			}
		}, type));
		setActivePage("store");
	}

	private void showPetDetail(net.veloclient.launcher.data.PetsSetting.StorePet pet) {
		setActivePage("store");
		currentPage = () -> showPetDetail(pet);
		setContent(net.veloclient.launcher.ui.PetDetailView.build(new net.veloclient.launcher.ui.PetDetailView.Host() {
			@Override
			public void openCoins() {
				showCoins();
			}

			@Override
			public MinecraftSession session() {
				return session;
			}

			@Override
			public void goBack() {
				showStore();
			}
		}, pet));
		setActivePage("store");
	}

	private void showWearDetail(net.veloclient.launcher.data.WearCatalog.WearType type) {
		setActivePage("store");
		currentPage = () -> showWearDetail(type);
		setContent(net.veloclient.launcher.ui.WearDetailView.build(new net.veloclient.launcher.ui.WearDetailView.Host() {
			@Override
			public void openCoins() {
				showCoins();
			}

			@Override
			public MinecraftSession session() {
				return session;
			}

			@Override
			public void goBack() {
				showStore();
			}
		}, type));
		setActivePage("store");
	}

	private void showEmoteDetail(net.veloclient.launcher.data.EmoteCatalog.EmoteType type) {
		setActivePage("store");
		currentPage = () -> showEmoteDetail(type);
		setContent(net.veloclient.launcher.ui.EmoteDetailView.build(new net.veloclient.launcher.ui.EmoteDetailView.Host() {
			@Override
			public void openCoins() {
				showCoins();
			}

			@Override
			public MinecraftSession session() {
				return session;
			}

			@Override
			public void goBack() {
				showStore();
			}
		}, type));
		setActivePage("store");
	}

	private void showOwner() {
		currentPage = this::showOwner;
		setContent(net.veloclient.launcher.ui.OwnerView.build(this::showOwner));
		setActivePage("store");
	}

	private void showCoins() {
		currentPage = this::showCoins;
		setContent(net.veloclient.launcher.ui.CoinsView.build(new net.veloclient.launcher.ui.CoinsView.Links() {
			@Override
			public void openStore() {
				net.veloclient.launcher.ui.StoreView.showFeaturedTab();
				showStore();
			}

			@Override
			public void openReferrals() {
				showReferrals();
			}

			@Override
			public void openPlus() {
				showPlus();
			}
		}));
		setActivePage("store");
	}

	private void showStore() {
		currentPage = this::showStore;
		setContent(net.veloclient.launcher.ui.StoreView.build(new net.veloclient.launcher.ui.StoreView.Host() {
			@Override
			public Stage owner() {
				return stage;
			}

			@Override
			public LauncherTheme theme() {
				return theme;
			}

			@Override
			public MinecraftSession session() {
				return session;
			}

			@Override
			public void openItem(net.veloclient.launcher.data.StoreItem item) {
				showStoreItemDetail(item);
			}

			@Override
			public void openCoins() {
				showCoins();
			}

			@Override
			public void openWings(net.veloclient.launcher.data.WingsCatalog.WingType type) {
				showWingDetail(type);
			}

			@Override
			public void openCosmetics() {
				showCosmetics();
			}

			@Override
			public void openOwner() {
				showOwner();
			}

			@Override
			public void openAura(net.veloclient.launcher.data.AuraCatalog.AuraType type) {
				showAuraDetail(type);
			}

			@Override
			public void openKillFx(net.veloclient.launcher.data.KillFxCatalog.KillFxType type) {
				showKillFxDetail(type);
			}

			@Override
			public void openPet(net.veloclient.launcher.data.PetsSetting.StorePet pet) {
				showPetDetail(pet);
			}

			@Override
			public void openWear(net.veloclient.launcher.data.WearCatalog.WearType type) {
				showWearDetail(type);
			}

			@Override
			public void openEmote(net.veloclient.launcher.data.EmoteCatalog.EmoteType type) {
				showEmoteDetail(type);
			}

			@Override
			public void rebuild() {
				showStore();
			}
		}));
		setActivePage("store");
		refreshWingsCatalog();
		// Server prices for the cards (shown on the next visit if they weren't loaded yet).
		java.util.concurrent.CompletableFuture.runAsync(() -> {
			try {
				net.veloclient.launcher.social.StoreApi.catalog();
			} catch (net.veloclient.launcher.social.StoreApi.StoreError ignored) {
				// The bundled prices stay.
			}
		}, java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor());
	}

	private void showWingDetail(net.veloclient.launcher.data.WingsCatalog.WingType type) {
		setActivePage("store");
		setContent(net.veloclient.launcher.ui.WingDetailView.build(new net.veloclient.launcher.ui.WingDetailView.Host() {
			@Override
			public void openCoins() {
				showCoins();
			}

			@Override
			public MinecraftSession session() {
				return session;
			}

			@Override
			public void goBack() {
				showStore();
			}
		}, type));
	}

	private void showStoreItemDetail(net.veloclient.launcher.data.StoreItem item) {
		setActivePage("store");
		setContent(net.veloclient.launcher.ui.StoreItemDetailView.build(new net.veloclient.launcher.ui.StoreItemDetailView.Host() {
			@Override
			public void openCoins() {
				showCoins();
			}

			@Override
			public Stage owner() {
				return stage;
			}

			@Override
			public LauncherTheme theme() {
				return theme;
			}

			@Override
			public MinecraftSession session() {
				return session;
			}

			@Override
			public void goBack() {
				showStore();
			}
		}, item));
	}

	// ---- Theme editor ----

	private void showThemeEditor() {
		setContent(ThemeEditorView.build(new ThemeEditorView.Host() {
			@Override
			public LauncherTheme activeTheme() {
				return theme;
			}

			@Override
			public void setActiveTheme(LauncherTheme newTheme) {
				theme = newTheme;
				ThemeStore.save(theme);
				applyTheme();
			}

			@Override
			public void rebuild() {
				showThemeEditor();
			}

			@Override
			public double glassDarkness() {
				return (net.veloclient.launcher.data.LauncherSettings.get().glassDarkness - 0.15) / 0.7;
			}

			@Override
			public void setGlassDarkness(double value) {
				var data = net.veloclient.launcher.data.LauncherSettings.get();
				data.glassDarkness = 0.15 + value * 0.7;
				net.veloclient.launcher.data.LauncherSettings.save(data);
				if (backdrop != null) {
					backdrop.setGlassAlpha(data.glassDarkness);
				}
				applyTheme();
			}
		}));
	}

	// ---- Profiles (mod loadouts you launch with Play) - see showHome() for the carousel that replaced the old grid page ----

	/**
	 * A small square icon-only action button (Edit/Duplicate/Export/Delete
	 * on a profile card), with a tooltip explaining what it does. A real
	 * bundled icon image, not a Unicode glyph - text-glyph buttons here
	 * previously rendered visibly blank for some icons (delete's trash
	 * emoji in particular) since JavaFX's default font on some systems has
	 * no glyph for it at all, unlike a bundled image which always renders
	 * the same regardless of what fonts happen to be installed.
	 */
	private Button iconActionButton(String iconName, String tooltip, boolean danger) {
		Image image = net.veloclient.launcher.ui.UiImages.resource("/net/veloclient/launcher/images/icons/action/" + iconName + ".png", 19, 19);
		Button button = new Button();
		button.setGraphic(new ImageView(image));
		button.getStyleClass().add("icon-action-button");
		if (danger) {
			button.getStyleClass().add("icon-action-button-danger");
		}
		button.setTooltip(new Tooltip(tooltip));
		return button;
	}

	private void showInstanceDetail(Instance instance) {
		// Previously let any exception from building this view propagate
		// straight into the FX event dispatcher, which logs it to stderr but
		// otherwise looks exactly like "clicking the icon does nothing" -
		// silently no-op from the user's side, with zero indication
		// anything went wrong at all. Surfacing it explicitly at least turns
		// that into an actionable error instead of a mystery.
		try {
			Runnable back = "library".equals(activePage) ? this::showLibrary : this::showHome;
			String meta = playedLine(instance).replace("  ·  ", "");
			InstanceDetailView.Header header = new InstanceDetailView.Header(renderInstanceIcon(instance, 64), meta,
					() -> editInstance(instance), profileMenuItems(instance),
					() -> InstanceSettingsDialog.show(stage, instance).ifPresent(updated -> {
						InstanceStore.save(updated);
						refreshLaunchBar();
					}));
			currentPage = () -> showInstanceDetail(instance);
			focusLaunchTarget(instance);
			InstanceDetailView.play = inst -> {
				focusLaunchTarget(inst);
				homeLaunchOverride = null;
				showHome();
				playCurrent(launchBar.playButton(), launchBar.progress(), launchBar.statusLabel());
			};
			// page state (grey backdrop, glass tint) first, then the page - the other order restyled the whole window
			// after the page was up, a second heavy frame in the middle of its entrance
			if (!"library".equals(activePage)) {
				setActivePage("library");
			}
			setContent(InstanceDetailView.build(stage, instance, theme, back, header));
			// the profile header sits on the Home scene, which flows into the grey below it
			if (backdrop != null) {
				backdrop.setPlainTop(196);
			}
		} catch (Exception e) {
			e.printStackTrace();
			showPlaceholderAlert("Couldn't open \"" + instance.name() + "\"",
					(e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName())
							+ "\n\nThis profile's data may be from an older/incompatible launcher version.");
		}
	}

	/** Settings > Sound & guides (dev build): interface sounds, the in-game title track, the first-start guide. */
	// Settings > AI Access: the game's local API for AI agents (at your own risk), hidden start, the prompt to give an AI.
	private VBox aiAccessCard() {
		VBox card = net.veloclient.launcher.ui.SettingsUi.card("AI Access");
		var data = net.veloclient.launcher.data.LauncherSettings.get();
		javafx.scene.control.CheckBox on = new javafx.scene.control.CheckBox();
		on.setSelected(data.aiAccess);
		on.setOnAction(e -> {
			var d = net.veloclient.launcher.data.LauncherSettings.get();
			d.aiAccess = on.isSelected();
			net.veloclient.launcher.data.LauncherSettings.save(d);
		});
		net.veloclient.launcher.ui.SettingsUi.row(card, "Allow AI launches (at your own risk)", "AI agents may start their own copy of the game with a local API",
				"Only games an AI starts itself (\"Velo Client Launcher\" --launch <profile> --ai) open the API - your own Play clicks never do,"
						+ " so you can play normally while an AI runs its own copy. That copy opens an API on 127.0.0.1:"
						+ net.veloclient.launcher.launch.GameLauncher.AI_PORT + " or the next free port (only this PC, token required):"
						+ " Velo Rewind replays and video exports, recording, joining worlds and servers, screenshots, Velo modules, resource packs,"
						+ " shaders and mods. Moving, chatting and inventory only work in singleplayer or on servers where you're an operator."
						+ " Takes effect on the next launch.", on);
		javafx.scene.control.CheckBox hidden = new javafx.scene.control.CheckBox();
		hidden.setSelected(data.aiHidden);
		boolean canHide = net.veloclient.launcher.launch.GameLauncher.hiddenDisplayAvailable();
		hidden.setDisable(!canHide);
		hidden.setOnAction(e -> {
			var d = net.veloclient.launcher.data.LauncherSettings.get();
			d.aiHidden = hidden.isSelected();
			net.veloclient.launcher.data.LauncherSettings.save(d);
		});
		net.veloclient.launcher.ui.SettingsUi.row(card, "AI launches start hidden", "No window for the AI's copy - it plays and records in the background",
				"Only for launches with --ai (an AI can also pass --hidden or --visible itself). The AI's copy runs without a window (Linux: in an invisible display; Windows / macOS: the game hides its"
						+ " window once it has started) - nothing on your screen, your mouse and keyboard stay yours. Close it through the"
						+ " API (POST /quit) or the launcher's Stop button.", hidden);
		Button copy = new Button("Copy prompt");
		copy.setOnAction(e -> {
			String url = "<url from ai-launch.json, usually http://127.0.0.1:" + net.veloclient.launcher.launch.GameLauncher.AI_PORT + ">";
			String prompt = "You can control Velo Client (a Minecraft client) through its local AI API.\n"
					+ "URL: " + url + "  -  send 'Authorization: Bearer " + net.veloclient.launcher.launch.GameLauncher.aiToken()
					+ "' with every request (JSON bodies).\n"
					+ "1. First read the full guide: GET " + url + "/ (markdown, every endpoint with examples, recipes, errors).\n"
					+ "2. Start your own copy of the game from a terminal: \"Velo Client Launcher\" --launch <profile name or id> --ai"
					+ " (add --hidden for no window, --visible for a window). Never use the user's own running game. Then read ~/.velo-client/ai-launch.json"
					+ " (\"url\" - the port can differ from " + net.veloclient.launcher.launch.GameLauncher.AI_PORT + " when another AI copy runs) and wait until GET /status answers.\n"
					+ "3. Start every session with GET /status and GET /player.\n"
					+ "4. Replays (Velo Rewind): GET /recordings, POST /open {\"file\": \"<name>\", \"leave\": true}, poll GET /status until replay.ready.\n"
					+ "5. Look before and after every change: GET /sheet?count=12&width=480. Edits save themselves; POST /undo reverts.\n"
					+ "6. Videos: POST /export {\"format\": \"TikTok\", \"size\": 1, \"fps\": 60, \"audio\": \"voice\"} (frame by frame, exact),"
					+ " poll GET /export until DONE - output is the MP4.\n"
					+ "Rules: 20 ticks = 1 second; the recording player is the target \"self\"; hide all names with POST /clip {\"hideNames\": true};"
					+ " moving, chat and building only work in singleplayer or as an operator.";
			javafx.scene.input.ClipboardContent clip = new javafx.scene.input.ClipboardContent();
			clip.putString(prompt);
			javafx.scene.input.Clipboard.getSystemClipboard().setContent(clip);
			copy.setText("Copied");
		});
		net.veloclient.launcher.ui.SettingsUi.row(card, "Prompt for your AI", "Address, token and where the docs are",
				"Paste it into Claude Code, Codex or another agent. The token stays the same; anyone with it can control the game"
						+ " while it runs, so keep it to yourself.", copy);
		return card;
	}

	private VBox soundAndGuidesCard() {
		VBox card = net.veloclient.launcher.ui.SettingsUi.card("Sound & guides");
		net.veloclient.launcher.data.InterfacePrefs.Data prefs = net.veloclient.launcher.data.InterfacePrefs.get();
		javafx.scene.control.CheckBox sounds = new javafx.scene.control.CheckBox();
		sounds.setSelected(prefs.sounds);
		sounds.setOnAction(e -> {
			var data = net.veloclient.launcher.data.InterfacePrefs.get();
			data.sounds = sounds.isSelected();
			net.veloclient.launcher.data.InterfacePrefs.save(data);
		});
		net.veloclient.launcher.ui.SettingsUi.row(card, "Interface sounds", "Soft clicks, switches and swells - here and in the game",
				"The launcher and the Velo menus in the game play their own quiet sounds. Off: the game uses Minecraft's click again.", sounds);
		javafx.scene.control.CheckBox music = new javafx.scene.control.CheckBox();
		music.setSelected(prefs.titleMusic);
		music.setOnAction(e -> {
			var data = net.veloclient.launcher.data.InterfacePrefs.get();
			data.titleMusic = music.isSelected();
			net.veloclient.launcher.data.InterfacePrefs.save(data);
		});
		net.veloclient.launcher.ui.SettingsUi.row(card, "Title screen music", "A calm Velo track on the title screen instead of Minecraft's menu music",
				"Follows the game's Music volume slider and fades out when you join a world.", music);
		javafx.scene.control.CheckBox guides = new javafx.scene.control.CheckBox();
		guides.setSelected(prefs.guides);
		guides.setOnAction(e -> {
			var data = net.veloclient.launcher.data.InterfacePrefs.get();
			data.guides = guides.isSelected();
			net.veloclient.launcher.data.InterfacePrefs.save(data);
		});
		net.veloclient.launcher.ui.SettingsUi.row(card, "First-start guide", "New profiles walk you through the main settings once",
				"Shows on a new profile's first title screen, with live previews - and can always be skipped. Off: no profile shows it.", guides);
		Button tour = new Button("Show me around");
		tour.getStyleClass().add("ghost-button");
		tour.setOnAction(e -> startLauncherTour(0));
		net.veloclient.launcher.ui.SettingsUi.row(card, "Launcher tour", "A quick look at what's where in the launcher", null, tour);
		return card;
	}

	/**
	 * First start with no profiles at all: creates a ready-to-play "Velo Client" profile on Minecraft 26.2 (with Velo Client and Fabric
	 * API installed), so a new player can press Play straight away. Only ever once - deleting every profile later doesn't bring it back.
	 */
	private boolean ensureDefaultProfile() {
		if (System.getProperty("velo.launcherTour") != null || System.getProperty("velo.launcherDemo") != null) {
			return false;
		}
		java.nio.file.Path marker = VeloPaths.config().resolve("default-profile-created");
		try {
			if (Files.exists(marker)) {
				return false;
			}
			if (InstanceStore.loadAll().isEmpty()) {
				Instance instance = InstanceStore.createNew("Velo Client", GameVersion.MC_26_2.id(), InstanceIcon.builtin(BuiltinIcons.DEFAULT));
				installModLoaderJars(instance);
				LauncherLog.info("Created the default profile on " + instance.mcVersion());
			}
			Files.createDirectories(marker.getParent());
			Files.writeString(marker, java.time.Instant.now().toString());
			return true;
		} catch (Exception e) {
			LauncherLog.warn("Couldn't create the default profile", e);
			return false;
		}
	}

	/** The short launcher tour (after getting started, or from Settings). {@code at}: first step (dev screenshots). */
	public void startLauncherTour(int at) {
		java.util.function.Function<String, java.util.function.Supplier<Node>> nav = id -> () -> navRail == null ? null : navRail.itemNode(id);
		Runnable home = () -> {
			if (!"home".equals(activePage)) {
				showHome();
			}
		};
		java.util.List<net.veloclient.launcher.ui.glass.LauncherTour.Step> steps = java.util.List.of(
				new net.veloclient.launcher.ui.glass.LauncherTour.Step("Welcome to Velo",
						"A quick look around - ten seconds a stop. Skip any time, Settings can show it again.", null, home),
				new net.veloclient.launcher.ui.glass.LauncherTour.Step("Play",
						"Starts your profile. The chips under it pick where you land: the title screen or straight onto a server.",
						() -> launchBar == null ? null : launchBar.playButton(), home),
				new net.veloclient.launcher.ui.glass.LauncherTour.Step("Profiles",
						"Your Minecraft versions, modpacks and mods. Velo keeps every profile fast and tuned.", nav.apply("library"), home),
				new net.veloclient.launcher.ui.glass.LauncherTour.Step("Locker",
						"Cloaks, wings, auras, emotes and your skin - everything you own, equipped with one click.", nav.apply("locker"), home),
				new net.veloclient.launcher.ui.glass.LauncherTour.Step("Store",
						"Cloaks, wings, auras, pets and emotes. Velo Coins come free from playing, daily rewards and quests.", nav.apply("store"), home),
				new net.veloclient.launcher.ui.glass.LauncherTour.Step("Friends & party",
						"Add friends, chat, and start a party - your party stands next to you on Home and joins your server with you.",
						nav.apply("friends"), home),
				new net.veloclient.launcher.ui.glass.LauncherTour.Step("Clips",
						"Your clips and screenshots from the game (F8 saves the last moments). Share them with a link.", nav.apply("clips"), home),
				new net.veloclient.launcher.ui.glass.LauncherTour.Step("Customize",
						"Velo+: backgrounds, colours and fonts for your title screen, pause menu and loading screen.", nav.apply("customize"), home),
				new net.veloclient.launcher.ui.glass.LauncherTour.Step("Settings",
						"Theme, memory, Java and everything else - and this tour again, if you ever want it.", nav.apply("settings"), home),
				new net.veloclient.launcher.ui.glass.LauncherTour.Step("Two little secrets",
						"On Home, hold B for emotes and press W, A, S or D for a small game. Have fun!", null, home));
		net.veloclient.launcher.ui.glass.LauncherTour.start(layers, steps, at);
	}

	private net.veloclient.launcher.ui.OnboardingView.Host onboardingHost() {
		return new net.veloclient.launcher.ui.OnboardingView.Host() {
			@Override
			public String accountName() {
				return session == null ? null : session.username();
			}

			@Override
			public void signIn(Runnable done) {
				SignInDialog.show(stage, MICROSOFT_CLIENT_ID, signedIn -> {
					onSignedIn(signedIn);
					done.run();
				}, error -> showPlaceholderAlert("Sign-in failed", error));
			}

			@Override
			public void finished() {
				// not right away (owner 2026-11-26): someone may still be importing from another launcher - the tour waits
				// for their first visit to Home after the setup (also after a restart, hence the marker)
				if (!net.veloclient.launcher.ui.glass.LauncherTour.done()) {
					try {
						Files.writeString(tourPendingMarker(), "");
					} catch (java.io.IOException ignored) {
						// no marker: no tour this time
					}
					if ("home".equals(activePage)) {
						maybeStartPendingTour();
					}
				}
			}

			@Override
			public void openImport() {
				showClientImport();
			}
		};
	}

	/** A friend's code entered during setup before signing in: redeemed once the Velo server session is up. */
	private void redeemPendingReferralSoon() {
		Executors.newVirtualThreadPerTaskExecutor().submit(() -> {
			for (int attempt = 0; attempt < 15 && !net.veloclient.launcher.social.StoreApi.connected(); attempt++) {
				try {
					Thread.sleep(2000);
				} catch (InterruptedException e) {
					return;
				}
			}
			String error = net.veloclient.launcher.social.StoreApi.redeemPendingReferral();
			if (error != null) {
				Platform.runLater(() -> net.veloclient.launcher.ui.Toasts.show(layers, "Friend's code: " + error));
			}
		});
	}

	/** Very first start: the setup card (sign in, bring your stuff over from other launchers it finds, a friend's code). */
	private void offerClientImport() {
		java.util.concurrent.CompletableFuture.supplyAsync(net.veloclient.launcher.data.ClientImport::detect,
				java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()).thenAccept(sources -> Platform.runLater(() -> {
					net.veloclient.launcher.ui.OnboardingView.show(layers, onboardingHost(), sources);
				})).exceptionally(e -> {
					LauncherLog.warn("Couldn't look for other launchers", e);
					return null;
				});
	}

	/** "Switch from another client": the step-by-step import page. */
	private void showClientImport() {
		currentPage = this::showClientImport;
		setActivePage("library");
		setContent(net.veloclient.launcher.ui.ClientImportView.build(this::showHome, this::installModLoaderJars, this::showInstanceDetail));
	}

	/** Top-right "+ New Profile" button on the home screen - was previously a grid tile on the old Profiles page. */
	private void createNewProfile() {
		InstanceEditDialog.show(stage, theme, "New Profile", "", null, InstanceIcon.builtin(BuiltinIcons.DEFAULT))
				.ifPresent(result -> {
					Instance instance = InstanceStore.createNew(
							result.name().isBlank() ? "New Profile" : result.name(), result.mcVersion(), result.icon());
					applyIconChoice(instance, result);
					installModLoaderJars(instance);
					// the new profile is the picked one: never-played profiles sit behind the played ones in the list (VELO-189)
					List<HomeLaunchTarget> targets = orderedLaunchTargetsForHome();
					homeProfileIndex = 0;
					for (int i = 0; i < targets.size(); i++) {
						if (targets.get(i).instance().id().equals(instance.id())) {
							homeProfileIndex = i;
							break;
						}
					}
					homeLaunchOverride = null;
					showHome();
				});
	}

	private void editInstance(Instance instance) {
		InstanceEditDialog.show(stage, theme, "Edit Profile", instance.name(), instance.mcVersion(), instance.icon())
				.ifPresent(result -> {
					Instance updated = new Instance(instance.id(),
							result.name().isBlank() ? instance.name() : result.name(),
							result.mcVersion(), result.icon(), instance.createdAtEpochMillis(),
							instance.ramMinMb(), instance.ramMaxMb(), instance.extraJvmArgs());
					InstanceStore.save(updated);
					applyIconChoice(updated, result);
					installModLoaderJars(updated);
					showHome();
				});
	}

	/**
	 * Installs velo-client's own jar (bundled, instant) plus the exact Fabric
	 * API build it needs (downloaded once per version, then cached - see
	 * {@link FabricApiInstaller}) into a profile's mods folder. Fabric API's
	 * download runs in the background so creating/editing a profile never
	 * blocks the UI on network access.
	 */
	private void installModLoaderJars(Instance instance) {
		GameVersion version = GameVersion.byId(instance.mcVersion());
		var modsDir = InstancePaths.modsDir(instance.id());
		GameJars.installInto(modsDir, version);
		Executors.newVirtualThreadPerTaskExecutor().submit(() -> {
			try {
				FabricApiInstaller.installInto(modsDir, version);
			} catch (Exception e) {
				Platform.runLater(() -> showPlaceholderAlert("Couldn't install Fabric API for " + instance.name(),
						e.getMessage() + "\n\nIt will be installed automatically the next time you press Play."));
			}
		});
	}

	private void applyIconChoice(Instance instance, InstanceEditDialog.Result result) {
		try {
			if (result.icon().kind() == InstanceIcon.Kind.CUSTOM && result.customIconSource() != null) {
				Files.copy(result.customIconSource(), InstancePaths.iconFile(instance.id()), StandardCopyOption.REPLACE_EXISTING);
			} else if (result.icon().kind() == InstanceIcon.Kind.BUILTIN) {
				Files.deleteIfExists(InstancePaths.iconFile(instance.id()));
			}
		} catch (IOException e) {
			showPlaceholderAlert("Couldn't save icon", e.getMessage());
		}
	}

	/** Prompts for a new name, then copies the profile's mods/config/packs (not its saves) into a fresh one - see {@link InstanceStore#duplicate}. */
	private void duplicateInstance(Instance instance) {
		TextInputDialog dialog = new TextInputDialog(instance.name() + " (Copy)");
		dialog.initOwner(stage);
		dialog.setTitle("Duplicate Profile");
		dialog.setHeaderText("Duplicate \"" + instance.name() + "\"");
		dialog.setContentText("New profile name:");
		DialogStyling.apply(dialog);
		dialog.showAndWait().map(String::strip).filter(name -> !name.isEmpty()).ifPresent(name -> {
			InstanceStore.duplicate(instance, name);
			showHome();
		});
	}

	/** Zips the profile's mods/config/resource packs/shader packs to a file the user picks - see {@link ProfileArchive#export}. */
	private void exportInstance(Instance instance) {
		FileChooser chooser = new FileChooser();
		chooser.setTitle("Export \"" + instance.name() + "\"");
		chooser.setInitialFileName(safeFileName(instance.name()) + ".zip");
		chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Velo profile archive (*.zip)", "*.zip"));
		java.io.File target = chooser.showSaveDialog(stage);
		if (target == null) {
			return;
		}
		Executors.newVirtualThreadPerTaskExecutor().submit(() -> {
			try {
				ProfileArchive.export(instance, target.toPath());
			} catch (IOException e) {
				Platform.runLater(() -> showPlaceholderAlert("Export failed", e.getMessage()));
			}
		});
	}

	private static String safeFileName(String name) {
		return name.replaceAll("[^a-zA-Z0-9._-]+", "-");
	}

	/**
	 * Imports a profile archive as a brand new profile - accepts either
	 * this launcher's own export (exact Minecraft version/RAM/JVM args
	 * restored) or a generic zip of jars from anywhere else (every {@code
	 * .jar} found becomes a mod, best-effort) - see {@link ProfileArchive#importFrom}.
	 * Fabric API and Velo Client's own jar are (re)installed afterward
	 * regardless, so an archive that never had them still ends up with a
	 * working profile.
	 */
	private void importInstance() {
		FileChooser chooser = new FileChooser();
		chooser.setTitle("Import Profile");
		chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Profile/mods archive (*.zip)", "*.zip"));
		java.io.File source = chooser.showOpenDialog(stage);
		if (source == null) {
			return;
		}
		String defaultName = source.getName().replaceFirst("(?i)\\.zip$", "");
		TextInputDialog dialog = new TextInputDialog(defaultName.isBlank() ? "Imported Profile" : defaultName);
		dialog.initOwner(stage);
		dialog.setTitle("Import Profile");
		dialog.setHeaderText("Name this imported profile");
		dialog.setContentText("Profile name:");
		DialogStyling.apply(dialog);
		dialog.showAndWait().map(String::strip).filter(name -> !name.isEmpty()).ifPresent(name ->
				Executors.newVirtualThreadPerTaskExecutor().submit(() -> {
					try {
						GameVersion[] versions = GameVersion.values();
						String fallbackVersion = versions[versions.length - 1].id();
						Instance imported = ProfileArchive.importFrom(source.toPath(), name, fallbackVersion);
						Platform.runLater(() -> {
							try {
								installModLoaderJars(imported);
							} catch (IllegalArgumentException e) {
								// The archive named a Minecraft version this launcher doesn't
								// support - the profile itself still imported fine (mods/config
								// already extracted), just without velo-client/Fabric API
								// auto-installed; editing its version in "Edit" will retry that.
								showPlaceholderAlert("Imported with a warning",
										"\"" + imported.mcVersion() + "\" isn't a supported Minecraft version, so "
												+ "Velo Client/Fabric API weren't installed automatically. Edit the "
												+ "profile to set a supported version and they'll install then.");
							}
							showHome();
						});
					} catch (IOException e) {
						Platform.runLater(() -> showPlaceholderAlert("Import failed", e.getMessage()));
					}
				}));
	}

	private void confirmDeleteInstance(Instance instance) {
		Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
		alert.initOwner(stage);
		alert.setTitle("Delete Profile");
		alert.setHeaderText("Delete \"" + instance.name() + "\"?");
		alert.setContentText("This deletes its mods, saves, and config. This can't be undone.");
		DialogStyling.apply(alert);
		alert.showAndWait().filter(button -> button == ButtonType.OK).ifPresent(button -> {
			InstanceStore.delete(instance);
			homeProfileIndex = 0;
			showHome();
		});
	}

	private Node renderInstanceIcon(Instance instance, double size) {
		if (instance.icon().kind() == InstanceIcon.Kind.CUSTOM) {
			var iconFile = InstancePaths.iconFile(instance.id());
			if (Files.exists(iconFile)) {
				ImageView view = new ImageView(net.veloclient.launcher.ui.UiImages.file(iconFile, size, size));
				StackPane wrapper = new StackPane(view);
				wrapper.setPrefSize(size, size);
				wrapper.getStyleClass().add("instance-icon-custom");
				return wrapper;
			}
		}
		return BuiltinIcons.render(instance.icon().kind() == InstanceIcon.Kind.BUILTIN ? instance.icon().value() : BuiltinIcons.DEFAULT,
				size, accentColor(), accentColor().deriveColor(0, 1, 0.7, 1));
	}

	/** The sidebar's Running/Quick Launch icon: the target server's own favicon for a server launch (matching My Servers), the profile's own icon for a plain launch. */
	private Node buildSidebarIcon(Instance instance, String serverAddress, double size) {
		if (serverAddress == null) {
			return renderInstanceIcon(instance, size);
		}
		StackPane holder = new StackPane();
		holder.setPrefSize(size, size);
		holder.setMinSize(size, size);
		holder.getStyleClass().add("instance-icon-custom");
		ImageView view = new ImageView();
		view.setFitWidth(size);
		view.setFitHeight(size);
		view.setPreserveRatio(true);
		holder.getChildren().add(view);

		Optional<SavedServer> saved = SavedServerStore.loadAll().stream().filter(s -> s.address().equals(serverAddress)).findFirst();
		String host = saved.map(SavedServer::host).orElseGet(() -> parseHost(serverAddress));
		int port = saved.map(SavedServer::port).orElseGet(() -> parsePort(serverAddress));
		ServerFaviconCache.loadInto(view, host, port, fallbackServerIcon());
		return holder;
	}

	private static String parseHost(String address) {
		int colon = address.lastIndexOf(':');
		return colon > 0 ? address.substring(0, colon) : address;
	}

	private static int parsePort(String address) {
		int colon = address.lastIndexOf(':');
		if (colon <= 0) {
			return 25565;
		}
		try {
			return Integer.parseInt(address.substring(colon + 1));
		} catch (NumberFormatException e) {
			return 25565;
		}
	}

	// --launch: the profile by id, else by name (case-insensitive); waits up to a minute for the sign-in to be ready.
	private void launchFromCommandLine(String request) {
		int tab = request.indexOf('\t');
		String key = (tab < 0 ? request : request.substring(0, tab)).strip();
		List<String> flags = tab < 0 ? List.of() : List.of(request.substring(tab + 1).strip().split("\\s+"));
		boolean ai = flags.contains("--ai") || flags.contains("--hidden");
		int aiPort = 0;
		int portAt = flags.indexOf("--ai-port");
		if (portAt >= 0 && portAt + 1 < flags.size()) {
			try {
				aiPort = Integer.parseInt(flags.get(portAt + 1));
				ai = true;
			} catch (NumberFormatException ignored) {
				// keep 0 = first free
			}
		}
		boolean hidden = flags.contains("--hidden") || (!flags.contains("--visible") && net.veloclient.launcher.data.LauncherSettings.get().aiHidden);
		if (ai && !net.veloclient.launcher.data.LauncherSettings.get().aiAccess) {
			LauncherLog.warn("--launch " + key + " --ai: AI launches are off (launcher Settings > AI Access)", null);
			Platform.runLater(() -> net.veloclient.launcher.ui.Toasts.show(content, "info", "#f7c04a",
					"An AI tried to start " + key + " - turn on Settings > AI Access to allow it"));
			return;
		}
		boolean aiLaunch = ai;
		int port = aiPort;
		Thread.ofVirtual().name("velo-cli-launch").start(() -> {
			for (int i = 0; i < 120 && session == null; i++) {
				try {
					Thread.sleep(500);
				} catch (InterruptedException e) {
					return;
				}
			}
			Instance found = null;
			for (Instance inst : InstanceStore.loadAll()) {
				if (inst.id().equalsIgnoreCase(key)) {
					found = inst;
					break;
				}
				if (found == null && inst.name() != null && inst.name().equalsIgnoreCase(key)) {
					found = inst;
				}
			}
			Instance target = found;
			if (target == null || session == null) {
				LauncherLog.warn("--launch " + key + ": " + (target == null ? "no profile with that id or name" : "not signed in"), null);
				return;
			}
			LauncherLog.info("--launch: starting " + target.name() + (aiLaunch ? " for an AI" + (hidden ? " (hidden)" : "") : ""));
			if (aiLaunch) {
				GameLauncher.queueAiLaunch(target.id(), new GameLauncher.AiLaunch(hidden, port));
			}
			Platform.runLater(() -> launchWithProgress(target, null, launchBar.playButton(), launchBar.progress(), launchBar.statusLabel()));
		});
	}

	private void launchInstance(Instance instance, Button playButton, ProgressBar progressBar, Label statusLabel) {
		launchWithProgress(instance, null, playButton, progressBar, statusLabel);
	}

	/** @param quickPlayTarget nullable "host:port" - when present, launches straight into that server (My Servers' Connect). */
	/**
	 * Profiles between a Play click and their game process being up. A second click meanwhile (some Play buttons, like the
	 * home page's, aren't the one that gets disabled; double-clicks; impatient spam) started the game again and again -
	 * players reported dozens of copies opening. Now it only says it's on its way.
	 */
	private final java.util.Set<String> starting = java.util.concurrent.ConcurrentHashMap.newKeySet();
	private final java.util.Map<String, Long> startingSince = new java.util.concurrent.ConcurrentHashMap<>();

	private void launchWithProgress(Instance instance, String quickPlayTarget, Button triggerButton, ProgressBar progressBar, Label statusLabel) {
		// a start that never finished (sign-in closed, a dialog dismissed oddly) mustn't block Play for good
		Long since = startingSince.get(instance.id());
		if (since != null && System.currentTimeMillis() - since > 60_000) {
			LauncherLog.info("[play] " + instance.name() + ": an old start never finished (" + (System.currentTimeMillis() - since) / 1000 + " s) - starting again");
			starting.remove(instance.id());
		}
		if (!starting.add(instance.id())) {
			LauncherLog.info("[play] " + instance.name() + ": already starting - click ignored");
			net.veloclient.launcher.ui.Toasts.show(content, "info", "#5aa9ff", instance.name() + " is already starting...");
			return;
		}
		LauncherLog.info("[play] " + instance.name() + " (" + instance.mcVersion() + ")" + (quickPlayTarget != null ? " -> " + quickPlayTarget : "")
				+ ", " + RunningInstanceManager.running().size() + " game(s) running");
		startingSince.put(instance.id(), System.currentTimeMillis());
		disposeHomeArcade();
		net.veloclient.launcher.ui.Toasts.show(content, "info", "#3ddc97", "Starting " + instance.name() + "...");
		net.veloclient.launcher.ui.UiSounds.launch();
		if (requiredUpdate != null && availableUpdate != null) {
			starting.remove(instance.id());
			net.veloclient.launcher.ui.UpdateDialog.show(stage, availableUpdate, java.util.Objects.requireNonNullElse(requiredUpdate.message(), ""));
			return;
		}
		// Party leader with "launch together": everyone else's launcher follows.
		var partyNow = net.veloclient.launcher.social.LauncherSocial.party();
		if (partyNow != null && net.veloclient.launcher.social.LauncherSocial.isPartyLeader()
				&& net.veloclient.launcher.data.LauncherSettings.get().partyLaunchTogether && partyNow.getAsJsonArray("members").size() > 1) {
			net.veloclient.launcher.social.LauncherSocial.partyLaunch(quickPlayTarget, instance.mcVersion());
		}
		lastQuickPlay.put(instance.id(), java.util.Optional.ofNullable(quickPlayTarget));
		// The checks below read every mod file (the Doctor scans nested jars too) and copy jars: on a big modpack and a
		// slow disk that's seconds. They used to run right here on the UI thread - the launcher froze after Play.
		// Now they run in the background with "Checking your mods..." on the bar, and only the dialogs come back here.
		triggerButton.setDisable(true);
		statusLabel.setText("Checking your mods...");
		statusLabel.setVisible(true);
		statusLabel.setManaged(true);
		boolean tour = System.getProperty("velo.launcherTour") != null;
		Thread.ofVirtual().name("velo-prelaunch").start(() -> {
			java.util.List<net.veloclient.launcher.launch.SystemHealth.Finding> warnings = java.util.List.of();
			net.veloclient.launcher.doctor.Diagnosis diagnosis = null;
			if (!tour) {
				// Quick system check (memory, swap, disk, other games running) - only real problems interrupt.
				try {
					warnings = net.veloclient.launcher.launch.SystemHealth.warnings(net.veloclient.launcher.launch.SystemHealth.check(instance));
				} catch (RuntimeException e) {
					LauncherLog.warn("System check failed - launching anyway", e);
				}
			}
			// Refreshes velo-client's own jar from whatever is bundled in THIS running launcher build before every launch -
			// otherwise a profile created under an older launcher would keep its older velo-client jar forever.
			try {
				java.nio.file.Path modsDir = InstancePaths.modsDir(instance.id());
				GameVersion gameVersion = GameVersion.byId(instance.mcVersion());
				// Instant Play: a hidden game waiting for this profile is only ended when its jars really are about to be
				// replaced - ending it here always made Play start the game the slow way every time.
				if (!GameJars.isCurrent(modsDir, gameVersion)) {
					net.veloclient.launcher.launch.InstantPlay.release(instance.id());
				}
				GameJars.installInto(modsDir, gameVersion);
			} catch (RuntimeException e) {
				LauncherLog.warn("Couldn't refresh the Velo jars - launching anyway", e);
			}
			if (!tour) {
				// Velo Doctor: something that would crash the game is offered a fix first - "Fix all & play" starts right after.
				try {
					diagnosis = net.veloclient.launcher.doctor.Doctor.check(instance);
				} catch (RuntimeException e) {
					LauncherLog.warn("Doctor check failed - launching anyway", e);
				}
			}
			java.util.List<net.veloclient.launcher.launch.SystemHealth.Finding> finalWarnings = warnings;
			net.veloclient.launcher.doctor.Diagnosis finalDiagnosis = diagnosis;
			Platform.runLater(() -> {
				triggerButton.setDisable(false);
				statusLabel.setVisible(false);
				statusLabel.setManaged(false);
				if (!finalWarnings.isEmpty() && !net.veloclient.launcher.ui.SystemCheckDialog.confirmLaunch(stage, finalWarnings)) {
					LauncherLog.info("[play] " + instance.name() + ": system check dialog cancelled");
					starting.remove(instance.id());
					return;
				}
				if (finalDiagnosis != null && finalDiagnosis.issues().stream().anyMatch(i -> i.severity() == net.veloclient.launcher.doctor.Diagnosis.Severity.CRASH)
						&& !net.veloclient.launcher.ui.DoctorDialog.confirmLaunch(stage, instance, finalDiagnosis)) {
					LauncherLog.info("[play] " + instance.name() + ": Doctor dialog cancelled");
					starting.remove(instance.id());
					return;
				}
				continueLaunch(instance, quickPlayTarget, triggerButton, progressBar, statusLabel);
			});
		});
	}

	/** The part of a launch after the checks (back on the UI thread): server rules, sign-in, then starting the game. */
	private void continueLaunch(Instance instance, String quickPlayTarget, Button triggerButton, ProgressBar progressBar, Label statusLabel) {
		// Known server with mod rules (owner panel): a heads-up about mods it doesn't allow - never a block.
		if (quickPlayTarget != null && System.getProperty("velo.launcherTour") == null) {
			var rules = net.veloclient.launcher.data.ServerProfiles.forAddress(quickPlayTarget);
			if (rules != null && !net.veloclient.launcher.data.ServerProfiles.hidden(rules.id())) {
				var check = net.veloclient.launcher.data.ServerProfiles.check(instance, rules);
				if (!check.clean() && !net.veloclient.launcher.ui.ServerRulesDialog.confirm(stage, check)) {
					starting.remove(instance.id());
					return;
				}
			}
		}
		// Waiting for a sign-in isn't "starting": a sign-in window closed without signing in never called back, and
		// Play then only said "already starting..." for minutes (owner 2026-11-24: "Play sometimes doesn't start again").
		starting.remove(instance.id());
		LauncherLog.info("[play] " + instance.name() + ": checks done, " + (session == null ? "asking to sign in" : "signed in"));
		requireSignedIn(activeSession -> {
			if (!starting.add(instance.id())) {
				LauncherLog.info("[play] " + instance.name() + ": another start of this profile is already running");
				return;
			}
			startingSince.put(instance.id(), System.currentTimeMillis());
			triggerButton.setDisable(true);
			progressBar.setProgress(0);
			progressBar.setVisible(true);
			progressBar.setManaged(true);
			statusLabel.setVisible(true);
			statusLabel.setManaged(true);
			statusLabel.setText("Starting...");

			LaunchProgressListener listener = new LaunchProgressListener() {
				private volatile String phase = "Starting...";
				private volatile long phaseStart = System.nanoTime();
				private volatile long lastShown;
				private volatile boolean fractionQueued;
				private volatile double fraction;

				@Override
				public void onPhase(String phase) {
					this.phase = phase;
					this.phaseStart = System.nanoTime();
					Platform.runLater(() -> {
						statusLabel.setText(phase);
						progressBar.setProgress(0);
					});
				}

				@Override
				public void onProgress(double fraction) {
					// Thousands of small files call this: one UI update per frame at most.
					this.fraction = fraction;
					if (!fractionQueued) {
						fractionQueued = true;
						Platform.runLater(() -> {
							fractionQueued = false;
							progressBar.setProgress(this.fraction);
						});
					}
				}

				@Override
				public void onBytes(long done, long total) {
					long now = System.nanoTime();
					if (now - lastShown < 250_000_000L && done < total) {
						return;
					}
					lastShown = now;
					double seconds = Math.max(0.001, (now - phaseStart) / 1e9);
					double speed = done / seconds;
					String text = phase.replaceAll("\\.\\.\\.$", "") + "  ·  " + mb(done) + " / " + mb(total) + " MB";
					if (seconds > 1.5 && speed > 1024) {
						text += "  ·  " + String.format(java.util.Locale.ROOT, "%.1f MB/s", speed / (1024 * 1024));
						long left = (long) ((total - done) / speed);
						if (left > 0 && done < total) {
							text += "  ·  " + (left >= 60 ? left / 60 + " min " + left % 60 + " s" : left + " s") + " left";
						}
					}
					String shown = text;
					Platform.runLater(() -> statusLabel.setText(shown));
				}

				private String mb(long bytes) {
					return bytes >= 100L * 1024 * 1024 ? String.valueOf(bytes / (1024 * 1024))
							: String.format(java.util.Locale.ROOT, "%.1f", bytes / (1024.0 * 1024));
				}
			};

			long startedAt = System.currentTimeMillis();
			Executors.newVirtualThreadPerTaskExecutor().submit(() -> {
				try {
					GameLauncher.LaunchResult result = GameLauncher.launch(instance, activeSession, listener, quickPlayTarget);
					RunningInstanceManager.RunningInstance running =
							RunningInstanceManager.register(instance, result.process(), result.logFile(), quickPlayTarget);
					starting.remove(instance.id());
					QuickLaunchStore.recordLaunch(instance.id(), quickPlayTarget);
					Platform.runLater(() -> {
						// Re-enable right away (not "not until it exits") -
						// multi-instancing means this exact button may need
						// pressing again for another concurrent copy of the
						// same profile while this one is still running; the
						// sidebar's "Running" section is now the source of
						// truth for what's actually up.
						triggerButton.setDisable(false);
						progressBar.setVisible(false);
						progressBar.setManaged(false);
						statusLabel.setVisible(false);
						statusLabel.setManaged(false);
						refreshLaunchBar();
						if (net.veloclient.launcher.data.LauncherSettings.get().minimizeOnLaunch) {
							minimizeWhenGameWindowOpens(result);
						}
					});
					if (AppVersion.DEV) {
						// tester build: count the launch for the owner's tester overview
						com.google.gson.JsonObject launchEvent = net.veloclient.launcher.social.TesterApi.eventOf("launch", AppVersion.VERSION);
						launchEvent.addProperty("mc", instance.mcVersion());
						net.veloclient.launcher.social.TesterApi.event(launchEvent);
					}
					LauncherLog.info("[play] " + instance.name() + ": game process " + result.process().pid() + " started");
					int exitCode = result.process().waitFor();
					LauncherLog.info("[play] " + instance.name() + ": game exited with " + exitCode + " after "
							+ (System.currentTimeMillis() - startedAt) / 1000 + " s");
					if (AppVersion.DEV) {
						// ...and how long they played, with the Velo modules that were on (matched to the "what to test" items)
						com.google.gson.JsonObject session = net.veloclient.launcher.social.TesterApi.eventOf("session", AppVersion.VERSION);
						session.addProperty("minutes", (System.currentTimeMillis() - startedAt) / 60000.0);
						com.google.gson.JsonArray modules = net.veloclient.launcher.ui.BugReportDialog.activeModules(
								net.veloclient.launcher.instance.InstancePaths.gameDir(instance.id()));
						if (modules != null) {
							session.add("modules", modules);
						}
						net.veloclient.launcher.social.TesterApi.event(session);
					}
					Platform.runLater(this::checkAccountSkin);
					// The game closed: bring the launcher back (it was minimized on launch) - unless another game still runs.
					Platform.runLater(() -> {
						if (net.veloclient.launcher.data.LauncherSettings.get().minimizeOnLaunch && RunningInstanceManager.running().isEmpty()) {
							stage.setIconified(false);
							stage.show();
							stage.toFront();
							stage.requestFocus();
						}
					});
					{
						// The Doctor learns from every run: fixes that helped, crashes that came back, fixes players found.
						try {
							String[] texts = exitCode != 0 ? net.veloclient.launcher.ui.CrashReportDialog.texts(instance, startedAt, result.logFile()) : new String[2];
							net.veloclient.launcher.doctor.Doctor.onGameExit(instance, exitCode, System.currentTimeMillis() - startedAt, running.wasStopped(),
									texts[0], texts[1]);
						} catch (RuntimeException e) {
							LauncherLog.warn("Doctor exit check failed", e);
						}
					}
					// A non-zero exit after a deliberate Stop is expected
					// (destroy()'d processes don't exit 0) - not a crash.
					if (exitCode != 0 && !running.wasStopped()) {
						Platform.runLater(() -> net.veloclient.launcher.ui.CrashReportDialog.show(stage, instance, exitCode, startedAt, result.logFile()));
					}
				} catch (Throwable e) {
					// Throwable, not Exception: an OutOfMemoryError / missing class used to skip this and leave Play pressed for good.
					starting.remove(instance.id());
					LauncherLog.warn("Launch of " + instance.name() + " failed", e);
					var why = net.veloclient.launcher.launch.LaunchErrors.explain(e);
					Platform.runLater(() -> {
						triggerButton.setDisable(false);
						progressBar.setVisible(false);
						progressBar.setManaged(false);
						statusLabel.setVisible(false);
						statusLabel.setManaged(false);
						ErrorDialog.show(stage, why.ours() ? "Couldn't launch " + instance.name() : why.title(), why.message(), stackTraceOf(e), null);
					});
				}
			});
		});
	}

	private static String stackTraceOf(Throwable t) {
		java.io.StringWriter sw = new java.io.StringWriter();
		t.printStackTrace(new java.io.PrintWriter(sw));
		return sw.toString();
	}

	/** Runs {@code action} with a signed-in, non-expired session - signing in (or refreshing) first if needed. */
	private void requireSignedIn(Consumer<MinecraftSession> action) {
		// hours of validity, not seconds: the game uses this token for every server join of the session
		if (session != null && !session.tooShortForGame()) {
			action.accept(session);
			return;
		}
		if (session != null) {
			Executors.newVirtualThreadPerTaskExecutor().submit(() -> {
				try {
					var auth = new MicrosoftAuth(MICROSOFT_CLIENT_ID);
					MinecraftSession refreshed = auth.signInWithRefreshToken(session.microsoftRefreshToken());
					Connectivity.reportSuccess();
					Platform.runLater(() -> {
						onSignedIn(refreshed);
						action.accept(refreshed);
					});
				} catch (Exception e) {
					LauncherLog.warn("Sign-in refresh before launch failed", e);
					if (!Connectivity.accountDead(e)) {
						// No internet: the sign-in wasn't rejected, it just couldn't be checked. Keep the account and start
						// anyway - singleplayer and LAN work, servers need the connection back.
						Connectivity.reportFailure(e);
						Platform.runLater(() -> {
							net.veloclient.launcher.ui.Toasts.show(content, "info", "#f7c04a", Connectivity.offline() ? "Offline - starting with your saved account (singleplayer & LAN)"
									: "Microsoft sign-in is down right now - starting with your saved account");
							action.accept(session);
						});
						return;
					}
					// Only this account's refresh token is dead - drop just
					// that one and fall back to another saved account if one
					// exists, same as a manual sign-out.
					Platform.runLater(() -> {
						Optional<MinecraftSession> next = AuthSession.remove(session.uuid());
						session = next.orElse(null);
						net.veloclient.launcher.social.LauncherSocial.setSession(session);
						if (session != null) {
							// Re-enter rather than using it directly - the
							// fallback account's own cached token may also
							// be expired and need its own refresh first.
							requireSignedIn(action);
						} else {
							beginSignIn();
						}
					});
				}
			});
			return;
		}
		SignInDialog.show(stage, MICROSOFT_CLIENT_ID, newSession -> {
			onSignedIn(newSession);
			action.accept(newSession);
		}, error -> showPlaceholderAlert("Sign-in failed", error));
	}

	// ---- Settings ----

	private net.veloclient.launcher.party.PartyController partyController;

	/** The profile selected on Home (or the first one), for party sharing / syncing / launching. */
	private Instance currentProfile() {
		if (homeCurrentTarget != null) {
			return InstanceStore.loadAll().stream().filter(i -> i.id().equals(homeCurrentTarget.instance().id())).findFirst()
					.orElse(homeCurrentTarget.instance());
		}
		List<Instance> all = InstanceStore.loadAll();
		return all.isEmpty() ? null : all.get(0);
	}

	/** Friends page tab: null = pick automatically (Party while you're in one). */
	private Boolean friendsTabParty;

	private void showParty() {
		friendsTabParty = true;
		showFriends();
		setActivePage("friends");
	}

	/** Party changes show up in the launch bar's friends line and (on Home) the party pill. */
	private void refreshPartyStrip() {
		refreshLaunchBarSocial();
		// (no Home rebuild: the party lobby and the party chat follow the party themselves)
	}

	// ---- Library: every profile as a tile ----

	/** Library sort: 0 = recently played, 1 = name, 2 = newest. */
	private int librarySort = 0;
	/** Library filter: null = all, else a Minecraft version. */
	private String libraryFilter;
	private String librarySearch = "";

	private void showLibrary() {
		currentPage = this::showLibrary;
		setActivePage("library");
		List<Instance> all = new java.util.ArrayList<>(InstanceStore.loadAll());
		java.util.Map<String, Long> lastPlayed = new java.util.HashMap<>();
		for (QuickLaunchStore.Entry entry : QuickLaunchStore.loadAll()) {
			lastPlayed.merge(entry.instanceId(), entry.lastLaunchedEpochMillis(), Math::max);
		}
		all.sort(Comparator.comparingLong((Instance i) -> lastPlayed.getOrDefault(i.id(), 0L))
				.thenComparingLong(Instance::createdAtEpochMillis).reversed());

		// 2026-11-25 glass Profiles: one header row, the profiles as cards (icon, one status line, Play + Manage), then
		// "Start from a modpack" and "Bring your setup" side by side.
		Label title = new Label("Profiles");
		title.getStyleClass().add("page-title");
		Region spacer = new Region();
		HBox.setHgrow(spacer, Priority.ALWAYS);
		TextField search = new TextField(librarySearch);
		search.setPromptText("Search profiles");
		search.getStyleClass().add("topbar-search-field");
		search.setPrefWidth(220);
		MenuButton importButton = new MenuButton("Import");
		importButton.setGraphic(net.veloclient.launcher.ui.Icons.icon("download", 15, Color.web("#E4E4E8")));
		importButton.getStyleClass().add("glass-button");
		MenuItem fromCode = new MenuItem("From a profile code (VELO-...)");
		fromCode.setOnAction(e -> net.veloclient.launcher.ui.ProfileCodeDialog.showJoin(stage, this::showInstanceDetail));
		MenuItem fromClient = new MenuItem("From another client (Lunar, Modrinth...)");
		fromClient.setOnAction(e -> showClientImport());
		MenuItem fromZip = new MenuItem("From a profile .zip");
		fromZip.setOnAction(e -> importInstance());
		importButton.getItems().addAll(fromCode, fromClient, fromZip);
		Button create = new Button("New profile");
		create.setGraphic(net.veloclient.launcher.ui.Icons.icon("plus", 15, Color.WHITE, 2.4));
		create.getStyleClass().add("accent-pill");
		create.setOnAction(e -> createNewProfile());
		HBox header = new HBox(10, title, spacer, search, importButton, create);
		header.setAlignment(Pos.CENTER_LEFT);

		javafx.scene.layout.GridPane grid = new javafx.scene.layout.GridPane();
		grid.setHgap(14);
		grid.setVgap(14);
		java.util.List<Node> cards = new java.util.ArrayList<>();
		for (Instance instance : all) {
			Node card = profileCard(instance, lastPlayed.get(instance.id()));
			card.setUserData(instance.name().toLowerCase(java.util.Locale.ROOT) + " " + instance.mcVersion());
			cards.add(card);
		}
		Runnable layoutGrid = () -> {
			String query = librarySearch == null ? "" : librarySearch.toLowerCase(java.util.Locale.ROOT).strip();
			grid.getChildren().clear();
			grid.getColumnConstraints().clear();
			int columns = Math.max(2, Math.min(4, (int) ((Math.max(600, grid.getWidth()) + 14) / 270)));
			for (int c = 0; c < columns; c++) {
				javafx.scene.layout.ColumnConstraints constraint = new javafx.scene.layout.ColumnConstraints();
				constraint.setPercentWidth(100.0 / columns);
				grid.getColumnConstraints().add(constraint);
			}
			int i = 0;
			for (Node card : cards) {
				if (!query.isEmpty() && card.getUserData() instanceof String key && !key.contains(query)) {
					continue;
				}
				grid.add(card, i % columns, i / columns);
				i++;
			}
		};
		search.textProperty().addListener((o, x, t) -> {
			librarySearch = t;
			layoutGrid.run();
		});
		int[] lastColumns = {0};
		grid.widthProperty().addListener((o, a, w) -> {
			int columns = Math.max(2, Math.min(4, (int) ((w.doubleValue() + 14) / 270)));
			if (columns != lastColumns[0]) {
				lastColumns[0] = columns;
				layoutGrid.run();
			}
		});
		layoutGrid.run();

		VBox modpacks = net.veloclient.launcher.ui.glass.ProfilesPanels.modpacks(this::installModpackProfile);
		VBox imports = net.veloclient.launcher.ui.glass.ProfilesPanels.imports(this::showClientImport);
		HBox lower = new HBox(14, modpacks, imports);
		HBox.setHgrow(modpacks, Priority.ALWAYS);
		imports.setMinWidth(340);
		imports.setPrefWidth(380);
		imports.setMaxWidth(400);

		VBox page = new VBox(18, header, grid, lower);
		page.getStyleClass().add("page");
		page.setPadding(new Insets(0, 4, 12, 0));
		ScrollPane scroll = new ScrollPane(page);
		scroll.setFitToWidth(true);
		scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
		setContent(scroll);
	}

	/** One profile on the Profiles page: its icon, name and version, one status line, Play and Manage. */
	private Node profileCard(Instance instance, Long lastPlayedMillis) {
		Node icon = renderInstanceIcon(instance, 48);
		Label name = new Label(instance.name());
		name.getStyleClass().add("profile-card-name");
		name.setMinWidth(0);
		long mods = modCount(instance);
		Label meta = new Label(instance.mcVersion() + " · " + (mods == 1 ? "1 mod" : mods + " mods"));
		meta.getStyleClass().add("profile-card-meta");
		VBox text = new VBox(3, name, meta);
		text.setMinWidth(0);
		HBox top = new HBox(12, icon, text);
		top.setAlignment(Pos.CENTER_LEFT);

		long running = RunningInstanceManager.countRunning(instance.id());
		Region dot = new Region();
		dot.getStyleClass().add("profile-card-dot");
		Label status = new Label(running > 0 ? running + " running" : lastPlayedMillis != null ? "Played " + relativeTime(lastPlayedMillis) : "Not played yet");
		status.getStyleClass().add("profile-card-status");
		if (running > 0) {
			status.getStyleClass().add("profile-card-status-run");
			dot.getStyleClass().add("profile-card-dot-run");
		}
		HBox statusLine = new HBox(7, dot, status);
		statusLine.setAlignment(Pos.CENTER_LEFT);
		statusLine.setMinHeight(16);
		// the Doctor's cached check: one line in amber when something needs fixing (checked off the UI thread)
		if (running == 0) {
			Thread.ofVirtual().start(() -> {
				try {
					var diagnosis = net.veloclient.launcher.doctor.Doctor.check(instance);
					int serious = diagnosis == null ? 0 : (int) diagnosis.issues().stream().filter(i -> i.severity() != net.veloclient.launcher.doctor.Diagnosis.Severity.TIP).count();
					if (serious > 0) {
						Platform.runLater(() -> {
							status.setText(serious == 1 ? "1 thing to fix" : serious + " things to fix");
							status.getStyleClass().add("profile-card-status-fix");
							dot.getStyleClass().add("profile-card-dot-fix");
						});
					}
				} catch (RuntimeException ignored) {
					// no check: the plain line stays
				}
			});
		}

		Button play = new Button("Play");
		play.setGraphic(net.veloclient.launcher.ui.Icons.icon("play", 12, Color.WHITE));
		play.getStyleClass().add("profile-card-play");
		play.setMaxWidth(Double.MAX_VALUE);
		HBox.setHgrow(play, Priority.ALWAYS);
		play.setOnAction(e -> {
			e.consume();
			focusLaunchTarget(instance);
			homeLaunchOverride = null;
			showHome();
			playCurrent(launchBar.playButton(), launchBar.progress(), launchBar.statusLabel());
		});
		Button manage = new Button("Manage");
		manage.getStyleClass().add("profile-card-manage");
		manage.setOnAction(e -> {
			e.consume();
			showInstanceDetail(instance);
		});
		HBox actions = new HBox(8, play, manage);

		VBox card = new VBox(14, top, statusLine, actions);
		card.getStyleClass().add("profile-card");
		card.setPadding(new Insets(16));
		card.setMinWidth(0);
		net.veloclient.launcher.ui.glass.Glass.install(card, 22);
		card.setOnMouseClicked(e -> {
			if (e.getButton() == javafx.scene.input.MouseButton.PRIMARY && e.getClickCount() == 1) {
				showInstanceDetail(instance);
			}
		});
		ContextMenu menu = new ContextMenu();
		menu.getItems().addAll(profileMenuItems(instance));
		card.setOnContextMenuRequested(e -> menu.show(card, e.getScreenX(), e.getScreenY()));
		return card;
	}

	/** "Start from a modpack": a new profile on the pack's newest game version Velo supports, then the pack on top. */
	private void installModpackProfile(net.veloclient.launcher.modrinth.ModrinthClient.SearchHit hit) {
		net.veloclient.launcher.ui.Toasts.show(content, "info", "#5aa9ff", "Getting " + hit.title() + "...");
		java.util.List<String> supported = java.util.Arrays.stream(GameVersion.values()).map(GameVersion::id).toList();
		CompletableFuture.supplyAsync(() -> {
			try {
				for (var version : net.veloclient.launcher.modrinth.ModrinthClient.versions(hit.projectId(), null, "modpack")) {
					if (version.loaders() != null && !version.loaders().contains("fabric")) {
						continue;
					}
					for (String game : supported) {
						if (version.gameVersions() != null && version.gameVersions().contains(game)) {
							return new Object[] {version, game};
						}
					}
				}
			} catch (java.io.IOException e) {
				return new Object[] {e};
			}
			return null;
		}, Executors.newVirtualThreadPerTaskExecutor()).thenAccept(found -> Platform.runLater(() -> {
			if (found == null) {
				showPlaceholderAlert("Not available", hit.title() + " has no Fabric version for a Minecraft version Velo runs.");
				return;
			}
			if (found[0] instanceof Exception error) {
				showPlaceholderAlert("Couldn't reach Modrinth", error.getMessage());
				return;
			}
			var version = (net.veloclient.launcher.modrinth.ModrinthClient.ProjectVersion) found[0];
			Instance instance = InstanceStore.createNew(hit.title(), (String) found[1], InstanceIcon.builtin(BuiltinIcons.DEFAULT));
			installModLoaderJars(instance);
			net.veloclient.launcher.ui.Toasts.show(content, "info", "#5aa9ff", "Installing " + hit.title() + "...");
			CompletableFuture.runAsync(() -> {
				try {
					net.veloclient.launcher.modpack.ModpackInstaller.apply(instance.id(), version, fraction -> {
					});
					Platform.runLater(() -> {
						net.veloclient.launcher.ui.Toasts.show(content, "check", "#3ddc97", hit.title() + " is ready");
						showInstanceDetail(InstanceStore.loadAll().stream().filter(i -> i.id().equals(instance.id())).findFirst().orElse(instance));
					});
				} catch (Exception e) {
					Platform.runLater(() -> showPlaceholderAlert("Couldn't install " + hit.title(), e.getMessage()));
				}
			}, Executors.newVirtualThreadPerTaskExecutor());
		}));
	}

	private Button filterChip(String text, boolean active, Runnable action) {
		Button chip = new Button(text);
		chip.getStyleClass().setAll("button", "fchip");
		if (active) {
			chip.getStyleClass().add("fchip-active");
		}
		chip.setOnAction(e -> action.run());
		return chip;
	}

	/** The colour an icon tints its tile with - a snapshot of the icon, so it's remembered per icon (and its file's date). */
	private final java.util.Map<String, Color> iconTints = new java.util.HashMap<>();

	private Color iconTint(Instance instance) {
		String key = instance.icon().kind() + ":" + instance.icon().value() + ":" + accentColor();
		if (instance.icon().kind() == InstanceIcon.Kind.CUSTOM) {
			try {
				key += ":" + instance.id() + ":" + Files.getLastModifiedTime(InstancePaths.iconFile(instance.id())).toMillis();
			} catch (java.io.IOException ignored) {
				// no file: the built-in fallback icon is shown
			}
		}
		return iconTints.computeIfAbsent(key, k -> net.veloclient.launcher.ui.IconColorExtractor.fromNode(renderInstanceIcon(instance, 44), accentColor()));
	}

	private Node libraryTile(Instance instance, Long lastPlayedMillis) {
		Node icon = renderInstanceIcon(instance, 44);
		Color tint = iconTint(instance);
		StackPane art = new StackPane();
		art.setMinHeight(116);
		art.setPrefHeight(116);
		art.setStyle("-fx-background-color: linear-gradient(to bottom right, " + webColor(tint.deriveColor(0, 1, 0.6, 0.95)) + ", "
				+ webColor(tint.deriveColor(0, 1, 0.16, 0.95)) + "); -fx-background-radius: 14 14 0 0;");
		Node watermark = renderInstanceIcon(instance, 120);
		watermark.setOpacity(0.18);
		watermark.setRotate(-12);
		StackPane.setAlignment(watermark, Pos.CENTER_RIGHT);
		StackPane.setMargin(watermark, new Insets(0, -18, 0, 0));
		art.getChildren().add(watermark);
		Rectangle artClip = new Rectangle();
		artClip.widthProperty().bind(art.widthProperty());
		artClip.heightProperty().bind(art.heightProperty());
		art.setClip(artClip);

		long running = RunningInstanceManager.countRunning(instance.id());
		if (running > 0) {
			Label badge = new Label("Running");
			badge.getStyleClass().addAll("pill", "pill-green");
			badge.setStyle("-fx-background-color: rgba(11,11,14,0.75);");
			Region dot = new Region();
			dot.getStyleClass().add("status-dot");
			badge.setGraphic(dot);
			StackPane.setAlignment(badge, Pos.TOP_LEFT);
			StackPane.setMargin(badge, new Insets(10));
			art.getChildren().add(badge);
			// Kill: ends every running copy of this profile at once (no saving) - frozen games, hidden AI instances.
			Button kill = new Button(running > 1 ? "Kill all (" + running + ")" : "Kill");
			kill.setGraphic(net.veloclient.launcher.ui.Icons.icon("close", 11, Color.WHITE));
			kill.setStyle("-fx-background-color: rgba(214,48,49,0.88); -fx-text-fill: white; -fx-background-radius: 8; -fx-padding: 4 10 4 8;");
			kill.setTooltip(new javafx.scene.control.Tooltip("End the game right away - unsaved progress is lost. Stop (in the launch bar) closes it normally."));
			kill.setOnAction(e -> {
				e.consume();
				for (RunningInstanceManager.RunningInstance ri : List.copyOf(RunningInstanceManager.running())) {
					if (ri.instance().id().equals(instance.id())) {
						ri.kill();
					}
				}
				net.veloclient.launcher.ui.Toasts.show(content, "info", "#ff5c5c", instance.name() + " killed");
				Runnable page = currentPage;
				javafx.animation.PauseTransition later = new javafx.animation.PauseTransition(javafx.util.Duration.millis(700));
				later.setOnFinished(ev -> {
					if (page != null && currentPage == page) {
						page.run();
					}
				});
				later.play();
			});
			kill.setOnMouseClicked(javafx.scene.input.MouseEvent::consume);
			StackPane.setAlignment(kill, Pos.TOP_RIGHT);
			StackPane.setMargin(kill, new Insets(10));
			art.getChildren().add(kill);
		}
		StackPane play = new StackPane(net.veloclient.launcher.ui.Icons.icon("play", 15, Color.WHITE));
		play.getStyleClass().add("tile-play");
		play.setOpacity(0);
		StackPane.setAlignment(play, Pos.BOTTOM_RIGHT);
		StackPane.setMargin(play, new Insets(0, 12, 12, 0));
		art.getChildren().add(play);
		play.setOnMouseClicked(e -> {
			e.consume();
			List<HomeLaunchTarget> targets = orderedLaunchTargetsForHome();
			for (int i = 0; i < targets.size(); i++) {
				if (!targets.get(i).isServer() && targets.get(i).instance().id().equals(instance.id())) {
					homeProfileIndex = i;
					break;
				}
			}
			refreshLaunchBar();
			launchWithProgress(instance, null, launchBar.playButton(), launchBar.progress(), launchBar.statusLabel());
		});

		StackPane iconBox = new StackPane(icon);
		iconBox.setStyle("-fx-border-color: -velo-surface; -fx-border-width: 3; -fx-border-radius: 13; -fx-background-radius: 13;");
		iconBox.setTranslateY(-22);
		Label name = new Label(instance.name());
		name.getStyleClass().add("t-strong");
		name.setStyle("-fx-font-size: 15px;");
		Label meta = new Label(lastPlayedMillis == null ? "Never played" : "Played " + relativeTime(lastPlayedMillis));
		meta.getStyleClass().add("t-muted");
		VBox text = new VBox(2, name, meta);
		text.setMinWidth(0);
		HBox.setHgrow(text, Priority.ALWAYS);
		Label version = new Label(instance.mcVersion());
		version.getStyleClass().addAll("badge", "badge-grey", "badge-mono");
		version.setMinWidth(Region.USE_PREF_SIZE);
		HBox info = new HBox(12, iconBox, text, version);
		info.setAlignment(Pos.TOP_LEFT);
		info.setPadding(new Insets(10, 14, 0, 14));
		VBox.setMargin(info, new Insets(0, 0, -10, 0));
		VBox body = new VBox(art, info);
		StackPane tile = new StackPane(body);
		tile.getStyleClass().addAll("tile", "motion-card");
		Rectangle clip = new Rectangle();
		clip.setArcWidth(28);
		clip.setArcHeight(28);
		clip.widthProperty().bind(tile.widthProperty());
		clip.heightProperty().bind(tile.heightProperty());
		tile.setClip(clip);
		tile.setOnMouseEntered(e -> fadeTo(play, 1));
		tile.setOnMouseExited(e -> fadeTo(play, 0));
		tile.setOnMouseClicked(e -> {
			if (e.getButton() == javafx.scene.input.MouseButton.PRIMARY) {
				showInstanceDetail(instance);
			}
		});
		ContextMenu menu = new ContextMenu();
		menu.getItems().addAll(profileMenuItems(instance));
		tile.setOnContextMenuRequested(e -> menu.show(tile, e.getScreenX(), e.getScreenY()));
		return tile;
	}

	private static String relativeTime(long epochMillis) {
		long minutes = Math.max(0, (System.currentTimeMillis() - epochMillis) / 60_000);
		if (minutes < 2) {
			return "just now";
		}
		if (minutes < 60) {
			return minutes + " min ago";
		}
		long hours = minutes / 60;
		if (hours < 24) {
			return hours + "h ago";
		}
		long days = hours / 24;
		if (days == 1) {
			return "yesterday";
		}
		if (days < 7) {
			return days + " days ago";
		}
		return days < 30 ? (days / 7) + (days < 14 ? " week ago" : " weeks ago") : (days / 30) + (days < 60 ? " month ago" : " months ago");
	}

	private void showPlus() {
		net.veloclient.launcher.ui.StoreView.showPlusTab();
		showStore();
	}

	private void showSkins() {
		CosmeticsView.showSkinsTab();
		showCosmetics();
	}

	private void showReferrals() {
		if (session == null) {
			beginSignIn();
			return;
		}
		currentPage = this::showReferrals;
		setContent(net.veloclient.launcher.ui.ReferralView.build(this::showCoins));
		setActivePage("");
	}

	private void showMedia() {
		currentPage = this::showMedia;
		setActivePage("clips");
		setContent(net.veloclient.launcher.ui.MediaView.build(stage));
	}

	private net.veloclient.launcher.launch.UpdateService.Release availableUpdate;
	/** Set when the owner marked this version as too old (see UpdateService#policy): Play asks to update first. */
	private net.veloclient.launcher.launch.UpdateService.Policy requiredUpdate;

	/**
	 * Asks GitHub for the latest release in the background. Reveals the sidebar's "Update available"
	 * button when there's something new; {@code status} (nullable) is the Settings row to report into.
	 */
	private static volatile boolean updateResultChecked;
	/** Shift held down anywhere in the launcher window (see the update test channel). */
	private static volatile boolean shiftHeld;

	private void checkForUpdates(Label status) {
		if (System.getProperty("velo.launcherTour") != null) {
			return;
		}
		if (AppVersion.DEV) {   // a dev build never replaces itself or its client jars with a release
			if (status != null) {
				status.setText("Tester build " + AppVersion.VERSION + " - updates come through the Testing page");
			}
			return;
		}
		if (status != null) {
			status.setText("Checking...");
		}
		Thread thread = new Thread(() -> {
			if (!updateResultChecked) {
				// The first check after a start: did a launcher update started last time arrive? (update.log has the details)
				updateResultChecked = true;
				String problem = net.veloclient.launcher.launch.UpdateService.afterRestart();
				if (problem != null) {
					javafx.application.Platform.runLater(() -> net.veloclient.launcher.ui.ErrorDialog.show(stage, "Update didn't install", problem,
							null, net.veloclient.launcher.launch.UpdateService.logFile().getParent()));
				}
			}
			try {
				var release = net.veloclient.launcher.launch.UpdateService.check();
				var policy = net.veloclient.launcher.launch.UpdateService.policy();
				// the engine switch: when the native launcher is wanted, its zip is unpacked quietly now (NativeHop)
				net.veloclient.launcher.launch.NativeHop.stageAsync(release, () -> javafx.application.Platform.runLater(this::switchToNativeLauncher));
				if (status == null && release.anything() && net.veloclient.launcher.data.LauncherSettings.get().autoUpdate
						&& net.veloclient.launcher.launch.UpdateService.packaged() && !policy.required()) {
					backgroundUpdate(release);
				}
				javafx.application.Platform.runLater(() -> {
					availableUpdate = release.anything() ? release : null;
					requiredUpdate = policy.required() && availableUpdate != null ? policy : null;
					refreshNotificationDot();
					if (status == null && requiredUpdate != null) {
						// A hotfix everyone needs: don't wait for the bell.
						net.veloclient.launcher.ui.UpdateDialog.show(stage, availableUpdate, java.util.Objects.requireNonNullElse(requiredUpdate.message(), ""));
					} else if (status == null && availableUpdate != null && !backgroundUpdating && !launcherUpdateReady
							&& !(net.veloclient.launcher.data.LauncherSettings.get().autoUpdate && net.veloclient.launcher.launch.UpdateService.packaged())
							&& !availableUpdate.version().equals(updatePopupShownFor)
							&& stage.getScene().getRoot() instanceof javafx.scene.layout.StackPane layers && updateCard == null) {
						// Every new version pops up once per start (2026-11) - not only a dot on the bell.
						updatePopupShownFor = availableUpdate.version();
						updateCard = layers;
						net.veloclient.launcher.ui.UpdatePopup.show(layers, net.veloclient.launcher.ui.UpdatePopup.postFor(newsFeed, availableUpdate.version()),
								"UPDATE AVAILABLE", AppVersion.VERSION + "  →  " + availableUpdate.version(), "Velo Client " + availableUpdate.version(),
								availableUpdate.notes(), "Takes about a minute. Your profiles and settings stay as they are.", updateActions(availableUpdate, false));
					}
					if (status != null) {
						status.setText(availableUpdate == null ? "You're up to date (v" + AppVersion.VERSION + ")"
								: release.launcherNewer() ? "Version " + release.version() + " is available" : "A newer mod build is available");
						if (availableUpdate != null) {
							net.veloclient.launcher.ui.UpdateDialog.show(stage, availableUpdate);
						}
					}
				});
			} catch (Exception e) {
				LauncherLog.info("Update check failed: " + e);
				if (status != null) {
					javafx.application.Platform.runLater(() -> status.setText("Couldn't reach GitHub - try again later"));
				}
			}
		}, "velo-update-check");
		thread.setDaemon(true);
		thread.start();
	}

	/**
	 * The new (native) launcher is unpacked: restart into it now. With a game running this one stays open - closing it would
	 * cut the game's log and playtime tracking - and the switch happens at the next start.
	 */
	private void switchToNativeLauncher() {
		if (!RunningInstanceManager.running().isEmpty()) {
			return;
		}
		if (stage.getScene().getRoot() instanceof javafx.scene.layout.StackPane layers) {
			net.veloclient.launcher.ui.Toasts.show(layers, "clock", "#9AA3B8", "Switching to the new Velo launcher...");
		}
		javafx.animation.PauseTransition pause = new javafx.animation.PauseTransition(javafx.util.Duration.seconds(2));
		pause.setOnFinished(e -> {
			if (!RunningInstanceManager.running().isEmpty()) {
				return;
			}
			net.veloclient.launcher.launch.UpdateService.log("[native] restarting into the new launcher");
			net.veloclient.launcher.launch.UpdateService.relaunch();
			javafx.application.Platform.exit();
			System.exit(0);
		});
		pause.play();
	}

	/** Background updates (Settings > Automatic updates): set once the new launcher's installer is downloaded and checked. */
	private volatile boolean launcherUpdateReady;
	/** Background download shown live in the notifications: fraction (-1 = unknown) and a "12 / 250 MB · 8 MB/s" line. */
	private final javafx.beans.property.DoubleProperty bgProgress = new javafx.beans.property.SimpleDoubleProperty(-1);
	private final javafx.beans.property.StringProperty bgStatus = new javafx.beans.property.SimpleStringProperty("");
	private volatile String bgVersion;
	private net.veloclient.launcher.launch.UpdateService.Release readyRelease;
	private boolean periodicUpdateCheck;
	private volatile boolean backgroundUpdating;
	private javafx.scene.Node updateCard;
	private String updatePopupShownFor;

	/**
	 * Automatic updates: new mod builds install right away (they apply on each profile's next launch), the new launcher's
	 * installer downloads in the background, then a small card offers "Restart to update" - no dialog, no waiting.
	 */
	private void backgroundUpdate(net.veloclient.launcher.launch.UpdateService.Release release) {
		if (backgroundUpdating) {
			return;
		}
		backgroundUpdating = true;
		bgVersion = release.version();
		java.util.function.Consumer<net.veloclient.launcher.launch.UpdateService.Transfer> track = t -> javafx.application.Platform.runLater(() -> {
			bgProgress.set(t.fraction());
			bgStatus.set(net.veloclient.launcher.ui.UpdateDialog.describe(t));
		});
		javafx.application.Platform.runLater(() -> {
			bgProgress.set(-1);
			bgStatus.set("Starting the download...");
			refreshNotificationDot();
		});
		try {
			// only the Minecraft versions this player's profiles use (each jar is ~55 MB); the rest come when needed
			java.util.Set<String> used = new java.util.HashSet<>();
			for (var instance : net.veloclient.launcher.instance.InstanceStore.loadAll()) {
				used.add(instance.mcVersion());
			}
			java.util.Map<String, net.veloclient.launcher.launch.UpdateService.Asset> mods = new java.util.LinkedHashMap<>();
			release.modAssets().forEach((k, v) -> {
				if (used.contains(k.replace("-addons", ""))) {
					mods.put(k, v);
				}
			});
			if (!mods.isEmpty()) {
				net.veloclient.launcher.launch.UpdateService.installModUpdatesTracked(new net.veloclient.launcher.launch.UpdateService.Release(
						release.version(), release.notes(), release.pageUrl(), release.launcherNewer(), release.installer(), mods), text -> { }, track);
				LauncherLog.info("Background update: mod build " + release.version() + " for " + mods.keySet());
			}
			if (release.launcherNewer() && net.veloclient.launcher.launch.UpdateService.prepareLauncher(release, track)) {
				launcherUpdateReady = true;
				javafx.application.Platform.runLater(() -> {
					readyRelease = release;
					refreshNotificationDot();
					showUpdateReady(release);
				});
			} else if (!mods.isEmpty()) {
				javafx.application.Platform.runLater(() -> {
					availableUpdate = null;
					refreshNotificationDot();
					if (stage.getScene().getRoot() instanceof javafx.scene.layout.StackPane layers && updateCard == null) {
						updateCard = layers;
						net.veloclient.launcher.ui.UpdatePopup.show(layers, net.veloclient.launcher.ui.UpdatePopup.postFor(newsFeed, release.version()),
								"INSTALLED", "Velo " + release.version(), "Velo Client " + release.version(), release.notes(),
								"Already installed - your next game start uses it.", List.of(
										new net.veloclient.launcher.ui.UpdatePopup.Action("Got it", true, h -> {
											updateCard = null;
											h.close();
										})));
					}
				});
			}
		} catch (Exception e) {
			// the bell still offers the update by hand
			LauncherLog.info("Background update didn't finish: " + e);
			net.veloclient.launcher.launch.UpdateService.log("[prepare] background update didn't finish: " + e);
		} finally {
			backgroundUpdating = false;
			javafx.application.Platform.runLater(this::refreshNotificationDot);
		}
	}

	/** The notification row while an update downloads in the background: title, live progress bar and speed. */
	private Node downloadNotification() {
		StackPane badge = new StackPane(net.veloclient.launcher.ui.Icons.icon("download", 16, Color.web("#3DDC97")));
		badge.setMinSize(32, 32);
		badge.setMaxSize(32, 32);
		badge.setStyle("-fx-background-color: #3DDC9722; -fx-background-radius: 9;");
		Label title = new Label("Downloading Velo " + (bgVersion == null ? "" : bgVersion));
		title.getStyleClass().add("t-strong");
		javafx.scene.control.ProgressBar bar = new javafx.scene.control.ProgressBar();
		bar.progressProperty().bind(javafx.beans.binding.Bindings.when(bgProgress.lessThan(0))
				.then(javafx.scene.control.ProgressBar.INDETERMINATE_PROGRESS).otherwise(bgProgress));
		bar.setMaxWidth(Double.MAX_VALUE);
		bar.setPrefHeight(6);
		Label detail = new Label();
		detail.textProperty().bind(bgStatus);
		detail.getStyleClass().add("t-muted");
		VBox text = new VBox(5, title, bar, detail);
		HBox.setHgrow(text, javafx.scene.layout.Priority.ALWAYS);
		HBox row = new HBox(12, badge, text);
		row.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
		row.setPadding(new Insets(8, 10, 8, 10));
		return row;
	}

	/** The update pop-up (2026-11, replaces the corner card): the version's news post with "Restart to update". */
	private void showUpdateReady(net.veloclient.launcher.launch.UpdateService.Release release) {
		if (!(stage.getScene().getRoot() instanceof javafx.scene.layout.StackPane layers) || updateCard != null) {
			return;
		}
		updateCard = layers;
		net.veloclient.launcher.ui.UpdatePopup.show(layers, net.veloclient.launcher.ui.UpdatePopup.postFor(newsFeed, release.version()),
				"UPDATE READY", AppVersion.VERSION + "  →  " + release.version(), "Velo Client " + release.version(), release.notes(),
				"Downloaded in the background. Restarting takes a few seconds.", updateActions(release, true));
	}

	/** Buttons for the update pop-up: Later, the full post (if there is one), and the update itself. */
	private List<net.veloclient.launcher.ui.UpdatePopup.Action> updateActions(net.veloclient.launcher.launch.UpdateService.Release release, boolean ready) {
		List<net.veloclient.launcher.ui.UpdatePopup.Action> actions = new ArrayList<>();
		actions.add(new net.veloclient.launcher.ui.UpdatePopup.Action("Maybe later", false, h -> {
			updateCard = null;
			h.close();
		}));
		com.google.gson.JsonObject post = net.veloclient.launcher.ui.UpdatePopup.postFor(newsFeed, release.version());
		if (!ready) {
			// 2026-11: Later / Install in background / Install now - the post itself is already the pop-up
			if (net.veloclient.launcher.launch.UpdateService.packaged() || !release.launcherNewer() || System.getProperty("velo.launcherTour") != null) {
				actions.add(new net.veloclient.launcher.ui.UpdatePopup.Action("Install in background", false, h -> {
					updateCard = null;
					h.close();
					Thread t = new Thread(() -> backgroundUpdate(release), "velo-update-background");
					t.setDaemon(true);
					t.start();
					net.veloclient.launcher.ui.Toasts.show(content, "info", "#3ddc97", "Downloading Velo " + release.version() + " in the background - the bell shows the progress");
				}));
			}
			actions.add(new net.veloclient.launcher.ui.UpdatePopup.Action("Install now", true, h -> {
				updateCard = null;
				h.close();
				net.veloclient.launcher.ui.UpdateDialog.show(stage, release);
			}));
			return actions;
		}
		if (post != null) {
			actions.add(new net.veloclient.launcher.ui.UpdatePopup.Action("Full post", false, h -> {
				updateCard = null;
				h.close();
				showNewsPost(post);
			}));
		}
		if (!ready) {
			actions.add(new net.veloclient.launcher.ui.UpdatePopup.Action("Update now", true, h -> {
				updateCard = null;
				h.close();
				net.veloclient.launcher.ui.UpdateDialog.show(stage, release);
			}));
			return actions;
		}
		actions.add(new net.veloclient.launcher.ui.UpdatePopup.Action("Install & Restart", true, h -> {
			net.veloclient.launcher.launch.UpdateService.log("[ui] Install & Restart clicked for " + release.version());
			if (!RunningInstanceManager.running().isEmpty()) {
				h.status("Close your game first - the launcher restarts to update.");
				return;
			}
			h.busy(true);
			h.status("Updating - Velo Client closes and starts again by itself.");
			Thread t = new Thread(() -> {
				try {
					boolean started = net.veloclient.launcher.launch.UpdateService.runInstallerTracked(release,
							text -> javafx.application.Platform.runLater(() -> h.status(text)), x -> { });
					if (started) {
						String os = System.getProperty("os.name", "").toLowerCase();
						if (!os.contains("win") && !os.contains("mac")) {
							net.veloclient.launcher.launch.UpdateService.relaunch();
						}
						Thread.sleep(600);
						javafx.application.Platform.runLater(() -> {
							javafx.application.Platform.exit();
							System.exit(0);
						});
					} else {
						// handed to the system's package installer (Linux) - the status line says what to do
						javafx.application.Platform.runLater(() -> h.busy(false));
					}
				} catch (Exception ex) {
					LauncherLog.warn("Update from the pop-up failed", ex);
					javafx.application.Platform.runLater(() -> {
						h.status("That didn't work: " + ex.getMessage() + " - try the bell.");
						h.busy(false);
					});
				}
			}, "velo-update-restart");
			t.setDaemon(true);
			t.start();
		}));
		return actions;
	}



	private void showSettings() {
		currentPage = this::showSettings;
		Label heading = new Label("Settings");
		heading.getStyleClass().add("page-title");

		VBox content = new VBox(6);
		VBox updates = net.veloclient.launcher.ui.SettingsUi.card("Updates & system");
		Label updateStatus = new Label(availableUpdate != null ? "Version " + availableUpdate.version() + " is available"
				: "Installed: v" + AppVersion.VERSION);
		updateStatus.getStyleClass().add("settings-row-hint");
		Button checkButton = new Button(availableUpdate != null ? "Update" : "Check for updates");
		checkButton.getStyleClass().add("primary-button");
		// Shift + click: the update test channel (updatetest-* pre-releases) - for testing the updater without a release.
		// Shift is read from the mouse event and from the keyboard (a tester's Shift + click once went unnoticed on Windows);
		// a file updates/test-channel.txt turns the channel on without any key at all.
		boolean[] shift = {false};
		checkButton.addEventFilter(javafx.scene.input.MouseEvent.MOUSE_PRESSED, ev -> shift[0] = ev.isShiftDown() || shiftHeld);
		checkButton.setOnAction(e -> {
			if (shift[0] || shiftHeld || net.veloclient.launcher.launch.UpdateService.testChannelFile()) {
				shift[0] = false;
				net.veloclient.launcher.launch.UpdateService.testChannel = true;
				availableUpdate = null;
				updateStatus.setText("Update test channel on - checking...");
				checkForUpdates(updateStatus);
				return;
			}
			if (availableUpdate != null) {
				net.veloclient.launcher.ui.UpdateDialog.show(stage, availableUpdate);
			} else {
				checkForUpdates(updateStatus);
			}
		});
		net.veloclient.launcher.ui.SettingsUi.row(updates, "Velo Client", "Launcher and mod - updated right here, no website needed",
				"Downloads the latest GitHub release. New mod builds apply to every profile on its next launch;"
						+ " a new launcher version installs itself and restarts the launcher.", updateStatus, checkButton);
		Button repairButton = new Button("Repair");
		repairButton.setOnAction(e -> net.veloclient.launcher.ui.RepairDialog.show(stage));
		net.veloclient.launcher.ui.SettingsUi.row(updates, "Repair Velo Client", "Something broken? Reinstalls the current mod and launcher",
				"Puts the current Velo mod back into every profile, clears Fabric's cache and downloads the current build again -"
						+ " optionally reinstalls the launcher too. Worlds, settings and other mods stay as they are.", repairButton);
		javafx.scene.control.CheckBox autoUpdate = new javafx.scene.control.CheckBox();
		autoUpdate.setSelected(net.veloclient.launcher.data.LauncherSettings.get().autoUpdate);
		autoUpdate.setOnAction(e -> {
			net.veloclient.launcher.data.LauncherSettings.Data data = net.veloclient.launcher.data.LauncherSettings.get();
			data.autoUpdate = autoUpdate.isSelected();
			net.veloclient.launcher.data.LauncherSettings.save(data);
		});
		net.veloclient.launcher.ui.SettingsUi.row(updates, "Automatic updates", "Downloads updates in the background - you just restart",
				"New Velo mod builds install right away and apply on each profile's next launch. A new launcher version downloads"
						+ " in the background; then a small card offers Restart to update. Off: updates wait for the bell.", autoUpdate);
		javafx.scene.control.CheckBox minimize = new javafx.scene.control.CheckBox();
		minimize.setSelected(net.veloclient.launcher.data.LauncherSettings.get().minimizeOnLaunch);
		minimize.setOnAction(e -> {
			net.veloclient.launcher.data.LauncherSettings.Data data = net.veloclient.launcher.data.LauncherSettings.get();
			data.minimizeOnLaunch = minimize.isSelected();
			net.veloclient.launcher.data.LauncherSettings.save(data);
		});
		javafx.scene.control.CheckBox instant = new javafx.scene.control.CheckBox();
		instant.setSelected(net.veloclient.launcher.data.LauncherSettings.get().instantPlay);
		instant.setOnAction(e -> {
			net.veloclient.launcher.data.LauncherSettings.Data data = net.veloclient.launcher.data.LauncherSettings.get();
			data.instantPlay = instant.isSelected();
			net.veloclient.launcher.data.LauncherSettings.save(data);
			if (data.instantPlay) {
				net.veloclient.launcher.launch.InstantPlay.parkLater(session, 1_000);
			} else {
				Executors.newVirtualThreadPerTaskExecutor().submit(net.veloclient.launcher.launch.InstantPlay::shutdown);
			}
		});
		javafx.scene.control.CheckBox performance = new javafx.scene.control.CheckBox();
		performance.setSelected(net.veloclient.launcher.data.LauncherSettings.get().performanceMode);
		performance.setOnAction(e -> {
			net.veloclient.launcher.data.LauncherSettings.Data data = net.veloclient.launcher.data.LauncherSettings.get();
			data.performanceMode = performance.isSelected();
			net.veloclient.launcher.data.LauncherSettings.save(data);
		});
		net.veloclient.launcher.ui.SettingsUi.row(updates, "Performance mode", "For weaker PCs - fewer animations, less GPU",
				"The launcher draws at 30 frames a second (after a restart), wings show without their extra effects (moving parts,"
						+ " glow, shine, particles) and previews without auras. In the game, the same is Performance Boost > Light Cosmetics.",
				performance);
		javafx.scene.control.CheckBox boost = new javafx.scene.control.CheckBox();
		boost.setSelected(net.veloclient.launcher.data.LauncherSettings.get().processBoost);
		boost.setOnAction(e -> {
			net.veloclient.launcher.data.LauncherSettings.Data data = net.veloclient.launcher.data.LauncherSettings.get();
			data.processBoost = boost.isSelected();
			net.veloclient.launcher.data.LauncherSettings.save(data);
		});
		net.veloclient.launcher.ui.SettingsUi.row(updates, "Game priority boost (Windows)", "Shorter loading, steadier frames next to other programs - uses a bit more of your PC",
				"Starts the game one priority step above normal and asks Windows not to slow it down (power saving, timer precision),"
						+ " also while it loads behind other windows. It then takes a little more processor time from other programs - a browser,"
						+ " Discord, a stream - and on a laptop it can mean slightly more power use and heat. Off: Windows decides, as before."
						+ " Takes effect from the next game start. Windows only; does nothing elsewhere.", boost);
		net.veloclient.launcher.ui.SettingsUi.row(updates, "Instant Play", "Play opens the game in a blink - it waits hidden in the background",
				"The game of the profile you played last starts quietly after the launcher opens (and after each game) and rests at its"
						+ " title screen; Play then just shows its window. It uses about 1.5 GB of RAM while it waits, runs at low priority,"
						+ " only starts when plenty of memory is free, and is closed with the launcher. Playing another profile, joining"
						+ " a server straight from the launcher, or changing mods or options starts the game the ordinary way."
						+ " Minecraft 1.21.1 to 26.2. Off by default.", instant);
		net.veloclient.launcher.ui.SettingsUi.row(updates, "Minimize when the game starts", "The launcher frees its memory while it's in the background",
				"While minimized (or in the background with a game running) the launcher drops the page you were on, stops all animations"
						+ " and empties its image caches, so it uses as little RAM and CPU as possible while you play.", minimize);
		Button systemCheck = new Button("Run check");
		systemCheck.setOnAction(e -> net.veloclient.launcher.ui.SystemCheckDialog.showAll(stage,
				net.veloclient.launcher.launch.SystemHealth.check(null)));
		net.veloclient.launcher.ui.SettingsUi.row(updates, "System check", "Memory, swap, disk space and other games - also runs before every launch",
				"Checks the usual causes of freezes and crashes on start. Before a launch only real problems interrupt you.", systemCheck);
		javafx.scene.control.CheckBox telemetry = new javafx.scene.control.CheckBox();
		telemetry.setSelected(net.veloclient.launcher.data.LauncherSettings.get().crashTelemetry);
		telemetry.setOnAction(e -> {
			net.veloclient.launcher.data.LauncherSettings.Data data = net.veloclient.launcher.data.LauncherSettings.get();
			data.crashTelemetry = telemetry.isSelected();
			net.veloclient.launcher.data.LauncherSettings.save(data);
		});
		net.veloclient.launcher.ui.SettingsUi.row(updates, "Automatic crash reports", "Off by default - helps us find the crashes hitting the most players",
				"When the game crashes, the crash report, game log, mod list and system info (OS, RAM, GPU, versions) are sent"
						+ " to the Velo team without you pressing Send. Reports of the same crash are grouped so we fix the biggest ones first."
						+ " No worlds, screenshots or chat beyond what's in the log.", telemetry);
		content.getChildren().add(updates);
		content.getChildren().addAll(net.veloclient.launcher.ui.PerformanceSettingsView.build(theme));
		content.getChildren().add(aiAccessCard());

		VBox appearance = net.veloclient.launcher.ui.SettingsUi.card("Appearance");
		appearance.getChildren().add(themePicker());
		Button themeButton = new Button("Theme editor");
		themeButton.setGraphic(net.veloclient.launcher.ui.Icons.icon("palette", 15, Color.web("#E4E4E8")));
		themeButton.setOnAction(e -> showThemeEditor());
		net.veloclient.launcher.ui.SettingsUi.row(appearance, "Your own theme", "Accent, text, glass and corners - with a live preview",
				"Make your own colors and share them as a code.", themeButton);
		appearance.getChildren().add(homeBackgroundRow());
		javafx.scene.control.CheckBox animateHome = new javafx.scene.control.CheckBox();
		animateHome.setSelected(net.veloclient.launcher.data.LauncherSettings.get().animateHomeBackground);
		animateHome.setOnAction(e -> {
			net.veloclient.launcher.data.LauncherSettings.Data data = net.veloclient.launcher.data.LauncherSettings.get();
			data.animateHomeBackground = animateHome.isSelected();
			net.veloclient.launcher.data.LauncherSettings.save(data);
			if (homeScenery != null) {
				homeScenery.setAnimated(data.animateHomeBackground);
			}
			if (backdrop != null) {
				backdrop.setAnimated(data.animateHomeBackground);
			}
		});
		net.veloclient.launcher.ui.SettingsUi.row(appearance, "Animate the background", "Twinkling stars, shooting stars, falling petals and snow",
				"Off shows a still picture and saves a little CPU. It always pauses while the launcher is minimized.", animateHome);
		content.getChildren().add(1, appearance);
		content.getChildren().add(2, soundAndGuidesCard());

		VBox account = net.veloclient.launcher.ui.SettingsUi.card("Account");
		if (session != null) {
			Button signOutButton = new Button("Sign out");
			signOutButton.getStyleClass().add("danger-ghost-button");
			signOutButton.setOnAction(e -> signOut());
			net.veloclient.launcher.ui.SettingsUi.row(account, session.username(), "Microsoft account", "UUID " + session.uuid(), signOutButton);
			// velo-client.com: a short code to type on the website signs you in to the web Store.
			Label webCode = new Label("");
			webCode.setStyle("-fx-font-family: 'Geist Mono'; -fx-font-size: 18px; -fx-font-weight: bold; -fx-text-fill: -velo-text;");
			Button codeButton = new Button("Get a code");
			codeButton.setOnAction(e -> {
				codeButton.setDisable(true);
				java.util.concurrent.CompletableFuture.supplyAsync(() -> {
					try {
						return net.veloclient.launcher.social.StoreApi.webCode();
					} catch (net.veloclient.launcher.social.StoreApi.StoreError error) {
						com.google.gson.JsonObject failed = new com.google.gson.JsonObject();
						failed.addProperty("error", error.getMessage());
						return failed;
					}
				}, Executors.newVirtualThreadPerTaskExecutor()).handle((result, thrown) -> {
					// Any failure lands here - before, an unexpected exception left the button greyed out with nothing shown.
					Platform.runLater(() -> {
						codeButton.setDisable(false);
						if (thrown != null || result == null || result.has("error") || !result.has("code")) {
							webCode.setText("");
							String why = result != null && result.has("error") ? result.get("error").getAsString()
									: "Couldn't get a code - check your connection and try again";
							net.veloclient.launcher.ui.Toasts.show(codeButton, why);
							return;
						}
						String code = result.get("code").getAsString();
						// The code is always visible, so typing it works even when the clipboard doesn't.
						webCode.setText(code.substring(0, 3) + " " + code.substring(3));
						codeButton.setText("New code");
						net.veloclient.launcher.ui.Toasts.show(codeButton, net.veloclient.launcher.ui.Clipboards.copy(code)
								? "Copied - works for 5 minutes" : "Type the code shown - works for 5 minutes");
					});
					return null;
				});
			});
			net.veloclient.launcher.ui.SettingsUi.row(account, "Website sign-in", "Buy in the Store on velo-client.com with this account",
					"Get a code, then type it on velo-client.com. It works once, for 5 minutes. The website never sees your Microsoft login.",
					webCode, codeButton);
		} else {
			Button signInButton = new Button("Sign in");
			signInButton.getStyleClass().add("primary-button");
			signInButton.setOnAction(e -> beginSignIn());
			net.veloclient.launcher.ui.SettingsUi.row(account, "Not signed in", "Sign in to play online", null, signInButton);
		}
		content.getChildren().add(account);

		VBox files = net.veloclient.launcher.ui.SettingsUi.card("Files");
		net.veloclient.launcher.ui.SettingsUi.row(files, "Launcher data", "Profiles, cloaks and settings",
				"Profiles: " + VeloPaths.profiles() + "\nCapes: " + VeloPaths.capes() + "\nManifest: " + VeloPaths.manifestFile(),
				openFolderButton(VeloPaths.root()));
		net.veloclient.launcher.ui.SettingsUi.row(files, "Launcher logs", "Attach these when reporting a launcher bug", null,
				openFolderButton(VeloPaths.logs()));
		content.getChildren().add(files);

		VBox about = net.veloclient.launcher.ui.SettingsUi.card("About");
		Label version = new Label("v" + AppVersion.VERSION);
		version.getStyleClass().add("settings-value");
		net.veloclient.launcher.ui.SettingsUi.row(about, "Velo Client Launcher", "Made by players, for players", null, version);
		content.getChildren().add(about);

		ScrollPane scroll = new ScrollPane(content);
		scroll.setFitToWidth(true);
		scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
		HBox.setHgrow(scroll, Priority.ALWAYS);
		content.setMaxWidth(860);
		content.setPadding(new Insets(4, 24, 24, 4));

		// Left: search, then one entry per section that scrolls there.
		TextField search = new TextField();
		search.setPromptText("Search settings");
		search.getStyleClass().add("topbar-search-field");
		VBox rail = new VBox(2, search);
		VBox.setMargin(search, new Insets(0, 0, 8, 0));
		rail.getStyleClass().add("profile-rail");
		rail.setPadding(new Insets(10, 8, 10, 8));
		net.veloclient.launcher.ui.glass.Glass.install(rail, 24);
		VBox nav = new VBox(14, heading, rail);
		nav.setMinWidth(230);
		nav.setPrefWidth(240);
		List<VBox> cards = content.getChildren().stream().filter(n -> n instanceof VBox v && v.getStyleClass().contains("settings-card"))
				.map(n -> (VBox) n).toList();
		for (VBox card : cards) {
			String name = card.getChildren().isEmpty() || !(card.getChildren().get(0) instanceof Label l) ? "Section" : l.getText();
			Button entry = new Button(name);
			entry.getStyleClass().setAll("button", "rail-item", "settings-rail-item", "no-motion");
			entry.setMaxWidth(Double.MAX_VALUE);
			entry.setOnAction(e -> {
				double y = card.getBoundsInParent().getMinY();
				double max = content.getHeight() - scroll.getViewportBounds().getHeight();
				scroll.setVvalue(max <= 0 ? 0 : Math.min(1, y / max));
			});
			rail.getChildren().add(entry);
		}
		search.textProperty().addListener((o, a, query) -> {
			String q = query.strip().toLowerCase(java.util.Locale.ROOT);
			for (VBox card : cards) {
				boolean any = false;
				for (Node child : card.getChildren()) {
					if (child.getStyleClass().contains("settings-row")) {
						boolean match = q.isEmpty() || rowText(child).contains(q);
						child.setVisible(match);
						child.setManaged(match);
						any |= match;
					}
				}
				boolean titleMatch = !card.getChildren().isEmpty() && card.getChildren().get(0) instanceof Label l
						&& l.getText().toLowerCase(java.util.Locale.ROOT).contains(q);
				if (titleMatch) {
					card.getChildren().forEach(c -> {
						c.setVisible(true);
						c.setManaged(true);
					});
				}
				card.setVisible(any || titleMatch || q.isEmpty());
				card.setManaged(any || titleMatch || q.isEmpty());
			}
		});
		// 2026-11-25 design: the title with search on the right, the sections as glass cards in two columns
		VBox colA = new VBox(18);
		VBox colB = new VBox(18);
		int heightA = 0, heightB = 0;
		for (VBox card : cards) {
			int weight = 2 + card.getChildren().size();
			if (heightA <= heightB) {
				colA.getChildren().add(card);
				heightA += weight;
			} else {
				colB.getChildren().add(card);
				heightB += weight;
			}
		}
		HBox.setHgrow(colA, Priority.ALWAYS);
		HBox.setHgrow(colB, Priority.ALWAYS);
		colA.setMinWidth(0);
		colB.setMinWidth(0);
		colA.setPrefWidth(1);
		colB.setPrefWidth(1);
		HBox columns = new HBox(18, colA, colB);
		columns.setPadding(new Insets(0, 6, 16, 0));
		ScrollPane columnScroll = new ScrollPane(columns);
		columnScroll.setFitToWidth(true);
		columnScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
		VBox.setVgrow(columnScroll, Priority.ALWAYS);
		nav.getChildren().remove(heading);
		search.setPrefWidth(280);
		search.setMaxWidth(280);
		Region headPush = new Region();
		HBox.setHgrow(headPush, Priority.ALWAYS);
		if (search.getParent() instanceof javafx.scene.layout.Pane holder) {
			holder.getChildren().remove(search);
		}
		HBox head = new HBox(12, heading, headPush, search);
		head.setAlignment(Pos.CENTER_LEFT);
		VBox page = new VBox(18, head, columnScroll);
		page.getStyleClass().add("page");
		setContent(page);
		setActivePage("settings");
	}

	/** Every label text inside a settings row (lower case), for the settings search. */
	private static String rowText(Node node) {
		StringBuilder text = new StringBuilder();
		if (node instanceof Label label) {
			text.append(label.getText()).append(' ');
		}
		if (node instanceof javafx.scene.Parent parent) {
			for (Node child : parent.getChildrenUnmodifiable()) {
				text.append(rowText(child));
			}
		}
		return text.toString().toLowerCase(java.util.Locale.ROOT);
	}

	/** Theme presets and your own themes as small previews; clicking one switches the whole launcher. */
	private Node themePicker() {
		javafx.scene.layout.FlowPane tiles = new javafx.scene.layout.FlowPane(12, 12);
		java.util.Map<String, LauncherTheme> all = new java.util.LinkedHashMap<>(net.veloclient.launcher.theme.LauncherThemePresets.all());
		all.putAll(net.veloclient.launcher.theme.LauncherCustomThemeStore.asMap(net.veloclient.launcher.theme.LauncherCustomThemeStore.load()));
		for (LauncherTheme candidate : all.values()) {
			StackPane preview = new StackPane();
			preview.setPrefSize(150, 84);
			preview.setMinSize(150, 84);
			preview.setStyle("-fx-background-color: " + cssColor(candidate.background()) + "; -fx-background-radius: 9;");
			Region bar = new Region();
			bar.setMaxSize(130, 8);
			bar.setStyle("-fx-background-color: " + cssColor(candidate.surface()) + "; -fx-background-radius: 3;");
			StackPane.setAlignment(bar, Pos.TOP_CENTER);
			StackPane.setMargin(bar, new Insets(10, 0, 0, 0));
			Region panel = new Region();
			panel.setMaxSize(62, 40);
			panel.setStyle("-fx-background-color: " + cssColor(candidate.surface()) + "; -fx-background-radius: 6;");
			StackPane.setAlignment(panel, Pos.BOTTOM_LEFT);
			StackPane.setMargin(panel, new Insets(0, 0, 10, 10));
			Region accent = new Region();
			accent.setMaxSize(52, 16);
			accent.setStyle("-fx-background-color: " + cssColor(candidate.accentStart()) + "; -fx-background-radius: 5;");
			StackPane.setAlignment(accent, Pos.BOTTOM_RIGHT);
			StackPane.setMargin(accent, new Insets(0, 10, 10, 0));
			preview.getChildren().addAll(bar, panel, accent);
			Label name = new Label(candidate.name());
			name.getStyleClass().add("t-strong");
			name.setStyle("-fx-font-size: 12px;");
			HBox label = new HBox(6, name);
			label.setAlignment(Pos.CENTER_LEFT);
			if (candidate.name().equals(theme.name())) {
				label.getChildren().add(net.veloclient.launcher.ui.Icons.icon("check", 13, accentColor(), 2.8));
			}
			VBox tile = new VBox(8, preview, label);
			tile.getStyleClass().addAll("theme-tile", "motion-card");
			if (candidate.name().equals(theme.name())) {
				tile.getStyleClass().add("theme-tile-active");
			}
			tile.setOnMouseClicked(e -> {
				theme = candidate;
				ThemeStore.save(candidate);
				applyTheme();
				showSettings();
			});
			tiles.getChildren().add(tile);
		}
		VBox create = new VBox(8);
		create.getStyleClass().add("dashed-tile");
		create.setAlignment(Pos.CENTER);
		create.setPrefSize(162, 120);
		create.getChildren().addAll(net.veloclient.launcher.ui.Icons.icon("palette", 20, Color.web("#C9C9D1")), new Label("Create a theme"));
		create.setOnMouseClicked(e -> showThemeEditor());
		tiles.getChildren().add(create);
		tiles.setPadding(new Insets(10, 0, 4, 0));
		return tiles;
	}

	private Button openFolderButton(java.nio.file.Path folder) {
		Button open = new Button("Open");
		open.setTooltip(new Tooltip(folder.toString()));
		open.setOnAction(e -> {
			try {
				java.nio.file.Files.createDirectories(folder);
				InstanceDetailView.openInFileManager(folder);
			} catch (Exception ex) {
				showPlaceholderAlert("Couldn't open folder", ex.getMessage());
			}
		});
		return open;
	}

	private VBox settingsCard(String heading, String subtitle) {
		VBox card = new VBox(8);
		card.getStyleClass().add("glass-panel");
		Label headingLabel = new Label(heading);
		headingLabel.setFont(Font.font("Geist", FontWeight.BOLD, 15));
		headingLabel.setTextFill(accentColor());
		card.getChildren().add(headingLabel);
		if (subtitle != null) {
			card.getChildren().add(sectionSubtitle(subtitle));
		}
		return card;
	}

	// ---- Shared styling helpers ----

	private VBox sectionBox(String title) {
		VBox box = new VBox(14);
		Label heading = new Label(title);
		heading.getStyleClass().add("section-heading");
		heading.setTextFill(accentColor());
		box.getChildren().add(heading);
		return box;
	}

	private VBox wrapGlass(Node content) {
		VBox wrapper = new VBox(content);
		wrapper.getStyleClass().add("glass-panel");
		VBox.setVgrow(wrapper, Priority.ALWAYS);
		return wrapper;
	}

	private Label sectionSubtitle(String text) {
		Label label = new Label(text);
		label.getStyleClass().add("section-subtitle");
		label.setTextFill(textColor());
		label.setWrapText(true);
		return label;
	}

	private Color accentColor() {
		return Color.rgb((theme.accentStart() >> 16) & 0xFF, (theme.accentStart() >> 8) & 0xFF, theme.accentStart() & 0xFF);
	}

	private Color textColor() {
		return Color.rgb((theme.text() >> 16) & 0xFF, (theme.text() >> 8) & 0xFF, theme.text() & 0xFF);
	}
}
