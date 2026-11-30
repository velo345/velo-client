import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.veloclient.launcher.data.*;
import net.veloclient.launcher.instance.Instance;

/** The Java launcher's own classes reading and re-writing a file: the reference for velo-core's output. */
public class Normalize {
	public static void main(String[] args) throws Exception {
		Gson gson = new GsonBuilder().setPrettyPrinting().create();
		Type type = switch (args[0]) {
			case "instance" -> Instance.class;
			case "settings" -> LauncherSettings.Data.class;
			case "quicklaunch" -> new TypeToken<List<QuickLaunchStore.Entry>>() { }.getType();
			case "servers" -> new TypeToken<List<SavedServer>>() { }.getType();
			case "playtime" -> PlayTimeStore.Data.class;
			default -> throw new IllegalArgumentException(args[0]);
		};
		Object value = gson.fromJson(Files.readString(Path.of(args[1])), type);
		if (value instanceof LauncherSettings.Data d) {
			// the fix-ups LauncherSettings.get() applies after reading
			if (d.memoryMode == null) {
				d.memoryMode = LauncherSettings.MemoryMode.AUTO;
			}
			if (d.gc == null) {
				d.gc = LauncherSettings.GcMode.AUTO;
			}
		}
		System.out.write(gson.toJson(value, type).getBytes(java.nio.charset.StandardCharsets.UTF_8));
		System.out.flush();
	}
}
