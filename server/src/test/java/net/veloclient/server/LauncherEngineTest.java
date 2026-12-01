package net.veloclient.server;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** The launcher engine switch (docs/rust-launcher-switch.md): the policy answer and the tester build files of both engines. */
class LauncherEngineTest {

	@TempDir
	Path dir;

	@Test
	void policyAnswersJavaUntilTheOwnerSetsNative() throws Exception {
		UpdatePolicy policy = new UpdatePolicy(dir);
		Map<String, Object> out = PlusFeatureRoutes.policyJson(policy.get());
		assertEquals("java", out.get("engine"));
		assertEquals("java", out.get("testerEngine"));
		assertNull(out.get("minimum"));

		policy.set(null, null, true, null, "native");
		out = PlusFeatureRoutes.policyJson(policy.get());
		assertEquals("java", out.get("engine"), "the public launcher stays on Java: testers go first");
		assertEquals("native", out.get("testerEngine"));

		// the panel's old form posts only minimum + message: the engines stay where the owner put them
		policy.set("1.6.3", "Please update");
		assertEquals("native", PlusFeatureRoutes.policyJson(policy.get()).get("testerEngine"));
		assertEquals("1.6.3", policy.get().minimum());

		// survives a restart, and a blank value clears the choice
		assertEquals("native", PlusFeatureRoutes.policyJson(new UpdatePolicy(dir).get()).get("testerEngine"));
		policy.set(null, null, true, "native", "");
		out = PlusFeatureRoutes.policyJson(policy.get());
		assertEquals("native", out.get("engine"));
		assertEquals("java", out.get("testerEngine"));
		assertThrows(ApiError.class, () -> policy.set(null, null, true, "rust", null));
	}

	@Test
	void aPostThatNamesOnlyAnEngineKeepsTheRequiredVersion() throws Exception {
		UpdatePolicy policy = new UpdatePolicy(dir);
		policy.post("1.7.0", "Please update", null, null);
		policy.post(null, null, "native", null);
		assertEquals("1.7.0", policy.get().minimum(), "flipping the launcher must not undo the forced update");
		assertEquals("Please update", policy.get().message());
		assertEquals("native", policy.get().engine());
		// the other way round: the panel's form (minimum + message) leaves the engine alone, and "" still clears
		policy.post("1.7.1", "", null, null);
		assertEquals("native", policy.get().engine());
		assertEquals("1.7.1", policy.get().minimum());
		assertNull(policy.get().message());
		policy.post("", "", null, null);
		assertNull(policy.get().minimum());
		assertEquals("native", policy.get().engine());
		policy.post(null, null, "java", "");
		assertEquals("java", policy.get().engineOrDefault(false));
		assertEquals("java", policy.get().engineOrDefault(true));
	}

	@Test
	void anOldPolicyFileWithoutEnginesStillLoads() throws Exception {
		Files.writeString(dir.resolve("update-policy.json"), "{\"minimum\":\"1.6.0\",\"message\":\"old\"}", StandardCharsets.UTF_8);
		UpdatePolicy policy = new UpdatePolicy(dir);
		assertEquals("1.6.0", policy.get().minimum());
		assertEquals("java", PlusFeatureRoutes.policyJson(policy.get()).get("engine"));
	}

	private void put(TesterService tester, String version, String name) throws Exception {
		tester.putFile(version, name, new ByteArrayInputStream(name.getBytes(StandardCharsets.UTF_8)));
	}

	@Test
	void aTesterBuildHoldsBothEnginesWithoutOneOverwritingTheOther() throws Exception {
		TesterService tester = new TesterService(dir, null);
		String v = "1.6.3.1";
		for (String p : List.of("windows-x64", "linux-x64", "macos-arm64", "macos-x64")) {
			put(tester, v, "velo-client-tester-" + v + "-app-" + p + ".zip");
			put(tester, v, "velo-client-tester-" + v + "-native-" + p + ".zip");
		}
		put(tester, v, "Velo.Client.Tester-" + v + ".exe");
		put(tester, v, "velo-client-tester_" + v + "_amd64.deb");
		put(tester, v, "velo-client-tester-" + v + "-macos-arm64.dmg");
		put(tester, v, "velo-client-tester-" + v + "-native-macos-arm64.dmg");
		put(tester, v, "velo-client-tester-" + v + "-native-amd64.deb");

		@SuppressWarnings("unchecked")
		Map<String, List<String>> engines = (Map<String, List<String>>) tester.builds().get(0).get("engines");
		assertEquals(4, engines.get("java").size());
		assertEquals(List.of("linux-x64", "macos-arm64", "macos-x64", "windows-x64"), engines.get("native").stream().sorted().toList());

		assertEquals("Velo.Client.Tester-" + v + ".exe", tester.newestInstaller("windows").getFileName().toString());
		assertNull(tester.newestInstaller("native-windows"), "no native Windows installer: a native tester there starts from the Java one");
		assertEquals("velo-client-tester_" + v + "_amd64.deb", tester.newestInstaller("linux-deb").getFileName().toString());
		assertEquals("velo-client-tester-" + v + "-native-amd64.deb", tester.newestInstaller("native-linux-deb").getFileName().toString());
		assertEquals("velo-client-tester-" + v + "-macos-arm64.dmg", tester.newestInstaller("mac-arm").getFileName().toString());
		assertEquals("velo-client-tester-" + v + "-native-macos-arm64.dmg", tester.newestInstaller("native-mac-arm").getFileName().toString());
		assertNull(tester.newestInstaller("mac-intel"));
	}

	@Test
	void aBuildWithOnlyTheJavaZipsListsNoNativePlatform() throws Exception {
		TesterService tester = new TesterService(dir, null);
		put(tester, "1.6.2.5", "velo-client-tester-1.6.2.5-app-linux-x64.zip");
		@SuppressWarnings("unchecked")
		Map<String, List<String>> engines = (Map<String, List<String>>) tester.builds().get(0).get("engines");
		assertEquals(List.of("linux-x64"), engines.get("java"));
		assertTrue(engines.get("native").isEmpty());
	}
}
