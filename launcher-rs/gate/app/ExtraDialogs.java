import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import javafx.stage.Stage;
import net.veloclient.launcher.data.ServerProfiles;
import net.veloclient.launcher.doctor.Diagnosis;
import net.veloclient.launcher.instance.Instance;
import net.veloclient.launcher.launch.SystemHealth;
import net.veloclient.launcher.ui.*;
import java.nio.file.Path;
import java.util.List;

/** Dialogs the tour never opens, with made-up content (the gate script action `dlg:<name>`); gate_dialogs.rs in velo-app opens the same. */
public final class ExtraDialogs {
	static void open(String name, Stage stage) {
		Instance demo = new Instance("tour-demo", "AsteriaSMP", "26.2", null, 0);
		switch (name) {
			case "doctor" -> {
				Diagnosis.Fix fix = new Diagnosis.Fix("Update Sodium", "Replaces it with the build made for 26.2",
						List.of(new Diagnosis.Action.Remove(Path.of("/tmp/mods/sodium-0.5.jar"), "Sodium")));
				Diagnosis.Issue crash = new Diagnosis.Issue("sodium-old", Diagnosis.Severity.CRASH, "Sodium is too old for this version",
						"Sodium 0.5 can't run on Minecraft 26.2 and stops the game while it loads.", List.of(fix), List.of());
				Diagnosis.Issue tip = new Diagnosis.Issue("ram", Diagnosis.Severity.TIP, "The game could use more memory",
						"It has 2 GB and 6 GB are free.", List.of(), List.of());
				DoctorDialog.confirmLaunch(stage, demo, new Diagnosis(List.of(crash, tip), "sig-1", "Sodium crash", false));
			}
			case "error" -> ErrorDialog.show(stage, "Couldn't start the game", "Minecraft stopped right after starting. The log below may say why.",
					"java.lang.IllegalStateException: demo\n\tat net.minecraft.client.Main.main(Main.java:210)\n\tat net.fabricmc.loader.impl.game.minecraft.MinecraftGameProvider.launch(Unknown Source)",
					Path.of(System.getProperty("user.home")));
			case "syscheck-launch" -> SystemCheckDialog.confirmLaunch(stage, List.of(
					new SystemHealth.Finding(SystemHealth.Level.WARN, "Low free memory", "Only 1.4 GB of 16 GB is free, the game wants 4 GB."),
					new SystemHealth.Finding(SystemHealth.Level.WARN, "No swap file", "Without one, a full memory freezes the PC instead of slowing it down.")));
			case "syscheck-all" -> SystemCheckDialog.showAll(stage, List.of(
					new SystemHealth.Finding(SystemHealth.Level.OK, "Memory", "9.2 GB free of 16 GB."),
					new SystemHealth.Finding(SystemHealth.Level.INFO, "Other clients", "Lunar Client is running."),
					new SystemHealth.Finding(SystemHealth.Level.WARN, "Disk space", "Only 2 GB are left on this drive.")));
			case "repair" -> RepairDialog.show(stage);
			case "join" -> ProfileCodeDialog.showJoin(stage, c -> {
			});
			case "report" -> ReportDialog.show(stage, "069a79f444e94726a5befca90e38aaf5", "Notch", "friend chat");
			case "reportq" -> {
				JsonObject q = new JsonObject();
				q.addProperty("id", "r-1");
				q.addProperty("title", "Crash when opening the Locker");
				JsonArray thread = new JsonArray();
				JsonObject m1 = new JsonObject();
				m1.addProperty("from", "you");
				m1.addProperty("text", "The game crashes when I open the Locker.");
				m1.addProperty("at", System.currentTimeMillis() - 7_200_000L);
				JsonObject m2 = new JsonObject();
				m2.addProperty("from", "team");
				m2.addProperty("text", "Thanks! Which Minecraft version and which mods were you using?");
				m2.addProperty("at", System.currentTimeMillis() - 3_600_000L);
				thread.add(m1);
				thread.add(m2);
				q.add("thread", thread);
				q.addProperty("unread", true);
				ReportQuestionsDialog.show(stage, q);
			}
			case "rules" -> {
				ServerProfiles.Profile profile = new ServerProfiles.Profile("demo", "Hypixel", List.of("mc.hypixel.net"),
						List.of(new ServerProfiles.Rule("id", "sodium", "Sodium")), List.of(new ServerProfiles.Rule("id", "xray", "X-Ray")), null);
				ServerRulesDialog.confirm(stage, new ServerProfiles.Check(profile,
						List.of(new ServerProfiles.Hit(Path.of("/tmp/mods/xray.jar"), "X-Ray Ultimate", "X-Ray")),
						List.of(new ServerProfiles.Rule("id", "sodium", "Sodium"))));
			}
			default -> System.err.println("gate script: no dialog " + name);
		}
	}
}
