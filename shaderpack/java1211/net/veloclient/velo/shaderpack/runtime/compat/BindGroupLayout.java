package net.veloclient.velo.shaderpack.runtime.compat;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.gl.UniformType;

/** 26.2's bind group layout for the shader pack runtime on 1.21.11: 1.21.11 declares samplers and uniforms on the pipeline. */
public final class BindGroupLayout {

	public record Uniform(String name, UniformType type) {
	}

	final List<String> samplers;
	final List<Uniform> uniforms;

	private BindGroupLayout(List<String> samplers, List<Uniform> uniforms) {
		this.samplers = samplers;
		this.uniforms = uniforms;
	}

	public static Builder builder() {
		return new Builder();
	}

	public static final class Builder {
		private final List<String> samplers = new ArrayList<>();
		private final List<Uniform> uniforms = new ArrayList<>();

		public Builder withSampler(String name) {
			samplers.add(name);
			return this;
		}

		public Builder withUniform(String name, UniformType type) {
			uniforms.add(new Uniform(name, type));
			return this;
		}

		public BindGroupLayout build() {
			return new BindGroupLayout(List.copyOf(samplers), List.copyOf(uniforms));
		}
	}
}
