package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
//? if >=26.2 {
/*import net.veloclient.velo.client.modules.rendering.VeloShadersModule;
import net.veloclient.velo.client.modules.rendering.VeloShadowMap;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.nio.ByteBuffer;
*///?}

/**
 * Velo Shaders with Sodium: Sodium draws terrain with its own shaders and its own globals block
 * ({@code u_Globals}, 184 bytes used of a 256-byte slot). The spare tail from offset 192 carries
 * the first 64 bytes of Velo's shader data (VeloSun, VeloCam, VeloSky, VeloPack) - the pack's
 * {@code sodium:globals.glsl} declares them there. Copied from this frame's vanilla Globals data.
 *
 * <p>Sodium 0.9.4 added a vec3 camera offset and uses 200 bytes: only 56 are left, so there the sky colour and rain
 * go in one int at 200 (8 bits each) and VeloSun, VeloCam, VeloPack follow at 208, 224, 240.
 */
@Pseudo
//? if >=26.2 {
/*@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.UniformBufferManager$GlobalUniforms", remap = false)
public abstract class VeloShadersSodiumMixin {

	// 0 unknown yet, 1 Sodium up to 0.9.3, 2 Sodium 0.9.4+ (camera offset).
	@Unique
	private static int velo$layout;
	@Unique
	private static int velo$start;

	@Inject(method = "write(Ljava/nio/ByteBuffer;)V", at = @At("HEAD"), require = 0)
	private void velo$rememberStart(ByteBuffer buffer, CallbackInfo ci) {
		velo$start = buffer.position();
	}

	@Inject(method = "write(Ljava/nio/ByteBuffer;)V", at = @At("RETURN"), require = 0)
	private void velo$appendShaderData(ByteBuffer buffer, CallbackInfo ci) {
		if (!VeloShadersModule.active()) {
			return; // shaders off: Sodium's own shader never reads it
		}
		if (velo$layout == 0) {
			velo$layout = velo$hasCameraOffset(getClass()) ? 2 : 1;
		}
		boolean packedSky = velo$layout == 2;
		int at = velo$start + (packedSky ? 200 : 192);
		// Sodium's builder stops the limit at its own data; the mapped slot is the whole 256-byte block
		// (capacity), and that is the range bound to the shader. Never past it - that's the next slot.
		if (velo$start + 256 > buffer.capacity()) {
			return;
		}
		int limit = buffer.limit();
		buffer.limit(buffer.capacity());
		float[] f = VeloShadersModule.FRAME_FLOATS;
		int packs;
		if (packedSky) {
			buffer.putInt(at, velo$unorm8(f[8]) | velo$unorm8(f[9]) << 8 | velo$unorm8(f[10]) << 16 | velo$unorm8(f[11]) << 24);
			for (int i = 0; i < 8; i++) {
				buffer.putFloat(at + 8 + i * 4, f[i]);
			}
			packs = at + 40;
		} else {
			for (int i = 0; i < 12; i++) {
				buffer.putFloat(at + i * 4, f[i]);
			}
			packs = at + 48;
		}
		int[] p = VeloShadersModule.FRAME_PACKS;
		for (int i = 0; i < 4; i++) {
			buffer.putInt(packs + i * 4, p[i]);
		}
		if (VeloShadowMap.rendering) {
			// flag 16: the shadow pass - the chunk shader skips its lighting and colour work
			buffer.putInt(packs + 12, p[3] | (16 << 24));
		}
		buffer.limit(limit);
	}

	@Unique
	private static int velo$unorm8(float v) {
		return Math.round(Math.max(0f, Math.min(1f, v)) * 255f);
	}

	// Sodium 0.9.4 put a vec3 camera offset after the fog colour (the pack's globals.glsl switches on its missing USE_FOG).
	@Unique
	private static boolean velo$hasCameraOffset(Class<?> uniforms) {
		try {
			uniforms.getDeclaredField("cameraOffsetX");
			return true;
		} catch (NoSuchFieldException e) {
			return false;
		}
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class VeloShadersSodiumMixin {
	// Velo Shaders: 26.2 only for now (VeloMixinPlugin skips it elsewhere).
}
//?}
