package net.veloclient.velo.devbuild.accounts;

//? if >=1.21.11 {
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.veloclient.velo.client.gui.title.MenuKit;
import net.veloclient.velo.client.gui.widget.VeloDraw;

import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * The loading cover of an account switch on a server: the last frame dimmed, a glass card with the new account and how
 * far it is. It stays above everything while the game leaves the server, becomes the other account and joins again, so
 * none of the screens in between show. Everything version-specific is in {@link SwitchCompat}.
 */
final class SwitchCover {

	private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("Velo Accounts");
	private static final long TIMEOUT_MILLIS = 90_000;
	private static final float FADE_SECONDS = 0.25f;

	private enum Phase {
		CAPTURE, SIGN_IN, SWITCH, JOIN, LEAVE
	}

	/** Becomes the new account, with its token; true when it worked. */
	interface Swap {
		void run(String token) throws Exception;
	}

	private static SwitchCover active;
	private static boolean ticking;

	private final SwitchCompat.Server server;
	private final String uuid;
	private final String name;
	private final CompletableFuture<String> token;
	private final Swap swap;
	private final Consumer<String> done;
	private final Object overlay;
	private Phase phase = Phase.CAPTURE;
	private int ticks;
	private int settled;
	private int interrupted;
	private long joinStarted;
	private float fade;
	private float bar;
	private long lastNanos;
	private boolean picture;
	private boolean captured;
	private String error;

	private SwitchCover(SwitchCompat.Server server, String uuid, String name, CompletableFuture<String> token, Swap swap,
			Consumer<String> done) {
		this.server = server;
		this.uuid = uuid;
		this.name = name;
		this.token = token;
		this.swap = swap;
		this.done = done;
		this.overlay = SwitchCompat.overlay(this);
	}

	/** True while the cover is up: keys are swallowed (SwitchKeyMixin). */
	static boolean blocking() {
		return active != null && active.phase != Phase.LEAVE;
	}

	/** {@code done} gets null once the world is there, else why the switch failed. */
	static void start(SwitchCompat.Server server, String uuid, String name, CompletableFuture<String> token, Swap swap,
			Consumer<String> done) {
		if (!ticking) {
			ticking = true;
			ClientTickEvents.END_CLIENT_TICK.register(client -> {
				if (active != null) {
					active.tick();
				}
			});
		}
		active = new SwitchCover(server, uuid, name, token, swap, done);
		SwitchCompat.show(null);
		SwitchCompat.install(active.overlay);
	}

	private void advance() {
		long now = System.nanoTime();
		float dt = lastNanos == 0 ? 0 : Math.min(0.1f, (now - lastNanos) / 1e9f);
		lastNanos = now;
		if (phase == Phase.LEAVE) {
			fade = Math.max(0, fade - dt / FADE_SECONDS);
		} else if (phase != Phase.CAPTURE) {
			fade = Math.min(1, fade + dt / FADE_SECONDS);
		}
		float target = switch (phase) {
			case CAPTURE, SIGN_IN -> 0.2f;
			case SWITCH -> 0.4f;
			case JOIN -> SwitchCompat.hasWorld() ? 0.92f : 0.7f;
			case LEAVE -> error == null ? 1f : bar;
		};
		bar += (target - bar) * Math.min(1, dt * 5);
	}

	private void tick() {
		advance();
		ticks++;
		// a server resource pack's reload screen may take the overlay's place: back once that one is gone
		if (SwitchCompat.noOverlay() && (phase != Phase.LEAVE || fade > 0)) {
			SwitchCompat.install(overlay);
		}
		try {
			switch (phase) {
				case CAPTURE -> capture();
				case SIGN_IN -> {
					if (token.isDone() && fade >= 1) {
						if (token.isCompletedExceptionally()) {
							// still on the server with the old account: nothing to undo
							leave("Sign in again in the launcher");
						} else {
							phase = Phase.SWITCH;
						}
					}
				}
				case SWITCH -> rejoin();
				case JOIN -> join();
				case LEAVE -> {
					if (fade <= 0) {
						remove();
					}
				}
			}
		} catch (Exception | LinkageError e) {
			LOG.warn("Account switch failed", e);
			if (phase == Phase.SWITCH) {
				SwitchCompat.showServerList();
			}
			leave("Couldn't switch: " + e.getMessage());
		}
	}

	private void capture() {
		if (ticks == 2) {
			SwitchCompat.capture(image -> {
				if (active == this && phase == Phase.CAPTURE) {
					SwitchCompat.keepPicture(image);
					picture = true;
					captured = true;
				} else {
					image.close();
				}
			});
		}
		if (captured || ticks > 12) {
			phase = Phase.SIGN_IN;
		}
	}

	private void rejoin() throws Exception {
		SwitchCompat.leaveServer();
		swap.run(token.join());
		if (server.realm()) {
			SwitchCompat.showTitle();
			leave("Switched - join the realm again from the menu");
			return;
		}
		server.join().run();
		joinStarted = System.currentTimeMillis();
		phase = Phase.JOIN;
	}

	private void join() {
		if (SwitchCompat.disconnected()) {
			leave(null); // the game's own screen underneath says why
			error = "Couldn't rejoin " + server.name();
			return;
		}
		if (SwitchCompat.hasWorld() && SwitchCompat.noScreen()) {
			interrupted = 0;
			if (++settled >= 10) {
				leave(null);
			}
			return;
		}
		settled = 0;
		// anything that isn't part of connecting wants an answer from you (a resource pack question, a server's dialog)
		interrupted = SwitchCompat.connecting() ? 0 : interrupted + 1;
		if (interrupted > 10 || System.currentTimeMillis() - joinStarted > TIMEOUT_MILLIS) {
			leave(null);
		}
	}

	private void leave(String failure) {
		if (phase == Phase.LEAVE) {
			return;
		}
		phase = Phase.LEAVE;
		error = failure;
		if (failure != null) {
			net.veloclient.velo.client.social.NotificationOverlay.show(new net.veloclient.velo.client.social.NotificationOverlay.Toast(
					null, null, "Account switch", failure, 9000, null, null, null));
		}
	}

	private void remove() {
		active = null;
		SwitchCompat.uninstall(overlay);
		SwitchCompat.dropPicture();
		done.accept(error);
	}

	// ---- drawing ----

	private static int alpha(int color, float a) {
		return (Math.round((color >>> 24) * a) << 24) | (color & 0xFFFFFF);
	}

	void draw(DrawContext g, int mouseX, int mouseY, float delta) {
		advance();
		if (fade <= 0.02f) {
			return;
		}
		int w = SwitchCompat.width();
		int h = SwitchCompat.height();
		SwitchCompat.layer(g);
		if (phase == Phase.LEAVE) {
			// the game draws no screen while an overlay is up: what's underneath has to come from here
			SwitchCompat.drawScreen(g, mouseX, mouseY, delta);
			SwitchCompat.layer(g);
		}
		if (picture) {
			SwitchCompat.drawPicture(g, w, h, alpha(0xFFFFFFFF, fade));
		} else {
			g.fill(0, 0, w, h, alpha(0xFF0B0B10, fade));
		}
		g.fill(0, 0, w, h, alpha(0x99000000, fade));

		var font = SwitchCompat.font();
		int cw = 200;
		int ch = 122;
		int x = (w - cw) / 2;
		int y = (h - ch) / 2;
		VeloDraw.fillRounded(g, x, y, cw, ch, 12, alpha(0xD814141A, fade));
		VeloDraw.strokeRounded(g, x, y, cw, ch, 12, alpha(0x30FFFFFF, fade));
		// a face has no alpha of its own: it comes in with the card
		if (fade > 0.5f) {
			SwitchCompat.head(g, uuid, name, x + (cw - 36) / 2, y + 14, 36);
		}
		var title = MenuKit.uiBold(name);
		MenuKit.text(g, font, title, x + (cw - MenuKit.width(font, title)) / 2, y + 58, alpha(MenuKit.TEXT, fade));
		var line = MenuKit.fit(font, MenuKit.ui("Joining " + server.name()), cw - 24);
		MenuKit.text(g, font, line, x + (cw - MenuKit.width(font, line)) / 2, y + 73, alpha(MenuKit.TEXT_2, fade));
		int bw = cw - 40;
		VeloDraw.fillRounded(g, x + 20, y + 92, bw, 4, 2, alpha(0x30FFFFFF, fade));
		VeloDraw.fillRounded(g, x + 20, y + 92, Math.max(4, Math.round(bw * bar)), 4, 2, alpha(0xFF000000 | MenuKit.accent(), fade));
		var step = MenuKit.ui(switch (phase) {
			case CAPTURE, SIGN_IN -> "Signing in";
			case SWITCH -> "Leaving the server";
			case JOIN -> SwitchCompat.hasWorld() ? "Loading the world" : "Connecting";
			case LEAVE -> error == null ? "Done" : "Couldn't switch";
		});
		MenuKit.text(g, font, step, x + (cw - MenuKit.width(font, step)) / 2, y + 104, alpha(MenuKit.TEXT_3, fade));
	}
}
//?}
