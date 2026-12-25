package net.veloclient.velo.devbuild.rewind;

import java.util.Map;

/** A model part, the same on every version (StudioPartMixin puts it on the game's class). */
public interface StudioPart {

	/** x, y, z (pixels), rx, ry, rz (radians), sx, sy, sz. */
	void velo$get(float[] into);

	void velo$set(float[] from);

	/** Back to how the model was made. */
	void velo$rest();

	/** Its children by name. */
	Map<String, ?> velo$inside();

	/** Its own boxes: min x, y, z, max x, y, z each. */
	float[] velo$boxes();
}
