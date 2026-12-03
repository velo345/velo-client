package net.veloclient.velo.vk.mixin.sodium;

import net.caffeinemc.mods.sodium.client.gl.device.CommandList;
import net.caffeinemc.mods.sodium.client.gl.shader.GlProgram;
import net.caffeinemc.mods.sodium.client.render.chunk.ShaderChunkRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.shader.ChunkShaderInterface;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass;
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.ChunkVertexType;
import net.caffeinemc.mods.sodium.client.util.FogParameters;
import com.mojang.blaze3d.textures.GpuSampler;
import net.veloclient.velo.vk.VkBoot;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Sodium's terrain shader setup, with Vulkan pipelines. */
@Mixin(value = ShaderChunkRenderer.class, remap = false)
public class ShaderChunkRendererMixin {

	@Shadow
	@Final
	protected ChunkVertexType vertexType;

	@Shadow
	protected GlProgram<ChunkShaderInterface> activeProgram;

	@Inject(method = "begin", at = @At("HEAD"), cancellable = true)
	private void velo$beginVulkan(TerrainRenderPass pass, FogParameters fog, GpuSampler sampler, CallbackInfo ci) {
		if (VkBoot.device() == null) {
			return;
		}
		activeProgram = VkBoot.device().terrain().program(pass, vertexType);
		activeProgram.getInterface().setupState(pass, fog, sampler);
		ci.cancel();
	}

	/** Sodium throws its renderer away (reload, changed settings): our programs were built from the same sources. */
	@Inject(method = "delete", at = @At("HEAD"))
	private void velo$forgetPrograms(CommandList commandList, CallbackInfo ci) {
		if (VkBoot.device() != null) {
			VkBoot.device().forgetTerrain();
		}
	}

	@Inject(method = "end", at = @At("HEAD"), cancellable = true)
	private void velo$endVulkan(TerrainRenderPass pass, CallbackInfo ci) {
		if (VkBoot.device() != null) {
			activeProgram = null;
			ci.cancel();
		}
	}
}
