package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=1.21.11 && <26.1 {
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.systems.RenderPass;
import net.minecraft.client.particle.BillboardParticleSubmittable;
import net.minecraft.client.render.command.LayeredCustomCommandRenderer;
import net.minecraft.client.texture.TextureManager;
import net.veloclient.velo.client.modules.performance.GpuParticles;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
//?}

/**
 * Velo Turbo - GPU particles (1.21.11): the frame's particle quads are built by the graphics card. See
 * {@code GpuParticles}; whenever it declines, the game's own path (with Velo's direct write) runs unchanged.
 */
//? if >=1.21.11 && <26.1 {
@Mixin(BillboardParticleSubmittable.class)
public abstract class TurboGpuParticleMixin {

	@Shadow
	@Final
	private java.util.Map<?, ?> bufferByType;
	@Shadow
	private int particles;

	@Unique
	private GpuParticles.Frame velo$frame;

	@WrapMethod(method = "submit(Lnet/minecraft/client/render/command/LayeredCustomCommandRenderer$VerticesCache;)Lnet/minecraft/client/particle/BillboardParticleSubmittable$Buffers;",
			require = 0)
	private BillboardParticleSubmittable.Buffers velo$gpuSubmit(LayeredCustomCommandRenderer.VerticesCache cache,
			Operation<BillboardParticleSubmittable.Buffers> original) {
		if (particles > 0 && ((Object) this).getClass() == BillboardParticleSubmittable.class && GpuParticles.active()) {
			if (velo$frame == null) {
				velo$frame = new GpuParticles.Frame();
			}
			BillboardParticleSubmittable.Buffers ours = velo$frame.upload(bufferByType);
			if (ours != null) {
				return ours;
			}
		}
		return original.call(cache);
	}

	@WrapMethod(method = "render(Lnet/minecraft/client/particle/BillboardParticleSubmittable$Buffers;Lnet/minecraft/client/render/command/LayeredCustomCommandRenderer$VerticesCache;Lcom/mojang/blaze3d/systems/RenderPass;Lnet/minecraft/client/texture/TextureManager;Z)V",
			require = 0)
	private void velo$gpuDraw(BillboardParticleSubmittable.Buffers buffers, LayeredCustomCommandRenderer.VerticesCache cache,
			RenderPass pass, TextureManager textures, boolean translucent, Operation<Void> original) {
		if (velo$frame != null && velo$frame.owns(buffers)) {
			velo$frame.draw(pass, textures, translucent);
		} else {
			original.call(buffers, cache, pass, textures, translucent);
		}
	}
}
//?} else {
/*@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class TurboGpuParticleMixin {
	// 1.21.11 only.
}
*///?}
