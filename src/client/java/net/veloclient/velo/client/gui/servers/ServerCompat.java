package net.veloclient.velo.client.gui.servers;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Everything the Velo server list needs from vanilla's multiplayer screen, in one place per game version: its server
 * list (servers.dat), the pinger, joining, and the hidden vanilla list (selected so vanilla's Edit / Delete act on the
 * right server). The list itself only sees {@link Server} - name, address, MOTD, players, ping, icon.
 */
public final class ServerCompat {

	/** One thread, so saves land in the order they were made. */
	private static final java.util.concurrent.ExecutorService SAVES = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
		Thread thread = new Thread(r, "velo-server-list-save");
		thread.setDaemon(false);
		return thread;
	});

	/** Ping state, as vanilla's. */
	public enum State { WAITING, PINGING, ONLINE, INCOMPATIBLE, OFFLINE }

	private static final ExecutorService PINGS = Executors.newFixedThreadPool(5, r -> {
		Thread t = new Thread(r, "velo-server-ping");
		t.setDaemon(true);
		return t;
	});

	private ServerCompat() {
	}

	/**
	 * Vanilla's list of each screen, remembered: Velo takes it out of the screen's widgets, and looking it up among them
	 * afterwards found nothing - Join / Edit / Delete never got a selection (caught before release, 2026-11-29). Weak on
	 * both sides (the list holds its screen).
	 */
	private static final java.util.Map<Screen, java.lang.ref.WeakReference<Object>> VANILLA = new java.util.WeakHashMap<>();

	/** A world on the local network, from vanilla's own list. */
	public record Lan(Object entry, String motd, String address) {
	}

	//? if <26.1 {
	private static net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen screen(Screen s) {
		return (net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen) s;
	}

	public static boolean isServerScreen(Screen s) {
		return s instanceof net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen;
	}

	/** One server of the list (or a partner that isn't in it), wrapping vanilla's own object. */
	public static final class Server {
		final net.minecraft.client.network.ServerInfo info;

		Server(net.minecraft.client.network.ServerInfo info) {
			this.info = info;
		}

		public String name() {
			return info.name == null ? "" : info.name;
		}

		public String address() {
			return info.address == null ? "" : info.address;
		}

		public Text motd() {
			return info.label == null ? Text.empty() : info.label;
		}

		public Text players() {
			return info.playerCountLabel == null ? Text.empty() : info.playerCountLabel;
		}

		public Text version() {
			return info.version == null ? Text.empty() : info.version;
		}

		public long ping() {
			return info.ping;
		}

		public byte[] favicon() {
			return info.getFavicon();
		}

		public State state() {
			return switch (info.getStatus()) {
				case INITIAL -> State.WAITING;
				case PINGING -> State.PINGING;
				case SUCCESSFUL -> State.ONLINE;
				case INCOMPATIBLE -> State.INCOMPATIBLE;
				case UNREACHABLE -> State.OFFLINE;
			};
		}

		/** Same object as vanilla's (identity), for selection. */
		public Object raw() {
			return info;
		}
	}

	public static List<Server> servers(Screen s) {
		net.minecraft.client.option.ServerList list = screen(s).getServerList();
		List<Server> out = new ArrayList<>();
		if (list == null) {
			return out;
		}
		for (int i = 0; i < list.size(); i++) {
			out.add(new Server(list.get(i)));
		}
		return out;
	}

	/** A server that isn't in the list (a partner): pinged and joined the same way. */
	public static Server detached(String name, String address) {
		return new Server(new net.minecraft.client.network.ServerInfo(name, address, net.minecraft.client.network.ServerInfo.ServerType.OTHER));
	}

	/** Adds a server to servers.dat (unless that address is there already). */
	public static void addToList(Screen s, String name, String address) {
		net.minecraft.client.option.ServerList list = screen(s).getServerList();
		if (list == null || list.get(address) != null) {
			return;
		}
		list.add(new net.minecraft.client.network.ServerInfo(name, address, net.minecraft.client.network.ServerInfo.ServerType.OTHER), false);
		list.saveFile();
		resetVanillaList(s);
	}

	/** Puts servers.dat in this order (an insertion done as swaps, then saved) and refreshes vanilla's hidden list. */
	public static void reorder(Screen s, List<Server> order) {
		net.minecraft.client.option.ServerList list = screen(s).getServerList();
		if (list == null) {
			return;
		}
		// written slot by slot without saving: vanilla's swap writes servers.dat on every single call (minutes of freeze
		// when a card is dragged far down a long list)
		if (order.size() == list.size()) {
			for (int i = 0; i < order.size(); i++) {
				list.set(i, order.get(i).info);
			}
		}
		SAVES.execute(list::saveFile);   // the disk must not stall the frame the card lands in
		resetVanillaList(s);
	}

	/** Starts a ping if this server hasn't been pinged yet. */
	public static void pingIfNeeded(Screen s, Server server, Runnable changed) {
		if (server.info.getStatus() != net.minecraft.client.network.ServerInfo.Status.INITIAL) {
			return;
		}
		start(screen(s).getServerListPinger(), server.info, true, changed);
	}

	/** A pinger of its own, for a server outside the list (the direct-connect preview): tick it while it's used. */
	public static Object newPinger() {
		return new net.minecraft.client.network.MultiplayerServerListPinger();
	}

	public static void tickPinger(Object pinger) {
		((net.minecraft.client.network.MultiplayerServerListPinger) pinger).tick();
	}

	/** Closes every connection the pinger still has open (a stale ping, the screen closed). */
	public static void cancelPinger(Object pinger) {
		((net.minecraft.client.network.MultiplayerServerListPinger) pinger).cancel();
	}

	/** Pings {@code server} (again) with {@code pinger} - vanilla's status handshake; nothing is written to servers.dat. */
	public static void ping(Object pinger, Server server, Runnable changed) {
		start((net.minecraft.client.network.MultiplayerServerListPinger) pinger, server.info, false, changed);
	}

	/** True when vanilla would let Join connect to {@code address}. */
	public static boolean validAddress(String address) {
		return net.minecraft.client.network.ServerAddress.isValid(address);
	}

	private static void start(net.minecraft.client.network.MultiplayerServerListPinger pinger, net.minecraft.client.network.ServerInfo info,
			boolean save, Runnable changed) {
		info.setStatus(net.minecraft.client.network.ServerInfo.Status.PINGING);
		info.label = Text.empty();
		info.playerCountLabel = Text.empty();
		MinecraftClient client = MinecraftClient.getInstance();
		PINGS.submit(() -> {
			try {
				Runnable saver = !save ? () -> {
				} : () -> client.execute(() -> net.minecraft.client.option.ServerList.updateServerListEntry(info));
				Runnable done = () -> {
					//? if >=1.21.10 {
					int protocol = net.minecraft.SharedConstants.getGameVersion().protocolVersion();
					//?} else {
					/*int protocol = net.minecraft.SharedConstants.getGameVersion().getProtocolVersion();
					*///?}
					info.setStatus(info.protocolVersion == protocol
							? net.minecraft.client.network.ServerInfo.Status.SUCCESSFUL : net.minecraft.client.network.ServerInfo.Status.INCOMPATIBLE);
					client.execute(changed);
				};
				//? if >=1.21.11 {
				pinger.add(info, saver, done, net.minecraft.network.NetworkingBackend.remote(client.options.shouldUseNativeTransport()));
				//?} else {
				/*pinger.add(info, saver, done);
				*///?}
			} catch (java.net.UnknownHostException e) {
				info.setStatus(net.minecraft.client.network.ServerInfo.Status.UNREACHABLE);
				info.label = Text.translatable("multiplayer.status.cannot_resolve").formatted(net.minecraft.util.Formatting.DARK_RED);
				client.execute(changed);
			} catch (Exception e) {
				info.setStatus(net.minecraft.client.network.ServerInfo.Status.UNREACHABLE);
				info.label = Text.translatable("multiplayer.status.cannot_connect").formatted(net.minecraft.util.Formatting.DARK_RED);
				client.execute(changed);
			}
		});
	}

	/** Pings every server again (Refresh). */
	public static void resetPing(Server server) {
		server.info.setStatus(net.minecraft.client.network.ServerInfo.Status.INITIAL);
	}

	public static void join(Screen s, Server server) {
		//? if >=1.21.10 {
		screen(s).connect(server.info);
		//?} else {
		/*net.minecraft.client.gui.screen.multiplayer.ConnectScreen.connect(s, MinecraftClient.getInstance(),
				net.minecraft.client.network.ServerAddress.parse(server.info.address), server.info, false, null);
		*///?}
	}

	/** The vanilla list widget (kept for its logic, never shown). */
	public static net.minecraft.client.gui.widget.ClickableWidget vanillaList(Screen s) {
		for (var child : s.children()) {
			if (child instanceof net.minecraft.client.gui.screen.multiplayer.MultiplayerServerListWidget w) {
				VANILLA.put(s, new java.lang.ref.WeakReference<>(w));
				return w;
			}
		}
		var known = VANILLA.get(s);
		return known == null ? null : (net.minecraft.client.gui.widget.ClickableWidget) known.get();
	}

	/** Lays vanilla's list out in {@code x, y, w, h} (its entries follow). */
	static void place(net.minecraft.client.gui.widget.ClickableWidget list, int x, int y, int w, int h) {
		if (list instanceof net.minecraft.client.gui.screen.multiplayer.MultiplayerServerListWidget servers) {
			//? if >=1.21.10 {
			servers.position(w, h, x, y);
			//?} else {
			/*servers.position(w, h, y);
			servers.setX(x);
			*///?}
		}
	}

	/** Worlds on the local network (vanilla's list collects them while the screen is open). */
	public static List<Lan> lan(Screen s) {
		List<Lan> out = new ArrayList<>();
		if (vanillaList(s) instanceof net.minecraft.client.gui.screen.multiplayer.MultiplayerServerListWidget list) {
			for (var entry : list.children()) {
				if (entry instanceof net.minecraft.client.gui.screen.multiplayer.MultiplayerServerListWidget.LanServerEntry lan) {
					//? if >=1.21.10 {
					net.minecraft.client.network.LanServerInfo info = lanInfoOf(lan);
					//?} else {
					/*net.minecraft.client.network.LanServerInfo info = lan.getLanServerEntry();
					*///?}
					out.add(new Lan(lan, info == null ? "LAN World" : info.getMotd(), info == null ? "" : info.getAddressPort()));
				}
			}
		}
		return out;
	}

	//? if >=1.21.10 {
	/** The entry keeps its LanServerInfo private on these versions: found by its type. */
	private static net.minecraft.client.network.LanServerInfo lanInfoOf(Object entry) {
		for (java.lang.reflect.Field field : entry.getClass().getDeclaredFields()) {
			if (field.getType() == net.minecraft.client.network.LanServerInfo.class) {
				try {
					field.setAccessible(true);
					return (net.minecraft.client.network.LanServerInfo) field.get(entry);
				} catch (ReflectiveOperationException | RuntimeException e) {
					return null;
				}
			}
		}
		return null;
	}
	//?}

	public static void selectLan(Screen s, Lan lan) {
		if (vanillaList(s) instanceof net.minecraft.client.gui.screen.multiplayer.MultiplayerServerListWidget list) {
			list.setSelected((net.minecraft.client.gui.screen.multiplayer.MultiplayerServerListWidget.Entry) lan.entry());
		}
	}

	public static void joinLan(Screen s, Lan lan) {
		selectLan(s, lan);
		//? if >=1.21.10 {
		((net.minecraft.client.gui.screen.multiplayer.MultiplayerServerListWidget.Entry) lan.entry()).connect();
		//?} else {
		/*screen(s).connect();
		*///?}
	}

	/** Selects {@code server} in vanilla's hidden list, so its Join / Edit / Delete buttons act on it (null: nothing). */
	public static void select(Screen s, Server server) {
		net.minecraft.client.gui.widget.ClickableWidget w = vanillaList(s);
		if (!(w instanceof net.minecraft.client.gui.screen.multiplayer.MultiplayerServerListWidget list)) {
			return;
		}
		net.minecraft.client.gui.screen.multiplayer.MultiplayerServerListWidget.Entry pick = null;
		if (server != null) {
			for (var entry : list.children()) {
				if (entry instanceof net.minecraft.client.gui.screen.multiplayer.MultiplayerServerListWidget.ServerEntry se && se.getServer() == server.info) {
					pick = entry;
				}
			}
		}
		list.setSelected(pick);
	}

	private static void resetVanillaList(Screen s) {
		net.minecraft.client.gui.widget.ClickableWidget w = vanillaList(s);
		if (w instanceof net.minecraft.client.gui.screen.multiplayer.MultiplayerServerListWidget list) {
			list.setServers(screen(s).getServerList());
		}
	}
	//?} else {
	/*private static net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen screen(Screen s) {
		return (net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen) s;
	}

	public static boolean isServerScreen(Screen s) {
		return s instanceof net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
	}

	public static final class Server {
		final net.minecraft.client.multiplayer.ServerData info;

		Server(net.minecraft.client.multiplayer.ServerData info) {
			this.info = info;
		}

		public String name() {
			return info.name == null ? "" : info.name;
		}

		public String address() {
			return info.ip == null ? "" : info.ip;
		}

		public Text motd() {
			return info.motd == null ? Text.empty() : info.motd;
		}

		public Text players() {
			return info.status == null ? Text.empty() : info.status;
		}

		public Text version() {
			return info.version == null ? Text.empty() : info.version;
		}

		public long ping() {
			return info.ping;
		}

		public byte[] favicon() {
			return info.getIconBytes();
		}

		public State state() {
			return switch (info.state()) {
				case INITIAL -> State.WAITING;
				case PINGING -> State.PINGING;
				case SUCCESSFUL -> State.ONLINE;
				case INCOMPATIBLE -> State.INCOMPATIBLE;
				case UNREACHABLE -> State.OFFLINE;
			};
		}

		public Object raw() {
			return info;
		}
	}

	public static List<Server> servers(Screen s) {
		net.minecraft.client.multiplayer.ServerList list = screen(s).getServers();
		List<Server> out = new ArrayList<>();
		if (list == null) {
			return out;
		}
		for (int i = 0; i < list.size(); i++) {
			out.add(new Server(list.get(i)));
		}
		return out;
	}

	public static Server detached(String name, String address) {
		return new Server(new net.minecraft.client.multiplayer.ServerData(name, address, net.minecraft.client.multiplayer.ServerData.Type.OTHER));
	}

	public static void addToList(Screen s, String name, String address) {
		net.minecraft.client.multiplayer.ServerList list = screen(s).getServers();
		if (list == null || list.get(address) != null) {
			return;
		}
		list.add(new net.minecraft.client.multiplayer.ServerData(name, address, net.minecraft.client.multiplayer.ServerData.Type.OTHER), false);
		list.save();
		resetVanillaList(s);
	}

	public static void reorder(Screen s, List<Server> order) {
		net.minecraft.client.multiplayer.ServerList list = screen(s).getServers();
		if (list == null) {
			return;
		}
		// written slot by slot without saving: vanilla's swap writes servers.dat on every single call (minutes of freeze
		// when a card is dragged far down a long list)
		if (order.size() == list.size()) {
			for (int i = 0; i < order.size(); i++) {
				list.replace(i, order.get(i).info);
			}
		}
		SAVES.execute(list::save);   // the disk must not stall the frame the card lands in
		resetVanillaList(s);
	}

	public static void pingIfNeeded(Screen s, Server server, Runnable changed) {
		if (server.info.state() != net.minecraft.client.multiplayer.ServerData.State.INITIAL) {
			return;
		}
		start(screen(s).getPinger(), server.info, true, changed);
	}

	public static Object newPinger() {
		return new net.minecraft.client.multiplayer.ServerStatusPinger();
	}

	public static void tickPinger(Object pinger) {
		((net.minecraft.client.multiplayer.ServerStatusPinger) pinger).tick();
	}

	public static void cancelPinger(Object pinger) {
		((net.minecraft.client.multiplayer.ServerStatusPinger) pinger).removeAll();
	}

	public static void ping(Object pinger, Server server, Runnable changed) {
		start((net.minecraft.client.multiplayer.ServerStatusPinger) pinger, server.info, false, changed);
	}

	public static boolean validAddress(String address) {
		return net.minecraft.client.multiplayer.resolver.ServerAddress.isValidAddress(address);
	}

	private static void start(net.minecraft.client.multiplayer.ServerStatusPinger pinger, net.minecraft.client.multiplayer.ServerData info,
			boolean save, Runnable changed) {
		info.setState(net.minecraft.client.multiplayer.ServerData.State.PINGING);
		info.motd = net.minecraft.network.chat.Component.empty();
		info.status = net.minecraft.network.chat.Component.empty();
		MinecraftClient client = MinecraftClient.getInstance();
		PINGS.submit(() -> {
			try {
				Runnable saver = !save ? () -> {
				} : () -> client.execute(() -> net.minecraft.client.multiplayer.ServerList.saveSingleServer(info));
				Runnable done = () -> {
					info.setState(info.protocol == net.minecraft.SharedConstants.getCurrentVersion().protocolVersion()
							? net.minecraft.client.multiplayer.ServerData.State.SUCCESSFUL : net.minecraft.client.multiplayer.ServerData.State.INCOMPATIBLE);
					client.execute(changed);
				};
				pinger.pingServer(info, saver, done, net.minecraft.server.network.EventLoopGroupHolder.remote(client.options.useNativeTransport()));
			} catch (java.net.UnknownHostException e) {
				info.setState(net.minecraft.client.multiplayer.ServerData.State.UNREACHABLE);
				info.motd = net.minecraft.network.chat.Component.translatable("multiplayer.status.cannot_resolve").withStyle(net.minecraft.ChatFormatting.DARK_RED);
				client.execute(changed);
			} catch (Exception e) {
				info.setState(net.minecraft.client.multiplayer.ServerData.State.UNREACHABLE);
				info.motd = net.minecraft.network.chat.Component.translatable("multiplayer.status.cannot_connect").withStyle(net.minecraft.ChatFormatting.DARK_RED);
				client.execute(changed);
			}
		});
	}

	public static void resetPing(Server server) {
		server.info.setState(net.minecraft.client.multiplayer.ServerData.State.INITIAL);
	}

	public static void join(Screen s, Server server) {
		screen(s).join(server.info);
	}

	static void place(net.minecraft.client.gui.components.AbstractWidget list, int x, int y, int w, int h) {
		if (list instanceof net.minecraft.client.gui.screens.multiplayer.ServerSelectionList servers) {
			servers.updateSizeAndPosition(w, h, x, y);
		}
	}

	public static net.minecraft.client.gui.components.AbstractWidget vanillaList(Screen s) {
		for (var child : s.children()) {
			if (child instanceof net.minecraft.client.gui.screens.multiplayer.ServerSelectionList w) {
				VANILLA.put(s, new java.lang.ref.WeakReference<>(w));
				return w;
			}
		}
		var known = VANILLA.get(s);
		return known == null ? null : (net.minecraft.client.gui.components.AbstractWidget) known.get();
	}

	public static List<Lan> lan(Screen s) {
		List<Lan> out = new ArrayList<>();
		if (vanillaList(s) instanceof net.minecraft.client.gui.screens.multiplayer.ServerSelectionList list) {
			for (var entry : list.children()) {
				if (entry instanceof net.minecraft.client.gui.screens.multiplayer.ServerSelectionList.NetworkServerEntry network) {
					net.minecraft.client.server.LanServer server = lanServerOf(network);
					out.add(new Lan(network, server == null ? "LAN World" : server.getMotd(), server == null ? "" : server.getAddress()));
				}
			}
		}
		return out;
	}

	// The entry keeps its LanServer private: found by type (26.x ships unobfuscated, but this doesn't even need the name).
	private static net.minecraft.client.server.LanServer lanServerOf(Object entry) {
		for (java.lang.reflect.Field field : entry.getClass().getDeclaredFields()) {
			if (field.getType() == net.minecraft.client.server.LanServer.class) {
				try {
					field.setAccessible(true);
					return (net.minecraft.client.server.LanServer) field.get(entry);
				} catch (ReflectiveOperationException | RuntimeException e) {
					return null;
				}
			}
		}
		return null;
	}

	public static void selectLan(Screen s, Lan lan) {
		if (vanillaList(s) instanceof net.minecraft.client.gui.screens.multiplayer.ServerSelectionList list) {
			list.setSelected((net.minecraft.client.gui.screens.multiplayer.ServerSelectionList.Entry) lan.entry());
		}
	}

	public static void joinLan(Screen s, Lan lan) {
		selectLan(s, lan);
		((net.minecraft.client.gui.screens.multiplayer.ServerSelectionList.Entry) lan.entry()).join();
	}

	public static void select(Screen s, Server server) {
		var w = vanillaList(s);
		if (!(w instanceof net.minecraft.client.gui.screens.multiplayer.ServerSelectionList list)) {
			return;
		}
		net.minecraft.client.gui.screens.multiplayer.ServerSelectionList.Entry pick = null;
		if (server != null) {
			for (var entry : list.children()) {
				if (entry instanceof net.minecraft.client.gui.screens.multiplayer.ServerSelectionList.OnlineServerEntry se && se.getServerData() == server.info) {
					pick = entry;
				}
			}
		}
		list.setSelected(pick);
	}

	private static void resetVanillaList(Screen s) {
		var w = vanillaList(s);
		if (w instanceof net.minecraft.client.gui.screens.multiplayer.ServerSelectionList list) {
			list.updateOnlineServers(screen(s).getServers());
		}
	}
	*///?}
}
