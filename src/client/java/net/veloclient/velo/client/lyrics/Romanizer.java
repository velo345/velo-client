package net.veloclient.velo.client.lyrics;

import java.io.DataInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Lyrics in Latin letters: writes non-Latin scripts the way they sound (romanization, never translation) - like Spotify
 * shows Hindi as "Tum hi ho". Plain ASCII letters, no diacritics; Latin parts of a line stay exactly as written.
 * <p>
 * Covered: Devanagari (Hindi, Marathi, Nepali - popular Bollywood spelling with schwa deletion), Bengali, Gurmukhi,
 * Gujarati, Odia, Tamil, Telugu, Kannada, Malayalam (one Brahmic engine, the Unicode blocks share their layout),
 * Cyrillic (Russian, Ukrainian, Serbian, ...), Greek, Arabic / Persian / Urdu, Hebrew, Korean (Revised Romanization
 * with liaison and the common sound changes), Japanese kana (Hepburn; lines with kanji stay as written - readings need
 * a dictionary) and Chinese (Mandarin pinyin without tones, from a 43 KB table built from Unihan).
 * <p>
 * Pure Java on purpose (no Minecraft classes): tools/lyrics/RomanizerCheck.java runs it with plain javac/java.
 */
public final class Romanizer {

	private Romanizer() {
	}

	// ---------------------------------------------------------------- public API

	/** All lines of one song: the song decides the language (kana anywhere = Japanese, so kanji never get pinyin; і/ї = Ukrainian ...). */
	public static List<String> song(List<String> lines) {
		Ctx ctx = Ctx.of(String.join("\n", lines));
		List<String> out = new ArrayList<>(lines.size());
		for (String l : lines) {
			out.add(line(l, ctx));
		}
		return out;
	}

	/** One line on its own (the line itself decides the language). */
	public static String line(String s) {
		return line(s, Ctx.of(s));
	}

	/**
	 * True for a Japanese song with kanji in it: those lines stay as written here, so the caller may look for a romaji
	 * version of the song instead.
	 */
	public static boolean kanjiLeft(List<String> lines) {
		Ctx ctx = Ctx.of(String.join("\n", lines));
		return ctx.japanese && lines.stream().anyMatch(Romanizer::hasHan);
	}

	private static final java.util.regex.Pattern ROMAJI_WORD = java.util.regex.Pattern.compile(
			"(?:(?:[kgsztdnhbpmrfjv]y?|sh|ch|ts|y|w)?[aiueo]|n)+");

	/** Lyrics that look like romaji (most words are Japanese syllables), not an English translation. */
	public static boolean looksRomaji(List<String> lines) {
		int words = 0, romaji = 0;
		for (String l : lines) {
			for (String w : l.toLowerCase(Locale.ROOT).split("[^a-z]+")) {
				if (w.isEmpty()) {
					continue;
				}
				words++;
				if (ROMAJI_WORD.matcher(w.replaceAll("([kgsztdpbmc])\\1", "$1")).matches()) {
					romaji++;
				}
			}
		}
		return words >= 20 && romaji >= words * 0.75;
	}

	/** True when the text has letters this class would rewrite. */
	public static boolean needed(String s) {
		for (int i = 0; i < s.length(); ) {
			int cp = s.codePointAt(i);
			if (kind(cp) != K_OTHER) {
				return true;
			}
			i += Character.charCount(cp);
		}
		return false;
	}

	// ---------------------------------------------------------------- song context

	private static final class Ctx {
		boolean japanese;
		/** 'r' Russian-style, 'u' Ukrainian, 's' Serbian/Macedonian. */
		char cyrillic = 'r';
		/** 'a' Arabic, 'p' Persian, 'u' Urdu. */
		char arabic = 'a';

		static Ctx of(String all) {
			Ctx c = new Ctx();
			for (int i = 0; i < all.length(); i++) {
				char ch = all.charAt(i);
				if (ch >= 0x3041 && ch <= 0x30FA && ch != 0x30FB) {
					c.japanese = true;
				} else if ("іїєґІЇЄҐ".indexOf(ch) >= 0) {
					c.cyrillic = 'u';
				} else if ("ђћџљњјЂЋЏЉЊЈѓќѕЃЌЅ".indexOf(ch) >= 0 && c.cyrillic != 'u') {
					c.cyrillic = 's';
				} else if (ch == 0x0679 || ch == 0x0688 || ch == 0x0691 || ch == 0x06BA || ch == 0x06BE || ch == 0x06C1 || ch == 0x06D2) {
					c.arabic = 'u';
				} else if ((ch == 0x067E || ch == 0x0686 || ch == 0x0698 || ch == 0x06AF || ch == 0x06A9 || ch == 0x06CC) && c.arabic != 'u') {
					c.arabic = 'p';
				}
			}
			return c;
		}
	}

	// ---------------------------------------------------------------- one line

	private static final int K_OTHER = 0, K_BRAHMIC = 1, K_CYRILLIC = 2, K_GREEK = 3, K_ARABIC = 4, K_HEBREW = 5, K_HANGUL = 6,
			K_KANA = 7, K_HAN = 8;

	private static int kind(int cp) {
		if (cp >= 0x0900 && cp <= 0x0D7F) {
			return K_BRAHMIC;
		}
		if (cp >= 0x0400 && cp <= 0x04FF) {
			return K_CYRILLIC;
		}
		if (cp >= 0x0370 && cp <= 0x03FF || cp >= 0x1F00 && cp <= 0x1FFF) {
			return K_GREEK;
		}
		if (cp >= 0x0600 && cp <= 0x06FF || cp >= 0xFB50 && cp <= 0xFDFF || cp >= 0xFE70 && cp <= 0xFEFF) {
			return K_ARABIC;
		}
		if (cp >= 0x0590 && cp <= 0x05FF) {
			return K_HEBREW;
		}
		if (cp >= 0xAC00 && cp <= 0xD7A3 || cp >= 0x1100 && cp <= 0x11FF || cp >= 0x3130 && cp <= 0x318F) {
			return K_HANGUL;
		}
		if (cp >= 0x3041 && cp <= 0x30FF && cp != 0x30FB) {
			return K_KANA;
		}
		if (cp >= 0x4E00 && cp <= 0x9FFF || cp == 0x3005 || cp == 0x3007) {
			return K_HAN;
		}
		return K_OTHER;
	}

	/** Script of a Brahmic code point: its block start (0x0900 Devanagari ... 0x0D00 Malayalam). */
	private static int block(int cp) {
		return cp & ~0x7F;
	}

	private static String line(String raw, Ctx ctx) {
		if (raw == null || raw.isEmpty() || !needed(raw) && !hasPunct(raw)) {
			return raw;
		}
		String s = Normalizer.normalize(raw, Normalizer.Form.NFC).replace("‌", "").replace("‍", "").replace("​", "");
		if (ctx.japanese && hasHan(s)) {
			return raw; // kanji readings depend on the word - without a dictionary the line stays as written
		}
		StringBuilder out = new StringBuilder(s.length() * 2);
		boolean caseless = false;
		boolean first = true;
		int i = 0;
		while (i < s.length()) {
			int cp = s.codePointAt(i);
			int k = kind(cp);
			if (k == K_OTHER) {
				out.append(punct(cp));
				if (first && Character.isLetter(cp)) {
					first = false;
				}
				i += Character.charCount(cp);
				continue;
			}
			// one run of the same script (Brahmic: the same block)
			int j = i;
			while (j < s.length()) {
				int c2 = s.codePointAt(j);
				int k2 = kind(c2);
				if (k2 != k && !(k2 == K_OTHER && joins(k, c2, s, j)) || k == K_BRAHMIC && block(c2) != block(cp)) {
					break;
				}
				j += Character.charCount(c2);
			}
			String run = s.substring(i, j);
			String r = switch (k) {
				case K_BRAHMIC -> brahmic(run);
				case K_CYRILLIC -> cyrillic(run, ctx.cyrillic);
				case K_GREEK -> greek(run);
				case K_ARABIC -> arabic(run, ctx.arabic);
				case K_HEBREW -> hebrew(run);
				case K_HANGUL -> hangul(run);
				case K_KANA -> kana(run);
				default -> han(run);
			};
			boolean spaced = k == K_HAN || k == K_KANA || k == K_HANGUL;
			if (spaced && !r.isEmpty() && out.length() > 0 && Character.isLetterOrDigit(out.charAt(out.length() - 1))) {
				out.append(' ');
			}
			out.append(r);
			if (spaced && j < s.length() && Character.isLetterOrDigit(s.codePointAt(j)) && !r.isEmpty()) {
				out.append(' ');
			}
			if (first) {
				caseless = k != K_CYRILLIC && k != K_GREEK;
				first = false;
			}
			i = j;
		}
		String result = out.toString().replaceAll(" {2,}", " ").replaceAll(" ([,.!?;:)])", "$1").trim();
		if (caseless) {
			for (int p = 0; p < result.length(); p++) {
				if (Character.isLetter(result.charAt(p))) {
					result = result.substring(0, p) + Character.toUpperCase(result.charAt(p)) + result.substring(p + 1);
					break;
				}
			}
		}
		return result;
	}

	/** Inside a run: marks and joiners stay with it; an apostrophe inside a Cyrillic / Hebrew word too. */
	private static boolean joins(int k, int cp, String s, int at) {
		if (Character.getType(cp) == Character.NON_SPACING_MARK || Character.getType(cp) == Character.COMBINING_SPACING_MARK) {
			return true;
		}
		if ((cp == '\'' || cp == 0x2019 || cp == 0x05F3 || cp == 0x05F4) && (k == K_CYRILLIC || k == K_HEBREW)) {
			int next = at + 1 < s.length() ? s.codePointAt(at + 1) : ' ';
			return kind(next) == k;
		}
		return false;
	}

	private static boolean hasHan(String s) {
		for (int i = 0; i < s.length(); i++) {
			if (kind(s.charAt(i)) == K_HAN) {
				return true;
			}
		}
		return false;
	}

	private static boolean hasPunct(String s) {
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			if (c >= 0x3000 && c <= 0x303F || c >= 0xFF01 && c <= 0xFF5E) {
				return true;
			}
		}
		return false;
	}

	/** CJK / Arabic / Indic punctuation and digits to ASCII; everything else as it is. */
	private static String punct(int cp) {
		if (cp == 0xFF0C || cp == 0xFF01 || cp == 0xFF1F || cp == 0xFF1A || cp == 0xFF1B) {
			return (char) (cp - 0xFEE0) + " "; // full-width , ! ? : ; - a space after, like in Latin text
		}
		if (cp >= 0xFF01 && cp <= 0xFF5E) {
			return String.valueOf((char) (cp - 0xFEE0));
		}
		return switch (cp) {
			case 0x3000, 0x30FB -> " ";
			case 0x3001, 0xFF64 -> ", ";
			case 0x060C -> ",";
			case 0x3002, 0xFF61 -> ". ";
			case 0x300C, 0x300D, 0x300E, 0x300F, 0x300A, 0x300B, 0x3008, 0x3009 -> "\"";
			case 0x3010, 0x3014 -> "[";
			case 0x3011, 0x3015 -> "]";
			case 0x301C -> "~";
			case 0x061F -> "?";
			case 0x061B -> ";";
			case 0x05BE -> "-";
			default -> new String(Character.toChars(cp));
		};
	}

	/** Upper/lower case of a romanized letter group, like its source letter (whole word in capitals = all caps). */
	private static String cased(String latin, boolean upper, boolean allCaps) {
		if (!upper || latin.isEmpty()) {
			return latin;
		}
		return allCaps ? latin.toUpperCase(Locale.ROOT) : Character.toUpperCase(latin.charAt(0)) + latin.substring(1);
	}

	private static boolean allCapsAt(int[] cps, int i) {
		boolean prev = i > 0 && Character.isUpperCase(cps[i - 1]);
		boolean next = i + 1 < cps.length && Character.isUpperCase(cps[i + 1]);
		boolean nextLower = i + 1 < cps.length && Character.isLowerCase(cps[i + 1]);
		return next || prev && !nextLower;
	}

	// ---------------------------------------------------------------- Brahmic (Indic)

	/** Offsets 0x15..0x39 inside every Indic block. */
	private static final String[] CONS = "k kh g gh n ch chh j jh n t th d dh n t th d dh n n p ph b bh m y r r l l l v sh sh s h".split(" ");
	/** Offsets 0x58..0x5F (nukta letters). */
	private static final String[] CONS_NUKTA = "q kh g z d dh f y".split(" ");
	private static final int V_A = 0x05, V_AA = 0x06, V_I = 0x07, V_II = 0x08, V_U = 0x09, V_UU = 0x0A, V_E = 0x0F, V_AI = 0x10,
			V_O = 0x13, V_AU = 0x14;
	private static final int ST_HINDI = 0, ST_BENGALI = 1, ST_SOUTH = 2;

	private static final Map<String, String> HINDI_WORDS = new HashMap<>();

	static {
		String[] w = {"हम", "hum", "नहीं", "nahi", "नही", "nahi", "क्यों", "kyun", "क्यूँ", "kyun", "क्यूं", "kyun", "क्योंकि", "kyunki",
				"यह", "yeh", "वह", "woh", "वो", "wo", "यूँ", "yun", "यूं", "yun", "कह", "keh", "मैं", "main", "हैं", "hain", "में", "mein",
				"एक", "ek", "और", "aur", "वफ़ा", "wafa", "हमें", "humein", "तुम्हें", "tumhein", "तुम्हारा", "tumhara", "तुम्हारी", "tumhari"};
		for (int i = 0; i < w.length; i += 2) {
			HINDI_WORDS.put(Normalizer.normalize(w[i], Normalizer.Form.NFC), w[i + 1]);
		}
	}

	/** One syllable-ish piece: a consonant (with its vowel) or a standalone vowel. */
	private static final class Unit {
		int off = -1; // consonant offset, -1 = vowel unit
		String c = "";
		/** Vowel id (V_*) or 0 = inherent, -1 = none (virama / deleted). */
		int v;
		boolean inherent = true;
		char nasal; // 0, 'c' (candrabindu), 'a' (anusvara)
		String coda = "";
		boolean wordStart;
	}

	private static String brahmic(String run) {
		int base = block(run.codePointAt(0));
		int style = base == 0x0980 || base == 0x0B00 ? ST_BENGALI : base >= 0x0B80 ? ST_SOUTH : ST_HINDI;
		boolean deletion = base != 0x0B00 && style != ST_SOUTH;
		StringBuilder out = new StringBuilder();
		StringBuilder word = new StringBuilder();
		for (int i = 0; i < run.length(); ) {
			int cp = run.codePointAt(i);
			int off = cp - base;
			boolean letter = Character.isLetter(cp) || Character.getType(cp) == Character.NON_SPACING_MARK
					|| Character.getType(cp) == Character.COMBINING_SPACING_MARK;
			if (letter && off != 0x64 && off != 0x65) {
				word.appendCodePoint(cp);
			} else {
				flushIndic(word, base, style, deletion, out);
				if (off >= 0x66 && off <= 0x6F) {
					out.append((char) ('0' + off - 0x66));
				} else if (off == 0x64 || off == 0x65) {
					out.append(""); // danda: the line ends anyway
				} else {
					out.appendCodePoint(cp);
				}
			}
			i += Character.charCount(cp);
		}
		flushIndic(word, base, style, deletion, out);
		return out.toString();
	}

	private static void flushIndic(StringBuilder word, int base, int style, boolean deletion, StringBuilder out) {
		if (word.length() == 0) {
			return;
		}
		String w = word.toString();
		word.setLength(0);
		if (base == 0x0900 && HINDI_WORDS.containsKey(w)) {
			out.append(HINDI_WORDS.get(w));
			return;
		}
		List<Unit> us = new ArrayList<>();
		boolean geminate = false;
		for (int i = 0; i < w.length(); ) {
			int cp = w.codePointAt(i);
			i += Character.charCount(cp);
			int off = cp - base;
			Unit last = us.isEmpty() ? null : us.get(us.size() - 1);
			if (off >= 0x15 && off <= 0x39 || off >= 0x58 && off <= 0x5F || base == 0x0D00 && off >= 0x7A && off <= 0x7F
					|| base == 0x0980 && off == 0x4E || base == 0x0A00 && off == 0x75) {
				Unit u = new Unit();
				u.off = off;
				u.c = consonant(base, style, off, us.isEmpty());
				if (base == 0x0D00 && off >= 0x7A || base == 0x0980 && off == 0x4E) {
					u.v = -1; // Malayalam chillu / Bengali khanda ta: a consonant without a vowel
					u.inherent = false;
				}
				if (geminate) {
					u.c = u.c.charAt(0) + u.c;
					geminate = false;
				}
				// Malayalam ന്റ = "nt" (ente), റ്റ = "tt"
				if (base == 0x0D00 && off == 0x31 && last != null && last.v == -1 && (last.off == 0x28 || last.off == 0x29 || last.off == 0x31)) {
					u.c = "t";
					if (last.off == 0x31) {
						last.c = "t";
					}
				}
				// ज्ञ = "gy" (gyaan)
				if (style == ST_HINDI && off == 0x1E && last != null && last.off == 0x1C && last.v == -1) {
					us.remove(us.size() - 1);
					u.c = "gy";
				}
				u.wordStart = us.isEmpty();
				us.add(u);
			} else if (off == 0x3C && last != null && last.off >= 0) {
				// nukta: क़ ख़ ग़ ज़ ड़ ढ़ फ़ य़
				switch (last.off) {
					case 0x15 -> last.c = "q";
					case 0x17 -> last.c = "g";
					case 0x1C -> last.c = "z";
					case 0x2B -> last.c = "f";
					case 0x21 -> last.c = base == 0x0A00 ? "r" : "d";
					default -> {
					}
				}
			} else if (off >= 0x3E && off <= 0x4C || off == 0x62 || off == 0x63 || off == 0x56 || off == 0x57 || off == 0x4F) {
				int v = off == 0x62 || off == 0x63 ? 0x0C : off == 0x56 ? V_AI : off == 0x57 || off == 0x4F ? V_AU : off - 0x38;
				if (last != null && last.off >= 0 && last.inherent) {
					last.v = v;
					last.inherent = false;
				} else if (last != null && last.off < 0 && last.v == 0) {
					last.v = v; // Gurmukhi vowel bearer + sign
				} else {
					Unit u = new Unit();
					u.v = v;
					u.inherent = false;
					u.wordStart = us.isEmpty();
					us.add(u);
				}
			} else if (off == 0x4D) {
				if (last != null && last.off >= 0) {
					last.v = -1;
					last.inherent = false;
				}
			} else if (off >= 0x05 && off <= 0x14 || off == 0x60 || off == 0x61 || base == 0x0A00 && (off == 0x72 || off == 0x73)) {
				Unit u = new Unit();
				u.v = base == 0x0A00 && off >= 0x72 ? 0 : off == 0x60 ? 0x0B : off == 0x61 ? 0x0C : off;
				u.inherent = false;
				u.wordStart = us.isEmpty();
				if (u.v == 0 && base == 0x0A00) {
					u.v = 0; // bearer waits for its sign; alone it stays silent
				}
				us.add(u);
			} else if (off == 0x01 || off == 0x02 || base == 0x0A00 && off == 0x70) {
				if (last != null) {
					last.nasal = off == 0x02 ? 'a' : 'c';
				}
			} else if (off == 0x03) {
				if (last != null) {
					last.coda = "h";
				}
			} else if (base == 0x0A00 && off == 0x71) {
				geminate = true;
			} else if (off == 0x50) {
				Unit u = new Unit();
				u.c = "om";
				u.off = 0x7F00;
				u.v = -1;
				u.inherent = false;
				us.add(u);
			}
			// avagraha, accents and other signs: silent
		}
		if (us.isEmpty()) {
			return;
		}
		int n = us.size();
		// schwa deletion (Hindi, Punjabi, Gujarati, Bengali): the inherent vowel is usually not spoken at the end of a word
		// and in the middle of V C a C V
		boolean[] silent = new boolean[n];
		if (deletion) {
			Unit lastU = us.get(n - 1);
			if (lastU.off >= 0 && lastU.inherent && n > 1 && lastU.nasal == 0 && lastU.coda.isEmpty()) {
				Unit before = us.get(n - 2);
				boolean cluster = before.off >= 0 && before.v == -1;
				boolean keep = cluster && (lastU.off == 0x2F || lastU.off == 0x30 || lastU.off == 0x35) && n > 2;
				if (!keep) {
					silent[n - 1] = true;
				}
			}
			for (int i = n - 2; i >= 1; i--) {
				Unit u = us.get(i);
				if (u.off < 0 || !u.inherent || u.nasal != 0 || !u.coda.isEmpty() || silent[i]) {
					continue;
				}
				Unit prev = us.get(i - 1);
				Unit next = us.get(i + 1);
				boolean prevVowel = (prev.inherent && !silent[i - 1] || prev.v > 0) && prev.nasal == 0 && prev.coda.isEmpty();
				boolean nextVowel = next.off >= 0 && (next.inherent && !silent[i + 1] || next.v > 0);
				if (prevVowel && nextVowel) {
					silent[i] = true;
				}
			}
		}
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < n; i++) {
			Unit u = us.get(i);
			boolean lastUnit = i == n - 1;
			Unit next = lastUnit ? null : us.get(i + 1);
			sb.append(u.c);
			boolean hasVowel;
			String vowel;
			if (u.inherent && u.off >= 0 && u.off != 0x7F00) {
				hasVowel = !silent[i];
				// "reh", "kehna", "pehla": a short a before a silent h sounds like e
				boolean beforeH = style == ST_HINDI && next != null && next.off == 0x39 && (silent[i + 1] || next.v == -1) && base == 0x0900;
				vowel = hasVowel ? beforeH ? "e" : style == ST_BENGALI ? "o" : "a" : "";
			} else if (u.v > 0) {
				hasVowel = true;
				// closed = the next consonant has no vowel of its own (or a nasal follows)
				boolean closed = u.nasal != 0 || next != null && next.off >= 0 && (next.v == -1 || silent[i + 1] && i + 1 == n - 1);
				boolean fin = lastUnit && u.nasal == 0;
				vowel = vowel(u.v, style, fin, closed || u.wordStart && u.off < 0, lastUnit && u.nasal != 0);
				if (base == 0x0A00 && u.v == V_UU && lastUnit && u.nasal != 0) {
					vowel = "u"; // Punjabi ਨੂੰ / ਮੈਨੂੰ: nu, mainu
					u.nasal = 0;
				}
				if (u.off < 0 && !u.wordStart && sb.length() > 0 && sb.charAt(sb.length() - 1) == 'i' && !vowel.startsWith("i")) {
					sb.append('y'); // ਪਿਆਰ piyaar, ਗਿਆ giya: a glide between i and the next vowel
				}
			} else {
				hasVowel = false;
				vowel = "";
			}
			sb.append(vowel);
			if (u.nasal != 0 && (hasVowel || u.off < 0)) {
				int nextOff = next == null ? -1 : next.off;
				boolean labial = nextOff >= 0x2A && nextOff <= 0x2E;
				boolean southFinal = style == ST_SOUTH && lastUnit && u.nasal == 'a';
				sb.append(u.nasal == 'a' && (labial || southFinal) ? "m" : u.nasal == 'a' && style == ST_BENGALI ? "ng" : "n");
			}
			sb.append(u.coda);
		}
		out.append(sb);
	}

	private static String consonant(int base, int style, int off, boolean wordStart) {
		if (base == 0x0D00 && off >= 0x7A) {
			return switch (off) {
				case 0x7C -> "r";
				case 0x7D, 0x7E -> "l";
				case 0x7F -> "k";
				default -> "n";
			};
		}
		if (base == 0x0980 && off == 0x4E) {
			return "t";
		}
		if (base == 0x0A00 && off == 0x75) {
			return "y";
		}
		if (off >= 0x58) {
			return base == 0x0A00 && off == 0x5C ? "r" : CONS_NUKTA[off - 0x58];
		}
		String c = CONS[off - 0x15];
		switch (style) {
			case ST_HINDI -> {
				if (off == 0x2B && base == 0x0A80) {
					c = "f"; // Gujarati ફ
				} else if (off == 0x35) {
					c = wordStart ? "v" : "w";
				}
			}
			case ST_BENGALI -> {
				if (off == 0x2F) {
					c = wordStart ? "j" : "y";
				} else if (off == 0x38 && base == 0x0980) {
					c = "sh";
				} else if (off == 0x35) {
					c = "b";
				}
			}
			default -> {
				if (off == 0x19) {
					c = "ng";
				} else if (off == 0x1E) {
					c = "nj";
				} else if (off == 0x34) {
					c = "zh";
				}
			}
		}
		return c;
	}

	private static String vowel(int v, int style, boolean fin, boolean closed, boolean finNasal) {
		if (style == ST_BENGALI) {
			return switch (v) {
				case V_A -> "o";
				case V_AA -> "a";
				case V_I, V_II -> "i";
				case V_U, V_UU -> "u";
				case 0x0B -> "ri";
				case 0x0C -> "li";
				case V_AI -> "oi";
				case V_AU -> "ou";
				case 0x0D, 0x0E, V_E -> "e";
				default -> "o";
			};
		}
		return switch (v) {
			case V_A -> "a";
			case V_AA -> style == ST_SOUTH ? fin ? "a" : "aa" : closed && !fin ? "aa" : "a";
			case V_I -> "i";
			case V_II -> fin || finNasal ? "i" : "ee";
			case V_U -> "u";
			case V_UU -> fin ? "u" : "oo";
			case 0x0B -> "ri";
			case 0x0C -> "li";
			case 0x0D, 0x0E, V_E -> finNasal && style == ST_HINDI ? "ei" : "e";
			case V_AI -> "ai";
			case V_AU -> "au";
			default -> "o"; // 0x11..0x13
		};
	}

	// ---------------------------------------------------------------- Cyrillic

	/** а..я (0x0430..0x044F). */
	private static final String[] CYR = "a b v g d e zh z i y k l m n o p r s t u f kh ts ch sh shch  y  e yu ya".split(" ", -1);
	/** ѐ..џ (0x0450..0x045F). */
	private static final String[] CYR2 = "e yo dj g ye dz i yi j lj nj c k i w dz".split(" ");

	private static String cyrillic(String run, char lang) {
		int[] cps = run.codePoints().toArray();
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < cps.length; i++) {
			int cp = cps[i];
			int lo = Character.toLowerCase(cp);
			String r;
			if (lo >= 0x0430 && lo <= 0x044F) {
				r = CYR[lo - 0x0430];
				if (lang == 'u') {
					r = switch (lo) {
						case 'г' -> "h";
						case 'и' -> "y";
						case 'х' -> "kh";
						default -> r;
					};
				} else if (lang == 's') {
					r = switch (lo) {
						case 'х' -> "h";
						case 'ц' -> "c";
						case 'ж' -> "z";
						case 'ч' -> "c";
						case 'ш' -> "s";
						default -> r;
					};
				}
			} else if (lo >= 0x0450 && lo <= 0x045F) {
				r = CYR2[lo - 0x0450];
				if (lo == 0x0491) {
					r = "g";
				}
			} else {
				r = switch (lo) {
					case 0x0491 -> "g"; // ґ
					case 0x04D9 -> "a"; // ә
					case 0x0493 -> "gh"; // ғ
					case 0x049B -> "q"; // қ
					case 0x04A3 -> "ng"; // ң
					case 0x04E9 -> "o"; // ө
					case 0x04B1, 0x04AF -> "u"; // ұ ү
					case 0x04BB -> "h"; // һ
					case 0x0456 -> "i";
					default -> new String(Character.toChars(cp));
				};
			}
			if (cp == '\'' || cp == 0x2019) {
				r = ""; // Ukrainian apostrophe (м'ята): just a syllable break
			}
			sb.append(cased(r, Character.isUpperCase(cp), allCapsAt(cps, i)));
		}
		return sb.toString();
	}

	// ---------------------------------------------------------------- Greek

	private static String greek(String run) {
		String plain = Normalizer.normalize(run, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
		int[] cps = plain.codePoints().toArray();
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < cps.length; i++) {
			int cp = cps[i];
			int lo = Character.toLowerCase(cp);
			int nx = i + 1 < cps.length ? Character.toLowerCase(cps[i + 1]) : 0;
			boolean start = i == 0 || !Character.isLetter(cps[i - 1]);
			String r = null;
			int used = 1;
			// two-letter sounds
			if (lo == 'ο' && nx == 'υ') {
				r = "ou";
			} else if ((lo == 'α' || lo == 'ε') && nx == 'υ') {
				r = lo == 'α' ? "av" : "ev";
			} else if (lo == 'μ' && nx == 'π' && start) {
				r = "b";
			} else if (lo == 'ν' && nx == 'τ' && start) {
				r = "d";
			} else if (lo == 'γ' && nx == 'κ') {
				r = start ? "g" : "ng";
			} else if (lo == 'γ' && (nx == 'γ' || nx == 'χ' || nx == 'ξ')) {
				r = "n";
				used = 1;
			}
			if (r != null) {
				if (r.length() > 0 && used == 1 && !(lo == 'γ' && r.equals("n"))) {
					used = 2;
				}
				boolean upper = Character.isUpperCase(cp);
				sb.append(cased(r, upper, upper && i + 1 < cps.length && Character.isUpperCase(cps[i + 1])));
				i += used - 1;
				continue;
			}
			r = switch (lo) {
				case 'α' -> "a";
				case 'β' -> "v";
				case 'γ' -> "g";
				case 'δ' -> "d";
				case 'ε' -> "e";
				case 'ζ' -> "z";
				case 'η' -> "i";
				case 'θ' -> "th";
				case 'ι' -> "i";
				case 'κ' -> "k";
				case 'λ' -> "l";
				case 'μ' -> "m";
				case 'ν' -> "n";
				case 'ξ' -> "x";
				case 'ο' -> "o";
				case 'π' -> "p";
				case 'ρ' -> "r";
				case 'σ', 'ς', 'ϲ' -> "s";
				case 'τ' -> "t";
				case 'υ' -> "y";
				case 'φ' -> "f";
				case 'χ' -> "ch";
				case 'ψ' -> "ps";
				case 'ω' -> "o";
				case 0x037E -> "?"; // Greek question mark
				case 0x0387 -> ";";
				default -> new String(Character.toChars(cp));
			};
			sb.append(cased(r, Character.isUpperCase(cp), allCapsAt(cps, i)));
		}
		return sb.toString();
	}

	// ---------------------------------------------------------------- Arabic / Persian / Urdu

	private static final Map<String, String> ARABIC_WORDS = new HashMap<>();

	static {
		String[] w = {"الله", "Allah", "ہے", "hai", "ہیں", "hain", "میں", "mein", "نہیں", "nahin", "تم", "tum", "ہم", "hum", "کیا", "kya",
				"دل", "dil", "کے", "ke", "کی", "ki", "کا", "ka", "ہو", "ho", "یہ", "yeh", "وہ", "woh", "تو", "to", "ہوں", "hoon", "ہوں", "hoon",
				"یا", "ya", "يا", "ya", "و", "wa", "في", "fi", "على", "ala", "انا", "ana", "أنا", "ana", "انت", "enta",
				"أنت", "enta", "حبيبتي", "habibti", "عشق", "eshgh", "دوست", "doost", "دارم", "daram", "ما", "ma", "لا", "la", "كل", "kol",
				"ليه", "leh", "مش", "mesh", "اللي", "elli"};
		for (int i = 0; i < w.length; i += 2) {
			ARABIC_WORDS.putIfAbsent(w[i], w[i + 1]);
		}
	}

	private static String arabicLetter(int cp, char lang) {
		return switch (cp) {
			case 0x0628 -> "b";
			case 0x062A, 0x0679, 0x0637 -> "t";
			case 0x062B -> lang == 'a' ? "th" : "s";
			case 0x062C -> "j";
			case 0x062D -> "h";
			case 0x062E -> "kh";
			case 0x062F, 0x0688 -> "d";
			case 0x0630 -> lang == 'a' ? "dh" : "z";
			case 0x0631, 0x0691 -> "r";
			case 0x0632, 0x0638 -> "z";
			case 0x0633, 0x0635 -> "s";
			case 0x0634 -> "sh";
			case 0x0636 -> lang == 'a' ? "d" : "z";
			case 0x063A -> "gh";
			case 0x0641 -> "f";
			case 0x0642 -> lang == 'a' ? "q" : lang == 'p' ? "gh" : "q";
			case 0x0643, 0x06A9 -> "k";
			case 0x0644 -> "l";
			case 0x0645 -> "m";
			case 0x0646, 0x06BA -> "n";
			case 0x0647, 0x06C1, 0x06BE -> "h";
			case 0x067E -> "p";
			case 0x0686 -> "ch";
			case 0x0698 -> "zh";
			case 0x06AF -> "g";
			default -> null;
		};
	}

	private static String arabic(String run, char lang) {
		StringBuilder out = new StringBuilder();
		StringBuilder word = new StringBuilder();
		for (int i = 0; i < run.length(); ) {
			int cp = run.codePointAt(i);
			i += Character.charCount(cp);
			if (cp >= 0x0660 && cp <= 0x0669 || cp >= 0x06F0 && cp <= 0x06F9) {
				arabicWord(word, lang, out);
				out.append((char) ('0' + (cp & 0xF)));
			} else if (cp == 0x060C || cp == 0x061F || cp == 0x061B || cp == 0x06D4 || cp == 0x066B || cp == 0x066C) {
				arabicWord(word, lang, out);
				out.append(cp == 0x061F ? "?" : cp == 0x061B ? ";" : cp == 0x06D4 ? "." : ",");
			} else if (cp == 0x0640) {
				// tatweel: decoration only
			} else {
				word.appendCodePoint(cp);
			}
		}
		arabicWord(word, lang, out);
		return out.toString();
	}

	private static void arabicWord(StringBuilder word, char lang, StringBuilder out) {
		if (word.length() == 0) {
			return;
		}
		String w = Normalizer.normalize(word.toString(), Normalizer.Form.NFKC);
		word.setLength(0);
		String bare = w.replaceAll("[ً-ْٰ]", "");
		String known = ARABIC_WORDS.get(bare);
		if (known != null && !(lang == 'a' && bare.equals("تو"))) {
			out.append(known);
			return;
		}
		boolean vocalized = !bare.equals(w);
		String prefix = "";
		if (lang == 'a' && bare.startsWith("ال") && bare.length() > 3) {
			prefix = "al-";
			int cut = w.indexOf('ل') + 1;
			w = w.substring(cut);
		}
		// tokens: consonants (C) and long-vowel letters (V)
		List<String> tok = new ArrayList<>();
		List<Character> type = new ArrayList<>();
		int[] cps = w.codePoints().toArray();
		for (int i = 0; i < cps.length; i++) {
			int cp = cps[i];
			int nx = i + 1 < cps.length ? cps[i + 1] : 0;
			boolean first = tok.isEmpty();
			boolean lastLetter = true;
			for (int k = i + 1; k < cps.length; k++) {
				if (!(cps[k] >= 0x064B && cps[k] <= 0x0652 || cps[k] == 0x0670)) {
					lastLetter = false;
					break;
				}
			}
			String c = arabicLetter(cp, lang);
			if (cp == 0x06BE && !tok.isEmpty() && type.get(type.size() - 1) == 'C') {
				tok.set(tok.size() - 1, tok.get(tok.size() - 1) + "h"); // Urdu do-chashmi he: aspiration (bh, kh, ph)
				continue;
			}
			if ((cp == 0x0647 || cp == 0x06C1) && lastLetter && !first) {
				tok.add(lang == 'p' ? "e" : lang == 'u' ? "a" : "h");
				type.add(lang == 'a' ? 'C' : 'V');
				continue;
			}
			if (c != null) {
				tok.add(c);
				type.add('C');
				continue;
			}
			switch (cp) {
				case 0x0627, 0x0622, 0x0623, 0x0671 -> { // alif
					tok.add(cp == 0x0623 && first ? "a" : "a");
					type.add('V');
				}
				case 0x0625 -> {
					tok.add("i");
					type.add('V');
				}
				case 0x0624 -> {
					tok.add("u");
					type.add('V');
				}
				case 0x0626 -> {
					tok.add("i");
					type.add('V');
				}
				case 0x0629, 0x06C3 -> {
					tok.add("a");
					type.add('V');
				}
				case 0x0649 -> {
					tok.add(lang == 'a' ? "a" : "i");
					type.add('V');
				}
				case 0x06D2, 0x06D3 -> {
					tok.add("e");
					type.add('V');
				}
				case 0x0639 -> { // ain
					boolean vowelNext = nx == 0x0627 || nx == 0x0648 || nx == 0x064A || nx == 0x06CC || vocalized;
					tok.add(vowelNext && !first ? "" : "a");
					type.add('V');
				}
				case 0x0621 -> {
					// hamza on its own: a glottal stop, not written
				}
				case 0x0648 -> { // waw
					if (lang == 'p' && nx == 0x0627 && !tok.isEmpty() && tok.get(tok.size() - 1).equals("kh")) {
						continue; // Persian خوا = khaa (silent waw)
					}
					boolean prevVowel = !tok.isEmpty() && type.get(type.size() - 1) == 'V';
					boolean nextVowel = nx == 0x0627 || nx == 0x064A || nx == 0x06CC || nx == 0x064E || nx == 0x0650;
					if (first || prevVowel && !tok.get(tok.size() - 1).isEmpty() || nextVowel) {
						tok.add(lang == 'a' ? "w" : "v");
						type.add('C');
					} else {
						tok.add(lastLetter && lang != 'a' ? "o" : "u");
						type.add('V');
					}
				}
				case 0x064A, 0x06CC -> { // ya
					boolean prevVowel = !tok.isEmpty() && type.get(type.size() - 1) == 'V';
					boolean nextVowel = nx == 0x0627 || nx == 0x0648 || nx == 0x064E || nx == 0x064F;
					boolean afterConsonant = !tok.isEmpty() && type.get(type.size() - 1) == 'C';
					if (lang == 'u' && afterConsonant && nx == 0x0627) {
						tok.add("iy"); // Urdu پیار piyar, دیاں diyan
						type.add('V');
					} else if (first || prevVowel && !tok.get(tok.size() - 1).isEmpty() || nextVowel) {
						tok.add("y");
						type.add('C');
					} else {
						tok.add("i");
						type.add('V');
					}
				}
				case 0x064E -> addVowel(tok, type, "a");
				case 0x064F -> addVowel(tok, type, "u");
				case 0x0650 -> addVowel(tok, type, "i");
				case 0x064B -> addVowel(tok, type, "an");
				case 0x064C -> addVowel(tok, type, "un");
				case 0x064D -> addVowel(tok, type, "in");
				case 0x0670 -> addVowel(tok, type, "a");
				case 0x0651 -> { // shadda: the consonant twice
					if (!tok.isEmpty() && type.get(type.size() - 1) == 'C') {
						String t = tok.get(tok.size() - 1);
						tok.set(tok.size() - 1, t.charAt(0) + t);
					}
				}
				default -> {
					if (Character.getType(cp) != Character.NON_SPACING_MARK) {
						tok.add(new String(Character.toChars(cp)));
						type.add('V');
					}
				}
			}
		}
		StringBuilder sb = new StringBuilder(prefix);
		for (int i = 0; i < tok.size(); i++) {
			String t = tok.get(i);
			// vocalized: a long-vowel letter right after the same short vowel only lengthens it
			if (vocalized && type.get(i) == 'V' && i > 0 && type.get(i - 1) == 'v') {
				String p = tok.get(i - 1);
				if (p.equals(t) || p.equals("a") && t.equals("a") || p.equals("u") && t.equals("u") || p.equals("i") && t.equals("i")) {
					continue;
				}
			}
			sb.append(t);
			// unvocalized: two consonants at the start of a word get an "a" between them (qlb -> qalb, hbibi -> habibi)
			if (!vocalized && i == 0 && type.get(0) == 'C' && tok.size() > 1 && type.get(1) == 'C') {
				sb.append(lang == 'p' ? "e" : "a");
			} else if (!vocalized && i == 0 && type.get(0) == 'C' && tok.size() == 1) {
				sb.append("a");
			}
		}
		out.append(sb);
	}

	private static void addVowel(List<String> tok, List<Character> type, String v) {
		tok.add(v);
		type.add('v');
	}

	// ---------------------------------------------------------------- Hebrew

	private static String hebrew(String run) {
		StringBuilder out = new StringBuilder();
		int start = 0;
		for (int i = 0; i <= run.length(); i++) {
			char c = i < run.length() ? run.charAt(i) : ' ';
			boolean part = c >= 0x05B0 && c <= 0x05EA || c == 0x05F0 || c == 0x05F1 || c == 0x05F2 || c == 0x05F3 || c == '\'' || c == 0x2019
					|| c == 0x05C1 || c == 0x05C2 || c == 0x05C7;
			if (!part) {
				out.append(hebrewWord(run.substring(start, i)));
				if (i < run.length()) {
					out.append(c == 0x05BE ? '-' : c == 0x05F4 ? '"' : c);
				}
				start = i + 1;
			}
		}
		return out.toString();
	}

	private static String hebrewWord(String w) {
		if (w.isEmpty()) {
			return "";
		}
		boolean pointed = w.chars().anyMatch(ch -> ch >= 0x05B0 && ch <= 0x05BB);
		List<int[]> letters = new ArrayList<>(); // {letter, vowelPoint, dagesh, shinDot}
		for (int i = 0; i < w.length(); i++) {
			char c = w.charAt(i);
			if (c >= 0x05D0 && c <= 0x05EA || c >= 0x05F0 && c <= 0x05F2) {
				letters.add(new int[] {c, 0, 0, 0});
			} else if (!letters.isEmpty()) {
				int[] l = letters.get(letters.size() - 1);
				if (c == 0x05BC) {
					l[2] = 1;
				} else if (c == 0x05C1) {
					l[3] = 1;
				} else if (c == 0x05C2) {
					l[3] = 2;
				} else if (c >= 0x05B0 && c <= 0x05BB || c == 0x05C7) {
					l[1] = c;
				} else if (c == 0x05F3 || c == '\'' || c == 0x2019) {
					l[3] = 3; // geresh: ג' = j, ז' = zh, צ' = ch
				}
			}
		}
		int n = letters.size();
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < n; i++) {
			int[] l = letters.get(i);
			int c = l[0];
			boolean first = i == 0;
			boolean lastL = i == n - 1;
			int nx = lastL ? 0 : letters.get(i + 1)[0];
			boolean nextIsVowelLetter = nx == 'ו' || nx == 'י' || nx == 'א' || nx == 'ע';
			String r;
			if (pointed) {
				r = switch (c) {
					case 'ב' -> l[2] == 1 ? "b" : "v";
					case 'כ', 'ך' -> l[2] == 1 ? "k" : "ch";
					case 'פ', 'ף' -> l[2] == 1 ? "p" : "f";
					case 'ו' -> l[1] == 0x05B9 ? "o" : l[2] == 1 && l[1] == 0 ? "u" : "v";
					case 'י' -> l[1] == 0 && i > 0 && (letters.get(i - 1)[1] == 0x05B4 || letters.get(i - 1)[1] == 0x05B5) ? "" : "y";
					case 'ש' -> l[3] == 2 ? "s" : "sh";
					case 'ה' -> lastL && l[1] == 0 ? "" : "h";
					default -> hebrewConsonant(c, l[3]);
				};
				if (c == 'ו' && l[1] == 0x05B9) {
					sb.append(r);
					continue;
				}
				sb.append(r);
				int p = l[1];
				sb.append(switch (p) {
					case 0x05B0 -> first && n > 1 ? "e" : "";
					case 0x05B1, 0x05B5, 0x05B6 -> "e";
					case 0x05B2, 0x05B7, 0x05B8 -> "a";
					case 0x05B3, 0x05B9, 0x05BA, 0x05C7 -> "o";
					case 0x05B4 -> "i";
					case 0x05BB -> "u";
					default -> "";
				});
				continue;
			}
			r = switch (c) {
				case 'א', 'ע' -> first && !nextIsVowelLetter ? "a" : lastL || nextIsVowelLetter ? "" : "a";
				case 'ב' -> first ? "b" : "v";
				case 'כ' -> first ? "k" : "ch";
				case 'ך' -> "ch";
				case 'פ' -> first ? "p" : "f";
				case 'ף' -> "f";
				case 'ו' -> first || nx == 'ו' ? "v" : i > 0 && letters.get(i - 1)[0] == 'ו' ? "" : "o";
				case 'י' -> first || nextIsVowelLetter ? "y" : i > 0 && letters.get(i - 1)[0] == 'י' ? "" : "i";
				case 'ה' -> lastL && !first ? "a" : "h";
				case 'ש' -> "sh";
				default -> hebrewConsonant(c, l[3]);
			};
			sb.append(r);
			// two consonants at the start: an "a" between (shlm -> shalom-ish)
			boolean consonant = c != 'א' && c != 'ע' && c != 'ו' && c != 'י' && c != 'ה';
			boolean nextConsonant = nx != 0 && nx != 'א' && nx != 'ע' && nx != 'ו' && nx != 'י' && !(nx == 'ה' && i + 1 == n - 1);
			if (first && consonant && nextConsonant) {
				sb.append('a');
			}
		}
		return sb.toString();
	}

	private static String hebrewConsonant(int c, int mark) {
		return switch (c) {
			case 'ג' -> mark == 3 ? "j" : "g";
			case 'ד' -> "d";
			case 'ה' -> "h";
			case 'ז' -> mark == 3 ? "zh" : "z";
			case 'ח' -> "ch";
			case 'ט', 'ת' -> "t";
			case 'ל' -> "l";
			case 'מ', 'ם' -> "m";
			case 'נ', 'ן' -> "n";
			case 'ס' -> "s";
			case 'צ', 'ץ' -> mark == 3 ? "ch" : "ts";
			case 'ק' -> "k";
			case 'ר' -> "r";
			case 0x05F0 -> "v";
			case 0x05F1 -> "oy";
			case 0x05F2 -> "ey";
			case 'א', 'ע' -> "";
			default -> "";
		};
	}

	// ---------------------------------------------------------------- Korean

	private static final String[] KO_INIT = "g kk n d tt r m b pp s ss - j jj ch k t p h".split(" ");
	private static final String[] KO_VOW = "a ae ya yae eo e yeo ye o wa wae oe yo u wo we wi yu eu ui i".split(" ");
	/** Final consonant as it sounds at the end of a syllable ("-" = none). */
	private static final String[] KO_FIN = "- k k k n n n t l k m l l l p l m p p t t ng t t k t p t".split(" ");
	/** Before a vowel (liaison): what stays / what moves to the next syllable. */
	private static final String[] KO_STAY = "- - - k - n - - - l l l l l l - - - p - - ng - - - - - -".split(" ");
	private static final String[] KO_MOVE = "- g kk s n j n d r g m b s t p r m b s s ss - j ch k t p -".split(" ");

	private static String hangul(String run) {
		run = Normalizer.normalize(run, Normalizer.Form.NFC);
		StringBuilder sb = new StringBuilder();
		int n = run.length();
		for (int i = 0; i < n; i++) {
			char c = run.charAt(i);
			if (c < 0xAC00 || c > 0xD7A3) {
				sb.append(c >= 0x3130 && c <= 0x318F ? "" : String.valueOf(c)); // lone jamo (ㅋㅋ) are not words
				continue;
			}
			int s = c - 0xAC00;
			int ini = s / 588, vow = (s % 588) / 28, fin = s % 28;
			// this syllable's initial may have been changed by the one before
			String init = KO_INIT[ini];
			if (i > 0 && run.charAt(i - 1) >= 0xAC00 && run.charAt(i - 1) <= 0xD7A3) {
				int pf = (run.charAt(i - 1) - 0xAC00) % 28;
				init = initialAfter(pf, ini, vow);
			}
			sb.append(init.equals("-") ? "" : init).append(KO_VOW[vow]);
			if (fin == 0) {
				continue;
			}
			boolean nextSyl = i + 1 < n && run.charAt(i + 1) >= 0xAC00 && run.charAt(i + 1) <= 0xD7A3;
			int nIni = nextSyl ? (run.charAt(i + 1) - 0xAC00) / 588 : -1;
			sb.append(finalBefore(fin, nIni));
		}
		return sb.toString();
	}

	/** Final consonant sound given the next syllable's initial (-1 = word end). */
	private static String finalBefore(int fin, int nIni) {
		String f = KO_FIN[fin];
		if (nIni == 11) {
			String stay = KO_STAY[fin];
			return stay.equals("-") ? "" : stay;
		}
		if (nIni < 0) {
			return f;
		}
		// ㅎ (and ㄶ ㅀ) + g/d/j: aspiration, the h disappears into the next consonant
		if ((fin == 27 || fin == 6 || fin == 15) && (nIni == 0 || nIni == 3 || nIni == 12 || nIni == 9)) {
			return fin == 6 ? "n" : fin == 15 ? "l" : "";
		}
		// k/t/p + h: aspiration
		if (nIni == 18 && (f.equals("k") || f.equals("t") || f.equals("p")) && fin != 27) {
			return "";
		}
		boolean nasalNext = nIni == 2 || nIni == 6;
		if (nasalNext || nIni == 5 && !f.equals("l") && !f.equals("n")) {
			switch (f) {
				case "k" -> {
					return "ng";
				}
				case "t" -> {
					return "n";
				}
				case "p" -> {
					return "m";
				}
				default -> {
				}
			}
		}
		if (nIni == 5 && f.equals("n")) {
			return "l";
		}
		return f;
	}

	/** This syllable's initial given the previous syllable's final. */
	private static String initialAfter(int pf, int ini, int vow) {
		String init = KO_INIT[ini];
		if (pf == 0) {
			return init;
		}
		String pfs = KO_FIN[pf];
		if (ini == 11) { // ㅇ: the final moves over
			if (vow == 20 && pf == 25) {
				return "ch"; // 같이 gachi
			}
			if (vow == 20 && pf == 7) {
				return "j"; // 굳이 guji
			}
			String mv = KO_MOVE[pf];
			return mv.equals("-") ? "" : mv;
		}
		if ((pf == 27 || pf == 6 || pf == 15) && (ini == 0 || ini == 3 || ini == 12)) {
			return ini == 0 ? "k" : ini == 3 ? "t" : "ch";
		}
		if (pf == 27 && ini == 9) {
			return "ss";
		}
		if (ini == 18 && pf != 27 && (pfs.equals("k") || pfs.equals("t") || pfs.equals("p"))) {
			return pfs + "h"; // 축하 chukha: k + h = kh
		}
		if (ini == 18 && pf == 27) {
			return "h";
		}
		if (ini == 5) { // ㄹ
			if (pfs.equals("l") || pfs.equals("n") && pf != 0) {
				return "l";
			}
			return "n"; // 종로 jongno, 독립 dongnip
		}
		if (ini == 2 && pfs.equals("l")) {
			return "l"; // 설날 seollal
		}
		return init;
	}

	// ---------------------------------------------------------------- Japanese kana

	/** Hiragana 0x3041..0x3096 (katakana maps onto it). "*" = small tsu. */
	private static final String[] KANA = ("a a i i u u e e o o ka ga ki gi ku gu ke ge ko go sa za shi ji su zu se ze so zo ta da chi ji * tsu zu "
			+ "te de to do na ni nu ne no ha ba pa hi bi pi fu bu pu he be pe ho bo po ma mi mu me mo ya ya yu yu yo yo ra ri ru re ro wa wa "
			+ "i e o n vu ka ke").split(" ");

	private static String kana(String run) {
		StringBuilder sb = new StringBuilder();
		boolean gem = false;
		int prevType = 0; // 1 hiragana, 2 katakana
		String prev = "";
		for (int i = 0; i < run.length(); i++) {
			char c = run.charAt(i);
			int type = c >= 0x30A0 ? 2 : 1;
			char h = c >= 0x30A1 && c <= 0x30F6 ? (char) (c - 0x60) : c;
			if (c == 0x30FC) { // ー long vowel
				char last = sb.length() > 0 ? sb.charAt(sb.length() - 1) : 0;
				if ("aiueo".indexOf(last) >= 0) {
					sb.append(last);
				}
				continue;
			}
			if (c == 0x309D || c == 0x30FD) { // ゝ ヽ repeat
				sb.append(prev);
				continue;
			}
			if (h < 0x3041 || h > 0x3096) {
				sb.append(c);
				continue;
			}
			String r = KANA[h - 0x3041];
			if (prevType != 0 && type != prevType && sb.length() > 0 && Character.isLetter(sb.charAt(sb.length() - 1))) {
				sb.append(' '); // katakana words (loanwords) stand apart from the hiragana around them
			}
			prevType = type;
			if (r.equals("*")) {
				gem = true;
				continue;
			}
			boolean smallY = h == 0x3083 || h == 0x3085 || h == 0x3087;
			boolean smallV = h == 0x3041 || h == 0x3043 || h == 0x3045 || h == 0x3047 || h == 0x3049;
			if (smallY && prev.length() >= 2 && prev.endsWith("i")) {
				// きゃ kya, しゃ sha, ちゃ cha, じゃ ja
				sb.setLength(sb.length() - 1);
				String stem = prev.substring(0, prev.length() - 1);
				if (!(stem.equals("sh") || stem.equals("ch") || stem.equals("j"))) {
					sb.append('y');
				}
				sb.append(r.charAt(1));
				prev = stem + r.charAt(1);
				continue;
			}
			if (smallV && !prev.isEmpty() && !prev.equals("n")) {
				// ファ fa, ティ ti, ウィ wi, シェ she, ヴァ va
				sb.setLength(sb.length() - 1);
				if (prev.equals("u")) {
					sb.append('w');
				} else if ((prev.equals("te") || prev.equals("de")) && r.equals("i")) {
					// ti, di: the e goes
				} else if (prev.equals("to") || prev.equals("do")) {
					// tu, du
				}
				sb.append(r);
				prev = r;
				continue;
			}
			// particle は / へ at the end of a word chunk: wa / e
			if (type == 1 && (h == 0x306F || h == 0x3078) && i > 0 && i + 1 < run.length() + 1) {
				char nx = i + 1 < run.length() ? run.charAt(i + 1) : ' ';
				if (nx == ' ' || nx == 0x3000 || nx == 0x3001 || nx == 0x3002) {
					r = h == 0x306F ? " wa" : " e";
				}
			}
			if (gem) {
				sb.append(r.startsWith("ch") ? "t" : String.valueOf(r.charAt(0)));
				gem = false;
			}
			sb.append(r);
			prev = r;
		}
		return sb.toString();
	}

	// ---------------------------------------------------------------- Chinese

	private static volatile String[] pinyinSyllables;
	private static volatile short[] pinyinIndex;
	private static final int HAN_FIRST = 0x4E00;
	private static final Map<String, String> HAN_WORDS = new HashMap<>();

	static {
		String[] w = {"长大", "zhang da", "長大", "zhang da", "成长", "cheng zhang", "成長", "cheng zhang", "睡觉", "shui jiao", "睡覺", "shui jiao",
				"音乐", "yin yue", "音樂", "yin yue", "还给", "huan gei", "還給", "huan gei", "重新", "chong xin", "重来", "chong lai",
				"重來", "chong lai", "银行", "yin hang", "銀行", "yin hang", "了解", "liao jie", "瞭解", "liao jie", "不了", "bu liao",
				"得到", "de dao", "觉得", "jue de", "覺得", "jue de", "一行", "yi hang", "长发", "chang fa", "头发", "tou fa", "頭髮", "tou fa"};
		for (int i = 0; i < w.length; i += 2) {
			HAN_WORDS.put(w[i], w[i + 1]);
		}
	}

	private static void loadPinyin() {
		if (pinyinIndex != null) {
			return;
		}
		synchronized (Romanizer.class) {
			if (pinyinIndex != null) {
				return;
			}
			String[] syl = new String[0];
			short[] idx = new short[0];
			try (InputStream in = Romanizer.class.getResourceAsStream("/assets/velo-client/lyrics/pinyin.bin")) {
				if (in != null) {
					DataInputStream d = new DataInputStream(in);
					int count = d.readUnsignedShort();
					byte[] names = new byte[d.readUnsignedShort()];
					d.readFully(names);
					syl = new String(names, StandardCharsets.US_ASCII).split("\n");
					if (syl.length != count) {
						throw new IllegalStateException("pinyin table");
					}
					idx = new short[0x9FFF - HAN_FIRST + 1];
					for (int i = 0; i < idx.length; i++) {
						idx[i] = d.readShort();
					}
				}
			} catch (Exception e) {
				syl = new String[0];
				idx = new short[0];
			}
			pinyinSyllables = syl;
			pinyinIndex = idx;
		}
	}

	private static String pinyin(int cp) {
		loadPinyin();
		int at = cp - HAN_FIRST;
		if (at < 0 || at >= pinyinIndex.length) {
			return null;
		}
		int v = pinyinIndex[at] & 0xFFFF;
		return v == 0 ? null : pinyinSyllables[v - 1];
	}

	private static String han(String run) {
		StringBuilder sb = new StringBuilder();
		String prev = "";
		for (int i = 0; i < run.length(); i++) {
			char c = run.charAt(i);
			String r;
			if (i + 1 < run.length() && HAN_WORDS.containsKey(run.substring(i, i + 2))) {
				r = HAN_WORDS.get(run.substring(i, i + 2));
				i++;
			} else if (c == 0x3005) {
				r = prev; // 々 repeats
			} else if (c == 0x3007) {
				r = "ling";
			} else {
				r = pinyin(c);
				if (r == null) {
					r = String.valueOf(c);
				}
			}
			if (sb.length() > 0) {
				sb.append(' ');
			}
			sb.append(r);
			prev = r;
		}
		return sb.toString();
	}
}
