package net.veloclient.legacy.mixin;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.world.WorldRenderer;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.HitResult;
import net.veloclient.legacy.feature.MoreModules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Block Outline: the selected block's outline in your colour and thickness (optionally filled). */
@Mixin(WorldRenderer.class)
public abstract class WorldRendererOutlineMixin {

	@Inject(method = "renderBlockOutline", at = @At("HEAD"), cancellable = true)
	private void velo$outline(PlayerEntity camera, HitResult hit, int mode, float tickDelta, CallbackInfo ci) {
		if (!MoreModules.BlockOutline.active() || mode != 0 || hit.type != HitResult.Type.BLOCK) {
			return;
		}
		ci.cancel();
		ClientWorld world = Minecraft.getInstance().world;
		BlockPos pos = hit.getPos();
		Block block = world.getBlockState(pos).getBlock();
		if (block.getMaterial() == Material.AIR || !world.getWorldBorder().contains(pos)) {
			return;
		}
		block.updateShape(world, pos);
		double d = camera.prevX + (camera.x - camera.prevX) * tickDelta;
		double e = camera.prevY + (camera.y - camera.prevY) * tickDelta;
		double g = camera.prevZ + (camera.z - camera.prevZ) * tickDelta;
		MoreModules.BlockOutline.draw(block.getOutlineShape(world, pos).grown(0.002F, 0.002F, 0.002F).moved(-d, -e, -g));
	}
}
