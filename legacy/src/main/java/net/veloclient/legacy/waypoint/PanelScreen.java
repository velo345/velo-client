package net.veloclient.legacy.waypoint;

import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.render.Window;
import net.minecraft.client.render.platform.GlStateManager;
import net.veloclient.legacy.ui.Gfx;
import net.veloclient.legacy.ui.VFont;
import org.lwjgl.input.Keyboard;

import java.util.ArrayList;
import java.util.List;

/** Base of the waypoint and map screens: the menu's 540-unit canvas, clickable areas and text fields. */
public abstract class PanelScreen extends Screen {

	protected static final int GLASS = 0xEC141418;
	protected static final int WHITE = 0xFFFFFFFF;
	protected static final int TEXT_2 = 0xB8FFFFFF;
	protected static final int TEXT_3 = 0x80FFFFFF;
	protected static final int CARD = 0x10FFFFFF;
	protected static final int RED = 0xFFE5373E;

	private static final class Hit {
		float x, y, w, h;
		Runnable click;
	}

	/** A one-line text input. */
	protected static final class Field {
		public String text;
		private final int max;
		private final boolean number;

		public Field(String text, int max, boolean number) {
			this.text = text;
			this.max = max;
			this.number = number;
		}
	}

	protected final Screen parent;
	private final List<Hit> hits = new ArrayList<>();
	protected final List<Field> fields = new ArrayList<>();
	protected Field focused;
	protected float unit = 1f;
	/** The mouse, in canvas units. */
	protected float mx;
	protected float my;

	protected PanelScreen(Screen parent) {
		this.parent = parent;
	}

	@Override
	public boolean shouldPauseGame() {
		return false;
	}

	@Override
	public void init() {
		Keyboard.enableRepeatEvents(true);
	}

	@Override
	public void removed() {
		Keyboard.enableRepeatEvents(false);
	}

	protected final float canvasWidth() {
		return minecraft.width / unit;
	}

	protected final float canvasHeight() {
		return minecraft.height / unit;
	}

	@Override
	public void render(int mouseX, int mouseY, float tickDelta) {
		int gs = new Window(minecraft).getScale();
		unit = Math.max(1f, minecraft.height / 540f);
		mx = mouseX * gs / unit;
		my = mouseY * gs / unit;
		hits.clear();
		GlStateManager.pushMatrix();
		float k = unit / gs;
		GlStateManager.scalef(k, k, 1f);
		float dev = Gfx.dev;
		Gfx.dev = unit;
		try {
			GlStateManager.disableDepthTest();
			draw();
		} finally {
			GlStateManager.popMatrix();
			Gfx.noScissor();
			Gfx.dev = dev;
			GlStateManager.enableDepthTest();
		}
	}

	protected abstract void draw();

	protected final boolean hover(float x, float y, float w, float h) {
		return mx >= x && mx < x + w && my >= y && my < y + h;
	}

	protected final void hit(float x, float y, float w, float h, Runnable click) {
		Hit hit = new Hit();
		hit.x = x;
		hit.y = y;
		hit.w = w;
		hit.h = h;
		hit.click = click;
		hits.add(hit);
	}

	protected static VFont regular() {
		return VFont.of(VFont.GEIST, 10.5f);
	}

	protected static VFont bold() {
		return VFont.of(VFont.GEIST_BOLD, 10.5f);
	}

	protected static VFont title() {
		return VFont.of(VFont.GEIST_BOLD, 14f);
	}

	protected static VFont mono() {
		return VFont.of(VFont.MONO, 8.5f);
	}

	protected static float text(VFont f, String s, float x, float cy, int color) {
		return f.draw(s, x, cy - f.capHeight() / 2f, color);
	}

	/** A pill button; returns its width ({@code w} 0: sized to the label). */
	protected final float button(String label, float x, float y, float w, float h, boolean primary, Runnable click) {
		VFont f = bold();
		float tw = f.width(label);
		if (w <= 0) {
			w = tw + 20f;
		}
		boolean over = hover(x, y, w, h);
		Gfx.round(x, y, w, h, h / 2f, primary ? over ? 0xFFE4E4E8 : WHITE : over ? 0x2EFFFFFF : 0x17FFFFFF);
		text(f, label, x + (w - tw) / 2f, y + h / 2f, primary ? 0xFF141416 : WHITE);
		hit(x, y, w, h, click);
		return w;
	}

	protected final void field(Field field, float x, float y, float w, float h) {
		if (!fields.contains(field)) {
			fields.add(field);
		}
		boolean on = focused == field;
		Gfx.round(x, y, w, h, 7f, on ? 0x26FFFFFF : 0x14FFFFFF);
		if (on) {
			Gfx.stroke(x, y, w, h, 7f, 1f / Gfx.dev, 0x90FFFFFF);
		}
		VFont f = regular();
		String shown = field.text;
		while (f.width(shown) > w - 18f && !shown.isEmpty()) {
			shown = shown.substring(1);
		}
		float end = x + 8f;
		if (!shown.isEmpty()) {
			text(f, shown, x + 8f, y + h / 2f, WHITE);
			end += f.width(shown);
		}
		if (on && System.currentTimeMillis() / 500 % 2 == 0) {
			Gfx.rect(end + 1f, y + 5f, 1f, h - 10f, WHITE);
		}
		hit(x, y, w, h, () -> focused = field);
	}

	@Override
	protected void mouseClicked(int mouseX, int mouseY, int button) {
		if (button == 0 && !click(mouseX, mouseY)) {
			focused = null;
		}
	}

	/** Runs what was clicked; false when nothing clickable is there. */
	protected final boolean click(int mouseX, int mouseY) {
		for (int i = hits.size() - 1; i >= 0; i--) {
			Hit h = hits.get(i);
			if (hover(h.x, h.y, h.w, h.h)) {
				minecraft.getSoundManager().play(net.minecraft.client.sound.instance.SimpleSoundInstance.of(
						new net.minecraft.resource.Identifier("gui.button.press"), 1f));
				h.click.run();
				return true;
			}
		}
		return false;
	}

	/** Escape: back to where we came from. */
	protected void close() {
		minecraft.openScreen(parent);
	}

	protected void enter() {
	}

	@Override
	protected void keyPressed(char chr, int key) {
		if (key == Keyboard.KEY_ESCAPE) {
			close();
			return;
		}
		if (focused == null) {
			return;
		}
		if (key == Keyboard.KEY_RETURN) {
			enter();
		} else if (key == Keyboard.KEY_TAB) {
			focused = fields.get((fields.indexOf(focused) + 1) % fields.size());
		} else if (key == Keyboard.KEY_BACK) {
			if (!focused.text.isEmpty()) {
				focused.text = focused.text.substring(0, focused.text.length() - 1);
			}
		} else if (isControlDown() && key == Keyboard.KEY_V) {
			for (char c : getClipboard().toCharArray()) {
				type(c);
			}
		} else {
			type(chr);
		}
	}

	private void type(char c) {
		if (c < 32 || c == 127 || c == 167 || focused.text.length() >= focused.max) {
			return;
		}
		if (focused.number && !(c >= '0' && c <= '9' || c == '-' && focused.text.isEmpty())) {
			return;
		}
		focused.text += c;
	}
}
