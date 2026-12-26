package net.veloclient.velo.client.report;

import java.util.regex.Pattern;

/**
 * Takes everything private out of the text Velo adds to a bug report by itself: tokens, keys, passwords, chat commands,
 * IP addresses, coordinates, user names in paths. All of that text goes through {@link #clean}. No game classes here:
 * tools/report/ReportScrubberCheck.java runs it alone.
 */
public final class ReportScrubber {

	private record Rule(Pattern pattern, String with) {
	}

	private static final String SECRET = "(?:access|refresh|auth|bearer|session|client|id)?[_ -]?(?:token|secret|password|passwd|pwd|passphrase)"
			+ "|api[_ -]?key|private[_ -]?key|session[_ -]?id|authorization|cookie|credentials?";
	private static final String NUMBER = "-?\\d+(?:\\.\\d+)?";
	private static final String BYTE = "(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)";

	// in this order: the narrow ones first
	private static final Rule[] RULES = {
			rule("§.", ""),
			// links: only the host stays (paths and queries carry webhook tokens and keys)
			rule("(?i)\\b(https?|wss?)://(?:[^/\\s@]*@)?([^/\\s\"'<>?#]+)[^\\s\"'<>]*", "$1://$2/..."),
			rule("\\beyJ[\\w-]+(?:\\.[\\w-]*)*", "[removed]"),
			rule("(?i)\\b(?:authorization\\s*[:=]\\s*)?(?:bearer|basic)\\s+[\\w.~+/=-]{8,}", "[removed]"),
			rule("(?i)(--?(?:accessToken|uuid|xuid|clientId))[ =]\\S+", "$1 [removed]"),
			rule("(?i)(?<![a-z])(" + SECRET + ")([\"']?\\s*[:=]\\s*)(?:\"[^\"]*\"|'[^']*'|[^\\s,;}\\]]+)", "$1$2[removed]"),
			rule("\\b(?:sk|pk|rk|ghp|gho|ghs|xox[a-z]|glpat|perm)[-_:][\\w.-]{12,}", "[removed]"),
			rule("(?i)\\b[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}\\b", "[id]"),
			rule("(?i)\\b(?=[0-9a-f]*\\d)[0-9a-f]{24,}\\b", "[id]"),
			rule("(?<![\\w-])(?=[\\w-]*\\d)(?=[\\w-]*[a-z])(?=[\\w-]*[A-Z])[\\w-]{32,}(?![\\w-])", "[removed]"),
			// not java.base@21.0.4 in a stack trace
			rule("[\\w.+-]+@(?:[\\w-]+\\.)+[A-Za-z]{2,}\\b", "[mail]"),
			// user names with spaces only count up to the next slash
			rule("(?i)(/home/|/Users/|\\b[a-z]:[\\\\/]+Users[\\\\/]+)(?:[^/\\\\\\r\\n\"':;<>|]+(?=[/\\\\])|[^/\\\\\\s\"':;<>|]+)", "$1[user]"),
			rule("(?i)(?<![\\w./\\\\<>\\]-])/(?:login|l|register|reg|changepassword|changepw|msg|tell|w|whisper|r|reply|pm|dm|m|t|mail|party|p|g|gc|ac|say|me"
					+ "|2fa|pin|tp|teleport|home|sethome|warp)(?:[ \\t]+[^\\r\\n]*)?(?=\\s|$)", "/[command]"),
			rule("(?<![\\w.])(?:" + BYTE + "\\.){3}" + BYTE + "(?::\\d{1,5})?(?!\\w|\\.\\d)", "[ip]"),
			rule("(?i)(?<![\\w:.])(?:[0-9a-f]{0,4}:){3,7}[0-9a-f]{1,4}(?![\\w:])", "[ip]"),
			rule("(?i)(?<![\\w:.])(?:[0-9a-f]{1,4})?::[0-9a-f]{1,4}(?![\\w:])", "[ip]"),
			rule("(?i)\\b([xyz])(\\s*[=:]\\s*)" + NUMBER, "$1$2?"),
			rule("[\\[(]\\s*" + NUMBER + "\\s*,\\s*" + NUMBER + "\\s*,\\s*" + NUMBER + "\\s*[\\])]", "[position]"),
			rule("(?<![\\w.])-?\\d+\\.\\d+[, ]+-?\\d+\\.\\d+[, ]+-?\\d+\\.\\d+(?![\\w.])", "[position]"),
	};

	private static final String HOME = System.getProperty("user.home", "");

	private ReportScrubber() {
	}

	private static Rule rule(String regex, String with) {
		return new Rule(Pattern.compile(regex), with);
	}

	public static String clean(String s) {
		if (s == null || s.isEmpty()) {
			return "";
		}
		if (HOME.length() > 3) {
			s = s.replace(HOME, "~");
		}
		for (Rule rule : RULES) {
			s = rule.pattern.matcher(s).replaceAll(rule.with);
		}
		return s;
	}

	/** One line of at most {@code max} characters, cleaned. */
	public static String line(String s, int max) {
		if (s == null) {
			return "";
		}
		// cleaned before the real cut: half a token isn't recognised
		String one = clean(s.length() > 4000 ? s.substring(0, 4000) : s).replaceAll("\\s+", " ").strip();
		return one.length() > max ? one.substring(0, max) + "..." : one;
	}
}
