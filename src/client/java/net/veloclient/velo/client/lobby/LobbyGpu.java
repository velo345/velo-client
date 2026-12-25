package net.veloclient.velo.client.lobby;

// The lobby's version-dependent GPU calls: 26.2's own API, 26.3 (renderpearl: no withSampler, compiled pipelines, setUniform for
// textures) and 26.4 (the pass has a layout, pipelines compile for its subpass). Everything else lives in SceneView.
//? if >=26.4 {
/*final class LobbyGpu {
	private LobbyGpu() {
	}

	private static final com.mojang.blaze3d.vertex.VertexFormat FORMAT = com.mojang.blaze3d.vertex.VertexFormat.builder(0)
			.addAttribute("Position", com.mojang.renderpearl.api.GpuFormat.RGB32_FLOAT)
			.addAttribute("Color", com.mojang.renderpearl.api.GpuFormat.RGBA8_UNORM)
			.addAttribute("UV0", com.mojang.renderpearl.api.GpuFormat.RG32_FLOAT)
			.addAttribute("Baked", com.mojang.renderpearl.api.GpuFormat.RGBA8_UNORM)
			.addAttribute("Normal", com.mojang.renderpearl.api.GpuFormat.RGBA8_SNORM)
			.build();

	private static com.mojang.blaze3d.pipeline.RenderPipeline.Builder terrain(String name) {
		var layout = com.mojang.renderpearl.api.pipeline.BindGroupLayout.builder()
				.withUniform("VeloLobby", com.mojang.renderpearl.api.pipeline.UniformType.UNIFORM_BUFFER)
				.withUniform("Atlas", com.mojang.renderpearl.api.pipeline.UniformType.COMBINED_IMAGE_SAMPLER)
				.withUniform("ShadowMap", com.mojang.renderpearl.api.pipeline.UniformType.COMBINED_IMAGE_SAMPLER).build();
		var id = net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "core/lobby_terrain_rp");
		return com.mojang.blaze3d.pipeline.RenderPipeline.builder()
				.withLocation(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "pipeline/lobby_" + name))
				.withVertexShader(id).withFragmentShader(id)
				.withBindGroupLayout(layout)
				.withVertexBinding(0, FORMAT)
				.withPrimitiveTopology(com.mojang.blaze3d.PrimitiveTopology.QUADS)
				.withCull(false);
	}

	// The four pipelines: sky, solid, cutout, translucent.
	static com.mojang.blaze3d.pipeline.RenderPipeline[] pipelines() {
		var skyId = net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "core/lobby_sky_rp");
		var sky = com.mojang.blaze3d.pipeline.RenderPipeline.builder()
				.withLocation(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "pipeline/lobby_sky"))
				.withVertexShader(skyId).withFragmentShader(skyId)
				.withBindGroupLayout(com.mojang.renderpearl.api.pipeline.BindGroupLayout.builder()
						.withUniform("VeloLobby", com.mojang.renderpearl.api.pipeline.UniformType.UNIFORM_BUFFER).build())
				.withVertexBinding(0, com.mojang.blaze3d.vertex.DefaultVertexFormat.POSITION)
				.withPrimitiveTopology(com.mojang.blaze3d.PrimitiveTopology.QUADS)
				.withCull(false)
				.withDepthStencilState(new com.mojang.renderpearl.api.pipeline.DepthStencilState(com.mojang.renderpearl.api.pipeline.CompareOp.ALWAYS_PASS, false))
				.build();
		var depth = new com.mojang.renderpearl.api.pipeline.DepthStencilState(com.mojang.renderpearl.api.pipeline.CompareOp.LESS_THAN_OR_EQUAL, true);
		var solid = terrain("solid").withDepthStencilState(depth).build();
		var cutout = terrain("cutout").withShaderDefine("CUTOUT").withDepthStencilState(depth).build();
		var translucent = terrain("translucent").withShaderDefine("WATERY")
				.withDepthStencilState(new com.mojang.renderpearl.api.pipeline.DepthStencilState(com.mojang.renderpearl.api.pipeline.CompareOp.LESS_THAN_OR_EQUAL, false))
				.withColorTargetState(new com.mojang.renderpearl.api.pipeline.ColorTargetState(com.mojang.renderpearl.api.pipeline.BlendFunction.TRANSLUCENT)).build();
		var figure = terrain("figure").withShaderDefine("CUTOUT").withShaderDefine("FIGURE").withDepthStencilState(depth).build();
		return new com.mojang.blaze3d.pipeline.RenderPipeline[] {sky, solid, cutout, translucent, figure};
	}

	// The pass over the whole main picture: colour and depth, kept as they are.
	static com.mojang.renderpearl.api.commands.RenderPass pass(com.mojang.renderpearl.api.commands.CommandEncoder encoder, com.mojang.blaze3d.pipeline.RenderTarget target) {
		return encoder.createRenderPass(() -> "Velo lobby", net.minecraft.client.renderer.RenderPassLayouts.COLOR_DEPTH, target.getColorTextureView(),
				java.util.Optional.empty(), target.getDepthTextureView(), java.util.OptionalDouble.of(1.0));
	}

	static void setPipeline(com.mojang.renderpearl.api.commands.RenderPass pass, com.mojang.blaze3d.pipeline.RenderPipeline pipeline) {
		pass.setPipeline(com.mojang.blaze3d.systems.RenderSystem.getCompiledPipeline(pipeline, net.minecraft.client.renderer.RenderPassLayouts.COLOR_DEPTH.subpass(0)));
	}

	static boolean shades(net.minecraft.client.resources.model.geometry.BakedQuad.MaterialInfo material) {
		return material.shadeDirectionOverride() == null;
	}

	static boolean blocksMotion(net.minecraft.world.level.block.state.BlockState state) {
		return state.isSolid() && !state.is(net.minecraft.world.level.block.Blocks.COBWEB) && !state.is(net.minecraft.world.level.block.Blocks.BAMBOO_SAPLING);
	}

	static void bindAtlas(com.mojang.renderpearl.api.commands.RenderPass pass) {
		var atlas = net.minecraft.client.Minecraft.getInstance().getTextureManager().getTexture(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS);
		pass.setUniform("Atlas", atlas.textureView(), atlas.sampler());
	}

	static void bindSkin(com.mojang.renderpearl.api.commands.RenderPass pass, net.minecraft.resources.Identifier id) {
		var atlas = net.minecraft.client.Minecraft.getInstance().getTextureManager().getTexture(id);
		pass.setUniform("Atlas", atlas.textureView(), atlas.sampler());
	}

	static int color(com.mojang.blaze3d.vertex.QuadInstance look, int vertex) {
		return look.getColor();
	}

	static void bindTexture(com.mojang.renderpearl.api.commands.RenderPass pass, String name, com.mojang.renderpearl.api.textures.GpuTextureView view, com.mojang.renderpearl.api.textures.GpuSampler sampler) {
		pass.setUniform(name, view, sampler);
	}
}
*///?} else if >=26.3 {
/*final class LobbyGpu {
	private LobbyGpu() {
	}

	private static final com.mojang.renderpearl.api.vertex.VertexFormat FORMAT = com.mojang.renderpearl.api.vertex.VertexFormat.builder(0)
			.addAttribute("Position", com.mojang.renderpearl.api.GpuFormat.RGB32_FLOAT)
			.addAttribute("Color", com.mojang.renderpearl.api.GpuFormat.RGBA8_UNORM)
			.addAttribute("UV0", com.mojang.renderpearl.api.GpuFormat.RG32_FLOAT)
			.addAttribute("Baked", com.mojang.renderpearl.api.GpuFormat.RGBA8_UNORM)
			.addAttribute("Normal", com.mojang.renderpearl.api.GpuFormat.RGBA8_SNORM)
			.build();

	private static com.mojang.blaze3d.pipeline.RenderPipeline.Builder terrain(String name) {
		var layout = com.mojang.renderpearl.api.pipeline.BindGroupLayout.builder()
				.withUniform("VeloLobby", com.mojang.renderpearl.api.pipeline.UniformType.UNIFORM_BUFFER)
				.withUniform("Atlas", com.mojang.renderpearl.api.pipeline.UniformType.COMBINED_IMAGE_SAMPLER)
				.withUniform("ShadowMap", com.mojang.renderpearl.api.pipeline.UniformType.COMBINED_IMAGE_SAMPLER).build();
		var id = net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "core/lobby_terrain_rp");
		return com.mojang.blaze3d.pipeline.RenderPipeline.builder()
				.withLocation(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "pipeline/lobby_" + name))
				.withVertexShader(id).withFragmentShader(id)
				.withBindGroupLayout(layout)
				.withVertexBinding(0, FORMAT)
				.withPrimitiveTopology(com.mojang.blaze3d.PrimitiveTopology.QUADS)
				.withCull(false);
	}

	// The four pipelines: sky, solid, cutout, translucent.
	static com.mojang.blaze3d.pipeline.RenderPipeline[] pipelines() {
		var skyId = net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "core/lobby_sky_rp");
		var sky = com.mojang.blaze3d.pipeline.RenderPipeline.builder()
				.withLocation(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "pipeline/lobby_sky"))
				.withVertexShader(skyId).withFragmentShader(skyId)
				.withBindGroupLayout(com.mojang.renderpearl.api.pipeline.BindGroupLayout.builder()
						.withUniform("VeloLobby", com.mojang.renderpearl.api.pipeline.UniformType.UNIFORM_BUFFER).build())
				.withVertexBinding(0, com.mojang.blaze3d.vertex.DefaultVertexFormat.POSITION)
				.withPrimitiveTopology(com.mojang.blaze3d.PrimitiveTopology.QUADS)
				.withCull(false)
				.withDepthStencilState(new com.mojang.renderpearl.api.pipeline.DepthStencilState(com.mojang.renderpearl.api.pipeline.CompareOp.ALWAYS_PASS, false))
				.build();
		var depth = new com.mojang.renderpearl.api.pipeline.DepthStencilState(com.mojang.renderpearl.api.pipeline.CompareOp.LESS_THAN_OR_EQUAL, true);
		var solid = terrain("solid").withDepthStencilState(depth).build();
		var cutout = terrain("cutout").withShaderDefine("CUTOUT").withDepthStencilState(depth).build();
		var translucent = terrain("translucent").withShaderDefine("WATERY")
				.withDepthStencilState(new com.mojang.renderpearl.api.pipeline.DepthStencilState(com.mojang.renderpearl.api.pipeline.CompareOp.LESS_THAN_OR_EQUAL, false))
				.withColorTargetState(new com.mojang.renderpearl.api.pipeline.ColorTargetState(com.mojang.renderpearl.api.pipeline.BlendFunction.TRANSLUCENT)).build();
		var figure = terrain("figure").withShaderDefine("CUTOUT").withShaderDefine("FIGURE").withDepthStencilState(depth).build();
		return new com.mojang.blaze3d.pipeline.RenderPipeline[] {sky, solid, cutout, translucent, figure};
	}

	// The pass over the whole main picture: colour and depth, kept as they are.
	static com.mojang.renderpearl.api.commands.RenderPass pass(com.mojang.renderpearl.api.commands.CommandEncoder encoder, com.mojang.blaze3d.pipeline.RenderTarget target) {
		return encoder.createRenderPass(() -> "Velo lobby", target.getColorTextureView(), java.util.Optional.empty(),
				target.getDepthTextureView(), java.util.OptionalDouble.of(1.0));
	}

	static void setPipeline(com.mojang.renderpearl.api.commands.RenderPass pass, com.mojang.blaze3d.pipeline.RenderPipeline pipeline) {
		pass.setPipeline(com.mojang.blaze3d.systems.RenderSystem.getCompiledPipeline(pipeline));
	}

	static boolean shades(net.minecraft.client.resources.model.geometry.BakedQuad.MaterialInfo material) {
		return material.shadeDirectionOverride() == null;
	}

	static boolean blocksMotion(net.minecraft.world.level.block.state.BlockState state) {
		return state.isSolid() && !state.is(net.minecraft.world.level.block.Blocks.COBWEB) && !state.is(net.minecraft.world.level.block.Blocks.BAMBOO_SAPLING);
	}

	static void bindAtlas(com.mojang.renderpearl.api.commands.RenderPass pass) {
		var atlas = net.minecraft.client.Minecraft.getInstance().getTextureManager().getTexture(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS);
		pass.setUniform("Atlas", atlas.getTextureView(), atlas.getSampler());
	}

	static void bindSkin(com.mojang.renderpearl.api.commands.RenderPass pass, net.minecraft.resources.Identifier id) {
		var atlas = net.minecraft.client.Minecraft.getInstance().getTextureManager().getTexture(id);
		pass.setUniform("Atlas", atlas.getTextureView(), atlas.getSampler());
	}

	static int color(com.mojang.blaze3d.vertex.QuadInstance look, int vertex) {
		return look.getColor(vertex);
	}

	static void bindTexture(com.mojang.renderpearl.api.commands.RenderPass pass, String name, com.mojang.renderpearl.api.textures.GpuTextureView view, com.mojang.renderpearl.api.textures.GpuSampler sampler) {
		pass.setUniform(name, view, sampler);
	}
}
*///?} else if >=26.2 {
/*final class LobbyGpu {
	private LobbyGpu() {
	}

	private static final com.mojang.blaze3d.vertex.VertexFormat FORMAT = com.mojang.blaze3d.vertex.VertexFormat.builder(0)
			.addAttribute("Position", com.mojang.blaze3d.GpuFormat.RGB32_FLOAT)
			.addAttribute("Color", com.mojang.blaze3d.GpuFormat.RGBA8_UNORM)
			.addAttribute("UV0", com.mojang.blaze3d.GpuFormat.RG32_FLOAT)
			.addAttribute("Baked", com.mojang.blaze3d.GpuFormat.RGBA8_UNORM)
			.addAttribute("Normal", com.mojang.blaze3d.GpuFormat.RGBA8_SNORM)
			.build();

	private static com.mojang.blaze3d.pipeline.RenderPipeline.Builder terrain(String name) {
		var layout = com.mojang.blaze3d.pipeline.BindGroupLayout.builder()
				.withUniform("VeloLobby", com.mojang.blaze3d.shaders.UniformType.UNIFORM_BUFFER)
				.withSampler("Atlas").withSampler("ShadowMap").build();
		var id = net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "core/lobby_terrain");
		return com.mojang.blaze3d.pipeline.RenderPipeline.builder()
				.withLocation(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "pipeline/lobby_" + name))
				.withVertexShader(id).withFragmentShader(id)
				.withBindGroupLayout(layout)
				.withVertexBinding(0, FORMAT)
				.withPrimitiveTopology(com.mojang.blaze3d.PrimitiveTopology.QUADS)
				.withCull(false);
	}

	// The four pipelines: sky, solid, cutout, translucent.
	static com.mojang.blaze3d.pipeline.RenderPipeline[] pipelines() {
		var skyId = net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "core/lobby_sky");
		var sky = com.mojang.blaze3d.pipeline.RenderPipeline.builder()
				.withLocation(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "pipeline/lobby_sky"))
				.withVertexShader(skyId).withFragmentShader(skyId)
				.withBindGroupLayout(com.mojang.blaze3d.pipeline.BindGroupLayout.builder()
						.withUniform("VeloLobby", com.mojang.blaze3d.shaders.UniformType.UNIFORM_BUFFER).build())
				.withVertexBinding(0, com.mojang.blaze3d.vertex.DefaultVertexFormat.POSITION)
				.withPrimitiveTopology(com.mojang.blaze3d.PrimitiveTopology.QUADS)
				.withCull(false)
				.withDepthStencilState(new com.mojang.blaze3d.pipeline.DepthStencilState(com.mojang.blaze3d.platform.CompareOp.ALWAYS_PASS, false))
				.build();
		var depth = new com.mojang.blaze3d.pipeline.DepthStencilState(com.mojang.blaze3d.platform.CompareOp.LESS_THAN_OR_EQUAL, true);
		var solid = terrain("solid").withDepthStencilState(depth).build();
		var cutout = terrain("cutout").withShaderDefine("CUTOUT").withDepthStencilState(depth).build();
		var translucent = terrain("translucent").withShaderDefine("WATERY")
				.withDepthStencilState(new com.mojang.blaze3d.pipeline.DepthStencilState(com.mojang.blaze3d.platform.CompareOp.LESS_THAN_OR_EQUAL, false))
				.withColorTargetState(new com.mojang.blaze3d.pipeline.ColorTargetState(com.mojang.blaze3d.pipeline.BlendFunction.TRANSLUCENT)).build();
		var figure = terrain("figure").withShaderDefine("CUTOUT").withShaderDefine("FIGURE").withDepthStencilState(depth).build();
		return new com.mojang.blaze3d.pipeline.RenderPipeline[] {sky, solid, cutout, translucent, figure};
	}

	// The pass over the whole main picture: colour and depth, kept as they are.
	static com.mojang.blaze3d.systems.RenderPass pass(com.mojang.blaze3d.systems.CommandEncoder encoder, com.mojang.blaze3d.pipeline.RenderTarget target) {
		return encoder.createRenderPass(() -> "Velo lobby", target.getColorTextureView(), java.util.Optional.empty(),
				target.getDepthTextureView(), java.util.OptionalDouble.of(1.0));
	}

	static void setPipeline(com.mojang.blaze3d.systems.RenderPass pass, com.mojang.blaze3d.pipeline.RenderPipeline pipeline) {
		pass.setPipeline(pipeline);
	}

	static boolean shades(net.minecraft.client.resources.model.geometry.BakedQuad.MaterialInfo material) {
		return material.shade();
	}

	static boolean blocksMotion(net.minecraft.world.level.block.state.BlockState state) {
		return state.blocksMotion();
	}

	static void bindAtlas(com.mojang.blaze3d.systems.RenderPass pass) {
		var atlas = net.minecraft.client.Minecraft.getInstance().getTextureManager().getTexture(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS);
		pass.bindTexture("Atlas", atlas.getTextureView(), atlas.getSampler());
	}

	static void bindSkin(com.mojang.blaze3d.systems.RenderPass pass, net.minecraft.resources.Identifier id) {
		var atlas = net.minecraft.client.Minecraft.getInstance().getTextureManager().getTexture(id);
		pass.bindTexture("Atlas", atlas.getTextureView(), atlas.getSampler());
	}

	static int color(com.mojang.blaze3d.vertex.QuadInstance look, int vertex) {
		return look.getColor(vertex);
	}

	static void bindTexture(com.mojang.blaze3d.systems.RenderPass pass, String name, com.mojang.blaze3d.textures.GpuTextureView view, com.mojang.blaze3d.textures.GpuSampler sampler) {
		pass.bindTexture(name, view, sampler);
	}
}
*///?} else if >=26.1 {
/*final class LobbyGpu {
	private LobbyGpu() {
	}

	static boolean shades(net.minecraft.client.resources.model.geometry.BakedQuad.MaterialInfo material) {
		return material.shade();
	}

	static boolean blocksMotion(net.minecraft.world.level.block.state.BlockState state) {
		return state.blocksMotion();
	}

	static int color(com.mojang.blaze3d.vertex.QuadInstance look, int vertex) {
		return look.getColor(vertex);
	}
}
*///?} else {
final class LobbyGpu {
	private LobbyGpu() {
	}
}
//?}
