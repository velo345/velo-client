package net.veloclient.library;

import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpecialIconsTest {

	private static BufferedImage solid(int w, int h, int argb) {
		BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				img.setRGB(x, y, argb);
			}
		}
		return img;
	}

	@Test
	void isoCubeShowsThreeShadedFacesInsideTheIcon() {
		BufferedImage tex = solid(16, 16, 0xFFC08040);
		SpecialIcons.Face f = new SpecialIcons.Face(tex, 0, 0, 16, 16, false);
		BufferedImage icon = SpecialIcons.iso(List.of(new SpecialIcons.Box(0, 0, 0, 16, 16, 16, f, f, f)), 64);
		assertEquals(64, icon.getWidth());
		// the corners stay transparent, the middle is covered
		assertEquals(0, icon.getRGB(0, 0) >>> 24);
		assertEquals(255, icon.getRGB(32, 32) >>> 24);
		// top brightest, the left (south) face darker, the right (east) face darkest
		int top = icon.getRGB(32, 12) >> 16 & 255, left = icon.getRGB(18, 40) >> 16 & 255, right = icon.getRGB(46, 40) >> 16 & 255;
		assertTrue(top > left && left > right, top + " " + left + " " + right);
	}

	@Test
	void faceOutsideItsTextureIsSkipped() {
		SpecialIcons.Face f = new SpecialIcons.Face(solid(8, 8, 0xFFFFFFFF), 4, 4, 8, 8, false);
		assertNull(f.image());
	}

	@Test
	void flipVTurnsAFaceUpsideDown() {
		BufferedImage tex = solid(2, 2, 0xFF000000);
		tex.setRGB(0, 0, 0xFFFFFFFF);
		BufferedImage flipped = new SpecialIcons.Face(tex, 0, 0, 2, 2, true).image();
		assertNotNull(flipped);
		assertEquals(0xFFFFFFFF, flipped.getRGB(0, 1));
		assertEquals(0xFF000000, flipped.getRGB(0, 0));
	}
}
