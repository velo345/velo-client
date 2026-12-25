package net.veloclient.velo.shaderpack.runtime;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import org.lwjgl.system.MemoryUtil;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.textures.GpuTexture;

import net.veloclient.velo.shaderpack.LoadedPack;

/**
 * Raw pack textures (.dat files, TEXTURE_1D/2D/3D): the texel data as the pack's layout describes it, in a format every
 * Vulkan device can sample - three-channel data gets an alpha channel (1.0), the component type picks UNORM / SNORM /
 * float. 3D textures are real 3D images (PackVk).
 */
final class PackTextures {
	private PackTextures() {
	}

	static GpuTexture uploadRaw(String label, LoadedPack.Raw raw) {
		int comps = switch (raw.pixelFormat()) {
			case "RED", "RED_INTEGER", "R" -> 1;
			case "RG", "RG_INTEGER" -> 2;
			case "RGB", "BGR", "RGB_INTEGER" -> 3;
			case "RGBA", "BGRA", "RGBA_INTEGER", "BGRA_INTEGER" -> 4;
			default -> throw new IllegalArgumentException("pixel format " + raw.pixelFormat());
		};
		int size = switch (raw.pixelType()) {
			case "UNSIGNED_BYTE", "BYTE" -> 1;
			case "UNSIGNED_SHORT", "SHORT", "HALF_FLOAT" -> 2;
			case "FLOAT", "UNSIGNED_INT", "INT" -> 4;
			default -> throw new IllegalArgumentException("pixel type " + raw.pixelType());
		};
		boolean bgr = raw.pixelFormat().startsWith("BGR");
		int outComps = comps == 3 ? 4 : comps;
		GpuFormat format = format(outComps, raw.pixelType(), raw.internalFormat());
		int w = raw.width(), h = raw.height(), d = raw.depth();
		long texels = (long) w * h * d;
		byte[] src = raw.data();
		if (src.length < texels * comps * size) {
			throw new IllegalArgumentException("file has " + src.length + " bytes, the layout needs " + texels * comps * size);
		}
		ByteBuffer out = MemoryUtil.memAlloc((int) (texels * outComps * size)).order(ByteOrder.nativeOrder());
		try {
			byte[] one = one(raw.pixelType());
			for (long t = 0; t < texels; t++) {
				int in = (int) (t * comps * size);
				for (int c = 0; c < outComps; c++) {
					int from = c;
					if (bgr && c < 3) {
						from = 2 - c;
					}
					if (c < comps) {
						for (int b = 0; b < size; b++) {
							out.put(src[in + from * size + b]);
						}
					} else {
						out.put(one);
					}
				}
			}
			out.flip();
			GpuTexture texture = PackVk.createTexture(label, format, w, h, d, false, 0);
			PackVk.upload(texture, out, w, h, d);
			return texture;
		} finally {
			MemoryUtil.memFree(out);
		}
	}

	/** The value 1.0 (full alpha) in that component type, little endian like the data. */
	private static byte[] one(String type) {
		return switch (type) {
			case "UNSIGNED_BYTE" -> new byte[] { (byte) 0xFF };
			case "BYTE" -> new byte[] { 0x7F };
			case "UNSIGNED_SHORT" -> new byte[] { (byte) 0xFF, (byte) 0xFF };
			case "SHORT" -> new byte[] { (byte) 0xFF, 0x7F };
			case "HALF_FLOAT" -> new byte[] { 0x00, 0x3C };
			case "FLOAT" -> new byte[] { 0x00, 0x00, (byte) 0x80, 0x3F };
			case "UNSIGNED_INT", "INT" -> new byte[] { 1, 0, 0, 0 };
			default -> throw new IllegalArgumentException(type);
		};
	}

	private static GpuFormat format(int comps, String type, String internal) {
		boolean integer = internal.endsWith("UI") || internal.endsWith("I") && !internal.endsWith("F");
		return switch (type) {
			case "UNSIGNED_BYTE" -> integer ? pick(comps, GpuFormat.R8_UINT, GpuFormat.RG8_UINT, GpuFormat.RGBA8_UINT)
					: pick(comps, GpuFormat.R8_UNORM, GpuFormat.RG8_UNORM, GpuFormat.RGBA8_UNORM);
			case "BYTE" -> integer ? pick(comps, GpuFormat.R8_SINT, GpuFormat.RG8_SINT, GpuFormat.RGBA8_SINT)
					: pick(comps, GpuFormat.R8_SNORM, GpuFormat.RG8_SNORM, GpuFormat.RGBA8_SNORM);
			case "UNSIGNED_SHORT" -> integer ? pick(comps, GpuFormat.R16_UINT, GpuFormat.RG16_UINT, GpuFormat.RGBA16_UINT)
					: pick(comps, GpuFormat.R16_UNORM, GpuFormat.RG16_UNORM, GpuFormat.RGBA16_UNORM);
			case "SHORT" -> integer ? pick(comps, GpuFormat.R16_SINT, GpuFormat.RG16_SINT, GpuFormat.RGBA16_SINT)
					: pick(comps, GpuFormat.R16_SNORM, GpuFormat.RG16_SNORM, GpuFormat.RGBA16_SNORM);
			case "HALF_FLOAT" -> pick(comps, GpuFormat.R16_FLOAT, GpuFormat.RG16_FLOAT, GpuFormat.RGBA16_FLOAT);
			case "FLOAT" -> pick(comps, GpuFormat.R32_FLOAT, GpuFormat.RG32_FLOAT, GpuFormat.RGBA32_FLOAT);
			case "UNSIGNED_INT" -> pick(comps, GpuFormat.R32_UINT, GpuFormat.RG32_UINT, GpuFormat.RGBA32_UINT);
			case "INT" -> pick(comps, GpuFormat.R32_SINT, GpuFormat.RG32_SINT, GpuFormat.RGBA32_SINT);
			default -> throw new IllegalArgumentException(type);
		};
	}

	private static GpuFormat pick(int comps, GpuFormat one, GpuFormat two, GpuFormat four) {
		return comps == 1 ? one : comps == 2 ? two : four;
	}
}
