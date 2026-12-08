package com.nanagokyuu.ultrahard.mixin.ai;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.nanagokyuu.ultrahard.UltraHardAi;
import com.nanagokyuu.ultrahard.difficulty.UltraHardDifficulties;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 通用生物入口：兼容超困难默认装备生成、挂载唯一联盟执行大脑，以及同盟反内斗拦截。
 */
@Mixin(Mob.class)
public abstract class MobHardMixin {
	@ModifyExpressionValue(
			method = "populateDefaultEquipmentSlots",
			at = @At(
					value = "INVOKE",
					target = "Lnet/minecraft/world/level/Level;getDifficulty()Lnet/minecraft/world/Difficulty;"
			)
	)
	private Difficulty ultrahard$asHard(Difficulty original) {
		return UltraHardDifficulties.asHardCompatible(original);
	}

	/** 构造结束后挂载避阳、浮游与唯一联盟 Goal，避免在原版目标选择器初始化前访问它。 */
	@Inject(method = "<init>", at = @At("TAIL"))
	private void ultrahard$attachAllianceBehavior(CallbackInfo ci) {
		UltraHardAi.attachAllianceBehavior((Mob) (Object) this);
	}

	@Inject(method = "aiStep", at = @At("TAIL"))
	private void ultrahard$tryUndeadBackwardJump(CallbackInfo ci) {
		UltraHardAi.tryUndeadBackwardJump((Mob) (Object) this);
	}

	@Inject(method = "setTarget", at = @At("HEAD"), cancellable = true)
	private void ultrahard$ignoreAlliedRetaliation(LivingEntity target, CallbackInfo ci) {
		Mob self = (Mob) (Object) this;
		if (target != null && UltraHardAi.shouldIgnoreHostileRetaliation(self, target)) {
			ci.cancel();
		}
	}
}
