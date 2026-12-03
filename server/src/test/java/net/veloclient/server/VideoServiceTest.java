package net.veloclient.server;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class VideoServiceTest {

	private static final long DEC_2026 = 1796169600L; // 2026-12-01
	private static final String OTHER = "UCxxxxxxxxxxxxxxxxxxxxxx";

	@TempDir
	Path dir;

	@Test
	void ownChannelIsAlwaysShown() {
		// no "Velo Client" in the text, and wording a creator video would be dropped for - still ours
		assertTrue(VideoService.accepts(VideoService.OWN_CHANNEL_ID, "MEET THE NEW VELO #shorts", "", DEC_2026));
		assertTrue(VideoService.accepts(VideoService.OWN_CHANNEL_ID, "Anti Farm Lag: 4x the FPS in a massive farm", null, DEC_2026));
	}

	@Test
	void otherChannelsNeedARealMention() {
		assertTrue(VideoService.accepts(OTHER, "НОВИЙ ТОП 1 КЛІЄНТ МАЙНКРАФТ", "Сайт: https://velo-client.com/", DEC_2026));
		assertTrue(VideoService.accepts(OTHER, "Craft Season 2 #4", "Ich spiele mit Velo Client!", DEC_2026));
		assertTrue(VideoService.accepts(OTHER, "Best FPS client? #veloclient", "", DEC_2026));
		assertFalse(VideoService.accepts(OTHER, "Der Start von Craft Season 2! | #3", "Willkommen bei Craft Season 2!", DEC_2026));
		assertFalse(VideoService.accepts(OTHER, "Velociraptor build", "velodrome in minecraft", DEC_2026));
		assertFalse(VideoService.accepts(OTHER, "My velo setup", "new velo bike", DEC_2026));
	}

	@Test
	void cheatClientsAndBaitAreDropped() {
		// the namesake cheat client and friends (real search results from 2026-12-03)
		assertFalse(VideoService.accepts(OTHER, "Velo Client Loader Setup Tutorial (Latest Windows 11 Pro+Home)",
				"windows home command: \"bcdedit /set nointegritychecks on\"", DEC_2026));
		assertFalse(VideoService.accepts(OTHER, "Proof j0hs is hacking (blatant velo, reach) 2", "velo client", DEC_2026));
		assertFalse(VideoService.accepts(OTHER, "This FREE Client DESTROYS Verus Anticheat... | Velo Client", "", DEC_2026));
		assertFalse(VideoService.accepts(OTHER, "Velo Client FREE DOWNLOAD 2026", "", DEC_2026));
		assertFalse(VideoService.accepts(OTHER, "Velo Client cracked", "", DEC_2026));
		// from before Velo went public: can't be about it
		assertFalse(VideoService.accepts(OTHER, "Velo Client The Hypixel Update", "discord", 1638489600L));
		assertFalse(VideoService.accepts(OTHER, "Velo Client", "", 0));
	}

	@Test
	void hiddenListAcceptsIdsLinksAndChannels() throws Exception {
		VideoService videos = new VideoService(dir, "/bin/false");
		videos.setHidden(new VideoService.Hidden(List.of("https://youtu.be/skibKzpESVE", "https://www.youtube.com/shorts/8VaxjCZLw40"),
				List.of("UC58Q2mgNPAmB189BiMTn2lw")));
		assertEquals(List.of("skibKzpESVE", "8VaxjCZLw40"), videos.hidden().ids());
		assertThrows(ApiError.class, () -> videos.setHidden(new VideoService.Hidden(List.of("nope"), List.of())));
		assertThrows(ApiError.class, () -> videos.setHidden(new VideoService.Hidden(List.of(), List.of("@someone"))));
		// a plain list in the file works too
		Files.writeString(dir.resolve("videos-hidden.json"), "[\"skibKzpESVE\"]");
		assertEquals(List.of("skibKzpESVE"), videos.hidden().ids().isEmpty() ? List.of() : new VideoService(dir, "/bin/false").hidden().ids());
		Map<String, Object> view = videos.view();
		assertEquals(List.of(), view.get("videos"));
		assertNull(videos.art("../../etc/passwd"));
	}

	@Test
	void failedRefreshKeepsEverything() {
		VideoService videos = new VideoService(dir, "/bin/false");
		videos.refresh(List.of("https://www.youtube.com/@hypermc26"));
		assertEquals(0L, videos.view().get("updated"));
	}
}
