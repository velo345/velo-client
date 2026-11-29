package net.veloclient.launcher.ui;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import net.veloclient.launcher.LauncherLog;
import net.veloclient.launcher.social.LauncherSocial;
import net.veloclient.launcher.social.NewsApi;

import java.util.HashSet;
import java.util.Set;

/**
 * The Velo team's questions about the player's bug reports (asked from the staff panel or the tracker): checked a little
 * after the start and then every few minutes while signed in. A new question opens this dialog (only while the launcher
 * window is in use - never on top of a running game); the answer goes back to the report.
 */
public final class ReportQuestionsDialog {

	/** Shown this session: report id + message count. */
	private static final Set<String> SHOWN = new HashSet<>();
	private static boolean open;

	private ReportQuestionsDialog() {
	}

	public static void watch(Stage stage) {
		Thread t = new Thread(() -> {
			try {
				Thread.sleep(12_000);
				while (true) {
					if (LauncherSocial.sessionToken() != null) {
						try {
							JsonArray list = NewsApi.reportQuestions();
							JsonObject unread = null;
							for (JsonElement e : list) {
								JsonObject q = e.getAsJsonObject();
								if (q.get("unread").getAsBoolean() && !SHOWN.contains(key(q))) {
									unread = q;
									break;
								}
							}
							if (unread != null) {
								JsonObject question = unread;
								Platform.runLater(() -> {
									if (!open && stage.isShowing() && !stage.isIconified() && stage.isFocused()) {
										SHOWN.add(key(question));
										show(stage, question);
									}
								});
							}
						} catch (NewsApi.NewsError | RuntimeException e) {
							LauncherLog.info("Report questions: " + e.getMessage());
						}
					}
					Thread.sleep(3 * 60_000);
				}
			} catch (InterruptedException ignored) {
				// launcher closing
			}
		}, "velo-report-questions");
		t.setDaemon(true);
		t.start();
	}

	private static String key(JsonObject q) {
		return q.get("id").getAsString() + ":" + q.getAsJsonArray("thread").size();
	}

	public static void show(Stage owner, JsonObject question) {
		open = true;
		String id = question.get("id").getAsString();
		Thread.ofVirtual().start(() -> {
			try {
				NewsApi.markReportRead(id);
			} catch (NewsApi.NewsError ignored) {
				// shown again next start at worst
			}
		});
		Dialog<Void> dialog = new Dialog<>();
		dialog.initOwner(owner);
		dialog.setTitle("A question about your report");
		DialogStyling.apply(dialog);
		dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
		// an extra handler: DialogStyling's own onHidden removes the dimmed backdrop and must not be replaced
		dialog.addEventHandler(javafx.scene.control.DialogEvent.DIALOG_HIDDEN, e -> open = false);

		Label heading = new Label("The Velo team has a question");
		heading.getStyleClass().add("error-dialog-title");
		Label sub = new Label("About your report \"" + question.get("title").getAsString() + "\"");
		sub.getStyleClass().add("t-muted");
		sub.setWrapText(true);

		VBox thread = new VBox(8);
		ScrollPane scroll = new ScrollPane(thread);
		scroll.setFitToWidth(true);
		scroll.setPrefViewportHeight(220);
		scroll.getStyleClass().add("edge-to-edge");
		fill(thread, question.getAsJsonArray("thread"));
		Platform.runLater(() -> scroll.setVvalue(1.0));

		TextArea answer = new TextArea();
		answer.setPromptText("Your answer - every detail helps us fix it");
		answer.setWrapText(true);
		answer.setPrefRowCount(4);
		Label status = new Label("Your answer goes straight to the team working on it.");
		status.getStyleClass().add("settings-row-hint");
		status.setWrapText(true);
		Button send = new Button("Send answer");
		send.getStyleClass().add("primary-button");
		send.disableProperty().bind(answer.textProperty().isEmpty());
		Region spacer = new Region();
		HBox.setHgrow(spacer, Priority.ALWAYS);
		HBox.setHgrow(status, Priority.ALWAYS);
		HBox actions = new HBox(8, status, spacer, send);
		actions.setAlignment(Pos.CENTER_LEFT);
		send.setOnAction(e -> {
			String text = answer.getText().strip();
			if (text.isEmpty()) {
				return;
			}
			send.setDisable(true);
			status.setText("Sending...");
			Thread.ofVirtual().start(() -> {
				try {
					JsonArray list = NewsApi.replyToReport(id, text);
					JsonArray updated = null;
					for (JsonElement el : list) {
						if (el.getAsJsonObject().get("id").getAsString().equals(id)) {
							updated = el.getAsJsonObject().getAsJsonArray("thread");
						}
					}
					JsonArray thr = updated;
					Platform.runLater(() -> {
						answer.clear();
						status.setText("Sent - thanks! The team sees it right away.");
						if (thr != null) {
							fill(thread, thr);
							Platform.runLater(() -> scroll.setVvalue(1.0));
						}
						send.disableProperty().bind(answer.textProperty().isEmpty());
					});
				} catch (NewsApi.NewsError ex) {
					Platform.runLater(() -> {
						status.setText("Couldn't send it: " + ex.getMessage());
						send.disableProperty().bind(answer.textProperty().isEmpty());
					});
				}
			});
		});

		VBox root = new VBox(12, heading, sub, scroll, answer, actions);
		root.setPrefWidth(500);
		dialog.getDialogPane().setContent(root);
		dialog.show();
	}

	private static void fill(VBox thread, JsonArray messages) {
		thread.getChildren().clear();
		for (JsonElement e : messages) {
			JsonObject m = e.getAsJsonObject();
			boolean team = "team".equals(m.get("from").getAsString());
			String name = m.has("name") ? m.get("name").getAsString() : "";
			Label who = new Label(team ? (name.isBlank() ? "Velo team" : name + " · Velo team") : "You");
			who.getStyleClass().add("t-muted");
			who.setStyle("-fx-font-size: 11px;");
			Label text = new Label(m.get("text").getAsString());
			text.setWrapText(true);
			VBox bubble = new VBox(3, who, text);
			bubble.setMaxWidth(380);
			bubble.setStyle("-fx-padding: 8 11; -fx-background-radius: 10; -fx-background-color: "
					+ (team ? "rgba(255,255,255,0.07)" : "rgba(229,72,77,0.28)") + ";");
			HBox row = new HBox(bubble);
			row.setAlignment(team ? Pos.CENTER_LEFT : Pos.CENTER_RIGHT);
			thread.getChildren().add(row);
		}
	}
}
