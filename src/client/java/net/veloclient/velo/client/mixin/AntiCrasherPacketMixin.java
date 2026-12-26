package net.veloclient.velo.client.mixin;

//? if <26.1 {
import net.minecraft.network.listener.ClientCommonPacketListener;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.listener.PacketListener;
import net.minecraft.network.packet.Packet;
//?} else {
/*import net.minecraft.network.protocol.common.ClientCommonPacketListener;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketListener;
import net.minecraft.network.protocol.Packet;
*///?}
import net.veloclient.velo.client.modules.qol.AntiCrasherModule;
import net.veloclient.velo.client.report.SessionEvents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Drops flood packets before their listener applies them - see {@link AntiCrasherModule}. */
//? if <26.1 {
@Mixin(ClientConnection.class)
public abstract class AntiCrasherPacketMixin {

	@Inject(method = "handlePacket", at = @At("HEAD"), cancellable = true)
	private static void velo$antiCrasher(Packet<?> packet, PacketListener listener, CallbackInfo ci) {
		// the client's own connection only: in singleplayer and LAN hosting the built-in server's connection runs this
		// same method on its own network thread (the player's packets) - shared counters there crashed the world with a
		// ConcurrentModificationException and could drop the player's packets
		if (listener instanceof ClientCommonPacketListener && AntiCrasherModule.block(packet)) {
			ci.cancel();
		} else if (packet instanceof net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket && listener instanceof ClientCommonPacketListener) {
			SessionEvents.positionCorrected();
		}
	}
}
//?} else {
/*@Mixin(Connection.class)
public abstract class AntiCrasherPacketMixin {

	@Inject(method = "genericsFtw", at = @At("HEAD"), cancellable = true)
	private static void velo$antiCrasher(Packet<?> packet, PacketListener listener, CallbackInfo ci) {
		// the client's own connection only: in singleplayer and LAN hosting the built-in server's connection runs this
		// same method on its own network thread (the player's packets) - shared counters there crashed the world with a
		// ConcurrentModificationException and could drop the player's packets
		if (listener instanceof ClientCommonPacketListener && AntiCrasherModule.block(packet)) {
			ci.cancel();
		} else if (packet instanceof net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket && listener instanceof ClientCommonPacketListener) {
			SessionEvents.positionCorrected();
		}
	}
}
*///?}
