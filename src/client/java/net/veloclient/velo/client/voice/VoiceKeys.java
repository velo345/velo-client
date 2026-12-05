package net.veloclient.velo.client.voice;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.util.Identifier;
import net.veloclient.velo.client.util.Keys;

/**
 * Party voice hotkeys (Controls &gt; Velo Voice Chat, all rebindable): the quick panel (V), push to talk (B), toggle
 * mute (N), toggle deafen and switch 3D/2D (unbound by default).
 */
public final class VoiceKeys {

	public static final KeyBinding.Category CATEGORY = KeyBinding.Category.create(Identifier.of("velo-client", "voice"));

	public static final KeyBinding PUSH_TO_TALK = key("voice_push_to_talk", Keys.letter('B'));
	public static final KeyBinding TOGGLE_MUTE = key("voice_toggle_mute", Keys.letter('N'));
	public static final KeyBinding TOGGLE_DEAFEN = key("voice_toggle_deafen", Keys.UNKNOWN);
	public static final KeyBinding SWITCH_MODE = key("voice_switch_mode", Keys.UNKNOWN);
	public static final KeyBinding QUICK_PANEL = key("voice_quick_panel", Keys.letter('V'));

	private VoiceKeys() {
	}

	private static KeyBinding key(String id, int code) {
		return KeyBindingHelper.registerKeyBinding(new KeyBinding("key.velo-client." + id, InputUtil.Type.KEYSYM, code, CATEGORY));
	}

	static void register() {
		ClientTickEvents.END_CLIENT_TICK.register(VoiceKeys::tick);
	}

	private static void tick(MinecraftClient client) {
		VoiceChat.setPushToTalkHeld(PUSH_TO_TALK.isPressed());
		while (TOGGLE_MUTE.wasPressed()) {
			boolean muted = !VoiceChat.deafened() && !VoiceChat.muted();
			VoiceChat.setMuted(muted);
			VoiceHud.flash(muted ? "Microphone muted" : "Microphone on");
		}
		while (TOGGLE_DEAFEN.wasPressed()) {
			boolean deaf = !VoiceChat.deafened();
			VoiceChat.setDeafened(deaf);
			VoiceHud.flash(deaf ? "Deafened" : "Undeafened");
		}
		while (QUICK_PANEL.wasPressed()) {
			if (VoiceConfig.get().enabled && client.player != null && net.veloclient.velo.client.util.ClientCompat.currentScreen() == null) {
				client.setScreen(new VoiceQuickPanel(net.veloclient.velo.client.keybind.KeybindConfig.currentKeyCode(QUICK_PANEL)));
			}
		}
		while (SWITCH_MODE.wasPressed()) {
			boolean proximity = !VoiceChat.proximity();
			VoiceChat.setProximity(proximity);
			VoiceHud.flash(proximity ? "Voice: 3D proximity" : "Voice: whole party (2D)");
		}
	}
}
