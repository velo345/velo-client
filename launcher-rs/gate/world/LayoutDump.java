package net.veloclient.launcher.sandbox;

import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Labeled;
import javafx.scene.image.ImageView;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

import java.io.PrintStream;
import java.lang.reflect.Method;
import java.util.concurrent.CountDownLatch;

/** Prints where JavaFX puts every node of the arcade's menus (the Rust shell draws them from these numbers). */
public class LayoutDump {
	static PrintStream out;

	static void walk(Node n, int depth) {
		if (!n.isVisible()) {
			return;
		}
		Bounds b = n.localToScene(n.getLayoutBounds());
		StringBuilder s = new StringBuilder("  ".repeat(depth));
		s.append(n.getClass().getSimpleName()).append(' ').append(n.getStyleClass()).append(String.format(" [%.1f %.1f %.1f %.1f]", b.getMinX(), b.getMinY(), b.getWidth(), b.getHeight()));
		if (n instanceof Labeled l && l.getText() != null && !l.getText().isEmpty()) {
			s.append(" '").append(l.getText()).append("' font=").append(l.getFont().getName()).append('/').append(l.getFont().getSize()).append(" fill=").append(l.getTextFill());
		}
		if (n instanceof javafx.scene.text.Text t) {
			s.append(" text='").append(t.getText()).append("' at ").append(String.format("%.1f,%.1f base %.1f", t.getX(), t.getY(), t.getBaselineOffset()));
		}
		if (n instanceof Region r && r.getBackground() != null) {
			for (var f : r.getBackground().getFills()) {
				s.append(" bg=").append(f.getFill()).append('/').append(f.getRadii().getTopLeftHorizontalRadius()).append('/').append(f.getInsets().getTop());
			}
		}
		if (n instanceof Region r && r.getBorder() != null) {
			for (var f : r.getBorder().getStrokes()) {
				s.append(" border=").append(f.getTopStroke()).append('/').append(f.getRadii().getTopLeftHorizontalRadius()).append('/').append(f.getWidths().getTop());
			}
		}
		if (n.getEffect() != null) {
			s.append(" effect=").append(n.getEffect().getClass().getSimpleName());
		}
		if (n.getOpacity() != 1) {
			s.append(" opacity=").append(n.getOpacity());
		}
		out.println(s);
		if (n instanceof javafx.scene.canvas.Canvas || n instanceof ImageView) {
			return;
		}
		if (n instanceof Parent p) {
			for (Node c : p.getChildrenUnmodifiable()) {
				walk(c, depth + 1);
			}
		}
	}

	static Object call(Object o, String name, Class<?>[] types, Object... args) throws Exception {
		Method m = o.getClass().getDeclaredMethod(name, types);
		m.setAccessible(true);
		return m.invoke(o, args);
	}

	static Object field(Object o, String name) throws Exception {
		var f = o.getClass().getDeclaredField(name);
		f.setAccessible(true);
		return f.get(o);
	}

	static void set(Object o, String name, Object v) throws Exception {
		var f = o.getClass().getDeclaredField(name);
		f.setAccessible(true);
		f.set(o, v);
	}

	public static void main(String[] args) throws Exception {
		out = new PrintStream(new java.io.FileOutputStream(args[0]), true, "UTF-8");
		CountDownLatch done = new CountDownLatch(1);
		Platform.startup(() -> {
			try {
				for (String f : new String[] {"Geist-Regular", "Geist-Medium", "Geist-SemiBold", "Geist-Bold", "Monocraft-Regular", "Monocraft-Bold"}) {
					Font font = Font.loadFont(LayoutDump.class.getResourceAsStream("/net/veloclient/launcher/fonts/" + f + ".ttf"), 12);
					out.println("font " + f + " -> " + (font == null ? null : font.getName() + " | " + font.getFamily()));
				}
				var theme = net.veloclient.launcher.theme.LauncherThemePresets.class;
				out.println("presets " + java.util.Arrays.toString(theme.getDeclaredFields()));
				for (String what : new String[] {"menu", "inventory", "trade", "hud"}) {
					Arcade arcade = new Arcade(Color.web("#D7262D"), Color.web("#0C0A0A"), new Arcade.Host() {
						public void playingChanged(boolean p) {
						}

						public void fullscreenChanged(boolean f) {
						}

						public void openSettings() {
						}
					});
					StackPane root = new StackPane(arcade);
					Scene scene = new Scene(root, 1000, 600);
					scene.getStylesheets().add(LayoutDump.class.getResource("/net/veloclient/launcher/launcher.css").toExternalForm());
					WorldGame world = (WorldGame) field(arcade, "world");
					world.newWorld(7);
					if (what.equals("menu")) {
						call(arcade, "toggleMenu", new Class<?>[0]);
					} else if (what.equals("inventory")) {
						world.tourSetup("world");
						call(arcade, "toggleInventory", new Class<?>[0]);
					} else if (what.equals("trade")) {
						world.give(Items.IRON, 9);
						world.give(Items.COAL, 6);
						world.shop = world.trades();
						world.shopTitle = "MAP TRADER";
						world.shopQuote = "\"Maps to the old places, friend. They don't come cheap.\"";
						arcade.openTrade();
					} else {
						javafx.scene.layout.HBox hud = (javafx.scene.layout.HBox) field(arcade, "hudButtons");
						hud.setOpacity(1);
					}
					// the pop animation: show the card at rest
					root.applyCss();
					root.layout();
					for (String name : new String[] {"menuCard", "inventoryCard", "tradeFit"}) {
						Object o = field(arcade, name);
						if (o instanceof javafx.scene.Group g) {
							o = g.getChildren().get(0);
						}
						if (o instanceof Node n) {
							n.setOpacity(1);
							n.setScaleX(1);
							n.setScaleY(1);
						}
					}
					root.applyCss();
					root.layout();
					root.layout();
					out.println("== " + what);
					walk(arcade, 0);
				}
			} catch (Throwable t) {
				t.printStackTrace(out);
			}
			done.countDown();
		});
		done.await();
		System.exit(0);
	}
}
