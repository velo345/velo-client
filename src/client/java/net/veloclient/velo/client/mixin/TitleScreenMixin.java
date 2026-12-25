package net.veloclient.velo.client.mixin;

//? if <26.1 {
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.Drawable;
import net.minecraft.client.gui.Element;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.text.TranslatableTextContent;
//?} else {
/*import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.contents.TranslatableContents;
*///?}
import net.minecraft.text.Text;
import net.veloclient.velo.client.gui.title.TitleMenu;
import net.veloclient.velo.client.gui.title.TitleScreenTheme;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.List;

/**
 * The 0.9.7 title screen - drawn by {@link TitleMenu}; this mixin is only the per-version glue: it adds Velo's own
 * clickable entries, tells the menu which buttons are vanilla's (by real translation key) and lets it stop vanilla
 * from painting what the menu paints.
 *
 * <p>Vanilla's buttons are never removed from the screen, only moved and painted over: Flashback (and others) find
 * their own place by looking for vanilla's buttons in the screen's drawables, and never show up if those are gone.
 * Vanilla's logo and splash are cancelled in {@link TitleLogoMixin} / {@link TitleSplashMixin}, the panorama is
 * Velo's ({@link TitlePanoramaMixin}).
 */
//? if <26.1 {
@Mixin(TitleScreen.class)
public abstract class TitleScreenMixin {

	/**
	 * Vanilla's Realms notification icons (the newspaper with the gem) sit at the spot of vanilla's own Realms button -
	 * Velo moves the buttons, so they floated on top of Multiplayer (owner 2026-11-25). Realms is its own entry here.
	 */
	@Inject(method = "isRealmsNotificationsGuiDisplayed", at = @At("HEAD"), cancellable = true, require = 0)
	private void velo$noRealmsIcons(org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> cir) {
		if (net.veloclient.velo.client.gui.VeloScreens.title()) {
			cir.setReturnValue(false);
		}
	}

	@org.spongepowered.asm.mixin.Shadow
	private net.minecraft.client.realms.gui.screen.RealmsNotificationsScreen realmsNotificationGui;

	/**
	 * With the icons off, init() still creates the Realms screen but never initialises it (no client) - showing this
	 * title screen again (back from the guide, a Velo window, a dialog) then called its onDisplayed() and crashed with
	 * "this.client is null" (VELO-220, 1.21.1 reports). Drop the uninitialised one; vanilla null-checks it everywhere.
	 */
	@Inject(method = "init", at = @At("RETURN"))
	private void velo$dropUninitRealms(CallbackInfo ci) {
		if (realmsNotificationGui != null && net.veloclient.velo.client.gui.VeloScreens.title()) {
			realmsNotificationGui = null;
		}
	}

	/** The Play Deck shows the versions itself (bottom right): vanilla's "Minecraft x (n Mods)" line goes. */
	// Full descriptor: without one the target can't be remapped (no refmap) and the injector fails at start on 1.21.11
	//? if <1.21.6 {
	/*@org.spongepowered.asm.mixin.injection.ModifyArg(method = "render", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/DrawContext;drawTextWithShadow(Lnet/minecraft/client/font/TextRenderer;Ljava/lang/String;III)I"), index = 1, require = 0)
	*///?} else {
	@org.spongepowered.asm.mixin.injection.ModifyArg(method = "render", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/DrawContext;drawTextWithShadow(Lnet/minecraft/client/font/TextRenderer;Ljava/lang/String;III)V"), index = 1, require = 0)
	//?}
	private String velo$hideVersionLine(String text) {
		return net.veloclient.velo.client.gui.VeloScreens.title()
				&& TitleMenu.deck(net.veloclient.velo.client.gui.title.ScreenLook.title()) ? "" : text;
	}

	@Inject(method = "init", at = @At("RETURN"))
	private void velo$restyle(CallbackInfo ci) {
		if (!net.veloclient.velo.client.gui.VeloScreens.title()) {
			return; // the player picked vanilla's screen (Settings > Screens)
		}
		TitleScreen self = (TitleScreen) (Object) this;
		@SuppressWarnings("unchecked")
		List<Element> children = (List<Element>) self.children();
		children.addAll(TitleMenu.createHotspots(self));
		for (var child : self.children()) {
			if (child instanceof ButtonWidget widget && TitleScreenTheme.TITLE_KEY_ORDER.contains(String.valueOf(velo$keyOf(widget.getMessage())))) {
				TitleMenu.adopt(widget);
			}
		}
	}

	@Unique
	private static String velo$keyOf(Text text) {
		return text != null && text.getContent() instanceof TranslatableTextContent t ? t.getKey() : null;
	}

	/** ukulib's icon-only button (empty label, so nothing to match by text) - kept by ukulib in a field of this name. */
	@Unique
	private static ButtonWidget velo$ukulibButton(TitleScreen self) {
		try {
			var field = self.getClass().getDeclaredField("ukulibButton");
			field.setAccessible(true);
			return field.get(self) instanceof ButtonWidget widget ? widget : null;
		} catch (ReflectiveOperationException e) {
			return null;
		}
	}

	@Inject(method = "render", at = @At("HEAD"))
	private void velo$beforeVanilla(DrawContext context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
		if (!net.veloclient.velo.client.gui.VeloScreens.title()) {
			return; // the player picked vanilla's screen (Settings > Screens)
		}
		TitleMenu.beforeVanilla();
	}

	@Inject(method = "render", at = @At("RETURN"))
	private void velo$overlay(DrawContext context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
		if (!net.veloclient.velo.client.gui.VeloScreens.title()) {
			return; // the player picked vanilla's screen (Settings > Screens)
		}
		TitleScreen self = (TitleScreen) (Object) this;
		List<Drawable> drawables = ((ScreenAccessMixin) (Object) this).velo$drawables();
		TitleMenu.render(context, self.width, self.height, mouseX, mouseY, new TitleMenu.Env() {
			@Override
			public List<ClickableWidget> buttons() {
				List<ClickableWidget> out = new ArrayList<>();
				for (var child : self.children()) {
					if (child instanceof ButtonWidget widget) {
						out.add(widget);
					}
				}
				return out;
			}

			@Override
			public String keyOf(ClickableWidget widget) {
				return velo$keyOf(widget.getMessage());
			}

			@Override
			public void undraw(ClickableWidget widget) {
				drawables.remove(widget);
			}

			@Override
			public ClickableWidget ukulib() {
				return velo$ukulibButton(self);
			}
		});
	}
}
//?} else {
/*@Mixin(TitleScreen.class)
public abstract class TitleScreenMixin {

	/^* Vanilla's Realms notification icons sat on top of Multiplayer (Velo moves the buttons) - Realms is its own entry. *^/
	@Inject(method = "realmsNotificationsEnabled", at = @At("HEAD"), cancellable = true, require = 0)
	private void velo$noRealmsIcons(org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> cir) {
		if (net.veloclient.velo.client.gui.VeloScreens.title()) {
			cir.setReturnValue(false);
		}
	}

	@org.spongepowered.asm.mixin.Shadow
	private com.mojang.realmsclient.gui.screens.RealmsNotificationsScreen realmsNotificationsScreen;

	// init() still creates the Realms screen with the icons off but never initialises it - added() on a second showing of
	// this title screen then hit a null minecraft field (VELO-220). Drop the uninitialised one; vanilla null-checks it.
	@Inject(method = "init", at = @At("RETURN"))
	private void velo$dropUninitRealms(CallbackInfo ci) {
		if (realmsNotificationsScreen != null && net.veloclient.velo.client.gui.VeloScreens.title()) {
			realmsNotificationsScreen = null;
		}
	}

	/^* The Play Deck shows the versions itself (bottom right): vanilla's "Minecraft x (n Mods)" line goes. *^/
	@org.spongepowered.asm.mixin.injection.ModifyArg(method = "extractRenderState", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;text(Lnet/minecraft/client/gui/Font;Ljava/lang/String;III)V"), index = 1, require = 0)
	private String velo$hideVersionLine(String text) {
		return net.veloclient.velo.client.gui.VeloScreens.title()
				&& TitleMenu.deck(net.veloclient.velo.client.gui.title.ScreenLook.title()) ? "" : text;
	}

	@Inject(method = "init", at = @At("RETURN"))
	private void velo$restyle(CallbackInfo ci) {
		if (!net.veloclient.velo.client.gui.VeloScreens.title()) {
			return; // the player picked vanilla's screen (Settings > Screens)
		}
		TitleScreen self = (TitleScreen) (Object) this;
		@SuppressWarnings("unchecked")
		List<GuiEventListener> children = (List<GuiEventListener>) self.children();
		children.addAll(TitleMenu.createHotspots(self));
		for (var child : self.children()) {
			if (child instanceof Button widget && TitleScreenTheme.TITLE_KEY_ORDER.contains(String.valueOf(velo$keyOf(widget.getMessage())))) {
				TitleMenu.adopt(widget);
			}
		}
	}

	@Unique
	private static String velo$keyOf(Text text) {
		return text != null && text.getContents() instanceof TranslatableContents t ? t.getKey() : null;
	}

	@Unique
	private static Button velo$ukulibButton(TitleScreen self) {
		try {
			var field = self.getClass().getDeclaredField("ukulibButton");
			field.setAccessible(true);
			return field.get(self) instanceof Button widget ? widget : null;
		} catch (ReflectiveOperationException e) {
			return null;
		}
	}

	@Inject(method = "extractRenderState", at = @At("HEAD"))
	private void velo$beforeVanilla(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
		if (!net.veloclient.velo.client.gui.VeloScreens.title()) {
			return; // the player picked vanilla's screen (Settings > Screens)
		}
		TitleMenu.beforeVanilla();
	}

	@Inject(method = "extractRenderState", at = @At("RETURN"))
	private void velo$overlay(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
		if (!net.veloclient.velo.client.gui.VeloScreens.title()) {
			return; // the player picked vanilla's screen (Settings > Screens)
		}
		TitleScreen self = (TitleScreen) (Object) this;
		List<Renderable> renderables = ((ScreenAccessMixin) (Object) this).velo$drawables();
		TitleMenu.render(context, self.width, self.height, mouseX, mouseY, new TitleMenu.Env() {
			@Override
			public List<AbstractWidget> buttons() {
				List<AbstractWidget> out = new ArrayList<>();
				for (var child : self.children()) {
					if (child instanceof Button widget) {
						out.add(widget);
					}
				}
				return out;
			}

			@Override
			public String keyOf(AbstractWidget widget) {
				return velo$keyOf(widget.getMessage());
			}

			@Override
			public void undraw(AbstractWidget widget) {
				renderables.remove(widget);
			}

			@Override
			public AbstractWidget ukulib() {
				return velo$ukulibButton(self);
			}
		});
	}
}
*///?}
