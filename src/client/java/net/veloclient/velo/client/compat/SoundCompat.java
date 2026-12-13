package net.veloclient.velo.client.compat;

//? if >=26.4 {
/*import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.Holder;
import net.minecraft.sounds.SoundEvent;

/^* 26.4: forUI takes a Holder and always a volume. ^/
public final class SoundCompat {
	private SoundCompat() {
	}

	public static SimpleSoundInstance forUI(Holder<SoundEvent> event, float pitch) {
		return SimpleSoundInstance.forUI(event, pitch, 1.0F);
	}

	public static SimpleSoundInstance forUI(Holder<SoundEvent> event, float pitch, float volume) {
		return SimpleSoundInstance.forUI(event, pitch, volume);
	}

	public static SimpleSoundInstance forUI(SoundEvent event, float pitch) {
		return SimpleSoundInstance.forUI(Holder.direct(event), pitch, 1.0F);
	}

	public static SimpleSoundInstance forUI(SoundEvent event, float pitch, float volume) {
		return SimpleSoundInstance.forUI(Holder.direct(event), pitch, volume);
	}

	public static SimpleSoundInstance forUIFq(Holder<SoundEvent> event, float pitch) {
		return forUI(event, pitch);
	}

	public static SimpleSoundInstance forUIFq(Holder<SoundEvent> event, float pitch, float volume) {
		return forUI(event, pitch, volume);
	}

	public static SimpleSoundInstance forUIFq(SoundEvent event, float pitch) {
		return forUI(event, pitch);
	}

	public static SimpleSoundInstance forUIFq(SoundEvent event, float pitch, float volume) {
		return forUI(event, pitch, volume);
	}
}
*///?}
