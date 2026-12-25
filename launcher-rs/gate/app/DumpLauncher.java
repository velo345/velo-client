import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Control;
import javafx.scene.control.Labeled;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextInputControl;
import javafx.scene.text.Text;
import javafx.stage.Window;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Runs the reference launcher's own screenshot tour and, beside every picture, writes the boxes of all nodes (the format of velo-ui's dump_bounds). */
public class DumpLauncher {
	public static void main(String[] args) throws Exception {
		Path out = Path.of(System.getProperty("velo.launcherTour"));
		Thread watcher = new Thread(() -> watch(out));
		watcher.setDaemon(true);
		watcher.start();
		// the tour hides a dialog right after its picture, before the boxes are dumped: keep what the last look saw
		Thread sampler = new Thread(DumpLauncher::sampleDialogs);
		sampler.setDaemon(true);
		sampler.start();
		String script = System.getProperty("velo.gateScript");
		if (script != null) {
			Thread driver = new Thread(() -> drive(out, Path.of(script)));
			driver.setDaemon(true);
			driver.start();
		}
		var main = Class.forName("net.veloclient.launcher.LauncherApp").getDeclaredMethod("main", String[].class);
		main.setAccessible(true);
		main.invoke(null, (Object) args);
	}

	static void watch(Path out) {
		Set<String> done = new HashSet<>();
		while (true) {
			try {
				Thread.sleep(15);
				if (!Files.isDirectory(out)) continue;
				try (var files = Files.newDirectoryStream(out, "*.png")) {
					for (Path png : files) {
						String name = png.getFileName().toString().replace(".png", "");
						if (done.add(name)) Platform.runLater(() -> dump(out.resolve(name + ".json")));
					}
				}
			} catch (Exception e) {
				e.printStackTrace();
			}
		}
	}

	static volatile List<String> lastDialogs = new ArrayList<>();
	static volatile long lastDialogsAt;

	static void sampleDialogs() {
		while (true) {
			try {
				Thread.sleep(60);
				Platform.runLater(() -> {
					try {
						List<String> found = new ArrayList<>();
						int n = 0;
						for (Window w : Window.getWindows()) {
							if (!w.isShowing() || !(w instanceof javafx.stage.Stage st) || st.getOwner() == null) continue;
							JsonArray all = new JsonArray();
							Node root = w.getScene().getRoot();
							walk(root, "d" + n++, all, root);
							found.add(all.toString());
						}
						if (!found.isEmpty()) {
							lastDialogs = found;
							lastDialogsAt = System.currentTimeMillis();
						}
					} catch (Exception e) {
						e.printStackTrace();
					}
				});
			} catch (IllegalStateException e) {
				// the toolkit is not up yet
			} catch (Exception e) {
				e.printStackTrace();
			}
		}
	}

	static boolean mouseNoted;

	/** Where the (virtual) pointer and the main window are, once: the Rust gate puts its pointer at the same scene point. */
	static void noteMouse(Path file) {
		if (mouseNoted) return;
		mouseNoted = true;
		try {
			Window stage = Window.getWindows().stream().filter(w -> w instanceof javafx.stage.Stage st && st.getOwner() == null && w.isShowing()).findFirst().orElseThrow();
			var robot = new javafx.scene.robot.Robot();
			Files.writeString(file.resolveSibling("mouse.txt"), "pointer " + robot.getMouseX() + " " + robot.getMouseY() + " window " + stage.getX() + " " + stage.getY()
					+ " scene " + stage.getScene().getX() + " " + stage.getScene().getY() + " size " + stage.getWidth() + " " + stage.getHeight() + "\n");
		} catch (Throwable e) {
			e.printStackTrace();
		}
	}

	static void dump(Path file) {
		try {
			noteMouse(file);
			JsonArray all = new JsonArray();
			int popup = 0, shownWindows = 0;
			for (Window w : Window.getWindows()) {
				if (!w.isShowing()) continue;
				Node root = w.getScene().getRoot();
				// a dialog is a Stage too, but it belongs to the main window: it dumps under "o" like a popup
				boolean main = w instanceof javafx.stage.Stage st && st.getOwner() == null;
				if (!main && w instanceof javafx.stage.Stage) shownWindows++;
				walk(root, main ? "0" : "o" + popup++, all, root);
			}
			// the dialogs seen shortly before (hidden by now): after the popups, their scenes' own origin
			// (not while one is showing: its own boxes are in the dump already, a second copy would be listed twice)
			if (shownWindows == 0 && System.currentTimeMillis() - lastDialogsAt < 2500) {
				for (String text : lastDialogs) {
					for (var e : com.google.gson.JsonParser.parseString(text).getAsJsonArray()) {
						JsonObject o = e.getAsJsonObject();
						o.addProperty("p", "o" + (popup + Integer.parseInt(o.get("p").getAsString().substring(1).split("/")[0])) + (o.get("p").getAsString().contains("/") ? o.get("p").getAsString().substring(o.get("p").getAsString().indexOf('/')) : ""));
						all.add(o);
					}
				}
			}
			Files.writeString(file, new GsonBuilder().serializeSpecialFloatingPointValues().create().toJson(all));
		} catch (Exception e) {
			e.printStackTrace();
		}
	}

	/**
	 * Steps the tour doesn't have: one per line, "name action;action". Actions: text:Label[#n], item:Menu entry and class:name[#n] (press the
	 * n-th shown match, or its button), wait:ms, close (the topmost dialog or popup). Then the picture and the boxes.
	 */
	static void drive(Path out, Path script) {
		try {
			Thread.sleep(Long.getLong("velo.gateScriptDelay", 9000));
			for (String line : Files.readAllLines(script)) {
				if (line.isBlank() || line.startsWith("#")) continue;
				int space = line.indexOf(' ');
				String name = line.substring(0, space);
				for (String action : line.substring(space + 1).split(";")) {
					if (action.startsWith("wait:")) {
						Thread.sleep(Long.parseLong(action.substring(5)));
						continue;
					}
					onFx(() -> act(action));
					Thread.sleep(900);
				}
				Thread.sleep(2600);
				onFx(() -> shoot(out, name));
				Thread.sleep(300);
			}
		} catch (Exception e) {
			e.printStackTrace();
		}
		Platform.runLater(Platform::exit);
	}

	static void onFx(Runnable r) throws Exception {
		var done = new java.util.concurrent.CountDownLatch(1);
		Platform.runLater(() -> {
			try {
				r.run();
			} catch (Exception e) {
				e.printStackTrace();
			} finally {
				done.countDown();
			}
		});
		done.await(10, java.util.concurrent.TimeUnit.SECONDS);
	}

	static void shoot(Path out, String name) {
		try {
			Window stage = Window.getWindows().stream().filter(w -> w instanceof javafx.stage.Stage st && st.getOwner() == null && w.isShowing()).findFirst().orElseThrow();
			Window target = Window.getWindows().stream().filter(w -> w.isShowing() && w != stage).reduce((a, b) -> b).orElse(stage);
			var image = target.getScene().getRoot().snapshot(new javafx.scene.SnapshotParameters(), null);
			javax.imageio.ImageIO.write(javafx.embed.swing.SwingFXUtils.fromFXImage(image, null), "png", out.resolve(name + ".png").toFile());
		} catch (Exception e) {
			e.printStackTrace();
		}
	}

	static void act(String action) {
		List<Window> windows = new ArrayList<>(Window.getWindows().stream().filter(Window::isShowing).toList());
		java.util.Collections.reverse(windows);
		if (action.equals("close")) {
			for (Window w : windows) {
				if (!(w instanceof javafx.stage.Stage st) || st.getOwner() != null) {
					w.hide();
					return;
				}
			}
			return;
		}
		int colon = action.indexOf(':');
		String kind = action.substring(0, colon), want = action.substring(colon + 1);
		int nth = 0;
		int hash = want.lastIndexOf('#');
		if (hash > 0) {
			nth = Integer.parseInt(want.substring(hash + 1));
			want = want.substring(0, hash);
		}
		// webcode:AB12CD - the website sign-in code dialog, as the server's event would open it
		if (kind.equals("webcode")) {
			for (Window w : windows) {
				if (w instanceof javafx.stage.Stage st && st.getOwner() == null) {
					net.veloclient.launcher.ui.WebCodeDialog.show(st, want);
					return;
				}
			}
			return;
		}
		// dlg:<name> - a dialog with made-up content (ExtraDialogs.java; gate_dialogs.rs does the same)
		if (kind.equals("dlg")) {
			for (Window w : windows) {
				if (w instanceof javafx.stage.Stage st && st.getOwner() == null) {
					String which = want;
					Platform.runLater(() -> ExtraDialogs.open(which, st));
					return;
				}
			}
			return;
		}
		// chromemax: / chromerestore: - the window's own maximize button (WindowChrome animates the bounds, no window manager)
		if (kind.equals("chromemax") || kind.equals("chromerestore")) {
			for (Window w : windows) {
				List<Node> found = new ArrayList<>();
				find(w.getScene().getRoot(), "class", "window-button", found);
				if (found.size() > 1) {
					press(found.get(1));
					return;
				}
			}
			return;
		}
		// key:B - pressed and held, through the main window (its filters see it)
		if (kind.equals("key")) {
			for (Window w : windows) {
				if (w instanceof javafx.stage.Stage st && st.getOwner() == null) {
					javafx.event.Event.fireEvent(w.getScene().getRoot(), new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_PRESSED,
							"", "", javafx.scene.input.KeyCode.valueOf(want), false, false, false, false));
					return;
				}
			}
			return;
		}
		// item:Name - an entry of the open menu (its skin takes no synthetic click)
		if (kind.equals("item")) {
			for (Window w : windows) {
				if (w instanceof javafx.scene.control.ContextMenu menu) {
					for (javafx.scene.control.MenuItem item : menu.getItems()) {
						if (want.equals(item.getText())) {
							menu.hide();
							item.fire();
							return;
						}
					}
				}
			}
		}
		for (Window w : windows) {
			List<Node> found = new ArrayList<>();
			find(w.getScene().getRoot(), kind, want, found);
			if (found.size() > nth) {
				press(found.get(nth));
				return;
			}
		}
		System.err.println("gate script: nothing matches " + action);
	}

	static void find(Node n, String kind, String want, List<Node> out) {
		if (!n.isVisible()) return;
		boolean hit = kind.equals("class") ? n.getStyleClass().contains(want)
				: n instanceof Labeled l && want.equals(l.getText()) || n instanceof Text t && want.equals(t.getText());
		if (hit) {
			out.add(n);
			return;
		}
		if (n instanceof ScrollPane sp) {
			if (sp.getContent() != null) find(sp.getContent(), kind, want, out);
		} else if (n instanceof Labeled l) {
			if (l.getGraphic() != null) find(l.getGraphic(), kind, want, out);
		} else if (n instanceof Parent p) {
			for (Node k : p.getChildrenUnmodifiable()) find(k, kind, want, out);
		}
	}

	static void press(Node node) {
		for (Node n = node; n != null; n = n.getParent()) {
			if (n instanceof javafx.scene.control.MenuButton m) {
				m.show();
				return;
			}
			if (n instanceof javafx.scene.control.ButtonBase b) {
				b.fire();
				return;
			}
		}
		Bounds b = node.localToScene(node.getBoundsInLocal());
		double x = b.getCenterX(), y = b.getCenterY();
		javafx.event.Event.fireEvent(node, new javafx.scene.input.MouseEvent(javafx.scene.input.MouseEvent.MOUSE_CLICKED, x, y, x, y,
				javafx.scene.input.MouseButton.PRIMARY, 1, false, false, false, false, true, false, false, true, false, true,
				new javafx.scene.input.PickResult(node, x, y)));
	}

	static void walk(Node n, String path, JsonArray out, Node root) {
		JsonObject o = new JsonObject();
		Bounds b = root.sceneToLocal(n.localToScene(n.getLayoutBounds()));
		o.addProperty("p", path);
		o.addProperty("t", n.getClass().getSimpleName());
		JsonArray c = new JsonArray();
		n.getStyleClass().forEach(c::add);
		o.add("c", c);
		o.addProperty("x", round(b.getMinX()));
		o.addProperty("y", round(b.getMinY()));
		o.addProperty("w", round(b.getWidth()));
		o.addProperty("h", round(b.getHeight()));
		o.addProperty("v", n.isVisible());
		if (n instanceof Labeled l) o.addProperty("text", l.getText());
		if (n instanceof Text t) o.addProperty("text", t.getText());
		if (n instanceof Labeled labeled) {
			Node text = null;
			for (Node child : labeled.getChildrenUnmodifiable()) {
				if (child instanceof Text) text = child;
			}
			if (text != null) {
				Bounds tb = root.sceneToLocal(text.localToScene(text.getLayoutBounds()));
				o.addProperty("tx", round(tb.getMinX()));
				o.addProperty("ty", round(tb.getMinY()));
				o.addProperty("tw", round(tb.getWidth()));
				o.addProperty("th", round(tb.getHeight()));
				o.addProperty("shown", ((Text) text).getText());
			}
		}
		out.add(o);
		List<Node> kids = new ArrayList<>();
		if (n instanceof ScrollPane sp) {
			if (sp.getContent() != null) kids.add(sp.getContent());
		} else if (n instanceof Labeled l) {
			if (l.getGraphic() != null) kids.add(l.getGraphic());
		} else if (n instanceof Control) {
		} else if (n instanceof Parent p) {
			kids.addAll(p.getChildrenUnmodifiable());
		}
		int i = 0;
		for (Node k : kids) walk(k, path + "/" + i++, out, root);
	}

	static double round(double v) {
		return Math.round(v * 1000.0) / 1000.0;
	}
}
