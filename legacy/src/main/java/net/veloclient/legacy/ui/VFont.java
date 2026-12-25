package net.veloclient.legacy.ui;

import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.render.texture.TextureUtil;
import net.minecraft.client.render.vertex.BufferBuilder;
import net.minecraft.client.render.vertex.DefaultVertexFormat;
import net.minecraft.client.render.vertex.Tesselator;
import net.veloclient.legacy.VeloLegacy;
import org.lwjgl.opengl.GL11;

import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.font.FontRenderContext;
import java.awt.font.GlyphVector;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * Velo's fonts (Geist for the menus, Inter and the other HUD Style fonts for the HUD) on 1.8.9, which only knows its
 * bitmap font: each font is rasterised once per on-screen pixel size into a glyph atlas, so text is always drawn 1:1 -
 * crisp at every GUI scale, like the modern versions' oversampled fonts.
 *
 * <p>Positions are in the caller's units with {@link Gfx#dev} device pixels per unit; {@code y} is the top of the
 * capital letters (so centring text in a box is {@code y = top + (h - capHeight) / 2}). Section-sign colour codes work.
 * A string with characters the font lacks falls back to Minecraft's own font (callers check {@link #covers}).
 */
public final class VFont {

	public static final String GEIST = "geist_medium";
	public static final String GEIST_BOLD = "geist_semibold";
	public static final String MONO = "geist_mono_medium";
	public static final String INTER = "inter_medium";

	private static final Map<String, Font> BASE = new HashMap<>();
	/** Every size in use, least recently used first; old sizes (a HUD scale slider dragged through) are let go. */
	private static final java.util.LinkedHashMap<String, VFont> SIZED = new java.util.LinkedHashMap<>(16, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<String, VFont> eldest) {
			if (size() > 48) {
				TextureUtil.deleteTextures(eldest.getValue().texture);
				return true;
			}
			return false;
		}
	};
	private static final Verts GLYPHS = new Verts(6);
	/** name -> "name@px" per size, so looking a size up builds no string. */
	private static final Map<String, String[]> KEYS = new HashMap<>();
	private static final String EXTRA = "•…–—→←↑↓✓×·❤∞§";
	private static final int[] FORMAT_COLORS = new int[16];

	static {
		for (int i = 0; i < 16; i++) {
			int j = (i >> 3 & 1) * 85;
			int r = (i >> 2 & 1) * 170 + j;
			int g = (i >> 1 & 1) * 170 + j;
			int b = (i & 1) * 170 + j;
			if (i == 6) {
				r += 85;
			}
			FORMAT_COLORS[i] = r << 16 | g << 8 | b;
		}
	}

	private final int texture;
	private final int atlasW;
	private final int atlasH;
	private final float[] advance = new float[0x2800];
	private final int[][] cell = new int[0x2800][];   // {u, v, w, h, offX, offY}
	/** Cap height in pixels. */
	final int capPx;
	final int px;

	private VFont(Font font, int px) {
		this.px = px;
		Font f = font.deriveFont((float) px);
		FontRenderContext frc = new FontRenderContext(null, true, true);
		StringBuilder chars = new StringBuilder();
		for (char c = 32; c < 127; c++) {
			chars.append(c);
		}
		for (char c = 160; c < 383; c++) {
			chars.append(c);
		}
		chars.append(EXTRA);
		int pad = 2;
		int x = pad;
		int y = pad;
		int rowH = 0;
		int width = 512;
		Map<Character, Rectangle> bounds = new HashMap<>();
		Map<Character, int[]> place = new HashMap<>();
		for (int i = 0; i < chars.length(); i++) {
			char c = chars.charAt(i);
			if (!f.canDisplay(c)) {
				continue;
			}
			GlyphVector gv = f.createGlyphVector(frc, String.valueOf(c));
			advance[c] = (float) gv.getGlyphMetrics(0).getAdvanceX();
			Rectangle r = gv.getPixelBounds(frc, 0, 0);
			if (r.width <= 0 || r.height <= 0) {
				cell[c] = new int[] {0, 0, 0, 0, 0, 0};
				continue;
			}
			if (x + r.width + pad > width) {
				x = pad;
				y += rowH + pad;
				rowH = 0;
			}
			bounds.put(c, r);
			place.put(c, new int[] {x, y});
			x += r.width + pad;
			rowH = Math.max(rowH, r.height);
		}
		int height = Integer.highestOneBit(Math.max(16, y + rowH + pad) - 1) << 1;
		BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = img.createGraphics();
		g.setFont(f);
		g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
		g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
		g.setColor(java.awt.Color.WHITE);
		for (Map.Entry<Character, Rectangle> e : bounds.entrySet()) {
			char c = e.getKey();
			Rectangle r = e.getValue();
			int[] p = place.get(c);
			g.drawString(String.valueOf(c), p[0] - r.x, p[1] - r.y);
			cell[c] = new int[] {p[0], p[1], r.width, r.height, r.x, r.y};
		}
		g.dispose();
		Rectangle cap = f.createGlyphVector(frc, "H").getPixelBounds(frc, 0, 0);
		capPx = Math.max(1, cap.height);
		atlasW = width;
		atlasH = height;
		texture = TextureUtil.genTextures();
		TextureUtil.upload(texture, img, false, false);
	}

	private static Font base(String name) {
		return BASE.computeIfAbsent(name, n -> {
			try (InputStream in = VFont.class.getResourceAsStream("/assets/velo-client/font/" + n + ".ttf")) {
				if (in == null) {
					throw new IllegalStateException("missing font " + n);
				}
				return Font.createFont(Font.TRUETYPE_FONT, in);
			} catch (Exception e) {
				VeloLegacy.LOGGER.warn("Velo: font {} couldn't be loaded", n, e);
				return new Font(Font.SANS_SERIF, Font.PLAIN, 12);
			}
		});
	}

	/** The font {@code name} at {@code size} units (em size) for the current {@link Gfx#dev}. */
	public static VFont of(String name, float size) {
		int px = Math.max(4, Math.round(size * Gfx.dev));
		String key;
		if (px < 256) {
			String[] keys = KEYS.computeIfAbsent(name, n -> new String[256]);
			key = keys[px];
			if (key == null) {
				key = keys[px] = name + "@" + px;
			}
		} else {
			key = name + "@" + px;
		}
		VFont f = SIZED.get(key);
		if (f == null) {
			f = new VFont(base(name), px);
			SIZED.put(key, f);
		}
		return f;
	}

	/** Cap height in the caller's units. */
	public float capHeight() {
		return capPx / Gfx.dev;
	}

	public boolean covers(String s) {
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			if (c == '§') {
				i++;
				continue;
			}
			if (c >= advance.length || cell[c] == null) {
				return false;
			}
		}
		return true;
	}

	/** Width in units. */
	public float width(String s) {
		float w = 0;
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			if (c == '§') {
				i++;
				continue;
			}
			if (c < advance.length && cell[c] != null) {
				w += advance[c];
			} else {
				w += advance['?'];
			}
		}
		return w / Gfx.dev;
	}

	/** Draws {@code s} with the top of its capitals at {@code y}; returns the width in units. */
	public float draw(String s, float x, float y, int argb) {
		float width = layout(s, x, y, argb, false);
		submit();
		return width;
	}

	/** Shadow and text in one draw, the shadow's glyphs first. */
	public float drawShadow(String s, float x, float y, int argb) {
		float off = Math.max(1f, Math.round(Gfx.dev * 0.5f)) / Gfx.dev;
		int shadow = ((argb & 0xFCFCFC) >> 2) | (argb & 0xFF000000);
		layout(s, x + off, y + off, shadow, true);
		float width = layout(s, x, y, argb, false);
		submit();
		return width;
	}

	/** Collects the quads of {@code s} in device pixels; returns the width in units. */
	private float layout(String s, float x, float y, int argb, boolean shadow) {
		if ((argb & 0xFC000000) == 0) {
			argb |= 0xFF000000;
		}
		float d = Gfx.dev;
		// work in device pixels: the glyphs map 1:1 onto the screen
		float penX = Math.round(x * d);
		float baseY = Math.round(y * d) + capPx;
		int color = argb;
		int packed = pack(color);
		int a = (argb >>> 24) & 0xFF;
		float startX = penX;
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			if (c == '§' && i + 1 < s.length()) {
				int code = "0123456789abcdefklmnor".indexOf(Character.toLowerCase(s.charAt(++i)));
				if (code >= 0 && code < 16) {
					int rgb = FORMAT_COLORS[code];
					if (shadow) {
						rgb = (rgb & 0xFCFCFC) >> 2;
					}
					color = a << 24 | rgb;
				} else if (code == 21) {
					color = argb;
				}
				packed = pack(color);
				continue;
			}
			int[] cl = c < cell.length ? cell[c] : null;
			if (cl == null) {
				c = '?';
				cl = cell[c];
				if (cl == null) {
					continue;
				}
			}
			if (cl[2] > 0) {
				float gx = Math.round(penX) + cl[4];
				float gy = baseY + cl[5];
				float u0 = cl[0] / (float) atlasW, v0 = cl[1] / (float) atlasH;
				float u1 = (cl[0] + cl[2]) / (float) atlasW, v1 = (cl[1] + cl[3]) / (float) atlasH;
				GLYPHS.textured(gx, gy + cl[3], u0, v1, packed);
				GLYPHS.textured(gx + cl[2], gy + cl[3], u1, v1, packed);
				GLYPHS.textured(gx + cl[2], gy, u1, v0, packed);
				GLYPHS.textured(gx, gy, u0, v0, packed);
			}
			penX += advance[c];
		}
		return (penX - startX) / d;
	}

	private static int pack(int argb) {
		return Verts.packed((argb >> 16) & 0xFF, (argb >> 8) & 0xFF, argb & 0xFF, (argb >>> 24) & 0xFF);
	}

	private void submit() {
		Gfx.flush();
		float d = Gfx.dev;
		GlStateManager.enableTexture();
		GlStateManager.enableBlend();
		GlStateManager.disableAlphaTest();
		GlStateManager.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
		GlStateManager.bindTexture(texture);
		GlStateManager.pushMatrix();
		GlStateManager.scalef(1f / d, 1f / d, 1f);
		Tesselator t = Tesselator.getInstance();
		BufferBuilder b = t.getBuffer();
		b.begin(GL11.GL_QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
		GLYPHS.into(b);
		t.end();
		GlStateManager.popMatrix();
		GlStateManager.enableAlphaTest();
		GlStateManager.color4f(1f, 1f, 1f, 1f);
	}

	/** Cuts {@code s} to {@code maxW} units with an ellipsis. */
	public String fit(String s, float maxW) {
		if (width(s) <= maxW) {
			return s;
		}
		String dots = "…";
		int n = s.length();
		while (n > 0 && width(s.substring(0, n) + dots) > maxW) {
			n--;
		}
		return s.substring(0, n).trim() + dots;
	}

	/** Word wrap to {@code maxW} units, at most {@code maxLines} lines (the last one ellipsised). */
	public java.util.List<String> wrap(String s, float maxW, int maxLines) {
		java.util.List<String> lines = new java.util.ArrayList<>();
		StringBuilder line = new StringBuilder();
		for (String word : s.split(" ")) {
			String next = line.length() == 0 ? word : line + " " + word;
			if (width(next) > maxW && line.length() > 0) {
				lines.add(line.toString());
				line = new StringBuilder(word);
			} else {
				line = new StringBuilder(next);
			}
		}
		if (line.length() > 0) {
			lines.add(line.toString());
		}
		if (lines.size() > maxLines) {
			java.util.List<String> cut = new java.util.ArrayList<>(lines.subList(0, maxLines));
			cut.set(maxLines - 1, fit(cut.get(maxLines - 1) + " " + lines.get(maxLines), maxW));
			return cut;
		}
		return lines;
	}
}
