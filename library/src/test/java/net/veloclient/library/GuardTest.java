package net.veloclient.library;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class GuardTest {

	@TempDir
	Path dir;

	private static final Guard.Identity ANON = new Guard.Identity("ip:203.0.113.7", Guard.Tier.ANON, null);

	@Test
	void texturesHaveTheirOwnBudget() {
		assertEquals(Guard.Category.TEXTURE, LibraryApp.category("mcbanner", null));
		assertEquals(Guard.Category.TEXTURE, LibraryApp.category("blocktex", null));
		assertEquals(Guard.Category.TEXTURE, LibraryApp.category("blockfaces", null));
		assertEquals(Guard.Category.TEXTURE, LibraryApp.category("sprite", null));
		assertEquals(Guard.Category.ICON, LibraryApp.category("item", null));
		assertEquals(Guard.Category.ICON, LibraryApp.category("items", null));
	}

	@Test
	void usingUpTexturesLeavesIconsAlone() {
		Guard guard = new Guard(dir);
		int textures = Guard.Category.TEXTURE.perMinute[Guard.Tier.ANON.ordinal()];
		for (int i = 0; i < textures; i++) {
			guard.charge(ANON, Guard.Category.TEXTURE);
		}
		Http.Fail fail = assertThrows(Http.Fail.class, () -> guard.charge(ANON, Guard.Category.TEXTURE));
		assertEquals(429, fail.status);
		guard.charge(ANON, Guard.Category.ICON); // still fine
		assertEquals(Guard.Category.ICON.perMinute[Guard.Tier.ANON.ordinal()] - 1, guard.remaining(ANON, Guard.Category.ICON));
	}

	@Test
	void limitsStayConservative() {
		// the owner lowered the limits on 2026-12-03: splitting textures off item icons must not raise the picture budget much
		int anon = Guard.Tier.ANON.ordinal();
		int pictures = Guard.Category.ICON.perMinute[anon] + Guard.Category.TEXTURE.perMinute[anon];
		org.junit.jupiter.api.Assertions.assertTrue(pictures <= 330, "icons + textures without a key: " + pictures);
	}
}
