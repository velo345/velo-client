package net.veloclient.velo.client.gui.widget;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.Identifier;

/** Many textured quads as one GUI element, for screens that draw everything themselves (Rewind Studio). */
public final class MeshPainter {

	private MeshPainter() {
	}

	/** The arrays are kept until the frame is drawn and must not change. */
	public static void quads(DrawContext context, Identifier texture, float[] xy, float[] uv, int[] colors, int count,
			float minX, float minY, float maxX, float maxY) {
		VeloMeshElement.submit(context, texture, xy, uv, colors, count, minX, minY, maxX, maxY);
	}
}
