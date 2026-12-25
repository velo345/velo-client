package net.veloclient.velo.devbuild.rewind;

import net.veloclient.velo.client.clips.FfmpegTool;
import net.veloclient.velo.client.clips.core.ClipTools;
import net.veloclient.velo.client.util.Keys;
import net.veloclient.velo.devbuild.rewind.studio.Captions;
import net.veloclient.velo.devbuild.rewind.studio.Items;
import net.veloclient.velo.devbuild.rewind.studio.Speech;
import net.veloclient.velo.devbuild.rewind.studio.StudioProject;
import net.veloclient.velo.devbuild.rewind.studio.StudioProject.Item;
import net.veloclient.velo.devbuild.rewind.studio.StudioProject.Kind;
import net.veloclient.velo.devbuild.rewind.studio.TypeStyle;
import net.veloclient.velo.devbuild.rewind.studio.Voices;
import net.veloclient.velo.devbuild.rewind.studio.Voices.Job;
import net.veloclient.velo.devbuild.rewind.studio.Voices.Spoken;
import net.veloclient.velo.devbuild.rewind.studio.Voices.Voice;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/** Voice lines and subtitles: writes them, has them spoken or records them, and keeps words and picture together. */
final class GuiVoice {
	private static Voices voices;
	/** What runs in the background, or the last one with its problem. */
	static volatile Job job;
	static VoiceMic mic;

	private static double micAt;
	private static boolean micPlays;
	private static String micScript = "";

	static String script = "";
	static boolean own;
	private static boolean hearFilm;
	private static double pace = 1;

	private GuiVoice() {
	}

	static synchronized Voices voices() {
		if (voices == null) {
			voices = new Voices(Studio.folder().resolve("voice"), FfmpegTool::binary);
		}
		return voices;
	}

	static boolean busy() {
		Job j = job;
		return j != null && !j.done;
	}

	// ---- work ----

	interface Work {
		/** Runs beside the game; what it gives is run on the game's thread. */
		Runnable run(Voices v, Job j) throws Exception;
	}

	static Job start(Work work) {
		if (busy()) {
			Studio.say("One moment, the last one isn't ready yet");
			return null;
		}
		Job j = new Job();
		job = j;
		Voices v = voices();
		Thread t = new Thread(() -> {
			try {
				Runnable then = work.run(v, j);
				if (then != null && !j.cancelled()) {
					StudioWorld.run(then);
				}
			} catch (Exception e) {
				if (!j.cancelled()) {
					Studio.LOG.warn("Rewind Studio: voice", e);
					j.problem = e.getMessage() == null ? e.toString() : e.getMessage();
				}
			} finally {
				j.done = true;
			}
		}, "Velo Studio voice");
		t.setDaemon(true);
		t.start();
		return j;
	}

	/** Has a text spoken and puts it at a moment; an empty line in the text starts the next clip. */
	static Job speak(String text, String voice, double pace, double at, Consumer<Item> done) {
		StudioProject p = Studio.project;
		return start((v, j) -> {
			List<Spoken> l = new ArrayList<>();
			List<String> parts = new ArrayList<>();
			for (String part : text.strip().split("\\n\\s*\\n")) {
				l.add(v.speak(part.strip(), voice, pace, j));
				parts.add(part.strip());
			}
			return () -> {
				if (same(p)) {
					put(l, parts, voice, 0, at, done);
				}
			};
		});
	}

	// an undo makes the project anew, another file has another place
	private static boolean same(StudioProject p) {
		return Studio.project != null && p != null && (Studio.project == p || Studio.project.items.stream().anyMatch(i -> p.item(i.id) != null) || p.items.isEmpty());
	}

	private static void put(List<Spoken> l, List<String> texts, String voice, int n, double at, Consumer<Item> done) {
		if (n >= l.size()) {
			return;
		}
		Spoken s = l.get(n);
		Studio.add(s.file(), at, false, i -> {
			voice(i, texts.get(n), voice, s.words(), s.guessed());
			Studio.commit();
			if (done != null) {
				done.accept(i);
			}
			put(l, texts, voice, n + 1, i.end() + 0.3, done);
		});
	}

	private static void voice(Item i, String text, String voice, List<Speech.Word> words, boolean guessed) {
		i.speech = new Speech();
		i.speech.text = text;
		i.speech.voice = voice;
		i.speech.words = new ArrayList<>(words);
		i.speech.guessed = guessed;
		if (!text.isBlank()) {
			String t = text.replaceAll("\\s+", " ");
			i.name = t.length() > 40 ? t.substring(0, 40).strip() + "…" : t;
		}
		i.props.base.put("duck", 1.0);
		stretch();
	}

	/** Subtitles that covered everything cover new lines as well. */
	private static void stretch() {
		StudioProject p = Studio.project;
		double end = p.items.stream().filter(i -> i.speech != null).mapToDouble(Item::end).max().orElse(0);
		for (Item i : p.items) {
			if (i.captions != null && i.end() < end && p.free(i.lane, i, i.start, end - i.start)) {
				i.length = end - i.start;
			}
		}
	}

	/** The same line again, with its text or voice changed. */
	static Job again(Item item, String voice) {
		String id = item.id;
		String text = item.speech.text;
		return start((v, j) -> {
			Spoken s = v.speak(text, voice, pace, j);
			double seconds = ClipTools.seconds(FfmpegTool.binary(), s.file().toString());
			return () -> {
				Item i = Studio.project == null ? null : Studio.project.item(id);
				if (i == null) {
					return;
				}
				i.media = s.file().toAbsolutePath().toString();
				i.in = 0;
				i.sourceLength = Math.max(0.1, seconds);
				voice(i, text, voice, s.words(), s.guessed());
				length(i, i.sourceLength / Math.max(0.05, Items.speed(i, 0)));
				Studio.commit();
			};
		});
	}

	/** Writes down what is said in a sound or video. */
	static Job listen(Item item, String ear, Consumer<Item> done) {
		String id = item.id;
		Path f = Studio.media(item.media);
		double from = item.in;
		double to = item.in + Items.sourceSpan(item, item.length);
		return start((v, j) -> {
			List<Speech.Word> words = v.listen(f, from, to, ear, j);
			if (words.isEmpty()) {
				throw new IllegalStateException("Nobody speaks in it, or not clearly enough");
			}
			return () -> {
				Item i = Studio.project == null ? null : Studio.project.item(id);
				if (i == null) {
					return;
				}
				String voice = i.speech == null || i.speech.voice.isBlank() ? "file" : i.speech.voice;
				i.speech = new Speech();
				i.speech.voice = voice;
				i.speech.words = new ArrayList<>(words);
				i.speech.text = Speech.join(words);
				stretch();
				Studio.commit();
				if (done != null) {
					done.accept(i);
				}
			};
		});
	}

	/** Finds the words of a known text in its sound. */
	static Job time(Item item) {
		String id = item.id;
		String text = item.speech.text;
		Path f = Studio.media(item.media);
		return start((v, j) -> {
			Spoken s = text.isBlank() ? null : v.time(f, text, j);
			List<Speech.Word> words = s != null ? s.words() : v.ear() == null ? List.of() : v.listen(f, 0, 0, v.ear(), j);
			return () -> {
				Item i = Studio.project == null ? null : Studio.project.item(id);
				if (i != null && i.speech != null) {
					i.speech.words = new ArrayList<>(words);
					i.speech.guessed = s != null && s.guessed();
					if (s == null) {
						i.speech.text = Speech.join(words);
					}
					Studio.commit();
				}
			};
		});
	}

	// ---- length ----

	/** Another length, on another track if the own one has no room. */
	static void length(Item i, double seconds) {
		StudioProject p = Studio.project;
		i.length = Math.max(0.05, seconds);
		if (i.lane == 0) {
			p.layout();
		} else {
			p.place(i, i.start, i.lane);
		}
	}

	/** Faster or slower, so what is heard now takes this long. */
	static void fit(Item i, double seconds) {
		double span = Items.sourceSpan(i, i.length);
		double speed = Math.max(0.4, Math.min(3, span / Math.max(0.05, seconds)));
		i.props.clear("speed");
		i.props.base.put("speed", speed);
		length(i, span / speed);
	}

	/** Where a line could end: name to seconds from its start. */
	static Map<String, Double> places(Item i) {
		StudioProject p = Studio.project;
		Map<String, Double> m = new LinkedHashMap<>();
		if (Studio.time > i.start + 0.1) {
			m.put("Up to the playhead", Studio.time - i.start);
		}
		p.items.stream().filter(o -> o.speech != null && o != i && o.start > i.start + 0.1).min(Comparator.comparingDouble(o -> o.start))
				.ifPresent(o -> m.put("Up to the next voice", o.start - 0.1 - i.start));
		for (Item o : p.items) {
			if (o.lane == 0 && o != i && o.start <= i.start + 0.05 && o.end() > i.start + 0.1) {
				m.put("Up to the end of the picture here", o.end() - i.start);
			}
		}
		if (p.length() > i.start + 0.1) {
			m.put("Up to the end of the film", p.length() - i.start);
		}
		return m;
	}

	// ---- subtitles ----

	static Item subtitles() {
		return Studio.project.items.stream().filter(i -> i.captions != null).findFirst().orElse(null);
	}

	static Item subtitles(Captions.Style style) {
		StudioProject p = Studio.project;
		Item i = subtitles();
		if (i == null) {
			i = new Item();
			i.kind = Kind.TEXT;
			i.name = "Subtitles";
			i.text = new TypeStyle();
			i.captions = new Captions();
			i.length = Math.max(1, Math.max(p.length(), p.items.stream().filter(o -> o.speech != null).mapToDouble(Item::end).max().orElse(0)));
			i.props.base.put("y", 0.32);
			p.insertFree(i, 0, 1);
			if (style == null) {
				style = Captions.styles().get("Shorts");
			}
		}
		if (style != null) {
			Captions.apply(style, i);
		}
		Studio.commit();
		return i;
	}

	/** Runs with a speech recognition; the first time the user chooses which one to load. */
	static void withEar(Ui ui, double mx, double my, Consumer<String> run) {
		Voices v = voices();
		if (v.ear() != null) {
			run.accept(v.ear());
			return;
		}
		ui.menu(mx, my, 230, List.of(
				Ui.Entry.head("Speech recognition, loaded once, runs on this PC"),
				Ui.Entry.of("star", "Best, 25 languages", v.missingEar(Voices.EAR_BEST) + " MB", true, () -> run.accept(Voices.EAR_BEST)),
				Ui.Entry.of("sound", "Small and fast", v.missingEar(Voices.EAR_SMALL) + " MB", true, () -> run.accept(Voices.EAR_SMALL))));
	}

	/** Subtitles for what is chosen, else for all voices, else for every sound and video. */
	static void automatic(StudioGui gui) {
		List<Item> l = new ArrayList<>(gui.items().stream().filter(i -> hears(i) && i.speech == null).toList());
		if (l.isEmpty() && Studio.project.items.stream().noneMatch(i -> i.speech != null)) {
			l.addAll(Studio.project.items.stream().filter(i -> hears(i) && !i.muted).toList());
		}
		if (l.isEmpty()) {
			if (Studio.project.items.stream().noneMatch(i -> i.speech != null)) {
				Studio.say("Add a voice line, a sound or a video first");
				return;
			}
			gui.select(subtitles(null));
			return;
		}
		withEar(gui.ui, gui.ui.mx, gui.ui.my, ear -> next(gui, l, 0, ear));
	}

	private static void next(StudioGui gui, List<Item> l, int n, String ear) {
		if (n >= l.size()) {
			gui.select(subtitles(null));
			return;
		}
		Item i = l.get(n);
		Path f = Studio.media(i.media);
		double from = i.in;
		double to = i.in + Items.sourceSpan(i, i.length);
		start((v, j) -> {
			List<Speech.Word> words;
			try {
				words = v.listen(f, from, to, ear, j);
			} catch (Exception e) {
				if (j.cancelled() || l.size() == 1) {
					throw e;
				}
				Studio.LOG.warn("Rewind Studio: couldn't listen to {}", f, e);
				words = List.of();
			}
			List<Speech.Word> w = words;
			return () -> {
				j.done = true;
				Item o = Studio.project == null ? null : Studio.project.item(i.id);
				if (o != null && !w.isEmpty()) {
					o.speech = new Speech();
					o.speech.voice = "file";
					o.speech.words = new ArrayList<>(w);
					o.speech.text = Speech.join(w);
				}
				if (Studio.project == null) {
					return;
				}
				if (n + 1 == l.size() && Studio.project.items.stream().noneMatch(x -> x.speech != null)) {
					Studio.say("Nobody speaks in it, or not clearly enough");
					return;
				}
				next(gui, l, n + 1, ear);
			};
		});
	}

	static boolean hears(Item i) {
		return (i.kind == Kind.AUDIO || i.kind == Kind.VIDEO) && i.media != null;
	}

	// ---- the microphone ----

	static void record() {
		if (mic != null) {
			return;
		}
		Studio.play(false);
		micAt = Studio.time;
		micPlays = false;
		micScript = script.strip();
		Studio.quiet = !hearFilm;
		mic = new VoiceMic(voices().root());
	}

	/** Every frame: starts the film when the counting is over, takes the finished recording. */
	static void tick(StudioGui gui) {
		VoiceMic m = mic;
		if (m == null) {
			return;
		}
		if (Studio.project == null) {
			m.stop(false);
		}
		if (m.running() && !micPlays) {
			micPlays = true;
			Studio.play(true);
		}
		if (!m.finished) {
			return;
		}
		mic = null;
		Studio.quiet = false;
		Studio.play(false);
		if (m.problem != null) {
			Studio.say(m.problem);
		}
		Path f = m.file();
		if (f == null || Studio.project == null) {
			return;
		}
		String text = micScript;
		Studio.add(f, micAt, false, i -> {
			i.name = "My voice";
			voice(i, text, "mic", List.of(), true);
			Studio.commit();
			gui.select(i);
			if (!text.isBlank() || voices().ear() != null) {
				time(i);
			}
		});
	}

	/** While recording: the text to read over the picture, the level, how long. */
	static void overlay(StudioGui gui) {
		VoiceMic m = mic;
		double[] v = Studio.view;
		if (m == null || v == null) {
			return;
		}
		Canvas c = gui.c;
		Ui ui = gui.ui;
		double vx = v[0] * c.w;
		double vy = v[1] * c.h;
		double vw = v[2] * c.w;
		double vh = v[3] * c.h;
		double w = Math.min(460, Math.max(220, vw - 40));
		double x = vx + (vw - w) / 2;
		double size = 15;
		List<String> lines = List.of();
		if (!micScript.isEmpty()) {
			lines = c.wrap(micScript, w - 32, size, Canvas.Face.BOLD);
			while (size > 8.5 && lines.size() * size * 1.4 > vh * 0.5) {
				size -= 0.5;
				lines = c.wrap(micScript, w - 32, size, Canvas.Face.BOLD);
			}
		}
		double text = lines.size() * size * 1.4;
		double h = 40 + (lines.isEmpty() ? 0 : text + 12);
		double y = vy + 12;
		c.round(x, y, w, h, 9, 0xD8101014);
		c.outline(x, y, w, h, 9, c.pixel(), 0x30FFFFFF);
		double count = m.countdown();
		boolean on = m.running();
		String state = Double.isNaN(count) ? "Opening the microphone…" : on ? GuiTimeline.label(m.seconds(), 0.1) : "Get ready";
		c.round(x + 14, y + 16, 8, 8, 4, on && ui.now % 1 < 0.6 ? 0xFFFF4B4B : 0x60FF4B4B);
		c.text(state, x + 28, y + 20, 10, on ? Canvas.Face.MONO : Canvas.Face.BOLD, Ui.TEXT);
		double lw = w - 28 - 90 - 150;
		if (lw > 20) {
			c.round(x + 118, y + 18, lw, 4, 2, 0x28FFFFFF);
			double l = Math.min(1, Math.sqrt(m.level()));
			c.round(x + 118, y + 18, Math.max(4, lw * l), 4, 2, l > 0.96 ? 0xFFFF4B4B : ui.accent);
		}
		if (ui.button("mic drop", null, "Discard", x + w - 134, y + 9, 56, 22, false, true)) {
			m.stop(false);
		}
		if (ui.button("mic stop", null, "Done", x + w - 70, y + 9, 56, 22, true, on)) {
			m.stop(true);
		}
		for (int i = 0; i < lines.size(); i++) {
			c.text(lines.get(i), x + 16, y + 44 + (i + 0.5) * size * 1.4, size, Canvas.Face.BOLD, 0xFFFFFFFF);
		}
		if (count > 0) {
			String n = String.valueOf((int) Math.ceil(count));
			double k = 1 - (Math.ceil(count) - count);
			c.middle(n, vx + vw / 2, vy + vh * 0.68, 64, Canvas.Face.BOLD, Ui.alpha(0xFFFFFFFF, Math.min(1, k * 2.5)));
		}
		if (ui.keys.contains(Keys.ESCAPE)) {
			m.stop(false);
		} else if (on && (ui.keys.contains(Keys.SPACE) || ui.keys.contains(Keys.ENTER))) {
			m.stop(true);
		}
	}

	// ---- the voice tab ----

	private static double height = 400;
	private static String chosen;

	static String chosen() {
		if (chosen == null) {
			chosen = voices().last("voice");
			if (chosen.isEmpty()) {
				chosen = Voices.free().get(0).id();
			}
		}
		return chosen;
	}

	static void choose(String id) {
		chosen = id;
		voices().last("voice", id);
	}

	static void tab(StudioGui gui, Rows r, double x, double top, double w, double left) {
		Ui ui = gui.ui;
		Canvas c = gui.c;
		double off = ui.scroll("lib voice", x, top, w, left, height);
		c.clip(x, top, w, left);
		r.at(x + 9, top - off, w - 18, "voice");
		int k = ui.segments("voice how", List.of("Spoken for me", "My own voice"), own ? 1 : 0, r.x, r.y, r.w, 19);
		if (k >= 0) {
			own = k == 1;
		}
		r.gap(25);
		String t = ui.field("voice script", script, own ? "What you want to say. You read it off the picture while recording." : "Write what should be said. An empty line starts a new clip.",
				r.x, r.y, r.w, 96, true, true, 9.5);
		if (t != null) {
			script = t;
		}
		r.gap(101);
		if (own) {
			List<String> mics = new ArrayList<>(List.of("Default"));
			mics.addAll(RewindAudio.micDevices());
			String now = RewindAudio.micDevice == null || RewindAudio.micDevice.isBlank() ? "Default" : RewindAudio.micDevice;
			r.choice("Microphone", now, mics, v -> RewindAudio.micDevice = v.equals("Default") ? "" : v);
			boolean was = ui.changed;
			r.toggle("Hear the film meanwhile", hearFilm, v -> hearFilm = v);
			ui.changed = was;
			if (r.button("mic", "Record from the playhead", true, mic == null)) {
				record();
			}
		} else {
			Voice v = voices().voice(chosen());
			r.pick("Voice", v == null ? "Choose.." : v.name() + ", " + v.language(), () -> pick(ui, GuiVoice::choose));
			boolean was = ui.changed;
			r.number("Pace", pace, 0.5, 2, 0.05, "x", n -> pace = n);
			ui.changed = was;
			boolean can = v != null && !script.isBlank() && !busy();
			if (r.button("sound", "Speak it at the playhead", true, can)) {
				double at = Studio.time;
				load(ui, v, () -> speak(script, v.id(), pace, at, gui::select));
			}
			if (r.button("star", voices().hasKey() ? "ElevenLabs is connected" : "Use my ElevenLabs voices..", false, true)) {
				eleven(ui);
			}
		}
		progress(r, ui, c);
		r.gap(4);
		r.head("Subtitles");
		if (r.button("title", subtitles() == null ? "Automatic subtitles" : "Edit the subtitles", false, !busy())) {
			automatic(gui);
		}
		List<Item> l = Studio.project.items.stream().filter(i -> i.speech != null).sorted(Comparator.comparingDouble(i -> i.start)).toList();
		if (!l.isEmpty()) {
			r.gap(4);
			r.head("Voices in this film");
			for (Item i : l) {
				boolean on = gui.selected.contains(i.id);
				boolean over = ui.over(r.x, r.y, r.w, 27);
				c.round(r.x, r.y, r.w, 27, 5, over || on ? Ui.HOVER : Ui.RAISED);
				if (on) {
					c.outline(r.x, r.y, r.w, 27, 5, 1, Ui.alpha(ui.accent, 0.8));
				}
				c.icon(i.speech.voice.equals("mic") ? "mic" : i.kind == Kind.VIDEO ? "video" : "sound", r.x + 13, r.y + 13.5, 11, Ui.SOFT);
				c.text(c.fit(i.speech.text.isBlank() ? i.name : i.speech.text.replace('\n', ' '), r.w - 32, 8.5, Canvas.Face.TEXT), r.x + 25, r.y + 9, 8.5, Ui.TEXT);
				c.text(c.fit(GuiTimeline.label(i.start, 0.1) + "  " + who(i), r.w - 32, 7.5, Canvas.Face.TEXT), r.x + 25, r.y + 19, 7.5, Ui.DIM);
				if (ui.click("voice line " + i.id, r.x, r.y, r.w, 27)) {
					gui.select(i);
					Studio.seek(i.start);
				}
				r.gap(30);
			}
		}
		height = r.y - top + off + 16;
		c.unclip();
		ui.bars();
	}

	static String who(Item i) {
		if (i.speech.voice.equals("mic")) {
			return "Microphone";
		}
		Voice v = i.speech.voice.contains(":") ? voices().voice(i.speech.voice) : null;
		return v != null ? v.name() : i.speech.voice.startsWith("eleven:") ? "ElevenLabs" : "From the file";
	}

	static void progress(Rows r, Ui ui, Canvas c) {
		Job j = job;
		if (j == null) {
			return;
		}
		if (j.problem != null) {
			r.gap(2);
			for (String l : c.wrap(j.problem, r.w - 16, 8.5, Canvas.Face.TEXT)) {
				c.text(l, r.x, r.y + 7, 8.5, Ui.BAD);
				r.gap(12);
			}
			if (ui.icon("voice problem", "close", r.x + r.w - 14, r.y - 13, 14, false, true, "Hide")) {
				job = null;
			}
			r.gap(2);
			return;
		}
		if (j.done) {
			return;
		}
		c.text(c.fit(j.what, r.w - 20, 8.5, Canvas.Face.TEXT), r.x, r.y + 8, 8.5, Ui.SOFT);
		c.round(r.x, r.y + 18, r.w, 3, 1.5, 0x28FFFFFF);
		double p = j.progress;
		if (p >= 0) {
			c.round(r.x, r.y + 18, Math.max(3, r.w * Math.min(1, p)), 3, 1.5, ui.accent);
		} else {
			double q = 0.5 - 0.5 * Math.cos(ui.now * 2.4);
			c.round(r.x + q * r.w * 0.7, r.y + 18, r.w * 0.3, 3, 1.5, ui.accent);
		}
		if (ui.icon("voice stop", "close", r.x + r.w - 14, r.y + 1, 14, false, true, "Stop")) {
			j.cancel();
		}
		r.gap(27);
	}

	/** Asks before something big is loaded. */
	static void load(Ui ui, Voice v, Runnable run) {
		int mb = v.eleven() ? 0 : voices().missing(v);
		if (mb == 0) {
			run.run();
		} else {
			ui.ask("Load this voice?", v.name() + " needs " + mb + " MB, once. After that it speaks without internet, as much as you like.", "Load", run);
		}
	}

	static void pick(Ui ui, Consumer<String> to) {
		if (voices().hasKey()) {
			Voices v = voices();
			Thread t = new Thread(() -> {
				try {
					v.loadEleven(false);
				} catch (Exception e) {
					Studio.say(e.getMessage());
				}
			}, "Velo Studio voices");
			t.setDaemon(true);
			t.start();
		}
		Map<String, Voice> all = new LinkedHashMap<>();
		Picker p = new Picker("Name or language", all.keySet(), ui, ui.mx, ui.my) {
			@Override
			void chosen(String id) {
				to.accept(all.get(id).id());
			}

			@Override
			String label(String id) {
				Voice v = all.get(id);
				return v.name() + "  " + v.language() + (v.note().isBlank() ? "" : ", " + v.note());
			}

			@Override
			String icon(String id) {
				Voice v = all.get(id);
				return v.id().equals(GuiVoice.chosen()) ? "check" : v.eleven() ? "star" : voices().missing(v) == 0 ? "sound" : "down";
			}

			@Override
			void above(Ui u) {
				// the account's voices arrive a moment later
				for (Voice v : voices().all()) {
					all.putIfAbsent((v.id() + ":" + v.name() + " " + v.language() + " " + v.note()).toLowerCase(Locale.ROOT).replace(' ', '_'), v);
				}
			}
		};
		p.w = 250;
		p.x = Math.max(6, Math.min(p.x, ui.c.w - p.w - 6));
		ui.open(p);
	}

	private static void eleven(Ui ui) {
		Ui.Popup p = new Ui.Popup() {
			private String typed = "";

			@Override
			void draw(Ui u) {
				Canvas c = u.c;
				Voices v = voices();
				c.text("ElevenLabs", x + 16, y + 20, 11, Canvas.Face.BOLD, Ui.TEXT);
				double ty = y + 38;
				for (String l : c.wrap("Speaks with the voices of your own account and uses its credits. The key stays on this PC and is only sent to ElevenLabs.", w - 32, 9, Canvas.Face.TEXT)) {
					c.text(l, x + 16, ty, 9, Ui.SOFT);
					ty += 13;
				}
				ty += 2;
				boolean has = v.hasKey();
				String t = u.field("secret eleven", typed, has ? "Connected. Paste another key to change it" : "Paste your API key", x + 16, ty, w - 32, 22, true);
				if (t != null) {
					typed = t;
				}
				ty += 30;
				List<String> ids = List.copyOf(Voices.MODELS.keySet());
				String now = Voices.MODELS.getOrDefault(v.model(), v.model());
				c.text("Model", x + 16, ty + 10, 9, Ui.SOFT);
				new Rows(u).choice("eleven model", now, List.copyOf(Voices.MODELS.values()), x + 60, ty, w - 76, 20, n -> {
					try {
						v.model(ids.get(List.copyOf(Voices.MODELS.values()).indexOf(n)));
					} catch (Exception e) {
						Studio.say("Couldn't save it: " + e.getMessage());
					}
				});
				if (has && u.button("eleven forget", null, "Forget the key", x + 16, y + h - 34, 90, 22, false, true)) {
					connect(v, "");
				}
				if (u.button("eleven no", null, "Close", x + w - 176, y + h - 34, 76, 22, false, true)) {
					u.close(this);
				}
				if (u.button("eleven yes", null, "Connect", x + w - 92, y + h - 34, 76, 22, true, !typed.isBlank())) {
					connect(v, typed);
					u.close(this);
				}
			}
		};
		p.modal = true;
		p.w = 330;
		p.h = 178;
		p.x = (ui.c.w - p.w) / 2;
		p.y = (ui.c.h - p.h) / 2;
		ui.open(p);
	}

	private static void connect(Voices v, String key) {
		try {
			v.key(key);
		} catch (Exception e) {
			Studio.say("Couldn't save the key: " + e.getMessage());
			return;
		}
		if (!key.isBlank()) {
			start((o, j) -> {
				o.loadEleven(true);
				Studio.say("ElevenLabs is connected, its voices are in the list");
				return null;
			});
		}
	}

	// ---- the inspector's part ----

	/** What a sound or video with a voice in it can do. */
	static void rows(StudioGui gui, Rows r, Item i) {
		Ui ui = gui.ui;
		Canvas c = gui.c;
		if (i.speech == null) {
			if (r.button("title", "Write down what is said", false, !busy())) {
				withEar(ui, r.x, r.y, ear -> listen(i, ear, null));
			}
			progress(r, ui, c);
			return;
		}
		Speech s = i.speech;
		boolean spoken = s.voice.contains(":");
		String t = ui.field("speech " + i.id, s.text, "What is said", r.x, r.y, r.w, 74, true, true, 9.5);
		if (t != null) {
			s.retext(t);
			ui.changed = true;
		}
		r.gap(79);
		if (spoken) {
			Voice v = voices().voice(s.voice);
			r.pick("Voice", v == null ? "ElevenLabs" : v.name(), () -> pick(ui, id -> s.voice = id));
			boolean was = ui.changed;
			r.number("Pace", pace, 0.5, 2, 0.05, "x", n -> pace = n);
			ui.changed = was;
			if (r.button("redo", "Say it again", false, !busy() && v != null && !s.text.isBlank())) {
				load(ui, v, () -> again(i, s.voice));
			}
		}
		if (r.button("timer", "Fit to..", false, true)) {
			List<Ui.Entry> l = new ArrayList<>();
			places(i).forEach((name, seconds) -> l.add(Ui.Entry.of("timer", name, String.format(Locale.ROOT, "%.1f s", seconds), true, () -> {
				fit(i, seconds);
				ui.changed = true;
			})));
			l.add(Ui.Entry.of("undo", "Its own speed", () -> {
				fit(i, Items.sourceSpan(i, i.length));
				ui.changed = true;
			}));
			ui.menu(r.x, r.y - 3, r.w, l);
		}
		if (r.group("Words", false, s.guessed, null)) {
			if (s.guessed) {
				r.note("The times of the words are estimated.");
			}
			if (r.button("target", "Find the exact times", false, !busy())) {
				withEar(ui, r.x, r.y, ear -> {
					if (voices().ear() != null) {
						time(i);
					} else {
						// the first time it also has to be loaded
						String text = s.text;
						listen(i, ear, o -> {
							if (!text.isBlank()) {
								o.speech.words = new ArrayList<>(Speech.fit(text, o.speech.words));
								o.speech.text = text;
							}
							o.speech.voice = s.voice;
							Studio.commit();
						});
					}
				});
			}
			word(ui, r, i);
		}
		if (subtitles() == null && r.button("title", "Add subtitles", false, true)) {
			gui.select(subtitles(null));
		}
		progress(r, ui, c);
	}

	// the word at the playhead: how it is written, when it is said
	private static void word(Ui ui, Rows r, Item i) {
		double src = i.in + Items.sourceSpan(i, Math.max(0, Math.min(i.length, Studio.time - i.start)));
		Speech.Word at = null;
		for (Speech.Word w : i.speech.words) {
			if (at == null || w.from <= src + 0.01) {
				at = w;
			}
		}
		if (at == null) {
			return;
		}
		Speech.Word w = at;
		int n = i.speech.words.indexOf(w);
		r.head("At the playhead");
		r.name("Word", w.text, v -> {
			if (!v.isBlank()) {
				w.text = v.strip().replace(' ', ' ');
				i.speech.text = Speech.join(i.speech.words);
			}
		});
		double before = n > 0 ? i.speech.words.get(n - 1).from + 0.02 : 0;
		double after = n + 1 < i.speech.words.size() ? i.speech.words.get(n + 1).from - 0.02 : Math.max(w.to, i.sourceLength);
		r.number("Begins", w.from, before, Math.max(before, w.to - 0.02), 0.01, "s", v -> w.from = v);
		r.number("Ends", w.to, w.from + 0.02, Math.max(w.from + 0.02, after), 0.01, "s", v -> w.to = v);
		int k = r.buttons("prev", "Before", "next", "After");
		if (k >= 0 && n + k * 2 - 1 >= 0 && n + k * 2 - 1 < i.speech.words.size()) {
			Speech.Word o = i.speech.words.get(n + k * 2 - 1);
			Studio.seek(i.start + (o.from - i.in) / Math.max(0.05, Items.speed(i, 0)) + 0.02);
		}
	}

	/** The subtitles' own page. */
	static void rows(Rows r, Ui ui, Item i) {
		Captions a = i.captions;
		if (r.button("spark", "Style..", true, true)) {
			List<Ui.Entry> l = new ArrayList<>();
			Captions.styles().forEach((name, s) -> l.add(Ui.Entry.of("title", name, s.mode(), true, () -> {
				Captions.apply(s, i);
				ui.changed = true;
			})));
			ui.menu(r.x, r.y - 3, r.w, l);
		}
		r.choice("Words appear", a.mode, Captions.MODES, v -> a.mode = v);
		if (!a.mode.equals("One word")) {
			r.number("Words at once", a.words, 1, 16, 1, "", v -> a.words = (int) Math.round(v));
			r.number("Letters in a row", a.letters, 6, 60, 1, "", v -> a.letters = (int) Math.round(v));
			r.number("Rows", a.rows, 1, 4, 1, "", v -> a.rows = (int) Math.round(v));
		}
		r.choice("Font", i.text.font, net.veloclient.velo.devbuild.rewind.studio.TypeRaster.fonts(), v -> i.text.font = v);
		r.toggle("Capital letters", i.text.upper, v -> i.text.upper = v);
		r.toggle("No commas and dots", a.clean, v -> a.clean = v);
		r.number("Stay after the voice", a.hold, 0, 3, 0.05, "s", v -> a.hold = v);
		r.number("Earlier / later", a.shift, -3, 3, 0.05, "s", v -> a.shift = v);
		Map<String, Integer> lanes = new LinkedHashMap<>();
		lanes.put("All of them", null);
		Studio.project.items.stream().filter(o -> o.speech != null).map(o -> o.lane).distinct().sorted(Comparator.reverseOrder())
				.forEach(n -> lanes.put(n < 0 ? "Sound " + -n : n == 0 ? "Main track" : "Layer " + n, n));
		String now = lanes.entrySet().stream().filter(e -> java.util.Objects.equals(e.getValue(), a.lane)).map(Map.Entry::getKey).findFirst().orElse("All of them");
		r.choice("Voices", now, List.copyOf(lanes.keySet()), v -> a.lane = lanes.get(v));
		if (Studio.project.items.stream().noneMatch(o -> o.speech != null)) {
			r.gap(4);
			r.note("Nothing is said yet. Add a voice in the Voice tab, or choose a sound or video and press \"Write down what is said\".");
		}
	}
}
