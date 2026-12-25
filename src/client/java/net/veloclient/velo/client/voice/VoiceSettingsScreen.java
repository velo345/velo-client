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
import net.veloclient.velo.client.gui.window.VeloWindow;
import net.veloclient.velo.client.keybind.BindingAccess;
import net.veloclient.velo.client.network.SocialClient;
import net.veloclient.velo.client.theme.ThemeManager;

import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleConsumer;

/**
 * Party voice settings, Discord-like, in the Velo window look (Classic and Glass): Voice (on/off, 3D or 2D,
 * range, mute/deafen, voice activity or push to talk, the privacy notice), Audio (devices, volumes, sensitivity
 * with a live meter, noise suppression, echo cancellation, mic test) and Players (per-player volume, mute,
 * report).
 */
public final class VoiceSettingsScreen extends VeloWindow {

	private static final String[] TABS = {"Voice", "Audio", "Players"};
	private static final float METER_MIN = -80f;

	private int tab;
	private final List<VeloUi.Hit> hits = new ArrayList<>();
	private final List<Slider> sliders = new ArrayList<>();
	private Slider dragging;
	private String note = "";

	/** A horizontal slider drawn this frame: its track and what it sets (0..1 along the track). */
	private record Slider(int x, int y, int width, DoubleConsumer set) {
		boolean contains(double mx, double my) {
			return mx >= x - 4 && mx <= x + width + 4 && my >= y - 6 && my <= y + 10;
		}

		void drag(double mx) {
			set.accept(Math.max(0, Math.min(1, (mx - x) / width)));
		}
	}

	public VoiceSettingsScreen(Screen parent) {
		super(Text.literal("Voice Chat"), 460, 360);
		returnTo(parent);
	}

	@Override
	protected String[] headerTabs() {
		return TABS;
	}

	@Override
	protected int headerTab() {
		return tab;
	}

	/** Opens on tab {@code index} (0 Voice, 1 Audio, 2 Players). */
	public VoiceSettingsScreen tab(int index) {
		selectHeaderTab(index);
		return this;
	}

	@Override
	protected void selectHeaderTab(int index) {
		tab = index;
		VoiceChat.setMicTest(false);
	}

	@Override
	protected void layoutContent() {
		// drawn and hit-tested by hand
	}

	@Override
	public void removed() {
		VoiceChat.setMicTest(false);
		VoiceConfig.get().save();
		super.removed();
	}

	// ---- drawing helpers ----

	private void label(DrawContext context, String s, int x, int y, int color) {
		MenuKit.text(context, this.textRenderer, MenuKit.ui(s), x, y, color);
	}

	private void bold(DrawContext context, String s, int x, int y, int color) {
		MenuKit.text(context, this.textRenderer, MenuKit.uiBold(s), x, y, color);
	}

	private int width(String s) {
		return this.textRenderer.getWidth(MenuKit.ui(s));
	}

	private int text() {
		return ThemeManager.active().text();
	}

	/** Two or more choices as pills; returns the y below. */
	private int segmented(DrawContext context, int x, int y, String[] options, int selected, int mouseX, int mouseY, java.util.function.IntConsumer pick) {
		int px = x;
		for (int i = 0; i < options.length; i++) {
			int w = width(options[i]) + 18;
			int index = i;
			hits.add(VeloUi.pill(context, px, y, w, 18, options[i], i == selected ? 1 : 0, mouseX, mouseY, () -> pick.accept(index)));
			px += w + 4;
		}
		return y + 24;
	}

	private int toggle(DrawContext context, int x, int y, int w, String name, boolean on, int mouseX, int mouseY, Runnable flip) {
		label(context, name, x, y + 3, text());
		// the shared switch: on the white glass accent its knob turns dark (a white knob vanished there)
		net.veloclient.velo.client.gui.widget.VeloToggle.drawSwitch(context, x + w - 28, y + 1, 28, 14, on ? 1f : 0f, 0f);
		hits.add(new VeloUi.Hit(x, y - 2, w, 18, flip));
		return y + 20;
	}

	private int slider(DrawContext context, int x, int y, int w, String name, String value, float fraction, DoubleConsumer set) {
		label(context, name, x, y, text());
		label(context, value, x + w - width(value), y, VeloUi.muted());
		int ty = y + 14;
		VeloDraw.fillRounded(context, x, ty, w, 4, 2, VeloUi.withAlpha(0xFFFFFFFF, 0x22));
		int filled = Math.round(w * Math.max(0, Math.min(1, fraction)));
		VeloDraw.fillRounded(context, x, ty, Math.max(4, filled), 4, 2, VeloStyle.accent());
		VeloDraw.fillCircle(context, x + filled, ty + 2, 5, 0xFFFFFFFF);
		sliders.add(new Slider(x, ty, w, set));
		return y + 28;
	}

	@Override
	protected void renderContentLayer(DrawContext context, int mouseX, int mouseY, float delta) {
		hits.clear();
		sliders.clear();
		int x = contentX();
		int y = contentY();
		int w = contentWidth();
		switch (tab) {
			case 1 -> audioTab(context, x, y, w, mouseX, mouseY);
			case 2 -> playersTab(context, x, y, w, mouseX, mouseY);
			default -> voiceTab(context, x, y, w, mouseX, mouseY);
		}
		if (!note.isEmpty()) {
			label(context, VeloUi.trim(note, w), x, contentBottom() - 10, 0xFFFF8A8A);
		}
	}

	private void voiceTab(DrawContext context, int x, int y, int w, int mouseX, int mouseY) {
		VoiceConfig c = VoiceConfig.get();
		y = toggle(context, x, y, w, "Party voice (join a party = you're in voice)", c.enabled, mouseX, mouseY, () -> {
			c.enabled = !c.enabled;
			c.save();
			VoiceChat.retryNow();
		});
		int dot = statusColor();
		VeloDraw.fillCircle(context, x + 4, y + 4, 3, dot);
		label(context, VeloUi.trim(statusLine(), w - 12), x + 12, y, VeloUi.muted());
		y += 18;

		bold(context, "Hearing", x, y, text());
		y += 13;
		y = segmented(context, x, y, new String[] {"3D proximity", "Whole party (2D)"}, c.proximity ? 0 : 1, mouseX, mouseY,
				i -> VoiceChat.setProximity(i == 0));
		if (c.proximity) {
			y = slider(context, x, y, w, "Range", Math.round(c.range) + " blocks", (c.range - 8f) / 120f, f -> {
				c.range = 8f + Math.round(f * 120f);
			});
			label(context, VeloUi.trim("Only party members near you are heard, fading with distance; other servers and worlds are silent.", w), x, y - 4,
					VeloUi.muted());
			y += 12;
		}

		bold(context, "Talking", x, y, text());
		y += 13;
		String ptt = "Push to talk" + (BindingAccess.isUnbound(VoiceKeys.PUSH_TO_TALK) ? "" : " (" + BindingAccess.keyText(VoiceKeys.PUSH_TO_TALK) + ")");
		y = segmented(context, x, y, new String[] {"Voice activity", ptt}, c.pushToTalk ? 1 : 0, mouseX, mouseY, i -> {
			c.pushToTalk = i == 1;
			c.save();
		});
		int px = x;
		String mute = c.muted && !c.deafened ? "Unmute" : "Mute";
		int mw = width(mute) + 22;
		hits.add(VeloUi.pill(context, px, y, mw, 18, mute, c.muted && !c.deafened ? 3 : 0, mouseX, mouseY,
				() -> VoiceChat.setMuted(!(c.muted && !c.deafened))));
		px += mw + 4;
		String deaf = c.deafened ? "Undeafen" : "Deafen";
		int dw = width(deaf) + 22;
		hits.add(VeloUi.pill(context, px, y, dw, 18, deaf, c.deafened ? 3 : 0, mouseX, mouseY, () -> VoiceChat.setDeafened(!c.deafened)));
		y += 26;
		y = toggle(context, x, y, w, "Speaking list on the HUD", c.hudList, mouseX, mouseY, () -> {
			c.hudList = !c.hudList;
			c.save();
		});

		int ny = Math.max(y + 4, contentBottom() - 44);
		VeloDraw.fillRounded(context, x, ny - 4, w, 34, 6, VeloUi.withAlpha(0xFFFFFFFF, 0x0A));
		label(context, "Reports can include the last 60 seconds of party voice.", x + 8, ny + 1, text());
		label(context, VeloUi.trim("Voice is encrypted to the Velo relay; it keeps the last minute in memory only, for reports.", w - 16), x + 8, ny + 13,
				VeloUi.muted());
	}

	private void audioTab(DrawContext context, int x, int y, int w, int mouseX, int mouseY) {
		VoiceConfig c = VoiceConfig.get();
		VoiceChat.wantMeter();
		y = devicePicker(context, x, y, w, "Microphone", c.inputDevice, AudioIo.cachedInputDevices(), mouseX, mouseY, d -> {
			c.inputDevice = d;
			c.save();
		});
		y = devicePicker(context, x, y, w, "Speakers / headphones", c.outputDevice, AudioIo.cachedOutputDevices(), mouseX, mouseY, d -> {
			c.outputDevice = d;
			c.save();
		});
		int half = (w - 16) / 2;
		slider(context, x, y, half, "Input volume", Math.round(c.inputVolume * 100) + "%", c.inputVolume / 2f, f -> c.inputVolume = (float) (Math.round(f * 40) / 20.0));
		y = slider(context, x + half + 16, y, half, "Output volume", Math.round(c.outputVolume * 100) + "%", c.outputVolume / 2f,
				f -> c.outputVolume = (float) (Math.round(f * 40) / 20.0));

		// sensitivity: the live level with the threshold marker on it
		float threshold = c.autoSensitivity ? VoiceChat.autoThresholdDb() : c.threshold;
		label(context, "Sensitivity", x, y, text());
		String right = c.autoSensitivity ? "Automatic" : Math.round(c.threshold) + " dB";
		label(context, right, x + w - width(right), y, VeloUi.muted());
		int my = y + 14;
		float level = VoiceChat.inputLevelDb();
		float lf = Math.max(0, Math.min(1, (level - METER_MIN) / -METER_MIN));
		float tf = Math.max(0, Math.min(1, (threshold - METER_MIN) / -METER_MIN));
		VeloDraw.fillRounded(context, x, my, w, 8, 4, VeloUi.withAlpha(0xFFFFFFFF, 0x18));
		int lw = Math.round(w * lf);
		if (lw > 2) {
			VeloDraw.fillRounded(context, x, my, lw, 8, 4, level >= threshold ? VoiceState.GREEN : 0xFFE0A040);
		}
		int tx = x + Math.round(w * tf);
		VeloDraw.fillRounded(context, tx - 1, my - 3, 3, 14, 1, 0xFFFFFFFF);
		if (!c.autoSensitivity) {
			sliders.add(new Slider(x, my + 2, w, f -> c.threshold = Math.round(METER_MIN + (float) f * -METER_MIN)));
		}
		y = my + 16;
		if (!VoiceChat.hasMicrophone()) {
			label(context, "No microphone found - check the device above.", x, y, 0xFFFF8A8A);
			y += 12;
		}
		y = toggle(context, x, y, w, "Automatic sensitivity", c.autoSensitivity, mouseX, mouseY, () -> {
			c.autoSensitivity = !c.autoSensitivity;
			if (!c.autoSensitivity) {
				c.threshold = Math.round(VoiceChat.autoThresholdDb());
			}
			c.save();
		});
		int colW = (w - 16) / 2;
		int rowY = y;
		toggle(context, x, rowY, colW, "Noise suppression", c.noiseSuppression, mouseX, mouseY, () -> {
			c.noiseSuppression = !c.noiseSuppression;
			c.save();
		});
		y = toggle(context, x + colW + 16, rowY, colW, "Echo cancellation", c.echoCancellation, mouseX, mouseY, () -> {
			c.echoCancellation = !c.echoCancellation;
			c.save();
		});
		rowY = y;
		toggle(context, x, rowY, colW, "Hum filter (90 Hz)", c.highPass, mouseX, mouseY, () -> {
			c.highPass = !c.highPass;
			c.save();
		});
		y = toggle(context, x + colW + 16, rowY, colW, "Volume limiter", c.limiter, mouseX, mouseY, () -> {
			c.limiter = !c.limiter;
			c.save();
		});
		y += 4;
		boolean testing = VoiceChat.micTest();
		String test = testing ? "Stop test" : "Test microphone";
		int tw = width(test) + 24;
		hits.add(VeloUi.pill(context, x, y, tw, 18, test, testing ? 3 : 1, mouseX, mouseY, () -> VoiceChat.setMicTest(!VoiceChat.micTest())));
		label(context, VeloUi.trim(testing ? "You hear yourself now (use headphones)." : "Hear yourself through noise suppression and the codec.", w - tw - 10),
				x + tw + 10, y + 5, VeloUi.muted());
	}

	private int devicePicker(DrawContext context, int x, int y, int w, String name, String current, List<String> devices, int mouseX, int mouseY,
			java.util.function.Consumer<String> pick) {
		List<String> all = AudioIo.withDefault(devices);
		int index = Math.max(0, all.indexOf(AudioIo.resolve(current, devices)));
		label(context, name, x, y, text());
		int by = y + 12;
		VeloDraw.fillRounded(context, x, by, w, 20, 6, VeloUi.withAlpha(0xFFFFFFFF, 0x0D));
		VeloDraw.strokeRounded(context, x, by, w, 20, 6, VeloUi.withAlpha(0xFFFFFFFF, 0x17));
		label(context, VeloUi.trim(AudioIo.displayName(all.get(index)), w - 50), x + 10, by + 6, text());
		VeloDraw.chevron(context, x + w - 28, by + 10, 4, 1.5f, 2, text());
		VeloDraw.chevron(context, x + w - 12, by + 10, 4, 1.5f, 0, text());
		hits.add(new VeloUi.Hit(x + w - 36, by, 16, 20, () -> pick.accept(all.get((index - 1 + all.size()) % all.size()))));
		hits.add(new VeloUi.Hit(x, by, w - 36, 20, () -> pick.accept(all.get((index + 1) % all.size()))));
		hits.add(new VeloUi.Hit(x + w - 20, by, 20, 20, () -> pick.accept(all.get((index + 1) % all.size()))));
		return by + 28;
	}

	private void playersTab(DrawContext context, int x, int y, int w, int mouseX, int mouseY) {
		VoiceConfig c = VoiceConfig.get();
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
		if (members.isEmpty()) {
			label(context, "Nobody else is in your party yet.", x, y + 4, VeloUi.muted());
			label(context, "Invite friends to a party and you're all in voice.", x, y + 18, VeloUi.muted());
			return;
		}
		for (String[] m : members) {
			String uuid = m[0];
			int rowH = 40;
			VeloDraw.fillRounded(context, x, y, w, rowH - 4, 6, VeloUi.withAlpha(0xFFFFFFFF, 0x0A));
			int ring = VoiceState.ringColor(uuid);
			if (ring != 0) {
				VeloDraw.fillRounded(context, x + 5, y + 5, 26, 26, 5, ring);
			}
			PlayerHeads.draw(context, uuid, m[1], x + 7, y + 7, 22);
			VoiceState.Status status = VoiceState.state(uuid);
			bold(context, VeloUi.trim(m[1], 110), x + 38, y + 7, text());
			label(context, VoiceState.label(status), x + 38, y + 20, VeloUi.muted());
			float volume = c.volumeOf(uuid);
			int sx = x + 160;
			int sw = w - 160 - 150;
			slider(context, sx, y + 3, sw, "Volume", Math.round(volume * 100) + "%", volume / 2f, f -> c.playerVolume.put(uuid, (float) (Math.round(f * 40) / 20.0)));
			boolean muted = c.locallyMuted(uuid);
			int bx = x + w - 142;
			hits.add(VeloUi.pill(context, bx, y + 9, 66, 18, muted ? "Unmute" : "Mute", muted ? 3 : 0, mouseX, mouseY, () -> toggleMute(uuid, !muted)));
			hits.add(VeloUi.pill(context, bx + 70, y + 9, 66, 18, "Report", 0, mouseX, mouseY,
					() -> this.client.setScreen(new VoiceReportScreen(this, uuid, m[1]))));
			y += rowH;
			if (y > contentBottom() - 50) {
				break;
			}
		}
		label(context, VeloUi.trim("Mute: you never hear them, in any party - they aren't told.", w),
				x, contentBottom() - 24, VeloUi.muted());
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

	private int statusColor() {
		return switch (VoiceChat.link()) {
			case CONNECTED -> VoiceState.GREEN;
			case CONNECTING -> 0xFFE0A040;
			case ERROR, NO_UDP -> VoiceState.RED;
			default -> VoiceState.GREY;
		};
	}

	private String statusLine() {
		VoiceConfig c = VoiceConfig.get();
		if (!c.enabled) {
			return "Voice is off";
		}
		return switch (VoiceChat.link()) {
			case CONNECTED -> {
				long rtt = VoiceChat.rttMillis();
				int mates = VoiceChat.connectedMates();
				yield "Connected" + (rtt >= 0 ? " - " + rtt + " ms" : "") + " - " + mates + (mates == 1 ? " other in voice" : " others in voice");
			}
			case CONNECTING -> "Connecting...";
			case NO_UDP, ERROR -> VoiceChat.lastError() == null ? "Can't connect" : VoiceChat.lastError();
			default -> SocialClient.inParty() ? "Starting..." : "Not in a party - voice starts when you party up";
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
				return true;
			}
		}
		return super.mouseClicked(click, doubled);
	}

	@Override
	public boolean mouseDragged(Click click, double offsetX, double offsetY) {
		if (dragging != null) {
			// the slider list is rebuilt each frame; find the one at the same place
			for (Slider s : sliders) {
				if (s.x() == dragging.x() && s.y() == dragging.y()) {
					dragging = s;
					break;
				}
			}
			dragging.drag(click.x());
			return true;
		}
		return super.mouseDragged(click, offsetX, offsetY);
	}

	@Override
	public boolean mouseReleased(Click click) {
		if (dragging != null) {
			dragging = null;
			VoiceConfig.get().save();
			return true;
		}
		return super.mouseReleased(click);
	}
}
