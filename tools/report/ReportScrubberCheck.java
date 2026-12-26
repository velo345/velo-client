import net.veloclient.velo.client.report.ReportScrubber;

/**
 * Checks that nothing private passes ReportScrubber, without the game. Run from the repo root:
 * <pre>
 * D=$(mktemp -d); javac -d $D src/client/java/net/veloclient/velo/client/report/ReportScrubber.java tools/report/ReportScrubberCheck.java \
 *   && java -cp $D ReportScrubberCheck; rm -rf $D
 * </pre>
 */
public final class ReportScrubberCheck {
	private static int failures;

	private static void result(boolean ok, String what, String got) {
		if (!ok) {
			failures++;
		}
		System.out.println((ok ? "ok   " : "FAIL ") + what + " -> " + got);
	}

	/** {@code secret} must be gone, the text around it must still be there. */
	private static void gone(String text, String secret) {
		String got = ReportScrubber.clean(text);
		result(!got.contains(secret), text, got);
	}

	private static void kept(String text) {
		String got = ReportScrubber.clean(text);
		result(got.equals(text), text, got);
	}

	public static void main(String[] args) {
		gone("token eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0In0.abc-DEF_123", "eyJ");
		gone("Authorization: Bearer abcdef123456789", "abcdef123456789");
		gone("--accessToken 0a1b2c3d4e --version 1.21.11", "0a1b2c3d4e");
		gone("token=hunter2x", "hunter2x");
		gone("{\"accessToken\":\"hunter2x\"}", "hunter2x");
		gone("password: hunter2x", "hunter2x");
		gone("api_key = hunter2x", "hunter2x");
		gone("sessionId=hunter2x", "hunter2x");
		gone("key sk-proj-abcdefghijklmnop1234", "abcdefghijklmnop");
		gone("key ghp_abcdefghijklmnop1234", "abcdefghijklmnop");
		gone("player 069a79f4-44e9-4726-a5be-fca90e38aaf5 joined", "069a79f4");
		gone("player 069a79f444e94726a5befca90e38aaf5 joined", "069a79f4");
		gone("Joined: Server 203.0.113.7:25565, overworld", "203.0.113.7");
		gone("connecting to /203.0.113.7:25565", "203.0.113.7");
		gone("Joined: Server [2001:db8:85a3::8a2e:370:7334]:25565", "8a2e");
		gone("from 2001:db8:0:0:0:ff00:42:8329", "ff00");
		gone("/home/john/.minecraft/logs", "john");
		gone("C:\\Users\\John Doe\\AppData\\Roaming", "John");
		gone("C:\\Users\\John Doe\\AppData\\Roaming", "Doe");
		gone("/Users/john/Library", "john");
		gone("/login hunter2x", "hunter2x");
		gone("ran /msg Steve see you at spawn", "Steve");
		gone("mail john.doe@example.com", "john.doe");
		gone("https://discord.com/api/webhooks/123/abcDEF", "abcDEF");
		gone("https://user:pw@example.com/x?key=1", "pw@");
		gone("at x=1234.5, y=64, z=-300", "1234");
		gone("at x: 1234, z: -300", "300");
		gone("teleported to [1234.5, 64.0, -300.2]", "1234");
		gone("teleported to 1234.5, 64.0, -300.2", "1234");

		kept("sodium 0.8.2+mc1.21.11, iris 1.10.4, Fabric Loader 0.18.0");
		kept("12:34:56 Screen GameMenuScreen, closed after 2.4 s");
		kept("\tat java.base@21.0.4/java.lang.Object.wait(Native Method)");
		kept("\tat net.veloclient.velo.client.hud.HudCanvas.draw(HudCanvas.java:120)");
		kept("Joined: Server play.example.net, minecraft:overworld");
		kept("Window 1920x1080 -> 2560x1440");
		kept("Option render distance: 12 -> 8, by PerformanceBoostModule");
		kept("game mode survival, flying no (allowed no), movement speed 0.1 (normal 0.1, sprinting 0.13)");
		kept("item meshes: off (shader pack)");
		kept("main hand: minecraft:diamond_sword, enchanted yes, custom model yes (server:item/katana)");
		kept("fabric, file/Faithful 32x - 1.21.zip, server/00");
		kept("Setting block-outline / Line width: 1.5 -> 2.25");

		System.out.println(failures == 0 ? "all ok" : failures + " failed");
		System.exit(failures == 0 ? 0 : 1);
	}
}
