package net.veloclient.velo.client.modules.performance;

// The version-dependent half of TerrainOcclusion: which depth buffer, how it is reduced to tiles and read back.
// The tiles always come out the same way: row after row, two floats per tile (farthest, nearest), reversed depth.

//? if >=1.21.1 {
//? if >=26.3 {
/*import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
*///?} else if >=26.2 {
/*import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.BindGroupLayout;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
*///?} else if >=26.1 {
/*import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.textures.TextureFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
*///?} else if >=1.21.11 {
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.textures.TextureFormat;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.util.Identifier;
//?}

final class OcclusionGpu {

	private OcclusionGpu() {
	}

	//? if >=26.2 {
	/*private static RenderPipeline pipeline;
	private static GpuTexture tiles;
	private static GpuTextureView tilesView;
	private static GpuBuffer readback;

	static boolean supported() {
		return RenderSystem.getDevice().getDeviceInfo().isZZeroToOne();
	}

	static Object level() {
		return Minecraft.getInstance().level;
	}

	static boolean foreignView(double x, double y, double z) {
		var eye = Minecraft.getInstance().gameRenderer.mainCamera().position();
		double dx = eye.x - x, dy = eye.y - y, dz = eye.z - z;
		return dx * dx + dy * dy + dz * dz > 1.0e-4;
	}

	static int[] depthSize() {
		var depth = Minecraft.getInstance().gameRenderer.mainRenderTarget().getDepthTextureView();
		return depth == null ? null : new int[] {depth.getWidth(0), depth.getHeight(0)};
	}

	// the depth is reversed already
	static void toReversedDepth(float[] viewProjection) {
	}

	static void capture(int tilesX, int tilesY, java.util.function.BiConsumer<java.nio.ByteBuffer, AutoCloseable> ready) {
		resize(tilesX, tilesY);
		var depth = Minecraft.getInstance().gameRenderer.mainRenderTarget().getDepthTextureView();
		var encoder = RenderSystem.getDevice().createCommandEncoder();
		try (var pass = encoder.createRenderPass(() -> "Velo occlusion tiles", tilesView, java.util.Optional.empty())) {
			bind(pass, depth);
			pass.draw(3, 1, 0, 0);
		}
		GpuBuffer buffer = readback;
		encoder.copyTextureToBuffer(tiles, buffer, 0L, () -> {
			try {
				var view = buffer.map(true, false);
				ready.accept(view.data(), view);
			} catch (Throwable t) {
				ready.accept(null, null);
			}
		}, 0);
	}

	private static void resize(int width, int height) {
		if (pipeline == null) {
			pipeline = RenderPipeline.builder(RenderPipelines.POST_PROCESSING_SNIPPET)
					.withLocation(Identifier.fromNamespaceAndPath("velo-client", "occlusion_tiles"))
					.withVertexShader(Identifier.withDefaultNamespace("core/screenquad"))
					.withFragmentShader(Identifier.fromNamespaceAndPath("velo-client", TILES_SHADER))
					.withBindGroupLayout(depthSampler())
					.withColorTargetState(new ColorTargetState(java.util.Optional.empty(), GpuFormat.RG32_FLOAT, ColorTargetState.WRITE_ALL))
					.build();
		}
		if (tiles != null && tiles.getWidth(0) == width && tiles.getHeight(0) == height) {
			return;
		}
		if (tiles != null) {
			tilesView.close();
			tiles.close();
			readback.close();
		}
		var device = RenderSystem.getDevice();
		tiles = device.createTexture("Velo occlusion tiles", GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_COPY_SRC,
				GpuFormat.RG32_FLOAT, width, height, 1, 1);
		tilesView = device.createTextureView(tiles);
		readback = device.createBuffer(() -> "Velo occlusion readback", GpuBuffer.USAGE_MAP_READ | GpuBuffer.USAGE_COPY_DST,
				width * height * 8L);
	}
	*///?} else if >=26.1 {
	/*private static RenderPipeline pipeline;
	private static GpuTexture tiles;
	private static GpuTextureView tilesView;
	private static GpuBuffer readback;

	// Velo's own Vulkan for 26.1 keeps OpenGL's depth range and image layout, so one way of reading serves both.
	static boolean supported() {
		return true;
	}

	static Object level() {
		return Minecraft.getInstance().level;
	}

	static boolean foreignView(double x, double y, double z) {
		var eye = Minecraft.getInstance().gameRenderer.getMainCamera().position();
		double dx = eye.x - x, dy = eye.y - y, dz = eye.z - z;
		return dx * dx + dy * dy + dz * dz > 1.0e-4;
	}

	static int[] depthSize() {
		var depth = Minecraft.getInstance().getMainRenderTarget().getDepthTextureView();
		return depth == null ? null : new int[] {depth.getWidth(0), depth.getHeight(0)};
	}

	// Ordinary depth, 1 = far. The projection runs from -1 or from 0, as the device asks; either way the stored value d
	// has to read as 1 - d, which is what the shader writes.
	static void toReversedDepth(float[] viewProjection) {
		float scale = RenderSystem.getDevice().isZZeroToOne() ? 1f : 0.5f;
		for (int column = 0; column < 16; column += 4) {
			viewProjection[column + 2] = (viewProjection[column + 3] - viewProjection[column + 2]) * scale;
		}
	}

	// No float colour formats here: two RGBA8 pixels per tile carry the bits of the two floats.
	static void capture(int tilesX, int tilesY, java.util.function.BiConsumer<java.nio.ByteBuffer, AutoCloseable> ready) {
		resize(tilesX * 2, tilesY);
		var depth = Minecraft.getInstance().getMainRenderTarget().getDepthTextureView();
		var encoder = RenderSystem.getDevice().createCommandEncoder();
		try (var pass = encoder.createRenderPass(() -> "Velo occlusion tiles", tilesView, java.util.OptionalInt.empty())) {
			pass.setPipeline(pipeline);
			pass.bindTexture("DepthSampler", depth, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
			pass.draw(0, 3);
		}
		GpuBuffer buffer = readback;
		encoder.copyTextureToBuffer(tiles, buffer, 0L, () -> {
			try {
				var view = RenderSystem.getDevice().createCommandEncoder().mapBuffer(buffer, true, false);
				ready.accept(view.data(), view);
			} catch (Throwable t) {
				ready.accept(null, null);
			}
		}, 0);
	}

	private static void resize(int width, int height) {
		if (pipeline == null) {
			pipeline = RenderPipeline.builder(RenderPipelines.POST_PROCESSING_SNIPPET)
					.withLocation(Identifier.fromNamespaceAndPath("velo-client", "occlusion_tiles"))
					.withVertexShader("core/screenquad")
					.withFragmentShader(Identifier.fromNamespaceAndPath("velo-client", "post/velo_occlusion_tiles_packed"))
					.withSampler("DepthSampler")
					.withColorTargetState(new ColorTargetState(java.util.Optional.empty(), ColorTargetState.WRITE_ALL))
					.build();
		}
		if (tiles != null && tiles.getWidth(0) == width && tiles.getHeight(0) == height) {
			return;
		}
		if (tiles != null) {
			tilesView.close();
			tiles.close();
			readback.close();
		}
		var device = RenderSystem.getDevice();
		tiles = device.createTexture("Velo occlusion tiles", GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_COPY_SRC,
				TextureFormat.RGBA8, width, height, 1, 1);
		tilesView = device.createTextureView(tiles);
		readback = device.createBuffer(() -> "Velo occlusion readback", GpuBuffer.USAGE_MAP_READ | GpuBuffer.USAGE_COPY_DST,
				width * height * 4L);
	}
	*///?} else if >=1.21.11 {
	private static RenderPipeline pipeline;
	private static GpuTexture tiles;
	private static GpuTextureView tilesView;
	private static GpuBuffer readback;

	static boolean supported() {
		return true;
	}

	static Object level() {
		return MinecraftClient.getInstance().world;
	}

	static boolean foreignView(double x, double y, double z) {
		var eye = MinecraftClient.getInstance().gameRenderer.getCamera().getCameraPos();
		double dx = eye.x - x, dy = eye.y - y, dz = eye.z - z;
		return dx * dx + dy * dy + dz * dz > 1.0e-4;
	}

	static int[] depthSize() {
		var depth = MinecraftClient.getInstance().getFramebuffer().getDepthAttachmentView();
		return depth == null ? null : new int[] {depth.getWidth(0), depth.getHeight(0)};
	}

	// OpenGL's depth (near -1, far +1, stored 0..1) as reversed depth: third row becomes (fourth - third) / 2, so a
	// stored value d reads as 1 - d. The shader writes exactly that.
	static void toReversedDepth(float[] viewProjection) {
		for (int column = 0; column < 16; column += 4) {
			viewProjection[column + 2] = (viewProjection[column + 3] - viewProjection[column + 2]) * 0.5f;
		}
	}

	// No float colour formats here: two RGBA8 pixels per tile carry the bits of the two floats.
	static void capture(int tilesX, int tilesY, java.util.function.BiConsumer<java.nio.ByteBuffer, AutoCloseable> ready) {
		resize(tilesX * 2, tilesY);
		var depth = MinecraftClient.getInstance().getFramebuffer().getDepthAttachmentView();
		var encoder = RenderSystem.getDevice().createCommandEncoder();
		try (var pass = encoder.createRenderPass(() -> "Velo occlusion tiles", tilesView, java.util.OptionalInt.empty())) {
			pass.setPipeline(pipeline);
			pass.bindTexture("DepthSampler", depth, RenderSystem.getSamplerCache().get(FilterMode.NEAREST));
			pass.draw(0, 3);
		}
		GpuBuffer buffer = readback;
		encoder.copyTextureToBuffer(tiles, buffer, 0L, () -> {
			try {
				var view = RenderSystem.getDevice().createCommandEncoder().mapBuffer(buffer, true, false);
				ready.accept(view.data(), view);
			} catch (Throwable t) {
				ready.accept(null, null);
			}
		}, 0);
	}

	private static void resize(int width, int height) {
		if (pipeline == null) {
			pipeline = RenderPipeline.builder(RenderPipelines.POST_EFFECT_PROCESSOR_SNIPPET)
					.withLocation(Identifier.of("velo-client", "occlusion_tiles"))
					.withVertexShader("core/screenquad")
					.withFragmentShader(Identifier.of("velo-client", "post/velo_occlusion_tiles_packed"))
					.withSampler("DepthSampler")
					.withoutBlend()
					.withColorWrite(true, true)
					.build();
		}
		if (tiles != null && tiles.getWidth(0) == width && tiles.getHeight(0) == height) {
			return;
		}
		if (tiles != null) {
			tilesView.close();
			tiles.close();
			readback.close();
		}
		var device = RenderSystem.getDevice();
		tiles = device.createTexture("Velo occlusion tiles", GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_COPY_SRC,
				TextureFormat.RGBA8, width, height, 1, 1);
		tilesView = device.createTextureView(tiles);
		readback = device.createBuffer(() -> "Velo occlusion readback", GpuBuffer.USAGE_MAP_READ | GpuBuffer.USAGE_COPY_DST,
				width * height * 4L);
	}
	//?}

	// 26.3: passes take compiled pipelines, samplers are uniforms
	//? if >=26.3 {
	/*private static final String TILES_SHADER = "post/velo_occlusion_tiles_263";

	private static void bind(com.mojang.renderpearl.api.commands.RenderPass pass, GpuTextureView depth) {
		pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline));
		pass.setUniform("DepthSampler", depth, RenderSystem.getSamplerCache().getClampToEdge(com.mojang.renderpearl.api.textures.FilterMode.NEAREST));
	}

	private static BindGroupLayout depthSampler() {
		return BindGroupLayout.builder().withUniform("DepthSampler", com.mojang.renderpearl.api.pipeline.UniformType.COMBINED_IMAGE_SAMPLER).build();
	}
	*///?} else if >=26.2 {
	/*private static final String TILES_SHADER = "post/velo_occlusion_tiles";

	private static void bind(com.mojang.blaze3d.systems.RenderPass pass, GpuTextureView depth) {
		pass.setPipeline(pipeline);
		pass.bindTexture("DepthSampler", depth, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
	}

	private static BindGroupLayout depthSampler() {
		return BindGroupLayout.builder().withSampler("DepthSampler").build();
	}
	*///?}
}
//?}

//? if >=99 {
/*/^* 26.4 is not ported yet: Terrain Occlusion stays off there (vanilla culling). ^/
final class OcclusionGpu {

	private OcclusionGpu() {
	}

	static boolean supported() {
		return false;
	}

	static Object level() {
		return null;
	}

	static boolean foreignView(double x, double y, double z) {
		return false;
	}

	static int[] depthSize() {
		return new int[] {0, 0};
	}

	static void toReversedDepth(float[] viewProjection) {
	}

	static void capture(int tilesX, int tilesY, java.util.function.BiConsumer<java.nio.ByteBuffer, AutoCloseable> ready) {
	}
}
*///?}
