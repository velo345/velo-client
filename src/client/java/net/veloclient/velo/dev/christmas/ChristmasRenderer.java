package net.veloclient.velo.dev.christmas;

import net.veloclient.velo.client.pvp.PvpCompat;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Hands {@link ChristmasScene}'s quads to the world render after the entities (same hook as the pets). */
public final class ChristmasRenderer {

	private ChristmasRenderer() {
	}

	@FunctionalInterface
	private interface VertexSink {
		void accept(float x, float y, float z, float u, float v, float nx, float ny, float nz, int light);
	}

	private static void emit(ChristmasGeo geo, float ox, float oy, float oz, Matrix4f pose, VertexSink sink) {
		Vector3f p = new Vector3f();
		Vector3f n = new Vector3f();
		float[] d = geo.data;
		for (int face = 0; face < geo.size; face += 4 * ChristmasGeo.STRIDE) {
			pose.transformDirection(d[face + 5], d[face + 6], d[face + 7], n);
			int light = Float.floatToRawIntBits(d[face + 8]);
			for (int i = face; i < face + 4 * ChristmasGeo.STRIDE; i += ChristmasGeo.STRIDE) {
				pose.transformPosition(d[i] + ox, d[i + 1] + oy, d[i + 2] + oz, p);
				sink.accept(p.x, p.y, p.z, d[face + 3], d[face + 4], n.x, n.y, n.z, light);
			}
		}
	}

	//? if <26.1 {
	public static void register() {
		net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents.AFTER_ENTITIES.register(context ->
				submit(context.matrices(), context.commandQueue()));
	}

	private static net.minecraft.util.Identifier palette() {
		return net.minecraft.util.Identifier.of("velo-client", "textures/christmas/palette.png");
	}

	private static void submit(net.minecraft.client.util.math.MatrixStack matrices, net.minecraft.client.render.command.OrderedRenderCommandQueue queue) {
		ChristmasModule m = ChristmasModule.active();
		if (m == null) {
			if (ChristmasScene.ground.size > 0 || ChristmasScene.lit.size > 0 || ChristmasScene.glow.size > 0) {
				ChristmasScene.reset();
			}
			return;
		}
		if (!ChristmasScene.update(m)) {
			return;
		}
		double[] cam = PvpCompat.cameraPos();
		float gx = (float) (ChristmasScene.staticX - cam[0]), gy = (float) -cam[1], gz = (float) (ChristmasScene.staticZ - cam[2]);
		var overlay = net.minecraft.client.render.OverlayTexture.DEFAULT_UV;
		var layer = net.minecraft.client.render.RenderLayers.entityCutoutNoCull(palette());
		if (ChristmasScene.ground.size > 0) {
			queue.submitCustom(matrices, layer, (entry, consumer) -> emit(ChristmasScene.ground, gx, gy, gz, entry.getPositionMatrix(),
					(x, y, z, u, v, nx, ny, nz, light) -> consumer.vertex(x, y, z, 0xFFFFFFFF, u, v, overlay, light, nx, ny, nz)));
		}
		if (ChristmasScene.lit.size > 0) {
			queue.submitCustom(matrices, layer, (entry, consumer) -> emit(ChristmasScene.lit, ChristmasScene.offsetX, ChristmasScene.offsetY, ChristmasScene.offsetZ, entry.getPositionMatrix(),
					(x, y, z, u, v, nx, ny, nz, light) -> consumer.vertex(x, y, z, 0xFFFFFFFF, u, v, overlay, light, nx, ny, nz)));
		}
		if (ChristmasScene.glow.size > 0) {
			queue.submitCustom(matrices, net.minecraft.client.render.RenderLayers.eyes(palette()), (entry, consumer) -> emit(ChristmasScene.glow, ChristmasScene.offsetX, ChristmasScene.offsetY, ChristmasScene.offsetZ,
					entry.getPositionMatrix(), (x, y, z, u, v, nx, ny, nz, light) -> consumer.vertex(x, y, z, 0xFFFFFFFF, u, v, overlay, 0xF000F0, nx, ny, nz)));
		}
	}
	//?} else {
	/*public static void register() {
		net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents.COLLECT_SUBMITS.register(context ->
				submit(context.poseStack(), context.submitNodeCollector()));
	}

	private static net.minecraft.resources.Identifier palette() {
		return net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "textures/christmas/palette.png");
	}

	private static void submit(com.mojang.blaze3d.vertex.PoseStack matrices, net.minecraft.client.renderer.SubmitNodeCollector queue) {
		ChristmasModule m = ChristmasModule.active();
		if (m == null) {
			if (ChristmasScene.ground.size > 0 || ChristmasScene.lit.size > 0 || ChristmasScene.glow.size > 0) {
				ChristmasScene.reset();
			}
			return;
		}
		if (!ChristmasScene.update(m)) {
			return;
		}
		double[] cam = PvpCompat.cameraPos();
		float gx = (float) (ChristmasScene.staticX - cam[0]), gy = (float) -cam[1], gz = (float) (ChristmasScene.staticZ - cam[2]);
		int overlay = net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY;
		var layer = net.minecraft.client.renderer.rendertype.RenderTypes.entityCutout(palette());
		if (ChristmasScene.ground.size > 0) {
			queue.submitCustomGeometry(matrices, layer, (pose, consumer) -> emit(ChristmasScene.ground, gx, gy, gz, new Matrix4f(pose.pose()),
					(x, y, z, u, v, nx, ny, nz, light) -> consumer.addVertex(x, y, z, 0xFFFFFFFF, u, v, overlay, light, nx, ny, nz)));
		}
		if (ChristmasScene.lit.size > 0) {
			queue.submitCustomGeometry(matrices, layer, (pose, consumer) -> emit(ChristmasScene.lit, ChristmasScene.offsetX, ChristmasScene.offsetY, ChristmasScene.offsetZ, new Matrix4f(pose.pose()),
					(x, y, z, u, v, nx, ny, nz, light) -> consumer.addVertex(x, y, z, 0xFFFFFFFF, u, v, overlay, light, nx, ny, nz)));
		}
		if (ChristmasScene.glow.size > 0) {
			queue.submitCustomGeometry(matrices, net.minecraft.client.renderer.rendertype.RenderTypes.eyes(palette()), (pose, consumer) -> emit(ChristmasScene.glow, ChristmasScene.offsetX, ChristmasScene.offsetY, ChristmasScene.offsetZ,
					new Matrix4f(pose.pose()), (x, y, z, u, v, nx, ny, nz, light) -> consumer.addVertex(x, y, z, 0xFFFFFFFF, u, v, overlay, 0xF000F0, nx, ny, nz)));
		}
	}
	*///?}
}
