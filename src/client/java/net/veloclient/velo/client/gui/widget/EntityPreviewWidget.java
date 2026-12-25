package net.veloclient.velo.client.gui.widget;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.narration.NarrationMessageBuilder;
import net.minecraft.client.gui.widget.ClickableWidget;
//? if <26.1 {
//? if >=1.21.5 {
import net.minecraft.client.render.entity.EntityRenderManager;
//?}
import net.minecraft.client.render.entity.EntityRenderer;
//? if >=1.21.5 {
import net.minecraft.client.render.entity.state.EntityRenderState;
//?}
//? if >=1.21.5 {
import net.minecraft.client.render.entity.state.LivingEntityRenderState;
//?}
import net.minecraft.entity.EntityPose;
//?} else {
/*import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.world.entity.Pose;
*///?}
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.text.Text;
import net.veloclient.velo.client.theme.Theme;
import net.veloclient.velo.client.theme.ThemeManager;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Live 3D preview of the local player inside a GUI panel - the Store's
 * "try before you buy" view (design spec's cosmetics store). Renders the
 * real equipped gear, skin, and - whichever cape {@link
 * net.veloclient.velo.client.cosmetics.CapeManager}'s preview override
 * currently points at - through vanilla's own entity renderer (including
 * Wavey Capes' fallback and this mod's own {@code CapeFeatureRenderer}), so
 * everything looks exactly as it would in-world, animation included.
 *
 * <p>This does *not* go through vanilla's own {@code InventoryScreen}
 * preview helper ({@code drawEntity}/{@code
 * extractEntityInInventoryFollowsMouse}) - real bytecode-level inspection
 * (this codebase has no decompiled Minecraft source available, so this was
 * read directly from the compiled class, not guessed) showed that helper
 * computes its "look at cursor" body yaw as {@code atan((centerX - mouseX)
 * / 40) * 20 degrees} - and since {@code atan} asymptotically caps at ±90°
 * *no matter how large its input gets*, the resulting yaw can never exceed
 * roughly ±31°, confirmed by real in-game testing (topped out around 45°,
 * the same ballpark) - not far enough to ever show the back of the player,
 * where a cape actually is, regardless of how far you drag. So this
 * replicates that helper's own internals directly (same public APIs it
 * itself calls under the hood: {@code EntityRenderDispatcher.getRenderer}
 * + {@code EntityRenderer.getAndUpdateRenderState} to build the render
 * state, {@code DrawContext.addEntity} to actually draw it) but with a
 * plain, *uncapped* body yaw driven by drag distance instead of that
 * bounded arctangent - a full turn is just a longer drag, same feel as the
 * launcher's own free-spinning viewer.
 *
 * <p>Opened from the title screen (before any world is joined) there is no
 * {@link PlayerEntity}; then it draws {@link MenuAvatar} - your skin and
 * cosmetics on a bare render state - unless a fallback picture was given.
 */
public final class EntityPreviewWidget extends ClickableWidget {
	/** Hidden while the real player stands there instead. */
	public void show(boolean shown) {
		this.visible = shown;
	}


	private static final float DEGREES_PER_DRAG_PIXEL = 0.6f;
	private static final float MIN_ZOOM = 0.6f;
	private static final float MAX_ZOOM = 2.2f;

	/** 180 by default so the cape - the entire point of this preview - is what you see first, not vanilla's own front-facing default. */
	private float yawDegrees = 180f;
	private float zoom = 1f;
	private double lastDragX;
	private boolean dragging;
	/** Wings to show on this preview (Store cards), or null for what you really wear. */
	private java.util.function.Supplier<net.veloclient.velo.client.cosmetics.wings.WingsPreview.Tag> wings;
	/** Degrees per second the preview turns by itself (0 = only by dragging). */
	private float spin;
	/** Shown instead of "join a world" when there's no player to render (title screen). */
	private java.util.function.Supplier<net.minecraft.util.Identifier> fallbackImage;
	private long lastFrameNanos;
	private boolean stage = true;

	public EntityPreviewWidget(int x, int y, int width, int height) {
		super(x, y, width, height, Text.literal("Preview"));
	}

	/** Shows these wings on this preview only (each preview animates on its own). */
	public EntityPreviewWidget wings(java.util.function.Supplier<net.veloclient.velo.client.cosmetics.wings.WingsPreview.Tag> wings) {
		this.wings = wings;
		return this;
	}

	/** Turns slowly by itself; dragging still works. */
	public EntityPreviewWidget spin(float degreesPerSecond, float startYaw) {
		this.spin = degreesPerSecond;
		this.yawDegrees = startYaw;
		return this;
	}

	public EntityPreviewWidget fallbackImage(net.minecraft.util.Identifier image) {
		this.fallbackImage = image == null ? null : () -> image;
		return this;
	}

	public EntityPreviewWidget fallbackImage(java.util.function.Supplier<net.minecraft.util.Identifier> image) {
		this.fallbackImage = image;
		return this;
	}

	/** Draw without the default stage background (when the caller draws its own). */
	/** Starting zoom (scroll still changes it). */
	public EntityPreviewWidget zoom(float value) {
		this.zoom = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, value));
		return this;
	}

	/** Locker "Armor" switch: previews show the player without the armour they wear (just skin + cosmetics). */
	public static boolean hideArmor;

	/**
	 * The local player as a small doll inside (x1, y1)-(x2, y2) in GUI coordinates (HUD Mini Player): the same pipeline as
	 * this preview, so skin, armour and every Velo cosmetic show exactly as in-world. The box is mapped through the current
	 * pose by hand, since the entity is a picture-in-picture element that ignores it (scaled HUD elements).
	 */
	/** How much of the player's real head tilt (looking up / down) the doll copies, 0..1 - Mini Player's "Head Tilt". */
	private static float dollPitch = 1f;

	public static void drawDoll(DrawContext context, int x1, int y1, int x2, int y2, int size, float yawDegrees, float headTilt) {
		dollPitch = Math.max(0f, Math.min(1f, headTilt));
		try {
			drawDoll(context, x1, y1, x2, y2, size, yawDegrees);
		} finally {
			dollPitch = 1f;
		}
	}

	public static void drawDoll(DrawContext context, int x1, int y1, int x2, int y2, int size, float yawDegrees) {
		var player = MinecraftClient.getInstance().player;
		if (player == null) {
			return;
		}
		//? if >=1.21.5 {
		var pose = context.getMatrices();
		org.joml.Vector2f a = pose.transformPosition(x1, y1, new org.joml.Vector2f());
		org.joml.Vector2f b = pose.transformPosition(x2, y2, new org.joml.Vector2f());
		size = Math.max(1, Math.round(size * pose.m00()));
		x1 = Math.round(a.x);
		y1 = Math.round(a.y);
		x2 = Math.round(b.x);
		y2 = Math.round(b.y);
		//?}
		// A HUD element scaled or squeezed to nothing (or a tiny window) gives an empty or inverted box; the picture-in-
		// picture texture is made from it and a negative size crashes the game with OpenGL error 1281 (VELO-232).
		if (x2 - x1 < 2 || y2 - y1 < 2) {
			return;
		}
		boolean armor = hideArmor;
		hideArmor = false;
		try {
			drawRotatableEntity(context, x1, y1, x2, y2, size, yawDegrees, player, null, false);
		} finally {
			hideArmor = armor;
		}
	}

	/** False where the game can't draw a player without a world (1.21.1, 1.21.4). */
	//? if >=1.21.5 {
	public static final boolean STANDING = true;
	//?} else {
	/*public static final boolean STANDING = false;
	*///?}

	/** You without a world (title screen), with every cosmetic you wear. One per screen. */
	public static void drawStanding(DrawContext context, int x1, int y1, int x2, int y2, int size, float yawDegrees) {
		drawMenuAvatar(context, x1, y1, x2, y2, size, yawDegrees, null, false);
	}

	/** {@link #drawStanding}, seen from a camera that looks down by {@code pitch} radians. */
	public static void drawStanding(DrawContext context, int x1, int y1, int x2, int y2, int size, float yawDegrees, float pitch) {
		menuPitch = pitch;
		try {
			drawMenuAvatar(context, x1, y1, x2, y2, size, yawDegrees, null, false);
		} finally {
			menuPitch = 0;
		}
	}

	private static float menuPitch;

	// a figure standing in the title screen's place takes its light: the picture it is drawn into is laid down in this colour
	private static final java.util.Map<Object, Integer> TINTS = new java.util.WeakHashMap<>();
	private static int figureTint = -1;

	/** ARGB multiplied over the standing figures drawn from here on; -1: as lit as in a menu. */
	public static void tint(int argb) {
		figureTint = argb;
	}

	/** The colour the picture of {@code renderState} is laid down in (see PipTintMixin). */
	public static int tintOf(Object renderState) {
		return TINTS.getOrDefault(renderState, -1);
	}

	/** The title screen's player: stride and limb swing for the walk-in, and where the head looks. */
	private static float walkPos, walkAmp, headYaw, headPitch;
	private static boolean posed;

	public static void titlePose(float stride, float swing, float yaw, float pitch) {
		walkPos = stride;
		walkAmp = swing;
		headYaw = yaw;
		headPitch = pitch;
		posed = true;
	}

	public static void titlePoseDone() {
		posed = false;
	}

	/** Your player in a module preview box, standing and sized like this widget's; {@code hurtPulse} as {@link #hurtPulse()}. */
	public static void drawPreviewDoll(DrawContext context, int x, int y, int width, int height, boolean hurtPulse) {
		hurtNow = hurtPulse && System.currentTimeMillis() % 1400 < 350;
		try {
			drawDoll(context, x, y, x + width, y + height, Math.round(Math.min(width, height) * 2 / 5f), 20f);
		} finally {
			hurtNow = false;
		}
	}

	/** Flashes the hurt tint now and then (the Hit Color module's preview shows its colour on you). */
	private boolean hurtPulse;
	private static boolean hurtNow;

	public EntityPreviewWidget hurtPulse() {
		this.hurtPulse = true;
		return this;
	}

	public EntityPreviewWidget noStage() {
		this.stage = false;
		return this;
	}

	@Override
	protected void renderWidget(DrawContext context, int mouseX, int mouseY, float delta) {
		Theme theme = ThemeManager.active();
		if (stage) {
			VeloCapeTile.drawStage(context, getX(), getY(), getWidth(), getHeight(), 0f, false);
		}
		long now = System.nanoTime();
		float dt = lastFrameNanos == 0 ? 0 : Math.min(0.1f, (now - lastFrameNanos) / 1e9f);
		lastFrameNanos = now;
		if (spin != 0 && !dragging) {
			yawDegrees += spin * dt;
		}

		PlayerEntity player = MinecraftClient.getInstance().player;
		net.minecraft.util.Identifier fallback = player == null && fallbackImage != null ? fallbackImage.get() : null;
		if (fallback != null) {
			int side = Math.min(getWidth(), getHeight()) - 8;
			int w = side * 4 / 3 > getWidth() - 8 ? getWidth() - 8 : side * 4 / 3;
			int h = w * 3 / 4;
			context.drawTexture(net.minecraft.client.gl.RenderPipelines.GUI_TEXTURED, fallback, getX() + (getWidth() - w) / 2,
					getY() + (getHeight() - h) / 2, 0f, 0f, w, h, w, h, w, h);
			return;
		}
		int x1 = getX() + 4;
		int y1 = getY() + 4;
		int x2 = getX() + getWidth() - 4;
		int y2 = getY() + getHeight() - 4;
		int size = Math.round(Math.min(getWidth(), getHeight()) * 2 / 5f * zoom);
		// The entity is drawn as its own picture-in-picture element, which ignores the GUI pose: map the box (dense Velo
		// windows, the window open animation) by hand.
		//? if >=1.21.5 {
		var pose = context.getMatrices();
		org.joml.Vector2f a = pose.transformPosition(x1, y1, new org.joml.Vector2f());
		org.joml.Vector2f b = pose.transformPosition(x2, y2, new org.joml.Vector2f());
		size = Math.max(1, Math.round(size * pose.m00()));
		x1 = Math.round(a.x);
		y1 = Math.round(a.y);
		x2 = Math.round(b.x);
		y2 = Math.round(b.y);
		//?}
		if (x2 - x1 < 2 || y2 - y1 < 2) {
			return;   // too small a window: an empty or inverted box would make a negative-size texture (VELO-232)
		}

		if (player == null) {
			// No world yet (title screen): your skin and cosmetics on a bare render state.
			drawMenuAvatar(context, x1, y1, x2, y2, size, yawDegrees, wings == null ? null : wings.get(), wings != null);
		} else {
			hurtNow = hurtPulse && System.currentTimeMillis() % 1400 < 350;
			drawRotatableEntity(context, x1, y1, x2, y2, size, yawDegrees, player, wings == null ? null : wings.get(), wings != null);
			hurtNow = false;
		}

	}

	//? if <1.21.5 {
	/*// 1.21.1 draws the entity itself inside the GUI pose; turned by setting its yaw for the one draw.
	private static void drawRotatableEntity(DrawContext context, int x1, int y1, int x2, int y2, int size, float yawDegrees, net.minecraft.entity.LivingEntity entity,
			net.veloclient.velo.client.cosmetics.wings.WingsPreview.Tag wingsTag, boolean tagged) {
		net.minecraft.entity.EntityPose oldPose = entity.getPose();
		if (tagged && wingsTag != null && wingsTag.showcase() == net.veloclient.velo.client.cosmetics.wings.WingsPreview.Showcase.SNEAK) {
			entity.setPose(net.minecraft.entity.EntityPose.CROUCHING);   // 1.21.1 draws the entity itself: only Sneak is posed there
		}
		float body = entity.bodyYaw, head = entity.headYaw, prevHead = entity.prevHeadYaw, yaw = entity.getYaw(), pitch = entity.getPitch();
		entity.bodyYaw = 180f + yawDegrees;
		entity.setYaw(180f + yawDegrees);
		entity.headYaw = entity.getYaw();
		entity.prevHeadYaw = entity.getYaw();
		entity.setPitch(0);
		context.enableScissor(x1, y1, x2, y2);
		net.minecraft.client.gui.screen.ingame.InventoryScreen.drawEntity(context, (x1 + x2) / 2f, (y1 + y2) / 2f + size * entity.getHeight() / 2f, size,
				new Vector3f(), new Quaternionf().rotateZ((float) Math.PI), null, entity);
		context.disableScissor();
		entity.bodyYaw = body;
		entity.headYaw = head;
		entity.prevHeadYaw = prevHead;
		entity.setYaw(yaw);
		entity.setPitch(pitch);
		entity.setPose(oldPose);
	}

	private static void drawMenuAvatar(DrawContext context, int x1, int y1, int x2, int y2, int size, float yawDegrees,
			net.veloclient.velo.client.cosmetics.wings.WingsPreview.Tag wingsTag, boolean tagged) {
		// 1.21.1: no render states to draw a player without a world - the menu shows no avatar there.
	}
	*///?} else if <26.1 {
	private static void drawRotatableEntity(DrawContext context, int x1, int y1, int x2, int y2, int size, float yawDegrees, net.minecraft.entity.LivingEntity entity,
			net.veloclient.velo.client.cosmetics.wings.WingsPreview.Tag wingsTag, boolean tagged) {
		Quaternionf worldRotation = new Quaternionf().rotateZ((float) Math.PI);
		Quaternionf tilt = new Quaternionf();
		worldRotation.mul(tilt);

		EntityRenderState state = extractRenderState(entity);
		if (tagged) {
			net.veloclient.velo.client.cosmetics.wings.WingsPreview.tag(state, wingsTag);
		}
		if (hideArmor && state instanceof net.minecraft.client.render.entity.state.BipedEntityRenderState biped) {
			biped.equippedHeadStack = net.minecraft.item.ItemStack.EMPTY;
			biped.equippedChestStack = net.minecraft.item.ItemStack.EMPTY;
			biped.equippedLegsStack = net.minecraft.item.ItemStack.EMPTY;
			biped.equippedFeetStack = net.minecraft.item.ItemStack.EMPTY;
		}
		showcasePose(state, tagged ? wingsTag : null);
		if (state instanceof LivingEntityRenderState living) {
			living.hurt = hurtNow;
			living.bodyYaw = 180f + yawDegrees;
			living.relativeHeadYaw = 0f;
			living.pitch = living.pose == EntityPose.GLIDING ? 0f : living.pitch * dollPitch;
		}
		// entity.getHeight() rather than the render state's own dimension
		// field - a normal player is never custom-scaled, so there's
		// nothing to normalize here the way vanilla's own version of this
		// (which has to handle *any* entity, baby mobs included) does.
		Vector3f position = new Vector3f(0, entity.getHeight() / 2f, 0);
		context.addEntity(state, (float) size, position, worldRotation, tilt, x1, y1, x2, y2);
	}

	/**
	 * A Store card's pose (Walk, Fly, Glide, Sneak, Swim) is the whole preview's pose, not only the wings': the body
	 * crouches, swims, glides or swings its legs while the wings move to match. Until 2026-11 only the wings changed,
	 * so a different pose looked like "the character stays the same" (VELO-205).
	 */
	private static void showcasePose(EntityRenderState state, net.veloclient.velo.client.cosmetics.wings.WingsPreview.Tag tag) {
		if (posed && state instanceof LivingEntityRenderState living) {
			living.limbSwingAnimationProgress = walkPos;
			living.limbSwingAmplitude = walkAmp;
			living.relativeHeadYaw = headYaw;
			living.pitch = headPitch;
		}
		if (tag == null || tag.showcase() == null) {
			return;
		}
		var showcase = tag.showcase();
		boolean sneak = showcase == net.veloclient.velo.client.cosmetics.wings.WingsPreview.Showcase.SNEAK;
		boolean glide = showcase == net.veloclient.velo.client.cosmetics.wings.WingsPreview.Showcase.FLY
				|| showcase == net.veloclient.velo.client.cosmetics.wings.WingsPreview.Showcase.GLIDE;
		boolean swim = showcase == net.veloclient.velo.client.cosmetics.wings.WingsPreview.Showcase.SWIM;
		boolean walk = showcase == net.veloclient.velo.client.cosmetics.wings.WingsPreview.Showcase.WALK;
		float seconds = (System.nanoTime() / 1_000_000L) / 1000f;
		if (state instanceof LivingEntityRenderState living) {
			if (sneak) {
				living.pose = EntityPose.CROUCHING;
			} else if (glide) {
				living.pose = EntityPose.GLIDING;
			} else if (swim) {
				living.pose = EntityPose.SWIMMING;
				living.touchingWater = true;
			}
			if (walk || swim) {
				living.limbSwingAnimationProgress = seconds * (swim ? 3f : 6f);
				living.limbSwingAmplitude = swim ? 0.8f : 1f;
			}
		}
		if (state instanceof net.minecraft.client.render.entity.state.BipedEntityRenderState biped) {
			biped.isInSneakingPose = sneak;
			biped.isGliding = glide;
			biped.isSwimming = swim;
			biped.leaningPitch = swim ? 1f : 0f;
		}
		if (state instanceof net.minecraft.client.render.entity.state.PlayerEntityRenderState player && glide) {
			player.glidingTicks = 30f;
		}
	}

	private static void drawMenuAvatar(DrawContext context, int x1, int y1, int x2, int y2, int size, float yawDegrees,
			net.veloclient.velo.client.cosmetics.wings.WingsPreview.Tag wingsTag, boolean tagged) {
		Quaternionf worldRotation = new Quaternionf().rotateZ((float) Math.PI);
		var state = MenuAvatar.build();
		if (tagged) {
			net.veloclient.velo.client.cosmetics.wings.WingsPreview.tag(state, wingsTag);
		}
		showcasePose(state, tagged ? wingsTag : null);
		TINTS.put(state, figureTint);
		state.bodyYaw = 180f + yawDegrees;
		Quaternionf tilt = new Quaternionf().rotateX(-menuPitch);
		worldRotation.mul(tilt);
		context.addEntity(state, (float) size, new Vector3f(0, MenuAvatar.HEIGHT / 2f, 0), worldRotation, tilt, x1, y1, x2, y2);
	}

	@SuppressWarnings({"unchecked", "rawtypes"})
	private static EntityRenderState extractRenderState(net.minecraft.entity.LivingEntity entity) {
		EntityRenderManager dispatcher = MinecraftClient.getInstance().getEntityRenderDispatcher();
		EntityRenderer renderer = dispatcher.getRenderer(entity);
		// A fresh state per preview: the renderer's shared one would be overwritten by the next
		// preview drawn in the same frame (several Store cards at once).
		EntityRenderState state = renderer.createRenderState();
		renderer.updateRenderState(entity, state, 1.0f);
		state.light = 0xF000F0;
		state.shadowPieces.clear();
		state.outlineColor = 0;
		return state;
	}
	//?} else {
	/*private static void drawRotatableEntity(DrawContext context, int x1, int y1, int x2, int y2, int size, float yawDegrees, net.minecraft.world.entity.LivingEntity entity,
			net.veloclient.velo.client.cosmetics.wings.WingsPreview.Tag wingsTag, boolean tagged) {
		Quaternionf worldRotation = new Quaternionf().rotateZ((float) Math.PI);
		Quaternionf tilt = new Quaternionf();
		worldRotation.mul(tilt);

		EntityRenderState state = extractRenderState(entity);
		if (tagged) {
			net.veloclient.velo.client.cosmetics.wings.WingsPreview.tag(state, wingsTag);
		}
		if (hideArmor && state instanceof net.minecraft.client.renderer.entity.state.HumanoidRenderState humanoid) {
			humanoid.headEquipment = net.minecraft.world.item.ItemStack.EMPTY;
			humanoid.chestEquipment = net.minecraft.world.item.ItemStack.EMPTY;
			humanoid.legsEquipment = net.minecraft.world.item.ItemStack.EMPTY;
			humanoid.feetEquipment = net.minecraft.world.item.ItemStack.EMPTY;
		}
		showcasePose(state, tagged ? wingsTag : null);
		if (state instanceof LivingEntityRenderState living) {
			living.hasRedOverlay = hurtNow;
			living.bodyRot = 180f + yawDegrees;
			living.yRot = 0f;
			living.xRot = living.pose == Pose.FALL_FLYING ? 0f : living.xRot * dollPitch;
		}
		Vector3f position = new Vector3f(0, entity.getBbHeight() / 2f, 0);
		context.entity(state, (float) size, position, worldRotation, tilt, x1, y1, x2, y2);
	}

	// A Store card's pose is the whole preview's pose, not only the wings' (VELO-205) - see the other version's copy.
	private static void showcasePose(EntityRenderState state, net.veloclient.velo.client.cosmetics.wings.WingsPreview.Tag tag) {
		if (posed && state instanceof LivingEntityRenderState living) {
			living.walkAnimationPos = walkPos;
			living.walkAnimationSpeed = walkAmp;
			living.yRot = headYaw;
			living.xRot = headPitch;
		}
		if (tag == null || tag.showcase() == null) {
			return;
		}
		var showcase = tag.showcase();
		boolean sneak = showcase == net.veloclient.velo.client.cosmetics.wings.WingsPreview.Showcase.SNEAK;
		boolean glide = showcase == net.veloclient.velo.client.cosmetics.wings.WingsPreview.Showcase.FLY
				|| showcase == net.veloclient.velo.client.cosmetics.wings.WingsPreview.Showcase.GLIDE;
		boolean swim = showcase == net.veloclient.velo.client.cosmetics.wings.WingsPreview.Showcase.SWIM;
		boolean walk = showcase == net.veloclient.velo.client.cosmetics.wings.WingsPreview.Showcase.WALK;
		float seconds = (System.nanoTime() / 1_000_000L) / 1000f;
		if (state instanceof LivingEntityRenderState living) {
			if (sneak) {
				living.pose = net.minecraft.world.entity.Pose.CROUCHING;
			} else if (glide) {
				living.pose = net.minecraft.world.entity.Pose.FALL_FLYING;
			} else if (swim) {
				living.pose = net.minecraft.world.entity.Pose.SWIMMING;
				living.isInWater = true;
			}
			if (walk || swim) {
				living.walkAnimationPos = seconds * (swim ? 3f : 6f);
				living.walkAnimationSpeed = swim ? 0.8f : 1f;
			}
		}
		if (state instanceof net.minecraft.client.renderer.entity.state.HumanoidRenderState humanoid) {
			humanoid.isCrouching = sneak;
			humanoid.isFallFlying = glide;
			humanoid.isVisuallySwimming = swim;
			humanoid.swimAmount = swim ? 1f : 0f;
		}
		if (state instanceof net.minecraft.client.renderer.entity.state.AvatarRenderState avatar && glide) {
			avatar.fallFlyingTimeInTicks = 30f;
		}
	}

	private static void drawMenuAvatar(DrawContext context, int x1, int y1, int x2, int y2, int size, float yawDegrees,
			net.veloclient.velo.client.cosmetics.wings.WingsPreview.Tag wingsTag, boolean tagged) {
		Quaternionf worldRotation = new Quaternionf().rotateZ((float) Math.PI);
		var state = MenuAvatar.build();
		if (tagged) {
			net.veloclient.velo.client.cosmetics.wings.WingsPreview.tag(state, wingsTag);
		}
		showcasePose(state, tagged ? wingsTag : null);
		TINTS.put(state, figureTint);
		state.bodyRot = 180f + yawDegrees;
		Quaternionf tilt = new Quaternionf().rotateX(-menuPitch);
		worldRotation.mul(tilt);
		context.entity(state, (float) size, new Vector3f(0, MenuAvatar.HEIGHT / 2f, 0), worldRotation, tilt, x1, y1, x2, y2);
	}

	@SuppressWarnings({"unchecked", "rawtypes"})
	private static EntityRenderState extractRenderState(net.minecraft.world.entity.LivingEntity entity) {
		EntityRenderDispatcher dispatcher = MinecraftClient.getInstance().getEntityRenderDispatcher();
		EntityRenderer renderer = dispatcher.getRenderer(entity);
		EntityRenderState state = renderer.createRenderState(entity, 1.0f);
		state.lightCoords = 0xF000F0;
		state.shadowPieces.clear();
		state.outlineColor = 0;
		return state;
	}
	*///?}

	//? if <1.21.5 {
	/*@Override
	public boolean mouseDragged(double mouseX, double mouseY, int button, double offsetX, double offsetY) {
		if (dragging) {
			yawDegrees += (float) ((mouseX - lastDragX) * DEGREES_PER_DRAG_PIXEL);
			lastDragX = mouseX;
			return true;
		}
		return super.mouseDragged(mouseX, mouseY, button, offsetX, offsetY);
	}

	@Override
	public boolean mouseReleased(double mouseX, double mouseY, int button) {
		dragging = false;
		return super.mouseReleased(mouseX, mouseY, button);
	}

	@Override
	public void onClick(double mouseX, double mouseY) {
		dragging = true;
		lastDragX = mouseX;
	}
	*///?} else {
	@Override
	public boolean mouseDragged(net.minecraft.client.gui.Click click, double offsetX, double offsetY) {
		if (dragging) {
			yawDegrees += (float) ((click.x() - lastDragX) * DEGREES_PER_DRAG_PIXEL);
			lastDragX = click.x();
			return true;
		}
		return super.mouseDragged(click, offsetX, offsetY);
	}

	@Override
	public void onClick(net.minecraft.client.gui.Click click, boolean doubled) {
		dragging = true;
		lastDragX = click.x();
	}

	@Override
	public boolean mouseReleased(net.minecraft.client.gui.Click click) {
		dragging = false;
		return super.mouseReleased(click);
	}
	//?}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		if (!isMouseOver(mouseX, mouseY)) {
			return false;
		}
		zoom = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, zoom + (float) verticalAmount * 0.08f));
		return true;
	}

	@Override
	protected void appendClickableNarrations(NarrationMessageBuilder builder) {
		builder.put(net.minecraft.client.gui.screen.narration.NarrationPart.TITLE, getMessage());
	}
}
