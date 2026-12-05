package net.veloclient.velo.client.voice;

import net.minecraft.client.MinecraftClient;
import net.veloclient.velo.module.AbstractModule;
import net.veloclient.velo.module.ConfigField;
import net.veloclient.velo.module.Configurable;
import net.veloclient.velo.module.ModuleCategory;
import net.veloclient.velo.module.SafetyTag;

import java.util.List;

/**
 * "Voice Chat" in the Velo menu: on = party voice (join a party and you're in voice). Quick settings here; the full
 * Discord-like settings (devices, sensitivity meter, mic test, per-player volume) open from it.
 */
public final class VoiceChatModule extends AbstractModule implements Configurable {

	public VoiceChatModule() {
		super("voice-chat", "Voice Chat", "Party voice: join a party and you're in voice - 3D proximity or the whole party, encrypted through Velo.",
				ModuleCategory.QOL, SafetyTag.ALWAYS_SAFE, true);
	}

	@Override
	public boolean isNew() {
		return true;
	}

	@Override
	public void onEnable() {
		VoiceConfig c = VoiceConfig.get();
		if (!c.enabled) {
			c.enabled = true;
			c.save();
			VoiceChat.retryNow();
		}
	}

	@Override
	public void onDisable() {
		VoiceConfig c = VoiceConfig.get();
		if (c.enabled) {
			c.enabled = false;
			c.save();
		}
	}

	@Override
	public List<ConfigField> configFields() {
		VoiceConfig c = VoiceConfig.get();
		return List.of(
				new ConfigField.ActionButtonField("Open quick panel (" + net.veloclient.velo.client.keybind.BindingAccess.keyText(VoiceKeys.QUICK_PANEL) + ")", () -> {
					MinecraftClient client = MinecraftClient.getInstance();
					client.setScreen(new VoiceQuickPanel(0));
				}),
				new ConfigField.ActionButtonField("Open voice settings", () -> {
					MinecraftClient client = MinecraftClient.getInstance();
					client.setScreen(new VoiceSettingsScreen(net.veloclient.velo.client.util.ClientCompat.currentScreen()));
				}),
				new ConfigField.ChoiceField("Hearing", List.of("3D proximity", "Whole party (2D)"),
						() -> c.proximity ? "3D proximity" : "Whole party (2D)", v -> VoiceChat.setProximity(v.startsWith("3D"))),
				new ConfigField.ChoiceField("Talking", List.of("Voice activity", "Push to talk"),
						() -> c.pushToTalk ? "Push to talk" : "Voice activity", v -> {
							c.pushToTalk = v.startsWith("Push");
							c.save();
						}),
				new ConfigField.ToggleField("Mute microphone", () -> c.muted, VoiceChat::setMuted),
				new ConfigField.ToggleField("Deafen", () -> c.deafened, VoiceChat::setDeafened),
				new ConfigField.ToggleField("Noise suppression", () -> c.noiseSuppression, v -> {
					c.noiseSuppression = v;
					c.save();
				}),
				new ConfigField.ToggleField("Echo cancellation", () -> c.echoCancellation, v -> {
					c.echoCancellation = v;
					c.save();
				}),
				new ConfigField.ToggleField("Speaking list on the HUD", () -> c.hudList, v -> {
					c.hudList = v;
					c.save();
				}));
	}
}
