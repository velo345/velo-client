package net.veloclient.velo.shaderpack;

/**
 * One sampler the translated program declares.
 *
 * @param name          name in the translated GLSL (bind by this one)
 * @param originalName  name the pack used ({@code texture} becomes {@code velo_texture}, aliases like {@code gaux1} stay)
 * @param glslType      translated type ({@code sampler2D}, {@code samplerCube}, ...; {@code sampler2DShadow} becomes
 *                      {@code sampler2D})
 * @param shadowCompare true when the pack declared it as {@code sampler2DShadow} (the compare happens in GLSL helpers,
 *                      bind it as a plain depth texture with linear filtering)
 */
public record SamplerDecl(String name, String originalName, String glslType, boolean shadowCompare) {
	/**
	 * The texture this sampler reads, with the legacy aliases resolved: {@code gcolor/gdepth/gnormal/composite ->
	 * colortex0-3}, {@code gaux1-4 -> colortex4-7}, {@code texture/tex -> gtexture}, {@code shadow -> shadowtex0}
	 * ({@code watershadow} also reads shadowtex0; when a program uses it, {@code shadow} means shadowtex1).
	 * Everything else is returned unchanged.
	 */
	public String canonicalName() {
		return switch (originalName) {
			case "gcolor" -> "colortex0";
			case "gdepth" -> "colortex1";
			case "gnormal" -> "colortex2";
			case "composite" -> "colortex3";
			case "gaux1" -> "colortex4";
			case "gaux2" -> "colortex5";
			case "gaux3" -> "colortex6";
			case "gaux4" -> "colortex7";
			case "texture", "tex" -> "gtexture";
			case "shadow", "watershadow" -> "shadowtex0";
			default -> originalName;
		};
	}
}
