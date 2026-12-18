package net.veloclient.velo.client.compat;

/** 26.4: container slots are widgets; this unwraps the Slot behind one. */
//? if >=26.4 {
/*public final class SlotCompat {
	private SlotCompat() {
	}

	public static net.minecraft.world.inventory.Slot slot(net.minecraft.client.gui.components.inventory.SlotWidget widget) {
		return widget == null ? null : widget.slot();
	}
}
*///?} else {
public final class SlotCompat {
	private SlotCompat() {
	}
}
//?}
