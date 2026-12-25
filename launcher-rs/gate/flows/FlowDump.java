import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Labeled;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextInputControl;
import javafx.stage.Window;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The Java side of gate/flows: DumpLauncher's tour and click actions (text:, class:, item:, wait:, close) plus
 * type:field#n=text (clears the n-th text input and types the text one character at a time) and enter (Enter on the
 * focused node). The script is -Dvelo.flowScript; the launcher is the real one, only its window is driven.
 */
public class FlowDump {
	public static void main(String[] args) throws Exception {
		if (System.getProperty("velo.flowRealStore") != null) {
			realStore();
		}
		String script = System.getProperty("velo.flowScript");
		Thread driver = new Thread(() -> drive(Path.of(script)));
		driver.setDaemon(true);
		driver.start();
		DumpLauncher.main(args);
	}

	/**
	 * -Dvelo.flowRealStore: -Dvelo.launcherTour makes StoreApi.DEMO true (canned store answers, no request for buying, referral
	 * and advent). The flag is a static final read at class initialisation: initialise the class, then clear it, before the
	 * launcher calls anything (nothing is compiled by then). Every other tour behaviour stays as it is.
	 */
	static void realStore() throws Exception {
		Class<?> store = Class.forName("net.veloclient.launcher.social.StoreApi");
		java.lang.reflect.Field demo = store.getDeclaredField("DEMO");
		java.lang.reflect.Field unsafeField = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
		unsafeField.setAccessible(true);
		sun.misc.Unsafe unsafe = (sun.misc.Unsafe) unsafeField.get(null);
		unsafe.putBoolean(unsafe.staticFieldBase(demo), unsafe.staticFieldOffset(demo), false);
	}

	static void drive(Path script) {
		try {
			Thread.sleep(Long.getLong("velo.gateScriptDelay", 9000));
			for (String line : Files.readAllLines(script)) {
				if (line.isBlank() || line.startsWith("#")) continue;
				int space = line.indexOf(' ');
				String name = line.substring(0, space);
				System.err.println("flow step " + name);
				for (String action : line.substring(space + 1).split(";")) {
					if (action.startsWith("wait:")) {
						Thread.sleep(Long.parseLong(action.substring(5)));
						continue;
					}
					DumpLauncher.onFx(() -> act(action));
					Thread.sleep(900);
				}
				Thread.sleep(2600);
				// what the step left on screen: the boxes and texts of every window (gate/flows/run.py compares the dialogs' texts)
				DumpLauncher.onFx(() -> DumpLauncher.dump(Path.of(System.getProperty("velo.launcherTour")).resolve(name + ".json")));
			}
		} catch (Exception e) {
			e.printStackTrace();
		}
		Platform.runLater(Platform::exit);
	}

	static void act(String action) {
		if (action.equals("enter")) {
			for (Window w : Window.getWindows()) {
				if (w.isShowing() && w.getScene().getFocusOwner() != null) {
					Node n = w.getScene().getFocusOwner();
					javafx.event.Event.fireEvent(n, new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_PRESSED, "\r", "", javafx.scene.input.KeyCode.ENTER,
							false, false, false, false));
					return;
				}
			}
			return;
		}
		if (action.startsWith("type:")) {
			String want = action.substring(5);
			int eq = want.indexOf('=');
			String sel = want.substring(0, eq), text = want.substring(eq + 1);
			int nth = sel.contains("#") ? Integer.parseInt(sel.substring(sel.indexOf('#') + 1)) : 0;
			List<Window> windows = new ArrayList<>(Window.getWindows().stream().filter(Window::isShowing).toList());
			java.util.Collections.reverse(windows);
			for (Window w : windows) {
				List<TextInputControl> fields = new ArrayList<>();
				collect(w.getScene().getRoot(), fields);
				if (fields.size() > nth) {
					TextInputControl f = fields.get(nth);
					if (!f.isEditable() || f.isDisabled()) return;   // a person cannot type into it either
					f.requestFocus();
					f.clear();
					for (char c : text.toCharArray()) f.replaceSelection(String.valueOf(c));
					return;
				}
			}
			System.err.println("flow: no text field #" + nth);
			return;
		}
		if (action.equals("advent-door")) {
			net.veloclient.launcher.ui.AdventCalendar.tourOpenToday();
			return;
		}
		if (action.equals("advent-gift")) {
			net.veloclient.launcher.ui.AdventCalendar.tourClickGift();
			return;
		}
		DumpLauncher.act(action);
	}

	static void collect(Node n, List<TextInputControl> out) {
		if (!n.isVisible()) return;
		if (n instanceof TextInputControl t) {
			out.add(t);
			return;
		}
		if (n instanceof ScrollPane sp) {
			if (sp.getContent() != null) collect(sp.getContent(), out);
		} else if (n instanceof Labeled l) {
			if (l.getGraphic() != null) collect(l.getGraphic(), out);
		} else if (n instanceof javafx.scene.control.Control) {
			// a control's own parts (a combo box keeps a hidden editor) are not on the dump either
		} else if (n instanceof Parent p) {
			for (Node k : p.getChildrenUnmodifiable()) collect(k, out);
		}
	}
}
