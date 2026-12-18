package net.veloclient.velo.client.compat;

//? if >=26.4 {
/*import com.mojang.brigadier.tree.RootCommandNode;

/^* 26.4 hid the server's command tree inside the connection's SuggestionBox (its dispatcher is protected). ^/
public final class CommandRoot {
	private static java.lang.reflect.Field dispatcher;

	private CommandRoot() {
	}

	@SuppressWarnings("unchecked")
	public static RootCommandNode<?> of(net.minecraft.client.multiplayer.ClientPacketListener connection) {
		try {
			var box = connection.commandSuggestions();
			if (dispatcher == null) {
				Class<?> type = box.getClass();
				while (dispatcher == null && type != null) {
					try {
						dispatcher = type.getDeclaredField("dispatcher");
					} catch (NoSuchFieldException e) {
						type = type.getSuperclass();
					}
				}
				dispatcher.setAccessible(true);
			}
			return ((com.mojang.brigadier.CommandDispatcher<?>) dispatcher.get(box)).getRoot();
		} catch (Throwable t) {
			return new RootCommandNode<>();
		}
	}
}
*///?}
