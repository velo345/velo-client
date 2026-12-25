package net.veloclient.velo.client.mixin;

import io.netty.channel.Channel;
import net.minecraft.network.ClientConnection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The socket of a connection, for the byte counters of Network In / Out. */
@Mixin(ClientConnection.class)
public interface ConnectionChannelAccessor {

	@Accessor("channel")
	Channel velo$channel();
}
