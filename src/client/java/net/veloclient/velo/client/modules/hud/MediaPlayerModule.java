package net.veloclient.velo.client.modules.hud;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;
import net.veloclient.velo.client.gui.title.MenuKit;
import net.veloclient.velo.client.gui.widget.VeloAnim;
import net.veloclient.velo.client.gui.widget.VeloDraw;
import net.veloclient.velo.client.gui.widget.VeloStyle;
import net.veloclient.velo.client.gui.widget.VeloUi;
import net.veloclient.velo.client.hud.HudLook;
import net.veloclient.velo.client.hud.HudModule;
import net.veloclient.velo.client.hud.HudPosition;
import net.veloclient.velo.client.hud.HudSample;
import net.veloclient.velo.client.nowplaying.CoverArt;
import net.veloclient.velo.client.nowplaying.MediaGlyphs;
import net.veloclient.velo.client.nowplaying.MediaState;
import net.veloclient.velo.client.nowplaying.NowPlaying;
import net.veloclient.velo.module.AbstractModule;
import net.veloclient.velo.module.ConfigField;
import net.veloclient.velo.module.Configurable;
import net.veloclient.velo.module.ModuleCategory;
import net.veloclient.velo.module.SafetyTag;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Media Player: whatever plays on this computer (Spotify, a browser tab, VLC...) through the OS media controls - a card
 * that slides in on every song change (or stays as a widget), and play/pause/skip/volume in the Velo menu. Never talks
 * to Spotify or any other service itself; covers come from the player, the same image the OS media flyout shows.
 *
 * <p>Look (2026-12-05): one family for the three styles - a rounded cover (a circle in the Pill), title over artist, a
 * thin time line, the player's icon, and a dimmed cover with pause bars while paused. Glass: the card is the cover's own
 * colours blurred all the way out (four corner colours baked when the cover loads, no texture work per frame). Classic
 * menu look: the solid dark panel with the theme's red.
 */
public final class MediaPlayerModule extends AbstractModule implements HudModule, Configurable {

	public static final String ID = "media-player";
	private static final List<String> STYLES = List.of("Popup", "Widget", "Pill", "Vinyl");

	// Every size in GUI units. One padding all around the cards; text columns and rows are fixed, so nothing moves
	// when a title, an artist or a time changes.
	private static final int PAD = 8;
	private static final int POPUP_W = 184;
	private static final int POPUP_H = 56;
	private static final int POPUP_COVER = 40;
	private static final int WIDGET_W = 184;
	private static final int WIDGET_H = 78;
	private static final int WIDGET_COVER = 48;
	private static final int PILL_W = 148;
	private static final int PILL_H = 20;
	private static final int PILL_COVER = 12;
	private static final int CARD_RADIUS = 10;
	private static final int ICON = 8;
	private static final int VINYL_W = 184;
	private static final int VINYL_H = 64;
	private static final int DISC = 52;

	private static final int NEUTRAL = 0xFF16161B;
	private static final int TITLE = 0xFFF5F5F7;
	private static final int ARTIST = 0xB8FFFFFF;
	private static final int MUTED = 0x8CFFFFFF;

	private static final int SRC_NONE = 0;
	private static final int SRC_SPOTIFY = 1;
	private static final int SRC_YOUTUBE = 2;
	private static final int SRC_BROWSER = 3;
	private static final int SRC_OTHER = 4;

	private final HudPosition position = new HudPosition(0.99f, 0.30f);
	private String style = "Popup";
	private double popupSeconds = 5;
	/** Off (default): the player stays on screen while something plays. On: it only pops up for a few seconds on a change. */
	private boolean briefly = false;
	private boolean onPause = true;
	private boolean coverColor = true;
	private boolean inMenu = true;

	// Animation state (render thread).
	private int seenTrack = -1;
	private int seenPlayState = -1;
	private long shownAt = Long.MIN_VALUE;
	private float visible;
	private float paused;
	private long lastFrame;
	private String shownTitle = "";
	private String shownArtist = "";
	private String oldTitle = "";
	private String oldArtist = "";
	private long textSwapAt;
	private final int[] mood = new int[4];
	/** The record's angle: it turns while the song plays and coasts to a stop on pause. */
	private float spin;
	private float frameDt;

	public MediaPlayerModule() {
		super(ID, "Media Player", "Shows what's playing (Spotify, YouTube, any player) with its cover - always, or only briefly when the song changes - "
				+ "and puts play, skip and volume controls in the Velo menu. Uses your system's media controls, so nothing to log into.",
				ModuleCategory.HUD, SafetyTag.ALWAYS_SAFE, true);
	}

	public static MediaPlayerModule get() {
		return net.veloclient.velo.module.ModuleRegistry.get(ID).filter(m -> m instanceof MediaPlayerModule).map(m -> (MediaPlayerModule) m)
				.orElse(null);
	}

	/** Whether the Velo menu should show the playback controls. */
	public static boolean controlsInMenu() {
		MediaPlayerModule m = get();
		return m != null && m.isEnabled() && m.inMenu;
	}

	/** The tint the cover gives the player UI (or the Velo accent). */
	public static int tint() {
		MediaPlayerModule m = get();
		int accent = MenuKit.accent();
		return m == null || m.coverColor ? CoverArt.color(accent) : accent;
	}

	@Override
	public void onEnable() {
		NowPlaying.acquire("media-player");
	}

	@Override
	public void onDisable() {
		NowPlaying.release("media-player");
		MinecraftClient.getInstance().execute(NowPlaying::releaseCover);
	}

	@Override
	public HudPosition position() {
		return position;
	}

	@Override
	public int width() {
		return switch (style) {
			case "Pill" -> PILL_W;
			case "Widget" -> WIDGET_W;
			case "Vinyl" -> VINYL_W;
			default -> POPUP_W;
		};
	}

	@Override
	public int height() {
		return switch (style) {
			case "Pill" -> PILL_H;
			case "Widget" -> WIDGET_H;
			case "Vinyl" -> VINYL_H;
			default -> POPUP_H;
		};
	}

	@Override
	public List<ConfigField> configFields() {
		return List.of(
				new ConfigField.ChoiceField("Style", STYLES, () -> style, v -> style = STYLES.contains(v) ? v : "Popup"),
				new ConfigField.ToggleField("Only show briefly", () -> briefly, v -> briefly = v),
				new ConfigField.SliderField("Popup time", 2, 12, () -> popupSeconds, v -> popupSeconds = v, v -> Math.round(v) + " s"),
				new ConfigField.ToggleField("Pop up on pause / resume", () -> onPause, v -> onPause = v),
				new ConfigField.ToggleField("Colors from the cover", () -> coverColor, v -> coverColor = v),
				new ConfigField.ToggleField("Controls in the Velo menu", () -> inMenu, v -> inMenu = v));
	}

	// ---- Drawing ----

	/** What one frame draws: the song (real or the sample) and the look's colours. */
	private record Frame(MediaState state, boolean sample, int source, int accent, float alpha, long now) {
	}

	@Override
	public void render(DrawContext context, int x, int y, float tickDelta) {
		long now = System.nanoTime();
		float dt = lastFrame == 0 ? 0f : Math.min(0.1f, (now - lastFrame) / 1_000_000_000f);
		lastFrame = now;
		frameDt = dt;
		NowPlaying.syncCover();
		MediaState live = NowPlaying.state();
		boolean editing = HudSample.active();
		// The HUD editor and previews show an example song (with a drawn cover) instead of an empty card.
		boolean sample = live == null && editing;
		MediaState state = sample ? sampleState(now) : live;

		if (NowPlaying.trackSerial() != seenTrack) {
			seenTrack = NowPlaying.trackSerial();
			seenPlayState = NowPlaying.playStateSerial();
			if (live != null) {
				shownAt = now;
			}
		} else if (NowPlaying.playStateSerial() != seenPlayState) {
			seenPlayState = NowPlaying.playStateSerial();
			if (onPause && live != null) {
				shownAt = now;
			}
		}
		String title = state != null ? nz(state.title()) : shownTitle;
		String artist = state != null ? nz(state.artist()) : shownArtist;
		if (!title.equals(shownTitle)) {
			oldTitle = shownTitle;
			oldArtist = shownArtist;
			shownTitle = title;
			shownArtist = artist;
			textSwapAt = now;
		} else {
			shownArtist = artist;
		}

		boolean want;
		if (editing) {
			want = true;
		} else if (live == null) {
			want = false;
		} else if (briefly) {
			want = now - shownAt < (long) (popupSeconds * 1_000_000_000L);
		} else {
			want = true;
		}
		// In 0.32 s, out 0.24 s: a short slide from the screen edge it sits at, and a fade.
		visible = want ? Math.min(1f, visible + dt / 0.32f) : Math.max(0f, visible - dt / 0.24f);
		paused = VeloAnim.step(paused, state != null && !state.playing() ? 1f : 0f, dt * 1.2f);
		if (visible < 0.01f) {
			return;
		}
		float ease = want ? 1f - (1f - visible) * (1f - visible) * (1f - visible) : visible * visible * visible;
		boolean rightSide = x + width() / 2 > context.getScaledWindowWidth() / 2;
		float slide = Math.round((1f - ease) * 14f * (rightSide ? 1 : -1) * 4f) / 4f;
		Frame f = new Frame(state, sample, source(state, sample), accent(sample), ease, now);
		context.getMatrices().pushMatrix();
		context.getMatrices().translate(slide, 0f);
		try {
			switch (style) {
				case "Pill" -> drawPill(context, x, y, f);
				case "Widget" -> drawWidget(context, x, y, f);
				case "Vinyl" -> drawVinyl(context, x, y, f);
				default -> drawPopup(context, x, y, f);
			}
		} finally {
			context.getMatrices().popMatrix();
		}
	}

	/** The example song for the editor: playing, a third in, a title long enough to show the marquee. */
	private static MediaState sampleState(long now) {
		return new MediaState("spotify", "Midnight City Lights (Extended Mix)", "Velo Sessions", "", null, 214_000, 83_000, now, true, 0.8,
				true, true, true);
	}

	/** The look's accent: the theme's red in Classic, the cover's colour, or the Velo accent. */
	private int accent(boolean sample) {
		if (VeloStyle.classic()) {
			return VeloStyle.classicAccent();
		}
		int accent = MenuKit.accent();
		if (!coverColor) {
			return accent;
		}
		return sample ? CoverArt.sampleColor() : CoverArt.color(accent);
	}

	/** The card itself: the cover's colours as glass, or a solid panel in the Classic / Solid menu look. */
	private void panel(DrawContext context, int x, int y, int w, int h, int radius, Frame f) {
		VeloDraw.shadow(context, x, y, w, h, radius, 8, 2, a(0x55000000, f.alpha()));
		if (!VeloStyle.glass()) {
			int ground = VeloStyle.classic() ? VeloStyle.classicGround() : VeloStyle.base();
			VeloDraw.fillRounded(context, x, y, w, h, radius, a(ground | 0xFF000000, f.alpha()));
			VeloDraw.strokeRounded(context, x, y, w, h, radius, a(VeloStyle.border(), f.alpha()));
			return;
		}
		if (!coverColor) {
			java.util.Arrays.fill(mood, NEUTRAL);
		} else if (f.sample()) {
			CoverArt.sampleMood(mood);
		} else {
			CoverArt.mood(mood, NEUTRAL);
		}
		int alpha = Math.round(0xDC * f.alpha());
		VeloDraw.fillRounded4(context, x, y, w, h, radius, VeloUi.withAlpha(mood[0], alpha), VeloUi.withAlpha(mood[1], alpha),
				VeloUi.withAlpha(mood[2], alpha), VeloUi.withAlpha(mood[3], alpha));
		VeloDraw.strokeRounded(context, x, y, w, h, radius, a(0x1AFFFFFF, f.alpha()));
	}

	/**
	 * The cover (rounded square, or a circle) with a soft shadow; dimmed with pause bars on it while paused. No cover
	 * yet: a quiet tile with a note.
	 */
	private void cover(DrawContext context, int x, int y, int size, boolean round, Frame f) {
		float alpha = f.alpha();
		int radius = round ? size / 2 : Math.max(2, Math.round(size * 0.11f));
		if (!round) {
			VeloDraw.shadow(context, x, y, size, size, radius, 4, 1, a(0x40000000, alpha));
		}
		if (f.sample()) {
			CoverArt.drawSample(context, x, y, size, alpha, round);
		} else if (CoverArt.has()) {
			CoverArt.draw(context, x, y, size, alpha, round);
		} else {
			VeloDraw.fillRounded(context, x, y, size, size, radius, a(0x1FFFFFFF, alpha));
			MediaGlyphs.note(context, x + size / 2f, y + size / 2f, size * 0.42f, a(MUTED, alpha));
		}
		if (paused > 0.01f) {
			VeloDraw.fillRounded(context, x, y, size, size, radius, a(0x8C000000, alpha * paused));
			MediaGlyphs.pause(context, x + size / 2f, y + size / 2f, Math.max(5f, Math.round(size * 0.3f)), a(0xF0FFFFFF, alpha * paused));
		}
	}

	/** Compact card: cover, title and artist, the time line under them. */
	private void drawPopup(DrawContext context, int x, int y, Frame f) {
		int w = POPUP_W;
		int h = POPUP_H;
		panel(context, x, y, w, h, CARD_RADIUS, f);
		cover(context, x + PAD, y + PAD, POPUP_COVER, false, f);
		int tx = x + PAD + POPUP_COVER + PAD;
		int right = x + w - PAD;
		int iconW = f.source() != SRC_NONE ? ICON + 5 : 0;
		// the title's caps start on the cover's top line, the icon's top too
		textPairs(context, tx, y + PAD, right - tx, iconW, f);
		if (iconW > 0) {
			sourceIcon(context, right - ICON / 2f, y + PAD + ICON / 2f, f.source(), f.alpha());
		}
		// times on the cover's bottom line: the digits end where the cover ends
		timeRow(context, tx, y + PAD + POPUP_COVER - 7, right, f, 9);
	}

	/** The bigger card: cover, title, artist, the player and its state, and the time line across the whole card. */
	private void drawWidget(DrawContext context, int x, int y, Frame f) {
		int w = WIDGET_W;
		int h = WIDGET_H;
		panel(context, x, y, w, h, CARD_RADIUS, f);
		cover(context, x + PAD, y + PAD, WIDGET_COVER, false, f);
		int tx = x + PAD + WIDGET_COVER + PAD;
		int right = x + w - PAD;
		textPairs(context, tx, y + PAD, right - tx, 0, f);
		// The player and what it's doing, on the cover's bottom line.
		int rowY = y + PAD + WIDGET_COVER - 7;
		int lx = tx;
		if (f.source() != SRC_NONE) {
			sourceIcon(context, tx + ICON / 2f, rowY + 4, f.source(), f.alpha());
			lx += ICON + 5;
		}
		String status = sourceName(f) + "  ·  " + (f.state() != null && f.state().playing() ? "Playing" : "Paused");
		drawText(context, label(status), lx, rowY, a(MUTED, f.alpha()));
		equalizer(context, right - 11, rowY + 7, 8, f);
		timeRow(context, x + PAD, y + h - PAD - 7, right, f, 11);
	}

	/** One line: a round cover ringed by the song's progress, title and artist, the player's icon at the end. */
	private void drawPill(DrawContext context, int x, int y, Frame f) {
		int w = PILL_W;
		int h = PILL_H;
		int radius = h / 2;
		panel(context, x, y, w, h, radius, f);
		int inset = (h - PILL_COVER) / 2;
		float cx = x + radius;
		float cy = y + h / 2f;
		cover(context, Math.round(cx - PILL_COVER / 2f), y + inset, PILL_COVER, true, f);
		// Progress as a thin ring around the cover, starting at 12 o'clock.
		MediaState s = f.state();
		float ringR = PILL_COVER / 2f + 1.75f;
		VeloDraw.strokeArc(context, cx, cy, ringR, 1f, 0f, 360f, a(0x2EFFFFFF, f.alpha()));
		if (s != null && s.lengthMs() > 0) {
			float progress = Math.max(0f, Math.min(1f, s.positionNow() / (float) s.lengthMs()));
			VeloDraw.strokeArc(context, cx, cy, ringR, 1f, 0f, 360f * progress, a(f.accent(), f.alpha()));
		}
		int tx = x + h + 2;
		// the icon sits in the right end cap, centred like the cover in the left one
		int right = x + w - radius - 8;
		equalizer(context, x + w - radius - 4, y + h / 2 + 4, 8, f);
		int textW = right - tx;
		// caps (6.3 units tall, starting 0.7 under the line's top) centred in the pill
		int ty = y + 6;
		float swap = swapProgress(f.now());
		if (swap < 1f && !oldTitle.isEmpty()) {
			pillLine(context, oldTitle, oldArtist, tx, ty, textW, f.alpha() * (1f - swap), f.now());
		}
		pillLine(context, shownTitle, shownArtist, tx, ty, textW, f.alpha() * (oldTitle.isEmpty() ? 1f : swap), f.now());
	}

	/** A record with the cover as its label, spinning while the song plays; its rim fills with the song's progress. */
	private void drawVinyl(DrawContext context, int x, int y, Frame f) {
		panel(context, x, y, VINYL_W, VINYL_H, VINYL_H / 2, f);
		float alpha = f.alpha();
		float cx = x + VINYL_H / 2f;
		float cy = y + VINYL_H / 2f;
		float radius = DISC / 2f;
		spin = (spin + frameDt * (1f - paused) * 2.2f) % (float) (Math.PI * 2);
		VeloDraw.fillCircle(context, cx, cy, radius + 1f, a(0xFF050507, alpha));
		for (float groove = radius - 2.5f; groove > radius * 0.62f; groove -= 2.5f) {
			VeloDraw.strokeArc(context, cx, cy, groove, 0.5f, 0f, 360f, a(0x1CFFFFFF, alpha));
		}
		// two glints that turn with the record
		float turn = (float) Math.toDegrees(spin);
		for (int i = 0; i < 2; i++) {
			VeloDraw.strokeArc(context, cx, cy, radius * 0.8f, radius * 0.28f, (turn + i * 180f) % 360f, 34f, a(0x16FFFFFF, alpha));
		}
		int label = Math.round(DISC * 0.56f);
		context.getMatrices().pushMatrix();
		context.getMatrices().translate(cx, cy);
		rotate(context, spin);
		context.getMatrices().translate(-label / 2f, -label / 2f);
		if (f.sample()) {
			CoverArt.drawSample(context, 0, 0, label, alpha, true);
		} else if (CoverArt.has()) {
			CoverArt.draw(context, 0, 0, label, alpha, true);
		} else {
			VeloDraw.fillRounded(context, 0, 0, label, label, label / 2, a(0xFF2A2A33, alpha));
		}
		context.getMatrices().popMatrix();
		VeloDraw.fillCircle(context, cx, cy, 2.4f, a(0xFF0C0C10, alpha));
		VeloDraw.fillCircle(context, cx, cy, 1f, a(0xFFDADAE0, alpha));
		MediaState s = f.state();
		long length = s == null ? 0 : s.lengthMs();
		long pos = s == null ? 0 : Math.max(0, length > 0 ? Math.min(length, s.positionNow()) : s.positionNow());
		if (length > 0) {
			VeloDraw.strokeArc(context, cx, cy, radius + 2.5f, 1.5f, 0f, 360f * (pos / (float) length), a(f.accent(), alpha));
		}
		int tx = x + VINYL_H + 4;
		int right = x + VINYL_W - 16;
		textPairs(context, tx, y + 14, right - tx, 0, f);
		drawText(context, label(clock(pos) + " / " + clock(length)), tx, y + 43, a(MUTED, alpha));
		equalizer(context, right - 11, y + 50, 9, f);
	}

	private static void rotate(DrawContext context, float radians) {
		//? if <1.21.5 {
		/*context.getMatrices().multiply(new org.joml.Quaternionf().rotateZ(radians));
		*///?} else {
		context.getMatrices().mul(new org.joml.Matrix3x2f().rotation(radians));
		//?}
	}

	/** Four bars dancing on {@code bottom} while the song plays, resting as dots when it's paused. */
	private void equalizer(DrawContext context, float left, float bottom, float height, Frame f) {
		double t = f.now() / 1_000_000_000.0;
		for (int i = 0; i < 4; i++) {
			double wave = 0.55 + 0.3 * Math.sin(t * (7.1 + i * 1.9) + i * 2.1) + 0.15 * Math.sin(t * (13.0 - i) + i);
			float h = Math.max(2f, (float) (height * wave * (1f - paused)));
			VeloDraw.fillRounded(context, left + i * 3f, bottom - h, 2f, h, 1f, a(f.accent(), f.alpha()));
		}
	}

	private void pillLine(DrawContext context, String title, String artist, int x, int y, int w, float alpha, long now) {
		if (alpha < 0.03f) {
			return;
		}
		Text second = artist.isEmpty() ? null : label("  ·  " + artist);
		marquee(context, value(title), a(TITLE, alpha), second, a(ARTIST, alpha), x, y, w, now);
	}

	/** Title over artist; on a song change the old pair slides up and out while the new one comes in from below. */
	private void textPairs(DrawContext context, int x, int y, int w, int titleInset, Frame f) {
		float swap = swapProgress(f.now());
		context.enableScissor(x, y - 2, x + w, y + 21);
		if (swap < 1f && !oldTitle.isEmpty()) {
			textPair(context, x, y - Math.round(swap * 8), w, titleInset, oldTitle, oldArtist, f.alpha() * (1f - swap), f.now());
		}
		textPair(context, x, y + Math.round((1f - swap) * 8), w, titleInset, shownTitle, shownArtist,
				f.alpha() * (oldTitle.isEmpty() ? 1f : swap), f.now());
		context.disableScissor();
	}

	private float swapProgress(long now) {
		float t = Math.min(1f, (now - textSwapAt) / 360_000_000f);
		return 1f - (1f - t) * (1f - t) * (1f - t);
	}

	private void textPair(DrawContext context, int x, int y, int w, int titleInset, String title, String artist, float alpha, long now) {
		if (alpha < 0.03f) {
			return;
		}
		marquee(context, value(title), a(TITLE, alpha), null, 0, x, y, w - titleInset, now);
		if (!artist.isEmpty()) {
			marquee(context, label(artist), a(ARTIST, alpha), null, 0, x, y + 11, w, now);
		}
	}

	/**
	 * Elapsed time, the song as a waveform, total time. The bars run between two slots as wide as the total time, so
	 * their ends stay put while the seconds tick. The shape comes from the title (the system gives no audio): the same
	 * song always looks the same.
	 */
	private void timeRow(DrawContext context, int x, int y, int right, Frame f, int tall) {
		MediaState s = f.state();
		long length = s == null ? 0 : s.lengthMs();
		long pos = s == null ? 0 : Math.max(0, length > 0 ? Math.min(length, s.positionNow()) : s.positionNow());
		Text from = label(clock(pos));
		Text to = label(clock(length));
		int slot = HudLook.width(to);
		int color = a(MUTED, f.alpha());
		drawText(context, from, x, y, color);
		drawText(context, to, right - slot, y, color);
		float bx = x + slot + 5;
		float bw = right - slot - 5 - bx;
		if (bw <= 0) {
			return;
		}
		int bars = Math.max(1, (int) ((bw + 1f) / 3f));
		float step = (bw + 1f) / bars;
		float played = length > 0 ? pos / (float) length * bars : 0f;
		int seed = shownTitle.hashCode();
		double t = f.now() / 1_000_000_000.0;
		float middle = y + 4f;
		for (int i = 0; i < bars; i++) {
			int n = (seed + i * 0x9E3779B9) * 0x5BD1E995;
			float h = 0.25f + 0.75f * ((n >>> 24) / 255f) * (0.55f + 0.45f * (float) Math.abs(Math.sin(i * 0.37 + (seed & 7))));
			float fill = Math.max(0f, Math.min(1f, played - i));
			// the bar being played swells with the beat
			if (fill > 0f && fill < 1f) {
				h = Math.min(1f, h + 0.3f * (float) Math.abs(Math.sin(t * 8)) * (1f - paused));
			}
			float bh = Math.max(2f, h * tall);
			int bar = fill >= 0.5f ? a(f.accent(), f.alpha()) : a(0x40FFFFFF, f.alpha());
			VeloDraw.fillRounded(context, bx + i * step, middle - bh / 2f, step - 1f, bh, 0.75f, bar);
		}
	}

	// ---- The player's icon ----

	private static int source(MediaState state, boolean sample) {
		if (sample) {
			return SRC_SPOTIFY;
		}
		if (state == null) {
			return SRC_NONE;
		}
		String p = nz(state.player()).toLowerCase(java.util.Locale.ROOT);
		String art = nz(state.art()).toLowerCase(java.util.Locale.ROOT);
		if (p.contains("spotify")) {
			return SRC_SPOTIFY;
		}
		if (p.contains("youtube") || art.contains("ytimg.com") || art.contains("youtube.com") || nz(state.title()).endsWith(" - YouTube")) {
			return SRC_YOUTUBE;
		}
		for (String browser : List.of("firefox", "chrom", "brave", "edge", "opera", "vivaldi", "librewolf", "zen", "safari", "floorp", "waterfox")) {
			if (p.contains(browser)) {
				return SRC_BROWSER;
			}
		}
		return SRC_OTHER;
	}

	private static String sourceName(Frame f) {
		if (f.sample() || f.source() == SRC_SPOTIFY) {
			return "Spotify";
		}
		if (f.source() == SRC_YOUTUBE) {
			return "YouTube";
		}
		return f.state() == null ? "Media" : f.state().playerLabel();
	}

	/** Small player marks drawn as shapes (crisp at every GUI scale), centred on (cx, cy), {@link #ICON} units across. */
	private static void sourceIcon(DrawContext context, float cx, float cy, int source, float alpha) {
		float s = ICON;
		switch (source) {
			case SRC_SPOTIFY -> {
				VeloDraw.fillCircle(context, cx, cy, s / 2f, a(0xFF1ED760, alpha));
				// three flat arcs, widest on top, all bent around one point far below the middle
				int dark = a(0xFF0E1A12, alpha);
				float base = cy + s;
				float[] radius = {1.22f, 1.03f, 0.84f};
				float[] halfWidth = {0.33f, 0.28f, 0.22f};
				float[] thickness = {0.11f, 0.1f, 0.09f};
				for (int i = 0; i < 3; i++) {
					float sweep = (float) Math.toDegrees(2 * Math.asin(halfWidth[i] / radius[i]));
					VeloDraw.strokeArc(context, cx, base, s * radius[i], s * thickness[i], 360f - sweep / 2f, sweep, dark);
				}
			}
			case SRC_YOUTUBE -> {
				VeloDraw.fillRounded(context, cx - s * 0.6f, cy - s * 0.42f, s * 1.2f, s * 0.84f, s * 0.24f, a(0xFFFF1E3C, alpha));
				MediaGlyphs.play(context, cx + s * 0.04f, cy, s * 0.42f, a(0xFFFFFFFF, alpha));
			}
			case SRC_BROWSER -> {
				int c = a(MUTED, alpha);
				float t = Math.max(0.75f, s * 0.1f);
				VeloDraw.strokeArc(context, cx, cy, s / 2f - t / 2f, t, 0f, 360f, c);
				VeloDraw.strokeRounded(context, cx - s * 0.2f, cy - s / 2f + t / 2f, s * 0.4f, s - t, s * 0.2f, t, c);
				VeloDraw.fillRounded(context, cx - s / 2f + t, cy - t / 2f, s - t * 2, t, t / 2f, c);
			}
			case SRC_OTHER -> MediaGlyphs.note(context, cx, cy, s, a(MUTED, alpha));
			default -> {
			}
		}
	}

	// ---- Text ----

	private final Map<String, Text> boldTexts = new HashMap<>();
	private final Map<String, Text> plainTexts = new HashMap<>();
	private String textFont = "";

	/**
	 * Velo's Inter unless HUD Style picks a font: the HUD Style off must not mean the Minecraft pixel font here. Texts
	 * are kept per string (titles and times repeat every frame).
	 */
	private Text text(String s, boolean bold) {
		String font = HudLook.on() ? HudLook.font() : "";
		if (!font.equals(textFont) || boldTexts.size() + plainTexts.size() > 96) {
			boldTexts.clear();
			plainTexts.clear();
			textFont = font;
		}
		if (HudLook.on()) {
			return bold ? HudLook.value(s) : HudLook.label(s);
		}
		return (bold ? boldTexts : plainTexts).computeIfAbsent(s, k -> bold ? MenuKit.uiBold(k) : MenuKit.ui(k));
	}

	private Text value(String s) {
		return text(s, true);
	}

	private Text label(String s) {
		return text(s, false);
	}

	/** No drop shadow, even when HUD Style adds one: the card is the backdrop, and a shadow on it only blurs the letters. */
	private static void drawText(DrawContext context, Text text, int x, int y, int color) {
		if ((color >>> 24) < 8) {
			return;   // vanilla draws alpha 0..3 fully opaque
		}
		MenuKit.text(context, MinecraftClient.getInstance().textRenderer, text, x, y, color);
	}

	/** Text that doesn't fit drifts left and back, pausing at each end. {@code second} follows {@code first} in its own colour. */
	private static void marquee(DrawContext context, Text first, int firstColor, Text second, int secondColor, int x, int y, int w, long now) {
		int fw = HudLook.width(first);
		int tw = fw + (second == null ? 0 : HudLook.width(second));
		int over = tw - w;
		if (over <= 0) {
			drawText(context, first, x, y, firstColor);
			if (second != null) {
				drawText(context, second, x + fw, y, secondColor);
			}
			return;
		}
		double period = 2.4 + over / 22.0;
		double t = (now / 1_000_000_000.0) % (period * 2 + 3.0);
		double shift;
		if (t < 1.5) {
			shift = 0;
		} else if (t < 1.5 + period) {
			shift = smooth((t - 1.5) / period) * over;
		} else if (t < 3.0 + period) {
			shift = over;
		} else {
			shift = (1 - smooth((t - 3.0 - period) / period)) * over;
		}
		int sx = x - (int) Math.round(shift);
		context.enableScissor(x, y - 2, x + w, y + 10);
		drawText(context, first, sx, y, firstColor);
		if (second != null) {
			drawText(context, second, sx + fw, y, secondColor);
		}
		context.disableScissor();
	}

	/** 3:07 or 1:02:07. */
	private static String clock(long ms) {
		long seconds = ms / 1000;
		long hours = seconds / 3600;
		return hours > 0 ? String.format(java.util.Locale.ROOT, "%d:%02d:%02d", hours, seconds / 60 % 60, seconds % 60)
				: String.format(java.util.Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
	}

	/** {@code argb} with its alpha scaled by {@code alpha} (0..1). */
	private static int a(int argb, float alpha) {
		return VeloUi.withAlpha(argb, Math.round((argb >>> 24) * Math.max(0f, Math.min(1f, alpha))));
	}

	private static String nz(String s) {
		return s == null ? "" : s;
	}

	private static double smooth(double t) {
		t = Math.max(0, Math.min(1, t));
		return t * t * (3 - 2 * t);
	}
}
