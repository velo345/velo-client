package net.veloclient.velo.client.mixin;

//? if <26.1 {
import net.minecraft.resource.ResourcePack;
import net.minecraft.resource.ResourceType;
import net.minecraft.resource.ZipResourcePack;
//?} else {
/*import net.minecraft.server.packs.FilePackResources;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
*///?}
import net.veloclient.velo.client.modules.performance.ZipIndex;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.Enumeration;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Listing a folder of a zip resource pack looks it up ({@link ZipIndex}) instead of walking the whole zip. */
//? if <26.1 {
@Mixin(ZipResourcePack.class)
public abstract class ZipPackIndexMixin {

	@Shadow
	private String appendOverlayPrefix(String path) {
		throw new AssertionError();
	}

	@Redirect(method = "findResources", at = @At(value = "INVOKE", target = "Ljava/util/zip/ZipFile;entries()Ljava/util/Enumeration;"), require = 0)
	private Enumeration<? extends ZipEntry> velo$folderOnly(ZipFile zip, ResourceType type, String namespace, String path,
			ResourcePack.ResultConsumer consumer) {
		return ZipIndex.under(zip, appendOverlayPrefix(type.getDirectory() + "/" + namespace + "/") + path + "/");
	}
}
//?} else {
/*@Mixin(FilePackResources.class)
public abstract class ZipPackIndexMixin {

	@Shadow
	private String addPrefix(String path) {
		throw new AssertionError();
	}

	@Redirect(method = "listResources", at = @At(value = "INVOKE", target = "Ljava/util/zip/ZipFile;entries()Ljava/util/Enumeration;"), require = 0)
	private Enumeration<? extends ZipEntry> velo$folderOnly(ZipFile zip, PackType type, String namespace, String path,
			PackResources.ResourceOutput output) {
		return ZipIndex.under(zip, addPrefix(type.getDirectory() + "/" + namespace + "/") + path + "/");
	}
}
*///?}
