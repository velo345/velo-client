package net.veloclient.velo.client.util;

/** Velo Turbo: an entity's last name tag (TurboEntityNameMemoMixin adds it to Entity, TurboEntityNameTagMixin uses it). */
public interface StableName {

	Object velo$lastName();

	void velo$lastName(Object name);

	/** Game tick the last name was built in (Long.MIN_VALUE: never; 26.1+ only). */
	default long velo$nameStamp() {
		return Long.MIN_VALUE;
	}

	default void velo$nameStamp(long stamp) {
	}
}
