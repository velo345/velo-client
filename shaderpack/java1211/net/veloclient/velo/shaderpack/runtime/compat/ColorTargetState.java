package net.veloclient.velo.shaderpack.runtime.compat;

import java.util.Optional;

import com.mojang.blaze3d.pipeline.BlendFunction;

/** 26.2's per-target colour state for the shader pack runtime on 1.21.11 (1.21.11 has one, without a format). */
public record ColorTargetState(Optional<BlendFunction> blendFunction, GpuFormat format, int writeMask) {

	public static final int WRITE_ALL = 15;
	public static final int WRITE_NONE = 0;
}
