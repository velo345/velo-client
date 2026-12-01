package net.veloclient.velo.client.modules.qol;

import net.veloclient.velo.client.sound.SoundVolumeBridge;
import net.veloclient.velo.client.sound.SoundVolumeScreen;
import net.veloclient.velo.client.sound.SoundVolumes;
import net.veloclient.velo.module.AbstractModule;
import net.veloclient.velo.module.ConfigField;
import net.veloclient.velo.module.Configurable;
import net.veloclient.velo.module.ModuleCategory;
import net.veloclient.velo.module.ModuleRegistry;
import net.veloclient.velo.module.SafetyTag;

import java.util.List;

/**
 * A volume slider for every single sound (lightning at 20 %, rain at 100 %...), plus one per group. The values live in
 * {@link SoundVolumes} (saved as this module's extra state); the editor is {@link SoundVolumeScreen}.
 */
public final class SoundVolumeModule extends AbstractModule implements Configurable {

	public static final String ID = "sound-volume";

	public SoundVolumeModule() {
		super("sound-volume", "Sound Volume", "A volume slider for every single sound - lightning at 20 %, rain at 100 %. Search, groups and a preview button.",
				ModuleCategory.QOL, SafetyTag.ALWAYS_SAFE, false);
	}

	public static SoundVolumeModule get() {
		return ModuleRegistry.get(ID).filter(SoundVolumeModule.class::isInstance).map(SoundVolumeModule.class::cast).orElse(null);
	}

	@Override
	public void onEnable() {
		SoundVolumes.setActive(true);
		SoundVolumeBridge.refreshPlaying();
	}

	@Override
	public void onDisable() {
		SoundVolumes.setActive(false);
		SoundVolumeBridge.refreshPlaying();
	}

	@Override
	public String extraState() {
		return SoundVolumes.save();
	}

	@Override
	public void restoreExtraState(String state) {
		if (state != null && !state.isBlank()) {
			SoundVolumes.load(state);
		}
	}

	/** Everything lives in the extra state; the fields below only open the editor. */
	@Override
	public boolean persistField(String label) {
		return false;
	}

	@Override
	public List<ConfigField> configFields() {
		return List.of(new ConfigField.ActionButtonField("Open Sound Volume...", SoundVolumeScreen::open),
				new ConfigField.ActionButtonField("Reset All Sounds", () -> {
					SoundVolumes.resetAll();
					SoundVolumeBridge.refreshPlaying();
					net.veloclient.velo.client.profile.VeloProfileStore.saveActive();
				}));
	}
}
