package net.veloclient.velo.client.voice;

import com.google.gson.JsonObject;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import net.veloclient.velo.client.gui.PlayerHeads;
import net.veloclient.velo.client.gui.title.MenuKit;
import net.veloclient.velo.client.gui.widget.VeloDraw;
import net.veloclient.velo.client.gui.widget.VeloStyle;
import net.veloclient.velo.client.gui.widget.VeloUi;
import net.veloclient.velo.client.keybind.BindingAccess;
import net.veloclient.velo.client.network.SocialClient;
import net.veloclient.velo.client.util.Keys;

import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleConsumer;

/**
 * The voice quick panel (V, rebindable): one small card over the game with what you reach for while playing - your mic
 * level with the sensitivity marker, mute / deafen, 3D or 2D, voice activity or push to talk, the input and output
 * device, and the party with a volume and a mute per player (a speaking player's head glows). "More settings" opens
 * the full {@link VoiceSettingsScreen}. The game keeps running behind it; V again, Escape or a click outside closes it.
 */
public final class VoiceQuickPanel extends Screen {

	private static final int W = 252;
	private static final int PAD = 12;
	private static final float METER_MIN = -80f;
	private static final int MAX_ROWS = 6;

	private final int key;
	private final long openedAt = System.nanoTime();
	/** The panel opens on a key press: the key is still down until it's let go once. */
	private boolean keyDown = true;
	private final List<VeloUi.Hit> hits = new ArrayList<>();
	private final List<Slider> sliders = new ArrayList<>();
	private Slider dragging;
	private int panelX;
	private int panelY;
	private int panelH = 200;
	private String note = "";

	private record Slider(int x, int y, int width, DoubleConsumer set) {
		boolean contains(double mx, double my) {
			return mx >= x - 4 && mx <= x + width + 4 && my >= y - 5 && my <= y + 9;
		}

		void drag(double mx) {
			set.accept(Math.max(0, Math.min(1, (mx - x) / width)));
		}
	}

	public VoiceQuickPanel(int key) {
		super(Text.literal("Voice Chat"));
		this.key = key;
	}

	@Override
	public boolean shouldPause() {
		return false;
	}

	// the world stays visible: no blur or dimming from vanilla
	//? if <26.1 {
	@Override
	public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
	}
	//?} else {
	/*@Override
	public void extractBackground(net.minecraft.client.gui.GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
	}
	*///?}

	@Override
	public void removed() {
		VoiceConfig.get().save();
		super.removed();
	}

	private int width(String s) {
		return MenuKit.width(this.textRenderer, MenuKit.ui(s));
	}

	private void label(DrawContext context, String s, int x, int y, int color) {
		MenuKit.text(context, this.textRenderer, MenuKit.ui(s), x, y, color);
	}

	private int text() {
		return net.veloclient.velo.client.theme.ThemeManager.active().text();
	}

	@Override
	public void render(DrawContext context, int mouseX, int mouseY, float delta) {
		// V again closes it (pressed after it was let go once)
		if (key > 0) {
			boolean down = Keys.isKeyDown(key);
			if (down && !keyDown && System.nanoTime() - openedAt > 150_000_000L) {
				keyDown = true;
				this.close();
				return;
			}
			keyDown = down;
		}
		hits.clear();
		sliders.clear();
		VoiceChat.wantMeter();
		VoiceConfig c = VoiceConfig.get();
		float open = Math.min(1f, (System.nanoTime() - openedAt) / 140_000_000f);
		float ease = 1f - (1f - open) * (1f - open) * (1f - open);
		panelX = (this.width - W) / 2;
		panelY = Math.max(6, (this.height - panelH) / 2);
		context.getMatrices().pushMatrix();
		float slide = Math.round((1f - ease) * 8f);
		context.getMatrices().translate(0f, slide);
		MenuKit.panel(context, panelX, panelY, W, panelH, 10);
		int x = panelX + PAD;
		int w = W - PAD * 2;
		int y = panelY + PAD;

		// header: the icon, the name, the link state
		context.drawTexture(net.minecraft.client.gl.RenderPipelines.GUI_TEXTURED,
				net.veloclient.velo.client.gui.widget.ModuleIcons.textureFor("voice-chat"), x, y - 1, 0f, 0f, 12, 12, 112, 112, 112, 112, text());
		MenuKit.text(context, this.textRenderer, MenuKit.uiBold("Voice Chat"), x + 17, y + 1, text());
		String status = status(c);
		int sw = Math.min(w - 90, width(status));
		String shown = VeloUi.trim(status, sw);
		label(context, shown, x + w - width(shown), y + 1, VeloUi.muted());
		VeloDraw.fillCircle(context, x + w - width(shown) - 6, y + 5, 2.5f, statusColor(c));
		y += 18;

		// your mic: level, the sensitivity marker (drag it when Auto is off), Auto
		String auto = "Auto";
		int aw = VeloUi.pillWidth(auto, c.autoSensitivity ? 1 : 0);
		hits.add(VeloUi.pill(context, x + w - aw, y - 1, aw, 14, auto, c.autoSensitivity ? 1 : 0, mouseX, mouseY, () -> {
			c.autoSensitivity = !c.autoSensitivity;
			if (!c.autoSensitivity) {
				c.threshold = Math.round(VoiceChat.autoThresholdDb());
			}
			c.save();
		}));
		label(context, "Mic", x, y + 2, text());
		int mx = x + 26;
		int mw = w - 26 - aw - 8;
		float threshold = c.autoSensitivity ? VoiceChat.autoThresholdDb() : c.threshold;
		float level = c.muted || c.deafened ? METER_MIN : VoiceChat.inputLevelDb();
		float lf = Math.max(0, Math.min(1, (level - METER_MIN) / -METER_MIN));
		float tf = Math.max(0, Math.min(1, (threshold - METER_MIN) / -METER_MIN));
		int my = y + 3;
		VeloDraw.fillRounded(context, mx, my, mw, 6, 3, VeloUi.withAlpha(0xFFFFFFFF, 0x18));
		int lw = Math.round(mw * lf);
		if (lw > 2) {
			VeloDraw.fillRounded(context, mx, my, lw, 6, 3, level >= threshold ? VoiceState.GREEN : 0xFFE0A040);
		}
		VeloDraw.fillRounded(context, mx + Math.round(mw * tf) - 1, my - 3, 3, 12, 1, c.autoSensitivity ? VeloUi.withAlpha(0xFFFFFFFF, 0x80) : 0xFFFFFFFF);
		if (!c.autoSensitivity) {
			sliders.add(new Slider(mx, my + 1, mw, f -> c.threshold = Math.round(METER_MIN + (float) f * -METER_MIN)));
		}
		y += 18;

		// mute, deafen
		int half = (w - 4) / 2;
		boolean micOff = c.muted && !c.deafened;
		hits.add(VeloUi.pill(context, x, y, half, 18, micOff ? "Unmute" : "Mute", micOff ? 3 : 0, mouseX, mouseY,
				() -> VoiceChat.setMuted(!(c.muted && !c.deafened))));
		hits.add(VeloUi.pill(context, x + w - half, y, half, 18, c.deafened ? "Undeafen" : "Deafen", c.deafened ? 3 : 0, mouseX, mouseY,
				() -> VoiceChat.setDeafened(!c.deafened)));
		y += 22;
		// 3D / 2D and voice activity / push to talk, as two halves each
		y = segmented(context, x, y, w, new String[] {"3D proximity", "Whole party"}, c.proximity ? 0 : 1, mouseX, mouseY,
				i -> VoiceChat.setProximity(i == 0));
		String ptt = "Push to talk" + (BindingAccess.isUnbound(VoiceKeys.PUSH_TO_TALK) ? "" : " (" + BindingAccess.keyText(VoiceKeys.PUSH_TO_TALK) + ")");
		y = segmented(context, x, y, w, new String[] {"Voice activity", ptt}, c.pushToTalk ? 1 : 0, mouseX, mouseY, i -> {
			c.pushToTalk = i == 1;
			c.save();
		});
		y += 2;

		// devices: click to step through them
		y = device(context, x, y, w, "Input", c.inputDevice, AudioIo.cachedInputDevices(), mouseX, mouseY, d -> {
			c.inputDevice = d;
			c.save();
		});
		y = device(context, x, y, w, "Output", c.outputDevice, AudioIo.cachedOutputDevices(), mouseX, mouseY, d -> {
			c.outputDevice = d;
			c.save();
		});
		y += 4;

		// the party: head (glowing while they talk), name, volume, mute
		MenuKit.hairline(context, x, y, w);
		y += 6;
		List<String[]> members = members();
		MenuKit.text(context, this.textRenderer, MenuKit.small("PARTY" + (members.isEmpty() ? "" : "  " + members.size())), x, y, VeloUi.muted());
		y += 12;
		if (members.isEmpty()) {
			label(context, SocialClient.inParty() ? "Nobody else is in your party yet." : "Not in a party - voice starts when you party up.", x, y + 2,
					VeloUi.muted());
			y += 16;
		}
		int shownRows = 0;
		for (String[] m : members) {
			if (shownRows++ >= MAX_ROWS) {
				label(context, "+" + (members.size() - MAX_ROWS) + " more in More settings", x, y + 2, VeloUi.muted());
				y += 14;
				break;
			}
			y = member(context, x, y, w, m[0], m[1], mouseX, mouseY);
		}
		y += 2;

		// More settings
		String more = "More settings  ›";
		int moreW = width(more);
		boolean overMore = VeloUi.inside(mouseX, mouseY, x + w - moreW - 2, y - 2, moreW + 4, 14);
		label(context, more, x + w - moreW, y + 1, overMore ? MenuKit.accentText() : VeloUi.muted());
		hits.add(new VeloUi.Hit(x + w - moreW - 2, y - 2, moreW + 4, 14, () -> this.client.setScreen(new VoiceSettingsScreen(null))));
		if (!note.isEmpty()) {
			label(context, VeloUi.trim(note, w - moreW - 8), x, y + 1, 0xFFFF8A8A);
		}
		y += 12;
		panelH = y + PAD - 2 - panelY;
		context.getMatrices().popMatrix();
	}

	private int segmented(DrawContext context, int x, int y, int w, String[] options, int selected, int mouseX, int mouseY,
			java.util.function.IntConsumer pick) {
		int half = (w - 4) / 2;
		for (int i = 0; i < options.length; i++) {
			int index = i;
			int px = i == 0 ? x : x + w - half;
			hits.add(VeloUi.pill(context, px, y, half, 18, options[i], i == selected ? 1 : 0, mouseX, mouseY, () -> pick.accept(index)));
		}
		return y + 22;
	}

	private int device(DrawContext context, int x, int y, int w, String name, String current, List<String> devices, int mouseX, int mouseY,
			java.util.function.Consumer<String> pick) {
		List<String> all = AudioIo.withDefault(devices);
		int index = Math.max(0, all.indexOf(current == null ? "" : current));
		int lw = 40;
		label(context, name, x, y + 5, VeloUi.muted());
		int bx = x + lw;
		int bw = w - lw;
		boolean hover = VeloUi.inside(mouseX, mouseY, bx, y, bw, 18);
		VeloDraw.fillRounded(context, bx, y, bw, 18, 6, VeloUi.withAlpha(0xFFFFFFFF, hover ? 0x16 : 0x0D));
		VeloDraw.strokeRounded(context, bx, y, bw, 18, 6, VeloUi.withAlpha(0xFFFFFFFF, 0x17));
		label(context, VeloUi.trim(AudioIo.displayName(all.get(index)), bw - 30), bx + 8, y + 5, text());
		VeloDraw.chevron(context, bx + bw - 10, y + 9, 3, 1.5f, 0, text());
		hits.add(new VeloUi.Hit(bx, y, bw, 18, () -> pick.accept(all.get((index + 1) % all.size()))));
		return y + 21;
	}

	private int member(DrawContext context, int x, int y, int w, String uuid, String name, int mouseX, int mouseY) {
		VoiceConfig c = VoiceConfig.get();
		int head = 16;
		int hy = y + 2;
		// speaking glow: a soft accent halo scaled by how loud, then the ring in the state's colour
		int ring = VoiceState.ringColor(uuid);
		if (VoiceState.isSpeaking(uuid)) {
			float lvl = Math.max(0.35f, Math.min(1f, VoiceState.level(uuid)));
			VeloDraw.fillRounded(context, x - 3, hy - 3, head + 6, head + 6, 6, VeloUi.withAlpha(VoiceState.GREEN, Math.round(0x70 * lvl)));
		}
		if (ring != 0) {
			VeloDraw.strokeRounded(context, x - 1, hy - 1, head + 2, head + 2, 4, ring);
		}
		PlayerHeads.draw(context, uuid, name, x, hy, head);
		boolean muted = c.locallyMuted(uuid);
		String muteLabel = muted ? "Unmute" : "Mute";
		int muteW = VeloUi.pillWidth("Unmute", 0);
		int sliderW = 64;
		int nameW = w - head - 6 - sliderW - 28 - muteW - 6;
		MenuKit.text(context, this.textRenderer, MenuKit.uiBold(VeloUi.trim(name, nameW)), x + head + 6, hy + 4, muted ? VeloUi.muted() : text());
		// volume: a short track and the value
		float volume = c.volumeOf(uuid);
		int sx = x + w - muteW - 6 - 28 - sliderW;
		int ty = hy + 6;
		VeloDraw.fillRounded(context, sx, ty, sliderW, 4, 2, VeloUi.withAlpha(0xFFFFFFFF, 0x22));
		int filled = Math.round(sliderW * Math.max(0, Math.min(1, volume / 2f)));
		VeloDraw.fillRounded(context, sx, ty, Math.max(4, filled), 4, 2, VeloStyle.accent());
		VeloDraw.fillCircle(context, sx + filled, ty + 2, 4, 0xFFFFFFFF);
		sliders.add(new Slider(sx, ty, sliderW, f -> c.playerVolume.put(uuid, (float) (Math.round(f * 40) / 20.0))));
		String pct = Math.round(volume * 100) + "%";
		label(context, pct, sx + sliderW + 26 - width(pct), hy + 4, VeloUi.muted());
		hits.add(VeloUi.pill(context, x + w - muteW, hy, muteW, head, muteLabel, muted ? 3 : 0, mouseX, mouseY, () -> toggleMute(uuid, !muted)));
		return y + head + 6;
	}

	private List<String[]> members() {
		JsonObject party = VoiceGame.party();
		String self = VoiceChat.selfUuid();
		List<String[]> members = new ArrayList<>();
		if (party != null && party.has("members")) {
			for (var e : party.getAsJsonArray("members")) {
				JsonObject m = e.getAsJsonObject();
				String uuid = m.get("uuid").getAsString().replace("-", "").toLowerCase();
				if (!uuid.equals(self)) {
					members.add(new String[] {uuid, m.has("name") && !m.get("name").isJsonNull() ? m.get("name").getAsString() : "?"});
				}
			}
		}
		return members;
	}

	private void toggleMute(String uuid, boolean muted) {
		VoiceConfig c = VoiceConfig.get();
		if (muted) {
			c.localMuted.put(uuid, true);
		} else {
			c.localMuted.remove(uuid);
		}
		c.save();
		VoiceModeration.setServerMute(uuid, muted).thenAccept(error -> MinecraftClient.getInstance().execute(() -> note = error == null ? "" : error));
	}

	private static int statusColor(VoiceConfig c) {
		if (!c.enabled) {
			return VoiceState.GREY;
		}
		return switch (VoiceChat.link()) {
			case CONNECTED -> VoiceState.GREEN;
			case CONNECTING -> 0xFFE0A040;
			case ERROR, NO_UDP -> VoiceState.RED;
			default -> VoiceState.GREY;
		};
	}

	private static String status(VoiceConfig c) {
		if (!c.enabled) {
			return "Off";
		}
		return switch (VoiceChat.link()) {
			case CONNECTED -> {
				long rtt = VoiceChat.rttMillis();
				yield rtt >= 0 ? "Connected  " + rtt + " ms" : "Connected";
			}
			case CONNECTING -> "Connecting...";
			case NO_UDP, ERROR -> "Can't connect";
			default -> SocialClient.inParty() ? "Starting..." : "No party";
		};
	}

	// ---- input ----

	@Override
	public boolean mouseClicked(Click click, boolean doubled) {
		for (Slider s : List.copyOf(sliders)) {
			if (s.contains(click.x(), click.y())) {
				dragging = s;
				s.drag(click.x());
				return true;
			}
		}
		for (VeloUi.Hit hit : List.copyOf(hits)) {
			if (hit.contains(click.x(), click.y())) {
				hit.action().run();
				net.veloclient.velo.client.sound.VeloUiSounds.click(1.0f);
				return true;
			}
		}
		if (!VeloUi.inside(click.x(), click.y(), panelX, panelY, W, panelH)) {
			this.close();
			return true;
		}
		return velo$superMouseClicked(click, doubled);
	}

	@Override
	public boolean mouseDragged(Click click, double offsetX, double offsetY) {
		if (dragging != null) {
			for (Slider s : sliders) {
				if (s.x() == dragging.x() && s.y() == dragging.y()) {
					dragging = s;
					break;
				}
			}
			dragging.drag(click.x());
			return true;
		}
		return velo$superMouseDragged(click, offsetX, offsetY);
	}

	@Override
	public boolean mouseReleased(Click click) {
		if (dragging != null) {
			dragging = null;
			VoiceConfig.get().save();
			return true;
		}
		return velo$superMouseReleased(click);
	}

	private boolean velo$superMouseClicked(net.minecraft.client.gui.Click c, boolean d) {
		//? if <1.21.5 {
		/*return super.mouseClicked(c.x(), c.y(), c.button());
		*///?} else {
		return super.mouseClicked(c, d);
		//?}
	}

	private boolean velo$superMouseDragged(net.minecraft.client.gui.Click c, double dx, double dy) {
		//? if <1.21.5 {
		/*return super.mouseDragged(c.x(), c.y(), c.button(), dx, dy);
		*///?} else {
		return super.mouseDragged(c, dx, dy);
		//?}
	}

	private boolean velo$superMouseReleased(net.minecraft.client.gui.Click c) {
		//? if <1.21.5 {
		/*return super.mouseReleased(c.x(), c.y(), c.button());
		*///?} else {
		return super.mouseReleased(c);
		//?}
	}

	//? if <1.21.5 {
	/*@Override
	public boolean mouseClicked(double x, double y, int button) {
		return mouseClicked(new net.veloclient.velo.client.compat.Click(x, y, button), net.veloclient.velo.client.compat.Click.doubled(x, y, button));
	}

	@Override
	public boolean mouseReleased(double x, double y, int button) {
		return mouseReleased(new net.veloclient.velo.client.compat.Click(x, y, button));
	}

	@Override
	public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
		return mouseDragged(new net.veloclient.velo.client.compat.Click(x, y, button), dx, dy);
	}
	*///?}
}
