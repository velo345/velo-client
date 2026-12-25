package net.veloclient.velo.client.gui;

import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.text.Text;
import net.veloclient.velo.client.gui.input.KeyLegends;
import net.veloclient.velo.client.gui.input.KeyLook;
import net.veloclient.velo.client.gui.input.KeyboardDeck;
import net.veloclient.velo.client.gui.input.MouseDeck;
import net.veloclient.velo.client.gui.title.MenuKit;
import net.veloclient.velo.client.gui.widget.VeloDraw;
import net.veloclient.velo.client.gui.widget.VeloUi;
import net.veloclient.velo.client.input.InputDevices;
import net.veloclient.velo.client.keybind.BindingAccess;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The Controls screen's keyboard and mouse: drawn as the player's own ({@link InputDevices}, {@link KeyboardDeck},
 * {@link MouseDeck}), coloured by what uses each key - Minecraft blue, Velo violet, other mods teal, red when two
 * actions fight over it - with free keys outlined in green. Click a key to see what it does below; there you change
 * or unbind it, or move one side of a conflict to a free key nearby. Setup picks the board and mouse by hand.
 */
final class KeyboardMapView {

	private static final int MINECRAFT = 0xFF5AA9FF;
	private static final int VELO = 0xFFBCA6FF;
	private static final int MODS = 0xFF3DD6C6;
	private static final int CONFLICT = 0xFFFF5A5F;
	private static final int FREE = 0xFF3DDC97;
	private static final int BUILT_IN_COLOR = 0xFF8A8AA0;
	private static final int CARD = 0x10FFFFFF;
	private static final int PANEL = 0x8C141417;

	/** Keys the operating system takes before Minecraft sees them. */
	private static final List<String> SYSTEM = List.of("key.keyboard.left.win", "key.keyboard.right.win");

	/** Keys Minecraft itself uses without a key binding - taken, even though no binding lists them. */
	private static final Map<String, String> BUILT_IN = Map.of(
			"key.keyboard.escape", "Pause menu · close screens",
			"key.keyboard.enter", "Send chat · confirm",
			"key.keyboard.keypad.enter", "Send chat · confirm",
			"key.keyboard.backspace", "Delete text",
			"key.keyboard.caps.lock", "Caps lock (typing)",
			"key.keyboard.f1", "Hide the HUD",
			"key.keyboard.f3", "Debug screen and F3 shortcuts");

	/** Not free: the system's, or one Minecraft uses on its own. */
	private static boolean reserved(String id) {
		return SYSTEM.contains(id) || BUILT_IN.containsKey(id);
	}

	private String selected = "key.keyboard.v";
	private boolean showFree = true;
	private boolean setupOpen;
	private final KeyLegends legends = new KeyLegends();
	/** Where each drawn key is this frame (for "free keys nearby"). */
	private final Map<String, float[]> positions = new LinkedHashMap<>();

	interface Host {
		void listen(KeyBinding binding);

		void status(String text);

		String query();
	}

	private static int colorOf(KeyBinding binding) {
		String category = BindingAccess.categoryId(binding);
		if (category.startsWith("minecraft:")) {
			return MINECRAFT;
		}
		return category.startsWith("velo") ? VELO : MODS;
	}

	private static String sourceOf(KeyBinding binding) {
		String category = BindingAccess.categoryId(binding);
		if (category.startsWith("minecraft:")) {
			return "Minecraft";
		}
		return category.startsWith("velo") ? "Velo" : BindingAccess.categoryLabel(binding);
	}

	private Map<String, List<KeyBinding>> byKey() {
		Map<String, List<KeyBinding>> map = new LinkedHashMap<>();
		for (KeyBinding binding : BindingAccess.all()) {
			if (!BindingAccess.isUnbound(binding)) {
				map.computeIfAbsent(BindingAccess.keyId(binding), id -> new ArrayList<>()).add(binding);
			}
		}
		return map;
	}

	private static boolean conflict(List<KeyBinding> bindings) {
		return bindings != null && bindings.size() > 1 && !BindingAccess.conflicts(bindings.get(0)).isEmpty();
	}

	/** Dev (UiShots): what is selected and whether Setup is open. */
	void tour(String keyId, boolean setup) {
		selected = keyId;
		setupOpen = setup;
	}

	/** A key or button the player pressed while the screen was open: evidence of what they own. */
	void observeKey(int code) {
		String id = keyId(false, code);
		if (id.startsWith("key.keyboard.keypad.")) {
			InputDevices.sawNumpad();
		}
	}

	void observeButton(int button) {
		String id = keyId(true, button);
		if (id.startsWith("key.mouse.") && id.length() == 11 && Character.isDigit(id.charAt(10))) {
			InputDevices.sawButton(id.charAt(10) - '1');
			selected = id;
		}
	}

	private static String keyId(boolean mouse, int code) {
		//? if <26.1 {
		var type = mouse ? net.minecraft.client.util.InputUtil.Type.MOUSE : net.minecraft.client.util.InputUtil.Type.KEYSYM;
		return type.createFromCode(code).getTranslationKey();
		//?} else {
		/*var type = mouse ? com.mojang.blaze3d.platform.InputConstants.Type.MOUSE : com.mojang.blaze3d.platform.InputConstants.Type.KEYSYM;
		return type.getOrCreate(code).getName();
		*///?}
	}

	private boolean iso() {
		Boolean chosen = InputDevices.chosenIso();
		return chosen != null ? chosen : legends.isoByDefault();
	}

	void render(DrawContext context, TextRenderer renderer, int x, int y, int w, int h, int mouseX, int mouseY, List<VeloUi.Hit> hits, Host host) {
		InputDevices.refresh();
		Map<String, List<KeyBinding>> map = byKey();
		positions.clear();
		KeyboardDeck.Board board = KeyboardDeck.board(InputDevices.size(), iso(), legends.isoKey());
		List<String> buttons = MouseDeck.buttons(InputDevices.mouseKind(), InputDevices.highestButton());

		List<String> here = new ArrayList<>();
		board.caps().forEach(c -> here.add(c.id()));
		buttons.stream().filter(b -> !here.contains(b)).forEach(here::add);
		int free = 0;
		int bound = 0;
		for (String id : here) {
			if (map.containsKey(id)) {
				bound++;
			} else if (!reserved(id)) {
				free++;
			}
		}
		List<String> elsewhere = map.keySet().stream().filter(id -> !here.contains(id)).sorted().toList();

		// ---- The setup panel sits over the drawing: its clicks come first. ----
		int panelW = Math.min(w, 330);
		int panelH = 104;
		int panelX = x + w - panelW;
		int panelY = y + 19;
		boolean overPanel = setupOpen && VeloUi.inside(mouseX, mouseY, panelX, panelY, panelW, panelH);
		List<Runnable> panelDrawing = new ArrayList<>();
		if (setupOpen) {
			setupPanel(context, renderer, panelX, panelY, panelW, panelH, mouseX, mouseY, hits, panelDrawing);
		}
		int mx = overPanel ? -1000 : mouseX;
		int my = overPanel ? -1000 : mouseY;

		toolbar(context, renderer, x, y, w, free, mx, my, hits);

		// ---- Keyboard and mouse ----
		int stripH = h >= 190 ? 56 : 46;
		int stageY = y + 21;
		int stageH = h - 21 - stripH - 5;
		int mouseW = Math.max(96, Math.min(240, Math.round(w * 0.23f)));
		int boardW = w - mouseW - 6;
		int boardH = stageH - (elsewhere.isEmpty() ? 0 : 31); // the case sticks out under its box
		String query = host.query().trim().toLowerCase(Locale.ROOT);
		KeyboardDeck.Placed placed = (id, px, py, pw, ph) -> positions.put(id, new float[] {px + pw / 2, py + ph / 2});
		java.util.function.Function<String, KeyLook> look = id -> look(id, map, query);
		java.util.function.Consumer<String> click = id -> selected = id;
		KeyboardDeck.render(context, renderer, board, legends, x, stageY, boardW, boardH, mx, my, look, click, hits, placed);
		MouseDeck.render(context, renderer, InputDevices.mouseKind(), InputDevices.highestButton(), x + boardW + 6, stageY, mouseW, stageH,
				mx, my, look, click, hits, placed);
		if (!elsewhere.isEmpty()) {
			// Bound keys this drawing doesn't have (a numpad key on a compact board, a media key...).
			Text title = MenuKit.small("NOT DRAWN");
			int ex = x + 6;
			int ey = stageY + stageH - 13;
			MenuKit.text(context, renderer, title, ex, ey + 3, MenuKit.TEXT_3);
			ex += MenuKit.width(renderer, title) + 7;
			for (String id : elsewhere) {
				Text label = MenuKit.ui(label(id));
				int cw = MenuKit.width(renderer, label) + 10;
				if (ex + cw > x + boardW) {
					break;
				}
				VeloDraw.fillRounded(context, ex, ey, cw, 13, 5, id.equals(selected) ? 0x30FFFFFF : CARD);
				MenuKit.text(context, renderer, label, ex + 5, ey + 3, MenuKit.TEXT);
				hits.add(new VeloUi.Hit(ex, ey, cw, 13, () -> selected = id));
				ex += cw + 3;
			}
		}

		details(context, renderer, x, y + h - stripH, w, stripH, map, bound, free, mx, my, hits, host);
		panelDrawing.forEach(Runnable::run);
	}

	private KeyLook look(String id, Map<String, List<KeyBinding>> map, String query) {
		List<KeyBinding> bindings = map.get(id);
		boolean builtIn = bindings == null && BUILT_IN.containsKey(id);
		boolean system = SYSTEM.contains(id);
		boolean conflict = conflict(bindings);
		boolean matches = query.isEmpty() || bindings != null && bindings.stream().anyMatch(b -> BindingAccess.name(b).toLowerCase(Locale.ROOT).contains(query))
				|| label(id).toLowerCase(Locale.ROOT).equals(query);
		int tint = system ? 0 : builtIn ? BUILT_IN_COLOR : bindings != null ? colorOf(bindings.get(0)) : 0;
		String tag = builtIn ? null : bindings == null ? null : conflict ? bindings.size() + " actions" : BindingAccess.name(bindings.get(0));
		return new KeyLook(tint, conflict, id.equals(selected), showFree && bindings == null && !system && !builtIn && matches, system, !matches, tag);
	}

	private String label(String id) {
		return switch (id) {
			case "key.mouse.left" -> "Left click";
			case "key.mouse.right" -> "Right click";
			case "key.mouse.middle" -> "Middle click";
			case "key.keyboard.left.shift" -> "Left Shift";
			case "key.keyboard.right.shift" -> "Right Shift";
			case "key.keyboard.left.control" -> "Left Ctrl";
			case "key.keyboard.right.control" -> "Right Ctrl";
			default -> {
				if (id.startsWith("key.mouse.")) {
					yield "Mouse " + id.substring(10);
				}
				if (id.startsWith("key.keyboard.keypad.")) {
					yield "Num " + legends.main(id);
				}
				String text = legends.main(id);
				yield text.isEmpty() ? BindingAccess.keyLabel(id) : text;
			}
		};
	}

	private void toolbar(DrawContext context, TextRenderer renderer, int x, int y, int w, int free, int mouseX, int mouseY,
			List<VeloUi.Hit> hits) {
		Text freeLabel = MenuKit.uiBold("Free keys  " + free);
		int fw = MenuKit.width(renderer, freeLabel) + 20;
		VeloDraw.fillRounded(context, x, y, fw, 16, 8, showFree ? 0x223DDC97 : CARD);
		VeloDraw.fillCircle(context, x + 9, y + 8f, 2.5f, showFree ? FREE : 0xFF6E6E78);
		MenuKit.text(context, renderer, freeLabel, x + 15, y + 4, showFree ? 0xFFA6F0CF : MenuKit.TEXT_2);
		hits.add(new VeloUi.Hit(x, y, fw, 16, () -> showFree = !showFree));

		// Setup, on the right: what is drawn, and why if you ask.
		String what = InputDevices.size().label + " · " + (iso() ? "ISO" : "ANSI") + " · " + InputDevices.mouseKind().label;
		Text setup = MenuKit.uiBold(what);
		int sw = MenuKit.width(renderer, setup) + 24;
		int sx = x + w - sw;
		boolean hover = VeloUi.inside(mouseX, mouseY, sx, y, sw, 16);
		VeloDraw.fillRounded(context, sx, y, sw, 16, 8, setupOpen || hover ? 0x28FFFFFF : CARD);
		MenuKit.text(context, renderer, setup, sx + 9, y + 4, MenuKit.TEXT);
		VeloDraw.chevron(context, sx + sw - 9, y + 8, 5, 1.2f, setupOpen ? 0 : 2, MenuKit.TEXT_2);
		hits.add(new VeloUi.Hit(sx, y, sw, 16, () -> setupOpen = !setupOpen));

		int lx = x + fw + 10;
		for (Object[] legend : new Object[][] {{"Minecraft", MINECRAFT}, {"Velo", VELO}, {"Other mods", MODS}, {"Built in", BUILT_IN_COLOR}, {"Conflict", CONFLICT}}) {
			Text label = MenuKit.ui((String) legend[0]);
			int lw = MenuKit.width(renderer, label) + 11;
			if (lx + lw > sx - 8) {
				break;
			}
			VeloDraw.fillRounded(context, lx, y + 7, 8, 3, 1.5f, (int) legend[1]);
			MenuKit.text(context, renderer, label, lx + 11, y + 4, MenuKit.TEXT_2);
			lx += lw + 7;
		}
	}

	/** Board size, Enter shape and mouse, by hand or on Auto. Hits are added now, the drawing runs last. */
	private void setupPanel(DrawContext context, TextRenderer renderer, int x, int y, int w, int h, int mouseX, int mouseY,
			List<VeloUi.Hit> hits, List<Runnable> drawing) {
		drawing.add(() -> {
			VeloDraw.shadow(context, x, y, w, h, 10, 10, 4, 0x90000000);
			VeloDraw.fillRounded(context, x, y, w, h, 10, 0xFA17171B);
			InputDevices.Detected found = InputDevices.detected();
			String board = found.keyboard() != null ? found.keyboard() : InputDevices.scanning() ? "Looking..." : "Keyboard not identified";
			String mouse = found.mouse() != null ? found.mouse() + (found.buttons() > 0 ? "  ·  " + found.buttons() + " buttons" : "")
					: InputDevices.scanning() ? "Looking..." : "Mouse not identified";
			MenuKit.text(context, renderer, MenuKit.fit(renderer, MenuKit.uiBold(board), w - 20), x + 10, y + 8, MenuKit.TEXT);
			MenuKit.text(context, renderer, MenuKit.fit(renderer, MenuKit.ui(mouse + "  ·  " + legends.family().label), w - 20), x + 10, y + 19,
					MenuKit.TEXT_3);
		});
		List<Object[]> sizes = new ArrayList<>();
		sizes.add(new Object[] {"Auto", InputDevices.chosenSize() == null, (Runnable) () -> InputDevices.chooseSize(null)});
		for (InputDevices.Size size : InputDevices.Size.values()) {
			sizes.add(new Object[] {size == InputDevices.Size.FULL ? "Full" : size.label, InputDevices.chosenSize() == size,
					(Runnable) () -> InputDevices.chooseSize(size)});
		}
		Boolean iso = InputDevices.chosenIso();
		List<Object[]> enters = new ArrayList<>();
		enters.add(new Object[] {"Auto", iso == null, (Runnable) () -> InputDevices.chooseIso(null)});
		enters.add(new Object[] {"ISO", Boolean.TRUE.equals(iso), (Runnable) () -> InputDevices.chooseIso(true)});
		enters.add(new Object[] {"ANSI", Boolean.FALSE.equals(iso), (Runnable) () -> InputDevices.chooseIso(false)});
		List<Object[]> mice = new ArrayList<>();
		mice.add(new Object[] {"Auto", InputDevices.chosenMouse() == null, (Runnable) () -> InputDevices.chooseMouse(null)});
		for (InputDevices.MouseKind kind : InputDevices.MouseKind.values()) {
			mice.add(new Object[] {kind == InputDevices.MouseKind.PLAIN ? "Basic" : kind.label, InputDevices.chosenMouse() == kind,
					(Runnable) () -> InputDevices.chooseMouse(kind)});
		}
		choices(context, renderer, "Size", sizes, x + 10, y + 36, mouseX, mouseY, hits, drawing);
		choices(context, renderer, "Enter", enters, x + 10, y + 58, mouseX, mouseY, hits, drawing);
		choices(context, renderer, "Mouse", mice, x + 10, y + 80, mouseX, mouseY, hits, drawing);
		// nothing behind the panel takes its clicks
		hits.add(new VeloUi.Hit(x, y, w, h, () -> { }));
	}

	private void choices(DrawContext context, TextRenderer renderer, String title, List<Object[]> options, int x, int y, int mouseX, int mouseY,
			List<VeloUi.Hit> hits, List<Runnable> drawing) {
		int cx = x + 34;
		drawing.add(() -> MenuKit.text(context, renderer, MenuKit.ui(title), x, y + 4, MenuKit.TEXT_2));
		for (Object[] option : options) {
			Text label = MenuKit.small((String) option[0]);
			int cw = MenuKit.width(renderer, label) + 9;
			int at = cx;
			boolean on = (boolean) option[1];
			boolean hover = VeloUi.inside(mouseX, mouseY, at, y, cw, 16);
			drawing.add(() -> {
				VeloDraw.fillRounded(context, at, y, cw, 16, 6, on ? MenuKit.accent() : hover ? 0x2AFFFFFF : CARD);
				MenuKit.text(context, renderer, label, at + 5, y + 4, on ? MenuKit.onAccent() : MenuKit.TEXT);
			});
			hits.add(new VeloUi.Hit(at, y, cw, 16, (Runnable) option[2]));
			cx += cw + 2;
		}
	}

	/** The strip below: the selected key, what's on it, and the ways out of a conflict. */
	private void details(DrawContext context, TextRenderer renderer, int x, int y, int w, int h, Map<String, List<KeyBinding>> map,
			int bound, int free, int mouseX, int mouseY, List<VeloUi.Hit> hits, Host host) {
		VeloDraw.fillRounded(context, x, y, w, h, 10, PANEL);
		List<KeyBinding> bindings = map.get(selected);
		boolean system = SYSTEM.contains(selected);
		boolean builtIn = bindings == null && BUILT_IN.containsKey(selected);
		boolean unused = bindings == null && !system && !builtIn;
		boolean conflict = conflict(bindings);

		Text big = MenuKit.displaySm(label(selected));
		int capH = h - 14;
		int capW = Math.max(capH, MenuKit.width(renderer, big) + 16);
		int ring = conflict ? CONFLICT : unused ? FREE : MenuKit.accent();
		VeloDraw.fillRounded(context, x + 7, y + 7, capW, capH, 7, 0xFF0B0B0E);
		VeloDraw.fillRounded(context, x + 8, y + 8, capW - 2, capH - 4, 6, 0xFF2C2C34);
		VeloDraw.strokeRounded(context, x + 7, y + 7, capW, capH, 7, ring);
		MenuKit.text(context, renderer, big, x + 7 + (capW - MenuKit.width(renderer, big)) / 2, y + 5 + (capH - MenuKit.H_DISPLAY_SM) / 2,
				MenuKit.TEXT);

		String state = unused ? "Free" : system ? "Reserved by your system" : builtIn ? "Built into Minecraft"
				: conflict ? "Conflict" : bindings.size() == 1 ? "Bound" : "Shared by default";
		String second = builtIn ? BUILT_IN.get(selected) : system ? "Never reaches the game" : unused ? "Safe to bind"
				: bindings.size() == 1 ? "1 action" : bindings.size() + " actions";
		int tx = x + capW + 15;
		int stateW = Math.max(MenuKit.width(renderer, MenuKit.uiBold(state)), Math.min(builtIn ? 190 : 120, MenuKit.width(renderer, MenuKit.ui(second))));
		int mid = y + h / 2;
		MenuKit.text(context, renderer, MenuKit.uiBold(state), tx, mid - 10, unused ? FREE : conflict ? 0xFFFF7A7E : MenuKit.TEXT);
		MenuKit.text(context, renderer, MenuKit.fit(renderer, MenuKit.ui(second), stateW), tx, mid + 2, MenuKit.TEXT_3);

		// Right end: free keys close by for a conflict, else the totals.
		int right = x + w - 9;
		List<String> near = conflict ? nearestFree(map, w > 520 ? 3 : 2) : List.of();
		if (!near.isEmpty()) {
			KeyBinding mover = bindings.stream().filter(b -> !BindingAccess.categoryId(b).startsWith("minecraft:")).findFirst()
					.orElse(bindings.get(bindings.size() - 1));
			int bx = right;
			for (int i = near.size() - 1; i >= 0; i--) {
				String id = near.get(i);
				Text label = MenuKit.uiBold(label(id));
				int bw = Math.max(18, MenuKit.width(renderer, label) + 10);
				bx -= bw;
				int at = bx;
				boolean hover = VeloUi.inside(mouseX, mouseY, at, mid - 2, bw, 16);
				VeloDraw.fillRounded(context, at, mid - 2, bw, 16, 5, hover ? 0x403DDC97 : 0x203DDC97);
				MenuKit.text(context, renderer, label, at + (bw - MenuKit.width(renderer, label)) / 2, mid + 2, 0xFFA6F0CF);
				hits.add(new VeloUi.Hit(at, mid - 2, bw, 16, () -> {
					BindingAccess.bindKeyId(mover, id);
					selected = id;
					host.status("Moved \"" + BindingAccess.name(mover) + "\" to " + label(id));
				}));
				bx -= 3;
			}
			Text title = MenuKit.small("MOVE TO");
			MenuKit.text(context, renderer, title, right - MenuKit.width(renderer, title), mid - 12, FREE);
			right = Math.min(bx, right - MenuKit.width(renderer, title)) - 6;
		} else {
			Text b = MenuKit.ui(bound + " bound");
			Text f = MenuKit.ui(free + " free");
			int cw = Math.max(MenuKit.width(renderer, b), MenuKit.width(renderer, f));
			MenuKit.text(context, renderer, b, right - MenuKit.width(renderer, b), mid - 10, MenuKit.TEXT_2);
			MenuKit.text(context, renderer, f, right - MenuKit.width(renderer, f), mid + 2, FREE);
			right -= cw + 8;
		}

		// The actions on this key, side by side.
		if (bindings == null) {
			return;
		}
		int cx = tx + stateW + 12;
		int count = bindings.size();
		int fit = Math.max(1, Math.min(count, (right - cx + 4) / 104));
		int cardW = Math.min(170, (right - cx - (fit - 1) * 4) / fit);
		if (cardW < 70) {
			return;
		}
		for (int i = 0; i < fit; i++) {
			KeyBinding binding = bindings.get(i);
			int at = cx + i * (cardW + 4);
			int top = y + 5;
			int cardH = h - 10;
			VeloDraw.fillRounded(context, at, top, cardW, cardH, 7, conflict ? 0x1CFF5A5F : CARD);
			VeloDraw.fillRounded(context, at + 6, top + 6, 3, 8, 1.5f, colorOf(binding));
			MenuKit.text(context, renderer, MenuKit.fit(renderer, MenuKit.uiBold(BindingAccess.name(binding)), cardW - 18), at + 13, top + 6,
					MenuKit.TEXT);
			if (cardH >= 40) {
				String source = sourceOf(binding) + (i == fit - 1 && count > fit ? "  ·  +" + (count - fit) + " more" : "");
				MenuKit.text(context, renderer, MenuKit.fit(renderer, MenuKit.ui(source), cardW - 18), at + 13, top + 17, MenuKit.TEXT_3);
			}
			int bx = at + 8;
			int by = top + cardH - 13;
			for (String action : new String[] {"Change", "Unbind"}) {
				Text label = MenuKit.uiBold(action);
				int bw = MenuKit.width(renderer, label) + 10;
				boolean hover = VeloUi.inside(mouseX, mouseY, bx, by, bw, 11);
				MenuKit.text(context, renderer, label, bx + 5, by + 2, hover ? 0xFFFFFFFF : MenuKit.accentText());
				hits.add(new VeloUi.Hit(bx, by, bw, 11, action.equals("Change") ? () -> host.listen(binding) : () -> {
					BindingAccess.unbind(binding);
					host.status("\"" + BindingAccess.name(binding) + "\" is now unbound");
				}));
				bx += bw + 2;
			}
		}
	}

	private List<String> nearestFree(Map<String, List<KeyBinding>> map, int count) {
		float[] at = positions.get(selected);
		if (at == null) {
			return List.of();
		}
		List<String> candidates = new ArrayList<>();
		for (Map.Entry<String, float[]> entry : positions.entrySet()) {
			String id = entry.getKey();
			if (!map.containsKey(id) && !reserved(id) && id.startsWith("key.keyboard.")) {
				candidates.add(id);
			}
		}
		candidates.sort(java.util.Comparator.comparingDouble(id -> {
			float[] p = positions.get(id);
			return Math.hypot(p[0] - at[0], p[1] - at[1]);
		}));
		return candidates.subList(0, Math.min(count, candidates.size()));
	}

	void select(String keyId) {
		selected = keyId;
	}
}
