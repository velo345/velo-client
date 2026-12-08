package net.veloclient.velo.vk.boot;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.Mixins;

/**
 * Essential on Velo's Vulkan renderer. Its OpenGL calls are stood in for ({@link EssentialPatch}), which only fits the
 * exact build that was read: Essential updates itself, so anything else keeps the game on OpenGL. Plain Java: it runs
 * before Minecraft does.
 */
public final class EssentialSupport {

	static final Set<String> IDS = Set.of("essential", "essential-container", "essential-loader");

	/** The build the stand-ins were written against: its own version and the two libraries that draw. */
	private static final String VERSION = "1.5.1";
	private static final String[] LIBRARIES = {"META-INF/jars/universalcraft-1.21.11-fabric-536.jar", "META-INF/jars/elementa-787.jar"};

	private static boolean on;
	private static boolean added;

	private EssentialSupport() {
	}

	/** Whether this start runs Essential on Vulkan, so its classes are to be patched. */
	public static boolean on() {
		return on;
	}

	/**
	 * Essential puts its jar on the class path after mixins were set up, so its patches are a config of their own, added
	 * when the window is made - before anything of it draws. Mixin only looks at new configs while it believes it hasn't
	 * changed a class yet, hence the counter.
	 */
	public static void addPatches() {
		if (!on || added) {
			return;
		}
		added = true;
		try {
			java.lang.reflect.Field field = MixinEnvironment.class.getDeclaredField("transformer");
			field.setAccessible(true);
			Object transformer = field.get(null);
			java.lang.reflect.Field processorField = transformer.getClass().getDeclaredField("processor");
			processorField.setAccessible(true);
			Object processor = processorField.get(transformer);
			java.lang.reflect.Field count = processor.getClass().getDeclaredField("transformedCount");
			count.setAccessible(true);
			Mixins.addConfiguration("velo-vulkan-essential.mixins.json");
			count.setInt(processor, 0);
		} catch (ReflectiveOperationException | RuntimeException e) {
			// without the patches Essential's first draw ends the game: say so, and stay on OpenGL from the next start on
			LoggerFactory.getLogger("velo-vulkan").error("Couldn't add the Essential patches", e);
			throw new IllegalStateException("Velo's Vulkan can't run Essential here", e);
		}
	}

	/** Not for releases yet: its wardrobe, cosmetics and screenshot browser need a signed-in check. */
	private static boolean offered(String veloVersion) {
		String asked = System.getProperty("velo.essentialVulkan");
		return asked != null ? Boolean.parseBoolean(asked) : veloVersion.contains("-dev");
	}

	/** Why Essential keeps this start on OpenGL, or null if it can run on Vulkan. */
	static String blocker(Path gameDir, String veloVersion) {
		if (!offered(veloVersion)) {
			return "needs OpenGL";
		}
		Path folder = gameDir.resolve("essential");
		Path jar = folder.resolve("Essential (fabric_1.21.11).jar");
		if (!Files.isRegularFile(jar)) {
			return "isn't downloaded yet";
		}
		Properties loader = new Properties();
		try (Reader in = Files.newBufferedReader(folder.resolve("essential-loader.properties"), StandardCharsets.UTF_8)) {
			loader.load(in);
		} catch (IOException | IllegalArgumentException ignored) {
		}
		if ("true".equals(loader.getProperty("pendingUpdateResolution"))) {
			return "is about to update itself";
		}
		try (ZipFile zip = new ZipFile(jar.toFile())) {
			ZipEntry meta = zip.getEntry("fabric.mod.json");
			if (meta == null || !Pattern.compile("\"version\"\\s*:\\s*\"" + Pattern.quote(VERSION) + "\"")
					.matcher(new String(zip.getInputStream(meta).readAllBytes(), StandardCharsets.UTF_8)).find()) {
				return "is a version that hasn't been checked with Velo's Vulkan (" + VERSION + " has)";
			}
			for (String library : LIBRARIES) {
				if (zip.getEntry(library) == null) {
					return "has libraries that haven't been checked with Velo's Vulkan";
				}
			}
		} catch (IOException e) {
			return "couldn't be checked";
		}
		on = true;
		// otherwise it opens a second OpenGL window to load screenshots on another thread
		System.setProperty("essential.async_texture_loading", "false");
		return null;
	}
}
