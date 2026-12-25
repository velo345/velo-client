package net.veloclient.velo.client.gui.input;

import net.veloclient.velo.client.keybind.BindingAccess;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * What is printed on the keys. The main legend comes from the player's own layout (the system's name for the physical
 * key, so QWERTZ, AZERTY and every other layout read right); the small Shift legend above it is only added for the
 * layout families recognised from those names. Create one per screen visit: names are cached.
 */
public final class KeyLegends {

	/** The layout family, as far as the letter names tell it. */
	public enum Family {
		US("QWERTY"), UK("QWERTY UK"), DE("QWERTZ"), QWERTZ("QWERTZ"), FR("AZERTY"), ES("QWERTY ES"), NORDIC("QWERTY Nordic"), OTHER("QWERTY");

		public final String label;

		Family(String label) {
			this.label = label;
		}
	}

	private static final String PREFIX = "key.keyboard.";
	private static final String[] NUMBER_ROW = {"grave.accent", "1", "2", "3", "4", "5", "6", "7", "8", "9", "0", "minus", "equal"};

	private final Map<String, String> cache = new HashMap<>();
	private final boolean mac = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac");
	private final boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
	private Family family;

	public Family family() {
		if (family == null) {
			String q = main(PREFIX + "q");
			String y = main(PREFIX + "y");
			String semicolon = main(PREFIX + "semicolon");
			if (q.equals("A")) {
				family = Family.FR;
			} else if (y.equals("Z")) {
				family = semicolon.equals("Ö") ? Family.DE : Family.QWERTZ;
			} else if (semicolon.equals("Ñ")) {
				family = Family.ES;
			} else if (main(PREFIX + "left.bracket").equals("Å")) {
				family = Family.NORDIC;
			} else if (main(PREFIX + "backslash").equals("#")) {
				family = Family.UK;
			} else if (semicolon.equals(";") && main(PREFIX + "apostrophe").equals("'")) {
				family = Family.US;
			} else {
				family = Family.OTHER;
			}
		}
		return family;
	}

	/** Whether this layout is normally sold with the tall Enter and the extra key beside the left Shift. */
	public boolean isoByDefault() {
		return family() != Family.US && family() != Family.OTHER;
	}

	/** The key beside the left Shift on ISO boards: which of the two "world" keys it is depends on the system. */
	public String isoKey() {
		return PREFIX + (windows ? "world.2" : mac ? "world.1" : "world.2");
	}

	/** The main legend of a key id, in capitals for letters. */
	public String main(String id) {
		return cache.computeIfAbsent(id, this::read);
	}

	private String read(String id) {
		String name = id.startsWith(PREFIX) ? id.substring(PREFIX.length()) : id;
		String fixed = switch (name) {
			case "escape" -> "Esc";
			case "tab" -> "Tab";
			case "caps.lock" -> "Caps";
			case "left.shift", "right.shift" -> "Shift";
			case "left.control", "right.control" -> "Ctrl";
			case "left.alt" -> mac ? "Opt" : "Alt";
			case "right.alt" -> mac ? "Opt" : null;
			case "left.win", "right.win" -> mac ? "Cmd" : windows ? "Win" : "Super";
			case "space" -> "Space";
			case "enter", "keypad.enter" -> "Enter";
			case "backspace" -> "Back";
			case "menu" -> "Menu";
			// the extra key beside the left Shift on ISO boards, which the game only calls "World 2"
			case "world.1", "world.2" -> family() == Family.UK ? "\\" : "<";
			case "print.screen" -> "PrtSc";
			case "scroll.lock" -> "ScrLk";
			case "pause" -> "Pause";
			case "insert" -> "Ins";
			case "delete" -> "Del";
			case "home" -> "Home";
			case "end" -> "End";
			case "page.up" -> "PgUp";
			case "page.down" -> "PgDn";
			case "up" -> "↑";
			case "down" -> "↓";
			case "left" -> "←";
			case "right" -> "→";
			case "num.lock" -> "Num";
			case "keypad.divide" -> "/";
			case "keypad.multiply" -> "*";
			case "keypad.subtract" -> "-";
			case "keypad.add" -> "+";
			case "keypad.decimal" -> ".";
			default -> name.startsWith("keypad.") ? name.substring(7) : null;
		};
		if (fixed != null) {
			return fixed;
		}
		if (name.equals("right.alt")) {
			return "Alt Gr";
		}
		String text = BindingAccess.keyLabel(id);
		if (text.equals("SS")) {
			return "ß";
		}
		if (text.startsWith("key.") || text.startsWith("scancode.")) {
			return "";
		}
		// Letters read as capitals like on the keycap - but "ß" mustn't become "SS".
		return text.length() == 1 && !text.equals("ß") ? text.toUpperCase(Locale.ROOT) : text;
	}

	/** The Shift legend for a key, or null when there is none or the layout isn't one we know. */
	public String shifted(String id) {
		if (!id.startsWith(PREFIX)) {
			return null;
		}
		String name = id.substring(PREFIX.length());
		for (int i = 0; i < NUMBER_ROW.length; i++) {
			if (NUMBER_ROW[i].equals(name)) {
				String[] row = switch (family()) {
					case US -> new String[] {"~", "!", "@", "#", "$", "%", "^", "&", "*", "(", ")", "_", "+"};
					case UK -> new String[] {"¬", "!", "\"", "£", "$", "%", "^", "&", "*", "(", ")", "_", "+"};
					case DE -> new String[] {"°", "!", "\"", "§", "$", "%", "&", "/", "(", ")", "=", "?", "`"};
					case FR -> new String[] {null, "1", "2", "3", "4", "5", "6", "7", "8", "9", "0", "°", "+"};
					default -> null;
				};
				return row == null ? null : row[i];
			}
		}
		return switch (family()) {
			case US, UK -> switch (name) {
				case "left.bracket" -> "{";
				case "right.bracket" -> "}";
				case "semicolon" -> ":";
				case "apostrophe" -> family() == Family.UK ? "@" : "\"";
				case "backslash" -> family() == Family.UK ? "~" : "|";
				case "comma" -> "<";
				case "period" -> ">";
				case "slash" -> "?";
				default -> null;
			};
			case DE -> switch (name) {
				case "right.bracket" -> "*";
				case "backslash" -> "'";
				case "comma" -> ";";
				case "period" -> ":";
				case "slash" -> "_";
				case "world.1", "world.2" -> ">";
				default -> null;
			};
			default -> null;
		};
	}
}
