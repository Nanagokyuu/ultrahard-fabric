package com.nanagokyuu.ultrahard.mixin.ai;

import com.nanagokyuu.ultrahard.difficulty.UltraHardDifficulties;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.ai.goal.BreakDoorGoal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * 统一在 BreakDoorGoal.isValidDifficulty 将 ULTRAHARD 映射为 HARD，
 * 取代原先僵尸/卫道士中脆弱的 lambda$static$0 注入。
 */
@Mixin(BreakDoorGoal.class)
public abstract class BreakDoorGoalHardMixin {
	@ModifyVariable(method = "isValidDifficulty", at = @At("HEAD"), argsOnly = true)
	private Difficulty ultrahard$asHard(Difficulty difficulty) {
		return UltraHardDifficulties.asHardCompatible(difficulty);
	}
}
