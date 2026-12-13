package net.veloclient.velo.client.util;

/**
 * Per-player memo of the final {@code AbstractClientPlayer.getSkin()} answer (26.1+): Essential's outfit/profile lookups,
 * its cape override and Velo's cape resolution together cost ~2.5 % of the render thread at a busy spawn, for an answer that
 * almost never changes. Kept for {@link #KEEP_NANOS} per remote player (never the local player: the Locker's try-on and
 * cape picks must show at once). The holder is immutable and swapped as a whole, so helper threads can read it too.
 * Off with -Dvelo.skinMemo=false.
 */
public interface PlayerSkinMemo {

	boolean ON = !"false".equals(System.getProperty("velo.skinMemo"));
	long KEEP_NANOS = 250_000_000L;

	record Kept(long until, Object skin) {
	}

	Kept velo$skinKept();

	void velo$skinKept(Kept kept);
}
