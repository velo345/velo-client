package net.veloclient.legacy.clips;

import net.minecraft.client.Minecraft;
import net.veloclient.legacy.feature.LegacyModule;
import net.veloclient.legacy.feature.Setting;
import org.lwjgl.input.Keyboard;

import java.util.function.BiConsumer;

/** Instant replay: keeps the last seconds of gameplay, F8 saves them. Same free settings as the modern module. */
public final class ClipsModule extends LegacyModule {

	private static ClipsModule instance;

	public final Setting.Key saveKey = add(new Setting.Key("Save Clip Key", Keyboard.KEY_F8));
	private final Setting.Slider length = add(new Setting.Slider("Clip Length (s)", 10, 120, 5, 30, "s"));
	private final Setting.Choice fps = add(new Setting.Choice("Frame Rate", "24", "15", "20", "24", "30", "60"));
	private final Setting.Choice resolution = add(new Setting.Choice("Resolution", "720p", "360p", "480p", "720p", "1080p"));
	private final Setting.Slider quality = add(new Setting.Slider("Quality", 40, 95, 1, 75, "%"));
	private final Setting.Toggle graphicsCard = add(new Setting.Toggle("Record On The Graphics Card", true));
	private final Setting.Toggle shrink = add(new Setting.Toggle("Shrink Saved Clips", true));
	private final Setting.Toggle desktopSound = add(new Setting.Toggle("Record Game & Discord Sound", true));
	private final Setting.Slider desktopVolume = add(new Setting.Slider("Game & Discord Volume", 0, 200, 5, 100, "%"));
	private final Setting.Toggle micSound = add(new Setting.Toggle("Record My Microphone", false));
	private final Setting.Slider micVolume = add(new Setting.Slider("Microphone Volume", 0, 200, 5, 100, "%"));
	private boolean keyWasDown;

	public ClipsModule() {
		super("clips", "Clips", "Utility", "Save the last 30 seconds of gameplay with one key (F8).", false, false, 0f, 0f);
		instance = this;
	}

	public static ClipsModule get() {
		return instance;
	}

	@Override
	protected void onToggle(boolean on) {
		if (!on) {
			Clips.stop();
		}
	}

	@Override
	public void tick(Minecraft mc) {
		Clips.apply(new Clips.Settings((int) Math.round(length.value), Integer.parseInt(fps.value),
				Integer.parseInt(resolution.value.replace("p", "")), (float) (quality.value / 100.0), graphicsCard.value, shrink.value,
				desktopSound.value, (float) (desktopVolume.value / 100.0), micSound.value, (float) (micVolume.value / 100.0)));
	}

	@Override
	public void actions(BiConsumer<String, Runnable> out) {
		out.accept("Open clips", () -> {
			Minecraft mc = Minecraft.getInstance();
			mc.openScreen(new net.veloclient.legacy.menu.ClipsScreen(mc.screen));
		});
	}

	/** End of every frame: capture, and the save key (also while the module is off, to say why nothing happens). */
	public void endOfFrame(Minecraft mc) {
		if (enabled()) {
			Clips.frame(mc);
		}
		boolean down = saveKey.down();
		if (down && !keyWasDown && mc.screen == null && mc.player != null) {
			Clips.saveNow();
		}
		keyWasDown = down;
	}
}
