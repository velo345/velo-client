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

	/** Per-entity scratch for name tag inputs that only change per tick/attribute set (26.1+ only). */
	default Object velo$attr(int slot) {
		return null;
	}

	default void velo$attr(int slot, Object value) {
	}

	default long velo$belowStamp() {
		return Long.MIN_VALUE;
	}

	default Object velo$below() {
		return null;
	}

	default void velo$below(long stamp, Object value) {
	}
}
