package net.veloclient.velo.client.modules.rendering;

import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector4f;

/**
 * The level draw's matrices and fog colour, captured on 1.21.11 (VkPackFramesMixin) for a shader pack's uniforms - 26.x
 * keeps them in its extracted frame state. Render thread only.
 */
public final class VkPackFrame {

	public static final Matrix4f VIEW = new Matrix4f();
	public static final Matrix4f PROJECTION = new Matrix4f();
	public static final Vector4f FOG_COLOR = new Vector4f();

	private VkPackFrame() {
	}

	public static void capture(Matrix4fc view, Matrix4fc projection, Vector4f fogColor) {
		VIEW.set(view);
		PROJECTION.set(projection);
		if (fogColor != null) {
			FOG_COLOR.set(fogColor);
		}
	}
}
