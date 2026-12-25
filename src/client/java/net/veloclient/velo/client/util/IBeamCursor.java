package net.veloclient.velo.client.util;

import net.minecraft.client.gui.DrawContext;

/** The text (I-beam) mouse cursor over text inputs Velo draws itself (1.21.10+; 1.21.1 has no cursor API). */
public final class IBeamCursor {

	private IBeamCursor() {
	}

	private static boolean asked;

	/** Whether an I-beam was asked for since the last call - a replayed menu frame has to ask again. */
	public static boolean takeAsked() {
		boolean was = asked;
		asked = false;
		return was;
	}

	public static void ibeam(DrawContext context) {
		asked = true;
		//? if >=1.21.10 && <26.1 {
		context.setCursor(net.minecraft.client.gui.cursor.StandardCursors.IBEAM);
		//?} else if >=26.1 {
		/*context.requestCursor(com.mojang.blaze3d.platform.cursor.CursorTypes.IBEAM);
		*///?}
	}
}
