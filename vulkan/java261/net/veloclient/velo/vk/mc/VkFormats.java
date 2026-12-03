package net.veloclient.velo.vk.mc;

import com.mojang.blaze3d.platform.CompareOp;
import com.mojang.blaze3d.textures.TextureFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;

import static org.lwjgl.vulkan.VK13.*;

/** Minecraft's names for things, in Vulkan's. */
final class VkFormats {

	private VkFormats() {
	}

	static int of(TextureFormat format) {
		return switch (format) {
			case RGBA8 -> VK_FORMAT_R8G8B8A8_UNORM;
			case RED8 -> VK_FORMAT_R8_UNORM;
			case RED8I -> VK_FORMAT_R8_SINT;
			case DEPTH32 -> VK_FORMAT_D32_SFLOAT;
		};
	}

	/**
	 * Mirrors how the OpenGL backend sets attributes up. {@code room}: bytes left in the vertex from this attribute on;
	 * {@code floatInput}: the shader reads it as floating point.
	 */
	static int attribute(VertexFormatElement element, int room, boolean floatInput) {
		boolean normalized = element.normalized();
		int count = element.count();
		// three-byte formats are optional on some cards: read the padding byte too where there is one
		if (count == 3 && element.type().size() == 1 && room >= 4) {
			count = 4;
		}
		if (floatInput && !normalized && element.type() != VertexFormatElement.Type.FLOAT) {
			// integer data a shader declares as float: convert the value
			switch (element.type()) {
				case SHORT:
					return new int[] {VK_FORMAT_R16_SSCALED, VK_FORMAT_R16G16_SSCALED, VK_FORMAT_R16G16B16_SSCALED,
							VK_FORMAT_R16G16B16A16_SSCALED}[count - 1];
				case USHORT:
					return new int[] {VK_FORMAT_R16_USCALED, VK_FORMAT_R16G16_USCALED, VK_FORMAT_R16G16B16_USCALED,
							VK_FORMAT_R16G16B16A16_USCALED}[count - 1];
				case UBYTE:
					return new int[] {VK_FORMAT_R8_USCALED, VK_FORMAT_R8G8_USCALED, VK_FORMAT_R8G8B8_USCALED,
							VK_FORMAT_R8G8B8A8_USCALED}[count - 1];
				case BYTE:
					return new int[] {VK_FORMAT_R8_SSCALED, VK_FORMAT_R8G8_SSCALED, VK_FORMAT_R8G8B8_SSCALED,
							VK_FORMAT_R8G8B8A8_SSCALED}[count - 1];
				default:
					break;
			}
		}
		return switch (element.type()) {
			case FLOAT -> new int[] {VK_FORMAT_R32_SFLOAT, VK_FORMAT_R32G32_SFLOAT, VK_FORMAT_R32G32B32_SFLOAT,
					VK_FORMAT_R32G32B32A32_SFLOAT}[count - 1];
			case UBYTE -> (normalized ? new int[] {VK_FORMAT_R8_UNORM, VK_FORMAT_R8G8_UNORM, VK_FORMAT_R8G8B8_UNORM,
					VK_FORMAT_R8G8B8A8_UNORM} : new int[] {VK_FORMAT_R8_UINT, VK_FORMAT_R8G8_UINT, VK_FORMAT_R8G8B8_UINT,
					VK_FORMAT_R8G8B8A8_UINT})[count - 1];
			case BYTE -> (normalized ? new int[] {VK_FORMAT_R8_SNORM, VK_FORMAT_R8G8_SNORM, VK_FORMAT_R8G8B8_SNORM,
					VK_FORMAT_R8G8B8A8_SNORM} : new int[] {VK_FORMAT_R8_SINT, VK_FORMAT_R8G8_SINT, VK_FORMAT_R8G8B8_SINT,
					VK_FORMAT_R8G8B8A8_SINT})[count - 1];
			case USHORT -> (normalized ? new int[] {VK_FORMAT_R16_UNORM, VK_FORMAT_R16G16_UNORM, VK_FORMAT_R16G16B16_UNORM,
					VK_FORMAT_R16G16B16A16_UNORM} : new int[] {VK_FORMAT_R16_UINT, VK_FORMAT_R16G16_UINT, VK_FORMAT_R16G16B16_UINT,
					VK_FORMAT_R16G16B16A16_UINT})[count - 1];
			case SHORT -> (normalized ? new int[] {VK_FORMAT_R16_SNORM, VK_FORMAT_R16G16_SNORM, VK_FORMAT_R16G16B16_SNORM,
					VK_FORMAT_R16G16B16A16_SNORM} : new int[] {VK_FORMAT_R16_SINT, VK_FORMAT_R16G16_SINT, VK_FORMAT_R16G16B16_SINT,
					VK_FORMAT_R16G16B16A16_SINT})[count - 1];
			case UINT -> new int[] {VK_FORMAT_R32_UINT, VK_FORMAT_R32G32_UINT, VK_FORMAT_R32G32B32_UINT,
					VK_FORMAT_R32G32B32A32_UINT}[count - 1];
			case INT -> new int[] {VK_FORMAT_R32_SINT, VK_FORMAT_R32G32_SINT, VK_FORMAT_R32G32B32_SINT,
					VK_FORMAT_R32G32B32A32_SINT}[count - 1];
		};
	}

	/** Quads and lines arrive as triangles (their index buffers say how), as in the OpenGL backend. */
	static int topology(VertexFormat.Mode mode) {
		return switch (mode) {
			case LINES, QUADS, TRIANGLES -> VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST;
			case DEBUG_LINES -> VK_PRIMITIVE_TOPOLOGY_LINE_LIST;
			case DEBUG_LINE_STRIP -> VK_PRIMITIVE_TOPOLOGY_LINE_STRIP;
			case POINTS -> VK_PRIMITIVE_TOPOLOGY_POINT_LIST;
			case TRIANGLE_STRIP -> VK_PRIMITIVE_TOPOLOGY_TRIANGLE_STRIP;
			case TRIANGLE_FAN -> VK_PRIMITIVE_TOPOLOGY_TRIANGLE_FAN;
		};
	}

	static int compare(CompareOp op) {
		return switch (op) {
			case ALWAYS_PASS -> VK_COMPARE_OP_ALWAYS;
			case NEVER_PASS -> VK_COMPARE_OP_NEVER;
			case EQUAL -> VK_COMPARE_OP_EQUAL;
			case NOT_EQUAL -> VK_COMPARE_OP_NOT_EQUAL;
			case LESS_THAN -> VK_COMPARE_OP_LESS;
			case GREATER_THAN -> VK_COMPARE_OP_GREATER;
			case GREATER_THAN_OR_EQUAL -> VK_COMPARE_OP_GREATER_OR_EQUAL;
			default -> VK_COMPARE_OP_LESS_OR_EQUAL;
		};
	}

	static int factor(String name) {
		return switch (name) {
			case "ZERO" -> VK_BLEND_FACTOR_ZERO;
			case "ONE" -> VK_BLEND_FACTOR_ONE;
			case "SRC_COLOR" -> VK_BLEND_FACTOR_SRC_COLOR;
			case "ONE_MINUS_SRC_COLOR" -> VK_BLEND_FACTOR_ONE_MINUS_SRC_COLOR;
			case "DST_COLOR" -> VK_BLEND_FACTOR_DST_COLOR;
			case "ONE_MINUS_DST_COLOR" -> VK_BLEND_FACTOR_ONE_MINUS_DST_COLOR;
			case "SRC_ALPHA" -> VK_BLEND_FACTOR_SRC_ALPHA;
			case "ONE_MINUS_SRC_ALPHA" -> VK_BLEND_FACTOR_ONE_MINUS_SRC_ALPHA;
			case "DST_ALPHA" -> VK_BLEND_FACTOR_DST_ALPHA;
			case "ONE_MINUS_DST_ALPHA" -> VK_BLEND_FACTOR_ONE_MINUS_DST_ALPHA;
			case "CONSTANT_COLOR" -> VK_BLEND_FACTOR_CONSTANT_COLOR;
			case "ONE_MINUS_CONSTANT_COLOR" -> VK_BLEND_FACTOR_ONE_MINUS_CONSTANT_COLOR;
			case "CONSTANT_ALPHA" -> VK_BLEND_FACTOR_CONSTANT_ALPHA;
			case "ONE_MINUS_CONSTANT_ALPHA" -> VK_BLEND_FACTOR_ONE_MINUS_CONSTANT_ALPHA;
			case "SRC_ALPHA_SATURATE" -> VK_BLEND_FACTOR_SRC_ALPHA_SATURATE;
			default -> throw new IllegalArgumentException("unknown blend factor " + name);
		};
	}
}
