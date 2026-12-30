package net.veloclient.velo.devbuild.accounts;

/** The Minecraft calls behind {@link SwitchCover}, and the services an account switch has to rebuild. */
//? if >=1.21.11 && <26.1 {
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.util.Identifier;

import java.util.function.Consumer;

final class SwitchCompat {

	private static final Identifier PICTURE = Identifier.of("velo", "account_switch_cover");
	private static int pictureW;
	private static int pictureH;

	record Server(String name, boolean realm, Runnable join) {
	}

	private SwitchCompat() {
	}

	private static MinecraftClient mc() {
		return MinecraftClient.getInstance();
	}

	/** The server you're on, or null on the title screen and in your own worlds. */
	static Server server() {
		var info = mc().getCurrentServerEntry();
		if (mc().world == null || mc().isIntegratedServerRunning() || info == null) {
			return null;
		}
		return new Server(info.name, info.isRealm(), () -> net.minecraft.client.gui.screen.multiplayer.ConnectScreen.connect(
				new net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen(new net.minecraft.client.gui.screen.TitleScreen()), mc(),
				net.minecraft.client.network.ServerAddress.parse(info.address), info, false, null));
	}

	static Object overlay(SwitchCover cover) {
		return new net.minecraft.client.gui.screen.Overlay() {
			@Override
			public void render(DrawContext context, int mouseX, int mouseY, float delta) {
				cover.draw(context, mouseX, mouseY, delta);
			}
		};
	}

	static void install(Object overlay) {
		if (mc().getOverlay() == null) {
			mc().setOverlay((net.minecraft.client.gui.screen.Overlay) overlay);
		}
	}

	static void uninstall(Object overlay) {
		if (mc().getOverlay() == overlay) {
			mc().setOverlay(null);
		}
	}

	static boolean noOverlay() {
		return mc().getOverlay() == null;
	}

	static void show(Screen screen) {
		mc().setScreen(screen);
	}

	static boolean noScreen() {
		return mc().currentScreen == null;
	}

	static boolean hasWorld() {
		return mc().world != null && mc().player != null;
	}

	static boolean disconnected() {
		return mc().currentScreen instanceof net.minecraft.client.gui.screen.DisconnectedScreen;
	}

	static boolean connecting() {
		Screen s = mc().currentScreen;
		return s == null || s instanceof net.minecraft.client.gui.screen.multiplayer.ConnectScreen
				|| s instanceof net.minecraft.client.gui.screen.world.LevelLoadingScreen
				|| s instanceof net.minecraft.client.gui.screen.ReconfiguringScreen
				|| s instanceof net.minecraft.client.gui.screen.ProgressScreen
				|| s instanceof net.minecraft.client.gui.screen.MessageScreen;
	}

	static void leaveServer() {
		if (mc().world != null) {
			mc().disconnect(net.minecraft.text.Text.literal("Switching account"));
		}
	}

	static void showTitle() {
		show(new net.minecraft.client.gui.screen.TitleScreen());
	}

	static void showServerList() {
		show(new net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen(new net.minecraft.client.gui.screen.TitleScreen()));
	}

	static void capture(Consumer<net.minecraft.client.texture.NativeImage> then) {
		net.minecraft.client.util.ScreenshotRecorder.takeScreenshot(mc().getFramebuffer(), then);
	}

	/** For {@link SwitchTest}: the current frame into {@code switch-test/<name>.png}. */
	static void save(String name) {
		capture(image -> {
			try (image) {
				var dir = mc().runDirectory.toPath().resolve("switch-test");
				java.nio.file.Files.createDirectories(dir);
				image.writeTo(dir.resolve(name + ".png"));
			} catch (java.io.IOException e) {
				throw new java.io.UncheckedIOException(e);
			}
		});
	}

	static void keepPicture(net.minecraft.client.texture.NativeImage image) {
		pictureW = image.getWidth();
		pictureH = image.getHeight();
		mc().getTextureManager().registerTexture(PICTURE,
				new net.minecraft.client.texture.NativeImageBackedTexture(() -> "velo account switch", image));
	}

	static void drawPicture(DrawContext g, int w, int h, int color) {
		g.drawTexture(net.minecraft.client.gl.RenderPipelines.GUI_TEXTURED, PICTURE, 0, 0, 0f, 0f, w, h, pictureW, pictureH, pictureW,
				pictureH, color);
	}

	static void dropPicture() {
		if (pictureW > 0) {
			mc().getTextureManager().destroyTexture(PICTURE);
			pictureW = 0;
		}
	}

	static void head(DrawContext g, String uuid, String name, int x, int y, int size) {
		// Mojang's copy first: your own head in the game's is the default one for a moment right after the switch
		Identifier face = net.veloclient.velo.client.gui.PlayerHeads.textureFor(uuid);
		if (face != null) {
			g.drawTexture(net.minecraft.client.gl.RenderPipelines.GUI_TEXTURED, face, x, y, 0f, 0f, size, size, 8, 8, 8, 8);
		} else {
			net.veloclient.velo.client.gui.PlayerHeads.draw(g, uuid, name, x, y, size);
		}
	}

	static int width() {
		return mc().getWindow().getScaledWidth();
	}

	static int height() {
		return mc().getWindow().getScaledHeight();
	}

	static net.minecraft.client.font.TextRenderer font() {
		return mc().textRenderer;
	}

	static void layer(DrawContext g) {
		g.createNewRootLayer();
	}

	static void drawScreen(DrawContext g, int mouseX, int mouseY, float delta) {
		if (mc().currentScreen != null) {
			mc().currentScreen.renderWithTooltip(g, mouseX, mouseY, delta);
		}
	}

	/** Social interactions and telemetry were built on the old account's token. */
	static void rebuildServices(Object api, Object auth, String token) throws ReflectiveOperationException {
		replace(mc().getSocialInteractionsManager(), new net.minecraft.client.network.SocialInteractionsManager(mc(),
				(com.mojang.authlib.minecraft.UserApiService) api));
		replace(mc().getTelemetryManager(), new net.minecraft.client.session.telemetry.TelemetryManager(mc(),
				(com.mojang.authlib.minecraft.UserApiService) api, mc().getSession()));
	}

	// found by what it holds, so no field names (they differ between dev runs and the real game)
	private static void replace(Object old, Object fresh) throws ReflectiveOperationException {
		for (var f : MinecraftClient.class.getDeclaredFields()) {
			if (f.getType().isInstance(old) && !java.lang.reflect.Modifier.isStatic(f.getModifiers())) {
				f.setAccessible(true);
				if (f.get(mc()) == old) {
					f.set(mc(), fresh);
				}
			}
		}
	}
}
//?} else if >=26.1 {
/*import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.resources.Identifier;
import net.veloclient.velo.devbuild.rewind.RewindCompat;

import java.util.function.Consumer;

final class SwitchCompat {

	private static final Identifier PICTURE = Identifier.fromNamespaceAndPath("velo", "account_switch_cover");
	private static int pictureW;
	private static int pictureH;

	record Server(String name, boolean realm, Runnable join) {
	}

	private SwitchCompat() {
	}

	private static Minecraft mc() {
		return Minecraft.getInstance();
	}

	static Server server() {
		var info = mc().getCurrentServer();
		if (mc().level == null || mc().hasSingleplayerServer() || info == null) {
			return null;
		}
		return new Server(info.name, info.isRealm(), () -> net.minecraft.client.gui.screens.ConnectScreen.startConnecting(
				new net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen(new net.minecraft.client.gui.screens.TitleScreen()), mc(),
				net.minecraft.client.multiplayer.resolver.ServerAddress.parseString(info.ip), info, false, null));
	}

	static Object overlay(SwitchCover cover) {
		return new net.minecraft.client.gui.screens.Overlay() {
			@Override
			public void render(DrawContext context, int mouseX, int mouseY, float delta) {
				cover.draw(context, mouseX, mouseY, delta);
			}
		};
	}

	// 26.2 moved the overlay and the screen from Minecraft into its Gui
	private static Object call(String name, Object... args) {
		try {
			Object host = mc();
			try {
				Object gui = Minecraft.class.getField("gui").get(mc());
				gui.getClass().getMethod("setOverlay", net.minecraft.client.gui.screens.Overlay.class);
				host = gui;
			} catch (NoSuchMethodException | NoSuchFieldException older) {
				// 26.1: on Minecraft itself
			}
			for (var m : host.getClass().getMethods()) {
				if (m.getName().equals(name) && m.getParameterCount() == args.length) {
					return m.invoke(host, args);
				}
			}
			return host.getClass().getMethod(name.equals("overlay") ? "getOverlay" : name).invoke(host);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
	}

	private static Object current() {
		return call("overlay");
	}

	static void install(Object overlay) {
		if (current() == null) {
			call("setOverlay", overlay);
		}
	}

	static void uninstall(Object overlay) {
		if (current() == overlay) {
			call("setOverlay", new Object[] {null});
		}
	}

	static boolean noOverlay() {
		return current() == null;
	}

	private static Screen screen() {
		return RewindCompat.screen(mc());
	}

	static void show(Screen screen) {
		call("setScreen", screen);
	}

	static boolean noScreen() {
		return screen() == null;
	}

	static boolean hasWorld() {
		return mc().level != null && mc().player != null;
	}

	static boolean disconnected() {
		return screen() instanceof net.minecraft.client.gui.screens.DisconnectedScreen;
	}

	static boolean connecting() {
		Screen s = screen();
		return s == null || s instanceof net.minecraft.client.gui.screens.ConnectScreen
				|| s instanceof net.minecraft.client.gui.screens.LevelLoadingScreen
				|| s instanceof net.minecraft.client.gui.screens.multiplayer.ServerReconfigScreen
				|| s instanceof net.minecraft.client.gui.screens.ProgressScreen
				|| s instanceof net.minecraft.client.gui.screens.GenericMessageScreen;
	}

	static void leaveServer() {
		if (mc().level != null) {
			mc().disconnectFromWorld(net.minecraft.network.chat.Component.literal("Switching account"));
		}
	}

	static void showTitle() {
		show(new net.minecraft.client.gui.screens.TitleScreen());
	}

	static void showServerList() {
		show(new net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen(new net.minecraft.client.gui.screens.TitleScreen()));
	}

	static void capture(Consumer<com.mojang.blaze3d.platform.NativeImage> then) {
		net.minecraft.client.Screenshot.takeScreenshot(RewindCompat.renderTarget(mc()), then);
	}

	// for SwitchTest: the current frame into switch-test/<name>.png
	static void save(String name) {
		capture(image -> {
			try (image) {
				var dir = mc().gameDirectory.toPath().resolve("switch-test");
				java.nio.file.Files.createDirectories(dir);
				image.writeToFile(dir.resolve(name + ".png"));
			} catch (java.io.IOException e) {
				throw new java.io.UncheckedIOException(e);
			}
		});
	}

	static void keepPicture(com.mojang.blaze3d.platform.NativeImage image) {
		pictureW = image.getWidth();
		pictureH = image.getHeight();
		MinecraftClient.getInstance().getTextureManager().registerTexture(PICTURE,
				new net.minecraft.client.texture.NativeImageBackedTexture(() -> "velo account switch", image));
	}

	static void drawPicture(GuiGraphicsExtractor g, int w, int h, int color) {
		g.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, PICTURE, 0, 0, 0f, 0f, w, h, pictureW, pictureH, pictureW,
				pictureH, color);
	}

	static void dropPicture() {
		if (pictureW > 0) {
			mc().getTextureManager().release(PICTURE);
			pictureW = 0;
		}
	}

	static void head(GuiGraphicsExtractor g, String uuid, String name, int x, int y, int size) {
		Identifier face = net.veloclient.velo.client.gui.PlayerHeads.textureFor(uuid);
		if (face != null) {
			g.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, face, x, y, 0f, 0f, size, size, 8, 8, 8, 8);
		} else {
			net.veloclient.velo.client.gui.PlayerHeads.draw(g, uuid, name, x, y, size);
		}
	}

	static int width() {
		return mc().getWindow().getGuiScaledWidth();
	}

	static int height() {
		return mc().getWindow().getGuiScaledHeight();
	}

	static net.minecraft.client.gui.Font font() {
		return mc().font;
	}

	static void layer(GuiGraphicsExtractor g) {
		g.nextStratum();
	}

	static void drawScreen(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
		Screen s = screen();
		if (s == null) {
			return;
		}
		// 26.4 dropped the mouse and time arguments
		for (var m : Screen.class.getMethods()) {
			if (m.getName().equals("extractRenderStateWithTooltipAndSubtitles")) {
				try {
					m.invoke(s, m.getParameterCount() == 1 ? new Object[] {g} : new Object[] {g, mouseX, mouseY, delta});
				} catch (ReflectiveOperationException e) {
					throw new IllegalStateException(e);
				}
				return;
			}
		}
	}

	/^* The social manager and telemetry were built on the old account's token. ^/
	static void rebuildServices(Object api, Object auth, String token) throws ReflectiveOperationException {
		Object social = mc().getPlayerSocialManager();
		var constructor = social.getClass().getConstructors()[0];
		Object[] args = new Object[constructor.getParameterCount()];
		for (int i = 0; i < args.length; i++) {
			Class<?> type = constructor.getParameterTypes()[i];
			if (type == Minecraft.class) {
				args[i] = mc();
			} else if (type.isInstance(api)) {
				args[i] = api;
			} else if (type.getSimpleName().equals("FriendsService")) {
				args[i] = auth.getClass().getMethod("createFriendsService", String.class).invoke(auth, token);
			} else {
				for (var f : Minecraft.class.getDeclaredFields()) {
					if (f.getType() == type) {
						f.setAccessible(true);
						args[i] = f.get(mc());
					}
				}
			}
		}
		replace(social, constructor.newInstance(args));
		replace(mc().getTelemetryManager(), new net.minecraft.client.telemetry.ClientTelemetryManager(mc(),
				(com.mojang.authlib.minecraft.UserApiService) api, mc().getUser()));
	}

	private static void replace(Object old, Object fresh) throws ReflectiveOperationException {
		for (var f : Minecraft.class.getDeclaredFields()) {
			if (f.getType().isInstance(old) && !java.lang.reflect.Modifier.isStatic(f.getModifiers())) {
				f.setAccessible(true);
				if (f.get(mc()) == old) {
					f.set(mc(), fresh);
				}
			}
		}
	}
}
*///?}
