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

	static void dump(Path file) {
		try {
			JsonArray all = new JsonArray();
			int popup = 0;
			for (Window w : Window.getWindows()) {
				if (!w.isShowing()) continue;
				Node root = w.getScene().getRoot();
				boolean main = w instanceof javafx.stage.Stage;
				walk(root, main ? "0" : "o" + popup++, all, root);
			}
			Files.writeString(file, new GsonBuilder().serializeSpecialFloatingPointValues().create().toJson(all));
		} catch (Exception e) {
			e.printStackTrace();
		}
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
