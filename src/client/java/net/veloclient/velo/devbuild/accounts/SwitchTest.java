package net.veloclient.velo.devbuild.accounts;

//? if >=1.21.11 {
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;

/**
 * Self test, {@code -Dvelo.switchTest=NameB,NameC}: started on a (local, offline) server, switches to each of the saved
 * accounts in turn, shoots the cover and what is left afterwards into {@code switch-test/}, then quits.
 */
final class SwitchTest {

	private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("Velo Accounts");

	private static int next;
	private static int idle;
	private static int busy;

	private SwitchTest() {
	}

	static void register() {
		String names = System.getProperty("velo.switchTest");
		if (names == null) {
			return;
		}
		String[] list = names.split(",");
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (SwitchCover.blocking()) {
				idle = 0;
				if (busy++ % 3 == 0) {
					SwitchCompat.save("cover-" + next + "-" + busy / 3);
				}
				return;
			}
			// the first switch wants a world; later ones also start from whatever the one before left
			if (next == 0 && !(SwitchCompat.hasWorld() && SwitchCompat.noScreen())) {
				return;
			}
			idle++;
			if (idle == 2 || idle == 4) {
				SwitchCompat.save("fade-" + next + "-" + idle);
			}
			if (idle < 100) {
				return;
			}
			if (idle == 100 && next > 0) {
				SwitchCompat.save("after-" + next);
				LOG.info("Switch test {}: session {}, in world {}, status {}", next,
						net.veloclient.velo.client.util.ClientCompat.sessionUuid(), SwitchCompat.hasWorld(), AccountSwitcher.status());
			}
			if (next == list.length) {
				if (idle == 120) {
					//? if >=26.1 {
					/*client.stop();
					*///?} else {
					client.scheduleStop();
					//?}
				}
				return;
			}
			for (String[] account : AccountSwitcher.others()) {
				if (account[1].equals(list[next])) {
					LOG.info("Switch test: to {}", account[1]);
					AccountSwitcher.switchNow(account[0]);
				}
			}
			next++;
			idle = 0;
			busy = 0;
		});
	}
}
//?}
