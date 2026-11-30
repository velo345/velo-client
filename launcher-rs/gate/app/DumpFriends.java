import javafx.application.Platform;
import net.veloclient.launcher.social.LauncherSocial;
import java.util.ArrayList;
import java.util.List;

/** DumpLauncher plus the Friends demo data of `runFriendsDemo` (gate/app, screens B): same people as gate_b.rs. */
public class DumpFriends {
	public static void main(String[] args) throws Exception {
		Thread demo = new Thread(() -> {
			while (true) {
				try {
					Thread.sleep(200);
					Platform.runLater(DumpFriends::load);
					return;
				} catch (IllegalStateException | InterruptedException notYet) {
					// the toolkit isn't up yet
				}
			}
		});
		demo.setDaemon(true);
		demo.start();
		DumpLauncher.main(args);
	}

	static void load() {
		var state = new LauncherSocial.State();
		state.me = new LauncherSocial.Me();
		state.me.uuid = "00000000000040008000000000000001";
		state.me.username = "TestPlayer";
		String[][] rows = {{"069a79f444e94726a5befca90e38aaf5", "Notch", "server", "play.hypixel.net"},
				{"853c80ef3c3749fdaa49938b674adae6", "jeb_", "singleplayer", "Survival Island"},
				{"61699b2ed3274a019f1e0ea8c3f06bc6", "Dinnerbone", "launcher", null},
				{"e6b5c088068044df9e1b9bf11792291b", "Grumm", null, null}};
		List<LauncherSocial.Friend> friends = new ArrayList<>();
		for (String[] row : rows) {
			var friend = new LauncherSocial.Friend();
			friend.uuid = row[0];
			friend.username = row[1];
			friend.online = row[2] != null;
			if (row[2] != null) {
				friend.activity = new LauncherSocial.Activity();
				friend.activity.kind = row[2];
				friend.activity.detail = row[3];
			}
			friend.lastSeen = System.currentTimeMillis() - 3 * 3600_000L;
			friend.unread = row[1].equals("jeb_") ? 2 : 0;
			friends.add(friend);
		}
		state.friends = friends;
		var request = new LauncherSocial.Request();
		request.uuid = "7125ba8b1c864508b92bb5c042ccfe2b";
		request.username = "KrisJelbring";
		request.time = System.currentTimeMillis() - 300_000;
		state.incoming = List.of(request);
		LauncherSocial.loadDemo(state, java.util.Map.of());
	}
}
