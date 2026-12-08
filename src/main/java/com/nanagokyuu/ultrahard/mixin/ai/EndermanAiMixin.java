package com.nanagokyuu.ultrahard.mixin.ai;

import com.nanagokyuu.ultrahard.UltraHardAi;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.EnderMan;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 拦截末影人独立的目标设置入口以抑制同盟/友军误伤报复；盲区协同瞬移由联盟 Goal 统一驱动。
 */
@Mixin(EnderMan.class)
public abstract class EndermanAiMixin {
	@Inject(method = "setTarget", at = @At("HEAD"), cancellable = true)
	private void ultrahard$ignoreHostileRetaliation(LivingEntity target, CallbackInfo ci) {
		EnderMan self = (EnderMan) (Object) this;
		if (target != null && UltraHardAi.shouldIgnoreHostileRetaliation(self, target)) {
			ci.cancel();
		}
	}
}
