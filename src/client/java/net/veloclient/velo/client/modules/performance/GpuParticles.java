package net.veloclient.velo.client.modules.performance;

//? if >=1.21.11 && <26.1 {
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gl.UniformType;
import net.minecraft.client.particle.BillboardParticle;
import net.minecraft.client.particle.BillboardParticleSubmittable;
import net.minecraft.client.texture.TextureManager;
import net.minecraft.util.Identifier;
import net.veloclient.velo.VeloClient;
import org.lwjgl.system.MemoryUtil;
//?}

/**
 * Velo Turbo "GPU Particles" (1.21.11): the graphics card turns each particle into its quad. The game keeps a frame's
 * particles as flat arrays (12 floats and 2 ints each) and then rotates, converts and writes four vertices per particle
 * on the render thread; here those arrays are copied to the card as they are - no loop over the particles - and a vertex
 * shader does the rest ({@code core/particle_gpu_1211}). Fragment shader, blending, depth and layer order are vanilla's.
 *
 * <p>The normal path stays for anything unusual: a particle layer with its own pipeline (the whole frame then), a shader
 * pack, a resource pack with its own particle shaders, another mod's mixin on the particle writer, a GPU that is not a
 * known dedicated one, or any error. Off with -Dvelo.gpuParticles=false; -Dvelo.gpuParticlesAB=ms switches back and forth.
 */
public final class GpuParticles {

	private GpuParticles() {
	}

	//? if >=1.21.11 && <26.1 {
	private static final boolean KILL = "false".equals(System.getProperty("velo.gpuParticles"));
	private static final long AB_MS = Long.getLong("velo.gpuParticlesAB", 0L);
	private static final int QUAD_BYTES = 48;
	private static final int EXTRA_BYTES = 8;
	private static final int RING = 3;

	private static final java.util.Map<RenderPipeline, RenderPipeline> TWINS = new java.util.IdentityHashMap<>();
	private static String gateReason;
	private static Boolean packShaders;
	private static boolean failed;
	private static boolean storeChecked;
	// particles per draw, and the step a draw's first particle must be a multiple of (uniform offset alignment)
	private static int window;
	private static int step;
	private static GpuBuffer zeros;

	public static boolean active() {
		if (KILL || failed || !PerformanceBoostModule.turbo || !PerformanceBoostModule.gpuParticles
				|| net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.entities != null
				|| net.veloclient.velo.client.util.IrisPack.inUse() || !RenderSystem.isOnRenderThread()) {
			return false;
		}
		if (AB_MS > 0 && (System.currentTimeMillis() / AB_MS) % 2 == 1) {
			return false;
		}
		if (gateReason == null) {
			gateReason = gate();
			if (gateReason.isEmpty()) {
				VeloClient.LOGGER.info("[Velo] GPU particles on ({} per draw)", window);
			} else {
				VeloClient.LOGGER.info("[Velo] GPU particles off: {}", gateReason);
			}
		}
		return gateReason.isEmpty() && !packShaders();
	}

	private static String gate() {
		try {
			var device = RenderSystem.getDevice();
			String name = device.getRenderer();
			if (!AutoVulkan.goodVulkanGpu(name)) {
				// integrated / unknown / software GPUs: vanilla's path (unmeasured there - never risk it)
				return "not a known dedicated GPU (" + name + ")";
			}
			String foreign = foreignMixin(BillboardParticleSubmittable.class);
			if (foreign != null) {
				return foreign;
			}
			int align = Math.max(16, device.getUniformOffsetAlignment());
			int quadStep = align / gcd(align, QUAD_BYTES);
			int extraStep = align / gcd(align, EXTRA_BYTES);
			step = quadStep / gcd(quadStep, extraStep) * extraStep;
			if ((step & 1) != 0) {
				step *= 2; // the shader reads two particles' colour and light from one vector
			}
			window = 65536 / QUAD_BYTES / step * step;
			if (window == 0) {
				return "uniform offset alignment " + align;
			}
			for (RenderPipeline vanilla : new RenderPipeline[] {RenderPipelines.OPAQUE_PARTICLE, RenderPipelines.TRANSLUCENT_PARTICLE}) {
				RenderPipeline twin = twin(vanilla);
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

	private static String foreignMixin(Class<?> c) {
		var info = org.spongepowered.asm.mixin.transformer.ClassInfo.forName(c.getName().replace('.', '/'));
		if (info == null) {
			return null;
		}
		for (var mixin : info.getAppliedMixins()) {
			String name = mixin.getClassName();
			if (!name.startsWith("net.veloclient.") && !name.startsWith("net.caffeinemc.mods.sodium.")) {
				return "mixin " + name + " on " + c.getName();
			}
		}
		return null;
	}

	private static int gcd(int a, int b) {
		return b == 0 ? a : gcd(b, a % b);
	}

	private static RenderPipeline twin(RenderPipeline v) {
		var b = RenderPipeline.builder()
				.withLocation(Identifier.of("velo-client", "pipeline/gpu_particle/" + v.getLocation().getPath()))
				.withVertexShader(Identifier.of("velo-client", "core/particle_gpu_1211"))
				.withFragmentShader(v.getFragmentShader())
				.withShaderDefine("VELO_WINDOW", window);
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
		b.withUniform("VeloQuads", UniformType.UNIFORM_BUFFER);
		b.withUniform("VeloExtra", UniformType.UNIFORM_BUFFER);
		v.getBlendFunction().ifPresent(b::withBlend);
		b.withDepthTestFunction(v.getDepthTestFunction());
		b.withPolygonMode(v.getPolygonMode());
		b.withCull(v.isCull());
		b.withColorWrite(v.isWriteColor(), v.isWriteAlpha());
		b.withDepthWrite(v.isWriteDepth());
		b.withColorLogic(v.getColorLogic());
		b.withDepthBias(v.getDepthBiasScaleFactor(), v.getDepthBiasConstant());
		b.withVertexFormat(net.minecraft.client.render.VertexFormats.POSITION, VertexFormat.DrawMode.QUADS);
		return b.build();
	}

	// A resource pack with its own particle shaders keeps vanilla's path (the twins bring their own vertex shader).
	private static boolean packShaders() {
		if (packShaders == null) {
			var manager = net.minecraft.client.MinecraftClient.getInstance().getResourceManager();
			boolean replaced = false;
			for (String file : new String[] {"shaders/core/particle.vsh", "shaders/core/particle.fsh", "shaders/include/fog.glsl",
					"shaders/include/projection.glsl", "shaders/include/dynamictransforms.glsl"}) {
				var resource = manager.getResource(Identifier.ofVanilla(file));
				if (resource.isPresent() && !"vanilla".equals(resource.get().getPackId())) {
					replaced = true;
				}
			}
			packShaders = replaced;
			if (replaced) {
				VeloClient.LOGGER.info("[Velo] GPU particles: a pack replaces the particle shaders - particles stay on the normal path");
			}
		}
		return packShaders;
	}

	private static void fail(Throwable t) {
		if (!failed) {
			failed = true;
			VeloClient.LOGGER.error("[Velo] GPU particles failed - back to the normal path for this session", t);
		}
	}

	private static final class Layer {
		BillboardParticle.RenderType type;
		ParticleStore store;
		int start;
		int count;
	}

	/** One particle submittable's buffers and this frame's layers. */
	public static final class Frame {

		private final GpuBuffer[][] ring = new GpuBuffer[RING][2];
		private final java.util.ArrayList<Layer> layers = new java.util.ArrayList<>();
		private int layerCount;
		private int at;
		private int largestDraw;
		private java.nio.ByteBuffer quadBytes;
		private java.nio.ByteBuffer extraBytes;
		private GpuBufferSlice transforms;
		private BillboardParticleSubmittable.Buffers marker;

		/** Copies this frame's particles to the card; null = leave the frame to the normal path. */
		public BillboardParticleSubmittable.Buffers upload(java.util.Map<?, ?> byType) {
			marker = null;
			try {
				layerCount = 0;
				largestDraw = 0;
				int total = 0;
				for (var e : byType.entrySet()) {
					ParticleStore store = (ParticleStore) e.getValue();
					if (!storeChecked) {
						// the arrays' class is not visible by name, so it is checked on the first one seen
						storeChecked = true;
						String foreign = foreignMixin(e.getValue().getClass());
						if (foreign != null) {
							gateReason = foreign;
							VeloClient.LOGGER.info("[Velo] GPU particles off: {}", foreign);
							return null;
						}
					}
					int count = store.velo$count();
					if (count == 0) {
						continue;
					}
					var type = (BillboardParticle.RenderType) e.getKey();
					if (!TWINS.containsKey(type.pipeline())) {
						return null;
					}
					if (layerCount == layers.size()) {
						layers.add(new Layer());
					}
					Layer layer = layers.get(layerCount++);
					layer.type = type;
					layer.store = store;
					layer.start = total;
					layer.count = count;
					total += (count + step - 1) / step * step;
					largestDraw = Math.max(largestDraw, Math.min(count, window));
				}
				if (layerCount == 0) {
					return null;
				}
				var device = RenderSystem.getDevice();
				at = (at + 1) % RING;
				// every draw binds a whole window from its first particle, so there is a window of room at the end
				GpuBuffer quads = ensure(0, (long) (total + window) * QUAD_BYTES, "Velo GPU particle quads");
				GpuBuffer extra = ensure(1, (long) (total + window) * EXTRA_BYTES, "Velo GPU particle colours");
				quadBytes = scratch(quadBytes, total * QUAD_BYTES);
				extraBytes = scratch(extraBytes, total * EXTRA_BYTES);
				var floats = quadBytes.asFloatBuffer();
				var ints = extraBytes.asIntBuffer();
				for (int i = 0; i < layerCount; i++) {
					Layer layer = layers.get(i);
					floats.put(layer.start * 12, layer.store.velo$floats(), 0, layer.count * 12);
					ints.put(layer.start * 2, layer.store.velo$ints(), 0, layer.count * 2);
					layer.store = null;
				}
				quadBytes.limit(total * QUAD_BYTES);
				extraBytes.limit(total * EXTRA_BYTES);
				var encoder = device.createCommandEncoder();
				encoder.writeToBuffer(quads.slice(0, total * QUAD_BYTES), quadBytes);
				encoder.writeToBuffer(extra.slice(0, total * EXTRA_BYTES), extraBytes);
				if (zeros == null) {
					var empty = MemoryUtil.memCalloc(window * 4 * 12);
					try {
						zeros = device.createBuffer(() -> "Velo GPU particle zeros", GpuBuffer.USAGE_VERTEX, empty);
					} finally {
						MemoryUtil.memFree(empty);
					}
				}
				// grows (and uploads) the shared quad indices now - nothing may upload once a pass is open
				RenderSystem.getSequentialBuffer(VertexFormat.DrawMode.QUADS).getIndexBuffer(largestDraw * 6);
				transforms = RenderSystem.getDynamicUniforms().write(RenderSystem.getModelViewMatrix(),
						new org.joml.Vector4f(1f, 1f, 1f, 1f), new org.joml.Vector3f(), new org.joml.Matrix4f());
				marker = new BillboardParticleSubmittable.Buffers(0, transforms, java.util.Map.of());
				return marker;
			} catch (Throwable t) {
				fail(t);
				return null;
			}
		}

		public boolean owns(BillboardParticleSubmittable.Buffers buffers) {
			return buffers != null && buffers == marker;
		}

		public void draw(RenderPass pass, TextureManager textures, boolean translucent) {
			try {
				boolean bound = false;
				for (int i = 0; i < layerCount; i++) {
					Layer layer = layers.get(i);
					if (layer.type.translucent() != translucent) {
						continue;
					}
					if (!bound) {
						bound = true;
						var indices = RenderSystem.getSequentialBuffer(VertexFormat.DrawMode.QUADS);
						pass.setVertexBuffer(0, zeros);
						pass.setIndexBuffer(indices.getIndexBuffer(largestDraw * 6), indices.getIndexType());
						pass.setUniform("DynamicTransforms", transforms);
					}
					pass.setPipeline(TWINS.get(layer.type.pipeline()));
					var texture = textures.getTexture(layer.type.textureAtlasLocation());
					pass.bindTexture("Sampler0", texture.getGlTextureView(), texture.getSampler());
					for (int first = 0; first < layer.count; first += window) {
						int from = layer.start + first;
						pass.setUniform("VeloQuads", ring[at][0].slice(from * QUAD_BYTES, window * QUAD_BYTES));
						pass.setUniform("VeloExtra", ring[at][1].slice(from * EXTRA_BYTES, window * EXTRA_BYTES));
						pass.drawIndexed(0, 0, Math.min(window, layer.count - first) * 6, 1);
					}
				}
			} catch (Throwable t) {
				fail(t);
			}
		}

		private GpuBuffer ensure(int which, long need, String label) {
			GpuBuffer buffer = ring[at][which];
			if (buffer == null || buffer.size() < need) {
				if (buffer != null) {
					buffer.close();
				}
				buffer = RenderSystem.getDevice().createBuffer(() -> label, GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST,
						(int) (Long.highestOneBit(need - 1) << 1));
				ring[at][which] = buffer;
			}
			return buffer;
		}

		private static java.nio.ByteBuffer scratch(java.nio.ByteBuffer buffer, int need) {
			if (buffer == null || buffer.capacity() < need) {
				if (buffer != null) {
					MemoryUtil.memFree(buffer);
				}
				buffer = MemoryUtil.memAlloc(Math.max(16 * 1024, need * 2));
			}
			buffer.clear();
			return buffer;
		}
	}
	//?}

	/** Resource reload: shaders and packs may have changed. */
	public static void clear() {
		//? if >=1.21.11 && <26.1 {
		packShaders = null;
		gateReason = null;
		storeChecked = false;
		TWINS.clear();
		//?}
	}
}
