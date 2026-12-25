package net.veloclient.velo.devbuild.rewind.studio;

import javax.imageio.ImageIO;
import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.LinearGradientPaint;
import java.awt.Paint;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.font.FontRenderContext;
import java.awt.font.GlyphVector;
import java.awt.font.TextAttribute;
import java.awt.geom.AffineTransform;
import java.awt.geom.Area;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Draws texts: letters as outlines, laid out in em units around the text's middle, then filled, outlined, shaded and lit
 * with Java2D. The same outlines are what the 3D texts are cut from.
 */
public final class TypeRaster {

	/** One letter: its outline around its own middle, where that middle sits (em, y down) and which piece it belongs to. */
	public record Glyph(Shape shape, double x, double y, double turn, int letter, int word, int line) {
	}

	public record Layout(List<Glyph> glyphs, double width, double height, int letters, int words, int lines) {
		int count(String unit) {
			return switch (unit) {
				case "Letter" -> letters;
				case "Word" -> words;
				case "Line" -> lines;
				default -> 1;
			};
		}

		static int index(Glyph g, String unit) {
			return switch (unit) {
				case "Letter" -> g.letter;
				case "Word" -> g.word;
				case "Line" -> g.line;
				default -> 0;
			};
		}
	}

	/** A drawn text: the picture and where its middle lies seen from the text's middle, in pixels. */
	public record Result(BufferedImage image, double x, double y) {
	}

	/** Reads a file of the game or the mod ("minecraft:textures/font/ascii.png"); set by the game side. */
	public interface Files {
		InputStream open(String id) throws IOException;
	}

	public static volatile Files files = id -> {
		int c = id.indexOf(':');
		return TypeRaster.class.getResourceAsStream("/assets/" + id.substring(0, c) + "/" + id.substring(c + 1));
	};

	/** Fonts that come with the client, by the name the user sees. */
	public static final Map<String, String> BUNDLED = new LinkedHashMap<>();

	static {
		BUNDLED.put("Archivo Expanded", "archivo_semiexp_extrabold");
		BUNDLED.put("Inter", "inter_semibold");
		BUNDLED.put("Space Grotesk", "space_grotesk_bold");
		BUNDLED.put("Geist Mono", "geist_mono_medium");
		BUNDLED.put("Gabarito", "gabarito_extrabold");
		BUNDLED.put("Poppins", "poppins_regular");
		BUNDLED.put("Audiowide", "audiowide");
		BUNDLED.put("Sora", "sora_bold");
		BUNDLED.put("Onest", "onest_semibold");
		BUNDLED.put("Minecraft", "");
	}

	private static final Map<String, Font> FONTS = new ConcurrentHashMap<>();
	private static final FontRenderContext FRC = new FontRenderContext(null, true, true);
	private static final double UNIT = 100;

	private TypeRaster() {
	}

	/** Every font there is: the client's own first, then the computer's. */
	public static List<String> fonts() {
		List<String> out = new ArrayList<>(BUNDLED.keySet());
		TreeSet<String> own = new TreeSet<>(List.of(java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()));
		own.removeAll(out);
		out.addAll(own);
		return out;
	}

	private static Font font(String name) {
		return FONTS.computeIfAbsent(name == null ? "" : name, n -> {
			try {
				Font f;
				String own = BUNDLED.get(n);
				if (own != null && !own.isEmpty()) {
					try (InputStream in = files.open("velo-client:font/" + own + ".ttf")) {
						f = Font.createFont(Font.TRUETYPE_FONT, in);
					}
				} else if (n.toLowerCase(java.util.Locale.ROOT).endsWith(".ttf") || n.toLowerCase(java.util.Locale.ROOT).endsWith(".otf")) {
					f = Font.createFont(Font.TRUETYPE_FONT, new File(n));
				} else {
					f = new Font(n.isEmpty() || "Minecraft".equals(n) ? Font.SANS_SERIF : n, Font.BOLD, 1);
				}
				return f.deriveFont((float) UNIT).deriveFont(Map.of(TextAttribute.KERNING, TextAttribute.KERNING_ON));
			} catch (Exception e) {
				return new Font(Font.SANS_SERIF, Font.BOLD, (int) UNIT);
			}
		});
	}

	// ---- the game's own pixel font ----

	private static final String ASCII = "ÀÁÂÈÊËÍÓÔÕÚßãõğİıŒœŞşŴŵžȇ\0\0\0\0\0\0\0";
	private static final String HIGH = "ÇüéâäàåçêëèïîìÄÅÉæÆôöòûùÿÖÜø£Ø×ƒáíóúñÑªº¿®¬½¼¡«»";
	private static volatile BufferedImage pixels;
	private static final Map<Character, Shape> BLOCKY = new ConcurrentHashMap<>();
	private static final Map<Character, Double> BLOCKY_WIDTH = new ConcurrentHashMap<>();

	private static Shape blocky(char c) {
		Shape known = BLOCKY.get(c);
		if (known != null) {
			return known;
		}
		if (pixels == null) {
			try (InputStream in = files.open("minecraft:textures/font/ascii.png")) {
				pixels = ImageIO.read(in);
			} catch (Exception e) {
				pixels = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
			}
		}
		int at = c >= 0x20 && c < 0x7F ? c : ASCII.indexOf(c) >= 0 && c != 0 ? ASCII.indexOf(c) : HIGH.indexOf(c) >= 0 ? 0x80 + HIGH.indexOf(c) : -1;
		int cell = pixels.getWidth() / 16;
		if (at < 0 || cell < 8) {
			return null;
		}
		double px = 1.0 / cell; // an em is the eight pixels a letter is high
		Area a = new Area();
		int right = 0;
		for (int y = 0; y < cell; y++) {
			for (int x = 0; x < cell; x++) {
				int from = x;
				while (x < cell && (pixels.getRGB(at % 16 * cell + x, at / 16 * cell + y) >>> 24) > 100) {
					x++;
				}
				if (x > from) {
					a.add(new Area(new Rectangle2D.Double(from * px, (y - cell * 7 / 8.0) * px, (x - from) * px, px)));
					right = Math.max(right, x);
				}
			}
		}
		BLOCKY_WIDTH.put(c, c == ' ' ? 0.5 : (right + cell / 8.0) * px);
		BLOCKY.put(c, a);
		return a;
	}

	// ---- layout ----

	public static Layout layout(TypeStyle s, Anim a, double t, String shown) {
		double spacing = a.get(TypeStyle.param("spacing"), t);
		double lineHeight = a.get(TypeStyle.param("line"), t);
		double slant = a.get(TypeStyle.param("slant"), t);
		double arc = a.get(TypeStyle.param("arc"), t);
		int align = (int) a.get(TypeStyle.param("align"), t);
		boolean game = "Minecraft".equals(s.font);
		Font f = font(s.font);
		String[] lines = shown.split("\n", -1);
		record Raw(Shape shape, double x, int line, int word, int letter, double w) {
		}
		List<Raw> raws = new ArrayList<>();
		double[] widths = new double[lines.length];
		double max = 0;
		int letter = 0;
		int word = 0;
		double digit = 0;
		if (s.changing()) {
			for (char c = '0'; c <= '9'; c++) {
				digit = Math.max(digit, game ? blocky(c) == null ? 0 : BLOCKY_WIDTH.get(c) : f.getStringBounds(String.valueOf(c), FRC).getWidth() / UNIT);
			}
		}
		for (int l = 0; l < lines.length; l++) {
			String line = lines[l].replace("\r", "").replace("\t", "    ");
			double x = 0;
			boolean gap = true;
			GlyphVector v = game || line.isEmpty() ? null : f.layoutGlyphVector(FRC, line.toCharArray(), 0, line.length(), Font.LAYOUT_LEFT_TO_RIGHT);
			int n = v == null ? line.length() : v.getNumGlyphs();
			for (int i = 0; i < n; i++) {
				char c = v == null ? line.charAt(i) : line.charAt(Math.min(line.length() - 1, v.getGlyphCharIndex(i)));
				Shape shape = null;
				double w;
				if (v == null) {
					Shape b = blocky(c);
					if (b != null) {
						shape = b;
						w = BLOCKY_WIDTH.get(c);
					} else {
						GlyphVector g = f.createGlyphVector(FRC, String.valueOf(c));
						shape = AffineTransform.getScaleInstance(0.95 / UNIT, 0.95 / UNIT).createTransformedShape(g.getOutline());
						w = g.getLogicalBounds().getWidth() * 0.95 / UNIT;
					}
				} else {
					Point2D p = v.getGlyphPosition(i);
					Point2D q = v.getGlyphPosition(i + 1);
					w = (q.getX() - p.getX()) / UNIT;
					AffineTransform to = AffineTransform.getScaleInstance(1 / UNIT, 1 / UNIT);
					to.translate(-p.getX(), -p.getY());
					shape = to.createTransformedShape(v.getGlyphOutline(i));
				}
				if (digit > 0 && c >= '0' && c <= '9') {
					// running numbers: every digit as wide as the widest, so nothing jumps
					shape = AffineTransform.getTranslateInstance((digit - w) / 2, 0).createTransformedShape(shape);
					w = digit;
				}
				if (Character.isWhitespace(c)) {
					gap = true;
					// the spoken word grows, its neighbours leave it room
					w += s.spoken >= 0 ? 0.13 : 0;
				} else {
					if (gap && (!raws.isEmpty())) {
						word++;
					}
					gap = false;
					raws.add(new Raw(shape, x, l, word, letter++, w));
				}
				x += w + spacing;
			}
			widths[l] = Math.max(0, x - spacing);
			max = Math.max(max, widths[l]);
		}
		double cap = game ? 0.875 : 0.72;
		double height = (lines.length - 1) * lineHeight + cap;
		List<Glyph> out = new ArrayList<>();
		double radius = Math.abs(arc) < 0.005 ? 0 : max / (arc * Math.PI);
		for (Raw r : raws) {
			double left = -max / 2 + (max - widths[r.line]) * align / 2.0;
			double cx = left + r.x + r.w / 2;
			double base = -height / 2 + cap + r.line * lineHeight;
			double cy = base - cap / 2;
			AffineTransform to = new AffineTransform();
			to.shear(-slant, 0);
			to.translate(-r.w / 2, cap / 2);
			Shape shape = to.createTransformedShape(r.shape);
			double turn = 0;
			if (radius != 0) {
				turn = cx / radius;
				double rr = radius - cy;
				cx = rr * Math.sin(turn);
				cy = radius - rr * Math.cos(turn);
			}
			out.add(new Glyph(shape, cx, cy, turn, r.letter, r.word, r.line));
		}
		return new Layout(out, max, height, letter, word + 1, lines.length);
	}

	// ---- drawing ----

	/** The pose of one letter from its way in, its way out and the endless movement. */
	public static Items.Pose pose(TypeStyle s, Anim a, StudioProject.InOut in, StudioProject.InOut out, Layout l, Glyph g, double t, double length) {
		Items.Pose p = new Items.Pose();
		if (in != null && !in.none() && t < in.seconds) {
			merge(p, Items.pose(in, new StudioProject.InOut(), t, 1e9, Layout.index(g, in.unit), l.count(in.unit)));
		}
		if (out != null && !out.none() && t > length - out.seconds) {
			merge(p, Items.pose(new StudioProject.InOut(), out, t, length, Layout.index(g, out.unit), l.count(out.unit)));
		}
		if (s.loop != null && !"None".equals(s.loop)) {
			TypeStyle.loop(s.loop, p, g.letter, l.letters, t, a.get(TypeStyle.param("loop_power"), t), a.get(TypeStyle.param("loop_speed"), t));
		}
		return p;
	}

	private static void merge(Items.Pose p, Items.Pose o) {
		p.dx += o.dx;
		p.dy += o.dy;
		p.scale *= o.scale;
		p.rot += o.rot;
		p.alpha *= o.alpha;
		p.blur = Math.max(p.blur, o.blur);
	}

	/** Whether the letters move by themselves (the picture then changes every frame). */
	public static boolean moving(TypeStyle s, Anim a, StudioProject.InOut in, StudioProject.InOut out, double t, double length) {
		return s.loop != null && !"None".equals(s.loop) || in != null && !in.none() && t < in.seconds || out != null && !out.none() && t > length - out.seconds
				|| (int) a.get(TypeStyle.param("fill"), t) != 0 && a.get(TypeStyle.param("fill_move"), t) != 0;
	}

	/** What a letter sits on for a unit: the middle its scaling and turning goes around. */
	private static double[][] middles(Layout l, String unit) {
		double[][] box = new double[Math.max(1, l.count(unit))][];
		for (Glyph g : l.glyphs) {
			int i = Layout.index(g, unit);
			double[] b = box[i];
			if (b == null) {
				box[i] = new double[] {g.x, g.y, g.x, g.y};
			} else {
				b[0] = Math.min(b[0], g.x);
				b[1] = Math.min(b[1], g.y);
				b[2] = Math.max(b[2], g.x);
				b[3] = Math.max(b[3], g.y);
			}
		}
		return box;
	}

	/** Where a letter goes: em units, seen from the text's middle. */
	public static AffineTransform place(Glyph g, Items.Pose p, double[] middle) {
		AffineTransform m = new AffineTransform();
		m.translate(p.dx, p.dy);
		if (p.scale != 1 || p.rot != 0) {
			double mx = middle == null ? g.x : (middle[0] + middle[2]) / 2;
			double my = middle == null ? g.y : (middle[1] + middle[3]) / 2;
			m.translate(mx, my);
			m.rotate(Math.toRadians(p.rot));
			m.scale(p.scale, p.scale);
			m.translate(-mx, -my);
		}
		m.translate(g.x, g.y);
		m.rotate(g.turn);
		return m;
	}

	/** The unit whose middle letters turn around right now. */
	public static double[][] around(TypeStyle s, Layout l, StudioProject.InOut in, StudioProject.InOut out, double t, double length) {
		String unit = in != null && !in.none() && t < in.seconds ? in.unit : out != null && !out.none() && t > length - out.seconds ? out.unit
				: List.of("Float", "Shake", "Pulse", "Swing", "Heartbeat").contains(s.loop) ? "All" : "Letter";
		return "Letter".equals(unit) ? null : middlesWithUnit(l, unit);
	}

	private static double[][] middlesWithUnit(Layout l, String unit) {
		double[][] m = middles(l, unit);
		double[][] per = new double[l.glyphs.size()][];
		for (int i = 0; i < per.length; i++) {
			per[i] = m[Layout.index(l.glyphs.get(i), unit)];
		}
		return per;
	}

	/**
	 * Draws a text.
	 *
	 * @param em    font size in pixels
	 * @param maxW  biggest picture, in pixels
	 */
	public static Result draw(TypeStyle s, Anim a, StudioProject.InOut in, StudioProject.InOut out, double t, double length, double project, double em,
			int maxW, int maxH) {
		return draw(s, a, in, out, t, length, project, em, maxW, maxH, ALL);
	}

	public static final int ALL = 0;
	/** Without its flat shadow and glow: a text in the world has real ones. */
	public static final int FACE = 1;
	/** Nothing but the glow. */
	public static final int GLOW = 2;

	public static Result draw(TypeStyle s, Anim a, StudioProject.InOut in, StudioProject.InOut out, double t, double length, double project, double em,
			int maxW, int maxH, int part) {
		String shown = s.shown(a, t, length, project);
		Layout l = layout(s, a, t, shown);
		if (l.glyphs.isEmpty() || em < 1) {
			return null;
		}
		int n = l.glyphs.size();
		double[][] middle = around(s, l, in, out, t, length);
		int said = s.spoken;
		double[][] words = said < 0 ? null : middles(l, "Word");
		double rest = said < 0 ? 1 : v(a, "cap_rest", t);
		double size = said < 0 ? 1 : v(a, "cap_size", t);
		Shape[] shapes = new Shape[n];
		float[] alpha = new float[n];
		double[] hue = new double[n];
		double blur = 0;
		Rectangle2D all = null;
		for (int i = 0; i < n; i++) {
			Glyph g = l.glyphs.get(i);
			Items.Pose p = pose(s, a, in, out, l, g, t, length);
			alpha[i] = (float) Math.max(0, Math.min(1, p.alpha));
			hue[i] = p.hue;
			if (said >= 0) {
				if (g.word == said) {
					alpha[i] *= s.build ? (float) Math.min(1, s.pop * 1.5) : 1;
				} else if (s.build && g.word > said) {
					alpha[i] = 0;
				} else {
					alpha[i] *= (float) rest;
				}
			}
			blur = Math.max(blur, p.blur);
			if (alpha[i] < 0.003 || p.scale < 0.003) {
				continue;
			}
			AffineTransform m = AffineTransform.getScaleInstance(em, em);
			if (said == g.word) {
				double k = s.build ? 0.6 + (size - 0.6) * s.pop : 1 + (size - 1) * s.pop;
				double[] b = words[g.word];
				m.translate((b[0] + b[2]) / 2, (b[1] + b[3]) / 2);
				m.scale(k, k);
				m.translate(-(b[0] + b[2]) / 2, -(b[1] + b[3]) / 2);
			}
			m.concatenate(place(g, p, middle == null ? null : middle[i]));
			shapes[i] = m.createTransformedShape(g.shape);
			Rectangle2D b = shapes[i].getBounds2D();
			all = b.isEmpty() ? all : all == null ? b : all.createUnion(b);
		}
		// the box behind the spoken word: as wide as the word, as high as its row
		Rectangle2D mark = null;
		double marked = said < 0 || part == GLOW ? 0 : v(a, "cap_box", t);
		if (marked > 0.003) {
			Rectangle2D word = null;
			Rectangle2D row = null;
			int line = 0;
			for (int i = 0; i < n; i++) {
				if (shapes[i] != null && l.glyphs.get(i).word == said) {
					Rectangle2D b = shapes[i].getBounds2D();
					line = l.glyphs.get(i).line;
					word = b.isEmpty() ? word : word == null ? b : word.createUnion(b);
				}
			}
			for (int i = 0; i < n; i++) {
				if (shapes[i] != null && l.glyphs.get(i).line == line) {
					Rectangle2D b = shapes[i].getBounds2D();
					row = b.isEmpty() ? row : row == null ? b : row.createUnion(b);
				}
			}
			if (word != null) {
				double px = em * (0.2 + v(a, "outline", t));
				double py = em * (0.16 + v(a, "outline", t));
				mark = new Rectangle2D.Double(word.getMinX() - px, row.getMinY() - py, word.getWidth() + px * 2, row.getHeight() + py * 2);
				all = all.createUnion(mark);
			}
		}
		double box = part == GLOW ? 0 : v(a, "box", t);
		if (box > 0.003) {
			double pad = v(a, "box_pad", t) * em;
			Rectangle2D r = new Rectangle2D.Double(-l.width * em / 2 - pad * 1.3, -l.height * em / 2 - pad, l.width * em + pad * 2.6, l.height * em + pad * 2);
			all = all == null ? r : all.createUnion(r);
		}
		if (all == null) {
			return null;
		}
		double o1 = v(a, "outline", t) * em;
		double o2 = v(a, "outline2", t) * em;
		double shadow = part == ALL ? v(a, "shadow", t) : 0;
		double soft = v(a, "shadow_soft", t) * em * 0.35;
		double sx = v(a, "shadow_x", t) * em;
		double sy = v(a, "shadow_y", t) * em;
		double glow = part == FACE ? 0 : v(a, "glow", t);
		double glowR = v(a, "glow_size", t) * em * 0.9;
		double pad = 3 + o1 + o2 + Math.max(shadow > 0 ? soft * 2 + Math.max(Math.abs(sx), Math.abs(sy)) : 0, glow > 0 ? glowR * 2 : 0) + blur * em * 0.5;
		double x0 = Math.max(all.getMinX() - pad, -maxW / 2.0);
		double y0 = Math.max(all.getMinY() - pad, -maxH / 2.0);
		double x1 = Math.min(all.getMaxX() + pad, maxW / 2.0);
		double y1 = Math.min(all.getMaxY() + pad, maxH / 2.0);
		int w = (int) Math.ceil(x1 - x0);
		int h = (int) Math.ceil(y1 - y0);
		if (w < 1 || h < 1) {
			return null;
		}
		BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB_PRE);
		Graphics2D g = graphics(img, x0, y0);
		if (box > 0.003) {
			double p = v(a, "box_pad", t) * em;
			double bh = l.height * em + p * 2;
			double r = v(a, "box_round", t) * bh;
			g.setColor(color((int) v(a, "box_color", t), box * alphaOf(alpha)));
			g.fill(new RoundRectangle2D.Double(-l.width * em / 2 - p * 1.3, -bh / 2, l.width * em + p * 2.6, bh, r, r));
		}
		if (mark != null) {
			double r = em * 0.32;
			g.setColor(color((int) v(a, "cap_box_color", t), marked * alphaOf(alpha)));
			g.fill(new RoundRectangle2D.Double(mark.getX(), mark.getY(), mark.getWidth(), mark.getHeight(), r, r));
		}
		double grow = (o1 + o2) * 2;
		if (shadow > 0.003) {
			soft(g, w, h, x0, y0, shapes, alpha, grow, (int) v(a, "shadow_color", t), Math.min(1, shadow), soft, sx, sy, 1);
		}
		if (glow > 0.003) {
			int c = (int) v(a, "glow_color", t);
			soft(g, w, h, x0, y0, shapes, alpha, grow, c, Math.min(1, glow), glowR, 0, 0, 2);
			soft(g, w, h, x0, y0, shapes, alpha, grow, c, Math.min(1, glow), glowR * 0.35, 0, 0, 2);
		}
		if (part == GLOW) {
			g.dispose();
			return new Result(img, x0 + w / 2.0, y0 + h / 2.0);
		}
		if (o2 > 0.05) {
			outline(g, shapes, alpha, (o1 + o2) * 2, (int) v(a, "outline2_color", t));
		}
		if (o1 > 0.05) {
			outline(g, shapes, alpha, o1 * 2, (int) v(a, "outline_color", t));
		}
		fill(g, w, h, x0, y0, s, a, t, l, em, shapes, alpha, hue);
		g.dispose();
		if (blur > 0.02) {
			blur(img, blur * em * 0.25);
		}
		return new Result(img, x0 + w / 2.0, y0 + h / 2.0);
	}

	private static double v(Anim a, String id, double t) {
		return a.get(TypeStyle.param(id), t);
	}

	private static double alphaOf(float[] alpha) {
		float m = 0;
		for (float f : alpha) {
			m = Math.max(m, f);
		}
		return m;
	}

	private static Graphics2D graphics(BufferedImage img, double x0, double y0) {
		Graphics2D g = img.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
		g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
		g.translate(-x0, -y0);
		return g;
	}

	private static Color color(int rgb, double a) {
		return new Color(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, (int) Math.round(255 * Math.max(0, Math.min(1, a))));
	}

	private static BasicStroke stroke(double w) {
		return new BasicStroke((float) w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
	}

	private static void outline(Graphics2D g, Shape[] shapes, float[] alpha, double width, int rgb) {
		g.setStroke(stroke(width));
		for (int i = 0; i < shapes.length; i++) {
			if (shapes[i] != null) {
				g.setColor(color(rgb, alpha[i]));
				g.draw(shapes[i]);
				g.fill(shapes[i]);
			}
		}
	}

	/** A blurred copy of the letters: shadows and glows. Drawn smaller, a blur needs no detail. */
	private static void soft(Graphics2D to, int w, int h, double x0, double y0, Shape[] shapes, float[] alpha, double grow, int rgb, double strength, double radius,
			double dx, double dy, int times) {
		int down = Math.max(1, Math.min(8, (int) (radius / 4)));
		BufferedImage img = new BufferedImage(Math.max(1, w / down + 1), Math.max(1, h / down + 1), BufferedImage.TYPE_INT_ARGB_PRE);
		Graphics2D g = img.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.scale(1.0 / down, 1.0 / down);
		g.translate(-x0 + dx, -y0 + dy);
		if (grow > 0.1) {
			outline(g, shapes, alpha, grow, rgb);
		} else {
			for (int i = 0; i < shapes.length; i++) {
				if (shapes[i] != null) {
					g.setColor(color(rgb, alpha[i]));
					g.fill(shapes[i]);
				}
			}
		}
		g.dispose();
		if (radius > 0.6) {
			blur(img, radius / down);
		}
		to.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, (float) strength));
		AffineTransform at = AffineTransform.getTranslateInstance(x0, y0);
		at.scale(down, down);
		for (int i = 0; i < times; i++) {
			to.drawImage(img, at, null);
		}
		to.setComposite(AlphaComposite.SrcOver);
	}

	private static void fill(Graphics2D to, int w, int h, double x0, double y0, TypeStyle s, Anim a, double t, Layout l, double em, Shape[] shapes, float[] alpha,
			double[] hue) {
		BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB_PRE);
		Graphics2D g = graphics(img, x0, y0);
		Paint paint = paint(a, t, l.width * em, l.height * em, em);
		Color spoken = new Color((int) v(a, "cap_color", t) & 0xFFFFFF);
		boolean keep = v(a, "cap_keep", t) > 0.5;
		for (int i = 0; i < shapes.length; i++) {
			if (shapes[i] == null) {
				continue;
			}
			int word = l.glyphs.get(i).word;
			boolean said = s.spoken >= 0 && (word == s.spoken || word < s.spoken && keep);
			g.setPaint(said ? spoken : hue[i] >= 0 ? new Color(Colors.hsv(hue[i], 0.75, 1) & 0xFFFFFF) : paint);
			if (alpha[i] < 0.999f) {
				g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, alpha[i]));
			} else {
				g.setComposite(AlphaComposite.SrcOver);
			}
			g.fill(shapes[i]);
		}
		g.setComposite(AlphaComposite.SrcAtop);
		double bevel = v(a, "bevel", t) * em;
		if (bevel > 0.3) {
			for (Shape sh : shapes) {
				if (sh != null) {
					Rectangle2D b = sh.getBounds2D();
					g.setPaint(new LinearGradientPaint((float) b.getMinX(), (float) b.getMinY(), (float) (b.getMinX() + 1), (float) (b.getMaxY() + 0.1),
							new float[] {0, 0.45f, 0.55f, 1}, new Color[] {new Color(255, 255, 255, 200), new Color(255, 255, 255, 40), new Color(0, 0, 0, 30), new Color(0, 0, 0, 150)}));
					g.setStroke(stroke(bevel * 2));
					g.draw(sh);
				}
			}
		}
		double shine = v(a, "shine", t);
		if (shine > 0.003) {
			for (Shape sh : shapes) {
				if (sh != null) {
					Rectangle2D b = sh.getBounds2D();
					double hh = Math.max(1, b.getHeight());
					g.setPaint(new LinearGradientPaint(0, (float) b.getMinY(), 0, (float) (b.getMinY() + hh), new float[] {0, 0.48f, 0.5f, 1},
							new Color[] {color(0xFFFFFF, 0.55 * shine), color(0xFFFFFF, 0.12 * shine), color(0x000000, 0.1 * shine), color(0x000000, 0.42 * shine)}));
					g.fill(new Rectangle2D.Double(b.getX() - 1, b.getY() - 1, b.getWidth() + 2, b.getHeight() + 2));
				}
			}
		}
		g.dispose();
		AffineTransform at = AffineTransform.getTranslateInstance(x0, y0);
		to.drawImage(img, at, null);
	}

	/** The fill over the whole text's box. */
	private static Paint paint(Anim a, double t, double w, double h, double em) {
		int kind = (int) v(a, "fill", t);
		int c1 = (int) v(a, "color", t);
		int c2 = (int) v(a, "color2", t);
		if (kind == 0) {
			return new Color(c1);
		}
		double angle = Math.toRadians(v(a, "fill_angle", t));
		double dx = Math.cos(angle);
		double dy = Math.sin(angle);
		double half = Math.max(1, (Math.abs(dx) * w + Math.abs(dy) * h) / 2);
		double move = v(a, "fill_move", t) * t;
		return switch (kind) {
			case 2 -> gradient(dx, dy, Math.max(half, em * 2), move, true, 0xFF4B4B, 0xFFD23B, 0x5CF25C, 0x3BD8FF, 0x7A5CFF, 0xFF4BD0, 0xFF4B4B);
			case 3 -> gradient(dx, dy, half, move, move != 0, 0xFFF6C0, 0xFFD24A, 0xB9770E, 0xFFE27A, 0x8A5206);
			case 4 -> gradient(dx, dy, half, move, move != 0, 0xF7FAFF, 0xA9B4C4, 0x3D4654, 0xDCE5F0, 0x7C8798);
			case 5 -> gradient(dx, dy, half, move, move != 0, 0xFFFFFF, 0xC8F1FF, 0x6CC4F5, 0x3C86D8);
			case 6 -> gradient(dx, dy, half, move, move != 0, 0xFFF3A0, 0xFFB02E, 0xF2451C, 0x8E1208);
			case 7 -> {
				double step = em * 0.22;
				double off = move * step * 2;
				yield new GradientPaintHard(dx, dy, step, off, c1, c2).paint();
			}
			default -> gradient(dx, dy, half, move, move != 0, c1, c2, move != 0 ? c1 : c2);
		};
	}

	private static Paint gradient(double dx, double dy, double half, double move, boolean repeat, int... colors) {
		if (!repeat && colors.length == 3 && colors[1] == colors[2]) {
			return new GradientPaint((float) (-dx * half), (float) (-dy * half), new Color(colors[0]), (float) (dx * half), (float) (dy * half), new Color(colors[1]));
		}
		if (repeat && colors[0] != colors[colors.length - 1]) {
			// back to the first colour, so a moving fill has no seam
			colors = java.util.Arrays.copyOf(colors, colors.length + 1);
			colors[colors.length - 1] = colors[0];
		}
		float[] at = new float[colors.length];
		Color[] c = new Color[colors.length];
		for (int i = 0; i < c.length; i++) {
			at[i] = i / (float) (c.length - 1);
			c[i] = new Color(colors[i]);
		}
		double off = (move % 1) * half * 2;
		return new LinearGradientPaint(new Point2D.Double(-dx * half + dx * off, -dy * half + dy * off), new Point2D.Double(dx * half + dx * off, dy * half + dy * off), at, c,
				repeat ? java.awt.MultipleGradientPaint.CycleMethod.REPEAT : java.awt.MultipleGradientPaint.CycleMethod.NO_CYCLE);
	}

	private record GradientPaintHard(double dx, double dy, double step, double off, int a, int b) {
		Paint paint() {
			// stripes: at 45 degrees unless the direction says otherwise
			double ux = (dx + dy) * 0.7071;
			double uy = (dy - dx) * 0.7071;
			return new LinearGradientPaint(new Point2D.Double(ux * off, uy * off), new Point2D.Double(ux * (off + step * 2), uy * (off + step * 2)),
					new float[] {0, 0.49f, 0.51f, 1}, new Color[] {new Color(a), new Color(a), new Color(b), new Color(b)}, java.awt.MultipleGradientPaint.CycleMethod.REPEAT);
		}
	}

	/** Three box blurs, which is as good as a real one. Works on premultiplied pixels. */
	static void blur(BufferedImage img, double radius) {
		int r = (int) Math.round(radius * 0.6);
		if (r < 1) {
			r = 1;
		}
		int w = img.getWidth();
		int h = img.getHeight();
		int[] px = ((java.awt.image.DataBufferInt) img.getRaster().getDataBuffer()).getData();
		int[] tmp = new int[px.length];
		for (int i = 0; i < 3; i++) {
			pass(px, tmp, w, h, r);
			pass(tmp, px, h, w, r);
		}
	}

	/** Blurs along x and writes turned by 90 degrees. */
	private static void pass(int[] in, int[] out, int w, int h, int r) {
		int d = 2 * r + 1;
		for (int y = 0; y < h; y++) {
			int a = 0;
			int red = 0;
			int g = 0;
			int b = 0;
			int row = y * w;
			for (int x = -r; x < w + r; x++) {
				if (x + r < w && x + r >= 0) {
					int p = in[row + x + r];
					a += p >>> 24;
					red += p >> 16 & 255;
					g += p >> 8 & 255;
					b += p & 255;
				}
				if (x - r - 1 >= 0 && x - r - 1 < w) {
					int p = in[row + x - r - 1];
					a -= p >>> 24;
					red -= p >> 16 & 255;
					g -= p >> 8 & 255;
					b -= p & 255;
				}
				if (x >= 0 && x < w) {
					out[x * h + y] = a / d << 24 | red / d << 16 | g / d << 8 | b / d;
				}
			}
		}
	}

	// ---- 3D ----

	/** A letter's outline as closed loops of points (em units, y down), curves made of short lines. */
	public static List<double[]> loops(Shape shape, double flat) {
		List<double[]> out = new ArrayList<>();
		List<Double> now = new ArrayList<>();
		double[] c = new double[6];
		for (var it = shape.getPathIterator(null, flat); !it.isDone(); it.next()) {
			int k = it.currentSegment(c);
			if (k == java.awt.geom.PathIterator.SEG_MOVETO || k == java.awt.geom.PathIterator.SEG_CLOSE) {
				if (now.size() >= 6) {
					out.add(now.stream().mapToDouble(Double::doubleValue).toArray());
				}
				now.clear();
			}
			if (k != java.awt.geom.PathIterator.SEG_CLOSE) {
				int n = now.size();
				if (n < 2 || Math.abs(now.get(n - 2) - c[0]) > 1e-6 || Math.abs(now.get(n - 1) - c[1]) > 1e-6) {
					now.add(c[0]);
					now.add(c[1]);
				}
			}
		}
		if (now.size() >= 6) {
			out.add(now.stream().mapToDouble(Double::doubleValue).toArray());
		}
		return out;
	}

	/** An outline made thicker: what the sides of a text with an outline follow. */
	public static Shape thick(Shape s, double by) {
		if (by < 0.002) {
			return s;
		}
		Area a = new Area(new BasicStroke((float) (by * 2), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND).createStrokedShape(s));
		a.add(new Area(s));
		return a;
	}

	static Path2D path(double[] loop) {
		Path2D p = new Path2D.Double();
		p.moveTo(loop[0], loop[1]);
		for (int i = 2; i < loop.length; i += 2) {
			p.lineTo(loop[i], loop[i + 1]);
		}
		p.closePath();
		return p;
	}
}
