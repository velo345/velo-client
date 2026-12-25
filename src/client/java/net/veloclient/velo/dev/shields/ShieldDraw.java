package net.veloclient.velo.dev.shields;

import org.joml.Matrix3f;
import org.joml.Matrix4f;

/**
 * Draws a shield skin in place of the vanilla shield model: called by the shield renderer's mixin with the matrices
 * the vanilla model would get (hand, blocking pose, first and third person are all in them already). The model space
 * is the vanilla shield's turned half round its up axis, so the skin's front (north) is where the banner side is.
 */
public final class ShieldDraw {

	private ShieldDraw() {
	}

	/** The handle carried in the shield's render data ({@code repairCost}: a boxed repair-cost component or null), or 0. */
	public static int handleOf(Integer repairCost) {
		return repairCost != null && (repairCost & 0xFFFF0000) == ShieldCosmetics.HANDLE_MAGIC ? repairCost & 0xFFFF : 0;
	}

	//? if <26.1 {
	/** False when the skin isn't loaded yet (draw the vanilla shield then). {@code tint}: ARGB over the base (0 = none). */
	public static boolean draw(net.minecraft.client.util.math.MatrixStack matrices, net.minecraft.client.render.command.OrderedRenderCommandQueue queue,
			int light, int overlay, int handle, int tint) {
		String id = ShieldCosmetics.idOfHandle(handle);
		ShieldArt art = id == null ? null : ShieldArt.get(id);
		if (art == null) {
			return false;
		}
		int color = tint == 0 ? 0xFFFFFFFF : 0xFF000000 | tint;
		matrices.push();
		matrices.scale(-1f, 1f, -1f);
		var layer = net.minecraft.client.render.RenderLayers.entityCutoutNoCull(art.base);
		queue.submitCustom(matrices, layer, (entry, consumer) -> art.emit(new Matrix4f(entry.getPositionMatrix()), new Matrix3f(entry.getNormalMatrix()), false,
				(x, y, z, u, v, nx, ny, nz) -> consumer.vertex(x, y, z, color, u, v, overlay, light, nx, ny, nz)));
		if (art.glow != null) {
			var glowLayer = net.minecraft.client.render.RenderLayers.eyes(art.glow);
			queue.submitCustom(matrices, glowLayer, (entry, consumer) -> art.emit(new Matrix4f(entry.getPositionMatrix()), new Matrix3f(entry.getNormalMatrix()), true,
					(x, y, z, u, v, nx, ny, nz) -> consumer.vertex(x, y, z, 0xFFFFFFFF, u, v, overlay, 0xF000F0, nx, ny, nz)));
		}
		matrices.pop();
		return true;
	}
	//?} else {
	/*public static boolean draw(com.mojang.blaze3d.vertex.PoseStack matrices, net.minecraft.client.renderer.SubmitNodeCollector queue,
			int light, int overlay, int handle, int tint) {
		String id = ShieldCosmetics.idOfHandle(handle);
		ShieldArt art = id == null ? null : ShieldArt.get(id);
		if (art == null) {
			return false;
		}
		int color = tint == 0 ? 0xFFFFFFFF : 0xFF000000 | tint;
		matrices.pushPose();
		// 26.x applies the vanilla shield's (1, -1, -1) before submit() (1.21.x does it inside render()): undo it, then the half turn
		matrices.scale(-1f, -1f, 1f);
		var layer = net.minecraft.client.renderer.rendertype.RenderTypes.entityCutout(art.base);
		queue.submitCustomGeometry(matrices, layer, (pose2, consumer) -> art.emit(new Matrix4f(pose2.pose()), new Matrix3f(pose2.normal()), false,
				(x, y, z, u, v, nx, ny, nz) -> consumer.addVertex(x, y, z, color, u, v, overlay, light, nx, ny, nz)));
		if (art.glow != null) {
			var glowLayer = net.minecraft.client.renderer.rendertype.RenderTypes.eyes(art.glow);
			queue.submitCustomGeometry(matrices, glowLayer, (pose2, consumer) -> art.emit(new Matrix4f(pose2.pose()), new Matrix3f(pose2.normal()), true,
					(x, y, z, u, v, nx, ny, nz) -> consumer.addVertex(x, y, z, 0xFFFFFFFF, u, v, overlay, 0xF000F0, nx, ny, nz)));
		}
		matrices.popPose();
		return true;
	}
	*///?}
}
