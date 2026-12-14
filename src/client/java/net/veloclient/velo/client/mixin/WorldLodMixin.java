package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=1.21.10 && <26.1 {
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
//?}

// Size LOD for world text (1.21.10 / 1.21.11): a line under ~3.5 px tall (1080p) is an unreadable smudge - not queued at
// all; under 8 px the drop shadow is a second smudge - not drawn. Same rule as GlyphBakeMixin on 26.x.
//? if >=1.21.10 && <26.1 {
@Mixin(net.minecraft.client.render.command.OrderedRenderCommandQueueImpl.class)
public abstract class WorldLodMixin {

	@org.spongepowered.asm.mixin.Unique
	private static double velo$lineHeightPx(net.minecraft.client.util.math.MatrixStack matrices) {
		net.minecraft.client.MinecraftClient mc = net.minecraft.client.MinecraftClient.getInstance();
		org.joml.Matrix4f m = matrices.peek().getPositionMatrix();
		double d2 = m.m30() * (double) m.m30() + m.m31() * (double) m.m31() + m.m32() * (double) m.m32();
		if (d2 < 1e-6) {
			return 1e9;
		}
		double sc = Math.sqrt(m.m00() * (double) m.m00() + m.m01() * (double) m.m01() + m.m02() * (double) m.m02());
		double tan = Math.tan(Math.toRadians(Math.max(30, mc.options.getFov().getValue())) * 0.5);
		return 8.0 * sc * (mc.getWindow().getFramebufferHeight() / (2.0 * tan)) / Math.sqrt(d2) * 1080.0 / mc.getWindow().getFramebufferHeight();
	}

	@Inject(method = "submitText", at = @At("HEAD"), cancellable = true, require = 0)
	private void velo$textLod(net.minecraft.client.util.math.MatrixStack matrices, float x, float y, net.minecraft.text.OrderedText text,
			boolean shadow, net.minecraft.client.font.TextRenderer.TextLayerType layer, int light, int color, int background, int outline,
			CallbackInfo ci) {
		if (net.veloclient.velo.client.modules.performance.PerformanceBoostModule.turbo && !Boolean.getBoolean("velo.noTextLod")
				&& velo$lineHeightPx(matrices) < 3.5) {
			ci.cancel();
		}
	}

	@ModifyVariable(method = "submitText", at = @At("HEAD"), argsOnly = true, ordinal = 0, require = 0)
	private boolean velo$noShadow(boolean shadow, net.minecraft.client.util.math.MatrixStack matrices) {
		return shadow && !(net.veloclient.velo.client.modules.performance.PerformanceBoostModule.turbo
				&& !Boolean.getBoolean("velo.noTextLod") && velo$lineHeightPx(matrices) < 8.0);
	}
}
//?} else {
/*@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class WorldLodMixin {
}
*///?}
