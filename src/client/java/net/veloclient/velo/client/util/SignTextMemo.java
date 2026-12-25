package net.veloclient.velo.client.util;

/** Whether a sign side has any text, remembered on the (immutable) SignText itself. Plain and filtered text apart. */
public interface SignTextMemo {
	/** Null until asked once. */
	Boolean velo$hasText(boolean filtered);

	void velo$setHasText(boolean filtered, boolean hasText);
}
