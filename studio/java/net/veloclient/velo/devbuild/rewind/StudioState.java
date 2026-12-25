package net.veloclient.velo.devbuild.rewind;

/** What Rewind Studio hands from an entity to its drawing (StudioStateMixin puts it on every entity's render state). */
public interface StudioState {

	Object velo$studio();

	void velo$studio(Object o);
}
