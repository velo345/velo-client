package net.veloclient.velo.shaderpack.runtime.compat;

import org.joml.Matrix4f;

/** 26.x's perspective projection helper, for the shader pack runtime on 1.21.11 (GL clip depth, as the game's). */
public final class Projection {

	private final Matrix4f matrix = new Matrix4f();

	public void setupPerspective(float near, float far, float fovDegrees, int width, int height) {
		matrix.setPerspective((float) Math.toRadians(fovDegrees), width / (float) Math.max(height, 1), near, far);
	}

	public Matrix4f getMatrix(Matrix4f dest) {
		return dest.set(matrix);
	}
}
