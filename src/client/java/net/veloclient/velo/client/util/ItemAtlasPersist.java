package net.veloclient.velo.client.util;

/** Implemented by the GuiItemAtlas mixin (26.1+) so the ImmediatelyFast atlas subclass can leave persisted animated slots alone. */
public interface ItemAtlasPersist {

	/** True while animated item slots are kept across frames (their pictures must not be wiped at the end of the frame). */
	boolean velo$persisting();

	/** The end-of-frame work for the kept slots: frees the ones nobody asked for this frame, then the allocator's own end of frame. */
	void velo$endFramePersist();
}
