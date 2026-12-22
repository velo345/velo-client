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
	private static volatile int[] frame;
	private static volatile long lastDraw;
	private static volatile int wantedStyle;
	private static volatile float shiftNow;
	private static Thread worker;

	private static NativeImage image;
	private static NativeImageBackedTexture texture;
	private static int[] uploaded;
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
			wantedStyle = Lobby.style();
			lastDraw = now;
			int[] latest = frame;
			if (latest != uploaded) {
				upload(latest);
			}
			// the picture covers the screen
			float scale = Math.max(width / (float) SoftView.W, height / (float) SoftView.H);
			int w = Math.round(SoftView.W * scale), h = Math.round(SoftView.H * scale);
			context.drawTexture(RenderPipelines.GUI_TEXTURED, TEXTURE, (width - w) / 2, (height - h) / 2, 0f, 0f, w, h, SoftView.W, SoftView.H, SoftView.W, SoftView.H, 0xFFFFFFFF);
			// a short fade from black so the picture never pops in
			float fade = 1f - view.age() / 0.9f;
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
					loadingKey = null;
					return;
				}
				SoftView next = new SoftView(data, palette(data));
				preparedKey = key;
				prepared = next;
			} catch (RuntimeException | LinkageError e) {
				failedKey = key;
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
		}
		return new SoftView.Palette(color, solid, fluid);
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
					frame = v.render(wantedStyle, v.age(), shiftNow);
					long took = (System.nanoTime() - start) / 1_000_000L;
					Thread.sleep(Math.max(15, 90 - took));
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

	private static void upload(int[] pixels) {
		if (texture == null) {
			image = new NativeImage(SoftView.W, SoftView.H, false);
			texture = new SmoothTexture(image);
			MinecraftClient.getInstance().getTextureManager().registerTexture(TEXTURE, texture);
		}
		for (int y = 0; y < SoftView.H; y++) {
			for (int x = 0; x < SoftView.W; x++) {
				image.setColorArgb(x, y, pixels[y * SoftView.W + x]);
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
