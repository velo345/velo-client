package net.veloclient.velo.client.gui.servers;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.veloclient.velo.config.VeloPaths;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * The Velo server list's own memory ({@code config/velo-servers.json}): favourite servers by address (servers.dat has
 * no such flag, and vanilla rewrites that file), which sections are folded, and whether LuckySMP was added once.
 */
public final class ServerPrefs {

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	private static final class Data {
		Set<String> favourites = new LinkedHashSet<>();
		Set<String> collapsed = new LinkedHashSet<>();
		/** LuckySMP put into the list once - removed by the player, it stays removed. */
		boolean partnerAdded;
	}

	private static Data data;

	private ServerPrefs() {
	}

	private static Path file() {
		return VeloPaths.config().resolve("velo-servers.json");
	}

	private static Data data() {
		if (data == null) {
			try {
				data = Files.exists(file()) ? GSON.fromJson(Files.readString(file(), StandardCharsets.UTF_8), Data.class) : null;
			} catch (Exception ignored) {
				data = null;
			}
			if (data == null) {
				data = new Data();
			}
			if (data.favourites == null) {
				data.favourites = new LinkedHashSet<>();
			}
			if (data.collapsed == null) {
				data.collapsed = new LinkedHashSet<>();
			}
		}
		return data;
	}

	private static void save() {
		try {
			Files.createDirectories(file().getParent());
			Files.writeString(file(), GSON.toJson(data()), StandardCharsets.UTF_8);
		} catch (Exception ignored) {
			// not saved this time
		}
	}

	private static String key(String address) {
		return address == null ? "" : address.strip().toLowerCase(Locale.ROOT);
	}

	public static boolean favourite(String address) {
		return data().favourites.contains(key(address));
	}

	public static void toggleFavourite(String address) {
		String k = key(address);
		if (!data().favourites.remove(k)) {
			data().favourites.add(k);
		}
		save();
	}

	/** Where a favourite sits in the player's own Favourites order (the order they were starred, or dragged into). */
	public static int favouriteIndex(String address) {
		int i = 0;
		String k = key(address);
		for (String f : data().favourites) {
			if (f.equals(k)) {
				return i;
			}
			i++;
		}
		return Integer.MAX_VALUE;
	}

	/** The Favourites dragged into a new order: kept here, servers.dat (and so All servers) stays as it is. */
	public static void orderFavourites(java.util.List<String> addresses) {
		Set<String> ordered = new LinkedHashSet<>();
		for (String a : addresses) {
			String k = key(a);
			if (data().favourites.contains(k)) {
				ordered.add(k);
			}
		}
		ordered.addAll(data().favourites);   // ones not on screen keep their place at the end
		data().favourites = ordered;
		save();
	}

	public static boolean collapsed(String section) {
		return data().collapsed.contains(section);
	}

	public static void toggleCollapsed(String section) {
		if (!data().collapsed.remove(section)) {
			data().collapsed.add(section);
		}
		save();
	}

	/** True once: the first time the list opens (then LuckySMP gets added). */
	public static boolean takePartnerAdd() {
		if (data().partnerAdded) {
			return false;
		}
		data().partnerAdded = true;
		save();
		return true;
	}
}
