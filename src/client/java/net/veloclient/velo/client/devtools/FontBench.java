package net.veloclient.velo.client.devtools;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;

/**
 * Dev-only text render bench ({@code -Dvelo.benchFont=f3|chat|chatclosed|tab|hud}, 26.2+): one screen that is almost
 * only text, standing in a world, for the in-run A/B of the text paths ({@code -Dvelo.perfAB=...}).
 * <ul>
 * <li>f3: the debug overlay is shown;</li>
 * <li>chat: the chat screen is open and two lines arrive every tick (40 lines/s) - coloured, bold, hover and click
 * events, emoji, wrapped, and names with Name Styles; chatclosed: the same with the chat closed (HUD chat);</li>
 * <li>tab: 80 fake players (team prefixes, Name Styles, pings), header and footer, the tab list held open;</li>
 * <li>hud: a set of HUD modules that draw numbers.</li>
 * </ul>
 * The harness reads the {@code PHASE static / move / end} log lines (a few seconds after joining; the frame times
 * come from the bench probe). Changes nothing on disk: fake players and styles live in memory only.
 */
public final class FontBench {

	private static final String SCENE = System.getProperty("velo.benchFont");
	private static final int SECONDS = Integer.getInteger("velo.benchFontSecs", 24);
	private static int ticks;
	/** -Dvelo.benchFontShots=N -Dvelo.benchFontShotDir=dir: N screenshots, one per tick, from tick 140 (frame series of animated name styles). */
	private static final int SHOTS = Integer.getInteger("velo.benchFontShots", 0);
	private static final String SHOT_DIR = System.getProperty("velo.benchFontShotDir");
	/** -Dvelo.benchFontChatStop=true: the chat lines stop arriving after tick 100 (so lines stand still and only the name styles move). */
	private static final boolean CHAT_STOP = Boolean.getBoolean("velo.benchFontChatStop");
	/** -Dvelo.benchFontStatic=true: Name Styles of other players stand still (colours at second 0), so two runs draw the same picture. */
	private static final boolean STATIC = Boolean.getBoolean("velo.benchFontStatic");
	/** -Dvelo.benchFontParityFile=path.png: one full screenshot at tick 120 (pixel comparison between two runs). */
	private static final String PARITY_FILE = System.getProperty("velo.benchFontParityFile");
	/** -Dvelo.benchFontParityAB=dir (with -Dvelo.perfAB=<all four>): in ONE run, a screenshot with the optimisations off (tick 120) and one with them on (tick 124), world frozen. */
	private static final String PARITY_AB = System.getProperty("velo.benchFontParityAB");
	/** -Dvelo.benchFontFrameShots=N (with -Dvelo.renderProfile=true and the shot dir): N screenshots, 30 per second of real time, from tick 140. */
	private static final int FRAME_SHOTS = Integer.getInteger("velo.benchFontFrameShots", 0);
	private static int frameShot;
	private static long frameShotStart;
	private static long frameShotLast;

	private FontBench() {
	}

	/** Called at the end of every rendered frame (RenderProfiler). */
	private static long lastCountAt;
	private static long lastRestyled;
	private static long framesSince;

	public static void frame() {
		//? if >=26.2 {
		/*if (SCENE != null && ticks >= 100) {
			framesSince++;
			long t = System.nanoTime();
			if (t - lastCountAt >= 1_000_000_000L) {
				long r = net.veloclient.velo.client.namestyle.NameStyles.restyled;
				net.veloclient.velo.VeloClient.LOGGER.info("[bench] per second: {} frames, {} name-style letters coloured", framesSince, r - lastRestyled);
				lastRestyled = r;
				framesSince = 0;
				lastCountAt = t;
			}
		}
		if (FRAME_SHOTS <= 0 || SHOT_DIR == null || ticks < 140 || frameShot >= FRAME_SHOTS) {
			return;
		}
		long now = System.nanoTime();
		if (frameShotStart == 0) {
			frameShotStart = now;
		} else if (now - frameShotLast < 33_000_000L) {
			return; // one picture every 33 ms (30 per second), taken from whatever frame is rendered then
		}
		frameShotLast = now;
		int index = frameShot++;
		// -Dvelo.benchFontShotBox=x,y,w,h: only this rectangle is kept (in memory; the files are written at the end, so the
		// pictures themselves don't slow the frames down)
		String[] box = System.getProperty("velo.benchFontShotBox", "0+0+1920+1080").split("[,+]");
		int bx = Integer.parseInt(box[0]), by = Integer.parseInt(box[1]), bw = Integer.parseInt(box[2]), bh = Integer.parseInt(box[3]);
		long at = (now - frameShotStart) / 1_000_000;
		net.minecraft.client.Screenshot.takeScreenshot(net.minecraft.client.Minecraft.getInstance().gameRenderer.mainRenderTarget(), image -> {
			try (image) {
				int[] pixels = new int[bw * bh];
				for (int y = 0; y < bh; y++) {
					for (int x = 0; x < bw; x++) {
						pixels[y * bw + x] = image.getPixel(Math.min(image.getWidth() - 1, bx + x), Math.min(image.getHeight() - 1, by + y));
					}
				}
				synchronized (SHOT_DATA) {
					SHOT_DATA.add(new Object[] {index, at, pixels});
					if (SHOT_DATA.size() == FRAME_SHOTS) {
						java.util.List<Object[]> copy = new java.util.ArrayList<>(SHOT_DATA);
						new Thread(() -> writeShots(copy, bw, bh), "bench-shot-writer").start();
					}
				}
			}
		});
		*///?}
	}

	private static final java.util.List<Object[]> SHOT_DATA = new java.util.ArrayList<>();

	//? if >=26.2 {
	/*private static void writeShots(java.util.List<Object[]> shots, int w, int h) {
		StringBuilder times = new StringBuilder();
		for (Object[] shot : shots) {
			int index = (Integer) shot[0];
			try (var out = new com.mojang.blaze3d.platform.NativeImage(w, h, false)) {
				int[] pixels = (int[]) shot[2];
				for (int y = 0; y < h; y++) {
					for (int x = 0; x < w; x++) {
						out.setPixel(x, y, pixels[y * w + x]);
					}
				}
				out.writeToFile(java.nio.file.Path.of(SHOT_DIR + "/f-" + String.format("%03d", index) + ".png"));
			} catch (Exception e) {
				net.veloclient.velo.VeloClient.LOGGER.warn("bench shot write failed", e);
			}
			times.append(index).append(' ').append(shot[1]).append('\n');
		}
		try {
			java.nio.file.Files.writeString(java.nio.file.Path.of(SHOT_DIR + "/times.txt"), times.toString());
		} catch (java.io.IOException e) {
			net.veloclient.velo.VeloClient.LOGGER.warn("bench shot times failed", e);
		}
		net.veloclient.velo.VeloClient.LOGGER.info("[bench] {} frame shots written", shots.size());
	}
	*///?}

	public static void register() {
		if (SCENE == null) {
			return;
		}
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			//? if >=26.2 {
			/*if (client.player == null || client.level == null) {
				return;
			}
			ticks++;
			if (ticks == 20) {
				if (STATIC && client.getSingleplayerServer() != null) {
					// a frozen noon: two runs draw the same world behind the text
					var server = client.getSingleplayerServer();
					server.execute(() -> {
						server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), "time set noon");
						server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), "tick freeze");
					});
				}
				setup(client);
			}
			if (ticks > 20) {
				run(client);
			}
			if (PARITY_AB != null && (ticks == 118 || ticks == 122)) {
				net.veloclient.velo.client.util.PerfAB.setManual(ticks == 118);
			}
			if (PARITY_AB != null && (ticks == 120 || ticks == 124)) {
				String file = PARITY_AB + (ticks == 120 ? "/off.png" : "/on.png");
				net.minecraft.client.Screenshot.takeScreenshot(client.gameRenderer.mainRenderTarget(), image -> {
					try (image) {
						image.writeToFile(java.nio.file.Path.of(file));
					} catch (Exception e) {
						net.veloclient.velo.VeloClient.LOGGER.warn("bench parity shot failed", e);
					}
				});
			}
			if (PARITY_FILE != null && ticks == 120) {
				net.minecraft.client.Screenshot.takeScreenshot(client.gameRenderer.mainRenderTarget(), image -> {
					try (image) {
						image.writeToFile(java.nio.file.Path.of(PARITY_FILE));
					} catch (Exception e) {
						net.veloclient.velo.VeloClient.LOGGER.warn("bench parity shot failed", e);
					}
				});
			}
			if (SHOTS > 0 && SHOT_DIR != null && ticks >= 140 && ticks < 140 + SHOTS) {
				String file = SHOT_DIR + "/s-" + String.format("%03d", ticks - 140) + ".png";
				net.minecraft.client.Screenshot.takeScreenshot(client.gameRenderer.mainRenderTarget(), image -> {
					try (image) {
						image.writeToFile(java.nio.file.Path.of(file));
					} catch (Exception e) {
						net.veloclient.velo.VeloClient.LOGGER.warn("bench shot failed", e);
					}
				});
			}
			if (ticks == 100) {
				net.veloclient.velo.VeloClient.LOGGER.info("PHASE static");
			}
			if (ticks == 100 + SECONDS * 20) {
				net.veloclient.velo.VeloClient.LOGGER.info("PHASE move");
			}
			if (ticks == 100 + SECONDS * 20 + 20) {
				net.veloclient.velo.VeloClient.LOGGER.info("PHASE end");
			}
			*///?} else if >=1.21.11 && <26.1 {
			if (client.player == null || client.world == null) {
				return;
			}
			ticks++;
			if (ticks == 20) {
				styles("tab".equals(SCENE) ? 80 : NAMES.length);
				switch (SCENE) {
					case "f3" -> {
						client.debugHudEntryList.setProfileType(net.minecraft.client.gui.hud.debug.DebugProfileType.DEFAULT);
						client.debugHudEntryList.setF3Enabled(true);
					}
					case "chat" -> client.setScreen(new net.minecraft.client.gui.screen.ChatScreen("", false));
					case "hud" -> {
						for (String id : System.getProperty("velo.benchFontModules",
								"fps-counter,coordinates,ping-display,clock,keystrokes,session-stats,armor-durability,module-list").split(",")) {
							net.veloclient.velo.module.ModuleRegistry.get(id.trim()).ifPresent(m -> m.setEnabled(true));
						}
					}
					default -> {
					}
				}
			}
			if (ticks > 20 && ("chat".equals(SCENE) || "chatclosed".equals(SCENE)) && !(CHAT_STOP && ticks > 100)) {
				for (int k = 0; k < 2; k++) {
					client.inGameHud.getChatHud().addMessage(message(line++));
				}
			}
			if (ticks == 100) {
				net.veloclient.velo.VeloClient.LOGGER.info("PHASE static");
			}
			if (ticks == 100 + SECONDS * 20) {
				net.veloclient.velo.VeloClient.LOGGER.info("PHASE move");
			}
			if (ticks == 100 + SECONDS * 20 + 20) {
				net.veloclient.velo.VeloClient.LOGGER.info("PHASE end");
			}
			//?}
		});
	}

	private static int line;

	//? if >=1.21.11 && <26.1 {
	private static net.minecraft.text.MutableText message(int n) {
		var c = net.minecraft.text.Text.empty();
		String name = nameOf(n % NAMES.length);
		String words = WORDS[n % WORDS.length];
		switch (n % 6) {
			case 0 -> c.append("<" + name + "> " + words);
			case 1 -> c.append(net.minecraft.text.Text.literal("[VIP] ").styled(s -> s.withColor(0xFFAA00).withBold(true)))
					.append(net.minecraft.text.Text.literal(name).styled(s -> s.withColor(0xFFFFFF)
							.withClickEvent(new net.minecraft.text.ClickEvent.SuggestCommand("/msg " + name + " "))
							.withHoverEvent(new net.minecraft.text.HoverEvent.ShowText(net.minecraft.text.Text.literal("Click to message " + name)))))
					.append(net.minecraft.text.Text.literal(" > ").styled(s -> s.withColor(0xAAAAAA)))
					.append(net.minecraft.text.Text.literal(words + " :fire:").styled(s -> s.withColor(0xFFFFFF)));
			case 2 -> c.append("<" + name + "> " + words + " " + words + " :smile: :heart:");
			case 3 -> c.append(net.minecraft.text.Text.literal("Server").styled(s -> s.withColor(0xFF5555).withBold(true).withUnderline(true)))
					.append(net.minecraft.text.Text.literal(" \u00bb " + name + " won the event and got ").styled(s -> s.withColor(0x55FF55)))
					.append(net.minecraft.text.Text.literal("1000 coins").styled(s -> s.withColor(0xFFFF55).withItalic(true)
							.withHoverEvent(new net.minecraft.text.HoverEvent.ShowText(net.minecraft.text.Text.literal("worth a lot")))));
			case 4 -> {
				c.append("<");
				for (int i = 0; i < name.length(); i++) {
					int rgb = java.awt.Color.HSBtoRGB(i / (float) name.length(), 0.7f, 1f) & 0xFFFFFF;
					c.append(net.minecraft.text.Text.literal(String.valueOf(name.charAt(i))).styled(s -> s.withColor(rgb)));
				}
				c.append("> " + words);
			}
			default -> c.append(net.minecraft.text.Text.literal(name + " joined the game").styled(s -> s.withColor(0xFFFF55)));
		}
		return c;
	}
	//?}

	private static final String[] NAMES = {"Sorafox", "Velo_Kai", "IceWolf99", "xNovaa", "Mira_Rose", "PixelPete", "Dr_Creeper", "AquaZen", "BlazeRunner",
			"NightOwl", "Lumi", "TheRealJay", "Quartzy", "Gravel_Man", "Zephyr", "Cobalt", "Pumpkin", "Nimbus", "Kestrel", "Orbit"};
	private static final int[] RANK_COLORS = {0xFFAA00, 0x55FFFF, 0xFF5555, 0x55FF55, 0xAA00AA, 0xFFFF55};
	private static final String[] WORDS = {"anyone want to trade diamonds for iron", "gg that was close", "check out my base at spawn",
			"selling stacks of netherite scrap cheap", "lol", "the server restarts in five minutes please save your stuff",
			"who has the key for the vault", "thanks for the help earlier everyone", "found a village with a blacksmith near 1200 64 -400"};

	private static String nameOf(int i) {
		return i < NAMES.length ? NAMES[i] : NAMES[i % NAMES.length] + (i / NAMES.length);
	}

	/** Name Styles for most of the names: the registry other players' styles come from (in memory only). */
	private static void styles(int count) {
		java.util.Map<String, net.veloclient.velo.client.network.VeloUserRegistry.Entry> entries = new java.util.HashMap<>();
		var presets = net.veloclient.velo.client.namestyle.NameStyle.PRESETS;
		for (int i = 0; i < count; i++) {
			String name = nameOf(i);
			if (i % 4 != 3) {
				String wire = presets.get(i % presets.size()).style().encode();
				entries.put(new java.util.UUID(0x7e10c0de00000000L, i).toString().replace("-", ""),
						new net.veloclient.velo.client.network.VeloUserRegistry.Entry(name, null, null, null, i % 3 == 0, wire, null, false, false, null, java.util.List.of()));
			} else if (i % 8 == 3) {
				entries.put(new java.util.UUID(0x7e10c0de00000000L, i).toString().replace("-", ""),
						new net.veloclient.velo.client.network.VeloUserRegistry.Entry(name, null, null, null, false, null, null, false, false, null, java.util.List.of()));
			}
		}
		net.veloclient.velo.client.network.VeloUserRegistry.replaceAll(entries);
		if (STATIC) {
			net.veloclient.velo.client.namestyle.NameStyles.setViewer(new net.veloclient.velo.client.namestyle.NameStyles.Viewer(true, true, true, true, false));
		}
	}

	//? if >=26.2 {
	/*private static java.util.List<net.minecraft.client.multiplayer.PlayerInfo> fakes = new java.util.ArrayList<>();

	private static void setup(net.minecraft.client.Minecraft client) {
		styles("tab".equals(SCENE) ? 80 : NAMES.length);
		switch (SCENE) {
			case "parity" -> client.gui.setScreen(new ParityScreen());
			case "f3" -> {
				client.debugEntries.loadProfile(net.minecraft.client.gui.components.debug.DebugScreenProfile.DEFAULT);
				client.debugEntries.setOverlayVisible(true);
				net.veloclient.velo.VeloClient.LOGGER.info("[bench] f3 entries {}", client.debugEntries.getCurrentlyEnabled().size());
			}
			case "chat" -> client.gui.openChatScreen(net.minecraft.client.gui.components.ChatComponent.ChatMethod.MESSAGE);
			case "tab" -> fakePlayers(client);
			case "hud" -> {
				for (String id : System.getProperty("velo.benchFontModules",
						"fps-counter,coordinates,ping-display,clock,keystrokes,session-stats,armor-durability,module-list").split(",")) {
					net.veloclient.velo.module.ModuleRegistry.get(id.trim()).ifPresent(m -> m.setEnabled(true));
				}
			}
			default -> {
			}
		}
	}

	// A fixed screen of plain strings (the F3 way: measured, boxed, drawn) and components in every style, for pixel comparisons.
	private static final class ParityScreen extends net.minecraft.client.gui.screens.Screen {

		private static final String[] LINES = {"Minecraft 26.2 (26.2/fabric)", "60 fps T: inf (immediate)", "XYZ: 147.978 / -8.59771 / 117.127",
				"Block: 147 -9 117", "Chunk: 9 -1 7 [9 7 in r.0.0.mca]", "Facing: west (Towards negative X) (99.5 / 10.0)",
				"Mem: 25% 795/3072MiB", "Unicode: \u00dcn\u00efc\u00f6d\u00e9 \u00df \u20ac \u65e5\u672c\u8a9e", "\u00a7aGreen \u00a7lBold\u00a7r \u00a7nUnder\u00a7r \u00a7oItalic\u00a7r \u00a7mStrike\u00a7r \u00a74Red",
				"", "Sodium Renderer (0.9.2+mc26.2)", "Java: 25.0.4.1", "Display: 1920x1044 (NVIDIA)", "minecraft:overworld FC: 0"};

		ParityScreen() {
			super(net.minecraft.network.chat.Component.literal("parity"));
		}

		@Override
		public void extractRenderState(net.minecraft.client.gui.GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
			var font = net.minecraft.client.Minecraft.getInstance().font;
			graphics.fill(0, 0, this.width, this.height, 0xFF202830);
			int y = 4;
			for (String line : LINES) {
				if (!line.isEmpty()) {
					int w = font.width(line);
					graphics.fill(1, y - 1, 3 + w, y + 8, 0x90505050);
					graphics.text(font, line, 2, y, 0xFFE0E0E0, false);
					int right = this.width - 2 - w;
					graphics.fill(right - 1, y - 1, right + w + 1, y + 8, 0x90505050);
					graphics.text(font, line, right, y, 0xFFE0E0E0, false);
				}
				y += 10;
			}
			y += 6;
			// components: colours, bold, italic, underline, strikethrough, with a shadow
			var c = net.minecraft.network.chat.Component.empty()
					.append(net.minecraft.network.chat.Component.literal("Coloured ").withStyle(s -> s.withColor(0x55FF55)))
					.append(net.minecraft.network.chat.Component.literal("Bold ").withStyle(s -> s.withColor(0xFFAA00).withBold(true)))
					.append(net.minecraft.network.chat.Component.literal("Italic ").withStyle(s -> s.withItalic(true)))
					.append(net.minecraft.network.chat.Component.literal("Under ").withStyle(s -> s.withColor(0x55FFFF).withUnderlined(true)))
					.append(net.minecraft.network.chat.Component.literal("Strike ").withStyle(s -> s.withColor(0xFF5555).withStrikethrough(true)))
					.append(net.minecraft.network.chat.Component.literal("BoldItalicUnder").withStyle(s -> s.withColor(0xFF55FF).withBold(true).withItalic(true).withUnderlined(true)));
			graphics.text(font, c, 10, y, 0xFFFFFFFF, true);
			graphics.text(font, c, 10, y + 12, 0xFFFFFFFF, false);
			graphics.text(font, net.minecraft.network.chat.Component.literal("Half transparent text"), 10, y + 26, 0x80FFFFFF, true);
			graphics.text(font, "Plain string with shadow", 10, y + 38, 0xFFFFFF55, true);
			graphics.text(font, "Plain string with shadow", 10, y + 50, 0xFFFFFF55);
			// the same string drawn many times in different places (a memo must not mix up positions)
			for (int i = 0; i < 12; i++) {
				graphics.text(font, "Repeated line", 10 + (i % 3) * 90, y + 66 + (i / 3) * 10, 0xFF000000 | (0x40 + i * 12) << 16 | 0x80 << 8 | 0xC0, false);
			}
			// a column of rows like the tab list: backgrounds then names, many elements that do not overlap
			for (int i = 0; i < 40; i++) {
				graphics.fill(300, 120 + i * 9, 460, 120 + i * 9 + 8, 0x20FFFFFF);
				graphics.text(font, "Row " + i + " " + "Player" + (i * 7), 302, 120 + i * 9, i % 2 == 0 ? 0xFFFFFFFF : 0xFFFFAA00, true);
			}
		}
	}

	@SuppressWarnings("unchecked")
	private static void fakePlayers(net.minecraft.client.Minecraft client) {
		try {
			var connection = client.getConnection();
			var field = connection.getClass().getDeclaredField("playerInfoMap");
			field.setAccessible(true);
			var map = (java.util.Map<java.util.UUID, net.minecraft.client.multiplayer.PlayerInfo>) field.get(connection);
			var listedField = connection.getClass().getDeclaredField("listedPlayers");
			listedField.setAccessible(true);
			var listed = (java.util.Set<net.minecraft.client.multiplayer.PlayerInfo>) listedField.get(connection);
			var latency = net.minecraft.client.multiplayer.PlayerInfo.class.getDeclaredField("latency");
			latency.setAccessible(true);
			for (int i = 0; i < 80; i++) {
				java.util.UUID id = new java.util.UUID(0x7e10c0de00000000L, i);
				String name = nameOf(i);
				var info = new net.minecraft.client.multiplayer.PlayerInfo(new com.mojang.authlib.GameProfile(id, name), false);
				latency.setInt(info, i % 7 == 0 ? 400 : i % 5 == 0 ? 90 : 25 + i);
				final boolean bold = i % 2 == 0;
				if (i % 3 != 0) {
					// a server rank prefix in the display name, like most servers send
					info.setTabListDisplayName(net.minecraft.network.chat.Component.literal("[" + (i % 2 == 0 ? "VIP" : "MVP") + "] ")
							.withStyle(s -> s.withColor(RANK_COLORS[(int) (id.getLeastSignificantBits() % RANK_COLORS.length)]).withBold(bold))
							.append(net.minecraft.network.chat.Component.literal(name).withStyle(s -> s.withColor(0xFFFFFF))));
				}
				map.put(id, info);
				listed.add(info);
				fakes.add(info);
			}
			var tab = client.gui.hud.getTabList();
			tab.setHeader(net.minecraft.network.chat.Component.literal("MY SERVER NETWORK").withStyle(s -> s.withColor(0xFFAA00).withBold(true))
					.append(net.minecraft.network.chat.Component.literal("\nplay.example.net - 80 online").withStyle(s -> s.withColor(0xAAAAAA))));
			tab.setFooter(net.minecraft.network.chat.Component.literal("Store: example.net/store | Discord: example.net/discord").withStyle(s -> s.withColor(0x55FFFF)));
			net.veloclient.velo.VeloClient.LOGGER.info("[bench] {} fake players in the tab list", map.size());
		} catch (ReflectiveOperationException e) {
			net.veloclient.velo.VeloClient.LOGGER.warn("[bench] fake players failed", e);
		}
	}

	private static void run(net.minecraft.client.Minecraft client) {
		if ("tab".equals(SCENE)) {
			// the tab key is "held"; the server shows no scoreboard here
			client.options.keyPlayerList.setDown(true);
			return;
		}
		if (!"chat".equals(SCENE) && !"chatclosed".equals(SCENE)) {
			return;
		}
		if (CHAT_STOP && ticks > 100) {
			return;
		}
		var chat = client.gui.hud.getChat();
		for (int k = 0; k < 2; k++) {
			chat.addServerSystemMessage(message(line++));
		}
	}

	private static net.minecraft.network.chat.MutableComponent message(int n) {
		var c = net.minecraft.network.chat.Component.empty();
		String name = nameOf(n % NAMES.length);
		String words = WORDS[n % WORDS.length];
		switch (n % 6) {
			case 0 -> c.append("<" + name + "> " + words);
			case 1 -> c.append(net.minecraft.network.chat.Component.literal("[VIP] ").withStyle(s -> s.withColor(0xFFAA00).withBold(true)))
					.append(net.minecraft.network.chat.Component.literal(name).withStyle(s -> s.withColor(0xFFFFFF)
							.withClickEvent(new net.minecraft.network.chat.ClickEvent.SuggestCommand("/msg " + name + " "))
							.withHoverEvent(new net.minecraft.network.chat.HoverEvent.ShowText(net.minecraft.network.chat.Component.literal("Click to message " + name)))))
					.append(net.minecraft.network.chat.Component.literal(" > ").withStyle(s -> s.withColor(0xAAAAAA)))
					.append(net.minecraft.network.chat.Component.literal(words + " :fire:").withStyle(s -> s.withColor(0xFFFFFF)));
			case 2 -> c.append("<" + name + "> " + words + " " + words + " :smile: :heart:");
			case 3 -> c.append(net.minecraft.network.chat.Component.literal("Server").withStyle(s -> s.withColor(0xFF5555).withBold(true).withUnderlined(true)))
					.append(net.minecraft.network.chat.Component.literal(" » " + name + " won the event and got ").withStyle(s -> s.withColor(0x55FF55)))
					.append(net.minecraft.network.chat.Component.literal("1000 coins").withStyle(s -> s.withColor(0xFFFF55).withItalic(true)
							.withHoverEvent(new net.minecraft.network.chat.HoverEvent.ShowText(net.minecraft.network.chat.Component.literal("worth a lot")))));
			case 4 -> {
				// a name coloured per letter (servers do this with gradients), one component per letter
				c.append("<");
				for (int i = 0; i < name.length(); i++) {
					int rgb = java.awt.Color.HSBtoRGB(i / (float) name.length(), 0.7f, 1f) & 0xFFFFFF;
					c.append(net.minecraft.network.chat.Component.literal(String.valueOf(name.charAt(i))).withStyle(s -> s.withColor(rgb)));
				}
				c.append("> " + words);
			}
			default -> c.append(net.minecraft.network.chat.Component.literal(name + " joined the game").withStyle(s -> s.withColor(0xFFFF55)));
		}
		return c;
	}
	*///?}
}
