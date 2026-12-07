package net.veloclient.velo.client.util;

/**
 * The order the GUI renderer sorts each layer's elements in (scissor area, then pipeline, then texture - so draws that
 * can share one batch end up next to each other), without the boxing: vanilla's comparator chain boxes an Integer
 * for every scissor edge it compares and hashes the texture setup record on every comparison, and the sort showed at
 * ~10% of the render thread with a long tab list or chat. This one compares plain ints, same keys in the same order
 * (null scissor and null texture first), so the sorted list - and the picture - is identical. Off with
 * {@code -Dvelo.noGuiSortCompare}.
 */
public final class GuiElementOrder {

	public static final boolean ON = !Boolean.getBoolean("velo.noGuiSortCompare");
	/** {@code -Dvelo.perfAB=sortcmp}: vanilla's comparator in the odd seconds, for the in-run A/B. */
	public static final boolean AB = PerfAB.listed("sortcmp");

	private GuiElementOrder() {
	}

	//? if <1.21.11 {
	/*// 1.21.10 and older: no GUI render state sort worth replacing (1.21.11's names differ)
	*///?} else if <26.1 {
	public static final java.util.Comparator<net.minecraft.client.gui.render.state.SimpleGuiElementRenderState> COMPARATOR = GuiElementOrder::compare;

	private static int compare(net.minecraft.client.gui.render.state.SimpleGuiElementRenderState a, net.minecraft.client.gui.render.state.SimpleGuiElementRenderState b) {
		net.minecraft.client.gui.ScreenRect sa = a.scissorArea();
		net.minecraft.client.gui.ScreenRect sb = b.scissorArea();
		if (sa != sb) {
			if (sa == null) {
				return -1;
			}
			if (sb == null) {
				return 1;
			}
			int c = Integer.compare(sa.getTop(), sb.getTop());
			if (c == 0) {
				c = Integer.compare(sa.getBottom(), sb.getBottom());
			}
			if (c == 0) {
				c = Integer.compare(sa.getLeft(), sb.getLeft());
			}
			if (c == 0) {
				c = Integer.compare(sa.getRight(), sb.getRight());
			}
			if (c != 0) {
				return c;
			}
		}
		var pa = a.pipeline();
		var pb = b.pipeline();
		if (pa != pb) {
			int c = Integer.compare(pa.getSortKey(), pb.getSortKey());
			if (c != 0) {
				return c;
			}
		}
		var ta = a.textureSetup();
		var tb = b.textureSetup();
		if (ta == tb) {
			return 0;
		}
		if (ta == null) {
			return -1;
		}
		if (tb == null) {
			return 1;
		}
		return Integer.compare(ta.getSortKey(), tb.getSortKey());
	}
	//?} else {
	/*public static final java.util.Comparator<net.minecraft.client.renderer.state.gui.GuiElementRenderState> COMPARATOR = GuiElementOrder::compare;

	private static int compare(net.minecraft.client.renderer.state.gui.GuiElementRenderState a, net.minecraft.client.renderer.state.gui.GuiElementRenderState b) {
		net.minecraft.client.gui.navigation.ScreenRectangle sa = a.scissorArea();
		net.minecraft.client.gui.navigation.ScreenRectangle sb = b.scissorArea();
		if (sa != sb) {
			if (sa == null) {
				return -1;
			}
			if (sb == null) {
				return 1;
			}
			int c = Integer.compare(sa.top(), sb.top());
			if (c == 0) {
				c = Integer.compare(sa.bottom(), sb.bottom());
			}
			if (c == 0) {
				c = Integer.compare(sa.left(), sb.left());
			}
			if (c == 0) {
				c = Integer.compare(sa.right(), sb.right());
			}
			if (c != 0) {
				return c;
			}
		}
		var pa = a.pipeline();
		var pb = b.pipeline();
		if (pa != pb) {
			int c = Integer.compare(pa.getSortKey(), pb.getSortKey());
			if (c != 0) {
				return c;
			}
		}
		var ta = a.textureSetup();
		var tb = b.textureSetup();
		if (ta == tb) {
			return 0;
		}
		if (ta == null) {
			return -1;
		}
		if (tb == null) {
			return 1;
		}
		return Integer.compare(ta.getSortKey(), tb.getSortKey());
	}
	*///?}
}
