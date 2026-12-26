package net.veloclient.velo.devbuild.rewind;

//? if >=1.21.11 {
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.veloclient.velo.client.gui.title.MenuKit;
import net.veloclient.velo.client.util.ClientCompat;
import net.veloclient.velo.client.util.Keys;

import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/** The window of Rewind Studio: hands input to {@link StudioGui} and puts what it draws on the screen. */
public final class StudioScreen extends Screen {

	/** One picture on the GPU with the name the GUI renderer finds it by. */
	private static final class Handle {
		final Identifier id;
		final StudioPass.Picture picture = new StudioPass.Picture();
		int w;
		int h;

		Handle(Identifier id) {
			this.id = id;
		}
	}

	private static final ArrayDeque<Identifier> IDS = new ArrayDeque<>();
	private static final List<Handle> GONE = new ArrayList<>();
	private static int made;

	private static final class Paint extends Canvas {
		DrawContext g;

		@Override
		void submit(Page page, float[] xy, float[] uv, int[] colors, int quads, float x0, float y0, float x1, float y1) {
			if (page.dirty || page.handle == null) {
				page.handle = upload(page.handle, page.image);
				page.dirty = false;
			}
			net.veloclient.velo.client.gui.widget.MeshPainter.quads(g, ((Handle) page.handle).id, xy, uv, colors, quads, x0, y0, x1, y1);
		}

		@Override
		void submitPicture(Object picture, float[] xy, float[] uv, int[] colors, float x0, float y0, float x1, float y1) {
			net.veloclient.velo.client.gui.widget.MeshPainter.quads(g, ((Handle) picture).id, xy, uv, colors, colors.length / 4, x0, y0, x1, y1);
		}

		@Override
		Object upload(Object old, BufferedImage image) {
			Handle h = (Handle) old;
			if (h != null && (h.w != image.getWidth() || h.h != image.getHeight())) {
				free(h);
				h = null;
			}
			boolean fresh = h == null;
			if (fresh) {
				h = new Handle(IDS.isEmpty() ? Identifier.of("velo-client", "textures/effect/velo_studio_gui_" + made++ + ".png") : IDS.poll());
				h.w = image.getWidth();
				h.h = image.getHeight();
			}
			h.picture.put(image, false);
			if (fresh) {
				StudioPass.gui(h.id, h.picture);
			}
			return h;
		}

		@Override
		void free(Object picture) {
			// this frame may still draw it
			if (picture != null) {
				GONE.add((Handle) picture);
			}
		}

		@Override
		void layer() {
			//? if <26.1 {
			g.createNewRootLayer();
			//?} else {
			/*g.nextStratum();
			*///?}
		}
	}

	private static final class Hands implements Ui.Host {
		@Override
		public String paste() {
			return MinecraftClient.getInstance().keyboard.getClipboard();
		}

		@Override
		public void copy(String text) {
			MinecraftClient.getInstance().keyboard.setClipboard(text);
		}

		@Override
		public boolean glass() {
			return net.veloclient.velo.client.gui.widget.VeloStyle.glass();
		}

		@Override
		public int tint(int argb) {
			return net.veloclient.velo.client.gui.glass.GlassPrefs.tint(argb);
		}

		@Override
		public double radius(double base) {
			return net.veloclient.velo.client.gui.glass.GlassPrefs.radius((float) base);
		}

		@Override
		public int accent() {
			return MenuKit.accent();
		}

		@Override
		public int onAccent() {
			return MenuKit.onAccent();
		}
	}

	private static StudioGui gui;
	private static Paint paint;
	/** The studio is what the player is in: other screens the replayed world wants to show stay away. */
	private static boolean staying;
	private static Screen parent;
	private static boolean leaving;
	private static int failures;

	public StudioScreen() {
		super(Text.literal("Rewind Studio"));
	}

	/** Opens the studio, on its start page when nothing is being edited. */
	public static void show(Screen from) {
		parent = from;
		MinecraftClient client = MinecraftClient.getInstance();
		client.setScreen(new StudioScreen());
	}

	/** With a recording, straight into the editor. */
	public static void show(Screen from, Path recording) {
		Studio.openRecording(recording);
		show(from);
	}

	/** The pictures of the open editor, or null. */
	static GuiThumbs thumbs() {
		return gui == null ? null : gui.thumbs;
	}

	static StudioGui gui() {
		if (gui == null) {
			paint = new Paint();
			gui = new StudioGui(paint, new Hands());
			gui.leave = () -> leaving = true;
		}
		return gui;
	}

	static boolean showing() {
		return ClientCompat.currentScreen() instanceof StudioScreen;
	}

	/** Which screen comes up instead of {@code next}. */
	public static Screen instead(Screen next) {
		if (!staying || next instanceof StudioScreen) {
			return next;
		}
		return ClientCompat.currentScreen() instanceof StudioScreen s ? s : new StudioScreen();
	}

	/** The game's own bars, chat and toasts would lie over the picture. */
	public static boolean hidesHud() {
		return staying || Studio.project != null;
	}

	private static void leave() {
		staying = false;
		Studio.close();
		gui.dispose();
		gui = null;
		MinecraftClient client = MinecraftClient.getInstance();
		Screen to = parent;
		parent = null;
		if (RewindPlayer.current() != null) {
			RewindPlayer.leave(to != null ? to : new net.minecraft.client.gui.screen.TitleScreen());
			return;
		}
		client.setScreen(to == null && !ClientCompat.inWorld() ? new net.minecraft.client.gui.screen.TitleScreen() : to);
	}

	@Override
	public boolean shouldPause() {
		return false;
	}

	@Override
	public boolean shouldCloseOnEsc() {
		return false;
	}

	@Override
	protected void init() {
		staying = true;
		gui().home.refresh();
	}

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
	public void render(DrawContext context, int mouseX, int mouseY, float delta) {
		if (!staying) {
			return;
		}
		for (Handle h : GONE) {
			h.picture.close();
			IDS.add(h.id);
		}
		GONE.clear();
		StudioGui g = gui();
		paint.g = context;
		if (!g.ui.testing) {
			g.ui.shift = Keys.isKeyDown(Keys.LEFT_SHIFT) || Keys.isKeyDown(Keys.RIGHT_SHIFT);
			g.ui.ctrl = Keys.isKeyDown(Keys.LEFT_CONTROL) || Keys.isKeyDown(Keys.RIGHT_CONTROL);
		}
		float k = 1f / ClientCompat.guiScale();
		context.getMatrices().pushMatrix();
		context.getMatrices().scale(k, k);
		long from = System.nanoTime();
		try {
			g.frame(ClientCompat.framebufferWidth(), ClientCompat.framebufferHeight(), StudioTest.clock() / 1e9);
			StudioTest.pointer(context);
			failures = 0;
		} catch (RuntimeException | LinkageError | StackOverflowError e) {
			// never the whole game: start the window over, and close it when that doesn't help
			Studio.failed("editor", e);
			g.recover();
			if (++failures > 30) {
				Studio.LOG.error("Rewind Studio: the editor keeps failing, closing it");
				leaving = true;
			}
		} finally {
			context.getMatrices().popMatrix();
			paint.g = null;
			StudioTest.painted(System.nanoTime() - from);
		}
		if (leaving) {
			leaving = false;
			// between two frames: the rest of this one still needs the world
			MinecraftClient client = MinecraftClient.getInstance();
			java.util.concurrent.CompletableFuture.runAsync(() -> client.execute(() -> {
				if (gui != null) {
					leave();
				}
			}));
			return;
		}
	}

	private static void at(double x, double y) {
		Ui u = gui().ui;
		if (!u.testing && u.c.s > 0) {
			double k = ClientCompat.guiScale() / u.c.s;
			u.mx = x * k;
			u.my = y * k;
		}
	}

	private static int button(int b) {
		return b == Keys.MOUSE_LEFT ? 0 : b == Keys.MOUSE_RIGHT ? 1 : b == Keys.MOUSE_MIDDLE ? 2 : -1;
	}

	@Override
	public void mouseMoved(double mouseX, double mouseY) {
		at(mouseX, mouseY);
	}

	@Override
	public boolean mouseClicked(Click click, boolean doubled) {
		at(click.x(), click.y());
		int b = button(click.button());
		if (b >= 0) {
			Ui u = gui().ui;
			u.down[b] = true;
			u.pressed[b] = true;
			u.doubled = doubled;
		}
		return true;
	}

	@Override
	public boolean mouseDragged(Click click, double dx, double dy) {
		at(click.x(), click.y());
		return true;
	}

	@Override
	public boolean mouseReleased(Click click) {
		at(click.x(), click.y());
		int b = button(click.button());
		if (b >= 0) {
			gui().ui.down[b] = false;
			gui().ui.released[b] = true;
		}
		return true;
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
		at(mouseX, mouseY);
		gui().ui.wheel += vertical != 0 ? vertical : horizontal;
		return true;
	}

	@Override
	public boolean keyPressed(net.minecraft.client.input.KeyInput input) {
		gui().ui.keys.add(input.key());
		return true;
	}

	//? if <26.1 {
	@Override
	public boolean charTyped(net.minecraft.client.input.CharInput input) {
		gui().ui.typed.appendCodePoint(input.codepoint());
		return true;
	}

	@Override
	public void onFilesDropped(List<Path> paths) {
		files(paths);
	}
	//?} else {
	/*@Override
	public boolean charTyped(net.minecraft.client.input.CharacterEvent input) {
		gui().ui.typed.appendCodePoint(input.codepoint());
		return true;
	}

	@Override
	public void onFilesDrop(List<Path> paths) {
		files(paths);
	}
	*///?}

	private static void files(List<Path> paths) {
		if (Studio.project == null) {
			gui().home.files(paths);
		} else {
			gui().files(paths);
		}
	}
}
//?}
