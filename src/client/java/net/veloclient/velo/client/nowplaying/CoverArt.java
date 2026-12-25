package net.veloclient.velo.client.nowplaying;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

/**
 * The current song's cover as a GUI texture, plus the one before it so a song change can crossfade. Also picks the
 * cover's most vivid color, which tints the popup and the controls, and a soft four-colour palette for backgrounds.
 * Decoding goes through the JDK (covers are mostly JPEG; Minecraft's loader only reads PNG) on a virtual thread; only
 * registering runs on the render thread.
 *
 * <p>Each cover is uploaded twice, once with rounded corners and once as a circle, both cut into the alpha when it's
 * decoded - drawing a rounded cover is then one plain blit per frame, no masks or copies.
 */
public final class CoverArt {

	/** Big enough for 1:1 pixels at GUI scale 4+ (96 got upscaled with nearest sampling - blocky covers). */
	private static final int SIZE = 256;
	/** Corner radius of the rounded cover, as a share of its side (a 40 px cover: 4.4 px). */
	private static final float CORNER = 0.11f;
	private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(6))
			.followRedirects(HttpClient.Redirect.NORMAL).build();

	/** One cover as the GUI draws it: rounded and round textures, its accent and its background palette. */
	private record Art(Identifier square, Identifier round, int color, int[] mood) {
	}

	private static String wanted;
	private static Art current;
	private static Art previous;
	private static Art sample;
	private static long swappedAt;
	private static int serial;

	private CoverArt() {
	}

	/** Render thread: makes sure {@code art} (a path or URL, may be null) is what's loading or shown. */
	static void want(String art) {
		String key = art == null ? "" : art;
		if (key.equals(wanted)) {
			// a failed load (file still being written, a network hiccup) is tried again a few times, not given up for
			// the whole song - that left Windows players without a cover now and then
			if (!failedKey.equals(key) || failures >= 5 || System.nanoTime() < retryAt) {
				return;
			}
		} else {
			failedKey = "";
			failures = 0;
		}
		wanted = key;
		if (art == null) {
			swap(null);
			return;
		}
		int mine = ++serial;
		Thread.ofVirtual().name("velo-cover").start(() -> {
			try {
				byte[] bytes;
				if (art.startsWith("http://") || art.startsWith("https://")) {
					HttpResponse<java.io.InputStream> response = HTTP.send(HttpRequest.newBuilder(URI.create(art)).timeout(Duration.ofSeconds(10)).GET().build(),
							HttpResponse.BodyHandlers.ofInputStream());
					try (java.io.InputStream in = response.body()) {
						bytes = in.readNBytes((8 << 20) + 1);
					}
					if (response.statusCode() >= 400 || bytes.length > 8 << 20) {
						failed(art, mine);
						return;
					}
				} else {
					bytes = Files.readAllBytes(Path.of(art));
				}
				BufferedImage image = ImageIO.read(new ByteArrayInputStream(bytes));
				if (image == null) {
					failed(art, mine);
					return;
				}
				BufferedImage square = square(image);
				int color = vivid(square);
				int[] mood = mood(square);
				NativeImage rounded = toNative(square, SIZE * CORNER);
				NativeImage round = toNative(square, SIZE / 2f);
				MinecraftClient.getInstance().execute(() -> {
					if (mine != serial) {
						rounded.close();
						round.close();
						return;
					}
					swap(register("cover_" + mine, rounded, round, color, mood));
				});
			} catch (Exception e) {
				// No cover for now: the popup shows its placeholder note, and want() tries again shortly.
				failed(art, mine);
			}
		});
	}

	private static String failedKey = "";
	private static int failures;
	private static long retryAt;

	/** Any thread: marks this load as failed so the next want() for the same cover retries after a short pause. */
	private static void failed(String art, int mine) {
		MinecraftClient.getInstance().execute(() -> {
			if (mine != serial) {
				return;
			}
			if (!failedKey.equals(art)) {
				failedKey = art;
				failures = 0;
			}
			failures++;
			retryAt = System.nanoTime() + 600_000_000L * failures;
		});
	}

	private static Art register(String name, NativeImage rounded, NativeImage round, int color, int[] mood) {
		Identifier square = Identifier.of("velo-client", "nowplaying/" + name);
		Identifier circle = Identifier.of("velo-client", "nowplaying/" + name + "_round");
		MinecraftClient.getInstance().getTextureManager().registerTexture(square, new SmoothCover(rounded));
		MinecraftClient.getInstance().getTextureManager().registerTexture(circle, new SmoothCover(round));
		return new Art(square, circle, color, mood);
	}

	private static void destroy(Art art) {
		if (art != null) {
			MinecraftClient.getInstance().getTextureManager().destroyTexture(art.square());
			MinecraftClient.getInstance().getTextureManager().destroyTexture(art.round());
		}
	}

	private static void swap(Art art) {
		destroy(previous);
		previous = current;
		current = art;
		swappedAt = System.nanoTime();
	}

	static void release() {
		destroy(current);
		destroy(previous);
		current = previous = null;
		wanted = null;
		serial++;
	}

	/** 0..1 through the crossfade from the previous cover to this one. */
	private static float fade() {
		return Math.min(1f, (System.nanoTime() - swappedAt) / 350_000_000f);
	}

	public static boolean has() {
		return current != null || previous != null && fade() < 1f;
	}

	/** The cover's accent, crossfading with the cover; {@code fallback} when there's none. */
	public static int color(int fallback) {
		int to = current != null && current.color() != 0 ? current.color() : fallback;
		int from = previous != null && previous.color() != 0 ? previous.color() : fallback;
		float t = fade();
		return t >= 1f ? to : net.veloclient.velo.client.gui.widget.VeloAnim.lerpArgb(from, to, t);
	}

	/**
	 * The cover's background palette, crossfading with the cover: top-left, top-right, bottom-left, bottom-right (its
	 * quadrants averaged and darkened - the cover blurred all the way out). {@code fallback} (opaque) where there's none.
	 */
	public static void mood(int[] out, int fallback) {
		float t = fade();
		for (int i = 0; i < 4; i++) {
			int to = current != null ? current.mood()[i] : fallback;
			int from = previous != null ? previous.mood()[i] : fallback;
			out[i] = t >= 1f ? to : net.veloclient.velo.client.gui.widget.VeloAnim.lerpArgb(from, to, t);
		}
	}

	/** Draws the cover with rounded corners (crossfading on a song change), {@code alpha} 0..1. Nothing without a cover. */
	public static void draw(DrawContext context, int x, int y, int size, float alpha) {
		draw(context, x, y, size, alpha, false);
	}

	/** {@link #draw}, as a circle when {@code round}. */
	public static void draw(DrawContext context, int x, int y, int size, float alpha, boolean round) {
		float t = fade();
		if (previous != null && t < 1f) {
			blit(context, round ? previous.round() : previous.square(), x, y, size, alpha);
		}
		if (current != null) {
			blit(context, round ? current.round() : current.square(), x, y, size, alpha * t);
		}
	}

	// ---- The sample cover: the HUD editor and previews show an example song with it (drawn here, never downloaded) ----

	private static Art sample() {
		if (sample == null) {
			BufferedImage image = sampleImage();
			sample = register("sample", toNative(image, SIZE * CORNER), toNative(image, SIZE / 2f), vivid(image), mood(image));
		}
		return sample;
	}

	public static void drawSample(DrawContext context, int x, int y, int size, float alpha, boolean round) {
		Art art = sample();
		blit(context, round ? art.round() : art.square(), x, y, size, alpha);
	}

	public static int sampleColor() {
		return sample().color();
	}

	public static void sampleMood(int[] out) {
		System.arraycopy(sample().mood(), 0, out, 0, 4);
	}

	/** Dusk in a synth-pop cover's colours: violet sky, a striped sun, a magenta grid. */
	private static BufferedImage sampleImage() {
		BufferedImage image = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = image.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setPaint(new java.awt.GradientPaint(0, 0, new java.awt.Color(0x1A1240), 0, 176, new java.awt.Color(0xB8336E)));
		g.fillRect(0, 0, SIZE, 176);
		g.setPaint(new java.awt.GradientPaint(0, 70, new java.awt.Color(0xFFD36A), 0, 176, new java.awt.Color(0xFF4F7B)));
		g.fillOval(68, 56, 120, 120);
		g.setColor(new java.awt.Color(0xA4306C));
		for (int i = 0; i < 5; i++) {
			g.fillRect(60, 128 + i * 10, 136, 2 + i);
		}
		g.setColor(new java.awt.Color(0x120A2C));
		g.fillRect(0, 176, SIZE, SIZE - 176);
		g.setColor(new java.awt.Color(0xE04FD0));
		g.setStroke(new java.awt.BasicStroke(2f));
		for (int i = 0; i < 6; i++) {
			int y = 176 + (int) (Math.pow(i / 5.0, 1.6) * 80);
			g.drawLine(0, y, SIZE, y);
		}
		for (int i = -6; i <= 6; i++) {
			g.drawLine(128 + i * 14, 176, 128 + i * 60, SIZE);
		}
		g.dispose();
		return image;
	}

	private static void blit(DrawContext context, Identifier id, int x, int y, int size, float alpha) {
		int a = Math.round(Math.max(0, Math.min(1, alpha)) * 255);
		if (a <= 0) {
			return;
		}
		context.drawTexture(RenderPipelines.GUI_TEXTURED, id, x, y, 0f, 0f, size, size, SIZE, SIZE, SIZE, SIZE, (a << 24) | 0xFFFFFF);
	}

	private static BufferedImage square(BufferedImage image) {
		int side = Math.min(image.getWidth(), image.getHeight());
		int sx = (image.getWidth() - side) / 2;
		int sy = (image.getHeight() - side) / 2;
		// Halve in steps first: one bicubic step from a 640+ px cover down to SIZE aliases (sparkly edges).
		while (side >= SIZE * 4) {
			int half = side / 2;
			BufferedImage step = new BufferedImage(half, half, BufferedImage.TYPE_INT_ARGB);
			Graphics2D hg = step.createGraphics();
			hg.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
			hg.drawImage(image, 0, 0, half, half, sx, sy, sx + side, sy + side, null);
			hg.dispose();
			image = step;
			side = half;
			sx = 0;
			sy = 0;
		}
		BufferedImage out = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = out.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
		g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
		g.drawImage(image, 0, 0, SIZE, SIZE, sx, sy, sx + side, sy + side, null);
		g.dispose();
		return out;
	}

	/** The cover's most vivid color, by saturation-weighted buckets, brightened enough to glow on a dark panel. */
	private static int vivid(BufferedImage image) {
		int[] px = image.getRGB(0, 0, SIZE, SIZE, null, 0, SIZE);
		float[] weight = new float[36];
		float[][] sum = new float[36][3];
		float[] hsb = new float[3];
		for (int i = 0; i < px.length; i += 3) {
			int r = px[i] >> 16 & 0xFF;
			int gr = px[i] >> 8 & 0xFF;
			int b = px[i] & 0xFF;
			java.awt.Color.RGBtoHSB(r, gr, b, hsb);
			if (hsb[2] < 0.18f) {
				continue;
			}
			float w = hsb[1] * hsb[1] * hsb[2];
			int bucket = Math.min(35, (int) (hsb[0] * 36));
			weight[bucket] += w;
			sum[bucket][0] += r * w;
			sum[bucket][1] += gr * w;
			sum[bucket][2] += b * w;
		}
		int best = 0;
		for (int i = 1; i < 36; i++) {
			if (weight[i] > weight[best]) {
				best = i;
			}
		}
		if (weight[best] < 0.5f) {
			return 0;
		}
		int r = Math.round(sum[best][0] / weight[best]);
		int gr = Math.round(sum[best][1] / weight[best]);
		int b = Math.round(sum[best][2] / weight[best]);
		java.awt.Color.RGBtoHSB(r, gr, b, hsb);
		int rgb = java.awt.Color.HSBtoRGB(hsb[0], Math.min(0.85f, Math.max(0.45f, hsb[1])), Math.max(0.82f, hsb[2]));
		return 0xFF000000 | rgb & 0xFFFFFF;
	}

	/**
	 * Four background colours from the cover's quadrants: averaged (the cover blurred all the way out), then darkened so
	 * white text stays readable on them over any world, keeping the hue.
	 */
	private static int[] mood(BufferedImage image) {
		int[] px = image.getRGB(0, 0, SIZE, SIZE, null, 0, SIZE);
		int[] out = new int[4];
		float[] hsb = new float[3];
		int half = SIZE / 2;
		for (int q = 0; q < 4; q++) {
			int x0 = (q & 1) * half;
			int y0 = (q >> 1) * half;
			long r = 0;
			long gr = 0;
			long b = 0;
			int n = 0;
			for (int y = y0; y < y0 + half; y += 4) {
				for (int x = x0; x < x0 + half; x += 4) {
					int c = px[y * SIZE + x];
					r += c >> 16 & 0xFF;
					gr += c >> 8 & 0xFF;
					b += c & 0xFF;
					n++;
				}
			}
			java.awt.Color.RGBtoHSB((int) (r / n), (int) (gr / n), (int) (b / n), hsb);
			int rgb = java.awt.Color.HSBtoRGB(hsb[0], Math.min(0.6f, hsb[1] * 0.85f), 0.12f + 0.16f * hsb[2]);
			out[q] = 0xFF000000 | rgb & 0xFFFFFF;
		}
		return out;
	}

	/** Covers are photos: sampled bilinearly they stay smooth at any HUD scale (nearest made them blocky). */
	private static final class SmoothCover extends NativeImageBackedTexture {
		SmoothCover(NativeImage image) {
			//? if <1.21.5 {
			/*super(image);
			*///?} else {
			super(() -> "velo cover", image);
			//?}
			//? if <1.21.11 {
			/*setFilter(true, false);
			*///?} else if <26.1 {
			this.sampler = com.mojang.blaze3d.systems.RenderSystem.getSamplerCache().get(com.mojang.blaze3d.textures.FilterMode.LINEAR);
			//?} else {
			/*this.sampler = com.mojang.blaze3d.systems.RenderSystem.getSamplerCache().getClampToEdge(com.mojang.blaze3d.textures.FilterMode.LINEAR);
			*///?}
		}
	}

	/**
	 * The cover as a texture with its corners cut into the alpha (radius {@code corner} texels; SIZE / 2 = a circle),
	 * anti-aliased over one texel.
	 */
	private static NativeImage toNative(BufferedImage image, float corner) {
		int[] argb = image.getRGB(0, 0, SIZE, SIZE, null, 0, SIZE);
		NativeImage nativeImage = new NativeImage(SIZE, SIZE, false);
		float inner = SIZE / 2f - corner;
		for (int y = 0; y < SIZE; y++) {
			float qy = Math.max(0f, Math.abs(y + 0.5f - SIZE / 2f) - inner);
			for (int x = 0; x < SIZE; x++) {
				float qx = Math.max(0f, Math.abs(x + 0.5f - SIZE / 2f) - inner);
				float coverage = qx == 0f || qy == 0f ? Math.max(0f, Math.min(1f, corner - Math.max(qx, qy) + 0.5f))
						: Math.max(0f, Math.min(1f, corner - (float) Math.sqrt(qx * qx + qy * qy) + 0.5f));
				int a = Math.round(coverage * 255);
				nativeImage.setColorArgb(x, y, a << 24 | argb[y * SIZE + x] & 0xFFFFFF);
			}
		}
		return nativeImage;
	}
}
