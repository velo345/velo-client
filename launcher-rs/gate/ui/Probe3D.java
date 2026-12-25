import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.*;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.*;
import javafx.scene.shape.*;
import javafx.scene.transform.Rotate;
import java.io.File;

public class Probe3D {
	public static void main(String[] args) {
		Platform.startup(() -> {
			try {
				System.out.println("SCENE3D " + Platform.isSupported(javafx.application.ConditionalFeature.SCENE3D));
				Box box = new Box(10, 10, 10);
				box.setMaterial(new PhongMaterial(Color.web("#c04040")));
				box.getTransforms().addAll(new Rotate(30, Rotate.Y_AXIS), new Rotate(20, Rotate.X_AXIS));
				PerspectiveCamera cam = new PerspectiveCamera(true);
				cam.setTranslateZ(-40);
				Group root = new Group(box, cam, new AmbientLight(Color.rgb(150, 150, 150)));
				SubScene sub = new SubScene(root, 200, 200, true, SceneAntialiasing.BALANCED);
				sub.setCamera(cam);
				Scene scene = new Scene(new Group(sub), 200, 200, Color.BLACK);
				WritableImage img = sub.snapshot(null, null);
				javax.imageio.ImageIO.write(SwingFXUtils.fromFXImage(img, null), "png", new File(args[0]));
			} catch (Throwable t) {
				t.printStackTrace();
			}
			System.out.flush();
			Runtime.getRuntime().halt(0);
		});
	}
}
