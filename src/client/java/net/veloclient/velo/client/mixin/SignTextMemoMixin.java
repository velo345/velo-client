package net.veloclient.velo.client.mixin;

import net.veloclient.velo.client.util.SignTextMemo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Holds {@link SignTextMemo}. */
//? if <26.1 {
@Mixin(net.minecraft.block.entity.SignText.class)
//?} else {
/*@Mixin(net.minecraft.world.level.block.entity.SignText.class)
*///?}
public abstract class SignTextMemoMixin implements SignTextMemo {

	@Unique
	private Boolean velo$plain;
	@Unique
	private Boolean velo$filtered;

	@Override
	public Boolean velo$hasText(boolean filtered) {
		return filtered ? velo$filtered : velo$plain;
	}

	@Override
	public void velo$setHasText(boolean filtered, boolean hasText) {
		if (filtered) {
			velo$filtered = hasText;
		} else {
			velo$plain = hasText;
		}
	}
}
