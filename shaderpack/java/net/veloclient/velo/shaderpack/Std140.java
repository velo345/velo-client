package net.veloclient.velo.shaderpack;

/**
 * std140 layout rules for the scalar, vector and matrix types packs use as uniforms.
 * Scalars align to 4, vec2 to 8, vec3/vec4 to 16; matrices are arrays of column vectors and every array element
 * (and every matrix column) is rounded up to 16 bytes.
 */
public final class Std140 {
	private Std140() {
	}

	/** Base alignment of a non-array member. */
	public static int alignment(String type) {
		int[] s = shape(type);
		if (s[1] > 0) return 16; // matrix columns are vec4-aligned
		return switch (s[0]) {
			case 1 -> 4;
			case 2 -> 8;
			default -> 16;
		};
	}

	/** Size in bytes of a non-array member. */
	public static int size(String type) {
		int[] s = shape(type);
		if (s[1] > 0) return 16 * s[1];
		return 4 * s[0];
	}

	/** Alignment of a member with {@code arrayLength} elements (0 = not an array). */
	public static int alignment(String type, int arrayLength) {
		return arrayLength > 0 ? 16 : alignment(type);
	}

	/** Size of a member with {@code arrayLength} elements (0 = not an array): each element padded to 16. */
	public static int size(String type, int arrayLength) {
		if (arrayLength <= 0) return size(type);
		int stride = roundUp(size(type), 16);
		return stride * arrayLength;
	}

	/** Byte stride between array elements (16 for every scalar/vector, 16 * columns for matrices). */
	public static int arrayStride(String type) {
		return roundUp(size(type), 16);
	}

	/** Offset for the next member given the current end of the block. */
	public static int place(int end, String type, int arrayLength) {
		return roundUp(end, alignment(type, arrayLength));
	}

	public static int roundUp(int v, int a) {
		return (v + a - 1) / a * a;
	}

	/** True for types this helper can lay out. */
	public static boolean supported(String type) {
		try {
			shape(type);
			return true;
		} catch (IllegalArgumentException e) {
			return false;
		}
	}

	/** {components per column (or scalar/vector size), columns (0 = not a matrix)}. */
	private static int[] shape(String type) {
		switch (type) {
			case "float", "int", "uint", "bool":
				return new int[] { 1, 0 };
			default:
				break;
		}
		if (type.matches("[iub]?vec[234]")) return new int[] { type.charAt(type.length() - 1) - '0', 0 };
		if (type.matches("mat[234]")) {
			int n = type.charAt(3) - '0';
			return new int[] { n, n };
		}
		if (type.matches("mat[234]x[234]")) {
			// matCxR: C columns of R rows; std140 still pads each column to 16
			return new int[] { type.charAt(5) - '0', type.charAt(3) - '0' };
		}
		throw new IllegalArgumentException("no std140 layout for " + type);
	}
}
