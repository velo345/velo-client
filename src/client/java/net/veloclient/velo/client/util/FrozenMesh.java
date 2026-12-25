package net.veloclient.velo.client.util;

/**
 * Velo Turbo (26.1+): a block model's cached Fabric mesh that is frozen once. Fabric API takes an immutable copy of a
 * render state's mesh for every draw; Velo's block model memo hands the same unchanging mesh to every block display of a
 * kind, so that copy was made hundreds of times a frame for nothing (5 % of all garbage on a spawn). Anything that
 * could change the mesh drops the frozen copy.
 */
//? if >=26.1 {
/*public final class FrozenMesh implements net.fabricmc.fabric.api.client.renderer.v1.mesh.MutableMesh {

	private final net.fabricmc.fabric.api.client.renderer.v1.mesh.MutableMesh mesh;
	private net.fabricmc.fabric.api.client.renderer.v1.mesh.Mesh frozen;

	public FrozenMesh(net.fabricmc.fabric.api.client.renderer.v1.mesh.MutableMesh mesh) {
		this.mesh = mesh;
	}

	@Override
	public net.fabricmc.fabric.api.client.renderer.v1.mesh.Mesh immutableCopy() {
		net.fabricmc.fabric.api.client.renderer.v1.mesh.Mesh copy = frozen;
		if (copy == null) {
			copy = frozen = mesh.immutableCopy();
		}
		return copy;
	}

	@Override
	public int size() {
		return mesh.size();
	}

	@Override
	public void forEach(java.util.function.Consumer<? super net.fabricmc.fabric.api.client.renderer.v1.mesh.QuadView> action) {
		mesh.forEach(action);
	}

	@Override
	public void outputTo(net.fabricmc.fabric.api.client.renderer.v1.mesh.QuadEmitter emitter) {
		mesh.outputTo(emitter);
	}

	@Override
	public net.fabricmc.fabric.api.client.renderer.v1.mesh.QuadEmitter emitter() {
		frozen = null;
		return mesh.emitter();
	}

	@Override
	public void forEachMutable(java.util.function.Consumer<? super net.fabricmc.fabric.api.client.renderer.v1.mesh.MutableQuadView> action) {
		frozen = null;
		mesh.forEachMutable(action);
	}

	@Override
	public void clear() {
		frozen = null;
		mesh.clear();
	}
}
*///?} else {
public final class FrozenMesh {

	private FrozenMesh() {
	}
}
//?}
