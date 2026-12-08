package com.nanagokyuu.ultrahard.events.player

import com.nanagokyuu.ultrahard.UltraHardPlayerState
import com.nanagokyuu.ultrahard.combat.UltraHardCombatEffects
import com.nanagokyuu.ultrahard.config.UltraHardConfigs
import com.nanagokyuu.ultrahard.difficulty.UltraHardDifficulties
import com.nanagokyuu.ultrahard.events.UltraHardKillStreak
import com.nanagokyuu.ultrahard.events.UltraHardLifesteal
import com.nanagokyuu.ultrahard.events.UltraHardSleep
import com.nanagokyuu.ultrahard.recovery.UltraHardRecovery
import com.nanagokyuu.ultrahard.survival.CampfireRespite
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.player.Player

/** 注册玩家 tick、饥饿消耗（温饱可抵消加速）、营火休整、战意衰减及重生状态迁移。 */
internal object UltraHardPlayerEvents {
	fun register() {
		ServerTickEvents.END_SERVER_TICK.register { server ->
			val currentTick = server.overworld().gameTime
			for (player in server.playerList.players) {
				UltraHardKillStreak.trackGameMode(player)
				UltraHardKillStreak.syncCombatExperience(player)
				if (!UltraHardDifficulties.isUltraHard(player.level())) {
					UltraHardKillStreak.clear(player)
					UltraHardLifesteal.clear(player)
					UltraHardSleep.clear(player)
					CampfireRespite.clear(player)
					continue
				}
				initializeFoodClock(player, currentTick)
				UltraHardSleep.updateSleepState(player)
				UltraHardSleep.healSleepingPlayer(player)
				UltraHardLifesteal.tick(player, currentTick)
				UltraHardKillStreak.tick(player, currentTick)
				CampfireRespite.tick(player, currentTick)
			}
			val onlinePlayerIds = server.playerList.players.map { it.uuid }.toSet()
			UltraHardLifesteal.clearOffline(onlinePlayerIds)
			UltraHardSleep.clearOffline(onlinePlayerIds)
			UltraHardKillStreak.clearOffline(onlinePlayerIds)
			CampfireRespite.clearOffline(onlinePlayerIds)
		}
	}

	@JvmStatic
	fun hungerExhaustionMultiplier(player: Player): Float {
		if (player !is ServerPlayer || !UltraHardDifficulties.isUltraHard(player.level())) return 1.0f
		// 滋补汤赋予的「温饱」状态抵消超困难饥饿加速。
		if (player.hasEffect(UltraHardCombatEffects.WELL_FED)) return 1.0f
		val state = player as UltraHardPlayerState
		val currentTick = player.level().gameTime
		if (state.ultrahardGetLastFoodTick() == Long.MIN_VALUE) return UltraHardConfigs.values.hungerExhaustionMultiplier
		val starvingTicks = UltraHardConfigs.values.starvingAfterDays.toLong() * TICKS_PER_DAY
		return if (currentTick - state.ultrahardGetLastFoodTick() > starvingTicks) {
			UltraHardConfigs.values.starvingExhaustionMultiplier
		} else {
			UltraHardConfigs.values.hungerExhaustionMultiplier
		}
	}

	@JvmStatic
	fun recordEating(player: Player) {
		if (player is ServerPlayer && UltraHardDifficulties.isUltraHard(player.level())) {
			(player as UltraHardPlayerState).ultrahardSetLastFoodTick(player.level().gameTime)
		}
	}

	fun copyPlayerState(oldPlayer: ServerPlayer, newPlayer: ServerPlayer) {
		val oldState = oldPlayer as UltraHardPlayerState
		val newState = newPlayer as UltraHardPlayerState
		// 死亡重生时重置未进食计时，避免复活后立即背负 1.75x 饥饿惩罚；切维度则保留原记录。
		newState.ultrahardSetLastFoodTick(
			if (oldPlayer.isAlive) oldState.ultrahardGetLastFoodTick() else newPlayer.level().gameTime,
		)
		newState.ultrahardSetLastSleepHealingDay(oldState.ultrahardGetLastSleepHealingDay())
		newState.ultrahardSetLifeCombatExperience(if (oldPlayer.isAlive) oldState.ultrahardGetLifeCombatExperience() else 0)
		newState.ultrahardSetReceivedRulesBook(oldState.ultrahardHasReceivedRulesBook())
		newState.ultrahardSetSoupCooldownUntil(oldState.ultrahardGetSoupCooldownUntil())
		UltraHardRecovery.syncSoupCooldown(newPlayer)
	}

	private fun initializeFoodClock(player: ServerPlayer, currentTick: Long) {
		val state = player as UltraHardPlayerState
		if (state.ultrahardGetLastFoodTick() == Long.MIN_VALUE) state.ultrahardSetLastFoodTick(currentTick)
	}

	private const val TICKS_PER_DAY = 24_000L
}
