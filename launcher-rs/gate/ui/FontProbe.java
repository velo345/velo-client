import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;
import javafx.scene.text.Font;
import javafx.scene.text.Text;

/** Prints how JavaFX resolves the launcher's fonts from CSS and how it measures them. */
public class FontProbe {
	static final String[] FILES = {"Audiowide-Regular", "Geist-Regular", "Geist-Medium", "Geist-SemiBold", "Geist-Bold", "GeistMono-Medium",
			"GeistMono-SemiBold", "ArchivoSemiExpanded-Bold", "ArchivoSemiExpanded-ExtraBold", "Monocraft-Regular", "Monocraft-Bold"};

	public static void main(String[] args) throws Exception {
		Platform.startup(() -> {
			try {
				run();
			} catch (Throwable t) {
				t.printStackTrace();
			}
			Platform.exit();
		});
	}

	static void run() {
		for (String f : FILES) {
			Font font = Font.loadFont(FontProbe.class.getResourceAsStream("/net/veloclient/launcher/fonts/" + f + ".ttf"), 12);
			System.out.println("loaded " + f + " family='" + font.getFamily() + "' name='" + font.getName() + "' style='" + font.getStyle() + "'");
		}
		System.out.println("default " + Font.getDefault());
		String[] families = {"Geist", "Geist Medium", "Geist SemiBold", "Geist Mono", "Geist Mono Medium", "Geist Mono SemiBold",
				"Archivo SemiExpanded", "Archivo SemiExpanded ExtraBold", "Audiowide", "Monocraft", "Consolas", "DejaVu Sans Mono", "Monospace", "Segoe UI", "System", "Nope Font"};
		String[] weights = {"normal", "500", "600", "bold", "800", "900"};
		VBox root = new VBox();
		new Scene(root, 800, 600);
		for (String family : families) {
			for (String w : weights) {
				Label l = new Label("Sample Text AVTo fi 0123");
				l.setStyle("-fx-font-family: '" + family + "'; -fx-font-weight: " + w + "; -fx-font-size: 13px;");
				root.getChildren().setAll(l);
				root.applyCss();
				root.layout();
				System.out.println("css '" + family + "' " + w + " -> '" + l.getFont().getName() + "' w=" + l.prefWidth(-1) + " h=" + l.prefHeight(-1) + " base=" + l.getBaselineOffset());
			}
		}
		String[] names = {"Geist Regular", "Geist Medium", "Geist SemiBold", "Geist Bold", "Archivo SemiExpanded Bold", "Archivo SemiExpanded ExtraBold", "Geist Mono Medium", "Monocraft", "Audiowide", "System Regular"};
		for (String n : names) {
			Font f12 = new Font(n, 12);
			for (double size : new double[] {9, 10, 10.5, 11, 12, 12.5, 13, 14, 15, 16, 18, 20, 22, 26, 30, 34, 40, 48, 64}) {
				Text t = new Text("Hamburgefonstiv AVTo. 12345 Wq");
				t.setFont(new Font(f12.getName(), size));
				Text two = new Text("A\ng");
				two.setFont(t.getFont());
				Label l = new Label(t.getText());
				l.setFont(t.getFont());
				root.getChildren().setAll(l);
				root.applyCss();
				root.layout();
				System.out.println("m '" + f12.getName() + "' " + size + " tw=" + t.getLayoutBounds().getWidth() + " th=" + t.getLayoutBounds().getHeight()
						+ " base=" + t.getBaselineOffset() + " miny=" + t.getLayoutBounds().getMinY() + " two=" + two.getLayoutBounds().getHeight()
						+ " lw=" + l.prefWidth(-1) + " lh=" + l.prefHeight(-1) + " lbase=" + l.getBaselineOffset());
			}
		}
	}
}
