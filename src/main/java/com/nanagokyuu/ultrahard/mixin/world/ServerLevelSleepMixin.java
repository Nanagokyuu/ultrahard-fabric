package com.nanagokyuu.ultrahard.mixin.world;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.nanagokyuu.ultrahard.bloodmoon.BloodMoon;
import com.nanagokyuu.ultrahard.difficulty.UltraHardDifficulties;
import com.nanagokyuu.ultrahard.events.UltraHardSleep;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 在原版深睡眠人数条件检查时结算超困难睡眠治疗：
 * - 普通夜晚：先结算治疗再沿用原版跳夜；
 * - 血月之夜：结算睡眠治疗并轻柔唤醒玩家，但返回 false 阻止跳过血月夜。
 */
@Mixin(ServerLevel.class)
public abstract class ServerLevelSleepMixin {
	@ModifyExpressionValue(
			method = "tick",
			at = @At(
					value = "INVOKE",
					target = "Lnet/minecraft/server/players/SleepStatus;areEnoughDeepSleeping(ILjava/util/List;)Z"
			)
	)
	private boolean ultrahard$checkRestBeforeSkippingNight(boolean original) {
		ServerLevel level = (ServerLevel) (Object) this;
		if (!original || !UltraHardDifficulties.isUltraHard(level)) {
			return original;
		}
		if (BloodMoon.isBloodMoon(level)) {
			// 血月允许睡觉回血，但不跳过血月夜：结算治疗后唤醒所有入睡玩家。
			level.players().stream().filter(ServerPlayer::isSleeping).forEach(UltraHardSleep::wakeWithoutSkippingBloodMoon);
			return false;
		}
		level.players().stream().filter(ServerPlayer::isSleeping).forEach(UltraHardSleep::healSleepingPlayer);
		return true;
	}
}
