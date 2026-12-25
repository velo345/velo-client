package net.veloclient.velo.devbuild.rewind;

import java.awt.Graphics2D;
import java.awt.geom.AffineTransform;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.util.HashMap;
import java.util.Map;

/**
 * The editor's icons as 24x24 outlines (Lucide style, see NOTICE.md), drawn at the exact pixel size.
 * Parts are split by {@code |}: a path, {@code c cx cy r}, {@code r x y w h radius}; {@code *} in front fills it.
 */
final class Icons {

	private static final Map<String, String> ALL = new HashMap<>();

	private Icons() {
	}

	private static void add(String name, String parts) {
		ALL.put(name, parts);
	}

	static {
		add("back", "M12 19l-7-7 7-7|M19 12H5");
		add("undo", "M9 14L4 9l5-5|M4 9h10.5a5.5 5.5 0 0 1 0 11H11");
		add("redo", "M15 14l5-5-5-5|M20 9H9.5a5.5 5.5 0 0 0 0 11H13");
		add("play", "*M7 4l13 8-13 8z|M7 4l13 8-13 8z");
		add("pause", "*r 6 4 4 16 1|*r 14 4 4 16 1");
		add("start", "M19 20L9 12l10-8z|M5 19V5");
		add("finish", "M5 4l10 8-10 8z|M19 5v14");
		add("prev", "M15 18l-6-6 6-6");
		add("next", "M9 18l6-6-6-6");
		add("up", "M18 15l-6-6-6 6");
		add("down", "M6 9l6 6 6-6");
		add("close", "M18 6L6 18|M6 6l12 12");
		add("plus", "M5 12h14|M12 5v14");
		add("minus", "M5 12h14");
		add("search", "c 11 11 7|M20.5 20.5l-4.5-4.5");
		add("folder", "M4 20h16a2 2 0 0 0 2-2V8a2 2 0 0 0-2-2h-7.9a2 2 0 0 1-1.7-.9l-.8-1.2A2 2 0 0 0 7.9 3H4a2 2 0 0 0-2 2v13a2 2 0 0 0 2 2z");
		add("video", "r 2 4 20 16 2|M7 4v16|M17 4v16|M2 12h20|M2 8h5|M2 16h5|M17 8h5|M17 16h5");
		add("rewind", "M3 12a9 9 0 1 0 9-9 9.75 9.75 0 0 0-6.7 2.7L3 8|M3 3v5h5|*M10 8.5l6 3.5-6 3.5z");
		add("image", "r 3 3 18 18 2|c 9 9 2|M21 15l-3.1-3.1a2 2 0 0 0-2.8 0L6 21");
		add("mic", "M12 2a3 3 0 0 0-3 3v7a3 3 0 0 0 6 0V5a3 3 0 0 0-3-3|M19 10v2a7 7 0 0 1-14 0v-2|M12 19v3");
		add("music", "M9 18V5l12-2v13|c 6 18 3|c 18 16 3");
		add("title", "M4 7V4h16v3|M9 20h6|M12 4v16");
		add("spark", "M12 3l2.3 6.7L21 12l-6.7 2.3L12 21l-2.3-6.7L3 12l6.7-2.3z|M20 3v4|M22 5h-4");
		add("palette", "M12 22a10 10 0 1 1 10-10c0 3-2 4.5-4.5 4.5H15a2 2 0 0 0-1.5 3.3c.5.7.2 2.2-1.5 2.2z|*c 13.5 6.5 1|*c 17.5 10.5 1|*c 8.5 7.5 1|*c 6.5 12.5 1");
		add("layers", "M12 2L2 7l10 5 10-5z|M2 12l10 5 10-5|M2 17l10 5 10-5");
		add("cut", "c 6 6 3|c 6 18 3|M20 4L8.1 15.9|M14.5 14.5L20 20|M8.1 8.1L12 12");
		add("blade", "M14 2l8 8-9 9-8-8z|M5 11l-3 3 8 8 3-3|M12.5 9.5l2 2");
		add("trash", "M3 6h18|M19 6v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V6|M8 6V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2");
		add("copy", "r 8 8 14 14 2|M4 16a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h10a2 2 0 0 1 2 2");
		add("magnet", "M6 15l-4-4 6.8-6.8a7.7 7.7 0 0 1 11 11L13 22l-4-4 6.4-6.4a2.1 2.1 0 0 0-3-3z|M5 8l4 4|M12 15l4 4");
		add("eye", "M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7S2 12 2 12z|c 12 12 3");
		add("eye_off", "M10.7 5.1A10.7 10.7 0 0 1 12 5c6.5 0 10 7 10 7a18 18 0 0 1-2.2 3.2|M6.6 6.6A17.7 17.7 0 0 0 2 12s3.5 7 10 7a9.7 9.7 0 0 0 5.4-1.6|M2 2l20 20");
		add("sound", "M11 5L6 9H2v6h4l5 4z|M15.5 8.5a5 5 0 0 1 0 7|M19 5a10 10 0 0 1 0 14");
		add("sound_off", "M11 5L6 9H2v6h4l5 4z|M22 9l-6 6|M16 9l6 6");
		add("more", "*c 12 12 1.4|*c 19 12 1.4|*c 5 12 1.4");
		add("settings", "M4 21v-7|M4 10V3|M12 21v-9|M12 8V3|M20 21v-5|M20 12V3|M1 14h6|M9 8h6|M17 16h6");
		add("export", "M12 3v12|M7 8l5-5 5 5|M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4");
		add("camera", "M22 8l-6 4 6 4z|r 2 6 14 12 2");
		add("photo", "M14.5 4h-5L7 7H4a2 2 0 0 0-2 2v9a2 2 0 0 0 2 2h16a2 2 0 0 0 2-2V9a2 2 0 0 0-2-2h-3z|c 12 13 3");
		add("cube", "M21 8v8a2 2 0 0 1-1 1.7l-7 4a2 2 0 0 1-2 0l-7-4A2 2 0 0 1 3 16V8a2 2 0 0 1 1-1.7l7-4a2 2 0 0 1 2 0l7 4A2 2 0 0 1 21 8z|M3.3 7L12 12l8.7-5|M12 22V12");
		add("person", "c 12 5 2.5|M12 8v7|M7 11h10|M12 15l-3.5 6|M12 15l3.5 6");
		add("mob", "r 4 4 16 16 2|*r 7 8 3 3 0|*r 14 8 3 3 0|*r 10 12 4 4 0|*r 9 14 1.6 4 0|*r 13.4 14 1.6 4 0");
		add("light", "M15 14c.2-1 .7-1.7 1.5-2.5A5.5 5.5 0 0 0 18 8 6 6 0 0 0 6 8c0 1 .2 2.200 1.500 3.500.7.7 1.300 1.500 1.500 2.500|M9 18h6|M10 22h4");
		add("model", "M12 2 L21 17 L12 22 L3 17 Z|M12 2 L12 22");
		add("fx", "M11 4 L13 10 L19 12 L13 14 L11 20 L9 14 L3 12 L9 10 Z|M19 3 L19 7|M17 5 L21 5|M19 17 L19 21|M17 19 L21 19");
		add("key", "M12 3l9 9-9 9-9-9z");
		add("key_on", "*M12 2l10 10-10 10L2 12z");
		add("move", "M12 2v20|M2 12h20|M9 5l3-3 3 3|M9 19l3 3 3-3|M5 9l-3 3 3 3|M19 9l3 3-3 3");
		add("rotate", "M21 12a9 9 0 1 1-9-9 9.75 9.75 0 0 1 6.7 2.7L21 8|M21 3v5h-5");
		add("loop", "M17 2l4 4-4 4|M3 11v-1a4 4 0 0 1 4-4h14|M7 22l-4-4 4-4|M21 13v1a4 4 0 0 1-4 4H3");
		add("flag", "M4 15s1-1 4-1 5 2 8 2 4-1 4-1V3s-1 1-4 1-5-2-8-2-4 1-4 1z|M4 22v-7");
		add("clock", "c 12 12 10|M12 6v6l4 2");
		add("timer", "M10 2h4|M12 14l3-3|c 12 14 8");
		add("wand", "M15 4V2|M15 16v-2|M8 9h2|M20 9h2|M17.8 11.8L19 13|M17.8 6.200L19 5|M3 21l9-9|M12.200 6.200L11 5");
		add("check", "M20 6L9 17l-5-5");
		add("alert", "M10.300 3.900L1.800 18a2 2 0 0 0 1.700 3h17a2 2 0 0 0 1.700-3L13.700 3.900a2 2 0 0 0-3.400 0z|M12 9v4|M12 17v.01");
		add("full", "M8 3H5a2 2 0 0 0-2 2v3|M21 8V5a2 2 0 0 0-2-2h-3|M3 16v3a2 2 0 0 0 2 2h3|M16 21h3a2 2 0 0 0 2-2v-3");
		add("star", "M12 2l3.100 6.300 6.900 1-5 4.900 1.200 6.800-6.200-3.200L5.800 21 7 14.200 2 9.300l6.900-1z");
		add("grip", "*c 9 6 1.200|*c 9 12 1.200|*c 9 18 1.200|*c 15 6 1.200|*c 15 12 1.200|*c 15 18 1.200");
		add("mouse", "r 6 3 12 18 6|M12 7v4");
		add("help", "c 12 12 10|M9.100 9a3 3 0 0 1 5.800 1c0 2-3 3-3 3|M12 17v.01");
		add("transition", "r 2 5 9 14 2|r 13 5 9 14 2|M9 12h6");
		add("curve", "M3 20c9 0 9-16 18-16");
		add("lock", "r 3 11 18 11 2|M7 11V7a5 5 0 0 1 10 0v4");
		add("hand", "M18 11V6a2 2 0 0 0-4 0v5|M14 10V4a2 2 0 0 0-4 0v6|M10 10.500V6a2 2 0 0 0-4 0v8|M18 8a2 2 0 1 1 4 0v6a8 8 0 0 1-8 8h-2c-2.800 0-4.500-.9-6-2.300l-3.600-3.600a2 2 0 0 1 2.800-2.800L7 15");
		add("mirror", "M12 3v18|M8 7L3 17h5z|M16 7l5 10h-5z");
		add("save", "M19 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h11l5 5v11a2 2 0 0 1-2 2z|M17 21v-8H7v8|M7 3v5h8");
		add("scale", "M21 3l-7 7|M3 21l7-7|M15 3h6v6|M9 21H3v-6");
		add("filter", "M22 3H2l8 9.500V19l4 2v-8.500z");
		add("target", "c 12 12 9|M12 1v5|M12 18v5|M1 12h5|M18 12h5");
		add("pin", "M12 17v5|M9 3h6l-1 7 3 3v2H7v-2l3-3z");
		add("link", "M10 13a5 5 0 0 0 7.500.5l3-3a5 5 0 0 0-7-7l-1.700 1.700|M14 11a5 5 0 0 0-7.500-.5l-3 3a5 5 0 0 0 7 7l1.700-1.700");
	}

	static boolean has(String name) {
		return ALL.containsKey(name);
	}

	static void paint(Graphics2D g, String name) {
		for (String part : ALL.getOrDefault(name, "r 5 5 14 14 2").split("\\|")) {
			boolean fill = part.startsWith("*");
			String p = fill ? part.substring(1) : part;
			java.awt.Shape s;
			if (p.startsWith("c ")) {
				String[] v = p.split(" ");
				double r = Double.parseDouble(v[3]);
				s = new Ellipse2D.Double(Double.parseDouble(v[1]) - r, Double.parseDouble(v[2]) - r, r * 2, r * 2);
			} else if (p.startsWith("r ")) {
				String[] v = p.split(" ");
				double r = Double.parseDouble(v[5]) * 2;
				s = new RoundRectangle2D.Double(Double.parseDouble(v[1]), Double.parseDouble(v[2]), Double.parseDouble(v[3]), Double.parseDouble(v[4]), r, r);
			} else {
				s = path(p);
			}
			if (fill) {
				g.fill(s);
			} else {
				g.draw(s);
			}
		}
	}

	private static final class Reader {
		final String s;
		int i;

		Reader(String s) {
			this.s = s;
		}

		void skip() {
			while (i < s.length() && (s.charAt(i) == ' ' || s.charAt(i) == ',')) {
				i++;
			}
		}

		boolean number() {
			skip();
			return i < s.length() && (Character.isDigit(s.charAt(i)) || s.charAt(i) == '-' || s.charAt(i) == '.');
		}

		double next() {
			skip();
			int from = i;
			boolean dot = false;
			if (s.charAt(i) == '-') {
				i++;
			}
			while (i < s.length() && (Character.isDigit(s.charAt(i)) || s.charAt(i) == '.' && !dot)) {
				dot |= s.charAt(i) == '.';
				i++;
			}
			return Double.parseDouble(s.substring(from, i));
		}

		boolean flag() {
			skip();
			return s.charAt(i++) == '1';
		}
	}

	/** An SVG path. */
	static Path2D path(String d) {
		Path2D.Double p = new Path2D.Double();
		Reader r = new Reader(d);
		double x = 0;
		double y = 0;
		double sx = 0;
		double sy = 0;
		double hx = 0;
		double hy = 0;
		char cmd = 'M';
		while (true) {
			r.skip();
			if (r.i >= d.length()) {
				return p;
			}
			if (Character.isLetter(d.charAt(r.i))) {
				cmd = d.charAt(r.i++);
			}
			boolean rel = Character.isLowerCase(cmd);
			double ox = rel ? x : 0;
			double oy = rel ? y : 0;
			char up = Character.toUpperCase(cmd);
			if (up != 'C' && up != 'S') {
				hx = Double.NaN;
			}
			switch (up) {
				case 'M' -> {
					x = ox + r.next();
					y = oy + r.next();
					p.moveTo(x, y);
					sx = x;
					sy = y;
					cmd = rel ? 'l' : 'L';
				}
				case 'L' -> {
					x = ox + r.next();
					y = oy + r.next();
					p.lineTo(x, y);
				}
				case 'H' -> {
					x = ox + r.next();
					p.lineTo(x, y);
				}
				case 'V' -> {
					y = oy + r.next();
					p.lineTo(x, y);
				}
				case 'C', 'S' -> {
					double ax = x;
					double ay = y;
					if (up == 'C') {
						ax = ox + r.next();
						ay = oy + r.next();
					} else if (!Double.isNaN(hx)) {
						ax = 2 * x - hx;
						ay = 2 * y - hy;
					}
					hx = ox + r.next();
					hy = oy + r.next();
					x = ox + r.next();
					y = oy + r.next();
					p.curveTo(ax, ay, hx, hy, x, y);
				}
				case 'A' -> {
					double rx = r.next();
					double ry = r.next();
					r.next();
					boolean large = r.flag();
					boolean sweep = r.flag();
					double nx = ox + r.next();
					double ny = oy + r.next();
					arc(p, x, y, rx, ry, large, sweep, nx, ny);
					x = nx;
					y = ny;
				}
				case 'Z' -> {
					p.closePath();
					x = sx;
					y = sy;
				}
				default -> {
					return p;
				}
			}
		}
	}

	private static void arc(Path2D p, double x0, double y0, double rx, double ry, boolean large, boolean sweep, double x, double y) {
		double dx = (x0 - x) / 2;
		double dy = (y0 - y) / 2;
		double big = dx * dx / (rx * rx) + dy * dy / (ry * ry);
		if (big > 1) {
			rx *= Math.sqrt(big);
			ry *= Math.sqrt(big);
		}
		double a = rx * rx * ry * ry - rx * rx * dy * dy - ry * ry * dx * dx;
		double k = Math.sqrt(Math.max(0, a / (rx * rx * dy * dy + ry * ry * dx * dx))) * (large == sweep ? -1 : 1);
		double cx = k * rx * dy / ry;
		double cy = -k * ry * dx / rx;
		double from = Math.toDegrees(Math.atan2((dy - cy) / ry, (dx - cx) / rx));
		double to = Math.toDegrees(Math.atan2((-dy - cy) / ry, (-dx - cx) / rx));
		double sweepBy = to - from;
		if (sweep && sweepBy < 0) {
			sweepBy += 360;
		} else if (!sweep && sweepBy > 0) {
			sweepBy -= 360;
		}
		double mx = (x0 + x) / 2 + cx;
		double my = (y0 + y) / 2 + cy;
		p.append(new Arc2D.Double(mx - rx, my - ry, rx * 2, ry * 2, -from, -sweepBy, Arc2D.OPEN).getPathIterator(new AffineTransform()), true);
	}
}
