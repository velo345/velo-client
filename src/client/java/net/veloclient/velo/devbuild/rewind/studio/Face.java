package net.veloclient.velo.devbuild.rewind.studio;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * An animated cartoon face on a head: big moving eyes, brows and a mouth that can talk, drawn as one picture that lies
 * on the front of the head and covers the skin's own face. Works on whatever has a head; where it sits can be moved.
 */
public final class Face {

	public static final List<String> EYES = List.of("Cartoon", "Round", "Blocky", "Anime", "Dots", "Button", "None");
	public static final List<String> MOUTHS = List.of("Cartoon", "Line", "Blocky", "Teeth", "Fangs", "None");
	public static final List<String> BROWS = List.of("Thick", "Thin", "Blocky", "None");

	/** The picture covers the head's front: 1 = its width. */
	public static final List<Param> PARAMS = List.of(
			Param.choice("eyes", "Eyes", "Eyes", 0, EYES),
			Param.pct("open", "Open", "Eyes", 1),
			Param.both("wink", "Wink", "Eyes"),
			Param.both("look_x", "Look left / right", "Eyes"),
			Param.both("look_y", "Look down / up", "Eyes"),
			Param.num("eye_size", "Eye size", "Eyes", 0.3, 2.5, 0.01, 1, "%"),
			Param.num("pupil", "Pupil size", "Eyes", 0, 2, 0.01, 1, "%"),
			Param.num("eye_gap", "Distance", "Eyes", 0, 2, 0.01, 1, "%"),
			Param.num("eye_y", "Eye height", "Eyes", -0.5, 0.5, 0.01, 0, "%"),
			Param.color("eye_color", "Eye colour", "Eyes", 0x3D7BE0),
			Param.color("white", "White", "Eyes", 0xFFFFFF),
			Param.toggle("blink", "Blink by itself", "Eyes", true),
			Param.choice("brows", "Brows", "Brows", 0, BROWS),
			Param.both("brow_y", "Raise", "Brows"),
			Param.both("brow_tilt", "Angry / worried", "Brows"),
			Param.both("brow_one", "Raise one", "Brows"),
			Param.color("brow_color", "Brow colour", "Brows", 0x3A2718),
			Param.choice("mouth", "Mouth", "Mouth", 0, MOUTHS),
			Param.pct("talk", "Open", "Mouth", 0),
			Param.both("smile", "Sad / happy", "Mouth"),
			Param.num("mouth_w", "Width", "Mouth", 0.1, 2.5, 0.01, 1, "%"),
			Param.num("mouth_y", "Mouth height", "Mouth", -0.5, 0.5, 0.01, 0, "%"),
			Param.both("mouth_x", "Mouth side", "Mouth"),
			Param.toggle("teeth", "Teeth", "Mouth", true),
			Param.toggle("tongue", "Tongue", "Mouth", true),
			Param.toggle("speak", "Talk by itself", "Mouth", false),
			Param.pct("blush", "Blush", "Extras", 0),
			Param.pct("tears", "Tears", "Extras", 0),
			Param.pct("sweat", "Sweat", "Extras", 0),
			Param.pct("anger", "Anger mark", "Extras", 0),
			Param.pct("cover", "Cover the old face", "Skin", 1),
			Param.toggle("cover_auto", "Skin colour by itself", "Skin", true),
			Param.color("cover_color", "Skin colour", "Skin", 0xC68E6B),
			Param.num("face_x", "Place side", "Place", -16, 16, 0.05, 0, ""),
			Param.num("face_y", "Place up / down", "Place", -16, 16, 0.05, 0, ""),
			Param.num("face_z", "Place forward", "Place", -16, 16, 0.02, 0, ""),
			Param.num("face_scale", "Face size", "Place", 0.1, 4, 0.01, 1, "%"));

	public Anim props = new Anim();
	/** The part it sits on, null = the head. */
	public String part;

	/** What a mood sets; sizes, colours and styles stay the user's. */
	private static final List<String> MOOD_IDS = List.of("open", "wink", "look_x", "look_y", "eye_size", "pupil", "brow_y", "brow_tilt", "brow_one",
			"talk", "smile", "mouth_w", "mouth_x", "blush", "tears", "sweat", "anger");

	private static final Map<String, Param> BY_ID = new LinkedHashMap<>();
	private static final Map<String, Map<String, Double>> MOODS = new LinkedHashMap<>();

	static {
		PARAMS.forEach(p -> BY_ID.put(p.id(), p));
		mood("Neutral");
		mood("Happy", "smile", 0.8, "open", 0.95, "brow_y", 0.25);
		mood("Laughing", "smile", 1, "talk", 0.8, "open", 0.12, "brow_y", 0.5);
		mood("Sad", "smile", -0.8, "brow_tilt", 0.8, "open", 0.75, "look_y", -0.4);
		mood("Crying", "smile", -1, "talk", 0.35, "brow_tilt", 1, "open", 0.4, "tears", 1);
		mood("Angry", "smile", -0.6, "brow_tilt", -1, "brow_y", -0.35, "open", 0.7, "anger", 1);
		mood("Furious", "smile", -0.4, "talk", 0.7, "brow_tilt", -1, "brow_y", -0.5, "pupil", 0.55, "anger", 1, "mouth_w", 1.3);
		mood("Shocked", "talk", 1, "mouth_w", 0.55, "eye_size", 1.35, "pupil", 0.4, "brow_y", 1);
		mood("Scared", "smile", -0.7, "talk", 0.25, "mouth_w", 1.2, "eye_size", 1.2, "pupil", 0.45, "brow_tilt", 0.9, "sweat", 1);
		mood("Suspicious", "open", 0.45, "brow_y", -0.2, "brow_one", 0.8, "look_x", 0.6, "smile", -0.15);
		mood("Smug", "open", 0.55, "smile", 0.6, "mouth_x", 0.4, "brow_one", 0.7);
		mood("Bored", "open", 0.45, "smile", -0.1, "look_y", 0.1, "brow_y", -0.1);
		mood("In love", "smile", 0.9, "blush", 1, "pupil", 1.5, "brow_y", 0.4);
		mood("Sleepy", "open", 0.18, "smile", -0.1, "brow_tilt", 0.3);
		mood("Asleep", "open", 0, "smile", 0.1, "blink", 0);
		mood("Wink", "wink", 1, "smile", 0.8, "brow_one", 0.5);
		mood("Embarrassed", "blush", 1, "smile", -0.2, "look_x", -0.7, "look_y", -0.4, "sweat", 0.7, "brow_tilt", 0.6);
		mood("Evil", "smile", 0.9, "brow_tilt", -1, "brow_y", -0.3, "mouth", 4, "pupil", 0.6, "eye_color", 0xD3202C);
	}

	private static void mood(String name, Object... kv) {
		Map<String, Double> m = new LinkedHashMap<>();
		for (String id : MOOD_IDS) {
			m.put(id, BY_ID.get(id).def());
		}
		for (int i = 0; i < kv.length; i += 2) {
			m.put((String) kv[i], ((Number) kv[i + 1]).doubleValue());
		}
		MOODS.put(name, m);
	}

	public static Map<String, Map<String, Double>> moods() {
		return MOODS;
	}

	public static Param param(String id) {
		return BY_ID.get(id);
	}

	private double v(String id, double t) {
		return props.get(BY_ID.get(id), t);
	}

	/** Everything that decides the picture, rounded: the same key draws the same picture. */
	public String key(double t, int skin) {
		StringBuilder b = new StringBuilder();
		double[] live = live(t);
		for (Param p : PARAMS) {
			if (!p.group().equals("Place")) {
				double v = p.id().equals("open") ? live[0] : p.id().equals("talk") ? live[1] : v(p.id(), t);
				b.append(Math.round(p.type() == Param.Type.COLOR ? v : v * 40)).append(',');
			}
		}
		return b.append(skin).append(',').append(v("tears", t) > 0 || v("sweat", t) > 0 ? (int) (t * 20) % 40 : 0).toString();
	}

	/** Eyelids and mouth with the automatic blinking and talking in: {open, talk}. */
	private double[] live(double t) {
		double open = v("open", t);
		double talk = v("talk", t);
		if (v("blink", t) >= 0.5) {
			// one blink somewhere in every 3.4 seconds, never at the same place twice in a row
			long n = (long) Math.floor(t / 3.4);
			double at = 0.4 + new java.util.Random(n * 31 + 5).nextDouble() * 2.4;
			double d = Math.abs(t - n * 3.4 - at) / 0.09;
			open *= Math.min(1, Math.max(0, d - 0.15));
		}
		if (v("speak", t) >= 0.5) {
			double w = Math.sin(t * 17) * 0.5 + Math.sin(t * 11.3 + 1) * 0.35 + Math.sin(t * 29.7 + 2) * 0.25;
			double pause = Math.sin(t * 1.7) + Math.sin(t * 2.9 + 1) > -1.2 ? 1 : 0;
			talk = Math.max(talk, Math.max(0, Math.min(1, 0.35 + w * 0.6)) * pause);
		}
		return new double[] {open, talk};
	}

	/** The face as a square picture; {@code skin} = the colour under it. */
	public BufferedImage draw(double t, int size, int skin) {
		BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = img.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
		g.scale(size, size);
		double cover = v("cover", t);
		int base = v("cover_auto", t) >= 0.5 ? skin : (int) v("cover_color", t);
		if (cover > 0.01) {
			g.setColor(argb(base, cover));
			g.fill(new Rectangle2D.Double(0, 0.26, 1, 0.74));
		}
		double[] live = live(t);
		blush(g, v("blush", t));
		eyes(g, t, live[0], base);
		brows(g, t);
		mouth(g, t, live[1]);
		extras(g, t);
		g.dispose();
		return img;
	}

	private static Color argb(int rgb, double a) {
		return new Color(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, (int) Math.round(255 * Math.max(0, Math.min(1, a))));
	}

	private static java.awt.Shape oval(double cx, double cy, double w, double h) {
		return new Ellipse2D.Double(cx - w / 2, cy - h / 2, w, h);
	}

	private double eyeX(double t, int side) {
		return 0.5 + side * 0.235 * v("eye_gap", t);
	}

	private double eyeY(double t) {
		return 0.52 - v("eye_y", t);
	}

	private void eyes(Graphics2D g, double t, double open, int skin) {
		int style = (int) v("eyes", t);
		if (style == 6) {
			return;
		}
		double size = v("eye_size", t);
		double wink = v("wink", t);
		for (int side = -1; side <= 1; side += 2) {
			double o = open * (1 - Math.max(0, wink * side));
			double cx = eyeX(t, side);
			double cy = eyeY(t);
			double w = switch (style) {
				case 1 -> 0.34;
				case 2 -> 0.25;
				case 3 -> 0.27;
				case 4 -> 0.12;
				case 5 -> 0.2;
				default -> 0.31;
			} * size;
			double h = switch (style) {
				case 1 -> 0.34;
				case 2 -> 0.25;
				case 3 -> 0.42;
				case 4 -> 0.17;
				case 5 -> 0.2;
				default -> 0.38;
			} * size;
			java.awt.Shape white = style == 2 ? new Rectangle2D.Double(cx - w / 2, cy - h / 2, w, h) : oval(cx, cy, w, h);
			if (o < 0.06) {
				// shut: a soft curve
				g.setColor(argb(Colors.scale(skin, 0.35), 1));
				g.setStroke(new BasicStroke((float) (0.028 * size), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
				Path2D lid = new Path2D.Double();
				lid.moveTo(cx - w * 0.45, cy);
				lid.quadTo(cx, cy + h * 0.24, cx + w * 0.45, cy);
				g.draw(lid);
				continue;
			}
			double px = cx + v("look_x", t) * w * 0.24;
			double py = cy - v("look_y", t) * h * 0.24;
			double ps = v("pupil", t);
			int color = (int) v("eye_color", t);
			var clip = g.getClip();
			g.clip(new Rectangle2D.Double(cx - w, cy - h / 2 + h * (1 - o) * 0.9, w * 2, h - h * (1 - o) * 0.9));
			if (style == 4 || style == 5) {
				g.setColor(argb(0x14161B, 1));
				g.fill(oval(px, py, w * Math.max(0.3, ps), h * Math.max(0.3, ps)));
				g.setColor(argb(0xFFFFFF, 0.9));
				g.fill(oval(px - w * 0.16, py - h * 0.2, w * 0.24, w * 0.24));
			} else {
				g.setColor(argb((int) v("white", t), 1));
				g.fill(white);
				g.clip(white);
				if (style == 2) {
					double iris = w * 0.5 * ps;
					g.setColor(argb(color, 1));
					g.fill(new Rectangle2D.Double(px - iris / 2, cy - h / 2, iris, h));
					g.setColor(argb(Colors.scale(color, 0.45), 1));
					g.fill(new Rectangle2D.Double(px - iris / 2, py - iris / 2, iris, iris));
				} else {
					double iris = w * (style == 3 ? 0.72 : 0.56) * ps;
					double high = style == 3 ? 1.35 : 1;
					g.setColor(argb(Colors.scale(color, 0.55), 1));
					g.fill(oval(px, py, iris, iris * high));
					g.setColor(argb(color, 1));
					g.fill(oval(px, py + iris * 0.05, iris * 0.84, iris * 0.84 * high));
					g.setColor(argb(0x0C0E12, 1));
					g.fill(oval(px, py, iris * 0.52, iris * 0.52 * high));
					g.setColor(argb(0xFFFFFF, 0.95));
					g.fill(oval(px - iris * 0.2, py - iris * 0.26 * high, iris * 0.28, iris * 0.28));
					if (style == 3) {
						g.fill(oval(px + iris * 0.18, py + iris * 0.36, iris * 0.16, iris * 0.16));
					}
				}
				// the lid's shadow on the eye
				g.setColor(argb(0x000000, 0.16));
				g.fill(new Rectangle2D.Double(cx - w, cy - h / 2 + h * (1 - o) * 0.9, w * 2, h * 0.09));
			}
			g.setClip(clip);
			if (style != 4 && style != 5) {
				g.clip(new Rectangle2D.Double(cx - w, cy - h / 2 + h * (1 - o) * 0.9 - 0.012, w * 2, h - h * (1 - o) * 0.9 + 0.024));
				g.setColor(argb(0x14161B, 1));
				g.setStroke(new BasicStroke((float) (0.02 * Math.min(1.4, size))));
				g.draw(white);
				if (o < 0.97) {
					// a half shut lid has an edge of its own
					double y = cy - h / 2 + h * (1 - o) * 0.9;
					double half = w / 2 * Math.sqrt(Math.max(0, 1 - Math.pow((y - cy) / (h / 2), 2)));
					half = style == 2 ? w / 2 : half;
					g.draw(new java.awt.geom.Line2D.Double(cx - half, y, cx + half, y));
				}
				g.setClip(clip);
			}
		}
	}

	private void brows(Graphics2D g, double t) {
		int style = (int) v("brows", t);
		if (style == 3) {
			return;
		}
		double size = v("eye_size", t);
		for (int side = -1; side <= 1; side += 2) {
			double cx = eyeX(t, side);
			double cy = eyeY(t) - 0.24 * Math.max(0.6, size) - v("brow_y", t) * 0.08 - Math.max(0, v("brow_one", t) * side) * 0.09;
			double tilt = v("brow_tilt", t) * side * 0.5;
			double w = 0.3 * Math.min(1.3, size);
			double h = style == 0 ? 0.07 : style == 1 ? 0.03 : 0.08;
			AffineTransform old = g.getTransform();
			g.translate(cx, cy);
			g.rotate(tilt);
			g.setColor(argb((int) v("brow_color", t), 1));
			g.fill(style == 2 ? new Rectangle2D.Double(-w / 2, -h / 2, w, h) : new RoundRectangle2D.Double(-w / 2, -h / 2, w, h, h, h));
			g.setTransform(old);
		}
	}

	private void mouth(Graphics2D g, double t, double open) {
		int style = (int) v("mouth", t);
		if (style == 5) {
			return;
		}
		double w = 0.36 * v("mouth_w", t);
		double cx = 0.5 + v("mouth_x", t) * 0.2;
		double cy = 0.81 - v("mouth_y", t);
		double smile = v("smile", t);
		double curve = smile * 0.09;
		double h = open * 0.21;
		if (style == 2) {
			g.setColor(argb(0x2A0C10, 1));
			g.fill(new Rectangle2D.Double(cx - w / 2, cy - h / 2 - 0.015, w, h + 0.03));
			if (h > 0.05 && v("teeth", t) >= 0.5) {
				g.setColor(Color.WHITE);
				g.fill(new Rectangle2D.Double(cx - w / 2, cy - h / 2 - 0.015, w, 0.04));
			}
			return;
		}
		if (h < 0.02 || style == 1) {
			if (style == 3) {
				h = 0.09; // clenched
			} else {
				Path2D line = new Path2D.Double();
				line.moveTo(cx - w / 2, cy - curve);
				line.quadTo(cx, cy + curve + open * 0.1, cx + w / 2, cy - curve);
				g.setColor(argb(0x2A0C10, 1));
				g.setStroke(new BasicStroke(0.034f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
				g.draw(line);
				if (style == 4) {
					fangs(g, cx, cy + curve * 0.4, w);
				}
				return;
			}
		}
		Path2D m = new Path2D.Double();
		m.moveTo(cx - w / 2, cy - curve);
		m.quadTo(cx, cy + curve - h * 0.55, cx + w / 2, cy - curve);
		m.curveTo(cx + w * 0.46, cy + curve + h * 0.95, cx - w * 0.46, cy + curve + h * 0.95, cx - w / 2, cy - curve);
		m.closePath();
		g.setColor(argb(0x3A0D14, 1));
		g.fill(m);
		var clip = g.getClip();
		g.clip(m);
		if (v("tongue", t) >= 0.5 && style != 3) {
			g.setColor(argb(0xE0566A, 1));
			g.fill(oval(cx, cy + curve + h * 0.85, w * 0.62, h * 0.8));
		}
		if (style == 3) {
			g.setColor(argb(0xF4F1E6, 1));
			g.fill(m);
			g.setColor(argb(0x2A0C10, 1));
			g.setStroke(new BasicStroke(0.012f));
			for (int i = -3; i <= 3; i++) {
				g.draw(new java.awt.geom.Line2D.Double(cx + i * w / 7, cy - 0.3, cx + i * w / 7, cy + 0.3));
			}
			g.draw(new java.awt.geom.Line2D.Double(cx - w, cy + curve * 0.4 + h * 0.1, cx + w, cy + curve * 0.4 + h * 0.1));
		} else if (style == 4) {
			fangs(g, cx, cy - h * 0.2, w);
		} else if (v("teeth", t) >= 0.5) {
			g.setColor(argb(0xFBFAF4, 1));
			g.fill(new RoundRectangle2D.Double(cx - w * 0.42, cy - curve - h * 0.5, w * 0.84, h * 0.42 + Math.abs(curve) * 0.9, 0.03, 0.03));
		}
		g.setClip(clip);
		g.setColor(argb(0x1C070A, 1));
		g.setStroke(new BasicStroke(0.02f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
		g.draw(m);
	}

	private static void fangs(Graphics2D g, double cx, double y, double w) {
		g.setColor(Color.WHITE);
		for (int s = -1; s <= 1; s += 2) {
			Path2D f = new Path2D.Double();
			f.moveTo(cx + s * w * 0.32 - 0.03, y - 0.03);
			f.lineTo(cx + s * w * 0.32 + 0.03, y - 0.03);
			f.lineTo(cx + s * w * 0.32, y + 0.08);
			f.closePath();
			g.fill(f);
		}
	}

	private static void blush(Graphics2D g, double a) {
		if (a > 0.01) {
			for (int s = -1; s <= 1; s += 2) {
				for (int i = 4; i > 0; i--) {
					g.setColor(argb(0xFF5A78, a * 0.16));
					g.fill(oval(0.5 + s * 0.36, 0.72, 0.06 * i, 0.035 * i));
				}
			}
		}
	}

	private void extras(Graphics2D g, double t) {
		double tears = v("tears", t);
		if (tears > 0.01) {
			for (int s = -1; s <= 1; s += 2) {
				for (int i = 0; i < 2; i++) {
					double d = ((t * 0.9 + i * 0.5 + (s > 0 ? 0.25 : 0)) % 1);
					drop(g, eyeX(t, s) + s * 0.07, eyeY(t) + 0.15 + d * 0.3, 0.05, argb(0x6FC3FF, tears * (1 - d * d)));
				}
			}
		}
		double sweat = v("sweat", t);
		if (sweat > 0.01) {
			drop(g, 0.92, 0.36 + (t * 0.35 % 1) * 0.1, 0.075, argb(0x8FD4FF, sweat));
		}
		double anger = v("anger", t);
		if (anger > 0.01) {
			g.setColor(argb(0xE2202E, anger));
			g.setStroke(new BasicStroke(0.028f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
			double pulse = 1 + Math.sin(t * 9) * 0.08;
			for (int q = 0; q < 4; q++) {
				AffineTransform old = g.getTransform();
				g.translate(0.86, 0.14);
				g.rotate(q * Math.PI / 2);
				g.scale(pulse, pulse);
				Path2D c = new Path2D.Double();
				c.moveTo(0.02, 0.075);
				c.quadTo(0.022, 0.022, 0.075, 0.02);
				g.draw(c);
				g.setTransform(old);
			}
		}
	}

	private static void drop(Graphics2D g, double x, double y, double r, Color c) {
		Path2D p = new Path2D.Double();
		p.moveTo(x, y - r * 1.4);
		p.curveTo(x + r * 1.3, y + r * 0.4, x + r * 0.6, y + r, x, y + r);
		p.curveTo(x - r * 0.6, y + r, x - r * 1.3, y + r * 0.4, x, y - r * 1.4);
		g.setColor(c);
		g.fill(p);
	}

	public static List<String> ids() {
		return new ArrayList<>(BY_ID.keySet());
	}
}
