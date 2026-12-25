package net.veloclient.velo.shaderpack;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The uniform names the pack format defines, with their standard GLSL types. The translator moves every declared
 * uniform found here (or in shaders.properties {@code uniform.*}) into the {@code VeloPackUniforms} block; the runtime
 * fills the values by name. A program may declare a different type (e.g. {@code float} for an int uniform); the block
 * keeps the program's type and the runtime converts when it writes.
 * <p>
 * It also lists the stand-ins for fixed-function state that GBUFFERS/SHADOW programs read ({@link #FIXED_FUNCTION}),
 * which the runtime binds in phase 2.
 */
public final class PackUniforms {
	private PackUniforms() {
	}

	/** Standard pack uniforms: name -> GLSL type. */
	public static final Map<String, String> STANDARD;

	/**
	 * Fixed-function replacements in the uniform block (GBUFFERS/SHADOW only; FULLSCREEN uses constants):
	 * {@code gl_ModelViewMatrix -> velo_ModelViewMatrix}, {@code gl_ProjectionMatrix -> velo_ProjectionMatrix},
	 * {@code gl_NormalMatrix -> velo_NormalMatrix}, {@code gl_TextureMatrix[n] -> velo_TextureMatrix[n]} (2 entries:
	 * 0 = texture, 1 = lightmap). Inverses and the MVP are computed in GLSL from these.
	 */
	public static final Map<String, String> FIXED_FUNCTION;

	/**
	 * Vertex attributes of GBUFFERS/SHADOW programs: {@code gl_Vertex -> velo_Vertex (vec4)}, {@code gl_Color ->
	 * velo_Color (vec4)}, {@code gl_MultiTexCoord0 -> velo_MultiTexCoord0 (vec4)}, {@code gl_MultiTexCoord1 ->
	 * velo_MultiTexCoord1 (vec4, lightmap)}, {@code gl_MultiTexCoord2 -> velo_MultiTexCoord2}, {@code gl_Normal ->
	 * velo_Normal (vec3)}. Pack-declared attributes ({@code mc_Entity}, {@code mc_midTexCoord}, {@code at_tangent},
	 * {@code at_midBlock}, {@code at_velocity}) keep their names and declared types as {@code in} variables.
	 */
	public static final Map<String, String> VERTEX_ATTRIBUTES;

	/**
	 * Core-profile vertex attributes packs may use without declaring them (the loader declares them): name -> type.
	 * GBUFFERS/SHADOW get them as {@code in} variables; FULLSCREEN as constants from the quad.
	 */
	public static final Map<String, String> IMPLICIT_ATTRIBUTES;

	/** Core-profile matrices packs may use without declaring them; added to the block when referenced. */
	public static final java.util.List<String> IMPLICIT_UNIFORMS = java.util.List.of("modelViewMatrix", "modelViewMatrixInverse",
			"projectionMatrix", "projectionMatrixInverse", "normalMatrix", "textureMatrix", "chunkOffset");

	static {
		Map<String, String> ia = new LinkedHashMap<>();
		ia.put("vaPosition", "vec3");
		ia.put("vaColor", "vec4");
		ia.put("vaUV0", "vec2");
		ia.put("vaUV1", "ivec2");
		ia.put("vaUV2", "ivec2");
		ia.put("vaNormal", "vec3");
		IMPLICIT_ATTRIBUTES = Collections.unmodifiableMap(ia);

		Map<String, String> m = new LinkedHashMap<>();
		// matrices
		for (String n : new String[] { "gbufferModelView", "gbufferModelViewInverse", "gbufferProjection", "gbufferProjectionInverse",
				"gbufferPreviousModelView", "gbufferPreviousProjection", "shadowModelView", "shadowModelViewInverse", "shadowProjection",
				"shadowProjectionInverse", "modelViewMatrix", "modelViewMatrixInverse", "projectionMatrix", "projectionMatrixInverse",
				"textureMatrix", "dhProjection", "dhProjectionInverse", "dhPreviousProjection", "vxModelView", "vxModelViewInv",
				"vxModelViewPrev", "vxProj", "vxProjInv", "vxProjPrev" }) {
			m.put(n, "mat4");
		}
		m.put("normalMatrix", "mat3");
		// camera and world
		for (String n : new String[] { "cameraPosition", "previousCameraPosition", "cameraPositionFract", "previousCameraPositionFract",
				"sunPosition", "moonPosition", "shadowLightPosition", "upPosition", "skyColor", "fogColor", "eyePosition",
				"relativeEyePosition", "playerLookVector", "playerBodyVector", "endFlashPosition", "chunkOffset" }) {
			m.put(n, "vec3");
		}
		m.put("cameraPositionInt", "ivec3");
		m.put("previousCameraPositionInt", "ivec3");
		m.put("lightningBoltPosition", "vec4");
		m.put("entityColor", "vec4");
		m.put("spriteBounds", "vec4");
		m.put("eyeBrightness", "ivec2");
		m.put("eyeBrightnessSmooth", "ivec2");
		m.put("atlasSize", "ivec2");
		m.put("terrainTextureSize", "ivec2");
		for (String n : new String[] { "sunAngle", "shadowAngle", "frameTimeCounter", "frameTime", "rainStrength", "wetness", "viewWidth",
				"viewHeight", "aspectRatio", "near", "far", "nightVision", "blindness", "darknessFactor", "darknessLightFactor",
				"screenBrightness", "fogStart", "fogEnd", "fogDensity", "eyeAltitude", "centerDepthSmooth", "playerMood", "temperature",
				"rainfall", "thunderStrength", "alphaTestRef", "dhNearPlane", "dhFarPlane", "cloudHeight", "endFlashIntensity",
				"currentPlayerHealth", "maxPlayerHealth", "currentPlayerHunger", "maxPlayerHunger", "currentPlayerAir",
				"maxPlayerAir", "currentPlayerArmor", "maxPlayerArmor", "constantMood", "ambientLight", "fogMode", "fogShape",
				"skyLightLevel" }) {
			m.put(n, "float");
		}
		for (String n : new String[] { "frameCounter", "worldTime", "worldDay", "moonPhase", "isEyeInWater", "heldItemId", "heldItemId2",
				"heldBlockLightValue", "heldBlockLightValue2", "entityId", "blockEntityId", "currentRenderedItemId", "renderStage",
				"biome", "biome_category", "biome_precipitation", "hideGUI", "dhRenderDistance", "vxRenderDistance", "bedrockLevel",
				"heightLimit", "logicalHeightLimit", "currentDimension" }) {
			m.put(n, "int");
		}
		for (String n : new String[] { "invisible", "is_invisible", "isRightHanded", "is_sneaking", "is_sprinting", "is_hurt",
				"is_burning", "is_on_ground", "isSpectator", "hasCeiling", "hasSkylight", "firstPersonCamera" }) {
			m.put(n, "bool");
		}
		STANDARD = Collections.unmodifiableMap(m);

		Map<String, String> f = new LinkedHashMap<>();
		f.put("velo_ModelViewMatrix", "mat4");
		f.put("velo_ProjectionMatrix", "mat4");
		f.put("velo_NormalMatrix", "mat3");
		f.put("velo_TextureMatrix", "mat4[2]");
		FIXED_FUNCTION = Collections.unmodifiableMap(f);

		Map<String, String> a = new LinkedHashMap<>();
		a.put("velo_Vertex", "vec4");
		a.put("velo_Color", "vec4");
		a.put("velo_MultiTexCoord0", "vec4");
		a.put("velo_MultiTexCoord1", "vec4");
		a.put("velo_MultiTexCoord2", "vec4");
		a.put("velo_Normal", "vec3");
		VERTEX_ATTRIBUTES = Collections.unmodifiableMap(a);
	}

	/** Standard type of a pack uniform, null when the name is not standard. */
	public static String type(String name) {
		return STANDARD.get(name);
	}

	/** True when the name is a standard pack uniform. */
	public static boolean isKnown(String name) {
		return STANDARD.containsKey(name);
	}
}
