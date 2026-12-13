package net.veloclient.velo.client.modules.performance;

/**
 * Velo Turbo "GPU Particles" (1.21.10 and newer): the graphics card turns each particle into its quad. The game keeps a
 * frame's particles as flat arrays (12 floats and 2 ints each) and then rotates, converts and writes four vertices per
 * particle on the render thread; here those arrays are copied to the card as they are - no loop over the particles - and a
 * vertex shader does the rest ({@code core/particle_gpu*}). Fragment shader, blending, depth and order are vanilla's.
 *
 * <p>The normal path stays for anything unusual: a particle layer with its own pipeline (that whole batch then), a shader
 * pack, a resource pack with its own particle shaders, another mod's mixin on the particle writer, a GPU that is not a
 * known dedicated one, or any error. On 26.3 only the solid particles (see-through ones go through vanilla's transparency
 * stages). Off with -Dvelo.gpuParticles=false; -Dvelo.gpuParticlesAB=ms switches back and forth.
 */
public final class GpuParticles {

	private GpuParticles() {
	}

	//? if >=1.21.9 && <26.1 {
	private static final int RING = 3;
	private static final java.util.Map<com.mojang.blaze3d.pipeline.RenderPipeline, com.mojang.blaze3d.pipeline.RenderPipeline> TWINS = new java.util.IdentityHashMap<>();
	private static String gateReason;
	private static Boolean packShaders;
	private static boolean storeChecked;
	private static com.mojang.blaze3d.buffers.GpuBuffer zeros;

	public static boolean active() {
		if (!ParticlePack.wanted() || net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.entities != null) {
			return false;
		}
		if (gateReason == null) {
			gateReason = gate();
			if (gateReason.isEmpty()) {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU particles on ({} per draw)", ParticlePack.window);
			} else {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU particles off: {}", gateReason);
			}
		}
		return gateReason.isEmpty() && !packShaders();
	}

	private static String gate() {
		try {
			var device = com.mojang.blaze3d.systems.RenderSystem.getDevice();
			String name = device.getRenderer();
			if (!AutoVulkan.goodVulkanGpu(name)) {
				// integrated / unknown / software GPUs: vanilla's path (unmeasured there - never risk it)
				return "not a known dedicated GPU (" + name + ")";
			}
			for (Class<?> c : new Class<?>[] {net.minecraft.client.particle.BillboardParticleSubmittable.class}) {
				String foreign = ParticlePack.foreignMixin(c);
				if (foreign != null) {
					return foreign;
				}
			}
			if (!ParticlePack.size(device.getUniformOffsetAlignment())) {
				return "uniform offset alignment";
			}
			for (com.mojang.blaze3d.pipeline.RenderPipeline vanilla : new com.mojang.blaze3d.pipeline.RenderPipeline[] {net.minecraft.client.gl.RenderPipelines.OPAQUE_PARTICLE, net.minecraft.client.gl.RenderPipelines.TRANSLUCENT_PARTICLE}) {
				com.mojang.blaze3d.pipeline.RenderPipeline twin = twin(vanilla);
				var compiled = device.precompilePipeline(twin);
				if (compiled == null || !compiled.isValid()) {
					return "pipeline twin for " + vanilla.getLocation() + " doesn't compile";
				}
				TWINS.put(vanilla, twin);
			}
			return "";
		} catch (Throwable t) {
			return "gate check failed: " + t;
		}
	}

	// the arrays' class is not visible by name, so it is checked on the first one seen
	private static boolean storeUsable(Object store) {
		if (!storeChecked) {
			storeChecked = true;
			String foreign = ParticlePack.foreignMixin(store.getClass());
			if (foreign != null) {
				gateReason = foreign;
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU particles off: {}", foreign);
			}
		}
		return gateReason != null && gateReason.isEmpty();
	}

	private static com.mojang.blaze3d.pipeline.RenderPipeline twin(com.mojang.blaze3d.pipeline.RenderPipeline v) {
		var b = com.mojang.blaze3d.pipeline.RenderPipeline.builder()
				.withLocation(net.minecraft.util.Identifier.of("velo-client", "pipeline/gpu_particle/" + v.getLocation().getPath()))
				.withVertexShader(net.minecraft.util.Identifier.of("velo-client", "core/particle_gpu_1211"))
				.withFragmentShader(v.getFragmentShader())
				.withShaderDefine("VELO_WINDOW", ParticlePack.window);
		var defines = v.getShaderDefines();
		for (var e : defines.values().entrySet()) {
			try {
				b.withShaderDefine(e.getKey(), Integer.parseInt(e.getValue()));
			} catch (NumberFormatException notInt) {
				b.withShaderDefine(e.getKey(), Float.parseFloat(e.getValue()));
			}
		}
		for (String flag : defines.flags()) {
			b.withShaderDefine(flag);
		}
		for (String sampler : v.getSamplers()) {
			b.withSampler(sampler);
		}
		for (var uniform : v.getUniforms()) {
			if (uniform.textureFormat() != null) {
				b.withUniform(uniform.name(), uniform.type(), uniform.textureFormat());
			} else {
				b.withUniform(uniform.name(), uniform.type());
			}
		}
		b.withUniform("VeloQuads", net.minecraft.client.gl.UniformType.UNIFORM_BUFFER);
		b.withUniform("VeloExtra", net.minecraft.client.gl.UniformType.UNIFORM_BUFFER);
		v.getBlendFunction().ifPresent(b::withBlend);
		b.withDepthTestFunction(v.getDepthTestFunction());
		b.withPolygonMode(v.getPolygonMode());
		b.withCull(v.isCull());
		b.withColorWrite(v.isWriteColor(), v.isWriteAlpha());
		b.withDepthWrite(v.isWriteDepth());
		b.withColorLogic(v.getColorLogic());
		b.withDepthBias(v.getDepthBiasScaleFactor(), v.getDepthBiasConstant());
		b.withVertexFormat(net.minecraft.client.render.VertexFormats.POSITION, com.mojang.blaze3d.vertex.VertexFormat.DrawMode.QUADS);
		return b.build();
	}

	// A resource pack with its own particle shaders keeps vanilla's path (the twins bring their own vertex shader).
	private static boolean packShaders() {
		if (packShaders == null) {
			var manager = net.minecraft.client.MinecraftClient.getInstance().getResourceManager();
			boolean replaced = false;
			for (String file : new String[] {"shaders/core/particle.vsh", "shaders/core/particle.fsh", "shaders/include/fog.glsl",
					"shaders/include/projection.glsl", "shaders/include/dynamictransforms.glsl"}) {
				var resource = manager.getResource(net.minecraft.util.Identifier.ofVanilla(file));
				if (resource.isPresent() && !"vanilla".equals(resource.get().getPackId())) {
					replaced = true;
				}
			}
			packShaders = replaced;
			if (replaced) {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU particles: a pack replaces the particle shaders - particles stay on the normal path");
			}
		}
		return packShaders;
	}

	/** Resource reload: shaders and packs may have changed. */
	public static void clear() {
		packShaders = null;
		gateReason = null;
		storeChecked = false;
		TWINS.clear();
	}

	/** One batch of particles: its buffers and this frame's layers. */
	public static final class Frame {

		private final com.mojang.blaze3d.buffers.GpuBuffer[][] ring = new com.mojang.blaze3d.buffers.GpuBuffer[RING][2];
		private final ParticlePack pack = new ParticlePack();
		private net.minecraft.client.particle.BillboardParticle.RenderType[] types = new net.minecraft.client.particle.BillboardParticle.RenderType[8];
		private int at;
		private boolean ready;
		private net.minecraft.client.particle.BillboardParticleSubmittable.Buffers marker;

		private void layer(net.minecraft.client.particle.BillboardParticle.RenderType type, ParticleStore store, int particles) {
			if (pack.layers == types.length) {
				types = java.util.Arrays.copyOf(types, pack.layers * 2);
			}
			types[pack.layers] = type;
			pack.add(store, particles);
		}

		private void send() {
			var device = com.mojang.blaze3d.systems.RenderSystem.getDevice();
			at = (at + 1) % RING;
			com.mojang.blaze3d.buffers.GpuBuffer quads = ensure(0, pack.quadBytes(), "Velo GPU particle quads");
			com.mojang.blaze3d.buffers.GpuBuffer extra = ensure(1, pack.extraBytes(), "Velo GPU particle colours");
			pack.copy();
			var encoder = device.createCommandEncoder();
			encoder.writeToBuffer(quads.slice(0, pack.total * ParticlePack.QUAD_BYTES), pack.quads);
			encoder.writeToBuffer(extra.slice(0, pack.total * ParticlePack.EXTRA_BYTES), pack.extra);
			if (zeros == null) {
				var empty = org.lwjgl.system.MemoryUtil.memCalloc(ParticlePack.window * 4 * 12);
				try {
					zeros = device.createBuffer(() -> "Velo GPU particle zeros", com.mojang.blaze3d.buffers.GpuBuffer.USAGE_VERTEX, empty);
				} finally {
					org.lwjgl.system.MemoryUtil.memFree(empty);
				}
			}
			// grows (and uploads) the shared quad indices now - nothing may upload once a pass is open
			com.mojang.blaze3d.systems.RenderSystem.getSequentialBuffer(com.mojang.blaze3d.vertex.VertexFormat.DrawMode.QUADS).getIndexBuffer(pack.largestDraw * 6);
		}

		private com.mojang.blaze3d.buffers.GpuBuffer ensure(int which, long need, String label) {
			com.mojang.blaze3d.buffers.GpuBuffer buffer = ring[at][which];
			if (buffer == null || buffer.size() < need) {
				if (buffer != null) {
					buffer.close();
				}
				buffer = com.mojang.blaze3d.systems.RenderSystem.getDevice().createBuffer(() -> label,
						com.mojang.blaze3d.buffers.GpuBuffer.USAGE_UNIFORM | com.mojang.blaze3d.buffers.GpuBuffer.USAGE_COPY_DST, ParticlePack.roomFor(need));
				ring[at][which] = buffer;
			}
			return buffer;
		}

		/** Copies this frame's particles to the card; null = leave the frame to the normal path. */
		public net.minecraft.client.particle.BillboardParticleSubmittable.Buffers upload(java.util.Map<?, ?> byType) {
			marker = null;
			try {
				pack.begin();
				for (var e : byType.entrySet()) {
					ParticleStore store = (ParticleStore) e.getValue();
					int particles = store.velo$count();
					if (particles == 0 || false) {
						continue;
					}
					if (!storeUsable(store)) {
						return null;
					}
					var type = (net.minecraft.client.particle.BillboardParticle.RenderType) e.getKey();
					if (!TWINS.containsKey(type.pipeline())) {
						return null;
					}
					layer(type, store, particles);
				}
				if (pack.layers == 0) {
					return null;
				}
				send();
				var system = com.mojang.blaze3d.systems.RenderSystem.getModelViewMatrix();
				//? if >=1.21.11 {
				var transforms = com.mojang.blaze3d.systems.RenderSystem.getDynamicUniforms().write(system,
						new org.joml.Vector4f(1f, 1f, 1f, 1f), new org.joml.Vector3f(), new org.joml.Matrix4f());
				//?} else {
				/*var transforms = com.mojang.blaze3d.systems.RenderSystem.getDynamicUniforms().write(system,
						new org.joml.Vector4f(1f, 1f, 1f, 1f), new org.joml.Vector3f(), new org.joml.Matrix4f(), 0f);
				*///?}
				marker = new net.minecraft.client.particle.BillboardParticleSubmittable.Buffers(0, transforms, java.util.Map.of());
				return marker;
			} catch (Throwable t) {
				ParticlePack.fail(t);
				return null;
			}
		}

		public boolean owns(net.minecraft.client.particle.BillboardParticleSubmittable.Buffers buffers) {
			return buffers != null && buffers == marker;
		}

		public void draw(com.mojang.blaze3d.systems.RenderPass pass, net.minecraft.client.texture.TextureManager textures, boolean translucent) {
			try {
				var indices = com.mojang.blaze3d.systems.RenderSystem.getSequentialBuffer(com.mojang.blaze3d.vertex.VertexFormat.DrawMode.QUADS);
				pass.setVertexBuffer(0, zeros);
				pass.setIndexBuffer(indices.getIndexBuffer(pack.largestDraw * 6), indices.getIndexType());
				pass.setUniform("DynamicTransforms", marker.dynamicTransforms());
				for (int i = 0; i < pack.layers; i++) {
					var type = types[i];
					if (type.translucent() != translucent) {
						continue;
					}
					pass.setPipeline(TWINS.get(type.pipeline()));
					var texture = textures.getTexture(type.textureAtlasLocation());
					//? if >=1.21.11 {
					pass.bindTexture("Sampler0", texture.getGlTextureView(), texture.getSampler());
					//?} else {
					/*pass.bindSampler("Sampler0", texture.getGlTextureView());
					*///?}
					for (int first = 0; first < pack.count[i]; first += ParticlePack.window) {
						int from = pack.start[i] + first;
						pass.setUniform("VeloQuads", ring[at][0].slice(from * ParticlePack.QUAD_BYTES, ParticlePack.window * ParticlePack.QUAD_BYTES));
						pass.setUniform("VeloExtra", ring[at][1].slice(from * ParticlePack.EXTRA_BYTES, ParticlePack.window * ParticlePack.EXTRA_BYTES));
						pass.drawIndexed(0, 0, Math.min(ParticlePack.window, pack.count[i] - first) * 6, 1);
					}
				}
			} catch (Throwable t) {
				ParticlePack.fail(t);
			}
		}
	}
	//?} else if >=26.1 && <26.2 {
	/*private static final int RING = 3;
	private static final java.util.Map<com.mojang.blaze3d.pipeline.RenderPipeline, com.mojang.blaze3d.pipeline.RenderPipeline> TWINS = new java.util.IdentityHashMap<>();
	private static String gateReason;
	private static Boolean packShaders;
	private static boolean storeChecked;
	private static com.mojang.blaze3d.buffers.GpuBuffer zeros;

	public static boolean active() {
		if (!ParticlePack.wanted() || net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.entities != null) {
			return false;
		}
		if (gateReason == null) {
			gateReason = gate();
			if (gateReason.isEmpty()) {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU particles on ({} per draw)", ParticlePack.window);
			} else {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU particles off: {}", gateReason);
			}
		}
		return gateReason.isEmpty() && !packShaders();
	}

	private static String gate() {
		try {
			var device = com.mojang.blaze3d.systems.RenderSystem.getDevice();
			String name = device.getRenderer();
			if (!AutoVulkan.goodVulkanGpu(name)) {
				// integrated / unknown / software GPUs: vanilla's path (unmeasured there - never risk it)
				return "not a known dedicated GPU (" + name + ")";
			}
			for (Class<?> c : new Class<?>[] {net.minecraft.client.renderer.state.level.QuadParticleRenderState.class}) {
				String foreign = ParticlePack.foreignMixin(c);
				if (foreign != null) {
					return foreign;
				}
			}
			if (!ParticlePack.size(device.getUniformOffsetAlignment())) {
				return "uniform offset alignment";
			}
			for (com.mojang.blaze3d.pipeline.RenderPipeline vanilla : new com.mojang.blaze3d.pipeline.RenderPipeline[] {net.minecraft.client.renderer.RenderPipelines.OPAQUE_PARTICLE, net.minecraft.client.renderer.RenderPipelines.TRANSLUCENT_PARTICLE}) {
				com.mojang.blaze3d.pipeline.RenderPipeline twin = twin(vanilla);
				var compiled = device.precompilePipeline(twin);
				if (compiled == null || !compiled.isValid()) {
					return "pipeline twin for " + vanilla.getLocation() + " doesn't compile";
				}
				TWINS.put(vanilla, twin);
			}
			return "";
		} catch (Throwable t) {
			return "gate check failed: " + t;
		}
	}

	// the arrays' class is not visible by name, so it is checked on the first one seen
	private static boolean storeUsable(Object store) {
		if (!storeChecked) {
			storeChecked = true;
			String foreign = ParticlePack.foreignMixin(store.getClass());
			if (foreign != null) {
				gateReason = foreign;
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU particles off: {}", foreign);
			}
		}
		return gateReason != null && gateReason.isEmpty();
	}

	private static com.mojang.blaze3d.pipeline.RenderPipeline twin(com.mojang.blaze3d.pipeline.RenderPipeline v) {
		var b = com.mojang.blaze3d.pipeline.RenderPipeline.builder()
				.withLocation(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "pipeline/gpu_particle/" + v.getLocation().getPath()))
				.withVertexShader(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "core/particle_gpu_261"))
				.withFragmentShader(v.getFragmentShader())
				.withShaderDefine("VELO_WINDOW", ParticlePack.window);
		var defines = v.getShaderDefines();
		for (var e : defines.values().entrySet()) {
			try {
				b.withShaderDefine(e.getKey(), Integer.parseInt(e.getValue()));
			} catch (NumberFormatException notInt) {
				b.withShaderDefine(e.getKey(), Float.parseFloat(e.getValue()));
			}
		}
		for (String flag : defines.flags()) {
			b.withShaderDefine(flag);
		}
		for (String sampler : v.getSamplers()) {
			b.withSampler(sampler);
		}
		for (var uniform : v.getUniforms()) {
			if (uniform.textureFormat() != null) {
				b.withUniform(uniform.name(), uniform.type(), uniform.textureFormat());
			} else {
				b.withUniform(uniform.name(), uniform.type());
			}
		}
		b.withUniform("VeloQuads", com.mojang.blaze3d.shaders.UniformType.UNIFORM_BUFFER);
		b.withUniform("VeloExtra", com.mojang.blaze3d.shaders.UniformType.UNIFORM_BUFFER);
		b.withColorTargetState(v.getColorTargetState());
		b.withDepthStencilState(java.util.Optional.ofNullable(v.getDepthStencilState()));
		b.withPolygonMode(v.getPolygonMode());
		b.withCull(v.isCull());
		b.withVertexFormat(com.mojang.blaze3d.vertex.DefaultVertexFormat.POSITION, com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS);
		return b.build();
	}

	// A resource pack with its own particle shaders keeps vanilla's path (the twins bring their own vertex shader).
	private static boolean packShaders() {
		if (packShaders == null) {
			var manager = net.minecraft.client.Minecraft.getInstance().getResourceManager();
			boolean replaced = false;
			for (String file : new String[] {"shaders/core/particle.vsh", "shaders/core/particle.fsh", "shaders/include/fog.glsl",
					"shaders/include/projection.glsl", "shaders/include/dynamictransforms.glsl", "shaders/include/sample_lightmap.glsl"}) {
				var resource = manager.getResource(net.minecraft.resources.Identifier.withDefaultNamespace(file));
				if (resource.isPresent() && !"vanilla".equals(resource.get().sourcePackId())) {
					replaced = true;
				}
			}
			packShaders = replaced;
			if (replaced) {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU particles: a pack replaces the particle shaders - particles stay on the normal path");
			}
		}
		return packShaders;
	}

	// resource reload: shaders and packs may have changed
	public static void clear() {
		packShaders = null;
		gateReason = null;
		storeChecked = false;
		TWINS.clear();
	}

	// one batch of particles: its buffers and this frame's layers
	public static final class Frame {

		private final com.mojang.blaze3d.buffers.GpuBuffer[][] ring = new com.mojang.blaze3d.buffers.GpuBuffer[RING][2];
		private final ParticlePack pack = new ParticlePack();
		private net.minecraft.client.particle.SingleQuadParticle.Layer[] types = new net.minecraft.client.particle.SingleQuadParticle.Layer[8];
		private int at;
		private boolean ready;
		private net.minecraft.client.renderer.state.level.QuadParticleRenderState.PreparedBuffers marker;

		private void layer(net.minecraft.client.particle.SingleQuadParticle.Layer type, ParticleStore store, int particles) {
			if (pack.layers == types.length) {
				types = java.util.Arrays.copyOf(types, pack.layers * 2);
			}
			types[pack.layers] = type;
			pack.add(store, particles);
		}

		private void send() {
			var device = com.mojang.blaze3d.systems.RenderSystem.getDevice();
			at = (at + 1) % RING;
			com.mojang.blaze3d.buffers.GpuBuffer quads = ensure(0, pack.quadBytes(), "Velo GPU particle quads");
			com.mojang.blaze3d.buffers.GpuBuffer extra = ensure(1, pack.extraBytes(), "Velo GPU particle colours");
			pack.copy();
			var encoder = device.createCommandEncoder();
			encoder.writeToBuffer(quads.slice(0, pack.total * ParticlePack.QUAD_BYTES), pack.quads);
			encoder.writeToBuffer(extra.slice(0, pack.total * ParticlePack.EXTRA_BYTES), pack.extra);
			if (zeros == null) {
				var empty = org.lwjgl.system.MemoryUtil.memCalloc(ParticlePack.window * 4 * 12);
				try {
					zeros = device.createBuffer(() -> "Velo GPU particle zeros", com.mojang.blaze3d.buffers.GpuBuffer.USAGE_VERTEX, empty);
				} finally {
					org.lwjgl.system.MemoryUtil.memFree(empty);
				}
			}
			// grows (and uploads) the shared quad indices now - nothing may upload once a pass is open
			com.mojang.blaze3d.systems.RenderSystem.getSequentialBuffer(com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS).getBuffer(pack.largestDraw * 6);
		}

		private com.mojang.blaze3d.buffers.GpuBuffer ensure(int which, long need, String label) {
			com.mojang.blaze3d.buffers.GpuBuffer buffer = ring[at][which];
			if (buffer == null || buffer.size() < need) {
				if (buffer != null) {
					buffer.close();
				}
				buffer = com.mojang.blaze3d.systems.RenderSystem.getDevice().createBuffer(() -> label,
						com.mojang.blaze3d.buffers.GpuBuffer.USAGE_UNIFORM | com.mojang.blaze3d.buffers.GpuBuffer.USAGE_COPY_DST, ParticlePack.roomFor(need));
				ring[at][which] = buffer;
			}
			return buffer;
		}

		// Copies the layers of one pass (solid or see-through) to the card; null = leave them to the normal path.
		public net.minecraft.client.renderer.state.level.QuadParticleRenderState.PreparedBuffers upload(java.util.Map<?, ?> byType, boolean translucent) {
			marker = null;
			try {
				pack.begin();
				for (var e : byType.entrySet()) {
					ParticleStore store = (ParticleStore) e.getValue();
					int particles = store.velo$count();
					if (particles == 0 || ((net.minecraft.client.particle.SingleQuadParticle.Layer) e.getKey()).translucent() != translucent) {
						continue;
					}
					if (!storeUsable(store)) {
						return null;
					}
					var type = (net.minecraft.client.particle.SingleQuadParticle.Layer) e.getKey();
					if (!TWINS.containsKey(type.pipeline())) {
						return null;
					}
					layer(type, store, particles);
				}
				if (pack.layers == 0) {
					return null;
				}
				send();
				var transforms = com.mojang.blaze3d.systems.RenderSystem.getDynamicUniforms().writeTransform(com.mojang.blaze3d.systems.RenderSystem.getModelViewMatrix(),
						new org.joml.Vector4f(1f, 1f, 1f, 1f), new org.joml.Vector3f(), new org.joml.Matrix4f());
				marker = new net.minecraft.client.renderer.state.level.QuadParticleRenderState.PreparedBuffers(0, transforms, java.util.Map.of());
				return marker;
			} catch (Throwable t) {
				ParticlePack.fail(t);
				return null;
			}
		}

		public boolean owns(net.minecraft.client.renderer.state.level.QuadParticleRenderState.PreparedBuffers buffers) {
			return buffers != null && buffers == marker;
		}

		public void draw(com.mojang.blaze3d.systems.RenderPass pass, net.minecraft.client.renderer.texture.TextureManager textures) {
			try {
				var indices = com.mojang.blaze3d.systems.RenderSystem.getSequentialBuffer(com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS);
				pass.setVertexBuffer(0, zeros);
				pass.setIndexBuffer(indices.getBuffer(pack.largestDraw * 6), indices.type());
				pass.setUniform("DynamicTransforms", marker.dynamicTransforms());
				for (int i = 0; i < pack.layers; i++) {
					var type = types[i];
					pass.setPipeline(TWINS.get(type.pipeline()));
					var texture = textures.getTexture(type.textureAtlasLocation());
					pass.bindTexture("Sampler0", texture.getTextureView(), texture.getSampler());
					for (int first = 0; first < pack.count[i]; first += ParticlePack.window) {
						int from = pack.start[i] + first;
						pass.setUniform("VeloQuads", ring[at][0].slice(from * ParticlePack.QUAD_BYTES, ParticlePack.window * ParticlePack.QUAD_BYTES));
						pass.setUniform("VeloExtra", ring[at][1].slice(from * ParticlePack.EXTRA_BYTES, ParticlePack.window * ParticlePack.EXTRA_BYTES));
						pass.drawIndexed(0, 0, Math.min(ParticlePack.window, pack.count[i] - first) * 6, 1);
					}
				}
			} catch (Throwable t) {
				ParticlePack.fail(t);
			}
		}
	}
	*///?} else if >=26.2 && <26.3 {
	/*private static final int RING = 3;
	private static final java.util.Map<com.mojang.blaze3d.pipeline.RenderPipeline, com.mojang.blaze3d.pipeline.RenderPipeline> TWINS = new java.util.IdentityHashMap<>();
	private static String gateReason;
	private static Boolean packShaders;
	private static boolean storeChecked;
	private static com.mojang.blaze3d.buffers.GpuBuffer zeros;
	private static com.mojang.blaze3d.pipeline.BindGroupLayout veloLayout;

	public static boolean active() {
		if (!ParticlePack.wanted() || net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.entities != null) {
			return false;
		}
		if (gateReason == null) {
			gateReason = gate();
			if (gateReason.isEmpty()) {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU particles on ({} per draw)", ParticlePack.window);
			} else {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU particles off: {}", gateReason);
			}
		}
		return gateReason.isEmpty() && !packShaders();
	}

	private static String gate() {
		try {
			var info = com.mojang.blaze3d.systems.RenderSystem.getDevice().getDeviceInfo();
			if (!AutoVulkan.goodVulkanGpu(info.name())) {
				// integrated / unknown / software GPUs: vanilla's path (unmeasured there - never risk it)
				return "not a known dedicated GPU (" + info.name() + ")";
			}
			for (Class<?> c : new Class<?>[] {net.minecraft.client.renderer.state.level.QuadParticleRenderState.class, net.minecraft.client.renderer.feature.QuadParticleFeatureRenderer.class}) {
				String foreign = ParticlePack.foreignMixin(c);
				if (foreign != null) {
					return foreign;
				}
			}
			if (!ParticlePack.size(info.limits().minUniformOffsetAlignment())) {
				return "uniform offset alignment";
			}
			for (com.mojang.blaze3d.pipeline.RenderPipeline vanilla : new com.mojang.blaze3d.pipeline.RenderPipeline[] {net.minecraft.client.renderer.RenderPipelines.OPAQUE_PARTICLE, net.minecraft.client.renderer.RenderPipelines.TRANSLUCENT_PARTICLE}) {
				com.mojang.blaze3d.pipeline.RenderPipeline twin = twin(vanilla);
				var compiled = com.mojang.blaze3d.systems.RenderSystem.getDevice().precompilePipeline(twin);
				if (compiled == null || !compiled.isValid()) {
					return "pipeline twin for " + vanilla.getLocation() + " doesn't compile";
				}
				TWINS.put(vanilla, twin);
			}
			return "";
		} catch (Throwable t) {
			return "gate check failed: " + t;
		}
	}

	// the arrays' class is not visible by name, so it is checked on the first one seen
	private static boolean storeUsable(Object store) {
		if (!storeChecked) {
			storeChecked = true;
			String foreign = ParticlePack.foreignMixin(store.getClass());
			if (foreign != null) {
				gateReason = foreign;
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU particles off: {}", foreign);
			}
		}
		return gateReason != null && gateReason.isEmpty();
	}

	private static com.mojang.blaze3d.pipeline.RenderPipeline twin(com.mojang.blaze3d.pipeline.RenderPipeline v) {
		if (veloLayout == null) {
			veloLayout = com.mojang.blaze3d.pipeline.BindGroupLayout.builder()
					.withUniform("VeloQuads", com.mojang.blaze3d.shaders.UniformType.UNIFORM_BUFFER)
					.withUniform("VeloExtra", com.mojang.blaze3d.shaders.UniformType.UNIFORM_BUFFER)
					.build();
		}
		var b = com.mojang.blaze3d.pipeline.RenderPipeline.builder()
				.withLocation(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "pipeline/gpu_particle/" + v.getLocation().getPath()))
				.withVertexShader(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "core/particle_gpu_261"))
				.withFragmentShader(v.getFragmentShader())
				.withShaderDefine("VELO_WINDOW", ParticlePack.window);
		var defines = v.getShaderDefines();
		for (var e : defines.values().entrySet()) {
			try {
				b.withShaderDefine(e.getKey(), Integer.parseInt(e.getValue()));
			} catch (NumberFormatException notInt) {
				b.withShaderDefine(e.getKey(), Float.parseFloat(e.getValue()));
			}
		}
		for (String flag : defines.flags()) {
			b.withShaderDefine(flag);
		}
		for (var layout : v.getBindGroupLayouts()) {
			b.withBindGroupLayout(layout);
		}
		b.withBindGroupLayout(veloLayout);
		var targets = v.getColorTargetStates();
		for (int i = 0; i < targets.length; i++) {
			if (targets[i] != null) {
				b.withColorTargetState(i, targets[i]);
			} else {
				b.withUnusedColorTargetState(i);
			}
		}
		b.withDepthStencilState(java.util.Optional.ofNullable(v.getDepthStencilState()));
		b.withPolygonMode(v.getPolygonMode());
		b.withCull(v.isCull());
		b.withVertexBinding(0, com.mojang.blaze3d.vertex.DefaultVertexFormat.POSITION);
		b.withPrimitiveTopology(com.mojang.blaze3d.PrimitiveTopology.QUADS);
		return b.build();
	}

	// A resource pack with its own particle shaders keeps vanilla's path (the twins bring their own vertex shader).
	private static boolean packShaders() {
		if (packShaders == null) {
			var manager = net.minecraft.client.Minecraft.getInstance().getResourceManager();
			boolean replaced = false;
			for (String file : new String[] {"shaders/core/particle.vsh", "shaders/core/particle.fsh", "shaders/include/fog.glsl",
					"shaders/include/projection.glsl", "shaders/include/dynamictransforms.glsl", "shaders/include/sample_lightmap.glsl"}) {
				var resource = manager.getResource(net.minecraft.resources.Identifier.withDefaultNamespace(file));
				if (resource.isPresent() && !"vanilla".equals(resource.get().sourcePackId())) {
					replaced = true;
				}
			}
			packShaders = replaced;
			if (replaced) {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU particles: a pack replaces the particle shaders - particles stay on the normal path");
			}
		}
		return packShaders;
	}

	// resource reload: shaders and packs may have changed
	public static void clear() {
		packShaders = null;
		gateReason = null;
		storeChecked = false;
		TWINS.clear();
	}

	// one batch of particles: its buffers and this frame's layers
	public static final class Frame {

		private final com.mojang.blaze3d.buffers.GpuBuffer[][] ring = new com.mojang.blaze3d.buffers.GpuBuffer[RING][2];
		private final ParticlePack pack = new ParticlePack();
		private net.minecraft.client.particle.SingleQuadParticle.Layer[] types = new net.minecraft.client.particle.SingleQuadParticle.Layer[8];
		private int at;
		private boolean ready;

		private void layer(net.minecraft.client.particle.SingleQuadParticle.Layer type, ParticleStore store, int particles) {
			if (pack.layers == types.length) {
				types = java.util.Arrays.copyOf(types, pack.layers * 2);
			}
			types[pack.layers] = type;
			pack.add(store, particles);
		}

		private void send() {
			var device = com.mojang.blaze3d.systems.RenderSystem.getDevice();
			at = (at + 1) % RING;
			com.mojang.blaze3d.buffers.GpuBuffer quads = ensure(0, pack.quadBytes(), "Velo GPU particle quads");
			com.mojang.blaze3d.buffers.GpuBuffer extra = ensure(1, pack.extraBytes(), "Velo GPU particle colours");
			pack.copy();
			var encoder = device.createCommandEncoder();
			encoder.writeToBuffer(quads.slice(0, pack.total * ParticlePack.QUAD_BYTES), pack.quads);
			encoder.writeToBuffer(extra.slice(0, pack.total * ParticlePack.EXTRA_BYTES), pack.extra);
			if (zeros == null) {
				var empty = org.lwjgl.system.MemoryUtil.memCalloc(ParticlePack.window * 4 * 12);
				try {
					zeros = device.createBuffer(() -> "Velo GPU particle zeros", com.mojang.blaze3d.buffers.GpuBuffer.USAGE_VERTEX, empty);
				} finally {
					org.lwjgl.system.MemoryUtil.memFree(empty);
				}
			}
			// grows (and uploads) the shared quad indices now - nothing may upload once a pass is open
			com.mojang.blaze3d.systems.RenderSystem.getSequentialBuffer(com.mojang.blaze3d.PrimitiveTopology.QUADS).getBuffer(pack.largestDraw * 6);
		}

		private com.mojang.blaze3d.buffers.GpuBuffer ensure(int which, long need, String label) {
			com.mojang.blaze3d.buffers.GpuBuffer buffer = ring[at][which];
			if (buffer == null || buffer.size() < need) {
				if (buffer != null) {
					buffer.close();
				}
				buffer = com.mojang.blaze3d.systems.RenderSystem.getDevice().createBuffer(() -> label,
						com.mojang.blaze3d.buffers.GpuBuffer.USAGE_UNIFORM | com.mojang.blaze3d.buffers.GpuBuffer.USAGE_COPY_DST, ParticlePack.roomFor(need));
				ring[at][which] = buffer;
			}
			return buffer;
		}

		// Copies one prepared group's particles to the card; false = leave the group to the normal path.
		public boolean upload(java.util.List<net.minecraft.client.renderer.feature.QuadParticleFeatureRenderer.Submit> submits) {
			ready = false;
			try {
				pack.begin();
				for (var submit : submits) {
					var state = submit.particles();
					if (state.isEmpty()) {
						continue;
					}
					if (state.getClass() != net.minecraft.client.renderer.state.level.QuadParticleRenderState.class) {
						return false;
					}
					boolean translucent = submit.translucent();
					for (var e : ((ParticleLayers) state).velo$layers().entrySet()) {
					ParticleStore store = (ParticleStore) e.getValue();
					int particles = store.velo$count();
					if (particles == 0 || ((net.minecraft.client.particle.SingleQuadParticle.Layer) e.getKey()).translucent() != translucent) {
						continue;
					}
					if (!storeUsable(store)) {
						return false;
					}
					var type = (net.minecraft.client.particle.SingleQuadParticle.Layer) e.getKey();
					if (!TWINS.containsKey(type.pipeline())) {
						return false;
					}
					layer(type, store, particles);
				}
				}
				if (pack.layers == 0) {
					return false;
				}
				send();
				ready = true;
			} catch (Throwable t) {
				ParticlePack.fail(t);
			}
			return ready;
		}

		public void discard() {
			ready = false;
		}

		// into vanilla's open pass: its DynamicTransforms, projection, fog and lightmap are already bound
		public void draw(com.mojang.blaze3d.systems.RenderPass pass, net.minecraft.client.renderer.texture.TextureManager textures) {
			if (!ready) {
				return;
			}
			try {
				var indices = com.mojang.blaze3d.systems.RenderSystem.getSequentialBuffer(com.mojang.blaze3d.PrimitiveTopology.QUADS);
				pass.setVertexBuffer(0, zeros.slice());
				pass.setIndexBuffer(indices.getBuffer(pack.largestDraw * 6), indices.type());
				for (int i = 0; i < pack.layers; i++) {
					var type = types[i];
					pass.setPipeline(TWINS.get(type.pipeline()));
					var texture = textures.getTexture(type.textureAtlasLocation());
					pass.bindTexture("Sampler0", texture.getTextureView(), texture.getSampler());
					for (int first = 0; first < pack.count[i]; first += ParticlePack.window) {
						int from = pack.start[i] + first;
						pass.setUniform("VeloQuads", ring[at][0].slice(from * ParticlePack.QUAD_BYTES, ParticlePack.window * ParticlePack.QUAD_BYTES));
						pass.setUniform("VeloExtra", ring[at][1].slice(from * ParticlePack.EXTRA_BYTES, ParticlePack.window * ParticlePack.EXTRA_BYTES));
						pass.drawIndexed(Math.min(ParticlePack.window, pack.count[i] - first) * 6, 1, 0, 0, 0);
					}
				}
			} catch (Throwable t) {
				ParticlePack.fail(t);
			}
		}
	}
	*///?} else if >=26.3 && <26.4 {
	/*private static final int RING = 3;
	private static final java.util.Map<com.mojang.renderpearl.api.pipeline.RenderPipeline, com.mojang.renderpearl.api.pipeline.RenderPipeline> TWINS = new java.util.IdentityHashMap<>();
	private static String gateReason;
	private static Boolean packShaders;
	private static boolean storeChecked;
	private static com.mojang.renderpearl.api.buffers.GpuBuffer zeros;
	private static com.mojang.renderpearl.api.pipeline.BindGroupLayout veloLayout;

	public static boolean active() {
		if (!ParticlePack.wanted() || net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.entities != null) {
			return false;
		}
		if (gateReason == null) {
			gateReason = gate();
			if (gateReason.isEmpty()) {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU particles on ({} per draw)", ParticlePack.window);
			} else {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU particles off: {}", gateReason);
			}
		}
		return gateReason.isEmpty() && !packShaders();
	}

	private static String gate() {
		try {
			var info = com.mojang.blaze3d.systems.RenderSystem.getDevice().getDeviceInfo();
			if (!AutoVulkan.goodVulkanGpu(info.name())) {
				// integrated / unknown / software GPUs: vanilla's path (unmeasured there - never risk it)
				return "not a known dedicated GPU (" + info.name() + ")";
			}
			for (Class<?> c : new Class<?>[] {net.minecraft.client.renderer.state.level.QuadParticleRenderState.class, net.minecraft.client.renderer.feature.QuadParticleFeatureRenderer.class}) {
				String foreign = ParticlePack.foreignMixin(c);
				if (foreign != null) {
					return foreign;
				}
			}
			if (!ParticlePack.size(info.limits().minUniformOffsetAlignment())) {
				return "uniform offset alignment";
			}
			for (com.mojang.renderpearl.api.pipeline.RenderPipeline vanilla : new com.mojang.renderpearl.api.pipeline.RenderPipeline[] {net.minecraft.client.renderer.RenderPipelines.OPAQUE_PARTICLE, net.minecraft.client.renderer.RenderPipelines.TRANSLUCENT_PARTICLE}) {
				com.mojang.renderpearl.api.pipeline.RenderPipeline twin = twin(vanilla);
				if (com.mojang.blaze3d.systems.RenderSystem.getCompiledPipelineNullable(twin) == null) {
					return "pipeline twin for " + vanilla.getLocation() + " doesn't compile";
				}
				TWINS.put(vanilla, twin);
			}
			return "";
		} catch (Throwable t) {
			return "gate check failed: " + t;
		}
	}

	// the arrays' class is not visible by name, so it is checked on the first one seen
	private static boolean storeUsable(Object store) {
		if (!storeChecked) {
			storeChecked = true;
			String foreign = ParticlePack.foreignMixin(store.getClass());
			if (foreign != null) {
				gateReason = foreign;
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU particles off: {}", foreign);
			}
		}
		return gateReason != null && gateReason.isEmpty();
	}

	private static com.mojang.renderpearl.api.pipeline.RenderPipeline twin(com.mojang.renderpearl.api.pipeline.RenderPipeline v) {
		if (veloLayout == null) {
			veloLayout = com.mojang.renderpearl.api.pipeline.BindGroupLayout.builder()
					.withUniform("VeloQuads", com.mojang.renderpearl.api.pipeline.UniformType.UNIFORM_BUFFER)
					.withUniform("VeloExtra", com.mojang.renderpearl.api.pipeline.UniformType.UNIFORM_BUFFER)
					.build();
		}
		var b = com.mojang.renderpearl.api.pipeline.RenderPipeline.builder()
				.withLocation(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "pipeline/gpu_particle/" + v.getLocation().getPath()))
				.withVertexShader(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "core/particle_gpu_rp"))
				.withFragmentShader(v.getShaders().get(com.mojang.renderpearl.api.pipeline.ShaderType.FRAGMENT))
				.withShaderDefine("VELO_WINDOW", ParticlePack.window);
		var defines = v.getShaderDefines();
		for (var e : defines.values().entrySet()) {
			try {
				b.withShaderDefine(e.getKey(), Integer.parseInt(e.getValue()));
			} catch (NumberFormatException notInt) {
				b.withShaderDefine(e.getKey(), Float.parseFloat(e.getValue()));
			}
		}
		for (String flag : defines.flags()) {
			b.withShaderDefine(flag);
		}
		for (var layout : v.getBindGroupLayouts()) {
			b.withBindGroupLayout(layout);
		}
		b.withBindGroupLayout(veloLayout);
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
		if (v.pushConstantSize() > 0) {
			b.withPushConstantSize(v.pushConstantSize());
		}
		b.withVertexBinding(0, com.mojang.blaze3d.vertex.DefaultVertexFormat.POSITION);
		b.withPrimitiveTopology(com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS);
		return b.build();
	}

	// A resource pack with its own particle shaders keeps vanilla's path (the twins bring their own vertex shader).
	private static boolean packShaders() {
		if (packShaders == null) {
			var manager = net.minecraft.client.Minecraft.getInstance().getResourceManager();
			boolean replaced = false;
			for (String file : new String[] {"shaders/core/particle.vsh", "shaders/core/particle.fsh", "shaders/include/fog.glsl",
					"shaders/include/projection.glsl", "shaders/include/dynamictransforms.glsl", "shaders/include/sample_lightmap.glsl"}) {
				var resource = manager.getResource(net.minecraft.resources.Identifier.withDefaultNamespace(file));
				if (resource.isPresent() && !"vanilla".equals(resource.get().sourcePackId())) {
					replaced = true;
				}
			}
			packShaders = replaced;
			if (replaced) {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU particles: a pack replaces the particle shaders - particles stay on the normal path");
			}
		}
		return packShaders;
	}

	// resource reload: shaders and packs may have changed
	public static void clear() {
		packShaders = null;
		gateReason = null;
		storeChecked = false;
		TWINS.clear();
	}

	// one batch of particles: its buffers and this frame's layers
	public static final class Frame {

		private final com.mojang.renderpearl.api.buffers.GpuBuffer[][] ring = new com.mojang.renderpearl.api.buffers.GpuBuffer[RING][2];
		private final ParticlePack pack = new ParticlePack();
		private net.minecraft.client.particle.SingleQuadParticle.Layer[] types = new net.minecraft.client.particle.SingleQuadParticle.Layer[8];
		private int at;
		private boolean ready;

		private void layer(net.minecraft.client.particle.SingleQuadParticle.Layer type, ParticleStore store, int particles) {
			if (pack.layers == types.length) {
				types = java.util.Arrays.copyOf(types, pack.layers * 2);
			}
			types[pack.layers] = type;
			pack.add(store, particles);
		}

		private void send() {
			var device = com.mojang.blaze3d.systems.RenderSystem.getDevice();
			at = (at + 1) % RING;
			com.mojang.renderpearl.api.buffers.GpuBuffer quads = ensure(0, pack.quadBytes(), "Velo GPU particle quads");
			com.mojang.renderpearl.api.buffers.GpuBuffer extra = ensure(1, pack.extraBytes(), "Velo GPU particle colours");
			pack.copy();
			var encoder = device.createCommandEncoder();
			encoder.writeToBuffer(quads.slice(0, pack.total * ParticlePack.QUAD_BYTES), pack.quads);
			encoder.writeToBuffer(extra.slice(0, pack.total * ParticlePack.EXTRA_BYTES), pack.extra);
			if (zeros == null) {
				var empty = org.lwjgl.system.MemoryUtil.memCalloc(ParticlePack.window * 4 * 12);
				try {
					zeros = device.createBuffer(() -> "Velo GPU particle zeros", com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_VERTEX, empty);
				} finally {
					org.lwjgl.system.MemoryUtil.memFree(empty);
				}
			}
			// grows (and uploads) the shared quad indices now - nothing may upload once a pass is open
			com.mojang.blaze3d.systems.RenderSystem.getSequentialBuffer(com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS).getBuffer(pack.largestDraw * 6);
		}

		private com.mojang.renderpearl.api.buffers.GpuBuffer ensure(int which, long need, String label) {
			com.mojang.renderpearl.api.buffers.GpuBuffer buffer = ring[at][which];
			if (buffer == null || buffer.size() < need) {
				if (buffer != null) {
					buffer.close();
				}
				buffer = com.mojang.blaze3d.systems.RenderSystem.getDevice().createBuffer(() -> label,
						com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_UNIFORM | com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_COPY_DST, ParticlePack.roomFor(need));
				ring[at][which] = buffer;
			}
			return buffer;
		}

		// Copies one prepared group's particles to the card; false = leave the group to the normal path.
		public boolean upload(java.util.List<net.minecraft.client.renderer.feature.QuadParticleFeatureRenderer.Submit> submits) {
			ready = false;
			try {
				for (var submit : submits) {
					if (submit.translucent()) {
						return false; // vanilla may draw these in its transparency stages
					}
				}
				pack.begin();
				for (var submit : submits) {
					var state = submit.particles();
					if (state.isEmpty()) {
						continue;
					}
					if (state.getClass() != net.minecraft.client.renderer.state.level.QuadParticleRenderState.class) {
						return false;
					}
					boolean translucent = submit.translucent();
					for (var e : ((ParticleLayers) state).velo$layers().entrySet()) {
					ParticleStore store = (ParticleStore) e.getValue();
					int particles = store.velo$count();
					if (particles == 0 || ((net.minecraft.client.particle.SingleQuadParticle.Layer) e.getKey()).translucent() != translucent) {
						continue;
					}
					if (!storeUsable(store)) {
						return false;
					}
					var type = (net.minecraft.client.particle.SingleQuadParticle.Layer) e.getKey();
					if (!TWINS.containsKey(type.pipeline())) {
						return false;
					}
					layer(type, store, particles);
				}
				}
				if (pack.layers == 0) {
					return false;
				}
				send();
				ready = true;
			} catch (Throwable t) {
				ParticlePack.fail(t);
			}
			return ready;
		}

		public void discard() {
			ready = false;
		}

		// into vanilla's open pass: its DynamicTransforms, projection, fog and lightmap are already bound
		public void draw(com.mojang.renderpearl.api.commands.RenderPass pass, net.minecraft.client.renderer.texture.TextureManager textures) {
			if (!ready) {
				return;
			}
			try {
				var indices = com.mojang.blaze3d.systems.RenderSystem.getSequentialBuffer(com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS);
				pass.setVertexBuffer(0, zeros.slice());
				pass.setIndexBuffer(indices.getBuffer(pack.largestDraw * 6), indices.type());
				for (int i = 0; i < pack.layers; i++) {
					var type = types[i];
					pass.setPipeline(com.mojang.blaze3d.systems.RenderSystem.getCompiledPipeline(TWINS.get(type.pipeline())));
					var texture = textures.getTexture(type.textureAtlasLocation());
					pass.setUniform("Sampler0", texture.getTextureView(), texture.getSampler());
					for (int first = 0; first < pack.count[i]; first += ParticlePack.window) {
						int from = pack.start[i] + first;
						pass.setUniform("VeloQuads", ring[at][0].slice(from * ParticlePack.QUAD_BYTES, ParticlePack.window * ParticlePack.QUAD_BYTES));
						pass.setUniform("VeloExtra", ring[at][1].slice(from * ParticlePack.EXTRA_BYTES, ParticlePack.window * ParticlePack.EXTRA_BYTES));
						pass.drawIndexed(Math.min(ParticlePack.window, pack.count[i] - first) * 6, 1, 0, 0, 0);
					}
				}
			} catch (Throwable t) {
				ParticlePack.fail(t);
			}
		}
	}
	*///?} else if >=26.4 {
	/*private static final int RING = 3;
	private static final java.util.Map<com.mojang.renderpearl.api.pipeline.RenderPipeline, com.mojang.renderpearl.api.pipeline.RenderPipeline> TWINS = new java.util.IdentityHashMap<>();
	private static String gateReason;
	private static Boolean packShaders;
	private static boolean storeChecked;
	private static com.mojang.renderpearl.api.buffers.GpuBuffer zeros;
	private static com.mojang.renderpearl.api.pipeline.BindGroupLayout veloLayout;

	public static boolean active() {
		if (!ParticlePack.wanted() || net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.entities != null) {
			return false;
		}
		if (gateReason == null) {
			gateReason = gate();
			if (gateReason.isEmpty()) {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU particles on ({} per draw)", ParticlePack.window);
			} else {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU particles off: {}", gateReason);
			}
		}
		return gateReason.isEmpty() && !packShaders();
	}

	private static String gate() {
		try {
			var info = com.mojang.blaze3d.systems.RenderSystem.getDevice().getDeviceInfo();
			if (!AutoVulkan.goodVulkanGpu(info.name())) {
				// integrated / unknown / software GPUs: vanilla's path (unmeasured there - never risk it)
				return "not a known dedicated GPU (" + info.name() + ")";
			}
			for (Class<?> c : new Class<?>[] {net.minecraft.client.renderer.state.level.QuadParticleRenderState.class, net.minecraft.client.renderer.feature.QuadParticleFeatureRenderer.class}) {
				String foreign = ParticlePack.foreignMixin(c);
				if (foreign != null) {
					return foreign;
				}
			}
			if (!ParticlePack.size(info.limits().minUniformOffsetAlignment())) {
				return "uniform offset alignment";
			}
			// 26.4: pipelines are made per OIT stage; the non-OIT one (null stage) is what the solid pass draws with. The twins
			// compile on their first draw (a pipeline needs the pass's subpass), where a failure switches the feature off.
			for (var layer : new net.minecraft.client.particle.SingleQuadParticle.Layer[] {net.minecraft.client.particle.SingleQuadParticle.Layer.OPAQUE,
					net.minecraft.client.particle.SingleQuadParticle.Layer.TRANSLUCENT}) {
				var vanilla = layer.pipelineProvider().apply(null);
				if (vanilla != null) {
					TWINS.put(vanilla, twin(vanilla));
				}
			}
			return "";
		} catch (Throwable t) {
			return "gate check failed: " + t;
		}
	}

	// the arrays' class is not visible by name, so it is checked on the first one seen
	private static boolean storeUsable(Object store) {
		if (!storeChecked) {
			storeChecked = true;
			String foreign = ParticlePack.foreignMixin(store.getClass());
			if (foreign != null) {
				gateReason = foreign;
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU particles off: {}", foreign);
			}
		}
		return gateReason != null && gateReason.isEmpty();
	}

	private static com.mojang.renderpearl.api.pipeline.RenderPipeline twin(com.mojang.renderpearl.api.pipeline.RenderPipeline v) {
		if (veloLayout == null) {
			veloLayout = com.mojang.renderpearl.api.pipeline.BindGroupLayout.builder()
					.withUniform("VeloQuads", com.mojang.renderpearl.api.pipeline.UniformType.UNIFORM_BUFFER)
					.withUniform("VeloExtra", com.mojang.renderpearl.api.pipeline.UniformType.UNIFORM_BUFFER)
					.build();
		}
		var b = com.mojang.renderpearl.api.pipeline.RenderPipeline.builder()
				.withLocation(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "pipeline/gpu_particle/" + v.getLocation().getPath()))
				.withVertexShader(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "core/particle_gpu_rp"))
				.withFragmentShader(v.getShaders().get(com.mojang.renderpearl.api.pipeline.ShaderType.FRAGMENT))
				.withShaderDefine("VELO_WINDOW", ParticlePack.window);
		var defines = v.getShaderDefines();
		for (var e : defines.values().entrySet()) {
			try {
				b.withShaderDefine(e.getKey(), Integer.parseInt(e.getValue()));
			} catch (NumberFormatException notInt) {
				b.withShaderDefine(e.getKey(), Float.parseFloat(e.getValue()));
			}
		}
		for (String flag : defines.flags()) {
			b.withShaderDefine(flag);
		}
		for (var layout : v.getBindGroupLayouts()) {
			b.withBindGroupLayout(layout);
		}
		b.withBindGroupLayout(veloLayout);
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
		if (v.pushConstantSize() > 0) {
			b.withPushConstantSize(v.pushConstantSize());
		}
		b.withVertexBinding(0, com.mojang.blaze3d.vertex.DefaultVertexFormat.POSITION);
		b.withPrimitiveTopology(com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS);
		return b.build();
	}

	// A resource pack with its own particle shaders keeps vanilla's path (the twins bring their own vertex shader).
	private static boolean packShaders() {
		if (packShaders == null) {
			var manager = net.minecraft.client.Minecraft.getInstance().getResourceManager();
			boolean replaced = false;
			for (String file : new String[] {"shaders/core/particle.vsh", "shaders/core/particle.fsh", "shaders/include/fog.glsl",
					"shaders/include/projection.glsl", "shaders/include/dynamictransforms.glsl", "shaders/include/sample_lightmap.glsl"}) {
				var resource = manager.getResource(net.minecraft.resources.Identifier.withDefaultNamespace(file));
				if (resource.isPresent() && !"vanilla".equals(resource.get().sourcePackId())) {
					replaced = true;
				}
			}
			packShaders = replaced;
			if (replaced) {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU particles: a pack replaces the particle shaders - particles stay on the normal path");
			}
		}
		return packShaders;
	}

	// resource reload: shaders and packs may have changed
	public static void clear() {
		packShaders = null;
		gateReason = null;
		storeChecked = false;
		TWINS.clear();
	}

	// one batch of particles: its buffers and this frame's layers
	public static final class Frame {

		private final com.mojang.renderpearl.api.buffers.GpuBuffer[][] ring = new com.mojang.renderpearl.api.buffers.GpuBuffer[RING][2];
		private final ParticlePack pack = new ParticlePack();
		private net.minecraft.client.particle.SingleQuadParticle.Layer[] types = new net.minecraft.client.particle.SingleQuadParticle.Layer[8];
		private int at;
		private boolean ready;

		private void layer(net.minecraft.client.particle.SingleQuadParticle.Layer type, ParticleStore store, int particles) {
			if (pack.layers == types.length) {
				types = java.util.Arrays.copyOf(types, pack.layers * 2);
			}
			types[pack.layers] = type;
			pack.add(store, particles);
		}

		private void send() {
			var device = com.mojang.blaze3d.systems.RenderSystem.getDevice();
			at = (at + 1) % RING;
			com.mojang.renderpearl.api.buffers.GpuBuffer quads = ensure(0, pack.quadBytes(), "Velo GPU particle quads");
			com.mojang.renderpearl.api.buffers.GpuBuffer extra = ensure(1, pack.extraBytes(), "Velo GPU particle colours");
			pack.copy();
			var encoder = device.createCommandEncoder();
			encoder.writeToBuffer(quads.slice(0, pack.total * ParticlePack.QUAD_BYTES), pack.quads);
			encoder.writeToBuffer(extra.slice(0, pack.total * ParticlePack.EXTRA_BYTES), pack.extra);
			if (zeros == null) {
				var empty = org.lwjgl.system.MemoryUtil.memCalloc(ParticlePack.window * 4 * 12);
				try {
					zeros = device.createBuffer(() -> "Velo GPU particle zeros", com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_VERTEX, empty);
				} finally {
					org.lwjgl.system.MemoryUtil.memFree(empty);
				}
			}
			// grows (and uploads) the shared quad indices now - nothing may upload once a pass is open
			com.mojang.blaze3d.systems.RenderSystem.getSequentialBuffer(com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS).getBuffer(pack.largestDraw * 6);
		}

		private com.mojang.renderpearl.api.buffers.GpuBuffer ensure(int which, long need, String label) {
			com.mojang.renderpearl.api.buffers.GpuBuffer buffer = ring[at][which];
			if (buffer == null || buffer.size() < need) {
				if (buffer != null) {
					buffer.close();
				}
				buffer = com.mojang.blaze3d.systems.RenderSystem.getDevice().createBuffer(() -> label,
						com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_UNIFORM | com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_COPY_DST, ParticlePack.roomFor(need));
				ring[at][which] = buffer;
			}
			return buffer;
		}

		// Copies one prepared group's particles to the card; false = leave the group to the normal path.
		public boolean upload(java.util.List<net.minecraft.client.renderer.feature.QuadParticleFeatureRenderer.Submit> submits) {
			ready = false;
			try {
				for (var submit : submits) {
					if (submit.translucent()) {
						return false; // vanilla may draw these in its transparency stages
					}
				}
				pack.begin();
				for (var submit : submits) {
					var state = submit.particles();
					if (state.isEmpty()) {
						continue;
					}
					if (state.getClass() != net.minecraft.client.renderer.state.level.QuadParticleRenderState.class) {
						return false;
					}
					boolean translucent = submit.translucent();
					for (var e : ((ParticleLayers) state).velo$layers().entrySet()) {
					ParticleStore store = (ParticleStore) e.getValue();
					int particles = store.velo$count();
					if (particles == 0 || ((net.minecraft.client.particle.SingleQuadParticle.Layer) e.getKey()).translucent() != translucent) {
						continue;
					}
					if (!storeUsable(store)) {
						return false;
					}
					var type = (net.minecraft.client.particle.SingleQuadParticle.Layer) e.getKey();
					if (!TWINS.containsKey(type.pipelineProvider().apply(null))) {
						return false;
					}
					layer(type, store, particles);
				}
				}
				if (pack.layers == 0) {
					return false;
				}
				send();
				ready = true;
			} catch (Throwable t) {
				ParticlePack.fail(t);
			}
			return ready;
		}

		public void discard() {
			ready = false;
		}

		// into vanilla's open pass: its DynamicTransforms, projection, fog and lightmap are already bound
		public void draw(com.mojang.renderpearl.api.commands.RenderPass pass, net.minecraft.client.renderer.texture.TextureManager textures) {
			if (!ready) {
				return;
			}
			try {
				var indices = com.mojang.blaze3d.systems.RenderSystem.getSequentialBuffer(com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS);
				pass.setVertexBuffer(0, zeros.slice());
				pass.setIndexBuffer(indices.getBuffer(pack.largestDraw * 6), indices.type());
				for (int i = 0; i < pack.layers; i++) {
					var type = types[i];
					pass.setPipeline(com.mojang.blaze3d.systems.RenderSystem.getCompiledPipeline(TWINS.get(type.pipelineProvider().apply(null)), pass.activeSubpass()));
					var texture = textures.getTexture(type.textureAtlasLocation());
					pass.setUniform("Sampler0", texture.textureView(), texture.sampler());
					for (int first = 0; first < pack.count[i]; first += ParticlePack.window) {
						int from = pack.start[i] + first;
						pass.setUniform("VeloQuads", ring[at][0].slice(from * ParticlePack.QUAD_BYTES, ParticlePack.window * ParticlePack.QUAD_BYTES));
						pass.setUniform("VeloExtra", ring[at][1].slice(from * ParticlePack.EXTRA_BYTES, ParticlePack.window * ParticlePack.EXTRA_BYTES));
						pass.drawIndexed(Math.min(ParticlePack.window, pack.count[i] - first) * 6, 1, 0, 0, 0);
					}
				}
			} catch (Throwable t) {
				ParticlePack.fail(t);
			}
		}
	}
	*///?} else {
	/*// older versions have no particle batches to hand to the card
	public static void clear() {
	}
	*///?}
}
