package net.veloclient.velo.client.compat;

/** 26.4: pipelines compile per render-pass subpass; the GPU optimizations draw into the solid pass (colour + depth, subpass 0). */
//? if >=26.4 {
/*public final class PipelineCompat {
	private PipelineCompat() {
	}

	// (the space before the call's paren keeps the stonecutter rule that redirects vanilla calls here off these two)
	public static com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline nullable(com.mojang.blaze3d.pipeline.RenderPipeline pipeline) {
		return com.mojang.blaze3d.systems.RenderSystem.getCompiledPipelineNullable (pipeline, net.minecraft.client.renderer.RenderPassLayouts.COLOR_DEPTH.subpass(0));
	}

	public static com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline nullable(com.mojang.blaze3d.pipeline.RenderPipeline pipeline,
			com.mojang.renderpearl.api.pipeline.RenderPassLayout.Subpass subpass) {
		return com.mojang.blaze3d.systems.RenderSystem.getCompiledPipelineNullable (pipeline, subpass);
	}

	public static com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline get(com.mojang.blaze3d.pipeline.RenderPipeline pipeline,
			com.mojang.renderpearl.api.pipeline.RenderPassLayout.Subpass subpass) {
		return com.mojang.blaze3d.systems.RenderSystem.getCompiledPipeline(pipeline, subpass);
	}

	// the pipeline a render type draws with outside order-independent transparency
	public static com.mojang.blaze3d.pipeline.RenderPipeline of(net.minecraft.client.renderer.rendertype.RenderType type) {
		return ((net.veloclient.velo.client.mixin.RenderTypeAccessor) type).velo$pipeline();
	}
	// A builder pre-filled from a vanilla pipeline (26.4 has no public snippets to build on): shaders, defines, bind groups,
	// colour/depth state, culling, vertex format and push constants. The caller swaps the vertex shader and tweaks the rest.
	public static com.mojang.blaze3d.pipeline.RenderPipeline.Builder base(com.mojang.blaze3d.pipeline.RenderPipeline v) {
		var b = com.mojang.blaze3d.pipeline.RenderPipeline.builder();
		var shaders = v.getShaders();
		b.withVertexShader(shaders.get(com.mojang.renderpearl.api.pipeline.ShaderType.VERTEX));
		b.withFragmentShader(shaders.get(com.mojang.renderpearl.api.pipeline.ShaderType.FRAGMENT));
		var defines = v.getShaderDefines();
		for (var e : defines.values().entrySet()) {
			String value = e.getValue();
			try {
				b.withShaderDefine(e.getKey(), Integer.parseInt(value));
			} catch (NumberFormatException notInt) {
				b.withShaderDefine(e.getKey(), Float.parseFloat(value));
			}
		}
		for (String flag : defines.flags()) {
			b.withShaderDefine(flag);
		}
		for (var layout : v.getBindGroupLayouts()) {
			b.withBindGroupLayout(layout);
		}
		var targets = v.getColorTargetStates();
		for (int i = 0; i < targets.size(); i++) {
			if (targets.get(i) != null) {
				b.withColorTargetState(i, targets.get(i));
			} else {
				b.withUnusedColorTargetState(i);
			}
		}
		b.withDepthStencilState(java.util.Optional.ofNullable(v.getDepthStencilState()));
		b.withPolygonMode(v.getPolygonMode());
		b.withCull(v.isCull());
		b.withVertexBinding(0, v.getVertexFormatBinding(0));
		b.withPrimitiveTopology(v.getPrimitiveTopology());
		if (v.pushConstantSize() > 0) {
			b.withPushConstantSize(v.pushConstantSize());
		}
		return b;
	}
}
*///?} else {
public final class PipelineCompat {
	private PipelineCompat() {
	}
}
//?}
