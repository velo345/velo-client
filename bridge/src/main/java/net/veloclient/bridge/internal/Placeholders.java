package net.veloclient.bridge.internal;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.function.Supplier;

/**
 * Placeholders for everything the config can show (HUD elements, menus, presence): Velo's own (%player%, %health%,
 * %online%...) and, when PlaceholderAPI is installed, every PlaceholderAPI placeholder too.
 */
public final class Placeholders {

	private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");
	private static Method papi;
	private static boolean looked;

	private Placeholders() {
	}

	public static String apply(String text, Player p, String serverName) {
		if (text == null) {
			return "";
		}
		if (text.indexOf('%') < 0) {
			return text;
		}
		// Each value is only computed when the text asks for it: HUD lines run this once a second per player.
		String t = text;
		t = replace(t, "%server%", () -> serverName == null ? "Server" : serverName);
		t = replace(t, "%online%", () -> String.valueOf(Bukkit.getOnlinePlayers().size()));
		t = replace(t, "%max%", () -> String.valueOf(Bukkit.getMaxPlayers()));
		t = replace(t, "%time%", () -> LocalTime.now().format(CLOCK));
		if (p != null) {
			t = replace(t, "%player%", p::getName);
			t = replace(t, "%world%", () -> p.getWorld().getName());
			t = replace(t, "%health%", () -> String.valueOf((int) Math.ceil(p.getHealth())));
			t = replace(t, "%max_health%", () -> String.valueOf((int) Math.round(maxHealth(p))));
			t = replace(t, "%food%", () -> String.valueOf(p.getFoodLevel()));
			t = replace(t, "%level%", () -> String.valueOf(p.getLevel()));
			t = replace(t, "%x%", () -> String.valueOf(p.getLocation().getBlockX()));
			t = replace(t, "%y%", () -> String.valueOf(p.getLocation().getBlockY()));
			t = replace(t, "%z%", () -> String.valueOf(p.getLocation().getBlockZ()));
			t = replace(t, "%ping%", () -> String.valueOf(p.getPing()));
			t = papi(p, t);
		}
		return t;
	}

	private static String replace(String text, String key, Supplier<String> value) {
		return text.contains(key) ? text.replace(key, value.get()) : text;
	}

	private static double maxHealth(Player p) {
		try {
			var attr = p.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH);
			return attr == null ? 20 : attr.getValue();
		} catch (Throwable e) {
			return 20;
		}
	}

	/** PlaceholderAPI.setPlaceholders(Player, String) through reflection - no hard dependency. */
	private static String papi(Player p, String text) {
		if (!looked) {
			looked = true;
			try {
				if (Bukkit.getPluginManager().getPlugin("PlaceholderAPI") != null) {
					papi = Class.forName("me.clip.placeholderapi.PlaceholderAPI").getMethod("setPlaceholders", org.bukkit.OfflinePlayer.class, String.class);
				}
			} catch (Throwable ignored) {
				papi = null;
			}
		}
		if (papi == null || text.indexOf('%') < 0) {
			return text;
		}
		try {
			return (String) papi.invoke(null, p, text);
		} catch (Throwable e) {
			return text;
		}
	}

	/** A number from a placeholder text ("17.5", "%health%" after apply); fallback when it isn't one. */
	public static double number(String text, double fallback) {
		try {
			return Double.parseDouble(text.trim().replace(',', '.'));
		} catch (RuntimeException e) {
			return fallback;
		}
	}
}
