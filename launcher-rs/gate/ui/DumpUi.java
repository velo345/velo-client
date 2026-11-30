import com.google.gson.*;
import java.io.File;
import java.nio.file.Files;
import java.util.*;
import javafx.application.Platform;
import javafx.geometry.*;
import javafx.scene.*;
import javafx.scene.control.*;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.*;
import javafx.scene.shape.*;
import javafx.scene.text.Font;
import javafx.scene.text.Text;
import javafx.stage.Stage;
import javafx.embed.swing.SwingFXUtils;

/**
 * Geometry gate, Java side: builds scenes from the JSON corpus (gate/ui/corpus/*.json) with the real launcher.css and
 * dumps every node's class list and scene bounds (and a PNG), for comparison with velo-ui's dump of the same corpus.
 * usage: DumpUi <corpus.json> <out dir>
 */
public class DumpUi {
	static final String[] FONTS = {"Audiowide-Regular", "Geist-Regular", "Geist-Medium", "Geist-SemiBold", "Geist-Bold", "GeistMono-Medium",
			"GeistMono-SemiBold", "ArchivoSemiExpanded-Bold", "ArchivoSemiExpanded-ExtraBold", "Monocraft-Regular", "Monocraft-Bold"};

	/** DUMP_DEBUG=1 walks into skins and prints sizes and insets (for finding a difference, not for the gate). */
	static final boolean DEBUG = System.getenv("DUMP_DEBUG") != null;

	public static void main(String[] args) throws Exception {
		Platform.startup(() -> {
			try {
				for (String f : FONTS) {
					Font.loadFont(DumpUi.class.getResourceAsStream("/net/veloclient/launcher/fonts/" + f + ".ttf"), 12);
				}
				run(args[0], args[1]);
			} catch (Throwable t) {
				t.printStackTrace();
				System.out.flush();
				Runtime.getRuntime().halt(1);
			}
			// the toolkit's own shutdown can hang inside the virtual session
			System.out.flush();
			Runtime.getRuntime().halt(0);
		});
	}

	static void run(String corpus, String out) throws Exception {
		JsonObject all = JsonParser.parseString(Files.readString(java.nio.file.Path.of(corpus))).getAsJsonObject();
		Files.createDirectories(java.nio.file.Path.of(out));
		for (JsonElement e : all.getAsJsonArray("scenes")) {
			JsonObject s = e.getAsJsonObject();
			String name = s.get("name").getAsString();
			double w = s.get("w").getAsDouble(), h = s.get("h").getAsDouble();
			Node root = build(s.getAsJsonObject("root"));
			Scene scene = new Scene((Parent) root, w, h);
			if (!s.has("noCss")) {
				scene.getStylesheets().add(DumpUi.class.getResource("/net/veloclient/launcher/launcher.css").toExternalForm());
			}
			Stage stage = new Stage();
			stage.setScene(scene);
			stage.show();
			System.out.println(name + " output scale " + stage.getOutputScaleX());
			for (int i = 0; i < 3; i++) {
				root.applyCss();
				((Parent) root).layout();
			}
			JsonArray list = new JsonArray();
			walk(root, "0", list, root);
			Files.writeString(java.nio.file.Path.of(out, name + ".json"), new GsonBuilder().setPrettyPrinting().create().toJson(list));
			WritableImage img = scene.snapshot(null);
			javax.imageio.ImageIO.write(SwingFXUtils.fromFXImage(img, null), "png", new File(out, name + ".png"));
			stage.close();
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
		if (n.getId() != null) o.addProperty("id", n.getId());
		o.addProperty("x", round(b.getMinX()));
		o.addProperty("y", round(b.getMinY()));
		o.addProperty("w", round(b.getWidth()));
		o.addProperty("h", round(b.getHeight()));
		o.addProperty("v", n.isVisible());
		if (n instanceof Labeled l) o.addProperty("text", l.getText());
		if (n instanceof Text t) o.addProperty("text", t.getText());
		if (n instanceof Labeled || n instanceof TextInputControl) {
			try {
				// the control's own text node, not one inside its graphic
				Node text = null;
				for (Node child : ((Parent) n).getChildrenUnmodifiable()) {
					if (child instanceof Text) text = child;
				}
				if (text != null && n instanceof Labeled) {
					Bounds tb = root.sceneToLocal(text.localToScene(text.getLayoutBounds()));
					o.addProperty("tx", round(tb.getMinX()));
					o.addProperty("ty", round(tb.getMinY()));
					o.addProperty("tw", round(tb.getWidth()));
					o.addProperty("th", round(tb.getHeight()));
					o.addProperty("shown", ((Text) text).getText());
				}
			} catch (RuntimeException ignored) {
			}
		}
		if (DEBUG && n instanceof Text smooth) o.addProperty("smooth", smooth.getFontSmoothingType().name() + " fill=" + smooth.getFill());
		if (DEBUG && n instanceof Region r) {
			o.addProperty("dbg", "pw=" + round(r.prefWidth(-1)) + " ph=" + round(r.prefHeight(-1)) + " mh=" + round(r.minHeight(-1)) + " pad=" + r.getPadding()
					+ " ins=" + r.getInsets());
		}
		out.add(o);
		List<Node> kids = new ArrayList<>();
		if (DEBUG && n instanceof Parent p) {
			kids.addAll(p.getChildrenUnmodifiable());
		} else if (n instanceof ScrollPane sp) {
			if (sp.getContent() != null) kids.add(sp.getContent());
		} else if (n instanceof Labeled l) {
			if (l.getGraphic() != null) kids.add(l.getGraphic());
		} else if (n instanceof javafx.scene.control.ButtonBar bar) {
			kids.addAll(bar.getButtons());
			kids.sort(java.util.Comparator.comparingDouble(Node::getLayoutX));
		} else if (n instanceof Control) {
		} else if (n instanceof Parent p) {
			kids.addAll(p.getChildrenUnmodifiable());
		}
		int i = 0;
		for (Node k : kids) {
			walk(k, path + "/" + i++, out, root);
		}
	}

	static double round(double v) {
		return Math.round(v * 1000.0) / 1000.0;
	}

	// ---- the scene DSL ----

	static double num(JsonElement e) {
		if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isString()) {
			return switch (e.getAsString()) {
				case "pref" -> Region.USE_PREF_SIZE;
				case "max" -> Double.MAX_VALUE;
				default -> Region.USE_COMPUTED_SIZE;
			};
		}
		return e.getAsDouble();
	}

	static Insets insets(JsonElement e) {
		if (e.isJsonArray()) {
			JsonArray a = e.getAsJsonArray();
			return new Insets(a.get(0).getAsDouble(), a.get(1).getAsDouble(), a.get(2).getAsDouble(), a.get(3).getAsDouble());
		}
		return new Insets(e.getAsDouble());
	}

	static Node build(JsonObject s) {
		String t = s.get("t").getAsString();
		Node n;
		switch (t) {
			case "Region" -> n = new Region();
			case "Pane" -> n = new Pane();
			case "Group" -> n = new Group();
			case "HBox" -> n = new HBox();
			case "VBox" -> n = new VBox();
			case "StackPane" -> n = new StackPane();
			case "FlowPane" -> n = new FlowPane();
			case "GridPane" -> n = new GridPane();
			case "BorderPane" -> n = new BorderPane();
			case "Label" -> n = new Label();
			case "Button" -> n = new Button();
			case "ToggleButton" -> n = new ToggleButton();
			case "CheckBox" -> n = new CheckBox();
			case "RadioButton" -> n = new RadioButton();
			case "TextField" -> n = new TextField();
			case "TextArea" -> n = new TextArea();
			case "ScrollPane" -> n = new ScrollPane();
			case "ProgressBar" -> n = new ProgressBar();
			case "Slider" -> n = new Slider();
			case "RidgelineView" -> n = new net.veloclient.launcher.ui.RidgelineView();
			case "ComboBox" -> {
				ComboBox<String> box = new ComboBox<>();
				if (s.has("items")) s.getAsJsonArray("items").forEach(i -> box.getItems().add(i.getAsString()));
				if (s.has("selected")) box.getSelectionModel().select(s.get("selected").getAsInt());
				n = box;
			}
			case "TitledPane" -> {
				TitledPane tp = new TitledPane(s.has("text") ? s.get("text").getAsString() : "", s.has("content") ? build(s.getAsJsonObject("content")) : null);
				tp.setAnimated(false);
				if (s.has("expanded")) tp.setExpanded(s.get("expanded").getAsBoolean());
				n = tp;
			}
			case "DialogPane" -> {
				DialogPane d = new DialogPane();
				if (s.has("header")) d.setHeaderText(s.get("header").getAsString());
				if (s.has("contentText")) d.setContentText(s.get("contentText").getAsString());
				if (s.has("content")) d.setContent(build(s.getAsJsonObject("content")));
				if (s.has("buttons")) {
					for (JsonElement b : s.getAsJsonArray("buttons")) {
						String name = b.getAsString();
						d.getButtonTypes().add(switch (name) {
							case "OK" -> ButtonType.OK;
							case "CANCEL" -> ButtonType.CANCEL;
							case "YES" -> ButtonType.YES;
							case "NO" -> ButtonType.NO;
							case "CLOSE" -> ButtonType.CLOSE;
							default -> new ButtonType(name, ButtonBar.ButtonData.OK_DONE);
						});
					}
				}
				// DialogStyling labels the standard buttons in English whatever the system language
				for (ButtonType type : d.getButtonTypes()) {
					String english = type == ButtonType.CANCEL ? "Cancel" : type == ButtonType.OK ? "OK" : type == ButtonType.YES ? "Yes"
							: type == ButtonType.NO ? "No" : type == ButtonType.CLOSE ? "Close" : null;
					if (english != null) ((Button) d.lookupButton(type)).setText(english);
				}
				n = d;
			}
			case "Text" -> n = new Text();
			case "Rectangle" -> n = new Rectangle(s.has("w") ? s.get("w").getAsDouble() : 0, s.has("h") ? s.get("h").getAsDouble() : 0);
			case "Circle" -> n = new Circle(s.has("r") ? s.get("r").getAsDouble() : 0);
			case "SVGPath" -> {
				SVGPath p = new SVGPath();
				p.setContent(s.get("content").getAsString());
				n = p;
			}
			case "Canvas" -> n = new javafx.scene.canvas.Canvas(s.get("w").getAsDouble(), s.get("h").getAsDouble());
			case "MenuButton" -> n = new MenuButton();
			case "ColorPicker" -> n = new ColorPicker(javafx.scene.paint.Color.web(s.get("value").getAsString()));
			case "ProgressIndicator" -> n = new ProgressIndicator(s.has("value") ? s.get("value").getAsDouble() : 0.4);
			case "Spinner" -> {
				Spinner<Integer> sp = new Spinner<>(0, 8192, s.has("value") ? s.get("value").getAsInt() : 20, 20);
				sp.setEditable(true);
				n = sp;
			}
			case "TextFlow" -> {
				javafx.scene.text.TextFlow flow = new javafx.scene.text.TextFlow();
				if (s.has("lineSpacing")) flow.setLineSpacing(s.get("lineSpacing").getAsDouble());
				n = flow;
			}
			case "Arc" -> {
				Arc arc = new Arc(0, 0, s.get("r").getAsDouble(), s.get("r").getAsDouble(), 90, s.get("length").getAsDouble());
				arc.setFill(null);
				arc.setStroke(javafx.scene.paint.Color.RED);
				arc.setStrokeWidth(3);
				n = arc;
			}
			default -> throw new IllegalArgumentException(t);
		}
		if (s.has("c")) s.getAsJsonArray("c").forEach(c -> n.getStyleClass().add(c.getAsString()));
		if (s.has("setc")) {
			n.getStyleClass().clear();
			s.getAsJsonArray("setc").forEach(c -> n.getStyleClass().add(c.getAsString()));
		}
		if (s.has("id")) n.setId(s.get("id").getAsString());
		if (s.has("style")) n.setStyle(s.get("style").getAsString());
		if (s.has("adjust")) {
			JsonArray a = s.getAsJsonArray("adjust");
			n.setEffect(new javafx.scene.effect.ColorAdjust(a.get(0).getAsDouble(), a.get(1).getAsDouble(), a.get(2).getAsDouble(), a.get(3).getAsDouble()));
		}
		if (s.has("persp")) {
			JsonObject pj = s.getAsJsonObject("persp");
			javafx.scene.effect.PerspectiveTransform pt = new javafx.scene.effect.PerspectiveTransform();
			JsonArray q = pj.getAsJsonArray("quad");
			pt.setUlx(q.get(0).getAsDouble());
			pt.setUly(q.get(1).getAsDouble());
			pt.setUrx(q.get(2).getAsDouble());
			pt.setUry(q.get(3).getAsDouble());
			pt.setLrx(q.get(4).getAsDouble());
			pt.setLry(q.get(5).getAsDouble());
			pt.setLlx(q.get(6).getAsDouble());
			pt.setLly(q.get(7).getAsDouble());
			if (pj.has("dim")) {
				pt.setInput(new javafx.scene.effect.ColorAdjust(0, 0, pj.get("dim").getAsDouble(), 0));
			}
			n.setEffect(pt);
		}
		if (s.has("visible")) n.setVisible(s.get("visible").getAsBoolean());
		if (s.has("managed")) n.setManaged(s.get("managed").getAsBoolean());
		if (s.has("disabled")) n.setDisable(s.get("disabled").getAsBoolean());
		if (n instanceof Region r) {
			if (s.has("padding")) r.setPadding(insets(s.get("padding")));
			if (s.has("minW")) r.setMinWidth(num(s.get("minW")));
			if (s.has("minH")) r.setMinHeight(num(s.get("minH")));
			if (s.has("prefW")) r.setPrefWidth(num(s.get("prefW")));
			if (s.has("prefH")) r.setPrefHeight(num(s.get("prefH")));
			if (s.has("maxW")) r.setMaxWidth(num(s.get("maxW")));
			if (s.has("maxH")) r.setMaxHeight(num(s.get("maxH")));
		}
		Pos pos = s.has("alignment") ? Pos.valueOf(s.get("alignment").getAsString()) : null;
		if (n instanceof HBox b) {
			if (s.has("spacing")) b.setSpacing(s.get("spacing").getAsDouble());
			if (pos != null) b.setAlignment(pos);
			if (s.has("fill")) b.setFillHeight(s.get("fill").getAsBoolean());
		}
		if (n instanceof VBox b) {
			if (s.has("spacing")) b.setSpacing(s.get("spacing").getAsDouble());
			if (pos != null) b.setAlignment(pos);
			if (s.has("fill")) b.setFillWidth(s.get("fill").getAsBoolean());
		}
		if (n instanceof StackPane b && pos != null) b.setAlignment(pos);
		if (n instanceof FlowPane b) {
			if (s.has("hgap")) b.setHgap(s.get("hgap").getAsDouble());
			if (s.has("vgap")) b.setVgap(s.get("vgap").getAsDouble());
			if (pos != null) b.setAlignment(pos);
			if (s.has("wrapLength")) b.setPrefWrapLength(s.get("wrapLength").getAsDouble());
		}
		if (n instanceof GridPane b) {
			if (s.has("hgap")) b.setHgap(s.get("hgap").getAsDouble());
			if (s.has("vgap")) b.setVgap(s.get("vgap").getAsDouble());
			if (pos != null) b.setAlignment(pos);
		}
		if (n instanceof Labeled l && !(n instanceof TitledPane)) {
			if (s.has("text")) l.setText(s.get("text").getAsString());
			if (s.has("wrap")) l.setWrapText(s.get("wrap").getAsBoolean());
			if (pos != null) l.setAlignment(pos);
			if (s.has("graphic")) l.setGraphic(build(s.getAsJsonObject("graphic")));
			if (s.has("gap")) l.setGraphicTextGap(s.get("gap").getAsDouble());
			if (s.has("display")) l.setContentDisplay(ContentDisplay.valueOf(s.get("display").getAsString()));
		}
		if (n instanceof TextInputControl ti) {
			if (s.has("text")) ti.setText(s.get("text").getAsString());
			if (s.has("prompt")) ti.setPromptText(s.get("prompt").getAsString());
		}
		if (n instanceof TextArea ta) {
			if (s.has("wrap")) ta.setWrapText(s.get("wrap").getAsBoolean());
			if (s.has("rows")) ta.setPrefRowCount(s.get("rows").getAsInt());
		}
		if (n instanceof Text tx) {
			if (s.has("text")) tx.setText(s.get("text").getAsString());
			if (s.has("wrappingWidth")) tx.setWrappingWidth(s.get("wrappingWidth").getAsDouble());
			if (s.has("strike")) tx.setStrikethrough(s.get("strike").getAsBoolean());
		}
		if (n instanceof ProgressBar pb && s.has("progress")) pb.setProgress(s.get("progress").getAsDouble());
		if (n instanceof Slider sl) {
			if (s.has("value")) sl.setValue(s.get("value").getAsDouble());
		}
		if (n instanceof ComboBox<?> cb && s.has("editable")) cb.setEditable(s.get("editable").getAsBoolean());
		if (s.has("selected")) {
			if (n instanceof CheckBox b) b.setSelected(s.get("selected").getAsBoolean());
			if (n instanceof RadioButton b) b.setSelected(s.get("selected").getAsBoolean());
			if (n instanceof ToggleButton b) b.setSelected(s.get("selected").getAsBoolean());
		}
		if (n instanceof ScrollPane sp) {
			if (s.has("fitW")) sp.setFitToWidth(s.get("fitW").getAsBoolean());
			if (s.has("fitH")) sp.setFitToHeight(s.get("fitH").getAsBoolean());
			if (s.has("hbar")) sp.setHbarPolicy(ScrollPane.ScrollBarPolicy.valueOf(s.get("hbar").getAsString()));
			if (s.has("vbar")) sp.setVbarPolicy(ScrollPane.ScrollBarPolicy.valueOf(s.get("vbar").getAsString()));
			if (s.has("content")) sp.setContent(build(s.getAsJsonObject("content")));
		}
		if (s.has("children") && n instanceof Parent) {
			List<Node> kids = new ArrayList<>();
			for (JsonElement c : s.getAsJsonArray("children")) {
				JsonObject co = c.getAsJsonObject();
				Node k = build(co);
				kids.add(k);
				if (co.has("m")) {
					Insets m = insets(co.get("m"));
					if (n instanceof HBox) HBox.setMargin(k, m);
					else if (n instanceof VBox) VBox.setMargin(k, m);
					else if (n instanceof StackPane) StackPane.setMargin(k, m);
					else if (n instanceof FlowPane) FlowPane.setMargin(k, m);
					else if (n instanceof GridPane) GridPane.setMargin(k, m);
					else if (n instanceof BorderPane) BorderPane.setMargin(k, m);
				}
				if (co.has("hgrow")) {
					Priority p = Priority.valueOf(co.get("hgrow").getAsString());
					if (n instanceof HBox) HBox.setHgrow(k, p);
					else GridPane.setHgrow(k, p);
				}
				if (co.has("vgrow")) {
					Priority p = Priority.valueOf(co.get("vgrow").getAsString());
					if (n instanceof VBox) VBox.setVgrow(k, p);
					else GridPane.setVgrow(k, p);
				}
				if (co.has("align")) {
					Pos a = Pos.valueOf(co.get("align").getAsString());
					if (n instanceof StackPane) StackPane.setAlignment(k, a);
					else if (n instanceof BorderPane) BorderPane.setAlignment(k, a);
				}
				if (co.has("x")) k.setLayoutX(co.get("x").getAsDouble());
				if (co.has("y")) k.setLayoutY(co.get("y").getAsDouble());
				if (n instanceof GridPane) {
					GridPane.setConstraints(k, co.has("col") ? co.get("col").getAsInt() : 0, co.has("row") ? co.get("row").getAsInt() : 0,
							co.has("cspan") ? co.get("cspan").getAsInt() : 1, co.has("rspan") ? co.get("rspan").getAsInt() : 1);
				}
			}
			if (n instanceof Pane p && !(n instanceof BorderPane)) {
				p.getChildren().setAll(kids);
			}
			if (n instanceof Group g) {
				g.getChildren().setAll(kids);
			}
			if (n instanceof BorderPane bp) {
				for (int i = 0; i < kids.size(); i++) {
					String slot = s.getAsJsonArray("children").get(i).getAsJsonObject().get("slot").getAsString();
					switch (slot) {
						case "top" -> bp.setTop(kids.get(i));
						case "left" -> bp.setLeft(kids.get(i));
						case "right" -> bp.setRight(kids.get(i));
						case "bottom" -> bp.setBottom(kids.get(i));
						default -> bp.setCenter(kids.get(i));
					}
				}
			}
		}
		return n;
	}
}
