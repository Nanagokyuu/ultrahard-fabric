package com.nanagokyuu.ultrahard.mixin.ai;

import com.nanagokyuu.ultrahard.UltraHardAi;
import net.minecraft.world.entity.ai.goal.RangedBowAttackGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.monster.skeleton.AbstractSkeleton;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 保留骷髅后退越障能力，同时移除了旧版每 tick 强制打断蓄力（stopUsingItem + cancel）的呆板几何站位逻辑，
 * 让骷髅保持流畅自然的拉弓与走位节奏。
 */
@Mixin(RangedBowAttackGoal.class)
public abstract class RangedBowAttackGoalMixin {
	@Shadow @Final private Monster mob;
	@Shadow private boolean strafingBackwards;

	@Inject(method = "tick", at = @At("TAIL"))
	private void ultrahard$jumpBackwardOverStep(CallbackInfo ci) {
		if (strafingBackwards && mob instanceof AbstractSkeleton skeleton) {
			UltraHardAi.trySkeletonBackwardJump(skeleton);
		}
	}
}
