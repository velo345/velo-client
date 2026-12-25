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
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;
import javafx.stage.Window;
import net.veloclient.launcher.data.VeloPaths;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;

/**
 * "Velo or vanilla menus": whether the game shows Velo's own screens (title, pause, server list, worlds, dialogs...)
 * or Minecraft's. Asked in the first setup and once for players who had Velo before (2026-11-28). Saved in
 * {@code config/velo-screens.json}, which the game reads (gui/VeloScreens) - same keys.
 */
public final class ScreenStyleChoice {

	private static final String[] KEYS = {"advancements", "controls", "statistics", "resourcePacks", "title", "pause", "servers", "worlds", "dialogs"};

	private ScreenStyleChoice() {
	}

	private static Path file() {
		return VeloPaths.config().resolve("velo-screens.json");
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

	/** True once the player picked (or the question was answered for them). */
	public static boolean chosen() {
		JsonObject o = read();
		return o.has("chosen") && o.get("chosen").getAsBoolean();
	}

	/** Every screen Velo (true) or vanilla (false); marks the question answered. */
	public static void save(boolean velo) {
		JsonObject o = read();
		for (String key : KEYS) {
			o.addProperty(key, velo);
		}
		o.addProperty("chosen", true);
		try {
			Files.createDirectories(file().getParent());
			Path tmp = file().resolveSibling("velo-screens.json.tmp");
			Files.writeString(tmp, new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(o), StandardCharsets.UTF_8);
			Files.move(tmp, file(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
		} catch (Exception e) {
			net.veloclient.launcher.LauncherLog.info("Couldn't save the menu style: " + e.getMessage());
		}
	}

	private static void markChosen() {
		JsonObject o = read();
		o.addProperty("chosen", true);
		try {
			Files.createDirectories(file().getParent());
			Files.writeString(file(), new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(o), StandardCharsets.UTF_8);
		} catch (Exception ignored) {
			// asked again next start
		}
	}

	/** The two picture cards; {@code onPick} gets the choice (already saved). */
	public static Node cards(Consumer<Boolean> onPick) {
		boolean current = !read().has("servers") || read().get("servers").getAsBoolean();
		HBox row = new HBox(14);
		Node velo = card(true, "Velo menus", "Glass cards, partner servers, favourites", current);
		Node vanilla = card(false, "Minecraft menus", "The screens you know from vanilla", !current);
		Runnable[] refresh = new Runnable[1];
		velo.setOnMouseClicked(e -> {
			save(true);
			onPick.accept(true);
			refresh[0].run();
		});
		vanilla.setOnMouseClicked(e -> {
			save(false);
			onPick.accept(false);
			refresh[0].run();
		});
		refresh[0] = () -> {
			boolean v = read().get("servers").getAsBoolean();
			mark(velo, v);
			mark(vanilla, !v);
		};
		row.getChildren().addAll(velo, vanilla);
		return row;
	}

	private static Node card(boolean velo, String title, String text, boolean selected) {
		ImageView picture = new ImageView(UiImages.resource("/net/veloclient/launcher/images/screens-" + (velo ? "velo" : "vanilla") + ".jpg", 280, 151));
		picture.setFitWidth(280);
		picture.setFitHeight(151);
		Rectangle clip = new Rectangle(280, 151);
		clip.setArcWidth(16);
		clip.setArcHeight(16);
		picture.setClip(clip);
		Label name = new Label(title);
		name.getStyleClass().add("t-strong");
		Label sub = new Label(text);
		sub.getStyleClass().add("t-muted");
		sub.setWrapText(true);
		VBox box = new VBox(8, picture, name, sub);
		box.setPadding(new Insets(10));
		box.setMaxWidth(300);
		box.setStyle("-fx-cursor: hand;");
		mark(box, selected);
		return box;
	}

	private static void mark(Node card, boolean selected) {
		card.setStyle("-fx-cursor: hand; -fx-background-radius: 14; -fx-border-radius: 14; -fx-border-width: 2; "
				+ "-fx-background-color: rgba(255,255,255," + (selected ? "0.07" : "0.03") + "); -fx-border-color: "
				+ (selected ? "-velo-accent" : "rgba(255,255,255,0.08)") + ";");
	}

	/** Once, for players who had Velo before the question existed. Closing it keeps Velo's menus. */
	public static void askOnce(Window owner) {
		askOnce(owner, () -> {
		});
	}

	/** {@link #askOnce(Window)}, then {@code then} once it is closed (or right away when there is nothing to ask) - for the next one-time question, so two dialogs never stack. */
	public static void askOnce(Window owner, Runnable then) {
		if (chosen()) {
			then.run();
			return;
		}
		Dialog<Void> dialog = new Dialog<>();
		dialog.initOwner(owner);
		dialog.setTitle("Your Minecraft menus");
		DialogStyling.apply(dialog);
		dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
		Label heading = new Label("New: Velo menus everywhere");
		heading.getStyleClass().add("error-dialog-title");
		Label sub = new Label("The server list, world selection and every screen around them now come in Velo's look. "
				+ "Prefer Minecraft's own? Pick it here - you can switch any time in the game (R-Shift > Settings > Velo screens).");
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
		// an extra handler: DialogStyling's own onHidden removes the dimmed backdrop and must not be replaced (2026-11-28:
		// replacing it left the launcher dark and unclickable after this dialog)
		dialog.addEventHandler(javafx.scene.control.DialogEvent.DIALOG_HIDDEN, e -> {
			if (!chosen()) {
				markChosen();   // closed without picking: everything stays as it was
			}
			then.run();
		});
		dialog.show();
	}
}
