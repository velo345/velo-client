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
		if (args[0].equals("wear")) {
			// as WearCatalog.read() then write(): slots keep their order, the other maps become HashMaps
			Class<?> state = Class.forName("net.veloclient.launcher.data.WearCatalog$State");
			Object s = gson.fromJson(Files.readString(Path.of(args[1])), state);
			Object[] values = new Object[4];
			var parts = state.getRecordComponents();
			for (int i = 0; i < 4; i++) {
				var get = parts[i].getAccessor();
				get.setAccessible(true);
				var map = (java.util.Map<?, ?>) get.invoke(s);
				values[i] = i == 0 ? new java.util.LinkedHashMap<>(map == null ? java.util.Map.of() : map) : map == null ? new java.util.HashMap<>() : new java.util.HashMap<>(map);
			}
			var make = state.getDeclaredConstructors()[0];
			make.setAccessible(true);
			System.out.write(gson.toJson(make.newInstance(values), state).getBytes(java.nio.charset.StandardCharsets.UTF_8));
			System.out.flush();
			return;
		}
		Type type = switch (args[0]) {
			case "instance" -> Instance.class;
			case "settings" -> LauncherSettings.Data.class;
			case "quicklaunch" -> new TypeToken<List<QuickLaunchStore.Entry>>() { }.getType();
			case "servers" -> new TypeToken<List<SavedServer>>() { }.getType();
			case "playtime" -> PlayTimeStore.Data.class;
			case "assets" -> new TypeToken<List<InstalledAsset>>() { }.getType();
			case "modpack" -> AppliedModpack.class;
			case "datapacks" -> new TypeToken<List<DatapackAsset>>() { }.getType();
			case "theme" -> Class.forName("net.veloclient.launcher.theme.ThemeStore$Persisted");
			case "customthemes" -> Class.forName("net.veloclient.launcher.theme.LauncherCustomThemeStore$Data");
			case "interface" -> InterfacePrefs.Data.class;
			case "skins" -> Class.forName("net.veloclient.launcher.data.SkinLibrary$Data");
			case "profile" -> ProfileData.class;
			case "cape" -> Class.forName("net.veloclient.launcher.data.CapeLibrary$EquipState");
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
