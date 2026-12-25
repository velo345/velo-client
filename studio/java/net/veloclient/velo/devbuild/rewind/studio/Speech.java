package net.veloclient.velo.devbuild.rewind.studio;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** What is said in a sound or a video, and when: subtitles read it from here. Times are seconds of the file. */
public final class Speech {

	/** One spoken word. */
	public static final class Word {
		public String text = "";
		public double from;
		public double to;
		/** A new line begins after it. */
		public boolean br;

		public Word() {
		}

		public Word(String text, double from, double to) {
			this.text = text;
			this.from = from;
			this.to = to;
		}
	}

	public String text = "";
	/** Who said it: "mic", "file", "free:..." or "eleven:...". */
	public String voice = "";
	public List<Word> words = new ArrayList<>();
	/** The times are worked out from the text alone. */
	public boolean guessed;

	/** The words of a text without times; line breaks stay as marks. */
	public static List<Word> split(String text) {
		List<Word> l = new ArrayList<>();
		for (String line : text.replace("\r", "").split("\n")) {
			for (String w : line.strip().split("\\s+")) {
				if (w.isEmpty()) {
					continue;
				}
				// a lone dash or dots belong to the word before
				if (!l.isEmpty() && !l.get(l.size() - 1).br && w.codePoints().noneMatch(Character::isLetterOrDigit)) {
					l.get(l.size() - 1).text += "\u00A0" + w;
					continue;
				}
				if (wide(w)) {
					// no spaces between the words of these languages: short pieces instead
					for (int at = 0; at < w.length(); ) {
						int end = at;
						while (end < w.length() && end - at < 6 && (end == at || "。、！？，；".indexOf(w.charAt(end - 1)) < 0)) {
							end++;
						}
						if (end < w.length() && "。、！？，；".indexOf(w.charAt(end)) >= 0) {
							end++;
						}
						l.add(new Word(w.substring(at, end), 0, 0));
						at = end;
					}
				} else {
					l.add(new Word(w, 0, 0));
				}
			}
			if (!l.isEmpty()) {
				l.get(l.size() - 1).br = true;
			}
		}
		if (!l.isEmpty()) {
			l.get(l.size() - 1).br = false;
		}
		return l;
	}

	private static boolean wide(String w) {
		return w.length() > 6 && w.codePoints().filter(c -> c >= 0x3040 && c <= 0x9FFF).count() * 2 > w.length();
	}

	static boolean ends(String w, String marks) {
		int i = w.length() - 1;
		while (i > 0 && "\"'”’)»]".indexOf(w.charAt(i)) >= 0) {
			i--;
		}
		return i >= 0 && marks.indexOf(w.charAt(i)) >= 0;
	}

	private static double weight(Word w) {
		double v = 1.2;
		for (int i = 0; i < w.text.length(); i++) {
			char c = w.text.charAt(i);
			v += Character.isDigit(c) ? 3 : c >= 0x3040 && c <= 0x9FFF ? 2.5 : Character.isLetter(c) ? "aeiouyäöüáéíóúàèìòùâêîôû".indexOf(Character.toLowerCase(c)) >= 0 ? 1.4 : 0.8 : 0;
		}
		return v;
	}

	/** Times worked out from how long the words are and where the sound is silent. */
	public static List<Word> guess(String text, byte[] body, double from, double seconds) {
		List<Word> l = split(text);
		if (l.isEmpty()) {
			return l;
		}
		// the stretches with a voice, 1/100 s
		List<int[]> loud = new ArrayList<>();
		if (body != null && body.length > 0) {
			int most = 1;
			for (byte b : body) {
				most = Math.max(most, b);
			}
			int limit = Math.max(1, most / 14);
			int a = (int) (from * 100);
			int e = (int) Math.min(body.length, (from + seconds) * 100);
			for (int i = a; i < e; i++) {
				if (body[i] >= limit) {
					int[] last = loud.isEmpty() ? null : loud.get(loud.size() - 1);
					if (last != null && i - last[1] <= 14) {
						last[1] = i + 1;
					} else {
						loud.add(new int[] {i, i + 1});
					}
				}
			}
			loud.removeIf(s -> s[1] - s[0] < 4);
		}
		if (loud.isEmpty()) {
			loud.add(new int[] {(int) (from * 100), (int) ((from + seconds) * 100)});
		}
		double spoken = loud.stream().mapToInt(s -> s[1] - s[0]).sum();
		double all = l.stream().mapToDouble(Speech::weight).sum();
		// the pauses, seen in spoken time
		double[] pause = new double[loud.size() - 1];
		double sum = 0;
		for (int i = 0; i < pause.length; i++) {
			sum += loud.get(i)[1] - loud.get(i)[0];
			pause[i] = sum;
		}
		double[] edge = new double[l.size() + 1];
		sum = 0;
		for (int i = 0; i < l.size(); i++) {
			sum += weight(l.get(i));
			edge[i + 1] = sum / all * spoken;
		}
		// a comma or a full stop is where the voice rests
		int fixed = 0;
		int used = -1;
		double[] raw = edge.clone();
		for (int i = 1; i < l.size(); i++) {
			if (!l.get(i - 1).br && !ends(l.get(i - 1).text, ".,!?;:…。、！？，；")) {
				continue;
			}
			double want = edge[fixed] + (raw[i] - raw[fixed]) * (spoken - edge[fixed]) / Math.max(1e-6, spoken - raw[fixed]);
			int best = -1;
			for (int k = used + 1; k < pause.length; k++) {
				if (Math.abs(pause[k] - want) < 70 && pause[k] > edge[fixed] && (best < 0 || Math.abs(pause[k] - want) < Math.abs(pause[best] - want))) {
					best = k;
				}
			}
			if (best >= 0) {
				double to = pause[best];
				for (int k = fixed + 1; k < i; k++) {
					edge[k] = edge[fixed] + (raw[k] - raw[fixed]) / Math.max(1e-6, raw[i] - raw[fixed]) * (to - edge[fixed]);
				}
				edge[i] = to;
				fixed = i;
				used = best;
			}
		}
		for (int k = fixed + 1; k < l.size(); k++) {
			edge[k] = edge[fixed] + (raw[k] - raw[fixed]) / Math.max(1e-6, spoken - raw[fixed]) * (spoken - edge[fixed]);
		}
		for (int i = 0; i < l.size(); i++) {
			l.get(i).from = real(loud, edge[i], true);
			l.get(i).to = real(loud, edge[i + 1], false);
		}
		return l;
	}

	private static double real(List<int[]> loud, double at, boolean start) {
		for (int[] s : loud) {
			double n = s[1] - s[0];
			if (at < n - 1e-6 || at <= n + 1e-6 && !start) {
				return (s[0] + Math.max(0, at)) / 100;
			}
			at -= n;
		}
		return loud.get(loud.size() - 1)[1] / 100.0;
	}

	private static String plain(String w) {
		StringBuilder b = new StringBuilder();
		w.toLowerCase(Locale.ROOT).codePoints().filter(Character::isLetterOrDigit).forEach(b::appendCodePoint);
		return b.toString();
	}

	/** 0 = the same word, 1 = nothing in common. */
	private static double unlike(String a, String b) {
		if (a.equals(b)) {
			return 0;
		}
		int[] row = new int[b.length() + 1];
		for (int j = 0; j <= b.length(); j++) {
			row[j] = j;
		}
		for (int i = 1; i <= a.length(); i++) {
			int diag = row[0];
			row[0] = i;
			for (int j = 1; j <= b.length(); j++) {
				int up = row[j];
				row[j] = Math.min(Math.min(row[j], row[j - 1]) + 1, diag + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
				diag = up;
			}
		}
		return row[b.length()] / (double) Math.max(1, Math.max(a.length(), b.length()));
	}

	/** The words of {@code text} with the times of what was heard: same words keep theirs, the rest goes in between. */
	public static List<Word> fit(String text, List<Word> heard) {
		List<Word> l = split(text);
		int n = l.size();
		int m = heard.size();
		if (n == 0 || m == 0) {
			return l;
		}
		String[] a = l.stream().map(w -> plain(w.text)).toArray(String[]::new);
		String[] b = heard.stream().map(w -> plain(w.text)).toArray(String[]::new);
		int[] match = new int[n];
		java.util.Arrays.fill(match, -1);
		if ((long) n * m < 40_000_000L) {
			float[][] cost = new float[n + 1][m + 1];
			for (int i = 0; i <= n; i++) {
				for (int j = 0; j <= m; j++) {
					if (i == 0 || j == 0) {
						cost[i][j] = i + j;
					} else {
						double u = unlike(a[i - 1], b[j - 1]);
						cost[i][j] = (float) Math.min(Math.min(cost[i - 1][j], cost[i][j - 1]) + 1, cost[i - 1][j - 1] + (u > 0.6 ? 2.5 : u * 2));
					}
				}
			}
			for (int i = n, j = m; i > 0 && j > 0; ) {
				if (cost[i][j] == cost[i - 1][j] + 1) {
					i--;
				} else if (cost[i][j] == cost[i][j - 1] + 1) {
					j--;
				} else {
					i--;
					j--;
					match[i] = j;
				}
			}
		} else {
			for (int i = 0; i < n; i++) {
				match[i] = (int) ((long) i * m / n);
			}
		}
		for (int i = 0; i < n; i++) {
			if (match[i] >= 0) {
				l.get(i).from = heard.get(match[i]).from;
				l.get(i).to = heard.get(match[i]).to;
			}
		}
		for (int i = 0; i < n; ) {
			if (match[i] >= 0) {
				i++;
				continue;
			}
			int e = i;
			double all = 0;
			while (e < n && match[e] < 0) {
				all += weight(l.get(e++));
			}
			double from = i > 0 ? l.get(i - 1).to : Math.min(heard.get(0).from, e < n ? l.get(e).from : 1e9);
			double to = e < n ? l.get(e).from : Math.max(heard.get(m - 1).to, from);
			if (to - from < 0.06 * (e - i)) {
				// no room: the word before gives some of its time
				if (i > 0) {
					from = l.get(i - 1).from + (l.get(i - 1).to - l.get(i - 1).from) * 0.5;
					l.get(i - 1).to = from;
				}
				to = Math.max(to, from + 0.02 * (e - i));
			}
			double at = from;
			for (int k = i; k < e; k++) {
				l.get(k).from = at;
				at += weight(l.get(k)) / all * (to - from);
				l.get(k).to = at;
			}
			i = e;
		}
		return l;
	}

	/** Changes what is written; what is heard when stays. */
	public void retext(String t) {
		List<Word> was = words;
		text = t;
		words = was.isEmpty() ? split(t) : fit(t, was);
	}

	/** The words as one text. */
	public static String join(List<Word> l) {
		StringBuilder b = new StringBuilder();
		for (int i = 0; i < l.size(); i++) {
			b.append(l.get(i).text);
			if (i < l.size() - 1) {
				b.append(l.get(i).br ? '\n' : ' ');
			}
		}
		return b.toString();
	}
}
