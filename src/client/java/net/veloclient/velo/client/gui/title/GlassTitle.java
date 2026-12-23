package net.veloclient.velo.client.gui.title;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.veloclient.velo.client.gui.CapeEquipScreen;
import net.veloclient.velo.client.gui.PlayerHeads;
import net.veloclient.velo.client.gui.drawer.VeloDrawerScreen;
import net.veloclient.velo.client.gui.glass.GlassPrefs;
import net.veloclient.velo.client.gui.glass.SharpFrame;
import net.veloclient.velo.client.gui.widget.EntityPreviewWidget;
import net.veloclient.velo.client.gui.widget.VeloAnim;
import net.veloclient.velo.client.gui.widget.VeloDraw;
import net.veloclient.velo.client.gui.widget.VeloNavIcons;
import net.veloclient.velo.client.nowplaying.CoverArt;
import net.veloclient.velo.client.nowplaying.MediaControls;
import net.veloclient.velo.client.nowplaying.MediaState;
import net.veloclient.velo.client.nowplaying.NowPlaying;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The title screen of the Glass look: logo and menu on the left, you in the middle, your last server and the song at the
 * bottom right, account / friends / guide / quit at the top right. Every number is a pixel of the 1920x1080 mockup
 * (design/ingame-glass), scaled like the classic deck's fonts.
 */
final class GlassTitle {

	private static final int RED = 0xFFE8283C;
	private static final int ICON_SRC = 256;

	private static HotspotButton modules, locker, guide, songPrev, songPlay, songNext;

	/** The glass panels of this frame, {x, y, w, h, radius}: blurred behind. */
	private static final List<int[]> PANELS = new ArrayList<>();
	/** What goes on top of the blur. */
	private static final List<Runnable> PAINT = new ArrayList<>();

	// the drag that turns the camera around you
	private static boolean dragging, wasDown;
	private static int lastX, lastY;
	private static long dragSeen;

	private GlassTitle() {
	}

	static List<ClickableWidget> createHotspots(Screen screen) {
		MinecraftClient client = MinecraftClient.getInstance();
		modules = new HotspotButton(Text.literal("Modules"), () -> client.setScreen(new VeloDrawerScreen().full()));
		locker = new HotspotButton(Text.literal("Locker"), () -> client.setScreen(CapeEquipScreen.open(screen, 1)));
		guide = new HotspotButton(Text.literal("Guide"), () -> {
			try {
				net.veloclient.velo.preview.guide.GuideTrigger.open();
			} catch (LinkageError ignored) {
				// a build without the guide
			}
		});
		songPrev = new HotspotButton(Text.literal("Previous song"), NowPlaying::previous);
		songPlay = new HotspotButton(Text.literal("Play or pause"), NowPlaying::playPause);
		songNext = new HotspotButton(Text.literal("Next song"), NowPlaying::next);
		hide();
		return List.of(modules, locker, guide, songPrev, songPlay, songNext);
	}

	/** Takes our own click areas away (the Classic title, or a part that isn't shown this frame). */
	static void hide() {
		for (HotspotButton button : new HotspotButton[] {modules, locker, guide, songPrev, songPlay, songNext}) {
			if (button != null) {
				button.place(0, 0, 0, 0, false);
			}
		}
	}

	private static float m(float mockup) {
		return TitleMenu.px(mockup / 1.2f);
	}

	private static int r(float mockup) {
		return Math.round(m(mockup));
	}

	private static Text font(String s, String style) {
		return TitleMenu.d1(s, style);
	}

	/** Capitals of an {@code em}-pixel font centred on {@code cy} (GUI units). */
	private static void text(DrawContext context, TextRenderer renderer, Text text, float x, float cy, float em, int color) {
		TitleMenu.d1Text(context, renderer, text, x, cy, em * 0.7f / 1.2f, color, 0);
	}

	private static void icon(DrawContext context, String name, float cx, float cy, float size, int color) {
		Identifier texture = name.startsWith("nav:") ? VeloNavIcons.of(name.substring(4))
				: Identifier.of("velo-client", "textures/icon/title/" + name + ".png");
		TitleMenu.d1Icon(context, texture, ICON_SRC, cx, cy, size, color);
	}

	/** A sheet of glass: blurred behind, tinted, with the light catching its top edge. */
	private static void sheet(DrawContext context, int x, int y, int w, int h, int radius, int fill) {
		VeloDraw.fillRounded(context, x, y, w, h, radius, fill);
		float line = 1f / Math.max(1, net.veloclient.velo.client.util.ClientCompat.guiScale());   // one screen pixel
		VeloDraw.fillRounded(context, (float) (x + radius), (float) y, (float) (w - 2 * radius), line, 0f, 0x1EFFFFFF);
	}

	private static void panel(int x, int y, int w, int h, int radius) {
		PANELS.add(new int[] {x, y, w, h, radius});
	}

	// the highlight's two ends, in rows: the front one runs ahead, the back one catches up
	private static float flowLead, flowTail;
	private static long flowAt;
	private static int heldRow;

	private static void flow(int row) {
		long now = System.nanoTime();
		float dt = Math.min(0.05f, (now - flowAt) / 1e9f);
		if (now - flowAt > 250_000_000L) {
			// back on the title screen: start on the row, don't glide in from where it was left
			flowLead = flowTail = row;
		}
		flowAt = now;
		flowLead += (row - flowLead) * (1 - (float) Math.exp(-dt * 24));
		flowTail += (row - flowTail) * (1 - (float) Math.exp(-dt * 12));
	}

	private static float slide(float open, int index) {
		float local = Math.max(0f, Math.min(1f, (open * 900f - index * 45f) / 380f));
		return 1f - (float) Math.pow(1f - local, 3);
	}

	static void render(DrawContext context, TextRenderer renderer, int width, int height, int mouseX, int mouseY, TitleMenu.Env env,
			Map<String, ClickableWidget> byKey, TitleMenu.Row modsRow, List<TitleMenu.Row> modRows, List<TitleMenu.Icon> icons,
			boolean essential, float open) {
		ScreenLook.Title look = ScreenLook.title();
		TitleMenu.deckK = height < 255 ? 8 : height < 285 ? 9 : height < 330 ? 10 : 12;
		TitleMenu.deckU = TitleMenu.deckK / 30f;
		int accent = look.accent >= 0 ? MenuKit.accent() : GlassPrefs.accent() != GlassPrefs.DEFAULT_ACCENT ? GlassPrefs.accent() : RED;
		int white = look.color >= 0 ? 0xFF000000 | look.color : 0xFFFFFFFF;
		PANELS.clear();
		PAINT.clear();
		// how far the pieces come from: a nudge, or from outside the picture while the place introduces itself
		int travel = net.veloclient.velo.client.lobby.Intro.running() || net.veloclient.velo.client.lobby.Intro.pending()
				&& net.veloclient.velo.client.lobby.Lobby.loading() ? r(600) : 28;

		// ---- behind the glass: the left fade and you ----
		int half = Math.round(width * 0.45f);
		MenuKit.hGradient(context, 0, 0, half, height, 0x8C06080E, 0x0D06080E);
		MenuKit.hGradient(context, half, 0, width - half, height, 0x0D06080E, 0x4006080E);
		String name = MenuInfo.username();
		if (EntityPreviewWidget.STANDING) {
			if (TitleScreenTheme.lobbyShown()) {
				inPlace(context, width, height, mouseX, mouseY);
			} else {
				figure(context, width, height);
			}
		}

		ClickableWidget single = TitleMenu.deckButton(byKey, "menu.singleplayer", essential);
		ClickableWidget multi = TitleMenu.deckButton(byKey, "menu.multiplayer", essential);
		ClickableWidget options = TitleMenu.deckButton(byKey, "menu.options", essential);
		ClickableWidget quit = TitleMenu.deckButton(byKey, "menu.quit", essential);
		ClickableWidget realms = TitleMenu.deckButton(byKey, "menu.online", essential);
		float shift = (height - m(1080)) / 2f;
		int left = r(112);

		// ---- logo ----
		int logo = r(82);
		float logoCy = m(335) + shift;
		float enter = slide(open, 0);
		int lx = left - Math.round(travel * (1 - enter));
		PAINT.add(() -> {
			MenuKit.logo(context, lx, Math.round(logoCy - logo / 2f), logo);
			TitleMenu.d1Text(context, renderer, font("VELO", "velo"), lx + logo + m(19), logoCy, 43, white, 7);
		});
		TitleMenu.placeLogoSpot(left, Math.round(logoCy - logo / 2f), logo);

		// ---- Singleplayer, Multiplayer, Realms, Modules ----
		// Mod Menu's button is one of the big ones
		ClickableWidget mods = modsRow == null ? null : modsRow.widget();
		if (mods != null) {
			env.undraw(mods);
		}
		ClickableWidget[] entries = {single, multi, realms, modules, mods};
		String[] words = {"Singleplayer", "Multiplayer", "Realms", "Modules", modsRow == null ? "" : modsRow.label().getString()};
		String[] pictures = {"globe", "server", "nav:d_cloud", "grid", "nav:d_puzzle"};
		int below = mods == null ? 0 : 76;   // what follows moves down for it
		// in the gaps the highlight stays on the row you came from; off the list it goes back to the first
		boolean amongRows = mouseX >= left && mouseX < left + r(430) && mouseY >= r(420) + Math.round(shift)
				&& mouseY < r(420 + (entries.length - 1) * 76) + Math.round(shift) + r(66);
		int active = amongRows && entries[heldRow] != null ? heldRow : 0;
		for (int i = 0; i < entries.length; i++) {
			if (entries[i] != null && mouseX >= left && mouseX < left + r(430) && mouseY >= r(420 + i * 76) + Math.round(shift)
					&& mouseY < r(420 + i * 76) + Math.round(shift) + r(66)) {
				active = i;
			}
		}
		heldRow = active;
		flow(active);
		int step = r(76), rowH = r(66), rowR = r(14), top = r(420) + Math.round(shift);
		float[] grows = new float[entries.length];
		int[] xs = new int[entries.length], ws = new int[entries.length];
		for (int i = 0; i < entries.length; i++) {
			ClickableWidget widget = entries[i];
			if (widget == null) {
				continue;
			}
			grows[i] = MenuKit.hover(widget, i == active && widget.active);
			int x = left - Math.round(travel * (1 - slide(open, i + 1)));
			int y = top + i * step;
			int w = Math.round(m(390) + m(52) * grows[i]);
			xs[i] = x;
			ws[i] = w;
			TitleMenu.deckPlace(widget, x, y, w, rowH);
			panel(x, y, w, rowH, rowR);
			PAINT.add(() -> sheet(context, x, y, w, rowH, rowR, 0x7511131A));
		}
		int on = active;
		boolean pointed = entries[on] != null && TitleMenu.hovered(mouseX, mouseY, entries[on]);
		float upper = Math.min(flowLead, flowTail), lower = Math.max(flowLead, flowTail);
		int pillY = top + Math.round(upper * step), pillH = Math.round((lower - upper) * step) + rowH;
		int pillX = xs[on], pillW = ws[on] - Math.round(m(26) * Math.min(1f, lower - upper));
		PAINT.add(() -> sheet(context, pillX, pillY, pillW, pillH, rowR, (pointed ? 0xE6000000 : 0xAD000000) | accent & 0xFFFFFF));
		for (int i = 0; i < entries.length; i++) {
			ClickableWidget widget = entries[i];
			if (widget == null) {
				continue;
			}
			float grow = grows[i];
			int x = xs[i], w = ws[i], y = top + i * step;
			int color = widget.active ? white : 0xFF8A8C94;
			Text label = font(i < 2 ? words(widget, words[i]) : words[i], "menu");
			String picture = pictures[i];
			PAINT.add(() -> {
				// a glint runs along the row once as the highlight reaches it
				float glint = (float) Math.sin(Math.PI * grow);
				if (glint > 0.02f) {
					int gw = Math.round(m(90)), gx = x + rowR + Math.round((w - 2 * rowR - gw) * grow);
					int light = Math.round(glint * 0x48) << 24 | 0xFFFFFF;
					MenuKit.hGradient(context, gx, y, gw / 2, rowH, 0x00FFFFFF, light);
					MenuKit.hGradient(context, gx + gw / 2, y, gw / 2, rowH, light, 0x00FFFFFF);
				}
				float push = m(16) * grow;
				icon(context, picture, x + m(34) + push, y + rowH / 2f, m(20) + m(6) * grow, color);
				text(context, renderer, label, x + m(62) + push * 1.4f, y + rowH / 2f, 24, color);
				if (grow > 0.05f) {
					icon(context, "arrow", x + w - m(34) - m(40) * (1 - grow), y + rowH / 2f, m(20),
							VeloAnim.lerpArgb(0x00FFFFFF, 0xFFFFFFFF, grow));
				}
			});
		}

		// ---- Options, Locker, Store ----
		int rowY = r(730 + below) + Math.round(shift);
		float rowEnter = travel * (1 - slide(open, 4));
		int ox = left - Math.round(rowEnter);
		small(context, renderer, options, ox, rowY, r(138), "gear", options == null ? "Options" : words(options, "Options"), white, mouseX, mouseY);
		small(context, renderer, locker, ox + r(149), rowY, r(138), "hanger", "Locker", white, mouseX, mouseY);
		small(context, renderer, TitleMenu.storeRow, ox + r(298), rowY, r(94), "bag", null, white, mouseX, mouseY);

		// ---- what other mods add ----
		int ex = ox;
		int extraY = rowY + r(54);
		List<TitleMenu.Row> extras = new ArrayList<>();
		extras.addAll(modRows);
		for (TitleMenu.Row row : extras) {
			Text label = MenuKit.fit(renderer, font(row.label().getString(), "label"), r(180));
			int w = Math.round(MenuKit.width(renderer, label) + m(34));
			if (ex + w > width / 2) {
				ex = ox;
				extraY += r(54);
			}
			env.undraw(row.widget());
			small(context, renderer, row.widget(), ex, extraY, w, null, label.getString(), white, mouseX, mouseY);
			ex += w + r(11);
		}
		int square = r(44);
		ClickableWidget language = null, accessibility = null;
		for (TitleMenu.Icon extra : icons) {
			ClickableWidget widget = extra.widget();
			env.undraw(widget);
			if (extra.key().equals("language")) {
				language = widget;   // top right
				continue;
			}
			if (extra.key().equals("accessibility")) {
				accessibility = widget;
				continue;
			}
			if (extra.key().equals("friends")) {
				TitleMenu.deckPlace(widget, -10000, -10000, 1, 1);   // Friends has its own button
				continue;
			}
			if (ex + square > width / 2) {
				ex = ox;
				extraY += r(54);
			}
			TitleMenu.deckPlace(widget, ex, extraY, square, square);
			int x = ex, y = extraY, radius = r(9);
			boolean hover = TitleMenu.hovered(mouseX, mouseY, widget);
			Identifier picture = VeloNavIcons.of(extra.key());
			panel(x, y, square, square, radius);
			PAINT.add(() -> {
				sheet(context, x, y, square, square, radius, hover ? 0x33FFFFFF : 0x8011131A);
				TitleMenu.d1Icon(context, picture, 1024, x + square / 2f, y + square / 2f, m(20), white);
			});
			ex += square + r(11);
		}

		// ---- top right: you, friends, guide, quit ----
		float topEnter = travel * (1 - slide(open, 2));
		int ty = r(32);
		int tx = width - r(32) - square + Math.round(topEnter);
		square(context, quit, tx, ty, square, "door", mouseX, mouseY);
		tx -= square + r(10);
		square(context, guide, tx, ty, square, "star", mouseX, mouseY);
		tx -= square + r(10);
		square(context, TitleMenu.friends, tx, ty, square, "users", mouseX, mouseY);
		if (TitleMenu.onlineFriends() > 0) {
			int fx = tx;
			PAINT.add(() -> VeloDraw.fillCircle(context, fx + square - m(9), ty + m(9), m(4), MenuKit.GREEN));
		}
		if (accessibility != null) {
			tx -= square + r(10);
			square(context, accessibility, tx, ty, square, "nav:accessibility", mouseX, mouseY);
		}
		if (language != null) {
			tx -= square + r(10);
			square(context, language, tx, ty, square, "nav:language", mouseX, mouseY);
		}
		Text who = MenuKit.fit(renderer, font(name == null || name.isEmpty() ? "Player" : name, "label"), r(220));
		int chipW = Math.round(m(8 + 32 + 12 + 14) + MenuKit.width(renderer, who));
		int cx = tx - r(10) - chipW;
		int radius = r(9);
		TitleMenu.accountPill.place(cx, ty, chipW, square, true);
		TitleMenu.deckAccountAnchor = new int[] {cx, ty + square, chipW};
		boolean chipHover = TitleMenu.hovered(mouseX, mouseY, TitleMenu.accountPill);
		panel(cx, ty, chipW, square, radius);
		PAINT.add(() -> {
			sheet(context, cx, ty, chipW, square, radius, chipHover ? 0x33FFFFFF : 0x8011131A);
			if (name != null && !name.isEmpty()) {
				PlayerHeads.draw(context, MenuInfo.uuid(), name, cx + r(6), ty + r(6), r(32));
			}
			text(context, renderer, who, cx + m(8 + 32 + 12), ty + square / 2f, 17, white);
		});

		// ---- bottom right: the song, the last server above it ----
		int cardW = r(470);
		int cardX = width - r(32) - cardW + Math.round(travel * (1 - slide(open, 3)));
		int bottom = height - Math.max(r(34), 14);   // the copyright line runs below
		MediaState song = null;
		if (MediaControls.available()) {
			NowPlaying.syncCover();
			song = NowPlaying.state();
		}
		if (song != null) {
			int h = r(96);
			song(context, renderer, song, cardX, bottom - h, cardW, h, accent, white, mouseX, mouseY);
			bottom -= h + r(12);
		}
		LastServer.Entry last = LastServer.get();
		if (last != null && LastServer.reachable(last)) {
			server(context, renderer, last, cardX, bottom - r(84), cardW, r(84), accent, white, mouseX, mouseY);
		} else {
			TitleMenu.jumpCard.place(0, 0, 0, 0, false);
		}

		// ---- versions ----
		String mc = FabricLoader.getInstance().getModContainer("minecraft").map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("");
		Text versions = font("Minecraft " + mc + " · Velo", "small");
		PAINT.add(() -> text(context, renderer, versions, left, height - m(32) - m(7), 14, 0x80FFFFFF));

		if (TitleMenu.copyright != null && !essential) {
			copyright(context, renderer, env, width, height, mouseX, mouseY);
		}

		TitleMenu.storeCard.place(0, 0, 0, 0, false);
		TitleMenu.discoverRow.place(0, 0, 0, 0, false);

		if (SharpFrame.prepareBoth()) {
			SharpFrame.blurHere(context);
			SharpFrame.drawSharpExcept(context, width, height, PANELS);
		}
		for (Runnable paint : PAINT) {
			paint.run();
		}
		PAINT.clear();
		drag(env, mouseX, mouseY);
		if (essential) {
			TitleMenu.anchorForEssential(byKey, width, left + r(430), EntityPreviewWidget.STANDING);
		}
	}

	/** Vanilla's line, still the way to the credits, but thin and faint in the very corner. */
	private static void copyright(DrawContext context, TextRenderer renderer, TitleMenu.Env env, int width, int height, int mouseX,
			int mouseY) {
		ClickableWidget widget = TitleMenu.copyright;
		env.undraw(widget);
		Text line = MenuKit.inFont(widget.getMessage().getString(), "title_fine");
		int w = MenuKit.width(renderer, line);
		int x = width - w - 4, y = height - 9;
		TitleMenu.deckPlace(widget, x, y, w, 8);
		int color = TitleMenu.hovered(mouseX, mouseY, widget) ? 0xD0FFFFFF : 0x60FFFFFF;
		PAINT.add(() -> {
			context.getMatrices().pushMatrix();
			context.getMatrices().translate(x, y);
			MenuKit.text(context, renderer, line, 0, 0, color);
			context.getMatrices().popMatrix();
		});
	}

	/**
	 * You on the ground of the 3D place, with everything you wear and your pet: drawn where the place's camera sees your
	 * spot, turned and tilted as it looks at you. The only player in the frame: the place leaves its own out.
	 */
	private static float lastArrived;

	private static float lookYaw, lookPitch;
	private static float climbed; // how far the ground under your walking feet is from the spot's, in GUI pixels
	private static long stepped;

	private static void inPlace(DrawContext context, int width, int height, int mouseX, int mouseY) {
		float half = net.veloclient.velo.client.gui.widget.MenuAvatar.HEIGHT / 2f;
		net.veloclient.velo.client.lobby.Lobby.Stand stand = net.veloclient.velo.client.lobby.Lobby.stand(width, height, half);
		if (stand == null || stand.presence() <= 0.001f) {
			lastArrived = 0;
			return;
		}
		int size = Math.max(8, Math.min(Math.round(height * 0.6f), Math.round(stand.pixelsPerBlock())));
		// you walk in from the right edge and turn to face whoever is looking; leaving, you walk back out
		float p = Math.min(1f, stand.presence());
		boolean leaving = p < lastArrived - 0.0005f;
		lastArrived = p;
		float way = width + size - stand.x();
		float left = (1 - p) * (1 - p) * (0.6f + 0.4f * (1 - p));
		float x = stand.x() + way * (leaving ? 1 - p : left);
		float walked = way * (leaving ? 1 - p : 1 - left) / size;   // blocks
		float moving = leaving ? Math.min(1f, (1 - p) * 5f) : Math.min(1f, (1 - p) * 3.5f);
		float profile = leaving ? -80f : 80f;
		float turned = leaving ? moving : Math.min(1f, (1 - p) * 4f);
		float yaw = stand.yaw() + (profile - stand.yaw()) * turned * turned * (3 - 2 * turned);
		// feet on the ground the camera sees, whatever size you are drawn at
		net.veloclient.velo.client.lobby.Lobby.Stand ground = net.veloclient.velo.client.lobby.Lobby.stand(width, height, 0f);
		float feet = ground != null ? ground.y() : stand.y() + half * size;
		// on the way in you go up and down whatever lies there: stairs, slabs, blocks
		float rise = 0;
		if (ground != null) {
			net.veloclient.velo.client.lobby.Lobby.Stand step = net.veloclient.velo.client.lobby.Lobby.feet(width, height,
					(x - stand.x()) / stand.pixelsPerBlock());
			rise = step != null ? step.y() - ground.y() : 0;
		}
		long now = System.nanoTime();
		float dt = Math.min(0.1f, (now - stepped) / 1e9f);
		// a quick hop onto each edge instead of a jump cut; standing on the spot it is exact
		climbed += (rise - climbed) * (dt >= 0.1f ? 1f : 1f - (float) Math.exp(-dt * 18f));
		stepped = now;
		feet += climbed;
		int cx = Math.round(x), cy = Math.round(feet - half * size * (float) Math.cos(stand.pitch()));
		net.veloclient.velo.client.gui.window.MenuScene.shadow(context, cx, feet, size, stand.pitch());
		// alive while standing: a slow shift of weight, and your eyes follow the pointer
		float seconds = (System.nanoTime() / 1_000_000L % 3_600_000L) / 1000f;
		float standing = 1 - moving;
		yaw += 4f * (float) Math.sin(seconds * 0.55) * standing;
		float wantYaw = Math.max(-38f, Math.min(38f, (stand.x() - mouseX) / width * 90f)) * standing;
		float wantPitch = Math.max(-18f, Math.min(20f, (mouseY - (feet - 1.6f * size)) / height * 40f)) * standing;
		lookYaw += (wantYaw - lookYaw) * 0.1f;
		lookPitch += (wantPitch - lookPitch) * 0.1f;
		net.veloclient.velo.dev.pets.PetsModule.besideMenuAvatar(net.veloclient.velo.client.util.ClientCompat.currentScreen());
		EntityPreviewWidget.titlePose(walked * 4.4f, moving * 0.55f, lookYaw + 3f * (float) Math.sin(seconds * 0.9) * standing,
				lookPitch + 1.5f * (float) Math.sin(seconds * 1.3) * standing);
		EntityPreviewWidget.tint(net.veloclient.velo.client.lobby.Lobby.figureTint());
		try {
			EntityPreviewWidget.drawStanding(context, cx - size * 2, cy - size * 8 / 5, cx + size * 2, cy + size * 8 / 5, size, yaw,
					stand.pitch());
		} finally {
			EntityPreviewWidget.tint(-1);
			EntityPreviewWidget.titlePoseDone();
		}
	}

	/** Holding the mouse on the free part of the screen turns the camera around you (the launcher's feel). */
	private static void drag(TitleMenu.Env env, int mouseX, int mouseY) {
		long now = System.nanoTime();
		boolean steady = now - dragSeen < 300_000_000L;   // a press that began on another screen isn't ours
		dragSeen = now;
		boolean down = net.veloclient.velo.client.util.Keys.isMouseDown(net.veloclient.velo.client.util.Keys.MOUSE_LEFT);
		if (!down || !steady || !TitleScreenTheme.lobbyShown()) {
			dragging = false;
		} else if (!dragging && !wasDown && free(env, mouseX, mouseY)) {
			dragging = true;
		} else if (dragging && (mouseX != lastX || mouseY != lastY)) {
			int scale = Math.max(1, net.veloclient.velo.client.util.ClientCompat.guiScale());
			net.veloclient.velo.client.lobby.Lobby.drag((mouseX - lastX) * scale, (mouseY - lastY) * scale);
		}
		wasDown = down;
		lastX = mouseX;
		lastY = mouseY;
	}

	/** Nothing to click under the mouse: no button, no panel, no open account list. */
	private static boolean free(TitleMenu.Env env, int mouseX, int mouseY) {
		if (net.veloclient.velo.devbuild.accounts.AccountSwitcher.isOpen()) {
			return false;
		}
		for (int[] panel : PANELS) {
			if (mouseX >= panel[0] && mouseX < panel[0] + panel[2] && mouseY >= panel[1] && mouseY < panel[1] + panel[3]) {
				return false;
			}
		}
		for (ClickableWidget widget : env.buttons()) {
			if (widget.visible && TitleMenu.hovered(mouseX, mouseY, widget)) {
				return false;
			}
		}
		return true;
	}

	/** You with every cosmetic you wear, and your pet (no 3D place to stand in). */
	private static void figure(DrawContext context, int width, int height) {
		int size = Math.max(20, Math.round(height * 0.305f));
		int cx = Math.round(width * 0.6f);
		int middle = Math.round(height * 0.71f) - Math.round(size * 0.9f);
		net.veloclient.velo.dev.pets.PetsModule.besideMenuAvatar(net.veloclient.velo.client.util.ClientCompat.currentScreen());
		EntityPreviewWidget.drawStanding(context, cx - size * 2, middle - size * 8 / 5, cx + size * 2, middle + size * 8 / 5, size, 18f);
	}

	/** A button's words in the player's language, without the dots. */
	private static String words(ClickableWidget widget, String fallback) {
		return widget instanceof HotspotButton ? fallback
				: MenuKit.plainLabel(widget.getMessage().getString(), fallback).replace("...", "").replace("…", "").strip();
	}

	/** A button of the second row: icon and words (either may be missing), centred. */
	private static void small(DrawContext context, TextRenderer renderer, ClickableWidget widget, int x, int y, int w, String picture,
			String words, int white, int mouseX, int mouseY) {
		if (widget == null) {
			return;
		}
		int h = r(44);
		int radius = r(9);
		TitleMenu.deckPlace(widget, x, y, w, h);
		boolean hover = widget.active && TitleMenu.hovered(mouseX, mouseY, widget);
		panel(x, y, w, h, radius);
		Text label = words == null ? null : MenuKit.fit(renderer, font(words, "label"), Math.round(w - m(picture == null ? 16 : 44)));
		PAINT.add(() -> {
			sheet(context, x, y, w, h, radius, hover ? 0x33FFFFFF : 0x8011131A);
			float iconW = picture == null ? 0 : m(20);
			float gap = picture == null || label == null ? 0 : m(9);
			float start = x + (w - iconW - gap - (label == null ? 0 : MenuKit.width(renderer, label))) / 2f;
			if (picture != null) {
				icon(context, picture, start + iconW / 2, y + h / 2f, iconW, white);
			}
			if (label != null) {
				text(context, renderer, label, start + iconW + gap, y + h / 2f, 17, white);
			}
		});
	}

	/** A square icon button. */
	private static void square(DrawContext context, ClickableWidget widget, int x, int y, int size, String picture, int mouseX, int mouseY) {
		if (widget == null) {
			return;
		}
		int radius = r(9);
		TitleMenu.deckPlace(widget, x, y, size, size);
		boolean hover = TitleMenu.hovered(mouseX, mouseY, widget);
		panel(x, y, size, size, radius);
		PAINT.add(() -> {
			sheet(context, x, y, size, size, radius, hover ? 0x33FFFFFF : 0x8011131A);
			icon(context, picture, x + size / 2f, y + size / 2f, m(20), 0xFFFFFFFF);
		});
	}

	private static void server(DrawContext context, TextRenderer renderer, LastServer.Entry last, int x, int y, int w, int h, int accent,
			int white, int mouseX, int mouseY) {
		int radius = r(14);
		int joinW = r(104), joinH = r(44);
		int jx = x + w - r(14) - joinW, jy = y + (h - joinH) / 2;
		TitleMenu.jumpCard.place(jx, jy, joinW, joinH, true);
		float hover = MenuKit.hover(TitleMenu.jumpCard, TitleMenu.hovered(mouseX, mouseY, TitleMenu.jumpCard));
		panel(x, y, w, h, radius);
		Identifier favicon = LastServer.icon();
		int iconSize = r(56);
		int tx = x + r(14) + (favicon == null ? 0 : iconSize + r(14));
		String address = last.address().endsWith(":25565") ? last.address().substring(0, last.address().length() - 6) : last.address();
		Text title = MenuKit.fit(renderer, font(address, "label"), jx - tx - r(12));
		int online = LastServer.online();
		Text join = font("Join", "label");
		PAINT.add(() -> {
			sheet(context, x, y, w, h, radius, 0x8011131A);
			if (favicon != null) {
				TitleMenu.d1Icon(context, favicon, 64, x + r(14) + iconSize / 2f, y + h / 2f, iconSize, 0xFFFFFFFF);
			}
			text(context, renderer, title, tx, y + (online < 0 ? h / 2f : m(31)), 17, white);
			if (online >= 0) {
				VeloDraw.fillCircle(context, tx + m(4), y + m(53), m(4), 0xFF4BE08A);
				text(context, renderer, font(online + " online", "small"), tx + m(15), y + m(53), 14, 0xB0FFFFFF);
			}
			VeloDraw.fillRounded(context, jx, jy, joinW, joinH, r(9), VeloAnim.lerpArgb(0xAD000000 | accent & 0xFFFFFF, 0xF0000000 | accent & 0xFFFFFF, hover));
			float start = jx + (joinW - m(14 + 10) - MenuKit.width(renderer, join)) / 2f;
			icon(context, "play", start + m(7), jy + joinH / 2f, m(18), 0xFFFFFFFF);
			text(context, renderer, join, start + m(24), jy + joinH / 2f, 17, 0xFFFFFFFF);
		});
	}

	private static void song(DrawContext context, TextRenderer renderer, MediaState song, int x, int y, int w, int h, int accent, int white,
			int mouseX, int mouseY) {
		int radius = r(14);
		int pad = r(14);
		int cover = r(64);
		int cy = y + h / 2;
		int side = r(34), main = r(44);
		int nextX = x + w - pad - side;
		int playX = nextX - pad - main;
		int prevX = playX - pad - side;
		TitleMenu.deckPlace(songPrev, prevX, cy - side / 2, side, side);
		TitleMenu.deckPlace(songPlay, playX, cy - main / 2, main, main);
		TitleMenu.deckPlace(songNext, nextX, cy - side / 2, side, side);
		boolean prevHover = TitleMenu.hovered(mouseX, mouseY, songPrev);
		boolean nextHover = TitleMenu.hovered(mouseX, mouseY, songNext);
		int tx = x + pad + cover + pad;
		int tw = prevX - pad - tx;
		panel(x, y, w, h, radius);
		Text title = MenuKit.fit(renderer, font(song.title(), "label"), tw - r(22));
		Text artist = MenuKit.fit(renderer, font(song.artist(), "small"), tw - r(22));
		long now = song.positionNow();
		float progress = song.lengthMs() > 0 ? Math.max(0f, Math.min(1f, now / (float) song.lengthMs())) : 0f;
		Text at = font(NowPlaying.time(now), "small");
		Text length = font(NowPlaying.time(song.lengthMs()), "small");
		PAINT.add(() -> {
			sheet(context, x, y, w, h, radius, 0x8011131A);
			int coverY = y + (h - cover) / 2;
			VeloDraw.fillRounded(context, x + pad, coverY, cover, cover, r(9), 0x26FFFFFF);
			if (CoverArt.has()) {
				CoverArt.draw(context, x + pad, coverY, cover, 1f);
			}
			text(context, renderer, title, tx, y + m(23), 17, white);
			text(context, renderer, artist, tx, y + m(44), 14, 0x99FFFFFF);
			VeloDraw.fillRounded(context, tx, y + m(59), tw, m(4), m(2), 0x2EFFFFFF);
			if (progress > 0) {
				VeloDraw.fillRounded(context, tx, y + m(59), Math.max(m(4), tw * progress), m(4), m(2), 0xFFFFFFFF);
			}
			text(context, renderer, at, tx, y + m(75), 14, 0x80FFFFFF);
			text(context, renderer, length, tx + tw - MenuKit.width(renderer, length), y + m(75), 14, 0x80FFFFFF);
			// three bars that move while it plays
			double t = System.nanoTime() / 1.6e8;
			for (int i = 0; i < 3; i++) {
				float bar = song.playing() ? (float) (7 + 7 * Math.abs(Math.sin(t + i * 1.9))) : 5 + i % 2 * 4;
				VeloDraw.fillRounded(context, tx + tw - m(16) + m(6 * i), y + m(47) - m(bar), m(3), m(bar), m(1), 0xFFFFFFFF);
			}
			VeloDraw.fillRounded(context, prevX, cy - side / 2f, side, side, r(9), prevHover ? 0x40FFFFFF : 0x17FFFFFF);
			VeloDraw.fillRounded(context, nextX, cy - side / 2f, side, side, r(9), nextHover ? 0x40FFFFFF : 0x17FFFFFF);
			VeloDraw.fillRounded(context, playX, cy - main / 2f, main, main, r(9), 0xFFFFFFFF);
			icon(context, "prev", prevX + side / 2f, cy, m(18), 0xFFFFFFFF);
			icon(context, "next", nextX + side / 2f, cy, m(18), 0xFFFFFFFF);
			icon(context, song.playing() ? "pause" : "play", playX + main / 2f, cy, m(20), 0xFF15161B);
		});
	}
}
