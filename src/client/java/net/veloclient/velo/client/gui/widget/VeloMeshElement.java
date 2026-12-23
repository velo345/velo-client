package net.veloclient.velo.client.gui.widget;

//? if >=1.21.5 {
import com.mojang.blaze3d.pipeline.RenderPipeline;
//?}
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.Identifier;
import org.joml.Matrix3x2f;
import org.joml.Matrix3x2fc;
//? if >=1.21.5 && <26.1 {
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.ScreenRect;
import net.minecraft.client.gui.render.state.SimpleGuiElementRenderState;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.texture.TextureSetup;
//?}
//? if >=26.1 {
/*import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
*///?}

/**
 * Many textured, tinted quads of one texture as ONE GUI element (the textured twin of {@link VeloShapeElement}):
 * what {@link ModelScene} draws real 3D models with, flat, without an offscreen render target. The arrays are
 * kept by reference, so they must not change after they were submitted.
 */
//? if <1.21.2 {
/*/^* 1.21.1: no GUI render states - the quads go straight out with the current matrix. ^/
final class VeloMeshElement {

	static void submit(DrawContext context, Identifier texture, float[] xy, float[] uv, int[] colors, int quadCount,
			float minX, float minY, float maxX, float maxY) {
		context.draw();
		org.joml.Matrix4f matrix = context.getMatrices().peek().getPositionMatrix();
		com.mojang.blaze3d.systems.RenderSystem.setShaderTexture(0, texture);
		com.mojang.blaze3d.systems.RenderSystem.setShader(net.minecraft.client.render.GameRenderer::getPositionTexColorProgram);
		com.mojang.blaze3d.systems.RenderSystem.enableBlend();
		net.minecraft.client.render.BufferBuilder buffer = net.minecraft.client.render.Tessellator.getInstance().begin(
				net.minecraft.client.render.VertexFormat.DrawMode.QUADS, net.minecraft.client.render.VertexFormats.POSITION_TEXTURE_COLOR);
		for (int v = 0; v < quadCount * 4; v++) {
			buffer.vertex(matrix, xy[v * 2], xy[v * 2 + 1], 0).texture(uv[v * 2], uv[v * 2 + 1]).color(colors[v]);
		}
		net.minecraft.client.render.BufferRenderer.drawWithGlobalProgram(buffer.end());
	}
}
*///?} else if <1.21.5 {
/*/^* 1.21.4: no GUI render states - the quads go into the GUI buffer with the current matrix. ^/
final class VeloMeshElement {

	static void submit(DrawContext context, Identifier texture, float[] xy, float[] uv, int[] colors, int quadCount,
			float minX, float minY, float maxX, float maxY) {
		org.joml.Matrix4f matrix = context.getMatrices().peek().getPositionMatrix();
		context.draw(consumers -> {
			net.minecraft.client.render.VertexConsumer vertices = consumers.getBuffer(net.minecraft.client.render.RenderLayer.getGuiTextured(texture));
			for (int v = 0; v < quadCount * 4; v++) {
				vertices.vertex(matrix, xy[v * 2], xy[v * 2 + 1], 0).texture(uv[v * 2], uv[v * 2 + 1]).color(colors[v]);
			}
		});
	}
}
*///?} else if <26.1 {
record VeloMeshElement(Matrix3x2fc pose, TextureSetup textureSetup, float[] xy, float[] uv, int[] colors, int quadCount,
		ScreenRect scissorArea, ScreenRect bounds) implements SimpleGuiElementRenderState {

	static void submit(DrawContext context, Identifier texture, float[] xy, float[] uv, int[] colors, int quadCount,
			float minX, float minY, float maxX, float maxY) {
		Matrix3x2f pose = new Matrix3x2f(context.getMatrices());
		ScreenRect scissor = context.scissorStack.peekLast();
		int left = (int) Math.floor(minX);
		int top = (int) Math.floor(minY);
		ScreenRect bounds = new ScreenRect(left, top, (int) Math.ceil(maxX) - left, (int) Math.ceil(maxY) - top).transformEachVertex(pose);
		if (scissor != null) {
			bounds = scissor.intersection(bounds);
		}
		if (bounds == null) {
			return;
		}
		var held = MinecraftClient.getInstance().getTextureManager().getTexture(texture);
		//? if <1.21.11 {
		/*TextureSetup setup = TextureSetup.withoutGlTextureSampler(held.getGlTextureView());
		*///?} else {
		TextureSetup setup = TextureSetup.of(held.getGlTextureView(), held.getSampler());
		//?}
		context.state.addSimpleElement(new VeloMeshElement(pose, setup, xy, uv, colors, quadCount, scissor, bounds));
	}

	@Override
	public void setupVertices(VertexConsumer vertices) {
		Matrix3x2f matrix = new Matrix3x2f(pose);
		for (int v = 0; v < quadCount * 4; v++) {
			vertices.vertex(matrix, xy[v * 2], xy[v * 2 + 1]).texture(uv[v * 2], uv[v * 2 + 1]).color(colors[v]);
		}
	}

	@Override
	public RenderPipeline pipeline() {
		return RenderPipelines.GUI_TEXTURED;
	}
}
//?} else {
/*record VeloMeshElement(Matrix3x2fc pose, TextureSetup textureSetup, float[] xy, float[] uv, int[] colors, int quadCount,
		ScreenRectangle scissorArea, ScreenRectangle bounds) implements GuiElementRenderState {

	static void submit(DrawContext context, Identifier texture, float[] xy, float[] uv, int[] colors, int quadCount,
			float minX, float minY, float maxX, float maxY) {
		Matrix3x2f pose = new Matrix3x2f(context.getMatrices());
		ScreenRectangle scissor = context.scissorStack.peek();
		int left = (int) Math.floor(minX);
		int top = (int) Math.floor(minY);
		ScreenRectangle bounds = new ScreenRectangle(left, top, (int) Math.ceil(maxX) - left, (int) Math.ceil(maxY) - top).transformMaxBounds(pose);
		if (scissor != null) {
			bounds = scissor.intersection(bounds);
		}
		if (bounds == null) {
			return;
		}
		var held = MinecraftClient.getInstance().getTextureManager().getTexture(texture);
		TextureSetup setup = TextureSetup.singleTexture(held.getTextureView(), held.getSampler());
		context.guiRenderState.addGuiElement(new VeloMeshElement(pose, setup, xy, uv, colors, quadCount, scissor, bounds));
	}

	@Override
	public void buildVertices(VertexConsumer vertices) {
		for (int v = 0; v < quadCount * 4; v++) {
			vertices.addVertexWith2DPose(pose, xy[v * 2], xy[v * 2 + 1]).setUv(uv[v * 2], uv[v * 2 + 1]).setColor(colors[v]);
		}
	}

	@Override
	public RenderPipeline pipeline() {
		return RenderPipelines.GUI_TEXTURED;
	}
}
*///?}
