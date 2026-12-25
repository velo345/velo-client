package net.veloclient.velo.client.modules.rendering;

/**
 * Velo Shaders Low's grade without a post chain: the chain cost a frame graph per frame plus two full-screen draws
 * (grade into a swap target, blit back). Here: one copy of the frame (a transfer, no draw) and the same grade shader
 * ({@code post/velo_composite}) drawn straight into the main target. Any problem: the chain again
 * ({@code -Dvelo.gradeChain=true} forces it for A/B).
 */
//? if >=26.2 && <26.3 {
/*public final class VeloDirectGrade {

	private static com.mojang.blaze3d.pipeline.RenderPipeline pipeline;
	private static com.mojang.blaze3d.textures.GpuTexture copy;
	private static com.mojang.blaze3d.textures.GpuTextureView copyView;
	private static net.minecraft.client.renderer.MappableRingBuffer info;
	private static boolean failed;

	private VeloDirectGrade() {
	}

	// true when the grade was drawn; false: use the chain
	public static boolean run(com.mojang.blaze3d.pipeline.RenderTarget main) {
		if (failed || Boolean.getBoolean("velo.gradeChain")) {
			return false;
		}
		try {
			var device = com.mojang.blaze3d.systems.RenderSystem.getDevice();
			if (pipeline == null) {
				pipeline = com.mojang.blaze3d.pipeline.RenderPipeline.builder(net.minecraft.client.renderer.RenderPipelines.POST_PROCESSING_SNIPPET)
						.withLocation(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "velo_direct_grade"))
						.withVertexShader("core/screenquad")
						.withFragmentShader("post/velo_composite")
						.withBindGroupLayout(com.mojang.blaze3d.pipeline.BindGroupLayout.builder().withSampler("InSampler").withSampler("BloomSampler")
								.withUniform("SamplerInfo", com.mojang.blaze3d.shaders.UniformType.UNIFORM_BUFFER).build())
						.build();
				info = new net.minecraft.client.renderer.MappableRingBuffer(() -> "Velo direct grade info",
						com.mojang.blaze3d.buffers.GpuBuffer.USAGE_UNIFORM | com.mojang.blaze3d.buffers.GpuBuffer.USAGE_MAP_WRITE, 32);
			}
			// after a resource reload the cache is empty again: a map lookup when present
			if (!device.precompilePipeline(pipeline, null).isValid()) {
				throw new IllegalStateException("velo_composite doesn't compile as a direct pass");
			}
			int w = main.width, h = main.height;
			if (copy == null || copy.getWidth(0) != w || copy.getHeight(0) != h || copy.getFormat() != main.getColorTexture().getFormat()) {
				close();
				copy = device.createTexture("Velo direct grade input", com.mojang.blaze3d.textures.GpuTexture.USAGE_TEXTURE_BINDING
						| com.mojang.blaze3d.textures.GpuTexture.USAGE_COPY_DST, main.getColorTexture().getFormat(), w, h, 1, 1);
				copyView = device.createTextureView(copy);
			}
			var encoder = device.createCommandEncoder();
			encoder.copyTextureToTexture(main.getColorTexture(), copy, 0, 0, 0, 0, 0, w, h);
			info.rotate();
			try (var view = info.currentBuffer().map(false, true)) {
				java.nio.ByteBuffer data = view.data().order(java.nio.ByteOrder.nativeOrder());
				data.putFloat(0, w).putFloat(4, h).putFloat(8, w).putFloat(12, h).putFloat(16, 16f).putFloat(20, 9f);
			}
			var nearest = com.mojang.blaze3d.systems.RenderSystem.getSamplerCache().getClampToEdge(com.mojang.blaze3d.textures.FilterMode.NEAREST);
			try (var pass = encoder.createRenderPass(() -> "Velo direct grade", main.getColorTextureView(), java.util.Optional.empty())) {
				pass.setPipeline(pipeline);
				com.mojang.blaze3d.systems.RenderSystem.bindDefaultUniforms(pass);
				pass.setUniform("SamplerInfo", info.currentBuffer());
				pass.bindTexture("InSampler", copyView, nearest);
				// Low has no bloom (its strength is 0): any texture will do
				pass.bindTexture("BloomSampler", copyView, nearest);
				pass.draw(3, 1, 0, 0);
			}
			return true;
		} catch (Throwable t) {
			failed = true;
			net.veloclient.velo.VeloClient.LOGGER.warn("Velo Shaders: direct grade failed - back to the grade chain", t);
			return false;
		}
	}

	private static void close() {
		if (copyView != null) {
			copyView.close();
			copy.close();
			copyView = null;
			copy = null;
		}
	}
}
*///?} else {
public final class VeloDirectGrade {

	private VeloDirectGrade() {
	}

	public static boolean run(Object main) {
		return false;
	}
}
//?}
