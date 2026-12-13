package net.veloclient.velo.client.mixin;

//? if <26.1 {
import net.minecraft.network.ClientConnection;
import net.minecraft.network.listener.PacketListener;
import net.minecraft.network.packet.Packet;
//?} else {
/*import net.minecraft.network.Connection;
import net.minecraft.network.PacketListener;
import net.minecraft.network.protocol.Packet;
*///?}
import net.veloclient.velo.client.modules.qol.AntiCrasherModule;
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
		if (AntiCrasherModule.block(packet)) {
			ci.cancel();
		}
	}
}
//?} else {
/*@Mixin(Connection.class)
public abstract class AntiCrasherPacketMixin {

	@Inject(method = "genericsFtw", at = @At("HEAD"), cancellable = true)
	private static void velo$antiCrasher(Packet<?> packet, PacketListener listener, CallbackInfo ci) {
		if (AntiCrasherModule.block(packet)) {
			ci.cancel();
		}
	}
}
*///?}
