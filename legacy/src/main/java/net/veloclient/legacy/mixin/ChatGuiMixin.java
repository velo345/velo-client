package net.veloclient.legacy.mixin;

import net.minecraft.client.gui.chat.ChatGui;
import net.minecraft.text.Text;
import net.veloclient.legacy.feature.MoreModules;
import net.veloclient.legacy.feature.PvpModules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Chat (stack repeats, timestamps, name highlight, hidden words) and Auto GG's game-end detection. */
@Mixin(ChatGui.class)
public abstract class ChatGuiMixin {

	@Shadow
	public abstract void addMessage(Text message, int id);

	@Inject(method = "addMessage(Lnet/minecraft/text/Text;)V", at = @At("HEAD"), cancellable = true)
	private void velo$chat(Text message, CallbackInfo ci) {
		PvpModules.AutoGg.onChat(message.getString());
		Object[] r = MoreModules.Chat.process(message);
		if (r == null) {
			return;
		}
		ci.cancel();
		int id = (Integer) r[1];
		if (id >= 0) {
			addMessage((Text) r[0], id);
		}
	}
}
