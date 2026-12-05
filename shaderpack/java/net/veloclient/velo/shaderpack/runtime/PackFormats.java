package net.veloclient.velo.shaderpack.runtime;

import com.mojang.blaze3d.GpuFormat;

/**
 * Pack buffer format names ({@code const int colortex2Format = RGBA16F;}) to blaze3d formats. Three-channel formats
 * become their four-channel version (Vulkan GPUs rarely render into RGB textures); unknown names fall back to the
 * pack format's default, RGBA8.
 */
final class PackFormats {

	private PackFormats() {
	}

	static GpuFormat gpuFormat(String name) {
		if (name == null) {
			return GpuFormat.RGBA8_UNORM;
		}
		return switch (name.trim().toUpperCase(java.util.Locale.ROOT)) {
			case "R8" -> GpuFormat.R8_UNORM;
			case "RG8" -> GpuFormat.RG8_UNORM;
			case "RGB8", "RGBA8", "RGBA" -> GpuFormat.RGBA8_UNORM;
			case "R8_SNORM" -> GpuFormat.R8_SNORM;
			case "RG8_SNORM" -> GpuFormat.RG8_SNORM;
			case "RGB8_SNORM", "RGBA8_SNORM" -> GpuFormat.RGBA8_SNORM;
			case "R16" -> GpuFormat.R16_UNORM;
			case "RG16" -> GpuFormat.RG16_UNORM;
			case "RGB16", "RGBA16" -> GpuFormat.RGBA16_UNORM;
			case "R16_SNORM" -> GpuFormat.R16_SNORM;
			case "RG16_SNORM" -> GpuFormat.RG16_SNORM;
			case "RGB16_SNORM", "RGBA16_SNORM" -> GpuFormat.RGBA16_SNORM;
			case "R16F" -> GpuFormat.R16_FLOAT;
			case "RG16F" -> GpuFormat.RG16_FLOAT;
			case "RGB16F", "RGBA16F" -> GpuFormat.RGBA16_FLOAT;
			case "R32F" -> GpuFormat.R32_FLOAT;
			case "RG32F" -> GpuFormat.RG32_FLOAT;
			case "RGB32F", "RGBA32F" -> GpuFormat.RGBA32_FLOAT;
			case "R11F_G11F_B10F" -> GpuFormat.RG11B10_FLOAT;
			case "RGB10_A2", "RGB10_A2UI" -> GpuFormat.RGB10A2_UNORM;
			case "R8I" -> GpuFormat.R8_SINT;
			case "R8UI" -> GpuFormat.R8_UINT;
			case "R16I" -> GpuFormat.R16_SINT;
			case "R16UI" -> GpuFormat.R16_UINT;
			case "R32I" -> GpuFormat.R32_SINT;
			case "R32UI" -> GpuFormat.R32_UINT;
			case "RG32UI" -> GpuFormat.RG32_UINT;
			case "RGBA8UI" -> GpuFormat.RGBA8_UINT;
			case "RGBA16UI" -> GpuFormat.RGBA16_UINT;
			case "RGBA32UI" -> GpuFormat.RGBA32_UINT;
			default -> GpuFormat.RGBA8_UNORM;
		};
	}

	static boolean isInteger(GpuFormat f) {
		String n = f.name();
		return n.endsWith("_UINT") || n.endsWith("_SINT");
	}

	/** {@code colortexNClearColor = vec4(r, g, b, a)} (or none: {@code fallback} in every channel). */
	static float[] clearColor(String value, float fallback) {
		float[] c = {fallback, fallback, fallback, fallback};
		if (value == null) {
			return c;
		}
		String inner = value.replaceAll("vec[234]", " ").replaceAll("[^0-9.,eE+-]", " ").trim();
		String[] parts = inner.split("[,\\s]+");
		int k = 0;
		for (String p : parts) {
			if (p.isEmpty() || k >= 4) {
				continue;
			}
			try {
				c[k++] = Float.parseFloat(p);
			} catch (NumberFormatException ignored) {
				// leave the fallback
			}
		}
		if (k == 1) {
			java.util.Arrays.fill(c, c[0]);
		}
		return c;
	}
}
