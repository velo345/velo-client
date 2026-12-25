package net.veloclient.velo.devbuild.rewind.studio;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Subtitles: a text that says what the voices of the project say. Nothing is copied out of them, so a voice that is
 * moved, cut or played faster takes its subtitles along.
 */
public final class Captions {

	public static final List<String> MODES = List.of("Whole line", "Highlight", "Build up", "One word");

	public String mode = "Highlight";
	/** Most words in a line, and most letters in a row. */
	public int words = 5;
	public int letters = 24;
	public int rows = 1;
	/** How long a line stays after its last word. */
	public double hold = 0.25;
	/** Earlier (minus) or later. */
	public double shift;
	/** Without commas and full stops. */
	public boolean clean;
	/** Only the voices of this track. */
	public Integer lane;

	/** A line of subtitles, project seconds. */
	public record Line(List<Speech.Word> words, String text, double from, double to, String item) {
		/** The word being said (the last one that began). */
		public int at(double t) {
			int k = 0;
			for (int i = 1; i < words.size() && words.get(i).from <= t + 1e-6; i++) {
				k = i;
			}
			return k;
		}
	}

	private transient long key;
	private transient List<Line> lines;

	/** Where the voices are now: a number that changes with everything the lines depend on. */
	private long key(StudioProject p) {
		long h = java.util.Objects.hash(mode, words, letters, rows, hold, shift, clean, lane);
		for (StudioProject.Item i : p.items) {
			if (!speaks(p, i)) {
				continue;
			}
			h = h * 31 + java.util.Objects.hash(i.id, i.start, i.length, i.in, i.props.animated("speed") ? StudioProject.GSON.toJson(i.props) : Items.speed(i, 0));
			for (Speech.Word w : i.speech.words) {
				h = h * 31 + w.text.hashCode();
				h = h * 31 + Double.hashCode(w.from);
				h = h * 31 + Double.hashCode(w.to) + (w.br ? 1 : 0);
			}
		}
		return h;
	}

	private boolean speaks(StudioProject p, StudioProject.Item i) {
		return i.speech != null && !i.speech.words.isEmpty() && !i.muted && !i.hidden && (lane == null || lane == i.lane) && !p.laneMuted.getOrDefault(i.lane, false);
	}

	/** The words of an item in project seconds, only those that can be heard. */
	public static List<Speech.Word> heard(StudioProject.Item i) {
		List<Speech.Word> l = new ArrayList<>();
		boolean steady = !i.props.animated("speed");
		double speed = Items.speed(i, 0);
		double at = 0;
		double src = i.in;
		for (Speech.Word w : i.speech.words) {
			double from;
			double to;
			if (steady) {
				from = (w.from - i.in) / speed;
				to = (w.to - i.in) / speed;
			} else {
				while (src < w.from && at < i.length) {
					src += Items.speed(i, at) / 200;
					at += 1 / 200.0;
				}
				from = w.from < i.in ? -1 : src < w.from ? i.length : at;
				to = from + (w.to - w.from) / Items.speed(i, at);
			}
			double mid = (from + to) / 2;
			if (mid <= 0 || mid >= i.length) {
				continue;
			}
			Speech.Word n = new Speech.Word(w.text, i.start + Math.max(0, from), i.start + Math.min(i.length, to));
			n.br = w.br;
			l.add(n);
		}
		return l;
	}

	public synchronized List<Line> lines(StudioProject p) {
		long k = key(p);
		if (lines != null && k == key) {
			return lines;
		}
		List<Line> out = new ArrayList<>();
		for (StudioProject.Item i : p.items) {
			if (speaks(p, i)) {
				lines(i, heard(i), out);
			}
		}
		out.sort(java.util.Comparator.comparingDouble(Line::from));
		for (int i = 0; i < out.size(); i++) {
			// a line stays a moment, but not into the next; a tiny hole between two is closed
			Line l = out.get(i);
			double next = i + 1 < out.size() ? out.get(i + 1).from : 1e9;
			double to = Math.max(l.from + 0.1, Math.min(l.to + hold, next));
			if (next - to < 0.12 && next > to) {
				to = next;
			}
			out.set(i, new Line(l.words, l.text, l.from, to, l.item));
		}
		lines = out;
		key = k;
		return out;
	}

	private void lines(StudioProject.Item item, List<Speech.Word> all, List<Line> out) {
		int most = "One word".equals(mode) ? 1 : Math.max(1, words);
		List<Speech.Word> now = new ArrayList<>();
		int n = 0;
		for (int i = 0; i < all.size(); i++) {
			Speech.Word w = all.get(i);
			if (!now.isEmpty() && n + 1 + w.text.length() > letters * rows) {
				close(item, now, out);
				n = 0;
			}
			now.add(w);
			n += w.text.length() + 1;
			boolean pause = i + 1 < all.size() && all.get(i + 1).from - w.to > 0.6;
			// a comma ends a line only if it is not a tiny one
			if (now.size() >= most || w.br || pause || Speech.ends(w.text, ".!?…。！？") || now.size() > 2 && Speech.ends(w.text, ",;:、，；")) {
				close(item, now, out);
				n = 0;
			}
		}
		close(item, now, out);
	}

	private void close(StudioProject.Item item, List<Speech.Word> now, List<Line> out) {
		if (now.isEmpty()) {
			return;
		}
		List<Speech.Word> l = new ArrayList<>();
		int all = -1;
		for (Speech.Word w : now) {
			String t = w.text;
			if (clean) {
				t = t.replaceAll("[\\p{Punct}…„“”«»–—。、！？，；\u00A0&&[^'’%$€+\\-@#/&]]+(?=\\s|$)|^[\"„“«(]+", "").strip();
			}
			if (t.isEmpty()) {
				continue;
			}
			l.add(new Speech.Word(t, w.from + shift, w.to + shift));
			all += t.length() + 1;
		}
		now.clear();
		if (l.isEmpty()) {
			return;
		}
		StringBuilder b = new StringBuilder();
		int inRow = 0;
		int row = 1;
		int want = Math.max(1, Math.min(rows, (all + letters - 1) / letters));
		for (int i = 0; i < l.size(); i++) {
			String t = l.get(i).text;
			if (i > 0) {
				// rows of about the same length
				if (row < want && inRow + t.length() / 2.0 >= all / (double) want) {
					b.append('\n');
					row++;
					inRow = 0;
				} else {
					b.append(' ');
					inRow++;
				}
			}
			b.append(t);
			inRow += t.length();
		}
		out.add(new Line(l, b.toString(), l.get(0).from, l.get(l.size() - 1).to, item.id));
	}

	/** The line at a moment, or null. */
	public Line at(StudioProject p, double t) {
		Line found = null;
		for (Line l : lines(p)) {
			if (l.from > t) {
				break;
			}
			if (t < l.to) {
				found = l;
			}
		}
		return found;
	}

	/** The style that draws one moment of a line. */
	public TypeStyle style(TypeStyle s, Line l, double t) {
		TypeStyle o = new TypeStyle();
		o.text = l.text;
		o.font = s.font;
		o.upper = s.upper;
		o.loop = s.loop;
		int k = l.at(t);
		if (!"Whole line".equals(mode)) {
			o.spoken = k;
			o.build = "Build up".equals(mode);
			// a short pop when the word comes, in steps so a still one is not drawn again
			double x = Math.max(0, Math.min(1, (t - l.words.get(k).from) / 0.12));
			o.pop = Math.round((1 - Math.pow(1 - x, 3)) * 20) / 20.0;
		}
		return o;
	}

	// ---- looks ----

	/** A ready-made subtitle look: a design, how the words come, how the spoken one looks. */
	public record Style(String name, String font, boolean upper, String mode, int words, String in, Map<String, Double> values) {
	}

	private static final Map<String, Style> STYLES = new LinkedHashMap<>();

	private static void style(String name, String font, boolean upper, String mode, int words, String in, Object... kv) {
		Map<String, Double> m = new LinkedHashMap<>();
		for (int i = 0; i < kv.length; i += 2) {
			m.put((String) kv[i], ((Number) kv[i + 1]).doubleValue());
		}
		STYLES.put(name, new Style(name, font, upper, mode, words, in, m));
	}

	static {
		style("Shorts", "Archivo Expanded", true, "Highlight", 3, "Pop", "size", 0.075, "outline", 0.1, "shadow", 0.9, "shadow_x", 0, "shadow_y", 0.08, "shadow_soft", 0.1,
				"cap_color", 0xFFE234, "cap_size", 1.1);
		style("Green box", "Archivo Expanded", true, "Highlight", 4, "Pop", "size", 0.065, "outline", 0.08, "cap_color", 0xFFFFFF, "cap_box", 1, "cap_box_color", 0x22C55E, "cap_size", 1);
		style("Purple box", "Poppins", false, "Highlight", 4, "Fade", "size", 0.062, "shadow", 0.8, "cap_color", 0xFFFFFF, "cap_box", 1, "cap_box_color", 0x7C3AED, "cap_size", 1);
		style("One word", "Archivo Expanded", true, "One word", 1, "Pop", "size", 0.12, "outline", 0.09, "shadow", 1, "shadow_x", 0, "shadow_y", 0.09, "shadow_soft", 0.05, "cap_color", 0xFFFFFF, "cap_size", 1);
		style("Yellow word", "Gabarito", true, "One word", 1, "Pop", "size", 0.13, "color", 0xFFE234, "outline", 0.1, "shadow", 0.8, "cap_color", 0xFFE234, "cap_size", 1);
		style("Karaoke", "Poppins", false, "Highlight", 7, "Fade", "size", 0.06, "outline", 0.06, "cap_color", 0x4FC3FF, "cap_keep", 1, "cap_size", 1);
		style("Classic", "Inter", false, "Whole line", 9, "None", "size", 0.045, "box", 0.72, "box_pad", 0.35, "box_round", 0.25);
		style("Film", "Inter", false, "Whole line", 9, "None", "size", 0.045, "shadow", 1, "shadow_soft", 0.25, "outline", 0.04);
		style("Quiet", "Space Grotesk", false, "Highlight", 6, "Fade", "size", 0.05, "shadow", 0.6, "cap_rest", 0.45, "cap_color", 0xFFFFFF, "cap_size", 1);
		style("Build up", "Archivo Expanded", false, "Build up", 5, "None", "size", 0.06, "outline", 0.07, "shadow", 0.7, "cap_color", 0xFFFFFF, "cap_size", 1.12);
		style("Neon", "Audiowide", false, "Highlight", 4, "Fade", "size", 0.06, "glow", 0.9, "glow_size", 0.6, "glow_color", 0x2A8CFF, "cap_color", 0x7FE0FF, "cap_size", 1.06);
		style("Fire", "Archivo Expanded", true, "Highlight", 3, "Pop", "size", 0.075, "outline", 0.08, "glow", 0.7, "glow_color", 0xFF5A14, "cap_color", 0xFF8A2A, "cap_size", 1.12);
		style("Gold", "Archivo Expanded", true, "Highlight", 3, "Pop", "size", 0.075, "fill", 3, "outline", 0.07, "outline_color", 0x3A2200, "shine", 0.7, "shadow", 0.7, "cap_color", 0xFFFFFF, "cap_size", 1.08);
		style("Sticker", "Gabarito", false, "Highlight", 4, "Pop", "size", 0.07, "color", 0x15171C, "outline", 0.1, "outline_color", 0xFFFFFF, "shadow", 0.5, "shadow_soft", 0.4, "cap_color", 0xFF3B6B, "cap_size", 1.06);
		style("Minecraft", "Minecraft", false, "Highlight", 5, "None", "size", 0.07, "shadow", 1, "shadow_soft", 0, "shadow_x", 0.125, "shadow_y", 0.125, "shadow_color", 0x3F3F3F, "cap_color", 0xFFFF55, "cap_size", 1);
		style("Mono", "Geist Mono", false, "Build up", 7, "None", "size", 0.045, "box", 0.85, "box_color", 0x0B0D12, "box_round", 0.12, "color", 0x9CFFB4, "cap_color", 0xFFFFFF, "cap_size", 1);
	}

	public static Map<String, Style> styles() {
		return STYLES;
	}

	public static void apply(Style s, StudioProject.Item i) {
		for (Param p : TypeStyle.PARAMS) {
			if (p.group().equals("Spoken word")) {
				i.props.clear(p.id());
			}
		}
		TypeStyle.apply(new TypeStyle.Design(s.name, "Subtitles", s.font, s.values), i.text, i.props);
		i.text.upper = s.upper;
		i.captions.mode = s.mode;
		i.captions.words = s.words;
		StudioProject.InOut in = Items.moves().get(s.in);
		i.inAnim = in == null ? new StudioProject.InOut() : in.copy();
		if (in != null) {
			i.inAnim.unit = "All";
			i.inAnim.type = false;
			i.inAnim.seconds = Math.min(i.inAnim.seconds, 0.14);
		}
		i.outAnim = new StudioProject.InOut();
	}
}
