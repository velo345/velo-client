package net.veloclient.velo.devbuild.rewind;

// 1.8.9 has no Velo Rewind: the shared wing / neck-swing code asks this for its clock, which is the wall clock here.
public final class RewindExport {

	private RewindExport() {
	}

	public static long nanos() {
		return System.nanoTime();
	}
}
