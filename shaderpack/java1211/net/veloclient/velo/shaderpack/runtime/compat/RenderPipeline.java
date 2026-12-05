package net.veloclient.velo.shaderpack.runtime.compat;

import java.util.TreeMap;

import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.util.Identifier;
import net.veloclient.velo.vk.mc.VeloVkExtras;

/**
 * 26.2's pipeline builder for the shader pack runtime on 1.21.11, around 1.21.11's: bind group layouts become the pipeline's
 * own samplers and uniforms, several colour targets one colour state (blending per target goes to Velo's Vulkan
 * device), and a pipeline without vertices gets the empty vertex format.
 */
public final class RenderPipeline {

	private final com.mojang.blaze3d.pipeline.RenderPipeline real;

	private RenderPipeline(com.mojang.blaze3d.pipeline.RenderPipeline real) {
		this.real = real;
	}

	/** A pipeline built with 1.21.11's own builder (the entity programs: vertex formats, depth and blend of the game's). */
	public static RenderPipeline of(com.mojang.blaze3d.pipeline.RenderPipeline real) {
		return new RenderPipeline(real);
	}

	public com.mojang.blaze3d.pipeline.RenderPipeline real() {
		return real;
	}

	public Identifier getLocation() {
		return real.getLocation();
	}

	public static Builder builder() {
		return new Builder();
	}

	public static final class Builder {
		private Identifier location;
		private Identifier vertex;
		private Identifier fragment;
		private PrimitiveTopology topology = PrimitiveTopology.TRIANGLES;
		private boolean cull = true;
		private BindGroupLayout layout;
		private final TreeMap<Integer, ColorTargetState> targets = new TreeMap<>();

		public Builder withLocation(Identifier location) {
			this.location = location;
			return this;
		}

		public Builder withVertexShader(Identifier id) {
			vertex = id;
			return this;
		}

		public Builder withFragmentShader(Identifier id) {
			fragment = id;
			return this;
		}

		public Builder withPrimitiveTopology(PrimitiveTopology topology) {
			this.topology = topology;
			return this;
		}

		public Builder withCull(boolean cull) {
			this.cull = cull;
			return this;
		}

		public Builder withBindGroupLayout(BindGroupLayout layout) {
			this.layout = layout;
			return this;
		}

		public Builder withColorTargetState(int index, ColorTargetState state) {
			targets.put(index, state);
			return this;
		}

		public RenderPipeline build() {
			VertexFormat.DrawMode mode = switch (topology) {
				case TRIANGLES -> VertexFormat.DrawMode.TRIANGLES;
				case TRIANGLE_STRIP -> VertexFormat.DrawMode.TRIANGLE_STRIP;
				case LINES -> VertexFormat.DrawMode.LINES;
			};
			com.mojang.blaze3d.pipeline.RenderPipeline.Builder b = com.mojang.blaze3d.pipeline.RenderPipeline.builder()
					.withLocation(location)
					.withVertexShader(vertex)
					.withFragmentShader(fragment)
					.withVertexFormat(VertexFormats.EMPTY, mode)
					.withCull(cull)
					// the runtime's pipelines are screen passes: no depth test or write (26.2 without a depth state)
					.withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST)
					.withDepthWrite(false);
			if (layout != null) {
				for (String s : layout.samplers) {
					b.withSampler(s);
				}
				for (BindGroupLayout.Uniform u : layout.uniforms) {
					b.withUniform(u.name(), u.type());
				}
			}
			ColorTargetState first = targets.isEmpty() ? null : targets.firstEntry().getValue();
			boolean blends = false;
			int blendOff = 0;
			if (first != null) {
				// one state for all targets: the first that blends (or the first), the others' blending off by mask
				ColorTargetState blending = null;
				for (ColorTargetState t : targets.values()) {
					if (t.blendFunction().isPresent()) {
						blending = t;
						break;
					}
				}
				ColorTargetState used = blending != null ? blending : first;
				blends = blending != null;
				if (used.blendFunction().isPresent()) {
					b.withBlend(used.blendFunction().get());
				} else {
					b.withoutBlend();
				}
				b.withColorWrite((used.writeMask() & 7) != 0, (used.writeMask() & 8) != 0);
				for (var e : targets.entrySet()) {
					if (blends && e.getValue().blendFunction().isEmpty()) {
						blendOff |= 1 << e.getKey();
					}
				}
			}
			RenderPipeline built = new RenderPipeline(b.build());
			if (blendOff != 0 && VeloVkExtras.active()) {
				VeloVkExtras.blendOff(built.real, blendOff);
			}
			return built;
		}
	}
}
