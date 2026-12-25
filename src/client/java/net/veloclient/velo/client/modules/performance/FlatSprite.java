package net.veloclient.velo.client.modules.performance;

/** No Texture: implemented by sprite contents (FlatSpriteMixin) - fills the sprite with its average colour. */
public interface FlatSprite {

	/** Flattens the sprite (true if it did) unless "Blocks only" keeps it (an item sprite in the shared atlas). */
	boolean velo$flatten();
}
