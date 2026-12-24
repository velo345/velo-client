package net.veloclient.legacy.menu;

import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.render.texture.DynamicTexture;
import net.veloclient.legacy.VeloLegacy;
import net.veloclient.legacy.clips.ClipLibrary;
import net.veloclient.legacy.clips.Clips;
import net.veloclient.legacy.clips.ClipsModule;
import net.veloclient.legacy.ui.Gfx;
import net.veloclient.legacy.ui.Icons;
import net.veloclient.velo.client.clips.FfmpegTool;
import net.veloclient.velo.client.clips.MjpegAvi;
import net.veloclient.velo.client.clips.core.VideoPlayer;
import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** The clip library: every saved clip, and one of them to play, trim or delete. */
public final class ClipsScreen extends VeloPanel {

	private static final class Thumb {
		private volatile BufferedImage image;
		private boolean loading;
		private DynamicTexture texture;
	}

	private static final ExecutorService LOADER = new ThreadPoolExecutor(0, 1, 5, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), r -> {
		Thread t = new Thread(r, "velo-clips-thumbs");
		t.setDaemon(true);
		t.setPriority(Thread.MIN_PRIORITY);
		return t;
	});

	private final Map<Path, Thumb> thumbs = new HashMap<>();
	private final Scroll grid = list();
	private List<ClipLibrary.Entry> clips = List.of();
	private long listedAt;

	// the opened clip
	private ClipLibrary.Entry open;
	private volatile VideoPlayer player;
	/** MJPEG AVI without FFmpeg: the frames themselves. */
	private volatile MjpegAvi.Clip avi;
	private volatile String openProblem;
	/** Bumped on every open/close: a slow load for an earlier clip is thrown away. */
	private volatile int generation;
	private int texture;
	private int textureW;
	private int textureH;
	private ByteBuffer pixels;
	private double aviAt;
	private long aviClock;
	private boolean aviPlaying;
	private int aviShown = -1;
	private double from;
	private double to;
	private int drag; // 1 start mark, 2 end mark, 3 playhead
	private float barX;
	private float barY;
	private float barW;
	private volatile boolean trimming;
	private volatile String trimResult;
	private boolean muted = Boolean.getBoolean("velo.clips.mute");

	public ClipsScreen(Screen parent) {
		super(parent, "Clips");
	}

	@Override
	public void removed() {
		super.removed();
		closeClip();
		for (Thumb t : thumbs.values()) {
			if (t.texture != null) {
				GlStateManager.deleteTextures(t.texture.getGlId());
			}
		}
		thumbs.clear();
		listedAt = 0;
	}

	@Override
	void back() {
		if (open != null) {
			closeClip();
		} else {
			super.back();
		}
	}

	private void refresh() {
		if (System.currentTimeMillis() - listedAt > 1500) {
			listedAt = System.currentTimeMillis();
			clips = ClipLibrary.list();
		}
	}

	@Override
	void header(float right, float cy) {
		button(right - 82f, cy - 12f, 82f, 24f, "Open folder", Style.PLAIN, this::openFolder);
		ClipsModule module = ClipsModule.get();
		if (open == null && module != null) {
			button(right - 154f, cy - 12f, 66f, 24f, "Settings", Style.PLAIN, () -> minecraft.openScreen(new DrawerScreen(module)));
			button(right - 236f, cy - 12f, 76f, 24f, module.enabled() ? "Turn off" : "Turn on", module.enabled() ? Style.PLAIN : Style.PRIMARY,
					() -> module.setEnabled(!module.enabled()));
		}
	}

	@Override
	void content(float x, float y, float w, float h) {
		if (trimResult != null) {
			toast(trimResult.startsWith("Saved"), trimResult);
			trimResult = null;
			listedAt = 0;
		}
		if (open != null) {
			detail(x, y, w, h);
		} else {
			library(x, y, w, h);
		}
	}

	private void library(float x, float y, float w, float h) {
		refresh();
		ClipsModule module = ClipsModule.get();
		String state;
		if (module == null || !module.enabled()) {
			state = "Clips are off - turn them on to keep a replay buffer.";
		} else if (!Clips.status().isEmpty()) {
			state = Clips.status();
		} else {
			state = String.format(Locale.ROOT, "Recording - %.0f s buffered%s. Press %s to save.", Clips.bufferedSeconds(),
					Clips.graphicsCard() ? " on the graphics card" : "", Keyboard.getKeyName(module.saveKey.value));
		}
		text(S(), S().fit(state, w - 8f), x + 4f, y + 10f, TEXT_2);
		float top = y + 24f;
		float viewH = h - 24f;
		if (clips.isEmpty()) {
			Icons.nav("d_video", x + w / 2f - 14f, top + viewH / 2f - 34f, 28f, TEXT_3);
			centred(B(), "No clips yet", x + w / 2f, top + viewH / 2f + 8f, TEXT_1);
			centred(S(), "Saved clips show up here.", x + w / 2f, top + viewH / 2f + 26f, TEXT_3);
			return;
		}
		int columns = Math.max(2, (int) (w / 230f));
		float gap = 10f;
		float cw = (w - gap * (columns - 1)) / columns;
		float th = cw * 9f / 16f;
		float ch = th + 36f;
		int rows = (clips.size() + columns - 1) / columns;
		float first = beginScroll(grid, x, top, w, viewH, rows * (ch + gap) - gap);
		SimpleDateFormat date = new SimpleDateFormat("d MMM yyyy, HH:mm", Locale.ENGLISH);
		for (int i = 0; i < clips.size(); i++) {
			ClipLibrary.Entry clip = clips.get(i);
			float cx = x + (i % columns) * (cw + gap);
			float cy = first + (i / columns) * (ch + gap);
			if (cy + ch < top || cy > top + viewH) {
				continue;
			}
			Gfx.round(cx, cy, cw, ch, 12f, hovered(cx, cy, cw, ch) ? 0x22FFFFFF : CARD);
			Gfx.round(cx + 4f, cy + 4f, cw - 8f, th - 4f, 9f, 0xFF0B0B0D);
			Thumb thumb = thumb(clip.file());
			if (thumb.texture != null) {
				fitted(thumb.texture.getGlId(), thumb.image.getWidth(), thumb.image.getHeight(), cx + 6f, cy + 6f, cw - 12f, th - 8f);
			} else {
				Icons.nav("d_video", cx + cw / 2f - 9f, cy + th / 2f - 9f, 18f, TEXT_3);
			}
			text(B(), B().fit(date.format(new Date(clip.created())), cw - 16f), cx + 9f, cy + th + 11f, TEXT_1);
			String about = (clip.seconds() > 0 ? time(clip.seconds()) + "  ·  " : "") + (clip.height() > 0 ? clip.height() + "p  ·  " : "")
					+ String.format(Locale.ROOT, "%.1f MB", clip.size() / 1_048_576.0);
			text(S(), S().fit(about, cw - 16f), cx + 9f, cy + th + 25f, TEXT_3);
			click(cx, cy, cw, ch, () -> openClip(clip));
		}
		endScroll();
	}

	private Thumb thumb(Path clip) {
		Thumb t = thumbs.computeIfAbsent(clip, k -> new Thumb());
		if (t.texture == null) {
			BufferedImage image = t.image;
			if (image != null) {
				t.texture = new DynamicTexture(image);
			} else if (!t.loading) {
				Path jpg = ClipLibrary.sibling(clip, ".jpg");
				if (Files.isRegularFile(jpg)) {
					t.loading = true;
					LOADER.execute(() -> {
						try (java.io.InputStream in = Files.newInputStream(jpg)) {
							t.image = ImageIO.read(in);
						} catch (IOException e) {
							VeloLegacy.LOGGER.debug("Clip thumbnail unreadable: {}", jpg, e);
						}
					});
				}
			}
		}
		return t;
	}

	private static void fitted(int glId, int tw, int th, float x, float y, float w, float h) {
		float scale = Math.min(w / tw, h / th);
		Gfx.texture(glId, x + (w - tw * scale) / 2f, y + (h - th * scale) / 2f, tw * scale, th * scale, WHITE);
	}

	// ---------------------------------------------------------------- one clip

	private void openClip(ClipLibrary.Entry clip) {
		closeClip();
		open = clip;
		from = 0;
		to = 0;
		int mine = generation;
		Thread load = new Thread(() -> load(clip.file(), mine), "velo-clips-open");
		load.setDaemon(true);
		load.start();
	}

	private void load(Path file, int mine) {
		try {
			Path ffmpeg = FfmpegTool.binary();
			if (ffmpeg != null) {
				VideoPlayer p = VideoPlayer.open(ffmpeg, file.toString(), 1280, VideoPlayer.Pixels.BGRA);
				synchronized (this) {
					if (mine != generation) {
						p.release();
						return;
					}
					p.setMuted(muted);
					player = p;
				}
				p.play();
			} else if (file.getFileName().toString().endsWith(".avi")) {
				MjpegAvi.Clip read = MjpegAvi.read(file);
				synchronized (this) {
					if (mine == generation) {
						avi = read;
					}
				}
			} else {
				openProblem = "Playing this clip needs FFmpeg.";
			}
		} catch (Exception e) {
			VeloLegacy.LOGGER.warn("Couldn't open {}", file, e);
			openProblem = "This clip can't be played.";
		}
	}

	private synchronized void closeClip() {
		generation++;
		open = null;
		avi = null;
		openProblem = null;
		aviAt = 0;
		aviPlaying = false;
		aviShown = -1;
		drag = 0;
		VideoPlayer p = player;
		player = null;
		if (p != null) {
			p.release();
		}
		if (texture != 0) {
			GlStateManager.deleteTextures(texture);
			texture = 0;
		}
		textureW = textureH = 0;
	}

	private double duration() {
		VideoPlayer p = player;
		MjpegAvi.Clip a = avi;
		return p != null ? p.duration() : a != null ? a.seconds() : 0;
	}

	private double position() {
		VideoPlayer p = player;
		return p != null ? p.position() : aviAt;
	}

	private boolean playing() {
		VideoPlayer p = player;
		return p != null ? p.playing() : aviPlaying;
	}

	private void toggle() {
		VideoPlayer p = player;
		if (p != null) {
			p.toggle();
		} else if (avi != null) {
			aviPlaying = !aviPlaying;
			aviClock = System.nanoTime();
			if (aviPlaying && aviAt >= to - 0.05) {
				aviAt = from;
			}
		}
	}

	private void seek(double at) {
		VideoPlayer p = player;
		if (p != null) {
			p.seek(at);
		} else {
			aviAt = at;
		}
	}

	/** The newest picture into {@link #texture}. */
	private void advance() {
		VideoPlayer p = player;
		if (p != null) {
			VideoPlayer.Frame frame = p.frame();
			if (frame != null) {
				if (pixels == null || pixels.capacity() < frame.data.length) {
					pixels = ByteBuffer.allocateDirect(frame.data.length).order(ByteOrder.nativeOrder());
				}
				pixels.clear();
				pixels.put(frame.data).flip();
				upload(frame.width, frame.height);
				p.recycle(frame);
			}
			return;
		}
		MjpegAvi.Clip a = avi;
		if (a == null || a.frames().isEmpty()) {
			return;
		}
		long now = System.nanoTime();
		if (aviPlaying) {
			aviAt += (now - aviClock) / 1e9;
			aviClock = now;
			if (aviAt >= to) {
				aviAt = to;
				aviPlaying = false;
			}
		}
		int index = Math.max(0, Math.min(a.frames().size() - 1, (int) (aviAt * a.fps())));
		if (index != aviShown) {
			aviShown = index;
			try {
				BufferedImage image = ImageIO.read(new ByteArrayInputStream(a.frames().get(index)));
				int w = image.getWidth();
				int h = image.getHeight();
				int[] argb = image.getRGB(0, 0, w, h, null, 0, w);
				if (pixels == null || pixels.capacity() < w * h * 4) {
					pixels = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder());
				}
				pixels.clear();
				pixels.asIntBuffer().put(argb);
				pixels.limit(w * h * 4);
				upload(w, h);
			} catch (IOException e) {
				openProblem = "This clip can't be played.";
			}
		}
	}

	private void upload(int w, int h) {
		boolean fresh = texture == 0 || w != textureW || h != textureH;
		if (texture == 0) {
			texture = GlStateManager.genTextures();
		}
		GlStateManager.bindTexture(texture);
		GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 4);
		GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, 0);
		GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, 0);
		GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS, 0);
		if (fresh) {
			GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
			GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
			GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, w, h, 0, GL12.GL_BGRA, GL12.GL_UNSIGNED_INT_8_8_8_8_REV, pixels);
			textureW = w;
			textureH = h;
		} else {
			GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, w, h, GL12.GL_BGRA, GL12.GL_UNSIGNED_INT_8_8_8_8_REV, pixels);
		}
	}

	private void detail(float x, float y, float w, float h) {
		ClipLibrary.Entry clip = open;
		double length = duration();
		if (to <= 0 && length > 0) {
			to = length;
		}
		advance();
		float videoH = h - 74f;
		Gfx.round(x, y, w, videoH, 12f, 0xFF08080A);
		if (texture != 0) {
			fitted(texture, textureW, textureH, x + 4f, y + 4f, w - 8f, videoH - 8f);
		} else {
			centred(S(), openProblem != null ? openProblem : "Loading...", x + w / 2f, y + videoH / 2f, TEXT_2);
		}
		click(x, y, w, videoH, this::toggle);

		barX = x + 6f;
		barW = w - 12f;
		barY = y + videoH + 18f;
		Gfx.round(barX, barY - 2f, barW, 4f, 2f, 0x2EFFFFFF);
		if (length > 0) {
			float a = barX + (float) (from / length) * barW;
			float b = barX + (float) (to / length) * barW;
			Gfx.round(a, barY - 2f, Math.max(0f, b - a), 4f, 2f, 0xB8FFFFFF);
			Gfx.round(a - 3f, barY - 9f, 6f, 18f, 3f, WHITE);
			Gfx.round(b - 3f, barY - 9f, 6f, 18f, 3f, WHITE);
			Gfx.circle(barX + (float) (Math.min(position(), length) / length) * barW, barY, 5f, RED);
		}

		float by = y + h - 30f;
		boolean ready = length > 0;
		button(x, by, 66f, 26f, playing() ? "Pause" : "Play", Style.PRIMARY, ready ? this::toggle : null);
		button(x + 72f, by, 60f, 26f, muted ? "Unmute" : "Mute", Style.PLAIN, () -> {
			muted = !muted;
			VideoPlayer p = player;
			if (p != null) {
				p.setMuted(muted);
			}
		});
		String marks = ready ? time(position()) + " / " + time(length) + "   keep " + time(from) + " - " + time(to) : "";
		text(Mo(), marks, x + 144f, by + 13f, TEXT_2);
		boolean cut = ready && (from > 0.1 || to < length - 0.1);
		button(x + w - 232f, by, 86f, 26f, trimming ? "Saving..." : "Save trim", Style.PLAIN, cut && !trimming ? this::trim : null);
		button(x + w - 140f, by, 68f, 26f, "Delete", Style.DANGER, () -> confirm("Delete this clip?", clip.name(), "Delete", () -> {
			Path file = clip.file();
			closeClip();
			boolean gone = ClipLibrary.delete(file);
			Thumb t = thumbs.remove(file);
			if (t != null && t.texture != null) {
				GlStateManager.deleteTextures(t.texture.getGlId());
			}
			listedAt = 0;
			toast(gone, gone ? "Clip deleted" : "Couldn't delete the clip");
		}));
		if (FfmpegTool.binary() == null) {
			button(x + w - 66f, by, 66f, 26f, "Get FFmpeg", Style.PLAIN, FfmpegTool.downloading() ? null : () -> FfmpegTool.ensure(problem -> {
				trimResult = problem == null ? "Saved FFmpeg - open the clip again" : problem;
			}));
		}
	}

	private void trim() {
		trimming = true;
		double a = from;
		double b = to;
		Path file = open.file();
		FfmpegTool.ensure(problem -> {
			if (problem != null) {
				trimming = false;
				trimResult = problem;
				return;
			}
			ClipLibrary.trim(file, a, b, out -> {
				trimming = false;
				trimResult = out != null ? "Saved the trimmed clip as a new one" : "Trimming failed";
			});
		});
	}

	private void openFolder() {
		try {
			Path dir = ClipLibrary.dir();
			Files.createDirectories(dir);
			String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
			new ProcessBuilder(os.contains("win") ? "explorer" : os.contains("mac") ? "open" : "xdg-open", dir.toString()).inheritIO().start();
		} catch (IOException e) {
			VeloLegacy.LOGGER.warn("Couldn't open the clips folder", e);
			toast(false, "Couldn't open the folder");
		}
	}

	private static String time(double seconds) {
		int s = (int) Math.round(seconds);
		return String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
	}

	// ---------------------------------------------------------------- the headless tour (dev.ClipTour)

	public void openNewest() {
		listedAt = 0;
		refresh();
		if (!clips.isEmpty()) {
			openClip(clips.get(0));
		}
	}

	public void trimFirstSeconds(double a, double b) {
		if (open == null) {
			return;
		}
		from = a;
		to = Math.min(b, duration());
		trim();
	}

	// ---------------------------------------------------------------- input

	@Override
	protected void mouseClicked(int mouseX, int mouseY, int button) {
		double length = duration();
		if (button == 0 && open != null && length > 0 && mv >= barY - 11f && mv <= barY + 11f && mu >= barX - 6f && mu <= barX + barW + 6f) {
			float a = barX + (float) (from / length) * barW;
			float b = barX + (float) (to / length) * barW;
			drag = Math.abs(mu - a) <= 6f ? 1 : Math.abs(mu - b) <= 6f ? 2 : 3;
			drag(mu);
			return;
		}
		super.mouseClicked(mouseX, mouseY, button);
	}

	@Override
	protected void mouseDragged(int mouseX, int mouseY, int button, long duration) {
		if (drag != 0) {
			drag(mouseX * new net.minecraft.client.render.Window(minecraft).getScale() / unitPx);
		}
	}

	private void drag(float atX) {
		double length = duration();
		double at = Math.max(0, Math.min(1, (atX - barX) / barW)) * length;
		if (drag == 1) {
			from = Math.min(at, Math.max(0, to - 1));
		} else if (drag == 2) {
			to = Math.max(at, Math.min(length, from + 1));
		} else {
			seek(at);
		}
	}

	@Override
	protected void mouseReleased(int mouseX, int mouseY, int button) {
		if (drag == 1 || drag == 2) {
			VideoPlayer p = player;
			if (p != null) {
				p.setRange(from, to);
			}
			seek(drag == 1 ? from : Math.max(from, to - 1));
		}
		drag = 0;
	}

	@Override
	protected void keyPressed(char chr, int key) {
		if (open != null && key == Keyboard.KEY_SPACE) {
			toggle();
			return;
		}
		super.keyPressed(chr, key);
	}
}
