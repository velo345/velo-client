package net.veloclient.launcher.ui;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import net.veloclient.launcher.data.VeloPaths;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;

/**
 * Glass or Classic for Velo's in-game menus (R-Shift, Edit HUD, module settings, every Velo window), 2026-12-03. Asked in
 * the first setup and once for players who had Velo before. Saved in {@code config/menu-theme.json}
 * ({@code {"theme": "glass" | "classic", "chosen": true}}), which the game reads live (gui/glass/MenuTheme). No file = Glass.
 * Same file and wording as the Rust launcher's screens/menu_theme.rs.
 */
public final class MenuThemeChoice {

	private static final double CARD_W = 280;
	private static final double STAGE_H = 156;

	private MenuThemeChoice() {
	}

	private static Path file() {
		return VeloPaths.config().resolve("menu-theme.json");
	}

	private static JsonObject read() {
		try {
			if (Files.exists(file())) {
				return JsonParser.parseString(Files.readString(file(), StandardCharsets.UTF_8)).getAsJsonObject();
			}
		} catch (Exception ignored) {
			// asked again
		}
		return new JsonObject();
	}

	/** True once the player picked (or closed the question). */
	public static boolean chosen() {
		JsonObject o = read();
		return o.has("chosen") && o.get("chosen").getAsBoolean();
	}

	/** The saved look: true = Classic. Glass when nothing is saved. */
	public static boolean classic() {
		JsonObject o = read();
		return o.has("theme") && "classic".equalsIgnoreCase(o.get("theme").getAsString().trim());
	}

	/** Saves the look and marks the question answered. */
	public static void save(boolean classic) {
		JsonObject o = read();
		o.addProperty("theme", classic ? "classic" : "glass");
		o.addProperty("chosen", true);
		try {
			Files.createDirectories(file().getParent());
			Path tmp = file().resolveSibling("menu-theme.json.tmp");
			Files.writeString(tmp, o.toString(), StandardCharsets.UTF_8);
			Files.move(tmp, file(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
		} catch (Exception e) {
			net.veloclient.launcher.LauncherLog.info("Couldn't save the menu look: " + e.getMessage());
		}
	}

	/** The two picture cards; {@code onPick} gets the choice (already saved, true = Classic). */
	public static Node cards(Consumer<Boolean> onPick) {
		boolean current = classic();
		Node glass = card(false, "Glass", "Frosted glass over your game, white accents", !current);
		Node solid = card(true, "Classic", "Solid dark panels and red accents, like before", current);
		Runnable refresh = () -> {
			boolean now = classic();
			mark(glass, !now);
			mark(solid, now);
		};
		glass.setOnMouseClicked(e -> {
			save(false);
			onPick.accept(false);
			refresh.run();
		});
		solid.setOnMouseClicked(e -> {
			save(true);
			onPick.accept(true);
			refresh.run();
		});
		return new HBox(14, glass, solid);
	}

	/** One choice: the menu alone (a real in-game render, cut out) floating on a quiet stage, its name and one line. */
	private static Node card(boolean classic, String title, String text, boolean selected) {
		ImageView picture = new ImageView(UiImages.resource("/net/veloclient/launcher/images/menu-" + (classic ? "classic" : "glass") + ".png",
				CARD_W - 28, STAGE_H - 24));
		picture.setFitWidth(CARD_W - 28);
		picture.setFitHeight(STAGE_H - 24);
		picture.setPreserveRatio(true);
		picture.setSmooth(true);
		StackPane stage = new StackPane(picture);
		stage.setAlignment(Pos.CENTER);
		stage.setMinSize(CARD_W, STAGE_H);
		stage.setPrefSize(CARD_W, STAGE_H);
		stage.setMaxSize(CARD_W, STAGE_H);
		// a soft spotlight behind the menu, so the glass reads as glass and the solid one as solid
		stage.setStyle("-fx-background-radius: 12; -fx-background-color: radial-gradient(center 50% 45%, radius 70%, rgba(255,255,255,0.10) 0%, "
				+ "transparent 100%), linear-gradient(to bottom, rgba(0,0,0,0.22), rgba(0,0,0,0.34));");
		Label name = new Label(title);
		name.getStyleClass().add("t-strong");
		Label sub = new Label(text);
		sub.getStyleClass().add("t-muted");
		sub.setWrapText(true);
		VBox box = new VBox(8, stage, name, sub);
		box.setPadding(new Insets(10));
		box.setMaxWidth(CARD_W + 20);
		mark(box, selected);
		return box;
	}

	private static void mark(Node card, boolean selected) {
		card.setStyle("-fx-cursor: hand; -fx-background-radius: 14; -fx-border-radius: 14; -fx-border-width: 2; "
				+ "-fx-background-color: rgba(255,255,255," + (selected ? "0.07" : "0.03") + "); -fx-border-color: "
				+ (selected ? "-velo-accent" : "rgba(255,255,255,0.08)") + ";");
	}

	/** Once, for players who had Velo before the choice existed. Closing it keeps Glass (marked as answered). */
	public static void askOnce(Window owner) {
		if (chosen()) {
			return;
		}
		Dialog<Void> dialog = new Dialog<>();
		dialog.initOwner(owner);
		dialog.setTitle("Your menu look");
		DialogStyling.apply(dialog);
		dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
		Label heading = new Label("Pick your menu look");
		heading.getStyleClass().add("error-dialog-title");
		Label sub = new Label("Velo's in-game menus (R-Shift, Edit HUD, module settings) now come in two looks. Same menus, same buttons - "
				+ "only the style changes. You can switch any time in the game: R-Shift > Settings > Menu look.");
		sub.getStyleClass().add("t-muted");
		sub.setWrapText(true);
		sub.setMaxWidth(600);
		Button done = new Button("Done");
		done.getStyleClass().add("primary-button");
		done.setOnAction(e -> dialog.close());
		HBox actions = new HBox(done);
		actions.setAlignment(Pos.CENTER_RIGHT);
		VBox root = new VBox(14, heading, sub, cards(v -> {
		}), actions);
		dialog.getDialogPane().setContent(root);
		// an extra handler, never setOnHidden: DialogStyling's own removes the dimmed backdrop
		dialog.addEventHandler(javafx.scene.control.DialogEvent.DIALOG_HIDDEN, e -> {
			if (!chosen()) {
				save(classic());   // closed without picking: Glass stays, the question is answered
			}
		});
		dialog.show();
	}
}
