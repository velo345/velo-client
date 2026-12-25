package net.veloclient.legacy.menu;

import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.render.Window;
import net.minecraft.client.render.platform.GlStateManager;
import net.veloclient.legacy.ui.Gfx;
import net.veloclient.legacy.ui.Icons;
import net.veloclient.legacy.ui.VFont;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The glass window the Friends and Store screens share, laid out like the R-Shift menu on a 540-unit-high canvas: header
 * with back and tabs, buttons, text fields, scrolling lists, a confirm dialog and a status line.
 */
abstract class VeloPanel extends Screen {

	static final float REF_H = 540f;
	static final int WHITE = 0xFFFFFFFF;
	static final int TEXT_1 = 0xEBFFFFFF;
	static final int TEXT_2 = 0xB8FFFFFF;
	static final int TEXT_3 = 0x80FFFFFF;
	static final int CARD = 0x10FFFFFF;
	static final int LINE = 0x17FFFFFF;
	static final int ON_ACC = 0xFF141416;
	static final int RED = 0xFFEE243E;
	static final int GREEN = 0xFF32D74B;

	enum Style { PRIMARY, PLAIN, DANGER }

	/** A one-line text box; {@code enter} runs on Return. */
	static final class Field {
		final StringBuilder text = new StringBuilder();
		final String hint;
		final int max;
		Runnable enter = () -> { };

		Field(String hint, int max) {
			this.hint = hint;
			this.max = max;
		}

		String take() {
			String value = text.toString().trim();
			text.setLength(0);
			return value;
		}
	}

	/** A scrolled area: {@code offset} units from its top. */
	static final class Scroll {
		float offset;
		float max;
		/** Keep the newest line in view (chats). */
		boolean stick = true;
	}

	private static final class Hit {
		final float x, y, w, h;
		Runnable click;
		Field field;
		boolean turn;

		Hit(float x, float y, float w, float h) {
			this.x = x;
			this.y = y;
			this.w = w;
			this.h = h;
		}

		boolean contains(float mx, float my) {
			return mx >= x && mx < x + w && my >= y && my < y + h;
		}
	}

	private record Area(float x, float y, float w, float h, Scroll scroll) {
	}

	private record Confirm(String title, String text, String action, Runnable run) {
	}

	final Screen parent;
	private final String title;
	private final List<Hit> hits = new ArrayList<>();
	private final List<Area> areas = new ArrayList<>();
	private final Map<String, Long> armed = new HashMap<>();
	private Field focus;
	private Confirm confirm;
	private String toast;
	private boolean toastOk;
	private long toastUntil;
	private boolean turning;
	private float turnFrom;
	/** Degrees the previewed player is turned (drag). */
	float spin = 160f;

	float unitPx = 1f;
	float mu;
	float mv;
	private float clipTop = -1f;
	private float clipBottom = -1f;

	VeloPanel(Screen parent, String title) {
		this.parent = parent;
		this.title = title;
	}

	/** Draws the tabs and everything below the header inside (x, y, w, h). */
	abstract void content(float x, float y, float w, float h);

	/** Extra header controls; {@code right} is where they end. */
	void header(float right, float cy) {
	}

	@Override
	public void init() {
		Keyboard.enableRepeatEvents(true);
	}

	@Override
	public void removed() {
		Keyboard.enableRepeatEvents(false);
	}

	@Override
	public boolean shouldPauseGame() {
		return false;
	}

	@Override
	public void render(int mouseX, int mouseY, float tickDelta) {
		if (minecraft.world == null) {
			renderBackground();
		}
		int gs = new Window(minecraft).getScale();
		unitPx = Math.max(1f, minecraft.height / REF_H);
		mu = mouseX * gs / unitPx;
		mv = mouseY * gs / unitPx;
		float sw = minecraft.width / unitPx;
		float sh = minecraft.height / unitPx;
		float w = Math.min(760f, sw - 40f);
		float h = Math.min(460f, sh - 40f);
		float x = (sw - w) / 2f;
		float y = (sh - h) / 2f;

		GlStateManager.clear(org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT);
		GlStateManager.pushMatrix();
		GlStateManager.scalef(unitPx / gs, unitPx / gs, 1f);
		float dev = Gfx.dev;
		Gfx.dev = unitPx;
		try {
			hits.clear();
			areas.clear();
			Gfx.rect(0f, 0f, sw, sh, 0x66000000);
			Gfx.round(x, y, w, h, 22f, 0xFA141418);
			Gfx.stroke(x, y, w, h, 22f, 1f / Gfx.dev, 0x24FFFFFF);

			float cy = y + 26f;
			circleButton(x + 14f, cy - 13f, "d_chev_l", this::back);
			text(T(), title, x + 50f, cy, WHITE);
			header(x + w - 16f, cy);
			content(x + 16f, y + 50f, w - 32f, h - 64f);

			if (toast != null && System.currentTimeMillis() < toastUntil) {
				float tw = S().width(toast) + 30f;
				float tx = x + (w - tw) / 2f;
				Gfx.round(tx, y + h - 32f, tw, 22f, 11f, 0xF2222226);
				Gfx.circle(tx + 11f, y + h - 21f, 3f, toastOk ? GREEN : RED);
				text(S(), toast, tx + 20f, y + h - 21f, TEXT_1);
			}
			if (confirm != null) {
				confirmDialog(x, y, w, h);
			}
		} finally {
			Gfx.dev = dev;
			GlStateManager.popMatrix();
			GlStateManager.color4f(1f, 1f, 1f, 1f);
		}
	}

	private void confirmDialog(float x, float y, float w, float h) {
		Confirm c = confirm;
		hits.clear();
		areas.clear();
		Gfx.round(x, y, w, h, 22f, 0x99000000);
		float dw = 300f;
		float dh = 120f;
		float dx = x + (w - dw) / 2f;
		float dy = y + (h - dh) / 2f;
		Gfx.round(dx, dy, dw, dh, 18f, 0xFF1E1E22);
		Gfx.stroke(dx, dy, dw, dh, 18f, 1f / Gfx.dev, 0x2EFFFFFF);
		text(T(), T().fit(c.title, dw - 32f), dx + 16f, dy + 24f, WHITE);
		text(S(), S().fit(c.text, dw - 32f), dx + 16f, dy + 48f, TEXT_2);
		button(dx + 16f, dy + dh - 42f, 126f, 28f, "Cancel", Style.PLAIN, () -> confirm = null);
		button(dx + dw - 142f, dy + dh - 42f, 126f, 28f, c.action, Style.PRIMARY, () -> {
			confirm = null;
			c.run.run();
		});
	}

	// ---------------------------------------------------------------- building blocks

	static VFont R() {
		return VFont.of(VFont.GEIST, 10.5f);
	}

	static VFont S() {
		return VFont.of(VFont.GEIST, 9.5f);
	}

	static VFont B() {
		return VFont.of(VFont.GEIST_BOLD, 10.5f);
	}

	static VFont T() {
		return VFont.of(VFont.GEIST_BOLD, 13f);
	}

	static VFont Mo() {
		return VFont.of(VFont.MONO, 8.5f);
	}

	/** Text vertically centred on {@code cy}; returns where it ends. */
	static float text(VFont f, String s, float x, float cy, int color) {
		return f.draw(s, x, cy - f.capHeight() / 2f, color);
	}

	static void centred(VFont f, String s, float mid, float cy, int color) {
		text(f, s, mid - f.width(s) / 2f, cy, color);
	}

	boolean hovered(float x, float y, float w, float h) {
		return confirm == null && mu >= x && mu < x + w && mv >= y && mv < y + h && (clipTop < 0f || mv >= clipTop && mv < clipBottom);
	}

	private Hit add(float x, float y, float w, float h) {
		float y0 = clipTop < 0f ? y : Math.max(y, clipTop);
		float y1 = clipTop < 0f ? y + h : Math.min(y + h, clipBottom);
		Hit hit = new Hit(x, y0, w, Math.max(0f, y1 - y0));
		hits.add(hit);
		return hit;
	}

	void click(float x, float y, float w, float h, Runnable run) {
		add(x, y, w, h).click = run;
	}

	/** Dragging here turns the preview. */
	void turnArea(float x, float y, float w, float h) {
		add(x, y, w, h).turn = true;
	}

	void button(float x, float y, float w, float h, String label, Style style, Runnable run) {
		boolean over = mu >= x && mu < x + w && mv >= y && mv < y + h && (clipTop < 0f || mv >= clipTop && mv < clipBottom);
		int bg = style == Style.PRIMARY ? over ? 0xFFE4E4E4 : WHITE : style == Style.DANGER ? over ? 0x70EE243E : 0x50EE243E : over ? 0x2EFFFFFF : 0x17FFFFFF;
		Gfx.round(x, y, w, h, h / 2f, run == null ? 0x0DFFFFFF : bg);
		centred(B(), B().fit(label, w - 8f), x + w / 2f, y + h / 2f, run == null ? TEXT_3 : style == Style.PRIMARY ? ON_ACC : WHITE);
		if (run != null) {
			click(x, y, w, h, run);
		}
	}

	/** A button that wants a second click within three seconds before it runs. */
	void armed(float x, float y, float w, float h, String key, String label, String sure, Style style, Runnable run) {
		boolean on = armed.getOrDefault(key, 0L) > System.currentTimeMillis();
		button(x, y, w, h, on ? sure : label, on ? Style.DANGER : style, () -> {
			if (armed.getOrDefault(key, 0L) > System.currentTimeMillis()) {
				armed.remove(key);
				run.run();
			} else {
				armed.put(key, System.currentTimeMillis() + 3000);
			}
		});
	}

	void circleButton(float x, float y, String icon, Runnable run) {
		Gfx.round(x, y, 26f, 26f, 13f, hovered(x, y, 26f, 26f) ? 0x2EFFFFFF : 0x16FFFFFF);
		Icons.nav(icon, x + 7f, y + 7f, 12f, WHITE);
		click(x, y, 26f, 26f, run);
	}

	/** The pill bar; returns its width. */
	float tabs(String[] labels, float x, float y, float maxW, int active, java.util.function.IntConsumer pick) {
		float pad = 20f;
		float total;
		while (true) {
			total = 6f;
			for (String l : labels) {
				total += B().width(l) + pad;
			}
			if (total <= maxW || pad <= 8f) {
				break;
			}
			pad -= 2f;
		}
		Gfx.round(x, y, total, 24f, 12f, 0x47000000);
		float cx = x + 3f;
		for (int i = 0; i < labels.length; i++) {
			float tw = B().width(labels[i]) + pad;
			boolean on = i == active;
			if (on) {
				Gfx.round(cx, y + 3f, tw, 18f, 9f, WHITE);
			} else if (hovered(cx, y + 3f, tw, 18f)) {
				Gfx.round(cx, y + 3f, tw, 18f, 9f, 0x17FFFFFF);
			}
			centred(B(), labels[i], cx + tw / 2f, y + 12f, on ? ON_ACC : TEXT_2);
			int index = i;
			click(cx, y, tw, 24f, () -> pick.accept(index));
			cx += tw;
		}
		return total;
	}

	void field(Field field, float x, float y, float w) {
		boolean on = focus == field;
		Gfx.round(x, y, w, 24f, 12f, on ? 0x1FFFFFFF : 0x12FFFFFF);
		Gfx.stroke(x, y, w, 24f, 12f, 1f / Gfx.dev, on ? 0x66FFFFFF : LINE);
		String shown = field.text.toString();
		// the end of a long text stays visible
		while (shown.length() > 1 && R().width(shown) > w - 24f) {
			shown = shown.substring(1);
		}
		if (field.text.length() == 0) {
			text(R(), R().fit(field.hint, w - 24f), x + 12f, y + 12f, TEXT_3);
		} else {
			text(R(), shown, x + 12f, y + 12f, TEXT_1);
		}
		if (on && System.currentTimeMillis() / 500 % 2 == 0) {
			Gfx.rect(x + 12f + (field.text.length() == 0 ? 0f : R().width(shown)) + 1f, y + 7f, 1f, 10f, WHITE);
		}
		add(x, y, w, 24f).field = field;
	}

	/** Starts a scrolled, clipped area of {@code content} units; returns the y the first row is drawn at. */
	float beginScroll(Scroll s, float x, float y, float w, float h, float content) {
		float max = Math.max(0f, content - h);
		if (s.stick && s.offset >= s.max - 1f) {
			s.offset = max;
		}
		s.max = max;
		s.offset = Math.max(0f, Math.min(s.offset, max));
		areas.add(new Area(x, y, w, h, s));
		clipTop = y;
		clipBottom = y + h;
		Gfx.scissorPx(Math.round(x * unitPx), Math.round(y * unitPx), Math.round(w * unitPx), Math.round(h * unitPx));
		return y - s.offset;
	}

	void endScroll() {
		Gfx.noScissor();
		clipTop = clipBottom = -1f;
	}

	static Scroll list() {
		Scroll s = new Scroll();
		s.stick = false;
		return s;
	}

	void confirm(String heading, String message, String action, Runnable run) {
		focus = null;
		confirm = new Confirm(heading, message, action, run);
	}

	/** The line at the bottom of the window (also the {@code done} of the network actions). */
	void toast(boolean ok, String message) {
		if (message == null || message.isEmpty()) {
			return;
		}
		toast = message;
		toastOk = ok;
		toastUntil = System.currentTimeMillis() + 4000;
	}

	void unfocus() {
		focus = null;
	}

	void back() {
		minecraft.openScreen(parent);
	}

	// ---------------------------------------------------------------- input

	@Override
	protected void mouseClicked(int mouseX, int mouseY, int button) {
		if (button != 0) {
			return;
		}
		focus = null;
		for (int i = hits.size() - 1; i >= 0; i--) {
			Hit hit = hits.get(i);
			if (!hit.contains(mu, mv)) {
				continue;
			}
			if (hit.turn) {
				turning = true;
				turnFrom = mu;
			} else if (hit.field != null) {
				focus = hit.field;
			} else if (hit.click != null) {
				hit.click.run();
			}
			return;
		}
	}

	@Override
	protected void mouseDragged(int mouseX, int mouseY, int button, long duration) {
		if (turning) {
			float now = mouseX * new Window(minecraft).getScale() / unitPx;
			spin = (spin + (now - turnFrom) * 1.2f) % 360f;
			turnFrom = now;
		}
	}

	@Override
	protected void mouseReleased(int mouseX, int mouseY, int button) {
		turning = false;
	}

	@Override
	public void handleMouse() {
		int wheel = Mouse.getEventDWheel();
		if (wheel != 0) {
			for (Area a : areas) {
				if (mu >= a.x && mu < a.x + a.w && mv >= a.y && mv < a.y + a.h) {
					a.scroll.offset = Math.max(0f, Math.min(a.scroll.max, a.scroll.offset + (wheel > 0 ? -34f : 34f)));
				}
			}
		}
		super.handleMouse();
	}

	@Override
	protected void keyPressed(char chr, int key) {
		if (key == Keyboard.KEY_ESCAPE) {
			if (confirm != null) {
				confirm = null;
			} else {
				back();
			}
			return;
		}
		Field f = focus;
		if (f == null || confirm != null) {
			return;
		}
		if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER) {
			f.enter.run();
		} else if (key == Keyboard.KEY_BACK) {
			if (f.text.length() > 0) {
				f.text.setLength(f.text.length() - 1);
			}
		} else if (isControlDown() && key == Keyboard.KEY_V) {
			f.text.append(getClipboard().replaceAll("[\\r\\n]", " "));
			f.text.setLength(Math.min(f.text.length(), f.max));
		} else if (chr >= 32 && chr != 127 && f.text.length() < f.max) {
			f.text.append(chr);
		}
	}
}
