package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

/**
 * A shader pack's terrain on 26.3. 26.3 opens one render pass for the whole solid phase (Sodium's terrain and the
 * game's solid features share it), with the main target as its only colour attachment - a pack's G-buffer pass can't
 * be opened inside it, and every other pipeline drawn into it would no longer match its attachments. So right before
 * the game opens that pass, the pack draws Sodium's opaque terrain into a pass of its own (main colour + the pack's
 * buffers + main depth); the game's own terrain draws are then skipped (VeloShadowSodiumMixin), its features land on
 * top with the pack's depth. The pack's water is drawn the same way once the main pass (and 26.3's OIT
 * translucency) is done, before the entity outline. 26.2 hooks Sodium's own per-layer passes instead.
 */
//? if >=26.3 {
/*@Mixin(net.minecraft.client.renderer.LevelRenderer.class)
public abstract class VeloShadowPackTerrainMixin {

	@org.spongepowered.asm.mixin.Shadow
	private com.mojang.renderpearl.api.textures.GpuSampler chunkLayerSampler;

	@org.spongepowered.asm.mixin.Unique
	private static boolean velo$failed;

	@org.spongepowered.asm.mixin.Unique
	private static net.minecraft.client.renderer.chunk.ChunkSectionsToRender velo$sections;

	@org.spongepowered.asm.mixin.injection.Inject(method = "lambda$addMainPass$0", at = @org.spongepowered.asm.mixin.injection.At("HEAD"), require = 0)
	private void velo$keepSections(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci,
			@com.llamalad7.mixinextras.sugar.Local(argsOnly = true) net.minecraft.client.renderer.chunk.ChunkSectionsToRender sections) {
		velo$sections = sections;
	}

	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "lambda$addMainPass$0", at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
			target = "Lcom/mojang/renderpearl/api/commands/CommandEncoder;createRenderPass(Ljava/util/function/Supplier;Lcom/mojang/renderpearl/api/textures/GpuTextureView;Ljava/util/Optional;Lcom/mojang/renderpearl/api/textures/GpuTextureView;Ljava/util/OptionalDouble;)Lcom/mojang/renderpearl/api/commands/RenderPass;"),
			require = 0)
	private com.mojang.renderpearl.api.commands.RenderPass velo$packTerrain(com.mojang.renderpearl.api.commands.CommandEncoder encoder,
			java.util.function.Supplier<String> label, com.mojang.renderpearl.api.textures.GpuTextureView color, java.util.Optional<org.joml.Vector4fc> clearColor,
			com.mojang.renderpearl.api.textures.GpuTextureView depth, java.util.OptionalDouble clearDepth,
			com.llamalad7.mixinextras.injector.wrapoperation.Operation<com.mojang.renderpearl.api.commands.RenderPass> original) {
		// sections from the HEAD hook, not a @Local here: Vitrail runs this wrapper later from its own level pass, when
		// MixinExtras' LocalRef is already disposed ("Use of a disposed LocalRef" crash)
		var sections = velo$sections;
		net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.terrainReplaced = false;
		var hook = net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.hook;
		if (hook != null && !velo$failed && sections != null && depth != null) {
			velo$draw(hook, encoder, net.caffeinemc.mods.sodium.client.render.chunk.terrain.DefaultTerrainRenderPasses.SOLID,
					net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup.OPAQUE, sections, color, depth);
		}
		var pass = original.call(encoder, label, color, clearColor, depth, clearDepth);
		// the pack's entity programs take this pass's render-type draws and draw them once it is closed
		net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.mainPassOpen = true;
		return pass;
	}

	// The pack's water: after the main pass and the OIT stages, before the entity outline.
	@org.spongepowered.asm.mixin.injection.Inject(method = "lambda$addMainPass$0", at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/LevelRenderer;executeOutline(Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;)V"),
			require = 0)
	private void velo$packWater(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci,
			@com.llamalad7.mixinextras.sugar.Local(argsOnly = true) net.minecraft.client.renderer.chunk.ChunkSectionsToRender sections) {
		net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.mainPassOpen = false;
		var entities = net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.entities;
		if (entities != null) {
			entities.flushDeferred(); // the entities before the pack's water
		}
		var hook = net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.hook;
		if (hook == null || !net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.terrainReplaced || velo$failed || sections == null) {
			return;
		}
		var main = net.minecraft.client.Minecraft.getInstance().gameRenderer.mainRenderTarget();
		velo$draw(hook, com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder(),
				net.caffeinemc.mods.sodium.client.render.chunk.terrain.DefaultTerrainRenderPasses.TRANSLUCENT,
				net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup.TRANSLUCENT, sections, main.getColorTextureView(), main.getDepthTextureView());
	}

	@org.spongepowered.asm.mixin.injection.Inject(method = "lambda$addMainPass$0", at = @org.spongepowered.asm.mixin.injection.At("RETURN"), require = 0)
	private void velo$packTerrainDone(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.terrainReplaced = false;
		net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.mainPassOpen = false;
	}

	@org.spongepowered.asm.mixin.Unique
	private void velo$draw(net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.Hook hook, com.mojang.renderpearl.api.commands.CommandEncoder encoder,
			Object terrainPass, net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup group, net.minecraft.client.renderer.chunk.ChunkSectionsToRender sections,
			com.mojang.renderpearl.api.textures.GpuTextureView color, com.mojang.renderpearl.api.textures.GpuTextureView depth) {
		net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.packDrawing = true;
		try {
			var pass = (com.mojang.renderpearl.api.commands.RenderPass) hook.openPass(encoder, terrainPass, color, depth);
			if (pass == null) {
				return;
			}
			try {
				com.mojang.blaze3d.systems.RenderSystem.bindDefaultUniforms(pass);
				var atlas = net.minecraft.client.Minecraft.getInstance().getTextureManager()
						.getTexture(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS).getTextureView();
				sections.renderGroup(group, pass, chunkLayerSampler, atlas, false);
			} finally {
				pass.close();
			}
			if (group == net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup.OPAQUE) {
				net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.terrainReplaced = true;
			}
		} catch (Throwable t) {
			velo$failed = true;
			net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.terrainReplaced = false;
			net.veloclient.velo.VeloClient.LOGGER.error("Shader packs: the pack's terrain pass failed - the game's terrain from now on", t);
		} finally {
			net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.packDrawing = false;
		}
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class VeloShadowPackTerrainMixin {
	// a shader pack's terrain pass: 26.3 only (26.2 hooks Sodium's own passes in VeloShadowTargetMixin)
}
//?}
