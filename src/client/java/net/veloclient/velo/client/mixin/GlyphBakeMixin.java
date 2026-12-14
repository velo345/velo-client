package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.2 {
/*import org.spongepowered.asm.mixin.injection.At;
*///?}

/** Velo Turbo: world text from baked vertex runs - see {@link net.veloclient.velo.client.modules.performance.GlyphBake}. */
//? if >=26.2 && <26.3 {
/*@Mixin(net.minecraft.client.renderer.feature.TextFeatureRenderer.class)
public abstract class GlyphBakeMixin extends net.minecraft.client.renderer.feature.RenderTypeFeatureRenderer<net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit> {

	// Size LOD for world text: a line under ~3.5 px tall (1080p) is an unreadable smudge - not built at all; under 8 px the
	// drop shadow is a second smudge on top of the first - not built. Fewer glyph quads written, uploaded and drawn.
	@org.spongepowered.asm.mixin.injection.ModifyVariable(method = "buildGroup", at = @At("HEAD"), argsOnly = true)
	private java.util.List<net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit> velo$textLod(
			java.util.List<net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit> submits) {
		boolean off = !net.veloclient.velo.client.modules.performance.PerformanceBoostModule.turbo || Boolean.getBoolean("velo.noTextLod")
				|| (Boolean.getBoolean("velo.lodAlternate") && (System.currentTimeMillis() / 7000) % 2 == 0);
		if (Boolean.getBoolean("velo.lodAlternate") && !Boolean.getBoolean("velo.noTextLod")) {
			net.veloclient.velo.client.devtools.MoveBench.abState = off ? 0 : 1;
		}
		if (off || submits.isEmpty()) {
			return submits;
		}
		net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
		double tan = Math.tan(Math.toRadians(Math.max(30, mc.options.fov().get())) * 0.5);
		// px per block at distance 1, normalised to a 1080p window so the thresholds mean the same on every screen
		double k = 1080.0 / (2.0 * tan) * (double) mc.getWindow().getHeight() / 1080.0;
		double kill = 3.5 * mc.getWindow().getHeight() / 1080.0;
		double noShadow = 8.0 * mc.getWindow().getHeight() / 1080.0;
		java.util.ArrayList<net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit> out = null;
		for (int i = 0; i < submits.size(); i++) {
			net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit sm = submits.get(i);
			org.joml.Matrix4fc m = sm.pose();
			double d2 = m.m30() * (double) m.m30() + m.m31() * (double) m.m31() + m.m32() * (double) m.m32();
			double sc = Math.sqrt(m.m00() * (double) m.m00() + m.m01() * (double) m.m01() + m.m02() * (double) m.m02());
			double px = d2 < 1e-6 ? 1e9 : 8.0 * sc * (mc.getWindow().getHeight() / (2.0 * tan)) / Math.sqrt(d2);
			net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit use = sm;
			boolean drop = false;
			if (px < kill) {
				drop = true;
			} else if (px < noShadow && sm.dropShadow()) {
				use = new net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit(sm.pose(), sm.x(), sm.y(), sm.string(), false,
						sm.displayMode(), sm.lightCoords(), sm.color(), sm.backgroundColor(), sm.outlineColor());
			}
			if ((drop || use != sm) && out == null) {
				out = new java.util.ArrayList<>(submits.size());
				for (int j = 0; j < i; j++) {
					out.add(submits.get(j));
				}
			}
			if (out != null && !drop) {
				out.add(use);
			}
		}
		return out != null ? out : submits;
	}
}
*///?} else if >=26.3 {
/*@Mixin(net.minecraft.client.renderer.feature.TextFeatureRenderer.class)
public abstract class GlyphBakeMixin extends net.minecraft.client.renderer.feature.RenderTypeFeatureRenderer<net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit> {

	// Size LOD for world text: a line under ~3.5 px tall (1080p) is an unreadable smudge - not built at all; under 8 px the
	// drop shadow is a second smudge on top of the first - not built. Fewer glyph quads written, uploaded and drawn.
	@org.spongepowered.asm.mixin.injection.ModifyVariable(method = "buildGroup", at = @At("HEAD"), argsOnly = true)
	private java.util.List<net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit> velo$textLod(
			java.util.List<net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit> submits) {
		boolean off = !net.veloclient.velo.client.modules.performance.PerformanceBoostModule.turbo || Boolean.getBoolean("velo.noTextLod")
				|| (Boolean.getBoolean("velo.lodAlternate") && (System.currentTimeMillis() / 7000) % 2 == 0);
		if (Boolean.getBoolean("velo.lodAlternate") && !Boolean.getBoolean("velo.noTextLod")) {
			net.veloclient.velo.client.devtools.MoveBench.abState = off ? 0 : 1;
		}
		if (off || submits.isEmpty()) {
			return submits;
		}
		net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
		double tan = Math.tan(Math.toRadians(Math.max(30, mc.options.fov().get())) * 0.5);
		// px per block at distance 1, normalised to a 1080p window so the thresholds mean the same on every screen
		double k = 1080.0 / (2.0 * tan) * (double) mc.getWindow().getHeight() / 1080.0;
		double kill = 3.5 * mc.getWindow().getHeight() / 1080.0;
		double noShadow = 8.0 * mc.getWindow().getHeight() / 1080.0;
		java.util.ArrayList<net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit> out = null;
		for (int i = 0; i < submits.size(); i++) {
			net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit sm = submits.get(i);
			org.joml.Matrix4fc m = sm.pose();
			double d2 = m.m30() * (double) m.m30() + m.m31() * (double) m.m31() + m.m32() * (double) m.m32();
			double sc = Math.sqrt(m.m00() * (double) m.m00() + m.m01() * (double) m.m01() + m.m02() * (double) m.m02());
			double px = d2 < 1e-6 ? 1e9 : 8.0 * sc * (mc.getWindow().getHeight() / (2.0 * tan)) / Math.sqrt(d2);
			net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit use = sm;
			boolean drop = false;
			if (px < kill) {
				drop = true;
			} else if (px < noShadow && sm.content() instanceof net.minecraft.client.renderer.feature.TextFeatureRenderer.Content.Text t && t.dropShadow()) {
				use = new net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit(sm.pose(), sm.displayMode(), sm.lightCoords(),
						new net.minecraft.client.renderer.feature.TextFeatureRenderer.Content.Text(t.x(), t.y(), t.string(), false, t.color(),
								t.backgroundColor(), t.outlineColor()));
			}
			if ((drop || use != sm) && out == null) {
				out = new java.util.ArrayList<>(submits.size());
				for (int j = 0; j < i; j++) {
					out.add(submits.get(j));
				}
			}
			if (out != null && !drop) {
				out.add(use);
			}
		}
		return out != null ? out : submits;
	}
}
*///?} else if >=26.1 {
/*@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class GlyphBakeMixin {
}
*///?} else {
@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class GlyphBakeMixin {
}
//?}
