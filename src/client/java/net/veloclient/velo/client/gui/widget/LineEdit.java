package net.veloclient.velo.client.gui.widget;

import net.veloclient.velo.client.util.Keys;

/**
 * Caret and selection for a text input Velo draws itself: arrows, Home/End, shift to select, ctrl+A/C/X/V,
 * ctrl+Backspace/Delete/arrows for whole words. The text stays in the owner's {@link StringBuilder}.
 */
public final class LineEdit {

	private final StringBuilder text;
	private int caret;
	private int anchor;
	private long touched;

	public LineEdit(StringBuilder text) {
		this.text = text;
		end();
	}

	/** Caret to the end, nothing selected. */
	public void end() {
		caret = anchor = text.length();
		touched = System.currentTimeMillis();
	}

	public int caret() {
		return clamp(caret);
	}

	public int start() {
		return Math.min(clamp(caret), clamp(anchor));
	}

	public int stop() {
		return Math.max(clamp(caret), clamp(anchor));
	}

	/** Puts the caret at {@code index}; {@code select} keeps the other end of the selection where it is. */
	public void place(int index, boolean select) {
		caret = clamp(index);
		if (!select) {
			anchor = caret;
		}
		touched = System.currentTimeMillis();
	}

	/** The blinking caret: solid for a moment after anything happened to it. */
	public boolean caretVisible() {
		long since = System.currentTimeMillis() - touched;
		return since < 500 || (since / 530) % 2 == 1;
	}

	public void insert(String s) {
		int from = start();
		text.replace(from, stop(), s);
		place(from + s.length(), false);
	}

	/** True when the key was an editing key (Enter and Escape stay with the caller). */
	public boolean key(int key) {
		boolean ctrl = Keys.isKeyDown(Keys.LEFT_CONTROL) || Keys.isKeyDown(Keys.RIGHT_CONTROL);
		boolean shift = Keys.isKeyDown(Keys.LEFT_SHIFT) || Keys.isKeyDown(Keys.RIGHT_SHIFT);
		int at = caret();
		boolean selected = start() != stop();
		if (key == Keys.LEFT) {
			place(selected && !shift ? start() : ctrl ? wordLeft(at) : at - 1, shift);
		} else if (key == Keys.RIGHT) {
			place(selected && !shift ? stop() : ctrl ? wordRight(at) : at + 1, shift);
		} else if (key == Keys.HOME) {
			place(0, shift);
		} else if (key == Keys.END) {
			place(text.length(), shift);
		} else if (key == Keys.BACKSPACE || key == Keys.DELETE) {
			if (!selected) {
				anchor = clamp(key == Keys.BACKSPACE ? ctrl ? wordLeft(at) : at - 1 : ctrl ? wordRight(at) : at + 1);
			}
			insert("");
		} else if (ctrl && key == Keys.letter('A')) {
			anchor = 0;
			caret = text.length();
			touched = System.currentTimeMillis();
		} else if (ctrl && (key == Keys.letter('C') || key == Keys.letter('X'))) {
			if (selected) {
				//? if <26.1 {
				net.minecraft.client.MinecraftClient.getInstance().keyboard.setClipboard(text.substring(start(), stop()));
				//?} else {
				/*net.minecraft.client.Minecraft.getInstance().keyboardHandler.setClipboard(text.substring(start(), stop()));
				*///?}
				if (key == Keys.letter('X')) {
					insert("");
				}
			}
		} else if (ctrl && key == Keys.letter('V')) {
			//? if <26.1 {
			String clip = net.minecraft.client.MinecraftClient.getInstance().keyboard.getClipboard();
			//?} else {
			/*String clip = net.minecraft.client.Minecraft.getInstance().keyboardHandler.getClipboard();
			*///?}
			if (clip != null) {
				insert(clip.replaceAll("[\\r\\n\\t]", " "));
			}
		} else {
			return false;
		}
		return true;
	}

	private int wordLeft(int i) {
		while (i > 0 && text.charAt(i - 1) == ' ') {
			i--;
		}
		while (i > 0 && text.charAt(i - 1) != ' ') {
			i--;
		}
		return i;
	}

	private int wordRight(int i) {
		while (i < text.length() && text.charAt(i) != ' ') {
			i++;
		}
		while (i < text.length() && text.charAt(i) == ' ') {
			i++;
		}
		return i;
	}

	private int clamp(int i) {
		return Math.max(0, Math.min(text.length(), i));
	}
}
