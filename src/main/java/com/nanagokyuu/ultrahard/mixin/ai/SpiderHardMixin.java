package com.nanagokyuu.ultrahard.mixin.ai;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.nanagokyuu.ultrahard.difficulty.UltraHardDifficulties;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.monster.spider.Spider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 使超困难下蜘蛛生成增益沿用原版困难分支；侧袭、吐丝与蓄力飞扑由联盟 Goal 统一驱动。
 */
@Mixin(Spider.class)
public abstract class SpiderHardMixin {
	@ModifyExpressionValue(
			method = "finalizeSpawn",
			at = @At(
					value = "INVOKE",
					target = "Lnet/minecraft/world/level/ServerLevelAccessor;getDifficulty()Lnet/minecraft/world/Difficulty;"
			)
	)
	private Difficulty ultrahard$asHard(Difficulty original) {
		return UltraHardDifficulties.asHardCompatible(original);
	}
}
