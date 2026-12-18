package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

// Vanilla's crash report compares stack frames with getFileName().equals(..); frames from classes without a
// SourceFile attribute (obfuscated or stripped mods) return null there, so building the crash report threw an NPE
// and the game quit with exit code 0 - the real crash was never written anywhere (BUG-222). A missing file name now
// reads as "" so the report is written normally.
//? if >=26.1 {
/*@Mixin(targets = "net.minecraft.CrashReportCategory")
public abstract class CrashReportFileNameMixin {

	@Redirect(method = "validateStackTrace", at = @At(value = "INVOKE", target = "Ljava/lang/StackTraceElement;getFileName()Ljava/lang/String;"),
			require = 0)
	private String velo$fileName(StackTraceElement element) {
		String name = element.getFileName();
		return name != null ? name : "";
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.util.crash.CrashReportSection")
public abstract class CrashReportFileNameMixin {

	@Redirect(method = "shouldGenerateStackTrace", at = @At(value = "INVOKE", target = "Ljava/lang/StackTraceElement;getFileName()Ljava/lang/String;"),
			require = 0)
	private String velo$fileName(StackTraceElement element) {
		String name = element.getFileName();
		return name != null ? name : "";
	}
}
//?}
