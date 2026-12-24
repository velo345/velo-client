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

	/** Every button and text box of {@code screen} gets the Velo look (call after the screen built its widgets). */
	public static void skin(Screen screen) {
		for (var child : screen.children()) {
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
		if (!(widget instanceof ClickableWidget w) || !SKINNED.contains(w) || !w.visible) {
			return false;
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
					w.getY() + (w.getHeight() - 8) / 2, MenuKit.TEXT);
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
		MenuKit.text(context, textRenderer, label, x + (width - MenuKit.width(textRenderer, label)) / 2, y + (height - 8) / 2, color);
		return true;
	}
}
