package net.veloclient.velo.dev.shields;

import net.minecraft.client.MinecraftClient;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.veloclient.velo.client.cosmetics.CosmeticPreviews;
import net.veloclient.velo.client.gui.widget.MenuAvatar;

/**
 * A shield tried on from the Store or the Locker: while one is set you hold it in your off hand wherever you are drawn -
 * standing in the world, in a preview box, or as the menu's avatar. Nothing is put in your inventory.
 */
public final class ShieldTryOn {

	private static String id;
	private static ItemStack stack;
	/** The world-less avatar's shield is being set up (there is no holder to ask). Render thread. */
	static boolean menuFigure;

	private ShieldTryOn() {
	}

	static void register() {
		CosmeticPreviews.CLEARERS.add(() -> id = null);
		MenuAvatar.dressUp = ShieldTryOn::dress;
	}

	/** Tries this shield on (null: none). */
	static void set(String next) {
		id = next == null || next.isEmpty() ? null : next;
		if (id != null) {
			CosmeticPreviews.noteSet();
		}
	}

	static String id() {
		return id;
	}

	private static ItemStack stack() {
		if (stack == null) {
			stack = new ItemStack(Items.SHIELD);
		}
		return stack;
	}

	/** The off hand to show for this entity instead of its own, or null. */
	public static ItemStack offhand(Object entity) {
		return id != null && entity == MinecraftClient.getInstance().player ? stack() : null;
	}

	private static void dress(Object avatar) {
		if (id == null) {
			return;
		}
		//? if >=1.21.5 {
		menuFigure = true;
		try {
			//? if <26.1 {
			if (avatar instanceof net.minecraft.client.render.entity.state.PlayerEntityRenderState state) {
				MinecraftClient.getInstance().getItemModelManager().clearAndUpdate(state.leftHandItemState, stack(),
						net.minecraft.item.ItemDisplayContext.THIRD_PERSON_LEFT_HAND, null, null, 0);
				state.leftArmPose = net.minecraft.client.render.entity.model.BipedEntityModel.ArmPose.ITEM;
			}
			//?} else {
			/*if (avatar instanceof net.minecraft.client.renderer.entity.state.AvatarRenderState state) {
				net.minecraft.client.Minecraft.getInstance().getItemModelResolver().updateForTopItem(state.leftHandItemState, stack(),
						net.minecraft.world.item.ItemDisplayContext.THIRD_PERSON_LEFT_HAND, null, null, 0);
				state.leftArmPose = net.minecraft.client.model.HumanoidModel.ArmPose.ITEM;
			}
			*///?}
		} catch (RuntimeException e) {
			// 26.x can't make item stacks before the first world's data is there: the avatar stays empty handed
			net.veloclient.velo.VeloClient.LOGGER.debug("No shield on the menu avatar", e);
		} finally {
			menuFigure = false;
		}
		//?}
	}
}
