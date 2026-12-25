package net.veloclient.server;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Report setup tags and where new issues go (lines from real reports). */
class ReportTagsTest {

	@Test
	void openGlGameWithVulkanWordsInTheLogIsOpenGl() {
		// VELO-113: Intel HD 5500 on 26.3 - no Vulkan loader, a VulkanMod mixin target missing, renders with OpenGL
		String log = "[14:07:12] [main/WARN]: Failed to load Vulkan loader\n"
				+ "[14:06:56] [main/WARN]: Error loading class: net/vulkanmod/config/option/Options\n"
				+ "[14:08:15] [Render thread/INFO]: Initializing ImmediatelyFast 1.17.1+26.3 on Intel(R) HD Graphics 5500 (Intel) with OpenGL 3.3.0 - Build 20.19.15.5171\n"
				+ "[14:08:23] [Render thread/INFO]: OpenGL Renderer: Intel(R) HD Graphics 5500\n";
		assertEquals("opengl", PlayerReportsYouTrack.backend(log, "{}"));
	}

	@Test
	void vulkanGameIsVulkan() {
		String log = "[20:00:01] [Render thread/INFO]: Initializing ImmediatelyFast 1.16.5+26.2 on NVIDIA GeForce RTX 4060 (NVIDIA) with Vulkan 1.4\n"
				+ "[20:00:01] [Render thread/INFO]: Using graphics device: NVIDIA GeForce RTX 4060 (NVIDIA), backend Vulkan, using drivers: 1.4.341 NVIDIA 610.88\n";
		assertEquals("vulkan", PlayerReportsYouTrack.backend(log, "{}"));
		assertEquals("vulkan", PlayerReportsYouTrack.backend("", "{GPU=NVIDIA GeForce RTX 3070 (Vulkan, 580.95)}"));
		assertEquals("opengl", PlayerReportsYouTrack.backend("", "{GPU=AMD Radeon RX 6500M (OpenGL 3.3.0 Core Profile Context 24.8.1.240822)}"));
	}

	@Test
	void unknownWhenTheReportDoesNotSay() {
		assertNull(PlayerReportsYouTrack.backend("[main/INFO]: Loading Minecraft 26.3 with Fabric Loader 0.19.5\n", "{}"));
	}

	@Test
	void suggestionsGoToTheIdeasProject() {
		assertEquals("IDEA", YouTrack.projectFor("Suggestion"));
		assertEquals("IDEA", YouTrack.projectFor("Feature Request"));
		assertEquals("VELO", YouTrack.projectFor("Crash"));
		assertEquals("VELO", YouTrack.projectFor("Bug"));
		assertEquals("VELO", YouTrack.projectFor(null));
	}
}
