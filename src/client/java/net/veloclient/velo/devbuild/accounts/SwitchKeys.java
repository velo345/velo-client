package net.veloclient.velo.devbuild.accounts;

/** What the key mixin asks (the cover itself is package-private, and missing below 1.21.11). */
public final class SwitchKeys {

	private SwitchKeys() {
	}

	public static boolean blocked() {
		//? if >=1.21.11 {
		return SwitchCover.blocking();
		//?} else {
		/*return false;
		*///?}
	}
}
