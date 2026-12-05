package net.veloclient.velo.client.devtools;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;

/**
 * Dev-only Velo Shaders look and cost check ({@code -Dvelo.shaderBench=true}, singleplayer, on a COPY of a world):
 * <ul>
 * <li>{@code -Dvelo.sbScenes=name:x,y,z,yaw,pitch,time;...} - fixed camera spots (spectator, HUD hidden, FOV 70);</li>
 * <li>{@code -Dvelo.sbSceneCmds.<scene>=cmd|cmd} - commands run at the camera after the scene's teleport (relative/local coordinates;
 * {@code !hud} shows the HUD, which the hand needs);</li>
 * <li>{@code -Dvelo.sbConfigs=off,Realistic,Cinematic/High,...} - for every scene one screenshot per config:
 * {@code off} = module off, else {@code <look preset>[/<quality>]};</li>
 * <li>{@code -Dvelo.sbOut=dir} - where the screenshots go ({@code <scene>-<config>.png});</li>
 * <li>{@code -Dvelo.sbPerf=cfg,cfg,...} - afterwards an in-run cost A/B at the first scene: the configs take turns,
 * {@code -Dvelo.sbPerfSecs} (4) seconds each, {@code -Dvelo.sbPerfRounds} (4) rounds; every switch is logged as
 * {@code SBPHASE <config> <epoch ms>} so the frame probe's times can be split per config.</li>
 * </ul>
 * Every value can also come from {@code -Dvelo.sbPlan=file} (properties, keys without "velo.").
 * Logs {@code PHASE end} when done (the bench scripts stop the game on it).
 */
public final class ShaderBench {

	private static final java.util.List<String> SYS_SET = new java.util.ArrayList<>();

	private static int ticks;
	private static int wait;
	private static int step;
	private static java.util.List<Runnable> steps;

	private ShaderBench() {
	}

	public static void register() {
		if (!Boolean.getBoolean("velo.shaderBench")) {
			return;
		}
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			//? if >=26.2 {
			/*if (client.player == null || client.getSingleplayerServer() == null) {
				return;
			}
			ticks++;
			if (ticks < 40) {
				return;
			}
			if (steps == null) {
				steps = plan(client);
			}
			if (wait > 0) {
				wait--;
				return;
			}
			if (step < steps.size()) {
				steps.get(step++).run();
			}
			*///?}
		});
	}

	//? if >=26.2 {
	/*private record Scene(String name, double x, double y, double z, float yaw, float pitch, int time) {
	}

	private static java.util.List<Runnable> plan(net.minecraft.client.Minecraft client) {
		java.util.List<Runnable> list = new java.util.ArrayList<>();
		java.util.List<Scene> scenes = new java.util.ArrayList<>();
		for (String s : prop("sbScenes", "here:0,0,0,0,0,6000").split(";")) {
			if (s.isBlank()) {
				continue;
			}
			String[] nv = s.split(":", 2);
			String[] v = nv[1].split(",");
			scenes.add(new Scene(nv[0], Double.parseDouble(v[0]), Double.parseDouble(v[1]), Double.parseDouble(v[2]),
					Float.parseFloat(v[3]), Float.parseFloat(v[4]), Integer.parseInt(v[5].trim())));
		}
		String[] configs = prop("sbConfigs", "off,Realistic").split(",");
		java.nio.file.Path out = java.nio.file.Path.of(prop("sbOut", "shaderbench"));
		boolean[] on = {false};
		list.add(() -> {
			command(client, "gamemode spectator @s", "gamerule doDaylightCycle false", "gamerule doWeatherCycle false", "weather clear",
					"gamerule doMobSpawning false");
			if (!client.gui.hud.isHidden()) {
				client.gui.hud.toggle();
			}
			client.options.fov().set(70);
			client.options.framerateLimit().set(260);
			client.options.enableVsync().set(false);
			wait = 20;
		});
		boolean first = true;
		for (Scene scene : scenes) {
			int settle = first ? 400 : 220;
			first = false;
			list.add(() -> {
				log("scene " + scene.name());
				command(client, String.format(java.util.Locale.ROOT, "tp @s %.2f %.2f %.2f %.1f %.1f", scene.x(), scene.y(), scene.z(), scene.yaw(), scene.pitch()),
						"time set " + scene.time());
				// -Dvelo.sbSceneCmds.<scene>=cmd|cmd: run at the camera (summon mobs, armor stands ... in view)
				String cmds = prop("sbSceneCmds." + scene.name(), "");
				if (!cmds.isBlank()) {
					for (String c : cmds.split("\\|")) {
						if (c.trim().equals("!hud")) {
							// the hand is only drawn with the HUD on
							if (client.gui.hud.isHidden()) {
								client.gui.hud.toggle();
							}
							continue;
						}
						if (c.trim().startsWith("!waypoint:")) {
							// !waypoint:<dx>:<dz> - a Velo waypoint (beam drawn through walls = the always-on-top pass, VELO-253)
							String[] a = c.trim().split(":");
							var p = client.player;
							String world = net.veloclient.velo.client.waypoints.WaypointManager.currentWorldKey();
							String dim = net.veloclient.velo.client.util.ClientCompat.dimensionId();
							if (p != null && world != null && dim != null) {
								net.veloclient.velo.client.waypoints.WaypointManager.add(new net.veloclient.velo.client.waypoints.Waypoint("Bench",
										world, dim, Math.floor(p.getX() + Double.parseDouble(a[1])) + 0.5, Math.floor(p.getY()),
										Math.floor(p.getZ() + Double.parseDouble(a[2])) + 0.5, 0xFF55CCFF,
										net.veloclient.velo.client.waypoints.WaypointIcons.NONE));
							}
							continue;
						}
						command(client, "execute as @s at @s run " + c.trim());
					}
				}
				wait = settle;
			});
			for (String config : configs) {
				list.add(() -> {
					// the camera can drift (spectator momentum): put it back exactly
					command(client, String.format(java.util.Locale.ROOT, "tp @s %.2f %.2f %.2f %.1f %.1f", scene.x(), scene.y(), scene.z(), scene.yaw(), scene.pitch()));
					String bare = bare(config);
					boolean toggles = bare.equals("off") == on[0] || bare.startsWith("pack=");
					apply(config, on);
					wait = bare.startsWith("pack=") ? 20 : toggles ? 240 : 70;
				});
				if (bare(config).startsWith("pack=")) {
					list.add(waitForPack(200, null));
				}
				list.add(() -> {
					shot(client, out.resolve(scene.name() + "-" + config.replace('/', '_') + ".png"));
					wait = 10;
				});
			}
		}
		String perf = prop("sbPerf", "");
		if (!perf.isBlank() && !scenes.isEmpty()) {
			Scene scene = scenes.get(0);
			String[] perfConfigs = perf.split(",");
			int secs = Integer.parseInt(prop("sbPerfSecs", "4"));
			int rounds = Integer.parseInt(prop("sbPerfRounds", "4"));
			list.add(() -> {
				command(client, String.format(java.util.Locale.ROOT, "tp @s %.2f %.2f %.2f %.1f %.1f", scene.x(), scene.y(), scene.z(), scene.yaw(), scene.pitch()),
						"time set " + scene.time());
				wait = 60;
			});
			for (int r = 0; r < rounds; r++) {
				for (String config : perfConfigs) {
					if (bare(config).startsWith("pack=")) {
						list.add(() -> {
							apply(config, on);
							wait = 20;
						});
						// the segment starts once the pack runs (+8 s: chunk rebuild), like a module toggle's
						list.add(waitForPack(secs * 20 + 160, () -> log("SBPHASE " + config + " " + (System.currentTimeMillis() + 8000))));
						continue;
					}
					list.add(() -> {
						String bare = bare(config);
						boolean toggles = bare.equals("off") == on[0];
						apply(config, on);
						// a module toggle reloads the resource packs: give it time before the segment counts
						log("SBPHASE " + config + " " + (System.currentTimeMillis() + (toggles ? 8000 : 0)));
						wait = secs * 20 + (toggles ? 160 : 0);
					});
				}
			}
			list.add(() -> log("SBPHASE done " + System.currentTimeMillis()));
		}
		list.add(() -> {
			log("PHASE end");
			wait = 1_000_000;
		});
		return list;
	}

	private static String lastPack;

	// The config without its "!..." switches and "#n" A/B phase.
	private static String bare(String config) {
		int cut = config.length();
		for (char c : new char[] {'!', '#'}) {
			int i = config.indexOf(c);
			if (i >= 0) {
				cut = Math.min(cut, i);
			}
		}
		return config.substring(0, cut);
	}

	// A step that repeats until the shader pack runs (or was refused), at most 120 s; then waits `settle` ticks.
	private static Runnable waitForPack(int settle, Runnable whenReady) {
		long[] start = {-1};
		return () -> {
			long now = System.currentTimeMillis();
			if (start[0] < 0) {
				start[0] = now;
			}
			String state = net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.packState;
			if (!"running".equals(state) && !"refused".equals(state) && now - start[0] < 120_000) {
				step--;
				wait = 5;
				return;
			}
			log("pack " + state + " after " + (now - start[0]) + " ms");
			start[0] = -1;
			if (whenReady != null) {
				whenReady.run();
			}
			wait = settle;
		};
	}

	// System properties a config set with "!key=value" (cleared again by the next config).
	private static final java.util.List<String> setProps = new java.util.ArrayList<>();

	private static void apply(String config, boolean[] on) {
		// "<config>!velo.x=y!...": dev switches for this config only (in-run A/B of a -D flag the code reads per frame)
		for (String k : setProps) {
			System.clearProperty(k);
		}
		setProps.clear();
		int bang = config.indexOf('!');
		if (bang >= 0) {
			for (String kv : config.substring(bang + 1).split("!")) {
				int eq = kv.indexOf('=');
				if (eq > 0) {
					System.setProperty(kv.substring(0, eq), kv.substring(eq + 1));
					setProps.add(kv.substring(0, eq));
				}
			}
			config = config.substring(0, bang);
		}
		// "<config>#n": a fixed Velo Shaders A/B phase (cost split), see VeloShadersModule.forceAbPhase
		int hash = config.indexOf('#');
		net.veloclient.velo.client.modules.rendering.VeloShadersModule.forceAbPhase(hash < 0 ? -1 : Integer.parseInt(config.substring(hash + 1)));
		if (hash >= 0) {
			config = config.substring(0, hash);
		}
		var module = net.veloclient.velo.module.ModuleRegistry.get("velo-shaders");
		if (module.isEmpty()) {
			log("no velo-shaders module");
			return;
		}
		if (config.equals("off")) {
			lastPack = null;
			module.get().setEnabled(false);
			net.veloclient.velo.module.ModuleRegistry.get("shader-packs").ifPresent(m -> m.setEnabled(false));
			on[0] = false;
			return;
		}
		if (config.startsWith("pack=")) {
			String packName = config.substring(5).split("\\+")[0];
			boolean partial = java.util.Arrays.asList(config.substring(5).split("\\+")).contains("partial");
			// re-picking the running pack (only the view changes) doesn't reload it
			if (!(packName + partial).equals(lastPack) || !"running".equals(net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.packState)) {
				net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.packState = "loading";
			}
			lastPack = packName + partial;
			// pack=<folder or zip in shaderpacks/>[+partial]: the experimental Shader Packs module instead of Velo Shaders
			var packs = net.veloclient.velo.module.ModuleRegistry.get("shader-packs");
			if (packs.isEmpty()) {
				log("no shader-packs module (not a dev build?)");
				return;
			}
			String[] p = config.substring(5).split("\\+");
			// "+view=<buffer>@<pass>": show that colortex right after that pass (pack debugging, the runtime reads it)
			System.clearProperty("velo.packView");
			// "+sys=<property>": that system property is true for this config only (A/B switches)
			for (String prop : SYS_SET) {
				System.clearProperty(prop);
			}
			SYS_SET.clear();
			for (String part : p) {
				if (part.startsWith("view=")) {
					System.setProperty("velo.packView", part.substring(5));
				} else if (part.startsWith("sys=")) {
					System.setProperty(part.substring(4), "true");
					SYS_SET.add(part.substring(4));
				}
			}
			module.get().setEnabled(false);
			if (packs.get() instanceof net.veloclient.velo.module.Configurable configurable) {
				for (var field : configurable.configFields()) {
					if (field instanceof net.veloclient.velo.module.ConfigField.ToggleField t && t.label().equals("Run Partial Packs")) {
						t.set().accept(java.util.Arrays.asList(p).contains("partial"));
					}
				}
			}
			choice(packs.get(), "Pack", p[0]);
			packs.get().setEnabled(true);
			// on[0] = Velo Shaders on: a Velo config after a pack turns them on again (which turns the pack off)
			on[0] = false;
			return;
		}
		String[] parts = config.split("/");
		choice(module.get(), "Preset", parts[0]);
		if (parts.length > 1) {
			choice(module.get(), "Quality", parts[1]);
		}
		if (!on[0]) {
			module.get().setEnabled(true);
			on[0] = true;
		}
	}

	private static void choice(net.veloclient.velo.module.Module module, String label, String value) {
		if (module instanceof net.veloclient.velo.module.Configurable configurable) {
			for (var field : configurable.configFields()) {
				if (field instanceof net.veloclient.velo.module.ConfigField.ChoiceField c && c.label().equals(label)) {
					c.set().accept(value);
				}
			}
		}
	}

	private static void command(net.minecraft.client.Minecraft client, String... commands) {
		var server = client.getSingleplayerServer();
		String me = client.player.getGameProfile().name();
		server.execute(() -> {
			for (String command : commands) {
				server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command.replace("@s", me));
			}
		});
	}

	private static void shot(net.minecraft.client.Minecraft client, java.nio.file.Path file) {
		try {
			java.nio.file.Files.createDirectories(file.getParent());
		} catch (java.io.IOException e) {
			log("can't create " + file.getParent());
		}
		net.minecraft.client.Screenshot.takeScreenshot(client.gameRenderer.mainRenderTarget(), image -> {
			try (image) {
				image.writeToFile(file);
				log("shot " + file);
			} catch (Exception e) {
				net.veloclient.velo.VeloClient.LOGGER.warn("shader bench screenshot failed", e);
			}
		});
	}
	*///?}

	private static java.util.Properties plan;

	/** -Dvelo.sb* or, from -Dvelo.sbPlan=file (a properties file: scene lists hold ':' and ',' that bench scripts mangle), sb*. */
	private static String prop(String key, String def) {
		String v = System.getProperty("velo." + key);
		if (v != null) {
			return v;
		}
		if (plan == null) {
			plan = new java.util.Properties();
			String file = System.getProperty("velo.sbPlan");
			if (file != null) {
				try (var in = java.nio.file.Files.newBufferedReader(java.nio.file.Path.of(file))) {
					plan.load(in);
				} catch (java.io.IOException e) {
					log("can't read plan " + file);
				}
			}
		}
		return plan.getProperty(key, def);
	}

	private static void log(String message) {
		net.veloclient.velo.VeloClient.LOGGER.info("[shaderbench] {}", message);
	}
}
