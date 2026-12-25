package net.veloclient.bot;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The YouTrack projects' field schemes (article VELO-A-1, 2026-12-10). The code speaks the old VELO scheme everywhere
 * (State New/Confirmed/Testing/Fixed/Won't Fix..., Type Bug/Crash/..., Subsystem, Source In-Game/Crash Telemetry...);
 * this class translates at the edge:
 * <ul>
 * <li>BUG (bugs and crashes): State Open/In Progress/Testing Pending/Failed Testing/Resolved/Needs Info/Duplicate/Not an
 * issue, Type Launcher/Game/Website/Visual/Crash/Performance/Cosmetics &amp; Store/Updates, Source Manual/Launcher/In
 * Game/Crash Report/Discord/Tester Menu, Platform Windows/MacOS/Linux, Minecraft Version (text), Velo Version (build)</li>
 * <li>IDEA (suggestions): State Open/Confirmed/In Progress/Testing Pending/Paused/Denied/Implemented/Already Implemented/Duplicate/Not a Suggestion,
 * its only fields are State, Type, SuggestionType (region) and SuggestionSource</li>
 * <li>VELO (the old project, issues created before the switch): unchanged</li>
 * </ul>
 * Kept identical in server/ (net.veloclient.server.YouTrackSchema).
 */
final class YouTrackSchema {

	private YouTrackSchema() {
	}

	/** "BUG-12" -> "BUG". */
	static String projectOf(String idReadable) {
		int dash = idReadable == null ? -1 : idReadable.lastIndexOf('-');
		return dash <= 0 ? "" : idReadable.substring(0, dash).toUpperCase(Locale.ROOT);
	}

	private static final Map<String, String> BUG_STATE = Map.of("New", "Open", "Confirmed", "Open", "In Progress", "In Progress",
			"Testing", "Testing Pending", "Fixed", "Resolved", "Verified", "Resolved", "Needs Info", "Needs Info", "Can't Reproduce", "Needs Info",
			"Duplicate", "Duplicate", "Won't Fix", "Not an issue");
	private static final Map<String, String> BUG_STATE_BACK = Map.of("Open", "New", "In Progress", "In Progress", "Testing Pending", "Testing",
			"Failed Testing", "In Progress", "Resolved", "Fixed", "Needs Info", "Needs Info", "Duplicate", "Duplicate", "Not an issue", "Won't Fix");
	private static final Map<String, String> IDEA_STATE = Map.of("New", "Open", "Confirmed", "Confirmed", "In Progress", "In Progress",
			"Testing", "Testing Pending", "Fixed", "Implemented", "Verified", "Implemented", "Needs Info", "Open", "Can't Reproduce", "Denied",
			"Duplicate", "Duplicate", "Won't Fix", "Denied");
	private static final Map<String, String> IDEA_STATE_BACK = Map.of("Open", "New", "Confirmed", "Confirmed", "In Progress", "In Progress", "Testing Pending", "Testing", "Paused", "Confirmed",
			"Denied", "Won't Fix", "Implemented", "Fixed", "Already Implemented", "Duplicate", "Duplicate", "Duplicate", "Not a Suggestion", "Won't Fix");

	/** A Velo-scheme state as the project names it. */
	static String stateTo(String project, String state) {
		if (state == null) {
			return null;
		}
		return switch (project) {
			case "BUG" -> BUG_STATE.getOrDefault(state, state);
			case "IDEA" -> IDEA_STATE.getOrDefault(state, state);
			default -> state;
		};
	}

	/** The project's state in the Velo scheme (what the rest of the code compares against). */
	static String stateFrom(String project, String state) {
		if (state == null) {
			return null;
		}
		return switch (project) {
			case "BUG" -> BUG_STATE_BACK.getOrDefault(state, state);
			case "IDEA" -> IDEA_STATE_BACK.getOrDefault(state, state);
			default -> state;
		};
	}

	/** A BUG Type in the Velo scheme (testers' open-issue list). */
	static String typeFrom(String project, String type) {
		if (!"BUG".equals(project) || type == null) {
			return type;
		}
		return switch (type) {
			case "Crash", "Performance" -> type;
			case "Visual" -> "Visual / UI";
			default -> "Bug";
		};
	}

	/** "1.6.3" -> "Release 1.6.3", "1.6.3.8" -> "Test 1.6.3.8", anything else (a bare Minecraft version...) -> null. */
	static String veloVersion(String build) {
		if (build == null) {
			return null;
		}
		java.util.regex.Matcher m = java.util.regex.Pattern.compile("^v?(\\d+)\\.(\\d+)\\.(\\d+)(\\.\\d+)?").matcher(build.trim());
		if (!m.find() || Integer.parseInt(m.group(2)) >= 20) {
			return null;
		}
		String v = m.group(1) + "." + m.group(2) + "." + m.group(3);
		return m.group(4) == null ? "Release " + v : "Test " + v + m.group(4);
	}

	/**
	 * Velo-scheme fields as the project wants them. Fields the project doesn't have are dropped (a BUG issue has no
	 * Subsystem), values are renamed, and the field types follow the project (BUG's Type/Platform/Source are state fields).
	 */
	static List<JsonObject> fieldsTo(String project, List<JsonObject> fields) {
		if (!"BUG".equals(project) && !"IDEA".equals(project)) {
			return fields;
		}
		Map<String, String> v = new HashMap<>();
		for (JsonObject f : fields) {
			v.put(f.get("name").getAsString(), valueOf(f));
		}
		List<JsonObject> out = new ArrayList<>();
		if ("IDEA".equals(project)) {
			for (JsonObject f : fields) {
				String name = f.get("name").getAsString();
				switch (name) {
					case "State" -> out.add(v.get(name) == null ? f : state("State", IDEA_STATE.getOrDefault(v.get(name), v.get(name))));
					case "Type" -> out.add(f);
					default -> {
						// the rest isn't a field of IDEA
					}
				}
			}
			String area = v.get("Subsystem");
			if (v.containsKey("Subsystem") || v.containsKey("Type")) {
				out.add(state("SuggestionType", area == null ? "Game" : switch (area) {
					case "Launcher", "Installer & Updates" -> "Launcher";
					case "HUD & Modules", "Clips & Rewind" -> "HUD / Module";
					case "Website", "Store" -> "Website";
					case "Title Screen", "Cosmetics" -> "Visual";
					default -> "Game";
				}));
			}
			if (v.containsKey("Source")) {
				String source = v.get("Source");
				out.add(state("SuggestionSource", source == null ? "Manual" : switch (source) {
					case "In-Game" -> "In Game";
					case "Launcher", "Discord" -> source;
					default -> "Manual";
				}));
			}
			return out;
		}
		String reporter = v.get("Tester");
		if (reporter != null && v.get("Player") == null) {
			JsonObject player = new JsonObject();
			player.addProperty("name", "Player");
			player.addProperty("$type", "SimpleIssueCustomField");
			player.addProperty("value", reporter);
			out.add(player);
		}
		for (JsonObject f : fields) {
			String name = f.get("name").getAsString();
			String value = v.get(name);
			switch (name) {
				case "State" -> out.add(state("State", value == null ? null : BUG_STATE.getOrDefault(value, value)));
				case "Priority", "Assignee", "Velo Report", "Player", "Occurrences" -> out.add(f);
				case "Platform" -> out.add(state("Platform", "macOS".equals(value) ? "MacOS" : value));
				case "Source" -> out.add(state("Source", value == null ? null : switch (value) {
					case "In-Game" -> "In Game";
					case "Crash Telemetry" -> "Crash Report";
					case "Tester Window", "Test Plan" -> "Tester Menu";
					case "Launcher", "Discord" -> value;
					default -> "Manual";
				}));
				case "Minecraft" -> {
					JsonObject t = new JsonObject();
					t.addProperty("name", "Minecraft Version");
					t.addProperty("$type", "TextIssueCustomField");
					if (value != null) {
						JsonObject text = new JsonObject();
						text.addProperty("text", value);
						t.add("value", text);
					}
					out.add(t);
				}
				case "Velo Build" -> {
					String version = veloVersion(value);
					if (version != null) {
						JsonObject b = new JsonObject();
						b.addProperty("name", "Velo Version");
						b.addProperty("$type", "SingleBuildIssueCustomField");
						JsonObject n = new JsonObject();
						n.addProperty("name", version);
						b.add("value", n);
						out.add(b);
					}
				}
				default -> {
					// Type is rebuilt below; Subsystem and the version fields don't exist in BUG
				}
			}
		}
		if (v.containsKey("Type")) {
			String type = v.get("Type");
			String area = v.get("Subsystem");
			String bugType = switch (type == null ? "Bug" : type) {
				case "Crash" -> "Crash";
				case "Performance" -> "Performance";
				case "Visual / UI" -> "Visual";
				default -> area == null ? "Game" : switch (area) {
					case "Launcher" -> "Launcher";
					case "Website" -> "Website";
					case "Cosmetics", "Store", "Velo+" -> "Cosmetics & Store";
					case "Installer & Updates" -> "Updates";
					default -> "Game";
				};
			};
			out.add(state("Type", bugType));
		}
		return out;
	}

	/** The name of an enum/state/user value, the text of a simple field, null when empty. */
	private static String valueOf(JsonObject f) {
		JsonElement value = f.get("value");
		if (value == null || value.isJsonNull()) {
			return null;
		}
		if (value.isJsonObject()) {
			JsonObject o = value.getAsJsonObject();
			return o.has("name") ? o.get("name").getAsString() : o.has("login") ? o.get("login").getAsString() : null;
		}
		return value.getAsString();
	}

	private static JsonObject state(String name, String value) {
		JsonObject f = new JsonObject();
		f.addProperty("name", name);
		f.addProperty("$type", "StateIssueCustomField");
		if (value != null) {
			JsonObject v = new JsonObject();
			v.addProperty("name", value);
			f.add("value", v);
		}
		return f;
	}
}
