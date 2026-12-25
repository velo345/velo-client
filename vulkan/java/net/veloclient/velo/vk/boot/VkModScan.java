package net.veloclient.velo.vk.boot;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.io.Writer;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Stream;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.ModOrigin;

/**
 * Whether an installed mod needs OpenGL. The window has no OpenGL context under Vulkan, so a mod's first direct GL call
 * ends the whole Java process: every mod that isn't known to be fine has its classes searched for such calls (once per
 * jar, remembered). Plain Java: it runs before Minecraft does.
 */
public final class VkModScan {

	/** Replace or need the OpenGL renderer, or fetch their code at run time where a search can't see it. */
	static final Set<String> OPENGL_ONLY = Set.of("iris", "oculus", "vulkanmod", "canvas", "distanthorizons", "voxy", "nvidium",
			"flashback", "replaymod", "rrls", "exordium", "oneconfig");

	/** Have GL calls that Velo's renderer replaces or that never run under it - each one checked on it. */
	static final Set<String> CHECKED = Set.of("velo-client", "minecraft", "java", "sodium", "immediatelyfast", "trender");

	/**
	 * Blaze3D's state setters: pipelines carry that state here, and {@code GlStateSettersMixin} stops them before OpenGL for
	 * every caller, so a mod that only calls these can stay (MaLiLib, Shulker Box Tooltip, No Chat Reports).
	 */
	static final Set<String> HARMLESS = Set.of("_enableBlend", "_disableBlend", "_blendFuncSeparate", "_enableDepthTest",
			"_disableDepthTest", "_depthFunc", "_depthMask", "_enableCull", "_disableCull", "_enablePolygonOffset",
			"_disablePolygonOffset", "_polygonOffset", "_disableScissorTest", "_glBindFramebuffer");

	/** Calls a mod makes only after checking the device really is OpenGL's, as class#method. Read in the mod's code. */
	static final Set<String> GUARDED = Set.of("main/walksy/lib/core/mixin/core/render/toast/PresentMixin#_glBlitFrameBuffer");

	/** Part of the cache keys: results remembered under older rules are searched again. */
	private static final String RULES = "2:";

	private VkModScan() {
	}

	/** A mod that keeps this start on OpenGL. */
	public record Blocker(String id, String why) {
	}

	/** The mod that keeps this start on OpenGL, or null. */
	public static Blocker blocker(Path cacheFile) {
		FabricLoader loader = FabricLoader.getInstance();
		for (ModContainer mod : loader.getAllMods()) {
			String id = mod.getMetadata().getId();
			if (OPENGL_ONLY.contains(id)) {
				return new Blocker(id, name(mod) + " is installed (needs OpenGL)");
			}
		}
		if (EssentialSupport.IDS.stream().anyMatch(loader::isModLoaded)) {
			String version = loader.getModContainer("velo-client").map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse("");
			String why = EssentialSupport.blocker(loader.getGameDir(), version);
			if (why != null) {
				return new Blocker("essential", "Essential " + why);
			}
		}
		String sodium = loader.getModContainer("sodium").map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse(null);
		if (sodium != null && !sodiumChecked(sodium)) {
			return new Blocker("sodium", "Sodium " + sodium + " hasn't been checked with Velo's Vulkan (0.8.14 or a later 0.8 is needed)");
		}
		Properties cache = new Properties();
		try (Reader in = Files.newBufferedReader(cacheFile, StandardCharsets.UTF_8)) {
			cache.load(in);
		} catch (IOException | IllegalArgumentException ignored) {
		}
		boolean changed = false;
		Blocker found = null;
		for (ModContainer mod : loader.getAllMods()) {
			String id = mod.getMetadata().getId();
			// libraries only call GL when a mod calls them, and that mod is searched; kotlin is large and draws nothing
			// Essential and what it ships inside itself were judged above, by version
			if (CHECKED.contains(id) || id.startsWith("org_lwjgl") || id.startsWith("org_jetbrains") || id.equals("fabric-language-kotlin")
					|| EssentialSupport.on() && EssentialSupport.IDS.contains(outermost(mod).getMetadata().getId())) {
				continue;
			}
			String key = key(mod);
			String hit = cache.getProperty(key);
			if (hit == null) {
				hit = search(mod);
				cache.setProperty(key, hit);
				changed = true;
			}
			if (!hit.isEmpty()) {
				found = new Blocker(id, name(mod) + " calls OpenGL directly (" + hit + ")");
				break;
			}
		}
		if (changed) {
			try {
				Files.createDirectories(cacheFile.getParent());
				try (Writer out = Files.newBufferedWriter(cacheFile, StandardCharsets.UTF_8)) {
					cache.store(out, null);
				}
			} catch (IOException ignored) {
			}
		}
		return found;
	}

	/** 1.21.11's Sodium line is 0.8; the renderer drives its terrain through internals checked from 0.8.14 on. */
	static boolean sodiumChecked(String version) {
		java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(?:mc[\\d.]+-)?0\\.8\\.(\\d+)").matcher(version);
		return m.find() && Integer.parseInt(m.group(1)) >= 14;
	}

	private static String name(ModContainer mod) {
		return mod.getMetadata().getName() + " [" + mod.getMetadata().getId() + "]";
	}

	/** The mod whose jar this one came inside, or itself. */
	private static ModContainer outermost(ModContainer mod) {
		ModContainer outer = mod;
		for (int i = 0; i < 8 && outer.getOrigin().getKind() == ModOrigin.Kind.NESTED; i++) {
			Optional<ModContainer> parent = outer.getContainingMod();
			if (parent.isEmpty()) {
				break;
			}
			outer = parent.get();
		}
		return outer;
	}

	/** Changes when the jar the mod came in does. */
	private static String key(ModContainer mod) {
		ModContainer outer = outermost(mod);
		StringBuilder key = new StringBuilder(RULES).append(mod.getMetadata().getId()).append('@').append(mod.getMetadata().getVersion().getFriendlyString());
		if (outer.getOrigin().getKind() == ModOrigin.Kind.PATH) {
			for (Path jar : outer.getOrigin().getPaths()) {
				try {
					key.append('@').append(Files.size(jar)).append('@').append(Files.getLastModifiedTime(jar).toMillis());
				} catch (IOException e) {
					key.append("@?");
				}
			}
		}
		return key.toString();
	}

	/** The first GL call in the mod's classes, or "". */
	private static String search(ModContainer mod) {
		for (Path root : mod.getRootPaths()) {
			try (Stream<Path> files = Files.walk(root)) {
				List<Path> classes = new ArrayList<>();
				files.filter(f -> f.toString().endsWith(".class")).forEach(classes::add);
				for (Path file : classes) {
					String call = glCall(Files.readAllBytes(file));
					if (call != null) {
						return call;
					}
				}
			} catch (IOException | RuntimeException e) {
				return "couldn't be checked: " + e.getClass().getSimpleName();
			}
		}
		return "";
	}

	/** The first method this class file calls that talks to OpenGL, or null. Reads the constant pool only. */
	static String glCall(byte[] bytes) {
		// ISO-8859-1 maps bytes to chars one to one: a cheap way to skip the classes that can't hold such a call
		String raw = new String(bytes, StandardCharsets.ISO_8859_1);
		if (!raw.contains("lwjgl/opengl/") && !raw.contains("blaze3d/opengl/GlStateManager") && !raw.contains("nanovg/NanoVGGL")) {
			return null;
		}
		try (InputStream stream = new ByteArrayInputStream(bytes); DataInputStream in = new DataInputStream(stream)) {
			if (in.readInt() != 0xCAFEBABE) {
				return null;
			}
			in.readInt();
			int count = in.readUnsignedShort();
			String[] text = new String[count];
			int[] first = new int[count];
			int[] second = new int[count];
			int[] tags = new int[count];
			for (int i = 1; i < count; i++) {
				int tag = in.readUnsignedByte();
				tags[i] = tag;
				switch (tag) {
					case 1 -> text[i] = in.readUTF();
					case 7, 8, 16, 19, 20 -> first[i] = in.readUnsignedShort();
					case 9, 10, 11, 12, 17, 18 -> {
						first[i] = in.readUnsignedShort();
						second[i] = in.readUnsignedShort();
					}
					case 3, 4 -> in.readInt();
					case 5, 6 -> {
						in.readLong();
						i++;
					}
					case 15 -> {
						in.readUnsignedByte();
						in.readUnsignedShort();
					}
					default -> throw new IOException("constant " + tag);
				}
			}
			in.readUnsignedShort(); // access flags
			String self = text[first[in.readUnsignedShort()]];
			for (int i = 1; i < count; i++) {
				if (tags[i] != 10 && tags[i] != 11) {
					continue;
				}
				String owner = text[first[first[i]]];
				String name = text[first[second[i]]];
				boolean lwjgl = owner.startsWith("org/lwjgl/opengl/") && (name.startsWith("gl") || name.endsWith("Capabilities"));
				boolean blaze = owner.equals("com/mojang/blaze3d/opengl/GlStateManager") && name.startsWith("_")
						&& !HARMLESS.contains(name) && !GUARDED.contains(self + "#" + name);
				if (lwjgl || blaze || owner.startsWith("org/lwjgl/nanovg/NanoVGGL")) {
					return owner.substring(owner.lastIndexOf('/') + 1) + "." + name;
				}
			}
			return null;
		} catch (IOException | RuntimeException e) {
			return "unreadable class that mentions OpenGL";
		}
	}
}
