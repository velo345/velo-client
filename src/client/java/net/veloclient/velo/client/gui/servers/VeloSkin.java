package net.veloclient.velo.client.gui.servers;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import net.veloclient.velo.client.gui.title.MenuKit;
import net.veloclient.velo.client.gui.widget.VeloDraw;
import net.veloclient.velo.client.gui.widget.VeloStyle;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Velo's look on vanilla's own widgets, for the screens around the server list and world selection (add / edit
 * server, direct connect, create / edit world, confirmations): the vanilla buttons and text boxes stay - their logic,
 * other mods' hooks, keyboard focus - and only their drawing changes. Buttons become glass pills like the title
 * screen's, text boxes get Velo's field. {@link net.veloclient.velo.client.mixin.MenuWidgetDrawMixin} asks
 * {@link #paint} before vanilla draws a widget.
 */
public final class VeloSkin {

	private static final Set<ClickableWidget> SKINNED = Collections.newSetFromMap(new WeakHashMap<>());
	/** Text fields moved inward, with where they were put. */
	private static final java.util.Map<ClickableWidget, int[]> FIELDS = new WeakHashMap<>();

	private VeloSkin() {
	}

	/** A tab button's whole row, so the row can be drawn as one pill switch. */
	private static final Map<ClickableWidget, List<ClickableWidget>> TABS = new WeakHashMap<>();

	/**
	 * The options screens opened from the title screen: all their buttons and sliders are Velo's, also the ones inside
	 * their lists (which are not the screen's own children).
	 */
	public static boolean titleOptions(Screen screen) {
		//? if <26.1 {
		boolean inWorld = MinecraftClient.getInstance().world != null;
		//?} else {
		/*boolean inWorld = MinecraftClient.getInstance().level != null;
		*///?}
		if (inWorld || screen == null || !net.veloclient.velo.client.gui.VeloScreens.title()) {
			return false;
		}
		//? if <26.1 {
		return screen instanceof net.minecraft.client.gui.screen.option.OptionsScreen
				|| screen instanceof net.minecraft.client.gui.screen.option.GameOptionsScreen;
		//?} else {
		/*return screen instanceof net.minecraft.client.gui.screens.options.OptionsScreen
				|| screen instanceof net.minecraft.client.gui.screens.options.OptionsSubScreen;
		*///?}
	}

	/** Screens whose widgets are Velo's whenever they are drawn, also ones added later (a tab's page). */
	private static boolean autoSkin(Screen screen) {
		if (titleOptions(screen)) {
			return true;
		}
		//? if <26.1 {
		return screen instanceof net.minecraft.client.gui.screen.world.CreateWorldScreen && SKINNED_SCREENS.contains(screen);
		//?} else {
		/*return screen instanceof net.minecraft.client.gui.screens.worldselection.CreateWorldScreen && SKINNED_SCREENS.contains(screen);
		*///?}
	}

	private static final Set<Screen> SKINNED_SCREENS = Collections.newSetFromMap(new WeakHashMap<>());
	/** The tab a skinned screen's page was last skinned for. */
	private static ClickableWidget tabShown;

	/** Buttons whose drawing says more than their words (a tick box, an icon) keep their own. */
	private static boolean ownLook(ClickableWidget widget) {
		//? if <26.1 {
		return widget instanceof net.minecraft.client.gui.widget.CheckboxWidget
				|| widget instanceof net.minecraft.client.gui.widget.LockButtonWidget
				|| widget instanceof net.minecraft.client.gui.widget.TextIconButtonWidget;
		//?} else {
		/*return widget instanceof net.minecraft.client.gui.components.Checkbox
				|| widget instanceof net.minecraft.client.gui.components.LockIconButton
				|| widget instanceof net.minecraft.client.gui.components.SpriteIconButton;
		*///?}
	}

	private static List<ClickableWidget> tabsOf(Object child) {
		//? if <26.1 {
		if (child instanceof net.minecraft.client.gui.widget.TabNavigationWidget bar) {
			return bar.children().stream().filter(c -> c instanceof ClickableWidget).map(c -> (ClickableWidget) c).toList();
		}
		//?} else {
		/*if (child instanceof net.minecraft.client.gui.components.tabs.TabNavigationBar bar) {
			return bar.children().stream().filter(c -> c instanceof ClickableWidget).map(c -> (ClickableWidget) c).toList();
		}
		*///?}
		return List.of();
	}

	/** Which tab of a row that isn't vanilla's own tab bar is on. */
	private static final java.util.Map<ClickableWidget, Boolean> ON = new WeakHashMap<>();

	/** Other buttons (Essential's Favorites / Friends / Discover) as the same sliding pill switch. */
	static void tabRow(List<ClickableWidget> row, int current) {
		for (int i = 0; i < row.size(); i++) {
			TABS.put(row.get(i), row);
			ON.put(row.get(i), i == current);
		}
	}

	private static boolean currentTab(ClickableWidget tab) {
		Boolean on = ON.get(tab);
		if (on != null) {
			return on;
		}
		//? if <26.1 {
		return tab instanceof net.minecraft.client.gui.widget.TabButtonWidget button && button.isCurrentTab();
		//?} else {
		/*return tab instanceof net.minecraft.client.gui.components.TabButton button && button.isSelected();
		*///?}
	}

	private static float pillX;
	private static float pillW;
	private static long pillNanos;

	/** One tab of a vanilla tab row, as Velo's sliding pill switch; the first one draws the track and the pill. */
	private static void paintTab(ClickableWidget tab, DrawContext context, int mouseX, int mouseY) {
		List<ClickableWidget> row = TABS.get(tab);
		var textRenderer = MinecraftClient.getInstance().textRenderer;
		int height = Math.min(20, tab.getHeight() - 4);
		int y = tab.getY() + (tab.getHeight() - height) / 2;
		if (row.get(0) == tab) {
			ClickableWidget last = row.get(row.size() - 1);
			int left = tab.getX();
			int width = last.getX() + last.getWidth() - left;
			net.veloclient.velo.client.gui.title.TitleKit.sheet(context, left, y - 2, width, height + 4, (height + 4) / 2f, 0xC011131A);
			for (ClickableWidget other : row) {
				if (currentTab(other)) {
					long now = System.nanoTime();
					float dt = Math.min(0.05f, (now - pillNanos) / 1e9f);
					boolean fresh = now - pillNanos > 500_000_000L;
					pillNanos = now;
					pillX = fresh ? other.getX() + 2 : net.veloclient.velo.client.gui.widget.VeloAnim.step(pillX, other.getX() + 2, dt * 1.2f);
					pillW = other.getWidth() - 4;
				}
			}
			VeloDraw.fillRounded(context, pillX, (float) y, pillW, height, height / 2f, 0xFFFFFFFF);
		}
		boolean on = currentTab(tab);
		if (on && tab != tabShown && !ON.containsKey(tab)) {
			// another page of the screen: its widgets (text boxes too) are new
			tabShown = tab;
			var screen = net.veloclient.velo.client.util.ClientCompat.currentScreen();
			if (screen != null && SKINNED_SCREENS.contains(screen)) {
				skin(screen);
			}
		}
		boolean hovered = !on && tab.isMouseOver(mouseX, mouseY);
		String words = MenuKit.plainLabel(tab.getMessage().getString(), "");
		Text label = on ? MenuKit.uiBold(words) : MenuKit.ui(words);
		int color = on ? 0xFF14151A : hovered ? 0xFFFFFFFF : 0xFFD6D8DE;
		MenuKit.text(context, textRenderer, label, tab.getX() + (tab.getWidth() - MenuKit.width(textRenderer, label)) / 2, y + (height - MenuKit.CAP_UI) / 2, color);
	}

	private static void paintSlider(ClickableWidget w, DrawContext context, int mouseX, int mouseY) {
		int x = w.getX();
		int y = w.getY();
		int width = w.getWidth();
		int height = w.getHeight();
		float r = Math.min(height / 2f, 7f);
		float t = MenuKit.hover(w, w.active && (w.isMouseOver(mouseX, mouseY) || w.isFocused()));
		double value = w instanceof net.veloclient.velo.client.mixin.SliderValueAccessor s ? s.velo$value() : 0;
		net.veloclient.velo.client.gui.title.TitleKit.sheet(context, x, y, width, height, r, 0xC011131A);
		int knob = x + 2 + (int) Math.round(value * (width - 8));
		VeloDraw.fillRounded(context, x, y, knob + 4 - x, height, r, (net.veloclient.velo.client.gui.title.TitleKit.accent() & 0x00FFFFFF) | 0x66000000);
		var textRenderer = MinecraftClient.getInstance().textRenderer;
		Text label = MenuKit.ui(MenuKit.plainLabel(w.getMessage().getString(), ""));
		int textW = MenuKit.width(textRenderer, label);
		int textX = x + (width - textW) / 2;
		int knobColor = net.veloclient.velo.client.gui.widget.VeloAnim.lerpArgb(0xFFD6D8DE, 0xFFFFFFFF, t);
		if (knob + 6 > textX && knob - 2 < textX + textW) {
			knobColor = knobColor & 0x00FFFFFF | 0x48000000;   // under the words: never white on white
		}
		VeloDraw.fillRounded(context, knob, y + 3, 4, height - 6, 2f, knobColor);
		MenuKit.text(context, textRenderer, label, textX, y + (height - MenuKit.CAP_UI) / 2, 0xFFFFFFFF);
	}

	private static boolean isSlider(Object widget) {
		//? if <26.1 {
		return widget instanceof net.minecraft.client.gui.widget.SliderWidget;
		//?} else {
		/*return widget instanceof net.minecraft.client.gui.components.AbstractSliderButton;
		*///?}
	}

	/** Every button and text box of {@code screen} gets the Velo look (call after the screen built its widgets). */
	public static void skin(Screen screen) {
		SKINNED_SCREENS.add(screen);
		for (var child : screen.children()) {
			List<ClickableWidget> tabs = tabsOf(child);
			for (ClickableWidget tab : tabs) {
				TABS.put(tab, tabs);
			}
			if (child instanceof TextFieldWidget field) {
				int[] placed = FIELDS.get(field);
				if (placed != null && (field.getX() != placed[0] || field.getY() != placed[1])) {
					// the screen laid it out again (resize, returning from a dialog): move it inward again
					field.setX(field.getX() + 7);
					field.setY(field.getY() + 6);
					FIELDS.put(field, new int[] {field.getX(), field.getY()});
				}
				if (placed != null) {
					continue;
				}
				// without vanilla's background the text sits at the box's very edge: move the box inward by vanilla's
				// own padding, Velo's field is drawn around it (where vanilla's box was)
				field.setDrawsBackground(false);
				field.setX(field.getX() + 7);
				field.setY(field.getY() + 6);
				field.setWidth(field.getWidth() - 14);
				field.setHeight(Math.max(8, field.getHeight() - 6));
				FIELDS.put(field, new int[] {field.getX(), field.getY()});
				SKINNED.add(field);
			} else if (isButton(child) || isTitle(child)) {
				SKINNED.add((ClickableWidget) child);
			}
		}
	}

	static boolean isButton(Object widget) {
		//? if <26.1 {
		return widget instanceof net.minecraft.client.gui.widget.PressableWidget;
		//?} else {
		/*return widget instanceof net.minecraft.client.gui.components.AbstractButton;
		*///?}
	}

	/** A screen's heading ("Play Multiplayer", "Select World"). */
	static boolean isTitle(Object widget) {
		//? if <26.1 {
		return widget instanceof net.minecraft.client.gui.widget.TextWidget;
		//?} else {
		/*return widget instanceof net.minecraft.client.gui.components.StringWidget;
		*///?}
	}

	public static void skin(ClickableWidget widget) {
		SKINNED.add(widget);
	}

	/**
	 * What a list screen's button is, for its own drawing on the title's place: {@code order} along the bar (under 0:
	 * the lone way back on the left).
	 */
	record Kind(String icon, String words, boolean iconOnly, boolean danger, boolean main, int order) {
	}

	private static final java.util.Map<String, Kind> KINDS = java.util.Map.ofEntries(
			java.util.Map.entry("gui.back", new Kind("arrow_left", "Back", true, false, false, -1)),
			java.util.Map.entry("gui.cancel", new Kind("arrow_left", "Back", true, false, false, -1)),
			java.util.Map.entry("selectServer.edit", new Kind("sliders", "Edit", true, false, false, 0)),
			java.util.Map.entry("selectWorld.edit", new Kind("sliders", "Edit", true, false, false, 0)),
			java.util.Map.entry("selectWorld.recreate", new Kind("copy", "Re-create", true, false, false, 1)),
			java.util.Map.entry("selectServer.delete", new Kind("trash", "Delete", true, true, false, 2)),
			java.util.Map.entry("selectWorld.delete", new Kind("trash", "Delete", true, true, false, 2)),
			java.util.Map.entry("selectServer.refresh", new Kind("reload", "Refresh", true, false, false, 3)),
			java.util.Map.entry("selectServer.direct", new Kind("link", "Direct", false, false, false, 4)),
			java.util.Map.entry("selectServer.add", new Kind("d_plus", "Add Server", false, false, false, 5)),
			java.util.Map.entry("selectWorld.create", new Kind("d_plus", "New World", false, false, false, 5)),
			java.util.Map.entry("selectServer.select", new Kind("play", "Join Server", false, false, true, 6)),
			java.util.Map.entry("selectWorld.select", new Kind("play", "Play World", false, false, true, 6)));

	static Kind kind(ClickableWidget widget) {
		//? if <26.1 {
		return widget.getMessage().getContent() instanceof net.minecraft.text.TranslatableTextContent said ? KINDS.get(said.getKey()) : null;
		//?} else {
		/*return widget.getMessage().getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents said ? KINDS.get(said.getKey()) : null;
		*///?}
	}

	/** Buttons drawn as the screen's main action (filled with the accent). */
	private static final Set<ClickableWidget> PRIMARY = Collections.newSetFromMap(new WeakHashMap<>());

	public static void primary(ClickableWidget widget) {
		SKINNED.add(widget);
		PRIMARY.add(widget);
	}

	/** Puts a skinned text field so that Velo's field around it fills {@code x, y, w, 20} (call after {@link #skin(Screen)}). */
	public static void place(TextFieldWidget field, int x, int y, int w) {
		field.setX(x + 7);
		field.setY(y + 6);
		field.setWidth(w - 14);
		field.setHeight(14);
		FIELDS.put(field, new int[] {field.getX(), field.getY()});
	}

	/** True when Velo drew {@code widget} itself (vanilla must not); text boxes get their field drawn and vanilla draws the text. */
	public static boolean paint(Object widget, DrawContext context, int mouseX, int mouseY) {
		if (!(widget instanceof ClickableWidget w) || !w.visible) {
			return false;
		}
		if (TABS.containsKey(w)) {
			paintTab(w, context, mouseX, mouseY);
			return true;
		}
		if (!SKINNED.contains(w)) {
			if (!(isButton(w) || isSlider(w)) || ownLook(w) || !autoSkin(net.veloclient.velo.client.util.ClientCompat.currentScreen())) {
				return false;
			}
		}
		if (isSlider(w)) {
			paintSlider(w, context, mouseX, mouseY);
			return true;
		}
		boolean scene = net.veloclient.velo.client.gui.window.MenuScene.available();
		if (w instanceof TextFieldWidget && scene) {
			int fx = w.getX() - 7;
			int fy = w.getY() - 6;
			float r = Math.min(10f, net.veloclient.velo.client.gui.title.TitleKit.radius());
			net.veloclient.velo.client.gui.title.TitleKit.sheet(context, fx, fy, w.getWidth() + 14, w.getHeight() + 6, r, 0xB411131A);
			if (w.isFocused()) {
				VeloDraw.strokeRounded(context, fx, fy, w.getWidth() + 14, w.getHeight() + 6, r, 1f, net.veloclient.velo.client.gui.title.TitleKit.accent());
			}
			return false;
		}
		if (w instanceof TextFieldWidget) {
			int fx = w.getX() - 7;
			int fy = w.getY() - 6;
			int fw = w.getWidth() + 14;
			int fh = w.getHeight() + 6;
			boolean over = mouseX >= fx && mouseX < fx + fw && mouseY >= fy && mouseY < fy + fh;
			VeloStyle.drawInputField(context, fx, fy, fw, fh, w.isFocused(), over);
			return false;
		}
		var shown = net.veloclient.velo.client.util.ClientCompat.currentScreen();
		// only the screen's own heading is a big one: a label over a box ("World Name") is a label
		if (isTitle(w) && scene && shown != null && w.getMessage().getString().equals(shown.getTitle().getString())) {
			String words = MenuKit.plainLabel(w.getMessage().getString(), "");
			float cy = w.getY() + w.getHeight() / 2f;
			float x = SceneColumn.HEADINGS.contains(w) ? w.getX() : w.getX() + w.getWidth() / 2f - words.length() * 4f;
			// the list screens say it the title screen's way
			String said = words.equals("Play Multiplayer") ? "Multiplayer" : words.equals("Select World") ? "Singleplayer" : words;
			net.veloclient.velo.client.gui.title.TitleKit.heading(context, said, x, cy, 0xFFFFFFFF);
			return true;
		}
		if (isTitle(w)) {
			var textRenderer = MinecraftClient.getInstance().textRenderer;
			Text title = MenuKit.uiBold(MenuKit.plainLabel(w.getMessage().getString(), ""));   // never cut: labels are sized to vanilla's narrower font
			MenuKit.text(context, textRenderer, title, w.getX() + (w.getWidth() - MenuKit.width(textRenderer, title)) / 2,
					w.getY() + (w.getHeight() - MenuKit.CAP_UI) / 2, MenuKit.TEXT);
			return true;
		}
		if (scene) {
			Kind kind = kind(w);
			// "Create New World" on the create screen itself: its own words, filled, not the list's "+ New World"
			//? if <26.1 {
			boolean creating = shown instanceof net.minecraft.client.gui.screen.world.CreateWorldScreen;
			//?} else {
			/*boolean creating = shown instanceof net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
			*///?}
			boolean create = creating && kind != null && kind.words().equals("New World");
			if (create) {
				kind = null;
			}
			if (kind != null) {
				net.veloclient.velo.client.gui.title.TitleKit.button(context, w, kind.words(), kind.icon(), kind.iconOnly() && w.getWidth() <= 34,
						kind.danger(), mouseX, mouseY, kind.main());
			} else {
				net.veloclient.velo.client.gui.title.TitleKit.button(context, w, MenuKit.plainLabel(w.getMessage().getString(), ""), mouseX, mouseY, create || PRIMARY.contains(w));
			}
			return true;
		}
		boolean hovered = w.active && (w.isMouseOver(mouseX, mouseY) || w.isFocused());
		float t = MenuKit.hover(w, hovered);
		int x = w.getX();
		int y = w.getY();
		int width = w.getWidth();
		int height = w.getHeight();
		float r = Math.min(height / 2f, 7f);
		boolean primary = PRIMARY.contains(w) && w.active;
		int fill = !w.active ? 0x400E0E12 : primary
				? net.veloclient.velo.client.gui.widget.VeloAnim.lerpArgb((MenuKit.accent() & 0x00FFFFFF) | 0xD9000000, MenuKit.accent() | 0xFF000000, t)
				: net.veloclient.velo.client.gui.widget.VeloAnim.lerpArgb(0x8C141418, 0xB2262630, t);
		VeloDraw.fillRounded(context, x, y, width, height, r, fill);
		if (!primary) {
			VeloDraw.strokeRounded(context, x, y, width, height, r, 1f, !w.active ? 0x14FFFFFF
					: net.veloclient.velo.client.gui.widget.VeloAnim.lerpArgb(0x26FFFFFF, (MenuKit.accent() & 0x00FFFFFF) | 0xCC000000, t));
		}
		var textRenderer = MinecraftClient.getInstance().textRenderer;
		// Velo's UI font like every other Velo menu (the label's own colours / formatting don't carry over)
		Text label = MenuKit.fit(textRenderer, primary ? MenuKit.uiBold(MenuKit.plainLabel(w.getMessage().getString(), ""))
				: MenuKit.ui(MenuKit.plainLabel(w.getMessage().getString(), "")), width - 10);
		int color = !w.active ? MenuKit.TEXT_3 : primary ? MenuKit.onAccent() | 0xFF000000 : MenuKit.TEXT;
		MenuKit.text(context, textRenderer, label, x + (width - MenuKit.width(textRenderer, label)) / 2, y + (height - MenuKit.CAP_UI) / 2, color);
		return true;
	}
}
