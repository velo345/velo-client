package net.veloclient.velo.client.gui.widget;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.narration.NarrationMessageBuilder;
import net.minecraft.client.gui.screen.narration.NarrationPart;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.veloclient.velo.client.schematics.SchematicRaster;
import net.veloclient.velo.client.schematics.SchematicVoxels;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;

/** The selected schematic, large: drag to turn it, scroll to come closer. Drawn off the render thread. */
public final class SchematicViewer extends ClickableWidget {

	private static final ExecutorService WORKER = SchematicPreviews.worker("velo-schematic-viewer", Thread.NORM_PRIORITY - 1);
	/** The last few builds read, so clicking back and forth is instant (worker thread only). */
	private static final Map<String, SchematicVoxels> MODELS = new LinkedHashMap<>(8, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<String, SchematicVoxels> eldest) {
			return size() > 3;
		}
	};
	private static final Identifier TEXTURE = Identifier.of("velo-client", "schematic/viewer");

	/** What a picture shows: a new one is drawn when the wanted differs from the drawn. */
	private record View(String key, float yaw, float pitch, float zoom, int width, int height, int ss) {
	}

	private record Frame(View view, NativeImage image) {
	}

	private Path file;
	private String key = "";
	private float yaw = SchematicRaster.HOME_YAW;
	private float pitch = SchematicRaster.HOME_PITCH;
	private float zoom = 1f;
	private long draggedAt;
	private View asked;
	private View shown;
	private volatile Frame ready;
	private volatile boolean busy;
	private volatile String failedKey;

	public SchematicViewer() {
		super(0, 0, 10, 10, Text.literal("Preview"));
	}

	public void show(SchematicPreviews.Entry entry) {
		String next = entry == null ? "" : entry.file + "|" + entry.stamp;
		if (next.equals(key)) {
			return;
		}
		key = next;
		file = entry == null ? null : entry.file;
		yaw = SchematicRaster.HOME_YAW;
		pitch = SchematicRaster.HOME_PITCH;
		zoom = 1f;
		asked = null;
	}

	@Override
	protected void renderWidget(DrawContext context, int mouseX, int mouseY, float delta) {
		VeloDraw.fillRounded(context, getX(), getY(), getWidth(), getHeight(), 5, VeloStyle.sunken());
		Frame frame = ready;
		if (frame != null) {
			ready = null;
			SchematicPreviews.register(TEXTURE, frame.image());
			shown = frame.view();
		}
		if (file == null) {
			return;
		}
		float scale = SchematicPreviews.pixelsPerUnit();
		int pw = Math.max(1, Math.min(900, Math.round(getWidth() * scale)));
		int ph = Math.max(1, Math.min(900, Math.round(getHeight() * scale)));
		boolean moving = System.nanoTime() - draggedAt < 200_000_000L;
		View wanted = new View(key, yaw, pitch, zoom, pw, ph, moving ? 1 : 2);
		if (!busy && !wanted.equals(asked) && !key.equals(failedKey)) {
			asked = wanted;
			busy = true;
			Path from = file;
			WORKER.submit(() -> draw(from, wanted));
		}
		if (shown != null && shown.key().equals(key)) {
			context.drawTexture(RenderPipelines.GUI_TEXTURED, TEXTURE, getX(), getY(), 0f, 0f, getWidth(), getHeight(), shown.width(),
					shown.height(), shown.width(), shown.height());
		} else {
			String text = key.equals(failedKey) ? "No preview" : "Loading...";
			var font = MinecraftClient.getInstance().textRenderer;
			context.drawTextWithShadow(font, text, getX() + (getWidth() - MinecraftClient.getInstance().textRenderer.getWidth(text)) / 2, getY() + getHeight() / 2 - 4,
					VeloStyle.textFaint());
		}
	}

	private void draw(Path from, View view) {
		try {
			SchematicVoxels voxels = MODELS.get(view.key());
			if (voxels == null) {
				voxels = SchematicVoxels.read(from);
				MODELS.put(view.key(), voxels);
			}
			int[] pixels = SchematicRaster.render(voxels, view.width(), view.height(), view.yaw(), view.pitch(), view.zoom(), false, view.ss());
			ready = new Frame(view, SchematicPreviews.image(pixels, view.width(), view.height()));
		} catch (Exception | OutOfMemoryError e) {
			failedKey = view.key();
		} finally {
			busy = false;
		}
	}

	private void turn(double dx, double dy) {
		yaw += (float) dx * 0.9f;
		pitch = Math.max(-10f, Math.min(89f, pitch + (float) dy * 0.7f));
		draggedAt = System.nanoTime();
	}

	@Override
	public void onClick(Click click, boolean doubled) {
	}

	@Override
	//? if <1.21.5 {
	/*protected void onDrag(double mouseX, double mouseY, double offsetX, double offsetY) {
		turn(offsetX, offsetY);
	}
	*///?} else {
	protected void onDrag(Click click, double offsetX, double offsetY) {
		turn(offsetX, offsetY);
	}
	//?}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		if (!isMouseOver(mouseX, mouseY)) {
			return false;
		}
		zoom = Math.max(0.5f, Math.min(4f, zoom * (verticalAmount > 0 ? 1.15f : 1 / 1.15f)));
		draggedAt = System.nanoTime();
		return true;
	}

	@Override
	protected void appendClickableNarrations(NarrationMessageBuilder builder) {
		builder.put(NarrationPart.TITLE, getMessage());
	}
}
