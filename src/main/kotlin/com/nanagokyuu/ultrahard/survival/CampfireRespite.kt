package com.nanagokyuu.ultrahard.survival

import com.nanagokyuu.ultrahard.combat.CombatMath
import com.nanagokyuu.ultrahard.config.UltraHardConfigs
import com.nanagokyuu.ultrahard.difficulty.UltraHardDifficulties
import java.util.UUID
import kotlin.math.ceil
import net.minecraft.core.BlockPos
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.effect.MobEffectCategory
import net.minecraft.world.entity.monster.Enemy
import net.minecraft.world.entity.monster.Monster
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.CampfireBlock
import net.minecraft.world.phys.Vec3

/**
 * 营火休整（Campfire Respite）：
 * 玩家在点燃的营火 / 灵魂营火旁脱战静坐或潜行 3 秒后，可缓慢回复生命至最大值的 60% / 70%。
 * 灵魂营火还会加速净化身上的有害状态效果。既保留 UHC 压力，又赋予远征扎营的生存仪式感。
 */
internal object CampfireRespite {
	private data class RespiteState(
		var lastHurtTick: Long = Long.MIN_VALUE,
		var restStartTick: Long = Long.MIN_VALUE,
		var lastHealTick: Long = Long.MIN_VALUE,
		var lastPos: Vec3 = Vec3.ZERO,
		var announced: Boolean = false,
	)

	private val states = HashMap<UUID, RespiteState>()

	fun recordHurt(player: ServerPlayer, gameTime: Long) {
		val state = states.getOrPut(player.uuid) { RespiteState(lastPos = player.position()) }
		state.lastHurtTick = gameTime
		state.restStartTick = Long.MIN_VALUE
		state.announced = false
	}

	fun tick(player: ServerPlayer, currentTick: Long) {
		if (currentTick % 20L != 0L) return
		val level = player.level()
		if (!UltraHardDifficulties.isUltraHard(level) || !player.isAlive || player.isCreative || player.isSpectator) {
			states.remove(player.uuid)
			return
		}

		val state = states.getOrPut(player.uuid) { RespiteState(lastPos = player.position()) }
		val pos = player.position()
		val movedFar = pos.distanceToSqr(state.lastPos) > 0.36
		state.lastPos = pos

		val config = UltraHardConfigs.values
		if (currentTick - state.lastHurtTick < 80L || (movedFar && !player.isShiftKeyDown)) {
			state.restStartTick = Long.MIN_VALUE
			state.announced = false
			return
		}

		val campfire = findLitCampfire(level, player.blockPosition(), config.campfireHealRadius, config.campfireSoulHealRadius)
		if (campfire == null) {
			state.restStartTick = Long.MIN_VALUE
			state.announced = false
			return
		}

		val isSoul = campfire.second
		val cap = CombatMath.campfireHealCap(
			player.maxHealth,
			isSoul,
			config.campfireHealCapFraction,
			config.campfireSoulHealCapFraction,
		)

		val hasHarmful = isSoul && player.activeEffects.any {
			!it.isInfiniteDuration && it.effect.value().category == MobEffectCategory.HARMFUL
		}
		if (player.health >= cap && !hasHarmful) {
			state.restStartTick = Long.MIN_VALUE
			state.announced = false
			return
		}

		// 周围存在敌对生物时无法安稳休整。
		val hostileRadius = config.campfireHostileCheckRadius
		val nearbyHostile = level.getEntities(player, player.boundingBox.inflate(hostileRadius)) {
			it.isAlive && (it is Enemy || it is Monster) && it.distanceToSqr(player) <= hostileRadius * hostileRadius
		}.isNotEmpty()
		if (nearbyHostile) {
			state.restStartTick = Long.MIN_VALUE
			state.announced = false
			return
		}

		if (state.restStartTick == Long.MIN_VALUE) {
			state.restStartTick = currentTick
			return
		}
		if (currentTick - state.restStartTick < 60L) return

		if (!state.announced) {
			state.announced = true
			player.sendOverlayMessage(
				Component.translatable(
					if (isSoul) "message.ultrahard.campfire_soul_respite" else "message.ultrahard.campfire_respite",
				),
			)
		}

		if (currentTick - state.lastHealTick < 40L) return
		state.lastHealTick = currentTick

		if (player.health < cap) {
			val healAmount = minOf(1.0f, cap - player.health)
			if (healAmount > 0.0f) {
				player.heal(healAmount)
			}
		}

		if (isSoul) {
			// 灵魂营火额外缩短负面状态剩余时间
			val harmful = player.activeEffects.filter {
				!it.isInfiniteDuration && it.effect.value().category == MobEffectCategory.HARMFUL
			}
			for (effect in harmful) {
				val remaining = effect.duration - 40
				if (remaining <= 0) {
					player.removeEffect(effect.effect)
				} else {
					player.forceAddEffect(
						net.minecraft.world.effect.MobEffectInstance(
							effect.effect,
							remaining,
							effect.amplifier,
							effect.isAmbient,
							effect.isVisible,
							effect.showIcon(),
						),
						null,
					)
				}
			}
		}

		val particle = if (isSoul) ParticleTypes.SOUL_FIRE_FLAME else ParticleTypes.HEART
		level.sendParticles(particle, player.x, player.y + 1.2, player.z, 3, 0.35, 0.25, 0.35, 0.02)
	}

	private fun findLitCampfire(
		level: ServerLevel,
		center: BlockPos,
		normalRadius: Double,
		soulRadius: Double,
	): Pair<BlockPos, Boolean>? {
		val maxRadius = ceil(maxOf(normalRadius, soulRadius)).toInt().coerceIn(1, 10)
		var bestNormal: BlockPos? = null
		var bestNormalDist = normalRadius * normalRadius
		var bestSoul: BlockPos? = null
		var bestSoulDist = soulRadius * soulRadius

		for (dx in -maxRadius..maxRadius) {
			for (dy in -2..2) {
				for (dz in -maxRadius..maxRadius) {
					val pos = center.offset(dx, dy, dz)
					if (!level.isLoaded(pos)) continue
					val state = level.getBlockState(pos)
					if (state.block !is CampfireBlock) continue
					if (!state.getValue(CampfireBlock.LIT)) continue
					val distSqr = pos.distSqr(center)
					if (state.`is`(Blocks.SOUL_CAMPFIRE)) {
						if (distSqr <= bestSoulDist) {
							bestSoulDist = distSqr
							bestSoul = pos
						}
					} else if (state.`is`(Blocks.CAMPFIRE)) {
						if (distSqr <= bestNormalDist) {
							bestNormalDist = distSqr
							bestNormal = pos
						}
					}
				}
			}
		}
		if (bestSoul != null) return bestSoul to true
		if (bestNormal != null) return bestNormal to false
		return null
	}

	fun clear(player: ServerPlayer) {
		states.remove(player.uuid)
	}

	fun clearOffline(onlineIds: Set<UUID>) {
		states.keys.removeIf { it !in onlineIds }
	}

	fun clearAll() {
		states.clear()
	}
}
