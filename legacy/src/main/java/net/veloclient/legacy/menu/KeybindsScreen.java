package net.veloclient.legacy.menu;

import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.options.KeyBinding;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.render.Window;
import net.minecraft.client.resource.language.I18n;
import net.veloclient.legacy.feature.LegacyModule;
import net.veloclient.legacy.feature.Modules;
import net.veloclient.legacy.feature.Setting;
import net.veloclient.legacy.ui.Gfx;
import net.veloclient.legacy.ui.VFont;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Velo's Controls screen (replaces the vanilla one): search, conflicts, mouse buttons and the module keys. */
public final class KeybindsScreen extends Screen {

	private static final float REF_H = 540f;
	private static final float W = 520f;
	private static final float HEAD = 86f;
	private static final float ROW = 24f;
	private static final int WHITE = 0xFFFFFFFF;
	private static final int TEXT_2 = 0xB8FFFFFF;
	private static final int TEXT_3 = 0x80FFFFFF;
	private static final int RED = 0xFFE5373E;

	/** One bindable key: a vanilla binding or a module's key setting. */
	private static final class Bind {
		final String group;
		final String name;
		final KeyBinding vanilla;
		final Setting.Key velo;

		Bind(String group, String name, KeyBinding vanilla, Setting.Key velo) {
			this.group = group;
			this.name = name;
			this.vanilla = vanilla;
			this.velo = velo;
		}

		int code() {
			return vanilla != null ? vanilla.getKeyCode() : velo.value;
		}
	}

	private static final class Hit {
		final float x, y, w, h;
		final Runnable click;

		Hit(float x, float y, float w, float h, Runnable click) {
			this.x = x;
			this.y = y;
			this.w = w;
			this.h = h;
			this.click = click;
		}
	}

	private final Screen parent;
	private final List<Hit> hits = new ArrayList<>();
	private final List<Bind> binds = new ArrayList<>();
	private final Map<Integer, Integer> uses = new HashMap<>();
	private final StringBuilder search = new StringBuilder();
	private boolean conflictsOnly;
	private Bind listening;
	private float scroll;
	private float maxScroll;
	private float unit = 1f;
	private float mx;
	private float my;
	private float sliderX;
	private boolean sliding;

	public KeybindsScreen(Screen parent) {
		this.parent = parent;
	}

	@Override
	public void init() {
		binds.clear();
		KeyBinding[] all = minecraft.options.keyBindings.clone();
		Arrays.sort(all);
		for (KeyBinding k : all) {
			binds.add(new Bind(I18n.translate(k.getCategory()), I18n.translate(k.getName()), k, null));
		}
		for (LegacyModule module : Modules.all()) {
			for (Setting setting : module.settings) {
				if (setting instanceof Setting.Key) {
					binds.add(new Bind("Velo", module.name + " · " + setting.name, null, (Setting.Key) setting));
				}
			}
		}
	}

	@Override
	public boolean shouldPauseGame() {
		return true;
	}

	@Override
	public void removed() {
		minecraft.options.save();
		Modules.saveSoon();
	}

	@Override
	public void render(int mouseX, int mouseY, float tickDelta) {
		if (minecraft.world == null) {
			renderBackground();
		}
		Window window = new Window(minecraft);
		int gs = window.getScale();
		unit = Math.max(1f, minecraft.height / REF_H);
		mx = mouseX * gs / unit;
		my = mouseY * gs / unit;
		float sw = minecraft.width / unit;
		float sh = minecraft.height / unit;

		uses.clear();
		for (Bind b : binds) {
			// module keys only conflict among themselves and with vanilla keys that are set
			if (b.code() != 0) {
				uses.merge(b.code(), 1, Integer::sum);
			}
		}

		hits.clear();
		GlStateManager.pushMatrix();
		float k = unit / gs;
		GlStateManager.scalef(k, k, 1f);
		float dev = Gfx.dev;
		Gfx.dev = unit;

		float w = Math.min(W, sw - 24f);
		float h = sh - 40f;
		float x = (sw - w) / 2f;
		float y = 20f;
		Gfx.rect(0, 0, sw, sh, 0x66000000);
		Gfx.round(x, y, w, h, 14f, 0xEC141418);
		Gfx.stroke(x, y, w, h, 14f, 1f, 0x1FFFFFFF);

		VFont bold = VFont.of(VFont.GEIST_BOLD, 13f);
		VFont font = VFont.of(VFont.GEIST, 10.5f);
		text(bold, "Controls", x + 18f, y + 22f, WHITE);
		button("Done", x + w - 66f, y + 12f, 50f, true, this::done);
		button("Reset all", x + w - 138f, y + 12f, 66f, false, this::resetAll);

		// search (always typing into it) and the conflicts filter
		float cy = y + 40f;
		int clashes = 0;
		for (Bind b : binds) {
			if (clash(b)) {
				clashes++;
			}
		}
		String chip = "Conflicts " + clashes;
		float cw = font.width(chip) + 22f;
		Gfx.round(x + 16f, cy, w - 40f - cw, 20f, 6f, 0x14FFFFFF);
		text(font, search.length() == 0 ? "Type to search..." : search + "_", x + 25f, cy + 10f, search.length() == 0 ? TEXT_3 : WHITE);
		button(chip, x + w - 16f - cw, cy, cw, conflictsOnly, () -> {
			conflictsOnly = !conflictsOnly;
			scroll = 0f;
		});

		// mouse options the vanilla screen had
		float oy = y + 64f;
		float sens = minecraft.options.mouseSensitivity;
		text(font, "Sensitivity " + Math.round(sens * 200f) + "%", x + 18f, oy + 10f, TEXT_2);
		sliderX = x + 118f;
		if (sliding && Mouse.isButtonDown(0)) {
			minecraft.options.mouseSensitivity = Math.max(0f, Math.min(1f, (mx - sliderX) / 130f));
		} else {
			sliding = false;
		}
		Gfx.round(sliderX, oy + 8f, 130f, 4f, 2f, 0x26FFFFFF);
		Gfx.round(sliderX, oy + 8f, 130f * sens, 4f, 2f, WHITE);
		Gfx.circle(sliderX + 130f * sens, oy + 10f, 5f, WHITE);
		hits.add(new Hit(sliderX - 5f, oy + 2f, 140f, 16f, () -> sliding = true));
		button("Invert mouse", x + w - 100f, oy, 84f, minecraft.options.invertMouseY,
				() -> minecraft.options.invertMouseY = !minecraft.options.invertMouseY);

		// the list
		float top = y + HEAD + 6f;
		float height = y + h - 8f - top;
		Gfx.scissorPx(Math.round(x * unit), Math.round(top * unit), Math.round(w * unit), Math.round(height * unit));
		String query = search.toString().toLowerCase(Locale.ROOT);
		float ry = top - scroll;
		String group = null;
		for (Bind b : binds) {
			if (conflictsOnly && !clash(b)) {
				continue;
			}
			if (!query.isEmpty() && !(b.name + " " + b.group + " " + keyName(b.code())).toLowerCase(Locale.ROOT).contains(query)) {
				continue;
			}
			if (!b.group.equals(group)) {
				group = b.group;
				if (ry + ROW > top && ry < top + height) {
					text(VFont.of(VFont.GEIST_BOLD, 10.5f), group, x + 18f, ry + 15f, TEXT_3);
				}
				ry += ROW;
			}
			if (ry + ROW > top && ry < top + height) {
				row(b, font, x + 12f, ry, w - 24f, top, height);
			}
			ry += ROW;
		}
		if (group == null) {
			text(font, conflictsOnly && query.isEmpty() ? "No conflicts." : "Nothing found.", x + 18f, top + 14f, TEXT_3);
		}
		maxScroll = Math.max(0f, ry + scroll - top - height);
		scroll = Math.min(scroll, maxScroll);
		Gfx.noScissor();

		Gfx.dev = dev;
		GlStateManager.popMatrix();
		GlStateManager.color4f(1f, 1f, 1f, 1f);
	}

	private void row(Bind b, VFont font, float x, float y, float w, float top, float height) {
		boolean visible = my >= top && my < top + height;
		if (visible && inside(x, y, w, ROW)) {
			Gfx.round(x, y + 1f, w, ROW - 2f, 6f, 0x10FFFFFF);
		}
		text(font, font.fit(b.name, w - 190f), x + 8f, y + ROW / 2f, TEXT_2);
		boolean wait = listening == b;
		boolean clash = clash(b);
		float kx = x + w - 122f;
		Gfx.round(kx, y + 3f, 116f, ROW - 6f, 6f, wait ? WHITE : clash ? 0x40E5373E : 0x1AFFFFFF);
		if (clash && !wait) {
			Gfx.stroke(kx, y + 3f, 116f, ROW - 6f, 6f, 1f, RED);
		}
		String key = wait ? "Press a key..." : keyName(b.code());
		text(font, key, kx + (116f - font.width(key)) / 2f, y + ROW / 2f, wait ? 0xFF141416 : b.code() == 0 ? TEXT_3 : WHITE);
		if (visible) {
			hits.add(new Hit(kx, y + 3f, 116f, ROW - 6f, () -> listening = b));
		}
		if (b.vanilla != null && b.vanilla.getKeyCode() != b.vanilla.getDefaultKeyCode()) {
			float rx = kx - 46f;
			text(font, "Reset", rx + 6f, y + ROW / 2f, visible && inside(rx, y, 40f, ROW) ? WHITE : TEXT_3);
			if (visible) {
				hits.add(new Hit(rx, y, 40f, ROW, () -> bind(b, b.vanilla.getDefaultKeyCode())));
			}
		}
	}

	private boolean clash(Bind b) {
		return b.code() != 0 && uses.getOrDefault(b.code(), 0) > 1;
	}

	private static String keyName(int code) {
		if (code == 0) {
			return "None";
		}
		if (code < 0) {
			int button = code + 100;
			return button == 0 ? "Left Mouse" : button == 1 ? "Right Mouse" : button == 2 ? "Middle Mouse" : "Mouse " + (button + 1);
		}
		if (code >= 256) {
			return String.valueOf((char) (code - 256)).toUpperCase(Locale.ROOT);
		}
		String name = Keyboard.getKeyName(code);
		return name == null ? "#" + code : name;
	}

	private void bind(Bind b, int code) {
		if (b.vanilla != null) {
			minecraft.options.setKeyCode(b.vanilla, code);
			KeyBinding.resetMapping();
		} else {
			// module keys are keyboard only
			b.velo.value = code > 0 && code < 256 ? code : 0;
			Modules.saveSoon();
		}
	}

	private void resetAll() {
		for (Bind b : binds) {
			if (b.vanilla != null) {
				bind(b, b.vanilla.getDefaultKeyCode());
			}
		}
	}

	private void done() {
		minecraft.openScreen(parent);
	}

	private void button(String label, float x, float y, float w, boolean on, Runnable click) {
		VFont font = VFont.of(VFont.GEIST_BOLD, 10.5f);
		Gfx.round(x, y, w, 20f, 6f, on ? WHITE : inside(x, y, w, 20f) ? 0x2EFFFFFF : 0x1AFFFFFF);
		text(font, label, x + (w - font.width(label)) / 2f, y + 10f, on ? 0xFF141416 : WHITE);
		hits.add(new Hit(x, y, w, 20f, click));
	}

	private boolean inside(float x, float y, float w, float h) {
		return mx >= x && mx < x + w && my >= y && my < y + h;
	}

	private static void text(VFont f, String s, float x, float cy, int color) {
		f.draw(s, x, cy - f.capHeight() / 2f, color);
	}

	@Override
	protected void mouseClicked(int mouseX, int mouseY, int button) {
		if (listening != null) {
			bind(listening, button - 100);
			listening = null;
			return;
		}
		if (button != 0) {
			return;
		}
		int gs = new Window(minecraft).getScale();
		mx = mouseX * gs / unit;
		my = mouseY * gs / unit;
		for (Hit hit : new ArrayList<>(hits)) {
			if (inside(hit.x, hit.y, hit.w, hit.h)) {
				hit.click.run();
				return;
			}
		}
	}

	@Override
	public void handleMouse() {
		int wheel = Mouse.getEventDWheel();
		if (wheel != 0) {
			scroll = Math.max(0f, Math.min(maxScroll, scroll + (wheel > 0 ? -ROW * 2 : ROW * 2)));
		}
		super.handleMouse();
	}

	@Override
	protected void keyPressed(char chr, int key) {
		if (listening != null) {
			// as in vanilla: Escape unbinds
			bind(listening, key == Keyboard.KEY_ESCAPE ? 0 : key == 0 ? chr + 256 : key);
			listening = null;
		} else if (key == Keyboard.KEY_ESCAPE) {
			done();
		} else if (key == Keyboard.KEY_BACK) {
			if (search.length() > 0) {
				search.setLength(search.length() - 1);
			}
			scroll = 0f;
		} else if (chr >= 32 && chr != 127 && search.length() < 40) {
			search.append(chr);
			scroll = 0f;
		}
	}
}
