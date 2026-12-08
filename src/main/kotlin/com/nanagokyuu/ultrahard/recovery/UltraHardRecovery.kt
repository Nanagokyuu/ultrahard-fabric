package com.nanagokyuu.ultrahard.recovery

import com.nanagokyuu.ultrahard.UltraHardMod
import com.nanagokyuu.ultrahard.UltraHardPlayerState
import com.nanagokyuu.ultrahard.combat.UltraHardCombatEffects
import com.nanagokyuu.ultrahard.difficulty.UltraHardDifficulties
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents
import net.minecraft.core.Registry
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.effect.MobEffect
import net.minecraft.world.effect.MobEffectCategory
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.LivingEntity

/**
 * 前期与中期恢复补给：
 * - 简易绷带：1.5 秒读条，完成瞬间止血（+1 生命 + 清除轻微中毒/减速），随后 6 秒恢复 3 生命；
 *   单次受 >= 2.0 有效伤害才打断持续治疗，避免被轻微刮擦打断。
 * - 滋补汤：2 秒读条，瞬间 +2 生命、补充 8 饱食度、6 秒恢复 4 生命，并附加 3 分钟「温饱」增益（免疫饥饿加速 + 治疗效果 +25%）。
 */
object UltraHardRecovery {
	const val BANDAGE_USE_TICKS = 30
	const val SOUP_USE_TICKS = 40
	const val BANDAGE_TICKS = 120
	const val SOUP_TICKS = 120
	const val SOUP_COOLDOWN_TICKS = 1_200
	const val WELL_FED_DURATION_TICKS = 3_600
	private const val INTERRUPT_DAMAGE_THRESHOLD = 2.0f

	val BANDAGED: net.minecraft.core.Holder.Reference<MobEffect> = Registry.registerForHolder<MobEffect, MobEffect>(
		BuiltInRegistries.MOB_EFFECT, UltraHardMod.id("bandaged"), RecoveryEffect(0.5f, 20),
	)
	val NOURISHING: net.minecraft.core.Holder.Reference<MobEffect> = Registry.registerForHolder<MobEffect, MobEffect>(
		BuiltInRegistries.MOB_EFFECT, UltraHardMod.id("nourishing"), RecoveryEffect(0.67f, 20),
	)

	fun register() {
		ServerLivingEntityEvents.AFTER_DAMAGE.register { entity, _, _, damage, blocked ->
			if (entity !is ServerPlayer || blocked || damage < INTERRUPT_DAMAGE_THRESHOLD) return@register
			val interruptedUse = entity.isUsingItem && entity.useItem.`is`(UltraHardRecoveryItems.SIMPLE_BANDAGE)
			if (interruptedUse) entity.stopUsingItem()
			val interruptedBandage = entity.removeEffect(BANDAGED)
			val interruptedSoup = entity.removeEffect(NOURISHING)
			when {
				interruptedUse || interruptedBandage ->
					entity.sendOverlayMessage(Component.translatable("message.ultrahard.bandage_interrupted"))
				interruptedSoup ->
					entity.sendOverlayMessage(Component.translatable("message.ultrahard.soup_interrupted"))
			}
		}
	}

	fun isRecovering(entity: LivingEntity): Boolean = entity.hasEffect(BANDAGED) || entity.hasEffect(NOURISHING)

	fun rejection(player: ServerPlayer, soup: Boolean): String? = when {
		!UltraHardDifficulties.isUltraHard(player.level()) -> "message.ultrahard.recovery_difficulty"
		!player.isAlive || player.isSpectator -> "message.ultrahard.recovery_unavailable"
		isRecovering(player) -> "message.ultrahard.already_recovering"
		// 滋补汤作为战前大餐，即使满血只要不在冷却中也可饮用以获得「温饱」增益；绷带仍要求未满血。
		!soup && player.health >= player.maxHealth -> "message.ultrahard.health_full"
		soup && soupCooldownRemaining(player) > 0 -> "message.ultrahard.soup_cooldown"
		else -> null
	}

	fun begin(player: ServerPlayer, soup: Boolean): Boolean {
		if (rejection(player, soup) != null) return false
		val effect = if (soup) NOURISHING else BANDAGED
		val duration = if (soup) SOUP_TICKS else BANDAGE_TICKS
		if (!player.addEffect(MobEffectInstance(effect, duration, 0, false, false, true))) return false

		if (soup) {
			player.heal(2.0f)
			player.addEffect(MobEffectInstance(UltraHardCombatEffects.WELL_FED, WELL_FED_DURATION_TICKS, 0, false, false, true))
			(player as UltraHardPlayerState).ultrahardSetSoupCooldownUntil(
				player.level().server.overworld().gameTime + SOUP_COOLDOWN_TICKS,
			)
			syncSoupCooldown(player)
		} else {
			// 绷带完成立刻止血：瞬回 1 点生命，并清除轻微减速或短效中毒。
			player.heal(1.0f)
			cleanseMinorDebuffs(player)
		}

		player.sendOverlayMessage(
			Component.translatable(
				if (soup) "message.ultrahard.soup_started" else "message.ultrahard.bandage_started",
			),
		)
		return true
	}

	private fun cleanseMinorDebuffs(player: ServerPlayer) {
		val poison = player.getEffect(MobEffects.POISON)
		if (poison != null && !poison.isInfiniteDuration && poison.duration <= 200) {
			player.removeEffect(MobEffects.POISON)
		}
		val slow = player.getEffect(MobEffects.SLOWNESS)
		if (slow != null && !slow.isInfiniteDuration && slow.duration <= 160) {
			player.removeEffect(MobEffects.SLOWNESS)
		}
	}

	private fun soupCooldownRemaining(player: ServerPlayer): Int {
		val until = (player as UltraHardPlayerState).ultrahardGetSoupCooldownUntil()
		return (until - player.level().server.overworld().gameTime).coerceIn(0L, SOUP_COOLDOWN_TICKS.toLong()).toInt()
	}

	fun syncSoupCooldown(player: ServerPlayer) {
		val remaining = soupCooldownRemaining(player)
		if (remaining > 0) player.cooldowns.addCooldown(UltraHardMod.id("nourishing_soup"), remaining)
	}

	private class RecoveryEffect(private val healing: Float, private val interval: Int) :
		MobEffect(MobEffectCategory.BENEFICIAL, 0xD9C99A) {
		override fun shouldApplyEffectTickThisTick(duration: Int, amplifier: Int): Boolean = true

		override fun applyEffectTick(level: ServerLevel, entity: LivingEntity, amplifier: Int): Boolean {
			if (!UltraHardDifficulties.isUltraHard(level) || !entity.isAlive || entity.isSpectator) return false
			val duration = entity.getEffect(BuiltInRegistries.MOB_EFFECT.wrapAsHolder(this))?.duration ?: return false
			if (duration % interval == 1) entity.heal(healing)
			return true
		}
	}
}
