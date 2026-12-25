import java.util.zip.ZipFile
plugins {
	// Applies the correct fabric-loom variant for the active node's
	// Minecraft version (Yarn-mapped pre-26.1, Mojang-mapped 26.1+).
	id("dev.kikugie.loom-back-compat")
	id("maven-publish")
}

// DO NOT set group here - loom-back-compat needs it set before its own
// plugin application resolves per-node dependencies.
group = property("mod.group") as String
// Dev build (./build-dev.sh or -PveloDev=true): unreleased features from src/dev ride inside the client jar, which is
// versioned "<version>-dev" so it can never be mistaken for a release. Production builds never see src/dev.
val veloDev = (findProperty("veloDev") as String?)?.toBoolean() == true
// Tester builds (CI passes -PtesterVersion=1.6.0.3 from the tag): the jar and the Fabric mod version carry the tester
// build, so 1.6.0.1 and 1.6.0.3 are told apart in the file name, the mod list, crash reports and the in-game Tester screen.
val testerVersion = (findProperty("testerVersion") as String?)?.takeIf { it.isNotBlank() }
version = "${testerVersion ?: property("mod.version")}${if (veloDev) "-dev" else ""}+${sc.current.version}"

base {
	archivesName.set(property("mod.id") as String)
}

// 26.1 requires Java 25; everything else this mod supports stays on 21.
val requiredJava: JavaVersion = if (sc.current.parsed >= "26.1") JavaVersion.VERSION_25 else JavaVersion.VERSION_21

repositories {
	// Add repositories to retrieve artifacts from in here.
	// You should only use this when depending on other mods because
	// Loom adds the essential maven repositories to download Minecraft and libraries from automatically.
	// See https://docs.gradle.org/current/userguide/declaring_repositories.html
	// for more information about repositories.
	exclusiveContent {
		forRepository { maven("https://api.modrinth.com/maven") { name = "Modrinth" } }
		filter { includeGroup("maven.modrinth") }
	}
	exclusiveContent {
		forRepository { maven("https://maven.maxhenkel.de/repository/public") { name = "Simple Voice Chat" } }
		filter { includeGroup("de.maxhenkel.voicechat") }
	}
}

loom {
	splitEnvironmentSourceSets()

	mods {
		create("velo-client") {
			sourceSet(sourceSets["main"])
			sourceSet(sourceSets["client"])
		}
	}
}

fabricApi {
	configureDataGeneration()
}

// "Velo Client Addons" - the optional second mod holding the experimental singleplayer/minigame
// modules (src/addon). Compiled against the core mod's own classes + the same Minecraft/Fabric
// classpath, but packaged into its own jar (velo-addons-<version>.jar) with its own
// fabric.mod.json, so players only get those modules if they install that jar too. Stonecutter
// transforms src/addon per version exactly like src/main and src/client.
// The Addons are Velo+ only: their source lives in the private repo velo345/velo-client-plus, checked
// out as the git submodule src/addon. Without access to it (a public clone, CI) src/addon is empty and
// the Addons simply aren't built - everything else is unaffected.
val hasAddons = rootProject.file("src/addon/resources/fabric.mod.json").exists()

val addon: SourceSet = sourceSets.create("addon") {
	compileClasspath += sourceSets["main"].output + sourceSets["client"].output + sourceSets["client"].compileClasspath
	runtimeClasspath += sourceSets["main"].output + sourceSets["client"].output + sourceSets["client"].runtimeClasspath
}

// src/dev: features still being built (see veloDev above). Always compiled, so it can't rot, but only packed into the
// client jar of a dev build.
val dev: SourceSet = sourceSets.create("dev") {
	compileClasspath += sourceSets["main"].output + sourceSets["client"].output + sourceSets["client"].compileClasspath
	runtimeClasspath += sourceSets["main"].output + sourceSets["client"].output + sourceSets["client"].runtimeClasspath
}
// Velo's own Vulkan renderer: vulkan/java for 1.21.11, vulkan/java261 for 26.1 (26.1's pluggable GpuBackend), both in
// every build and on by default there; vulkan/shared is the part both use. Outside src/ on purpose: Stonecutter never rewrites it, and no other version
// compiles it.
val veloVulkan = sc.current.version == "1.21.11" || sc.current.version == "26.1"
val vulkanShips = veloVulkan
if (veloVulkan) {
	val vk261 = sc.current.version == "26.1"
	val vkSet = sourceSets["client"]
	vkSet.java.srcDir(rootProject.file("vulkan/shared"))
	vkSet.java.srcDir(rootProject.file(if (vk261) "vulkan/java261" else "vulkan/java"))
	vkSet.resources.srcDir(rootProject.file(if (vk261) "vulkan/resources261" else "vulkan/resources"))
	// exactly the LWJGL the game ships (3.3.3 on 1.21.11, 3.4.1 on 26.1)
	val lwjgl = if (vk261) "3.4.1" else "3.3.3"
	dependencies {
		for (module in listOf("lwjgl-vulkan", "lwjgl-shaderc", "lwjgl-vma")) {
			"clientImplementation"("org.lwjgl:$module:$lwjgl")
			if (vulkanShips) {
				"include"("org.lwjgl:$module:$lwjgl")
			}
		}
		for (module in listOf("lwjgl-shaderc", "lwjgl-vma")) {
			for (platform in listOf("natives-linux", "natives-windows")) {
				"clientRuntimeOnly"("org.lwjgl:$module:$lwjgl:$platform")
				if (vulkanShips) {
					"include"("org.lwjgl:$module:$lwjgl:$platform")
				}
			}
		}
	}
}
// Rewind Studio's own core (studio/: project, animation, texts, faces, sound mix): plain Java without a game type, outside
// src/ so that Stonecutter's renames leave it alone.
if (sc.current.parsed >= "1.21.11") {
	sourceSets["client"].java.srcDir(rootProject.file("studio/java"))
}

// Shader packs on Vulkan (shaderpack/, experimental): like vulkan/ outside src/ so Stonecutter never rewrites it.
// 26.2 / 26.3 run them on the game's own Vulkan: part of the client source set, every build has them (Video Settings >
// Shader Packs...). 26.1 needs Velo's own Vulkan renderer (dev builds only), so there it stays in the dev source set.
// docs/shaderpacks-vulkan.md has the design.
// The runtime is written against 26.2's blaze3d API; the few calls whose shape differs per version go through
// shaderpack/java<ver>/.../runtime/PackGpu. 26.3 moved the render API to com.mojang.renderpearl: there the shared tree is
// compiled from a copy with the package names from shaderpack/renames-26.3.txt (exact class names, longest first), so new
// files in shaderpack/java carry over without a second copy in the repo.
if (sc.current.version == "26.2") {
	sourceSets["client"].java.srcDir(rootProject.file("shaderpack/java"))
	sourceSets["client"].java.srcDir(rootProject.file("shaderpack/java262"))
}
if (sc.current.version == "26.3") {
	val renameFile = rootProject.file("shaderpack/renames-26.3.txt")
	val shaderpack263 = tasks.register<Sync>("shaderpackSources263") {
		from(rootProject.file("shaderpack/java"))
		into(layout.buildDirectory.dir("generated/shaderpack263"))
		inputs.file(renameFile)
		val renames = renameFile.readLines().filter { it.isNotBlank() }.map { it.trim().split(Regex("\\s+")) }
				.sortedByDescending { it[0].length }
				.map { Regex(Regex.escape(it[0]) + "(?![A-Za-z0-9_])") to it[1] }
		filter { line: String -> renames.fold(line) { acc, (from, to) -> if (acc.contains("com.mojang.blaze3d")) from.replace(acc, to) else acc } }
	}
	sourceSets["client"].java.srcDir(shaderpack263)
	sourceSets["client"].java.srcDir(rootProject.file("shaderpack/java263"))
}
// 26.1 has no Vulkan of its own: the packs run on Velo's Vulkan device (vulkan/java261, VeloVkExtras for float targets and
// several targets per pass). The shared tree is compiled from a copy whose 26.2-only types (GpuFormat, BindGroupLayout,
// ColorTargetState, the pipeline builder, pass/encoder/device calls) point at stand-ins in shaderpack/java261/.../compat,
// per shaderpack/renames-26.1.txt. Terrain/shadow (SodiumTerrain) and entity programs (VeloVkExtras.passHook) run on Velo's Vulkan.
if (sc.current.version == "26.1") {
	val renameFile = rootProject.file("shaderpack/renames-26.1.txt")
	val shaderpack261 = tasks.register<Sync>("shaderpackSources261") {
		from(rootProject.file("shaderpack/java")) {
			exclude("**/runtime/PackEntities.java", "**/runtime/PackTerrain.java", "**/runtime/PackShadow.java")
		}
		into(layout.buildDirectory.dir("generated/shaderpack261"))
		inputs.file(renameFile)
		val renames = renameFile.readLines().filter { it.isNotBlank() }.map { it.trim().split(Regex("\\s+")) }
				.sortedByDescending { it[0].length }
				.map { Regex(Regex.escape(it[0]) + "(?![A-Za-z0-9_])") to it[1] }
		filter { line: String -> renames.fold(line) { acc, (from, to) -> from.replace(acc, to) } }
	}
	dev.java.srcDir(shaderpack261)
	dev.java.srcDir(rootProject.file("shaderpack/java261"))
}
// 1.21.11 (Yarn names, Velo's Vulkan in vulkan/java): the shared tree plus 26.1's stand-ins (shaderpack/java261: terrain and
// shadow on SodiumTerrain) renamed by shaderpack/renames-1.21.11.txt (26.1's compat renames, then Mojang -> Yarn names for
// the game's classes and calls), and 1.21.11's own stand-ins written in Yarn (shaderpack/java1211, not renamed; a file
// there replaces the one of the same name).
if (sc.current.version == "1.21.11") {
	val renameFile = rootProject.file("shaderpack/renames-1.21.11.txt")
	val own1211 = rootProject.file("shaderpack/java1211")
	val shaderpack1211 = tasks.register<Sync>("shaderpackSources1211") {
		val renames = renameFile.readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.trim().split(Regex("\\s+")) }
				.sortedByDescending { it[0].length }
				.map {
					val word = { c: Char -> c.isLetterOrDigit() || c == '_' }
					Regex((if (word(it[0].first())) "(?<![A-Za-z0-9_])" else "") + Regex.escape(it[0])
							+ (if (word(it[0].last())) "(?![A-Za-z0-9_])" else "")) to it[1]
				}
		val replaced = own1211.walkTopDown().filter { it.isFile }.map { it.relativeTo(own1211).invariantSeparatorsPath }.toSet()
		from(rootProject.file("shaderpack/java")) {
			exclude("**/runtime/PackEntities.java", "**/runtime/PackTerrain.java", "**/runtime/PackShadow.java")
			exclude { it.relativePath.pathString in replaced }
			filter { line: String -> renames.fold(line) { acc, (from, to) -> from.replace(acc, to) } }
		}
		from(rootProject.file("shaderpack/java261")) {
			exclude("**/runtime/compat/**")
			exclude { it.relativePath.pathString in replaced }
			filter { line: String -> renames.fold(line) { acc, (from, to) -> from.replace(acc, to) } }
		}
		from(own1211)
		into(layout.buildDirectory.dir("generated/shaderpack1211"))
		inputs.file(renameFile)
		inputs.dir(own1211)
	}
	dev.java.srcDir(shaderpack1211)
}
if (veloDev) {
	tasks.named<Jar>("jar") { from(dev.output) }
	// Dev client runs (screenshot tours of dev features) need the dev classes too.
	tasks.named<JavaExec>("runClient") {
		classpath(dev.output)
		// Velo's Vulkan (1.21.11/26.1): its LWJGL modules are jar-in-jar in a dev jar, so a dev run needs them on the classpath
		if (sc.current.version == "26.1") {
			classpath(configurations["devRuntimeClasspath"].filter { f ->
				listOf("lwjgl-vulkan-", "lwjgl-shaderc-", "lwjgl-vma-").any { f.name.startsWith(it) } })
		}
	}
	// ...and its resources (pet textures, note art) as part of the mod, not just loose classpath files.
	loom.mods.named("velo-client") { sourceSet(dev) }
}

loom {
	mods {
		create("velo-addons") {
			sourceSet(addon)
		}
	}
}

tasks.named<JavaExec>("runClient") {
	// The dev-run JVM was auto-detecting AWT as headless (no DISPLAY visible
	// at the moment GraphicsEnvironment first got touched, likely from how
	// the process gets launched/backgrounded during testing), which made
	// every Swing-based native file picker (the cape PNG import dialog)
	// throw HeadlessException instead of opening. Headless auto-detection
	// only runs once and can't be un-cached later, so it has to be forced
	// off up front instead.
	jvmArgs("-Djava.awt.headless=false")
	// Dev hook: extra JVM flags for the game process only (e.g. a Flight Recorder profile),
	// without JAVA_TOOL_OPTIONS also hitting the Gradle JVMs.
	// Dev hook: extra program arguments (e.g. --quickPlaySingleplayer <world>)
	System.getenv("VELO_RUN_ARGS")?.trim()?.takeIf { it.isNotEmpty() }?.let { args(it.split(" ")) }
	System.getenv("VELO_RUN_JVM_ARGS")?.trim()?.takeIf { it.isNotEmpty() }?.let { jvmArgs(it.split(" ")) }
}

dependencies {
	minecraft("com.mojang:minecraft:${sc.current.version}")
	// Yarn has no published mapping builds for 26.1/26.2 at all (Mojang's
	// switch to CalVer versioning shipped alongside dropping community
	// Yarn support in favour of their own official mappings) - everything
	// this mod already targets (1.21.11) keeps using the proven Yarn build
	// it shipped with before this multi-version migration.
	if (sc.current.parsed < "26.1") {
		mappings("net.fabricmc:yarn:${property("deps.yarn_mappings")}:v2")
	} else {
		loomx.applyMojangMappings()
	}
	modImplementation("net.fabricmc:fabric-loader:${property("deps.fabric_loader")}")
	modImplementation("net.fabricmc.fabric-api:fabric-api:${property("deps.fabric_api")}")
	// Velo Browser: the Java side of CinemaMod's java-cef build (BSD, libs/jcef-cinemamod-<commit>.jar - must match the
	// native bundle browser/CefRuntime downloads). Packed into the mod jar below; the natives come at first use.
	"clientImplementation"(files(rootProject.file("libs/jcef-cinemamod-eaeb3d4.jar")))
	// WebP pictures (Modrinth's mod icons and galleries, Minecraft reads only PNG): TwelveMonkeys ImageIO, pure Java, BSD-3.
	for (module in listOf("common:common-lang", "common:common-io", "common:common-image", "imageio:imageio-core", "imageio:imageio-metadata",
			"imageio:imageio-webp")) {
		val (group, name) = module.split(":")
		"clientImplementation"("com.twelvemonkeys.$group:$name:3.12.0")
		"include"("com.twelvemonkeys.$group:$name:3.12.0")
	}
	// Party voice: Concentus, a pure-Java Opus codec (BSD, libs/concentus-1.0.2.jar - io.github.jaredmdobson:concentus).
	"clientImplementation"(files(rootProject.file("libs/concentus-1.0.2.jar")))
	// Velo Rewind records Simple Voice Chat through its client API (a plugin it calls when installed; nothing happens otherwise).
	"clientCompileOnly"("de.maxhenkel.voicechat:voicechat-api:2.6.27")
	// Velo Shaders' shadow pass draws Sodium's chunk meshes a second time from the sun, so it compiles
	// against Sodium's renderer (compile-only: Sodium itself comes with the launcher's profiles).
	if (sc.current.version == "1.21.11") {
		// Velo Turbo's Sodium tweaks on 1.21.11 (the build the launcher installs there)
		modCompileOnly("maven.modrinth:sodium:mc1.21.11-0.8.15-beta.1-fabric")
	}
	if (sc.current.version == "26.1") {
		// What the launcher installs for 26.1 - Velo's own Vulkan renderer (vulkan/java261) drives its terrain.
		modCompileOnly("maven.modrinth:sodium:mc26.1.1-0.8.9-fabric")
	}
	if (sc.current.version == "26.2") {
		modCompileOnly("maven.modrinth:sodium:mc26.2-0.9.2-fabric")
	}
	if (sc.current.version == "26.3") {
		// What the launcher installs for 26.3 (the newest Modrinth build).
		modCompileOnly("maven.modrinth:sodium:mc26.3-0.9.3-beta.1-fabric")
	}
	if (sc.current.version == "26.4") {
		modCompileOnly("maven.modrinth:sodium:mc26.4-0.9.4-fabric")
	}
}

// 26.4 reworked the render internals the GPU optimizations and Velo Shaders hook (SubmitNodeStorage features, the pass API,
// pipeline building). Until they are ported their mixins are neither compiled nor listed on 26.4 - the modules stay on their
// vanilla paths there. Everything else (HUD, GUI, PvP, utility modules) runs the same code as on the other versions.
val mixins264Off = listOf(
	// Still being ported to 26.4's parameterised pipelines (each comes off this list once it is verified in game)
	"TurboTerrainOcclusionPassMixin", "VulkanShaderCacheMixin", "VeloShadowPackTerrainMixin",
	"VeloShadowSodiumMixin", "VeloShadersPackWeatherMixin"
)
if (sc.current.version == "26.4") {
	sourceSets["client"].java.exclude(mixins264Off.map { "**/mixin/$it.java" })
}

tasks.named<org.gradle.language.jvm.tasks.ProcessResources>("processResources") {
	val modVersion = project.version.toString()
	// fabric.mod.json's own "minecraft" dependency used to be hardcoded to
	// "~1.21.11" - harmless when this was a single-version project, but it
	// made Fabric Loader flatly refuse to load the mod on 26.1/26.2 ("only
	// the wrong version is present"), discovered by actually launching the
	// 26.1 dev client rather than by compiling (fabric.mod.json isn't
	// Java, so javac can't catch this class of bug).
	val minecraftDependency = "~${sc.current.version}"
	val javaVersion = requiredJava.majorVersion
	inputs.property("version", modVersion)
	inputs.property("minecraftDependency", minecraftDependency)
	inputs.property("javaVersion", javaVersion)
	// The dev build's own mixins (src/dev/resources/velo-dev.mixins.json) are only listed in a dev jar.
	var devMixins = if (veloDev && rootProject.file("src/dev/resources/velo-dev.mixins.json").exists()) ",\n\t\t\"velo-dev.mixins.json\"" else ""
	if (vulkanShips) {
		devMixins += ",\n\t\t\"velo-vulkan.mixins.json\""
	}
	inputs.property("devMixins", devMixins)

	filesMatching("fabric.mod.json") {
		expand("version" to modVersion, "minecraft_dependency" to minecraftDependency, "java_version" to javaVersion,
				"dev_mixins" to devMixins)
	}
}

// GPU cosmetics' vertex shaders exist for 26.2/26.3 only. Minecraft reads every shader file of every mod at resource
// load, and 1.21.x has no minecraft:sample_lightmap.glsl: the import failed, the whole resource reload failed and the
// game stayed black (Velo 1.2.2 on 1.21.11, 2026-11-07). Older jars don't ship them at all.
tasks.named<ProcessResources>("processClientResources") {
	// 26.4 renamed vanilla's core/screenquad to screentriangle; Velo's own post passes still name the old one, so it ships
	// as a copy (same vertex-index trick) there and nowhere else.
	if (sc.current.version != "26.4") {
		exclude("assets/minecraft/shaders/core/screenquad.vsh")
	}
	if (sc.current.version == "26.4") {
		val off = mixins264Off.map { "\"$it\"" }.toSet()
		filesMatching("velo-client.*mixins.json") {
			filter { line: String -> if (line.trim().trimEnd(',') in off) null else line }
		}
	}
	// the first-person held item outline (1.21.9+ GPU held meshes) imports dynamictransforms.glsl, which 1.21.5 and older lack
	if (sc.current.parsed < "1.21.5") {
		exclude("assets/velo-client/shaders/core/held_outline.vsh")
	}
	if (sc.current.parsed < "26.2") {
		exclude("assets/velo-client/shaders/core/cosmetic*.vsh")
		// GPU item/model meshes (26.2+) import the same 26.2-only includes: Velo 1.5.0 was black / text-less on 1.21.x
		exclude("assets/velo-client/shaders/core/held_mesh*.vsh")
		exclude("assets/velo-client/shaders/core/model_mesh*.vsh")
		exclude("assets/velo-client/shaders/core/text_*mesh*.vsh")
	}
	// GPU text meshes' renderpearl shader: 26.3's jar only
	if (sc.current.version != "26.3") {
		exclude("assets/velo-client/shaders/core/text_mesh_rp.vsh")
	}
	// GPU entities (GpuModelMeshes) run on 26.2 and 26.3, each with its own vertex shader: no other jar ships one (an unused
	// shader whose import is missing would fail the whole resource reload there)
	if (sc.current.version != "26.2") {
		exclude("assets/velo-client/shaders/core/entity_gpu.vsh")
		// GPU block displays (GpuBlockDisplays): 26.2 only, imports 26.2's sample_lightmap include
		exclude("assets/velo-client/shaders/core/block_display_gpu.vsh")
	}
	// the 26.1 variant (uniform-buffer windows): only its jar ships it
	if (sc.current.version != "26.1") {
		exclude("assets/velo-client/shaders/core/entity_gpu_261.vsh")
		exclude("assets/velo-client/shaders/core/block_display_gpu_261.vsh")
	}
	// the 26.3 (renderpearl) variant: #include + explicit locations, only its jar ships it
	if (sc.current.parsed < "26.3") {
		exclude("assets/velo-client/shaders/core/entity_gpu_rp.vsh")
		exclude("assets/velo-client/shaders/core/block_display_gpu_rp.vsh")
	}
	// Velo Christmas pack: min_format / max_format are 1.21.9+; older versions get pack_format + supported_formats
	if (sc.current.parsed < "1.21.9") {
		val legacyFormat = if (sc.current.version == "1.21.1") "34" else "46"
		inputs.property("veloChristmasFormat", legacyFormat)
		filesMatching("resourcepacks/velo_christmas/pack.mcmeta") {
			filter { line: String ->
				when {
					line.contains("min_format") -> "\t\t\"pack_format\": $legacyFormat, \"supported_formats\": {\"min_inclusive\": $legacyFormat, \"max_inclusive\": 999},"
					line.contains("max_format") -> "\t\t\"_\": 0"
					else -> line
				}
			}
		}
	}
	// 1.21.4 reads every post chain at resource load, in its own (pre-1.21.5) format: Velo's would only log parse errors
	// there, and the modules using them (Motion Blur, Color Grading, Skybox, Lyrics pulse) are off on 1.21.4.
	if (sc.current.version == "1.21.4") {
		exclude("assets/velo-client/post_effect/**")
		exclude("assets/velo-client/shaders/post/**")
	}
	// Velo Shaders on 26.1 and 1.21.11: the screen passes only (grade, and the light chain without shadow maps) - post chains,
	// post shaders and includes are the same there as on 26.2 - as their own built-in pack, without the 26.2 pack's core and
	// Sodium shader overrides (written for 26.2's shader interfaces)
	if (sc.current.version == "26.1" || sc.current.version == "1.21.11") {
		val packFormat = if (sc.current.version == "26.1") "84" else "75"
		inputs.property("veloShadersPostFormat", packFormat)
		from(rootProject.file("src/client/resources/resourcepacks/velo_shaders_26_2")) {
			include("assets/minecraft/post_effect/**", "assets/minecraft/shaders/post/**", "assets/velo-client/textures/effect/**", "pack.mcmeta")
			include(listOf("globals", "velo_lib", "velo_post", "velo_depth").map { "assets/minecraft/shaders/include/$it.glsl" })
			filesMatching("pack.mcmeta") {
				filter { line: String -> line.replace(Regex("\"(min|max)_format\": \\d+"), "\"$1_format\": $packFormat") }
			}
			into("resourcepacks/velo_shaders_post")
		}
		// 1x1 stand-ins for the sun shadow maps the light chain names (no shadow map here: the chain reads it as unused)
		from(rootProject.file("shaderpack/velo_shaders_post")) {
			into("resourcepacks/velo_shaders_post")
		}
	}
	// Velo Shaders' built-in pack: each jar ships only the one VeloShadersModule.PACK_NAME registers (26_3 on 26.3+, 26_2
	// below) - both were in every jar (~0.9 MB each, cloud_noise.png twice)
	if (sc.current.parsed >= "26.3") {
		exclude("resourcepacks/velo_shaders_26_2/**")
	} else {
		exclude("resourcepacks/velo_shaders_26_3/**")
	}
	// written against 1.21.11's includes: only its jar ships it
	if (sc.current.version != "1.21.11") {
		exclude("assets/velo-client/shaders/core/gpu_cosmetic_1211.vsh")
	}
	// GPU block displays on 1.21.11 and 1.21.10 (same entity shader there)
	if (sc.current.version != "1.21.11" && sc.current.version != "1.21.10") {
		exclude("assets/velo-client/shaders/core/block_display_gpu_1211.vsh")
	}
	// GPU entities on 1.21.10 / 1.21.11 (same entity shaders there)
	if (sc.current.version != "1.21.11" && sc.current.version != "1.21.10") {
		exclude("assets/velo-client/shaders/core/entity_gpu_1211.vsh")
	}
	// GPU particles (GpuParticles): one vertex shader per renderer generation, each only in its own jar
	if (sc.current.version != "1.21.11" && sc.current.version != "1.21.10") {
		exclude("assets/velo-client/shaders/core/particle_gpu_1211.vsh")
	}
	if (sc.current.version != "26.1" && sc.current.version != "26.2") {
		exclude("assets/velo-client/shaders/core/particle_gpu_261.vsh")
	}
	if (sc.current.parsed < "26.3") {
		exclude("assets/velo-client/shaders/core/particle_gpu_rp.vsh")
	}
	// GPU text (GpuTextMeshes) on 1.21.11: written against its text shaders, only its jar ships it
	if (sc.current.version != "1.21.11") {
		exclude("assets/velo-client/shaders/core/gpu_text_1211.vsh")
	}
	// GPU held items (GpuHeldMeshes): one vertex shader per renderer generation, each only in its own jar
	if (sc.current.version != "1.21.11" && sc.current.version != "1.21.10") {
		exclude("assets/velo-client/shaders/core/held_item_1211.vsh")
	}
	if (sc.current.version != "26.1") {
		exclude("assets/velo-client/shaders/core/held_item_261.vsh")
	}
	if (sc.current.parsed < "26.3") {
		exclude("assets/velo-client/shaders/core/held_item_rp.vsh")
	}
	// the build stops on the mistake the excludes above are there for: a shader whose include this version doesn't have
	val classpath: FileCollection = sourceSets["client"].compileClasspath
	val minecraft: String = sc.current.version
	doLast {
		val known = mutableSetOf<String>()
		for (jar in classpath.files.filter { it.name.startsWith("minecraft-") && it.name.endsWith(".jar") }) {
			val zip = ZipFile(jar)
			try {
				val entries = zip.entries()
				while (entries.hasMoreElements()) {
					val name: String = entries.nextElement().name
					if (name.contains("/shaders/include/")) {
						known.add(name)
					}
				}
			} finally {
				zip.close()
			}
		}
		check(known.isNotEmpty()) { "shader import check: no Minecraft shader includes found on the classpath" }
		val import = Regex("""(?m)^\s*#(?:moj_import|include)\s*<([a-z0-9_.-]+):([^>]+)>""")
		val root = (this as ProcessResources).destinationDir
		root.resolve("assets").walkTopDown().filter { it.extension in setOf("vsh", "fsh", "glsl") }.forEach { shader ->
			import.findAll(shader.readText()).forEach { found ->
				val (namespace, file) = found.destructured
				val wanted = "assets/$namespace/shaders/include/$file"
				check(namespace == "sodium" || wanted in known || root.resolve(wanted).isFile) {
					"${shader.relativeTo(root)} imports $wanted, which $minecraft does not have: the game would not load. Exclude it above."
				}
			}
		}
	}
}

tasks.named<ProcessResources>("processAddonResources") {
	val modVersion = project.version.toString()
	val minecraftDependency = "~${sc.current.version}"
	val javaVersion = requiredJava.majorVersion
	inputs.property("version", modVersion)
	inputs.property("minecraftDependency", minecraftDependency)
	inputs.property("javaVersion", javaVersion)
	filesMatching("fabric.mod.json") {
		// The add-on reaches into Velo Client's own classes, so it's pinned to the exact same build.
		expand("version" to modVersion, "minecraft_dependency" to minecraftDependency,
				"java_version" to javaVersion, "velo_client_version" to modVersion)
	}
}

val addonJar = tasks.register<Jar>("addonJar") {
	enabled = hasAddons
	from(addon.output)
	from(rootProject.file("LICENSE")) { rename { "${it}_velo-addons" } }
	archiveBaseName.set("velo-addons")
	// 1.21.11 still needs Loom's intermediary remap below; 26.1+ ships unobfuscated, so this
	// plain jar is already the final one there.
	if (sc.current.parsed < "26.1") {
		archiveClassifier.set("dev")
		destinationDirectory.set(layout.buildDirectory.dir("devlibs"))
	}
}

if (sc.current.parsed < "26.1") {
	val remapAddonJar = tasks.register<net.fabricmc.loom.task.RemapJarTask>("remapAddonJar") {
		enabled = hasAddons
		inputFile.set(addonJar.flatMap { it.archiveFile })
		archiveBaseName.set("velo-addons")
		addNestedDependencies.set(false)
		classpath.from(sourceSets["main"].output, sourceSets["client"].output)
	}
	tasks.named("assemble") { dependsOn(remapAddonJar) }
} else {
	tasks.named("assemble") { dependsOn(addonJar) }
}

tasks.withType<JavaCompile>().configureEach {
	options.release.set(requiredJava.majorVersion.toInt())
	// Raised while porting to 26.x - javac's default 100-error cap was
	// cutting off the real error list mid-file during the mechanical
	// Yarn->Mojmap rename pass, hiding how many issues actually remained.
	options.compilerArgs.add("-Xmaxerrs")
	options.compilerArgs.add("2000")
}

java {
	// Loom will automatically attach sourcesJar to a RemapSourcesJar task and to the "build" task
	// if it is present.
	// If you remove this line, sources will not be generated.
	// Not on CI: remapping seven sources jars ran the hosted runners out of heap (tester 1.6.3.2/1.6.3.3), and no build ships them.
	if (System.getenv("CI") == null) withSourcesJar()

	sourceCompatibility = requiredJava
	targetCompatibility = requiredJava
}

tasks.named<Jar>("jar") {
	val archivesName = base.archivesName.get()
	// Each version node's projectDir is versions/<version>/, not the repo
	// root where LICENSE actually lives - a bare "LICENSE" here silently
	// resolved to nothing and dropped the file from the jar.
	val licenseFile = rootProject.file("LICENSE")
	from(licenseFile) {
		rename { "${it}_${archivesName}" }
	}
}

// The java-cef classes travel inside the Velo jar (org.cef.* - the natives bind to these names, so no relocation).
tasks.named<Jar>("jar") {
	from(zipTree(rootProject.file("libs/jcef-cinemamod-eaeb3d4.jar"))) {
		exclude("META-INF/MANIFEST.MF")
	}
	// Concentus (party voice Opus) travels inside the Velo jar too.
	from(zipTree(rootProject.file("libs/concentus-1.0.2.jar"))) {
		exclude("META-INF/MANIFEST.MF")
	}
}

// FPS benchmarks: -PbenchMods=<dir> -PbenchFor=<mc> adds `benchProd`, a production launch (release mappings, mods keep their
// nested libraries) with this build, Fabric API and every jar in <dir>, as a player's instance would run it.
(findProperty("benchMods") as String?)?.takeIf { findProperty("benchFor") == sc.current.version }?.let { dir ->
	val benchApi = configurations.create("benchApi") { isTransitive = false }
	dependencies.add("benchApi", "net.fabricmc.fabric-api:fabric-api:${property("deps.fabric_api")}")
	tasks.register<net.fabricmc.loom.task.prod.ClientProductionRunTask>("benchProd") {
		mods.from(fileTree(dir) { include("*.jar") }, benchApi, tasks.named(if (tasks.names.contains("remapJar")) "remapJar" else "jar"))
		runDir.set(layout.projectDirectory.dir("run"))
		jvmArgs.add("-Djava.awt.headless=false")
		System.getenv("VELO_RUN_JVM_ARGS")?.trim()?.takeIf { it.isNotEmpty() }?.let { jvmArgs.addAll(it.split(" ")) }
		System.getenv("VELO_RUN_ARGS")?.trim()?.takeIf { it.isNotEmpty() }?.let { programArgs.addAll(it.split(" ")) }
	}
}
