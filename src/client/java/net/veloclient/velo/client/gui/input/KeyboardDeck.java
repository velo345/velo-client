package net.veloclient.velo.client.gui.input;

import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;
import net.veloclient.velo.client.gui.title.MenuKit;
import net.veloclient.velo.client.gui.widget.InputShapes;
import net.veloclient.velo.client.gui.widget.VeloAnim;
import net.veloclient.velo.client.gui.widget.VeloDraw;
import net.veloclient.velo.client.gui.widget.VeloUi;
import net.veloclient.velo.client.input.InputDevices;
import net.veloclient.velo.client.util.ClientCompat;
import net.veloclient.velo.client.util.Keys;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * A keyboard drawn to scale into a rectangle: real key widths in every common size, ANSI or ISO, the player's own
 * legends, and keys that go down while they're held. What a key means is the caller's business ({@link KeyLook}).
 */
public final class KeyboardDeck {

	private static final int FREE = 0xFF3DDC97;
	private static final int CONFLICT = 0xFFFF5A5F;

	/** A key: its id and place in key units. {@code isoEnter} is the tall Enter, 1.5 wide on top and 1.25 below. */
	public record Cap(String id, float x, float y, float w, float h, boolean isoEnter) {
	}

	public record Board(List<Cap> caps, float width, float height) {
		public boolean has(String id) {
			return caps.stream().anyMatch(c -> c.id().equals(id));
		}
	}

	/** Where each key was drawn (GUI units), keyed by id: x, y, width, height. */
	public interface Placed {
		void at(String id, float x, float y, float w, float h);
	}

	private KeyboardDeck() {
	}

	// ---- Layouts ----

	/** A row of keys from left to right: names, each optionally "name:width"; "_:width" leaves a gap. */
	private static void row(List<Cap> caps, float x, float y, String keys) {
		for (String key : keys.split(" ")) {
			int colon = key.indexOf(':');
			String name = colon < 0 ? key : key.substring(0, colon);
			float w = colon < 0 ? 1f : Float.parseFloat(key.substring(colon + 1));
			if (!name.equals("_")) {
				caps.add(new Cap("key.keyboard." + name, x, y, w, 1f, false));
			}
			x += w;
		}
	}

	public static Board board(InputDevices.Size size, boolean iso, String isoKey) {
		List<Cap> caps = new ArrayList<>();
		boolean fRow = size == InputDevices.Size.FULL || size == InputDevices.Size.TKL || size == InputDevices.Size.P75;
		float gap = size == InputDevices.Size.FULL || size == InputDevices.Size.TKL ? 0.3f : size == InputDevices.Size.P75 ? 0.15f : 0f;
		float top = fRow ? 1f + gap : 0f;
		if (size == InputDevices.Size.P75) {
			row(caps, 0, 0, "escape f1 f2 f3 f4 f5 f6 f7 f8 f9 f10 f11 f12 print.screen insert delete");
		} else if (fRow) {
			row(caps, 0, 0, "escape _:1 f1 f2 f3 f4 _:0.5 f5 f6 f7 f8 _:0.5 f9 f10 f11 f12");
		}
		boolean escOnNumbers = size == InputDevices.Size.P65 || size == InputDevices.Size.P60;
		row(caps, 0, top, (escOnNumbers ? "escape" : "grave.accent") + " 1 2 3 4 5 6 7 8 9 0 minus equal backspace:2");
		row(caps, 0, top + 1, "tab:1.5 q w e r t y u i o p left.bracket right.bracket" + (iso ? "" : " backslash:1.5"));
		row(caps, 0, top + 2, "caps.lock:1.75 a s d f g h j k l semicolon apostrophe " + (iso ? "backslash" : "enter:2.25"));
		if (iso) {
			caps.add(new Cap("key.keyboard.enter", 13.5f, top + 1, 1.5f, 2f, true));
		}
		String shiftRow = iso ? "left.shift:1.25 " + isoKey.substring("key.keyboard.".length()) : "left.shift:2.25";
		boolean arrowsInside = size == InputDevices.Size.P75 || size == InputDevices.Size.P65;
		row(caps, 0, top + 3, shiftRow + " z x c v b n m comma period slash right.shift:" + (arrowsInside ? "1.75" : "2.75"));
		if (arrowsInside) {
			// the gap is the keyboard's own Fn key, which the game never sees
			row(caps, 0, top + 4, "left.control:1.25 left.win:1.25 left.alt:1.25 space:6.25 right.alt right.control _ left down right");
			row(caps, 14, top + 3, "up");
			String[] side = size == InputDevices.Size.P75 ? new String[] {"home", "page.up", "page.down", "end"}
					: new String[] {"delete", "page.up", "page.down"};
			for (int i = 0; i < side.length; i++) {
				row(caps, 15, top + i, side[i]);
			}
		} else {
			row(caps, 0, top + 4, "left.control:1.25 left.win:1.25 left.alt:1.25 space:6.25 right.alt:1.25 right.win:1.25 menu:1.25 right.control:1.25");
		}
		float width = arrowsInside ? 16f : 15f;
		if (size == InputDevices.Size.FULL || size == InputDevices.Size.TKL) {
			row(caps, 15.25f, 0, "print.screen scroll.lock pause");
			row(caps, 15.25f, top, "insert home page.up");
			row(caps, 15.25f, top + 1, "delete end page.down");
			row(caps, 15.25f, top + 3, "_ up");
			row(caps, 15.25f, top + 4, "left down right");
			width = 18.25f;
		}
		if (size == InputDevices.Size.FULL) {
			float x = 18.5f;
			row(caps, x, top, "num.lock keypad.divide keypad.multiply keypad.subtract");
			row(caps, x, top + 1, "keypad.7 keypad.8 keypad.9");
			row(caps, x, top + 2, "keypad.4 keypad.5 keypad.6");
			row(caps, x, top + 3, "keypad.1 keypad.2 keypad.3");
			row(caps, x, top + 4, "keypad.0:2 keypad.decimal");
			caps.add(new Cap("key.keyboard.keypad.add", x + 3, top + 1, 1f, 2f, false));
			caps.add(new Cap("key.keyboard.keypad.enter", x + 3, top + 3, 1f, 2f, false));
			width = 22.5f;
		}
		return new Board(caps, width, top + 5f);
	}

	// ---- Drawing ----

	/** How large one key unit can be for this board inside a rectangle (GUI units). */
	public static float unit(Board board, float w, float h) {
		return Math.min((w - 12) / board.width(), (h - 12) / board.height());
	}

	/**
	 * Draws the board centred in the rectangle. {@code look} says what each key carries, {@code placed} hears where
	 * the keys went and {@code hits} collects their click areas.
	 */
	public static void render(DrawContext context, TextRenderer renderer, Board board, KeyLegends legends, float x, float y, float w, float h,
			int mouseX, int mouseY, Function<String, KeyLook> look, Consumer<String> click, List<VeloUi.Hit> hits, Placed placed) {
		float px = 1f / Math.max(1, ClientCompat.guiScale());
		float u = snap(unit(board, w, h), px);
		if (u < 6) {
			return;
		}
		float bw = board.width() * u;
		float bh = board.height() * u;
		float ox = snap(x + (w - bw) / 2f, px);
		float oy = snap(y + (h - bh) / 2f, px);
		float pad = snap(Math.min(9f, u * 0.5f), px);
		float well = snap(pad * 0.45f, px);
		float depth = Math.max(px * 4, snap(u * 0.22f, px));

		// The case: a frame with a front edge, and the sunken plate the switches sit in.
		float cr = pad + 2;
		VeloDraw.fillRounded(context, ox - pad, oy - pad, bw + pad * 2, bh + pad * 2 + depth, cr, 0xFF0C0C10);
		VeloDraw.fillRounded(context, ox - pad, oy - pad, bw + pad * 2, bh + pad * 2, cr, 0xFF4A4A55);
		VeloDraw.fillRounded(context, ox - pad, oy - pad + px * 2, bw + pad * 2, bh + pad * 2 - px * 2, cr, 0xFF2A2A32);
		VeloDraw.fillRounded(context, ox - well, oy - well, bw + well * 2, bh + well * 2, well + 2, 0xFF08080B);
		VeloDraw.fillRounded(context, ox - well, oy - well + px * 2, bw + well * 2, bh + well * 2 - px * 2, well + 2, 0xFF121217);

		float gap = Math.max(px * 2, snap(u * 0.06f, px));
		float radius = Math.max(1.5f, u * 0.14f);
		float side = Math.max(px * 2, snap(u * 0.09f, px));
		float back = Math.max(px, snap(u * 0.04f, px));
		float front = Math.max(px * 3, snap(u * 0.18f, px));
		List<Runnable> legendsLater = new ArrayList<>();
		List<Runnable> tallLater = new ArrayList<>();
		VeloDraw.beginBatch();
		for (Cap cap : board.caps()) {
			String id = cap.id();
			KeyLook state = look.apply(id);
			float kx = snap(ox + cap.x() * u + gap / 2, px);
			float ky = snap(oy + cap.y() * u + gap / 2, px);
			float kw = snap(cap.w() * u - gap, px);
			float kh = snap(cap.h() * u - gap, px);
			boolean hover = VeloUi.inside(mouseX, mouseY, Math.round(kx), Math.round(ky), Math.round(kw), Math.round(kh));
			boolean down = isDown(id);
			float sink = down ? snap(front * 0.6f, px) : 0;
			int face = face(state, hover, down);
			int skirt = VeloAnim.lerpArgb(face, 0xFF000000, 0.42f);
			// the sculpted top, smaller than the cap's footprint: what's left around it is the cap's sides
			float fx = kx + side;
			float fy = ky + back + sink;
			float fw = kw - side * 2;
			float fh = kh - back - front;
			if (cap.isoEnter()) {
				float notch = snap(0.25f * u, px);
				float mid = snap(oy + (cap.y() + 1) * u - gap / 2, px);
				tallLater.add(() -> {
					InputShapes.fill(context, isoOutline(kx, ky + sink, kw, kh - sink, notch, mid, radius), skirt, skirt);
					float[] top = isoOutline(fx, fy, fw, fh, notch, mid - front, radius);
					InputShapes.fill(context, top, lighten(face, 0.09f), face);
					if (state.conflict() || state.selected() || state.free()) {
						InputShapes.stroke(context, top, state.selected() ? 1.2f : 1f, ring(state));
					}
				});
			} else {
				VeloDraw.fillRounded(context, kx, ky + px * 3, kw, kh, radius + 1, 0x90000000);
				VeloDraw.fillRounded(context, kx, ky + sink, kw, kh - sink, radius + 1, lighten(skirt, 0.08f));
				VeloDraw.fillRounded(context, kx, ky + sink + px * 2, kw, kh - sink - px * 2, radius + 1, skirt);
				// a light rim along the back of the top, then the face
				VeloDraw.fillRounded(context, fx, fy, fw, fh, radius, lighten(face, state.dim() ? 0.03f : 0.18f));
				VeloDraw.fillRounded(context, fx, fy + px, fw, fh - px, radius, face);
				if (state.tint() != 0 && !state.dim() && !state.selected()) {
					float bar = Math.max(px * 2, snap(u * 0.07f, px));
					VeloDraw.fillRounded(context, fx + fw * 0.22f, ky + kh - front / 2 - bar / 2, fw * 0.56f, bar, bar / 2,
							state.conflict() ? CONFLICT : state.tint());
				}
				if (state.conflict() || state.free()) {
					VeloDraw.strokeRounded(context, fx, fy, fw, fh, radius, 1f, state.conflict() ? CONFLICT : 0x803DDC97);
				}
				if (state.selected()) {
					VeloDraw.strokeRounded(context, kx - 1.5f, ky - 1.5f, kw + 3, kh + 3, radius + 2, 1.5f, 0xFFFFFFFF);
				}
			}
			legendsLater.add(() -> legend(context, renderer, legends, cap, state, fx, fy, fw, fh, u));
			placed.at(id, kx, ky, kw, kh);
			hits.add(new VeloUi.Hit(Math.round(kx), Math.round(ky), Math.round(kw), Math.round(kh), () -> click.accept(id)));
		}
		VeloDraw.endBatch(context);
		tallLater.forEach(Runnable::run);
		legendsLater.forEach(Runnable::run);
	}

	private static float[] isoOutline(float x, float y, float w, float h, float notch, float mid, float radius) {
		return InputShapes.rounded(radius, x, y, x + w, y, x + w, y + h, x + notch, y + h, x + notch, mid, x, mid);
	}

	static float snap(float value, float pixel) {
		return Math.round(value / pixel) * pixel;
	}

	static int lighten(int argb, float amount) {
		return VeloAnim.lerpArgb(argb, argb | 0x00FFFFFF, amount);
	}

	static int face(KeyLook state, boolean hover, boolean down) {
		int face = state.reserved() ? 0xFF1C1C21 : 0xFF2C2C34;
		if (state.tint() != 0) {
			face = VeloAnim.lerpArgb(face, state.conflict() ? CONFLICT : state.tint(), 0.26f);
		} else if (state.free()) {
			face = VeloAnim.lerpArgb(face, FREE, 0.07f);
		}
		if (state.dim()) {
			face = 0xFF1B1B20;
		}
		if (down) {
			// a pale accent only tints the pressed cap, so its light legend stays readable
			face = VeloAnim.lerpArgb(face, MenuKit.accent(), VeloAnim.inkOn(MenuKit.accent()) == 0xFFFFFFFF ? 0.55f : 0.28f);
		}
		if (state.selected()) {
			face = MenuKit.accent();   // the whole cap, not just a hairline ring: the pick has to be seen at a glance
		}
		return hover ? lighten(face, 0.1f) : face;
	}

	private static int ring(KeyLook state) {
		return state.selected() ? 0xFFFFFFFF : state.conflict() ? CONFLICT : 0x803DDC97;
	}

	private static void legend(DrawContext context, TextRenderer renderer, KeyLegends legends, Cap cap, KeyLook state,
			float x, float y, float w, float h, float u) {
		int colour = state.selected() ? MenuKit.onAccent() : state.dim() ? 0xFF4C4C56 : state.reserved() ? 0xFFA2A2AC : 0xFFF2F2F5;
		if (cap.isoEnter()) {
			word(context, renderer, "Enter", x + 1, y + u * 0.3f, w - 2, u * 0.7f, colour);
			return;
		}
		String id = cap.id();
		String main = legends.main(id);
		String shifted = legends.shifted(id);
		boolean tagged = state.tag() != null && u >= 26 && h >= 20 && !state.dim()
				&& MenuKit.width(renderer, MenuKit.small(state.tag())) <= w - 2;
		float room = tagged ? h - 8 : h;
		if (shifted != null && !shifted.equals(main) && room >= MenuKit.H_UI * 2 + 3) {
			float step = Math.min(10f, room / 2f);
			float top = y + (room - step - MenuKit.H_UI) / 2f;
			label(context, renderer, MenuKit.ui(shifted), x, top, w, state.selected() ? colour : state.dim() ? 0xFF3E3E47 : 0xFF9A9AA6);
			label(context, renderer, MenuKit.uiBold(main), x, top + step, w, colour);
		} else {
			word(context, renderer, main, x, y, w, room, colour);
		}
		if (tagged) {
			label(context, renderer, MenuKit.small(state.tag()), x, y + h - 8, w, state.selected() ? colour : state.conflict() ? 0xFFFFB0B2 : 0xFFC4C4CE);
		}
	}

	/**
	 * A key's name. Single characters are printed large, every longer name in the same small size so neighbouring caps
	 * match; only a cap with room for it splits a long name over two lines.
	 */
	private static void word(DrawContext context, TextRenderer renderer, String name, float x, float y, float w, float h, int colour) {
		if (name.codePointCount(0, name.length()) == 1) {
			label(context, renderer, MenuKit.uiBold(name), x, y + (h - MenuKit.CAP_UI) / 2f, w, colour);
			return;
		}
		Text small = MenuKit.small(name);
		String[] lines = switch (name) {
			case "PrtSc" -> new String[] {"Prt", "Sc"};
			case "ScrLk" -> new String[] {"Scr", "Lk"};
			case "PgUp" -> new String[] {"Pg", "Up"};
			case "PgDn" -> new String[] {"Pg", "Dn"};
			default -> null;
		};
		if (lines != null && MenuKit.width(renderer, small) > w - 2 && h >= 13) {
			float top = y + (h - 13) / 2f;
			label(context, renderer, MenuKit.small(lines[0]), x, top, w, colour);
			label(context, renderer, MenuKit.small(lines[1]), x, top + 7, w, colour);
			return;
		}
		if (MenuKit.width(renderer, small) > w - 2) {
			// a shorter name at the same size beats the full one shrunk smaller than its neighbours
			small = MenuKit.small(switch (name) {
				case "PrtSc" -> "Prt";
				case "ScrLk" -> "Scr";
				case "Pause" -> "Pau";
				case "Home" -> "Hom";
				case "PgUp" -> "PgU";
				case "PgDn" -> "PgD";
				case "Enter" -> "Ent";
				default -> name;
			});
		}
		label(context, renderer, small, x, y + (h - 6) / 2f, w, colour);
	}

	/** Centred on [x, x + w]; shrinks to fit rather than being cut off. */
	static void label(DrawContext context, TextRenderer renderer, Text text, float x, float y, float w, int colour) {
		int width = MenuKit.width(renderer, text);
		float scale = Math.min(1f, (w - 2) / Math.max(1f, width));
		float px = 1f / Math.max(1, ClientCompat.guiScale());
		context.getMatrices().pushMatrix();
		float left = snap(x + (w - width * scale) / 2f, px);
		float down = snap(y, px);
		context.getMatrices().translate(left, down);
		context.getMatrices().scale(scale, scale);
		MenuKit.text(context, renderer, text, 0, 0, colour);
		context.getMatrices().popMatrix();
	}

	/** Whether the player is holding this key right now. */
	static boolean isDown(String id) {
		try {
			//? if <26.1 {
			int code = net.minecraft.client.util.InputUtil.fromTranslationKey(id).getCode();
			//?} else {
			/*int code = com.mojang.blaze3d.platform.InputConstants.getKey(id).getValue();
			*///?}
			return code > 0 && Keys.isKeyDown(code);
		} catch (RuntimeException e) {
			return false;
		}
	}
}
