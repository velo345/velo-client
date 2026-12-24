package net.veloclient.legacy.menu;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.ClientPlayerEntity;
import net.minecraft.client.render.entity.EntityRenderDispatcher;
import net.minecraft.client.render.platform.GLX;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.render.platform.Lighting;

/** Your own player in a menu, turned to {@code spin} degrees, standing on (cx, feet). */
final class PlayerPreview {

	private PlayerPreview() {
	}

	static void draw(Minecraft minecraft, float cx, float feet, float size, float spin) {
		ClientPlayerEntity player = minecraft.player;
		if (player == null) {
			return;
		}
		float bodyYaw = player.bodyYaw;
		float yaw = player.yaw;
		float pitch = player.pitch;
		float headYaw = player.headYaw;
		float lastHeadYaw = player.lastHeadYaw;
		float lastBodyYaw = player.lastBodyYaw;
		float lastYaw = player.lastYaw;
		float lastPitch = player.lastPitch;
		GlStateManager.clear(org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT);
		GlStateManager.enableDepthTest();
		GlStateManager.enableColorMaterial();
		GlStateManager.pushMatrix();
		GlStateManager.translatef(cx, feet, 100f);
		GlStateManager.scalef(-size, size, size);
		GlStateManager.rotatef(180f, 0f, 0f, 1f);
		GlStateManager.rotatef(135f, 0f, 1f, 0f);
		Lighting.turnOn();
		GlStateManager.rotatef(-135f, 0f, 1f, 0f);
		player.bodyYaw = player.lastBodyYaw = spin;
		player.yaw = player.lastYaw = spin;
		player.headYaw = player.lastHeadYaw = spin;
		player.pitch = player.lastPitch = 0f;
		EntityRenderDispatcher dispatcher = minecraft.getEntityRenderDispatcher();
		dispatcher.setCameraYaw(180f);
		dispatcher.setRenderShadow(false);
		try {
			dispatcher.render(player, 0.0, 0.0, 0.0, 0f, 1f);
		} finally {
			dispatcher.setRenderShadow(true);
			player.bodyYaw = bodyYaw;
			player.yaw = yaw;
			player.pitch = pitch;
			player.headYaw = headYaw;
			player.lastHeadYaw = lastHeadYaw;
			player.lastBodyYaw = lastBodyYaw;
			player.lastYaw = lastYaw;
			player.lastPitch = lastPitch;
			GlStateManager.popMatrix();
			Lighting.turnOff();
			GlStateManager.disableRescaleNormal();
			GlStateManager.activeTexture(GLX.GL_TEXTURE1);
			GlStateManager.disableTexture();
			GlStateManager.activeTexture(GLX.GL_TEXTURE0);
			GlStateManager.disableColorMaterial();
			GlStateManager.disableDepthTest();
			GlStateManager.enableBlend();
			GlStateManager.color4f(1f, 1f, 1f, 1f);
		}
	}
}
