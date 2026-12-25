package net.veloclient.velo.shaderpack.runtime.compat;

import java.util.Optional;
import java.util.TreeMap;

import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.resources.Identifier;
import net.veloclient.velo.vk.mc.VeloVkExtras;

/**
 * 26.2's pipeline builder for the shader pack runtime on 26.1, around 26.1's: bind group layouts become the pipeline's
 * own samplers and uniforms, several colour targets one colour state (blending per target goes to Velo's Vulkan
 * device), and a pipeline without vertices gets the empty vertex format.
 */
public final class RenderPipeline {

	private final com.mojang.blaze3d.pipeline.RenderPipeline real;

	private RenderPipeline(com.mojang.blaze3d.pipeline.RenderPipeline real) {
		this.real = real;
	}

	/** A pipeline built with 26.1's own builder (the entity programs: vertex formats, depth and blend of the game's). */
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
		private Optional<DepthStencilState> depth = Optional.empty();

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

		public Builder withDepthStencilState(DepthStencilState state) {
			depth = Optional.ofNullable(state);
			return this;
		}

		public RenderPipeline build() {
			VertexFormat.Mode mode = switch (topology) {
				case TRIANGLES -> VertexFormat.Mode.TRIANGLES;
				case TRIANGLE_STRIP -> VertexFormat.Mode.TRIANGLE_STRIP;
				case LINES -> VertexFormat.Mode.LINES;
			};
			com.mojang.blaze3d.pipeline.RenderPipeline.Builder b = com.mojang.blaze3d.pipeline.RenderPipeline.builder()
					.withLocation(location)
					.withVertexShader(vertex)
					.withFragmentShader(fragment)
					.withVertexFormat(DefaultVertexFormat.EMPTY, mode)
					.withCull(cull)
					.withDepthStencilState(depth);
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
				b.withColorTargetState(new com.mojang.blaze3d.pipeline.ColorTargetState(used.blendFunction(), used.writeMask()));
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
