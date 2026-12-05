package net.veloclient.server;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CloakUploadsTest {

	@TempDir
	Path dir;

	private static final String ALICE = "a".repeat(32);
	private static final String BOB = "b".repeat(32);
	private static final String CARL = "c".repeat(32);

	private static byte[] png(int w, int h, int rgb) throws IOException {
		BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				image.setRGB(x, y, 0xFF000000 | rgb);
			}
		}
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		ImageIO.write(image, "png", out);
		return out.toByteArray();
	}

	private static byte[] gif(int w, int h, int frames) throws IOException {
		javax.imageio.ImageWriter writer = ImageIO.getImageWritersByFormatName("gif").next();
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		try (var stream = ImageIO.createImageOutputStream(out)) {
			writer.setOutput(stream);
			writer.prepareWriteSequence(null);
			for (int i = 0; i < frames; i++) {
				writer.writeToSequence(new javax.imageio.IIOImage(new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB), null, null), null);
			}
			writer.endWriteSequence();
		}
		return out.toByteArray();
	}

	private static CloakUploads.Upload upload(CapeStore capes, CloakUploads uploads, String who, byte[] bytes, boolean plus, String name)
			throws Exception {
		return uploads.add(who, capes.writeNormalized(bytes, plus), name, null, CapeStore.sha256(bytes));
	}

	@Test
	void communityShowsOnlyApprovedAndShared() throws Exception {
		CapeStore capes = new CapeStore(dir);
		CloakUploads uploads = new CloakUploads(dir, capes);
		CloakUploads.Upload a = upload(capes, uploads, ALICE, png(64, 32, 0x3366ff), false, "Blue Sky");
		assertEquals(CloakUploads.PENDING, a.status);
		assertTrue(a.shared, "sharing is on unless the uploader said no");
		assertTrue(uploads.community("new", "", 0, 48, u -> "x", u -> false).isEmpty(), "never right after upload");
		// the uploader wears it, others can't
		assertTrue(uploads.mayWear(ALICE, a.hash, false));
		assertFalse(uploads.mayWear(BOB, a.hash, false));

		uploads.review(ALICE, a.hash, "approve", null, "mod");
		List<CloakUploads.CommunityView> list = uploads.community("new", "", 0, 48, u -> "alice", u -> false);
		assertEquals(1, list.size());
		assertEquals("Blue Sky", list.getFirst().name());
		assertEquals("custom:" + a.hash, list.getFirst().capeId());
		assertTrue(uploads.mayWear(BOB, a.hash, false));
		assertEquals(1, uploads.community("new", "sky", 0, 48, u -> "alice", u -> false).size(), "search by name");
		assertEquals(1, uploads.community("new", "ALI", 0, 48, u -> "alice", u -> false).size(), "search by uploader");
		assertEquals(0, uploads.community("new", "zzz", 0, 48, u -> "alice", u -> false).size());

		// the uploader stops sharing: out of Community, nobody else may wear it
		uploads.setShared(ALICE, a.hash, false);
		assertTrue(uploads.community("new", "", 0, 48, u -> "x", u -> false).isEmpty());
		assertFalse(uploads.mayWear(BOB, a.hash, false));
		assertTrue(uploads.mayWear(ALICE, a.hash, false), "you can always wear your own upload");
	}

	@Test
	void rejectKeepsItOutOfCommunityOnlyAndRenameGoesBackToReview() throws Exception {
		CapeStore capes = new CapeStore(dir);
		CloakUploads uploads = new CloakUploads(dir, capes);
		CloakUploads.Upload a = upload(capes, uploads, ALICE, png(64, 32, 0xff0000), false, "Red");
		uploads.review(ALICE, a.hash, "reject", "Copyrighted logo", "mod");
		CloakUploads.Upload after = uploads.find(ALICE, a.hash);
		assertEquals(CloakUploads.REJECTED, after.status);
		assertEquals("Copyrighted logo", after.reason);
		assertTrue(uploads.mayWear(ALICE, a.hash, false));
		assertFalse(uploads.mayWear(BOB, a.hash, false));

		uploads.review(ALICE, a.hash, "approve", null, "mod");
		uploads.rename(ALICE, a.hash, "<script>Red!!</script> and a very long name that goes on and on");
		CloakUploads.Upload renamed = uploads.find(ALICE, a.hash);
		assertEquals(CloakUploads.PENDING, renamed.status, "a public name is reviewed again");
		assertTrue(renamed.name.length() <= CloakUploads.MAX_NAME);
		assertFalse(renamed.name.contains("<"));
	}

	@Test
	void animatedCommunityCloaksNeedTheWearersVeloPlus() throws Exception {
		CapeStore capes = new CapeStore(dir);
		CloakUploads uploads = new CloakUploads(dir, capes);
		CloakUploads.Upload g = upload(capes, uploads, ALICE, gif(128, 64, 3), true, "Sparkle");
		uploads.review(ALICE, g.hash, "approve", null, "mod");
		assertFalse(uploads.mayWear(BOB, g.hash, false));
		assertTrue(uploads.mayWear(BOB, g.hash, true));
		// served while in Community even when the uploader's Velo+ ended (wearers keep it)
		assertNotNull(capes.locate(g.hash, u -> false));
		uploads.setShared(ALICE, g.hash, false);
		assertNull(capes.locate(g.hash, u -> false));
		assertNotNull(capes.locate(g.hash, u -> true));
	}

	@Test
	void popularCountsEachWearerOnceAndReportsQueue() throws Exception {
		CapeStore capes = new CapeStore(dir);
		CloakUploads uploads = new CloakUploads(dir, capes);
		CloakUploads.Upload a = upload(capes, uploads, ALICE, png(64, 32, 0x00ff00), false, "Green");
		CloakUploads.Upload b = upload(capes, uploads, BOB, png(64, 32, 0x0000ff), false, "Blue");
		uploads.review(ALICE, a.hash, "approve", null, "mod");
		uploads.review(BOB, b.hash, "approve", null, "mod");
		uploads.noteWorn(CARL, a.hash);
		uploads.noteWorn(CARL, a.hash);
		uploads.noteWorn(BOB, a.hash);
		uploads.noteWorn(ALICE, a.hash);   // the uploader doesn't count
		List<CloakUploads.CommunityView> popular = uploads.community("popular", "", 0, 48, u -> "x", u -> false);
		assertEquals(a.hash, popular.getFirst().hash());
		assertEquals(2, popular.getFirst().worn());

		assertTrue(uploads.report(CARL, a.hash, "rude"));
		assertFalse(uploads.report(CARL, a.hash, "again"), "one report per player");
		assertEquals(1, uploads.queue("reported").size());
		uploads.review(ALICE, a.hash, "dismiss", null, "mod");
		assertEquals(0, uploads.queue("reported").size());

		// survives a restart
		CloakUploads again = new CloakUploads(dir, new CapeStore(dir));
		assertEquals(2, again.find(ALICE, a.hash).wearers.size());
	}

	@Test
	void takedownBansAndRemovesEverywhere() throws Exception {
		CapeStore capes = new CapeStore(dir);
		CloakUploads uploads = new CloakUploads(dir, capes);
		CloakUploads.Upload a = upload(capes, uploads, ALICE, png(64, 32, 0x123456), false, "Bad");
		uploads.review(ALICE, a.hash, "approve", null, "mod");
		uploads.takedown(a.hash);
		assertNull(uploads.find(ALICE, a.hash));
		assertTrue(capes.isBanned(a.hash));
		assertTrue(capes.isRedacted(ALICE));
		assertFalse(uploads.mayWear(BOB, a.hash, false));
		assertThrows(CapeStore.RejectedUpload.class, () -> capes.writeNormalized(png(64, 32, 0x123456), false));
	}

	@Test
	void deleteKeepsFilesOthersStillUse() throws Exception {
		CapeStore capes = new CapeStore(dir);
		CloakUploads uploads = new CloakUploads(dir, capes);
		byte[] same = png(64, 32, 0xabcdef);
		CloakUploads.Upload a = upload(capes, uploads, ALICE, same, false, "Same");
		CloakUploads.Upload b = upload(capes, uploads, BOB, same, false, "Same too");
		assertEquals(a.hash, b.hash);
		Path file = capes.file(a.stored());
		uploads.delete(ALICE, a.hash);
		assertTrue(Files.exists(file), "Bob still has it");
		uploads.delete(BOB, b.hash);
		assertFalse(Files.exists(file));
	}

	@Test
	void migratesOldCustomCloaksUnsharedAndThumbnails() throws Exception {
		CapeStore old = new CapeStore(dir);
		String hash = old.store(ALICE, png(128, 64, 0x445566), false);
		old.store("npc:server:guide", png(64, 32, 0x111111), false);
		CloakUploads uploads = new CloakUploads(dir, new CapeStore(dir));
		uploads.importReviewed(h -> h.equals(hash));
		CloakUploads.Upload migrated = uploads.find(ALICE, hash);
		assertNotNull(migrated);
		assertFalse(migrated.shared, "nobody agreed to the gallery");
		assertEquals(CloakUploads.APPROVED, migrated.status);
		assertEquals(1, uploads.size(), "NPC cloaks aren't uploads");

		Path thumb = uploads.thumbnail(hash, u -> false);
		assertNotNull(thumb);
		BufferedImage image = ImageIO.read(thumb.toFile());
		assertEquals(100, image.getWidth());
		assertEquals(160, image.getHeight());
		assertEquals(0x445566, image.getRGB(50, 80) & 0xFFFFFF);
		assertNull(uploads.thumbnail("0".repeat(64), u -> false));
	}

	@Test
	void capsUploadsPerAccount() throws Exception {
		CapeStore capes = new CapeStore(dir);
		CloakUploads uploads = new CloakUploads(dir, capes);
		for (int i = 0; i < CloakUploads.MAX_PER_ACCOUNT; i++) {
			upload(capes, uploads, ALICE, png(64, 32, i * 1000 + 1), false, "n" + i);
		}
		CapeStore.RejectedUpload full = assertThrows(CapeStore.RejectedUpload.class,
				() -> upload(capes, uploads, ALICE, png(64, 32, 0x777777), false, "one more"));
		assertEquals(409, full.status);
	}
}
