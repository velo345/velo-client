package net.veloclient.velo.client.lobby;

//? if <26 {
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.command.argument.BlockArgumentParser;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.EmptyBlockView;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The lobby on Minecraft before 26.x: {@link SoftView} draws the stored place on the CPU, a worker thread keeps the
 * picture fresh (about ten times a second, only while the title screen shows it) and it goes up as one GUI texture.
 * Nothing here touches the 3D pipeline, so it is the same on every one of these versions. Render thread only,
 * except the loader and the worker.
 */
final class SoftLobby {

	private SoftLobby() {
	}

	private static final Identifier TEXTURE = Identifier.of("velo-client", "lobby/soft");
	private static final ExecutorService LOADER = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "Velo lobby load");
		t.setDaemon(true);
		t.setPriority(Thread.MIN_PRIORITY);
		return t;
	});

	private static volatile SoftView view;
	private static String shownKey;
	private static volatile String loadingKey, failedKey;
	private static volatile SoftView prepared;
	private static volatile String preparedKey;
	private static volatile boolean broken;

	// the worker's picture
	private static volatile SoftView.Skin skin;
	private static boolean skinAsked;
	private static volatile float presence;
	private static volatile Picture frame;
	private static volatile long lastDraw;
	private static volatile int wantedStyle;
	private static volatile float shiftNow;
	private static Thread worker;

	private static NativeImage image;
	private static NativeImageBackedTexture texture;
	private static Picture uploaded;
	static volatile long draggedAt;

	/** A finished picture, the camera it was taken with and whether you are painted into it. */
	record Picture(int[] pixels, float[] camera, boolean figure) {
	}

	static Picture shown() {
		return uploaded;
	}

	static SoftView view() {
		return view;
	}
	private static float shift;
	private static long lastFrameNs = System.nanoTime();

	static boolean supported() {
		return !broken;
	}

	static boolean ready() {
		if (broken || Lobby.style() == 0) {
			return false;
		}
		try {
			pump();
		} catch (RuntimeException | LinkageError e) {
			fail(e);
			return false;
		}
		return view != null && frame != null;
	}

	static boolean loading() {
		// built but not drawn once yet counts too
		return !broken && Lobby.style() != 0 && (loadingKey != null || view != null && frame == null);
	}

	static void open() {
		if (broken) {
			return;
		}
		if (Lobby.style() == 0) {
			dispose();
			return;
		}
		try {
			pump();
			String id = SceneStore.current();
			SceneStore.Info info = id == null ? null : SceneStore.info(id);
			if (info == null) {
				return;
			}
			String key = id + ":" + info.savedAt();
			if (!key.equals(shownKey) && !key.equals(loadingKey) && !key.equals(failedKey)) {
				load(id, key);
			}
			wantedStyle = Lobby.style();
			lastDraw = System.nanoTime();
			loadSkin();
			startWorker();
		} catch (RuntimeException | LinkageError e) {
			fail(e);
		}
	}

	static boolean draw(DrawContext context, int width, int height, float focus) {
		if (!ready()) {
			return false;
		}
		try {
			long now = System.nanoTime();
			float dt = Math.min(0.1f, (now - lastFrameNs) / 1e9f);
			lastFrameNs = now;
			shift += ((focus - 0.5f) * 2 - shift) * Math.min(1f, dt * 4f);
			shiftNow = shift;
			Intro.frame(view);
			presence = Lobby.presence(view);
			wantedStyle = Lobby.style();
			lastDraw = now;
			LobbyPlayer.step(view.data(), view::fullAt, view.age(), dt);
			Picture latest = frame;
			if (latest != uploaded) {
				upload(latest);
			}
			// the picture covers the screen
			float scale = Math.max(width / (float) SoftView.W, height / (float) SoftView.H);
			int w = Math.round(SoftView.W * scale), h = Math.round(SoftView.H * scale);
			context.drawTexture(RenderPipelines.GUI_TEXTURED, TEXTURE, (width - w) / 2, (height - h) / 2, 0f, 0f, w, h, SoftView.W, SoftView.H, SoftView.W, SoftView.H, 0xFFFFFFFF);
			// a short fade from black so the picture never pops in
			float fade = Intro.black();
			if (fade > 0f) {
				context.fill(0, 0, width, height, Math.round(Math.min(1f, fade) * 255) << 24);
			}
			return true;
		} catch (RuntimeException | LinkageError e) {
			fail(e);
			return false;
		}
	}

	static void tick() {
		MinecraftClient client = MinecraftClient.getInstance();
		SoftCapture.tick(client);
		if (client.world != null && view != null) {
			dispose();
		}
	}

	static String sceneName() {
		SoftView v = view;
		return v == null ? "" : v.name();
	}

	static void dispose() {
		view = null;
		frame = null;
		uploaded = null;
		shownKey = null;
		if (texture != null) {
			MinecraftClient.getInstance().getTextureManager().destroyTexture(TEXTURE);
			texture = null;
			image = null;
		}
	}

	// ---- loading ----

	private static void pump() {
		SoftView p = prepared;
		if (p != null) {
			prepared = null;
			view = p;
			frame = null;
			shownKey = preparedKey;
			loadingKey = null;
		}
	}

	private static void fail(Throwable e) {
		broken = true;
		prepared = null;
		dispose();
		net.veloclient.velo.VeloClient.LOGGER.warn("[Velo] Lobby is off for this session", e);
	}

	private static void load(String id, String key) {
		loadingKey = key;
		LOADER.execute(() -> {
			try {
				SceneData data = SceneStore.load(id);
				if (data == null) {
					failedKey = key;
					SceneStore.unusable(id);
					loadingKey = null;
					return;
				}
				SoftView.Palette colors = palette(data);
				data.y = LobbyPlayer.ground(data, (x, y, z) -> colors.solid()[data.blocks[SceneData.index(x, y, z)]], true);
				SoftView next = new SoftView(data, colors);
				preparedKey = key;
				prepared = next;
			} catch (RuntimeException | LinkageError e) {
				failedKey = key;
				SceneStore.unusable(id);
				loadingKey = null;
				net.veloclient.velo.VeloClient.LOGGER.warn("[Velo] Lobby place {} can't be built", id, e);
			}
		});
	}

	/** What rays need from each block: its map colour, and whether it stops them. */
	private static SoftView.Palette palette(SceneData data) {
		int n = data.palette.length;
		int[] color = new int[n];
		boolean[] solid = new boolean[n], fluid = new boolean[n];
		SoftView.Tex[] tex = new SoftView.Tex[n];
		BlockLook looks = new BlockLook();
		for (int i = 1; i < n; i++) {
			BlockState state;
			try {
				//? if <1.21.4 {
				/*state = BlockArgumentParser.block(Registries.BLOCK.getReadOnlyWrapper(), data.palette[i], false).blockState();
				*///?} else {
				state = BlockArgumentParser.block(Registries.BLOCK, data.palette[i], false).blockState();
				//?}
			} catch (CommandSyntaxException unknown) {
				continue; // a mod's block that isn't installed any more
			}
			if (state.isAir()) {
				continue;
			}
			color[i] = state.getBlock().getDefaultMapColor().color;
			fluid[i] = !state.getFluidState().isEmpty();
			solid[i] = fluid[i] || !state.getCollisionShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN).isEmpty();
			if (fluid[i]) {
				color[i] = state.getBlock() == Blocks.LAVA ? 0xFF6A1A : 0x3F6FD8;
			}
			tex[i] = looks.of(data.palette[i]);
			if (tex[i] != null) {
				color[i] = SoftView.average(tex[i].top()); // the far ring matches the near blocks
			}
		}
		return new SoftView.Palette(color, solid, fluid, tex);
	}

	// ---- your skin ----

	// Steve at once, then the account's own skin from Mojang's public profile (offline accounts have none).
	private static void loadSkin() {
		if (skinAsked) {
			return;
		}
		skinAsked = true;
		MinecraftClient client = MinecraftClient.getInstance();
		java.util.UUID uuid = client.getSession().getUuidOrNull();
		try (java.io.InputStream in = client.getResourceManager().open(Identifier.of("minecraft", "textures/entity/player/wide/steve.png"))) {
			skin = readSkin(in, false);
		} catch (java.io.IOException | RuntimeException e) {
			net.veloclient.velo.VeloClient.LOGGER.warn("[Velo] Lobby player has no skin", e);
		}
		if (uuid == null || uuid.version() != 4) {
			return;
		}
		LOADER.execute(() -> {
			try {
				var http = java.net.http.HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(8)).build();
				String profile = http.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(
						"https://sessionserver.mojang.com/session/minecraft/profile/" + uuid.toString().replace("-", "")))
						.timeout(java.time.Duration.ofSeconds(8)).build(), java.net.http.HttpResponse.BodyHandlers.ofString()).body();
				for (var property : com.google.gson.JsonParser.parseString(profile).getAsJsonObject().getAsJsonArray("properties")) {
					var value = property.getAsJsonObject();
					if (!"textures".equals(value.get("name").getAsString())) {
						continue;
					}
					var found = com.google.gson.JsonParser.parseString(new String(java.util.Base64.getDecoder().decode(value.get("value").getAsString()),
							java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonObject("textures").getAsJsonObject("SKIN");
					boolean slim = found.has("metadata") && "slim".equals(found.getAsJsonObject("metadata").get("model").getAsString());
					try (java.io.InputStream in = http.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(found.get("url").getAsString()
							.replace("http://", "https://"))).timeout(java.time.Duration.ofSeconds(8)).build(), java.net.http.HttpResponse.BodyHandlers.ofInputStream()).body()) {
						skin = readSkin(in, slim);
					}
				}
			} catch (java.io.IOException | RuntimeException e) {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] Lobby player wears the default skin: {}", e.toString());
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		});
	}

	private static SoftView.Skin readSkin(java.io.InputStream in, boolean slim) throws java.io.IOException {
		var image = javax.imageio.ImageIO.read(in);
		if (image == null || image.getWidth() != 64 || image.getHeight() != 64 && image.getHeight() != 32) {
			throw new java.io.IOException("not a skin");
		}
		int[] argb = new int[64 * 64];
		image.getRGB(0, 0, 64, image.getHeight(), argb, 0, 64);
		if (image.getHeight() == 32) {
			// old skins: the left arm and leg are the right ones again
			for (int y = 0; y < 16; y++) {
				System.arraycopy(argb, (16 + y) * 64, argb, (48 + y) * 64 + 16, 16);
				System.arraycopy(argb, (16 + y) * 64 + 40, argb, (48 + y) * 64 + 32, 16);
			}
		}
		return new SoftView.Skin(argb, slim);
	}

	// ---- the picture ----

	private static void startWorker() {
		if (worker != null && worker.isAlive()) {
			return;
		}
		worker = new Thread(() -> {
			try {
				while (!broken) {
					SoftView v = view;
					if (v == null || System.nanoTime() - lastDraw > 3_000_000_000L) {
						if (v == null && System.nanoTime() - lastDraw > 20_000_000_000L) {
							return;
						}
						Thread.sleep(150);
						continue;
					}
					long start = System.nanoTime();
					SoftView.Skin wears = Lobby.figureOutside() ? null : skin;
					int[] pixels = v.render(wantedStyle, v.age(), shiftNow, wears, presence);
					frame = new Picture(pixels, v.lastCamera, wears != null);
					long took = (System.nanoTime() - start) / 1_000_000L;
					boolean dragging = start - draggedAt < 600_000_000L || Intro.running();
					Thread.sleep(dragging ? Math.max(2, 33 - took) : Math.max(15, 90 - took));
				}
			} catch (InterruptedException | RuntimeException e) {
				if (e instanceof RuntimeException) {
					net.veloclient.velo.VeloClient.LOGGER.warn("[Velo] Lobby picture failed", e);
					broken = true;
				}
			}
		}, "Velo lobby picture");
		worker.setDaemon(true);
		worker.setPriority(Thread.MIN_PRIORITY + 1);
		worker.start();
	}

	private static void upload(Picture pixels) {
		if (texture == null) {
			image = new NativeImage(SoftView.W, SoftView.H, false);
			texture = new SmoothTexture(image);
			MinecraftClient.getInstance().getTextureManager().registerTexture(TEXTURE, texture);
		}
		for (int y = 0; y < SoftView.H; y++) {
			for (int x = 0; x < SoftView.W; x++) {
				image.setColorArgb(x, y, pixels.pixels()[y * SoftView.W + x]);
			}
		}
		texture.upload();
		uploaded = pixels;
	}

	/** Sampled bilinearly: the picture is small and stretched over the screen. */
	private static final class SmoothTexture extends NativeImageBackedTexture {
		SmoothTexture(NativeImage image) {
			//? if <1.21.5 {
			/*super(image);
			*///?} else {
			super(() -> "velo lobby", image);
			//?}
			//? if <1.21.11 {
			/*setFilter(true, false);
			*///?} else {
			this.sampler = com.mojang.blaze3d.systems.RenderSystem.getSamplerCache().get(com.mojang.blaze3d.textures.FilterMode.LINEAR);
			//?}
		}
	}
}
//?}
