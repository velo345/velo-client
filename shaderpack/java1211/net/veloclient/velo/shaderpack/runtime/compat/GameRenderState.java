package net.veloclient.velo.shaderpack.runtime.compat;

import net.minecraft.block.enums.CameraSubmersionType;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.math.Vec3d;
import net.veloclient.velo.client.modules.rendering.VkPackFrame;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/**
 * 26.x's extracted frame state as the shader pack runtime reads it, filled on 1.21.11 from the game and from what
 * VkPackFramesMixin captured at the level draw (VkPackFrame: view rotation, projection, fog colour). The fog distances
 * are vanilla's render-distance fog worked out from the view distance.
 */
public final class GameRenderState {

	private static final GameRenderState INSTANCE = new GameRenderState();

	public final Level levelRenderState = new Level();
	public final Window windowRenderState = new Window();

	private GameRenderState() {
	}

	public static GameRenderState get() {
		MinecraftClient mc = MinecraftClient.getInstance();
		Camera cam = INSTANCE.levelRenderState.cameraRenderState;
		var camera = mc.gameRenderer.getCamera();
		cam.pos = camera.getCameraPos();
		cam.fogType = camera.getSubmersionType();
		cam.viewRotationMatrix.set(VkPackFrame.VIEW);
		cam.projectionMatrix.set(VkPackFrame.PROJECTION);
		cam.hudFov = mc.options.getFov().getValue();
		cam.fogData.color.set(VkPackFrame.FOG_COLOR);
		float end = mc.options.getClampedViewDistance() * 16f;
		cam.fogData.renderDistanceEnd = end;
		cam.fogData.renderDistanceStart = Math.max(0f, end - Math.max(4f, Math.min(64f, end / 10f)));
		var fb = mc.getFramebuffer();
		INSTANCE.windowRenderState.width = fb.textureWidth;
		INSTANCE.windowRenderState.height = fb.textureHeight;
		return INSTANCE;
	}

	public static final class Level {
		public final Camera cameraRenderState = new Camera();
	}

	public static final class Camera {
		public Vec3d pos = Vec3d.ZERO;
		public CameraSubmersionType fogType = CameraSubmersionType.NONE;
		public final Matrix4f viewRotationMatrix = new Matrix4f();
		public final Matrix4f projectionMatrix = new Matrix4f();
		public float hudFov = 70f;
		public final Fog fogData = new Fog();
	}

	public static final class Fog {
		public final Vector4f color = new Vector4f();
		public float renderDistanceStart;
		public float renderDistanceEnd;
	}

	public static final class Window {
		public int width;
		public int height;
	}
}
