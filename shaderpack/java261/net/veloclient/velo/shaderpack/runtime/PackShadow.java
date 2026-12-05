package net.veloclient.velo.shaderpack.runtime;

import com.mojang.blaze3d.textures.GpuTextureView;

/** 26.1 stand-in for the pack's shadow map (shaderpack/java/.../PackShadow, 26.2): no shadow program runs on 26.1 yet. */
final class PackShadow {

	private PackShadow() {
	}

	GpuTextureView depthView() {
		return null;
	}

	GpuTextureView colorView(int index) {
		return null;
	}
}
