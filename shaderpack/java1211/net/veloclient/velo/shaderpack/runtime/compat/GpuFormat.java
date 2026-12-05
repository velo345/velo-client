package net.veloclient.velo.shaderpack.runtime.compat;

/**
 * 26.2's texture formats for the shader pack runtime on 1.21.11 (whose own API only knows RGBA8, RED8, RED8I, DEPTH32):
 * Velo's Vulkan device makes them (VeloVkExtras, by their OpenGL name).
 */
public enum GpuFormat {
	RGBA8_UNORM("RGBA8"),
	R8_UNORM("R8"),
	RG8_UNORM("RG8"),
	R8_SNORM("R8_SNORM"),
	RG8_SNORM("RG8_SNORM"),
	RGBA8_SNORM("RGBA8_SNORM"),
	R16_UNORM("R16"),
	RG16_UNORM("RG16"),
	RGBA16_UNORM("RGBA16"),
	R16_SNORM("R16_SNORM"),
	RG16_SNORM("RG16_SNORM"),
	RGBA16_SNORM("RGBA16_SNORM"),
	R16_FLOAT("R16F"),
	RG16_FLOAT("RG16F"),
	RGBA16_FLOAT("RGBA16F"),
	R32_FLOAT("R32F"),
	RG32_FLOAT("RG32F"),
	RGBA32_FLOAT("RGBA32F"),
	RG11B10_FLOAT("R11F_G11F_B10F"),
	RGB10A2_UNORM("RGB10_A2"),
	R8_SINT("R8I"),
	R8_UINT("R8UI"),
	R16_SINT("R16I"),
	R16_UINT("R16UI"),
	R32_SINT("R32I"),
	R32_UINT("R32UI"),
	RG32_UINT("RG32UI"),
	RG8_UINT("RG8UI"),
	RG8_SINT("RG8I"),
	RGBA8_SINT("RGBA8I"),
	RG16_UINT("RG16UI"),
	RG16_SINT("RG16I"),
	RGBA16_SINT("RGBA16I"),
	RG32_SINT("RG32I"),
	RGBA32_SINT("RGBA32I"),
	RGBA8_UINT("RGBA8UI"),
	RGBA16_UINT("RGBA16UI"),
	RGBA32_UINT("RGBA32UI"),
	D32_FLOAT("DEPTH32");

	/** The OpenGL name VeloVkExtras knows it by. */
	public final String glName;

	GpuFormat(String glName) {
		this.glName = glName;
	}
}
