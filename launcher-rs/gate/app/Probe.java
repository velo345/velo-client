import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import java.nio.file.Files;
import java.nio.file.Path;

/** Dev probe: DumpLauncher plus measurements of hand-built nodes inside the launcher's own scene (CSS, fonts) -> <tour folder>/probe.txt. Edit `run`. */
public class Probe {
	public static void main(String[] args) throws Exception {
		Path out = Path.of(System.getProperty("velo.launcherTour"));
		Thread t = new Thread(() -> {
			try {
				Thread.sleep(Long.getLong("velo.probeDelay", 6000));
				Platform.runLater(() -> {
					StringBuilder sb = new StringBuilder();
					try {
						run(sb);
					} catch (Throwable e) {
						sb.append("ERROR ").append(e).append('\n');
					}
					try {
						Files.writeString(out.resolve("probe.txt"), sb.toString());
					} catch (Exception e) {
						e.printStackTrace();
					}
				});
			} catch (Exception e) {
				e.printStackTrace();
			}
		});
		t.setDaemon(true);
		t.start();
		DumpLauncher.main(args);
	}

	static Pane root() {
		for (Window w : Window.getWindows()) {
			if (w instanceof javafx.stage.Stage st && st.getOwner() == null && w.isShowing()) {
				return (Pane) w.getScene().getRoot();
			}
		}
		throw new IllegalStateException("no window");
	}

	static void size(StringBuilder sb, String name, Node n) {
		sb.append(String.format("%s %s %.3f x %.3f (pref %.3f x %.3f)%n", name, n.getClass().getSimpleName(), n.getLayoutBounds().getWidth(), n.getLayoutBounds().getHeight(),
				n instanceof javafx.scene.layout.Region r ? r.prefWidth(-1) : 0, n instanceof javafx.scene.layout.Region r2 ? r2.prefHeight(-1) : 0));
	}

	static void run(StringBuilder sb) {
		Pane root = root();
		VBox holder = new VBox();
		holder.setManaged(false);
		holder.setLayoutX(0);
		holder.setLayoutY(0);
		holder.setPrefWidth(300);
		root.getChildren().add(holder);
		javafx.scene.control.ColorPicker cp = new net.veloclient.launcher.ui.VeloColorPicker(javafx.scene.paint.Color.web("#ff4444"));
		cp.getStyleClass().add("button");
		cp.setDisable(true);
		holder.getChildren().add(cp);
		root.applyCss();
		root.layout();
		sb.append(String.format("picker pref %.3f min %.3f actual %.3f insets %s%n", cp.prefWidth(-1), cp.minWidth(-1), cp.getWidth(), cp.getInsets()));
		for (String sel : new String[] {".color-picker-label", ".arrow-button", ".arrow", ".picker-color", ".picker-color-rect", ".text"}) {
			Node n = cp.lookup(sel);
			if (n instanceof Region r) {
				sb.append(String.format("  %s: w %.3f pref %.3f min %.3f visible %s insets %s%n", sel, r.getWidth(), r.prefWidth(-1), r.minWidth(-1), r.isVisible(), r.getInsets()));
			} else if (n != null) {
				sb.append("  " + sel + ": " + n.getLayoutBounds() + "\n");
			}
		}
		javafx.scene.control.ColorPicker cp2 = new net.veloclient.launcher.ui.VeloColorPicker(javafx.scene.paint.Color.web("#ff4444"));
		cp2.getStyleClass().add("button");
		holder.getChildren().add(cp2);
		root.applyCss();
		root.layout();
		sb.append(String.format("enabled picker pref %.3f%n", cp2.prefWidth(-1)));
		javafx.scene.control.ColorPicker cp3 = new net.veloclient.launcher.ui.VeloColorPicker(javafx.scene.paint.Color.web("#000000"));
		holder.getChildren().add(cp3);
		root.applyCss();
		root.layout();
		sb.append(String.format("no button class: pref %.3f%n", cp3.prefWidth(-1)));
		try {
			var skin = cp2.getSkin();
			var m = javafx.scene.control.skin.ComboBoxBaseSkin.class.getDeclaredMethod("computePrefWidth", double.class, double.class, double.class, double.class, double.class);
			m.setAccessible(true);
			var lab = (javafx.scene.control.Label) cp2.lookup(".color-picker-label");
			for (String t : new String[] {"Dark Magenta", "Transparent", "#000000", "Medium Blue"}) {
				lab.setText(t);
				sb.append(String.format("skin base computePrefWidth(%s) = %.3f  label font %s textnode font ", t, (Double) m.invoke(skin, -1.0, 3.0, 5.0, 3.0, 5.0), lab.getFont()));
				for (Node ch : lab.getChildrenUnmodifiable()) {
					if (ch instanceof javafx.scene.text.Text tx) sb.append(tx.getFont());
				}
				sb.append("\n");
			}
			var m2 = javafx.scene.control.skin.ColorPickerSkin.class.getDeclaredMethod("computePrefWidth", double.class, double.class, double.class, double.class, double.class);
			m2.setAccessible(true);
			sb.append(String.format("ColorPickerSkin.computePrefWidth = %.3f%n", (Double) m2.invoke(skin, -1.0, 3.0, 5.0, 3.0, 5.0)));
			var f = javafx.scene.control.skin.ColorPickerSkin.class.getDeclaredField("COLOR_NAME_MAP");
			f.setAccessible(true);
			sb.append("names: " + ((java.util.Map<?, ?>) f.get(null)).values() + "\n");
		} catch (Throwable e) {
			sb.append("reflect: " + e + "\n");
		}
		javafx.scene.control.Label probeLabel = (javafx.scene.control.Label) cp2.lookup(".color-picker-label");
		if (probeLabel != null) {
			sb.append("label font " + probeLabel.getFont() + " text '" + probeLabel.getText() + "' w " + probeLabel.prefWidth(-1) + "\n");
			for (String t : new String[] {"Dark Magenta", "Transparent", "Light Yellow", "Medium Blue", "#000000", "#ff4444"}) {
				probeLabel.setText(t);
				sb.append(String.format("  %s -> label %.3f picker %.3f%n", t, probeLabel.prefWidth(-1), cp2.prefWidth(-1)));
			}
		}
	}
}
