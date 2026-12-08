package com.nanagokyuu.ultrahard.events

import com.nanagokyuu.ultrahard.UltraHardPlayerState
import com.nanagokyuu.ultrahard.bloodmoon.BloodMoon
import com.nanagokyuu.ultrahard.config.UltraHardConfigs
import com.nanagokyuu.ultrahard.difficulty.UltraHardDifficulties
import java.util.UUID
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer

/**
 * 管理超困难的每日睡眠治疗：
 * - 普通夜晚：连续睡满 5 秒（100 tick）结算一次每日回血，沿用原版人数跳夜。
 * - 血月之夜：允许入睡并照常结算睡眠治疗，但不跳过血月夜；结算完成后轻柔唤醒并提示。
 */
internal object UltraHardSleep {
	private data class SleepState(
		val calendarDay: Long,
		var healingReported: Boolean = false,
	)

	private val sleepStates = HashMap<UUID, SleepState>()

	fun updateSleepState(player: ServerPlayer) {
		if (!player.isSleeping) {
			sleepStates.remove(player.uuid)
			return
		}
		val day = Math.floorDiv(player.level().overworldClockTime, TICKS_PER_DAY)
		if (sleepStates[player.uuid]?.calendarDay == day) return
		sleepStates[player.uuid] = SleepState(day)
		val messageKey = if (BloodMoon.isBloodMoon(player.level())) {
			"message.ultrahard.sleep_started_bloodmoon"
		} else {
			"message.ultrahard.sleep_started"
		}
		player.sendOverlayMessage(Component.translatable(messageKey))
	}

	@JvmStatic
	fun healSleepingPlayer(player: ServerPlayer) {
		if (!UltraHardDifficulties.isUltraHard(player.level()) || !player.isAlive
			|| !player.isSleeping || player.sleepTimer < SLEEP_HEALING_DELAY_TICKS) return
		val sleepState = sleepStates[player.uuid] ?: return
		val state = player as UltraHardPlayerState
		val day = sleepState.calendarDay
		if (state.ultrahardGetLastSleepHealingDay() == day) return

		state.ultrahardSetLastSleepHealingDay(day)
		val config = UltraHardConfigs.values
		val healing = (player.maxHealth * config.sleepHealingFraction)
			.coerceIn(config.sleepHealingMinimum, config.sleepHealingMaximum)
		player.heal(healing)
		if (!sleepState.healingReported) {
			sleepState.healingReported = true
			player.sendOverlayMessage(
				Component.translatable("message.ultrahard.sleep_healed", "%.1f".format(healing)),
			)
		}
	}

	/** 血月期间满足深睡眠条件时：先结算全员睡眠治疗，再轻柔唤醒并阻止跳过血月夜。 */
	@JvmStatic
	fun wakeWithoutSkippingBloodMoon(player: ServerPlayer) {
		healSleepingPlayer(player)
		if (player.isSleeping) {
			player.stopSleepInBed(false, true)
			player.sendOverlayMessage(Component.translatable("message.ultrahard.blood_moon_sleep_no_skip"))
		}
	}

	fun clear(player: ServerPlayer) {
		sleepStates.remove(player.uuid)
	}

	fun clearOffline(playerIds: Set<UUID>) {
		sleepStates.keys.removeIf { it !in playerIds }
	}

	fun clearAll() {
		sleepStates.clear()
	}

	private const val TICKS_PER_DAY = 24_000L
	private const val SLEEP_HEALING_DELAY_TICKS = 100
}
