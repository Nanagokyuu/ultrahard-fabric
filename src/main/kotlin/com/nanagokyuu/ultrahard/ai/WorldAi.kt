package com.nanagokyuu.ultrahard.ai

import com.nanagokyuu.ultrahard.config.UltraHardConfigs
import com.nanagokyuu.ultrahard.difficulty.UltraHardDifficulties
import com.nanagokyuu.ultrahard.mixin.accessor.MobSunProtectionAccessor
import java.util.EnumSet
import java.util.WeakHashMap
import kotlin.math.abs
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.tags.EntityTypeTags
import net.minecraft.tags.FluidTags
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.Mob
import net.minecraft.world.entity.ai.goal.Goal
import net.minecraft.world.entity.monster.Enemy
import net.minecraft.world.entity.monster.Monster
import net.minecraft.world.entity.monster.Phantom
import net.minecraft.world.phys.Vec3

/**
 * 负责与世界环境相关的 AI：白天会自燃的亡灵寻找避阳位置。
 * 仅挂载于 BURN_IN_DAYLIGHT 亡灵、雨天豁免、采用由近及远螺旋采样。
 */
internal object WorldAi {
	private val sheltering = WeakHashMap<Mob, Boolean>()

	fun isSheltering(mob: Mob): Boolean = sheltering[mob] == true

	fun registerUndeadShelter(mob: Mob) {
		if (mob is Phantom || !mob.`is`(EntityTypeTags.UNDEAD) || !mob.`is`(EntityTypeTags.BURN_IN_DAYLIGHT)) {
			return
		}
		mob.goalSelector.addGoal(1, UndeadShelterGoal(mob))
	}

	private fun isShelter(level: ServerLevel, mob: Mob, candidate: BlockPos): Boolean {
		if (!level.isLoaded(candidate)) return false
		val water = level.getFluidState(candidate).`is`(FluidTags.WATER)
		val shade = level.getBlockState(candidate).isAir
			&& level.getBlockState(candidate.below()).isFaceSturdy(level, candidate.below(), Direction.UP)
			&& !level.canSeeSky(BlockPos.containing(candidate.x + 0.5, candidate.y + mob.eyeHeight.toDouble(), candidate.z + 0.5))
		return (water || shade) && level.noCollision(mob, mob.boundingBox.move(Vec3.atBottomCenterOf(candidate).subtract(mob.position())))
	}

	fun shouldPrioritizeNearbyPlayer(mob: Mob): Boolean {
		val level = (mob.level() as? ServerLevel)?.takeIf(UltraHardDifficulties::isUltraHard) ?: return false
		if (!mob.`is`(EntityTypeTags.UNDEAD) || !(mob is Enemy || mob is Monster)) return false
		return level.players().any { isNearbyPlayer(mob, it) }
	}

	fun isNearbyPlayer(mob: Mob, player: LivingEntity?): Boolean {
		return player is ServerPlayer && player.level() === mob.level()
			&& player.isAlive && !player.isSpectator && !player.isCreative && mob.canAttack(player)
			&& abs(player.x - mob.x) <= 8.0
			&& abs(player.z - mob.z) <= 8.0
			&& abs(player.y - mob.y) <= 8.0
	}

	fun clearAll() {
		sheltering.clear()
	}

	private class UndeadShelterGoal(private val mob: Mob) : Goal() {
		private var destination: BlockPos? = null
		private var searchedFrom: BlockPos? = null
		private var searchAfter = 0L
		private var seekingWater = false

		init {
			setFlags(EnumSet.of(Flag.MOVE))
		}

		private fun isScheduled(): Boolean =
			Math.floorMod(mob.tickCount.toLong() + mob.id, UltraHardConfigs.values.undeadShelterSearchIntervalTicks.toLong()) == 0L

		private fun eligibleLevel(): ServerLevel? {
			val level = (mob.level() as? ServerLevel)?.takeIf(UltraHardDifficulties::isUltraHard) ?: return null
			if (shouldPrioritizeNearbyPlayer(mob)) {
				searchAfter = 0L
				searchedFrom = null
				return null
			}
			if (!mob.isAlive || mob.fireImmune()) return null
			val protectionSlot = (mob as MobSunProtectionAccessor).`ultrahard$getSunProtectionSlot`()
			if (!mob.getItemBySlot(protectionSlot).isEmpty) {
				searchAfter = 0L
				searchedFrom = null
				return null
			}
			val isOnFire = mob.isOnFire
			if (!isOnFire && level.isRainingAt(mob.blockPosition())) return null
			val daytime = level.dimensionType().hasSkyLight() && !level.dimensionType().hasFixedTime()
				&& Math.floorMod(level.defaultClockTime, 24_000L) < 13_000L
			return level.takeIf { daytime || isOnFire }
		}

		override fun canUse(): Boolean {
			val level = eligibleLevel() ?: return false
			return findDestination(level)
		}

		override fun canContinueToUse(): Boolean = eligibleLevel() != null && destination != null

		override fun requiresUpdateEveryTick(): Boolean = false

		override fun start() {
			sheltering[mob] = true
			mob.navigation.stop()
		}

		override fun stop() {
			sheltering.remove(mob)
			destination = null
			mob.navigation.stop()
			mob.moveControl.setWait()
		}

		override fun tick() {
			val level = eligibleLevel() ?: return
			val current = mob.blockPosition()
			val wantsWater = mob.isOnFire && !mob.isInWater
			if (!wantsWater && isShelter(level, mob, current)) destination = current
			if (wantsWater != seekingWater) {
				searchAfter = 0L
				if (wantsWater) destination = null
				seekingWater = wantsWater
			}
			val target = destination
			if (target == null || !isShelter(level, mob, target)) {
				destination = null
				mob.navigation.stop()
				mob.moveControl.setWait()
				if (!findDestination(level)) return
			}
			val selected = destination ?: return
			if (current == selected && isShelter(level, mob, current)) {
				mob.navigation.stop()
				mob.moveControl.setWait()
				return
			}
			if (!isScheduled()) return
			if (!mob.navigation.isDone && mob.navigation.path?.target == selected) return
			val path = mob.navigation.createPath(selected, 0)
			if (path != null && path.canReach() && mob.navigation.moveTo(path, UltraHardConfigs.values.undeadShelterSpeed)) return
			destination = null
			searchAfter = level.gameTime + 100L
			searchedFrom = current
		}

		private fun findDestination(level: ServerLevel): Boolean {
			val center = mob.blockPosition()
			val now = level.gameTime
			val wantsWater = mob.isOnFire && !mob.isInWater
			if (seekingWater != wantsWater) searchAfter = 0L
			seekingWater = wantsWater
			if (!wantsWater && isShelter(level, mob, center)) {
				destination = center
				return true
			}
			if (now < searchAfter && searchedFrom?.distSqr(center)?.let { it < 16.0 } == true) return false
			if (!isScheduled()) return false
			searchedFrom = center
			searchAfter = now + 100L

			val maxRadius = UltraHardConfigs.values.undeadShelterSearchRadius.coerceIn(1, 8)
			val candidates = ArrayList<BlockPos>(24)
			outer@ for (r in 1..maxRadius) {
				for (dx in -r..r) {
					for (dz in -r..r) {
						if (abs(dx) != r && abs(dz) != r) continue
						for (dy in 0..1) {
							val candidate = center.offset(dx, dy, dz)
							if (isShelter(level, mob, candidate)) {
								candidates.add(candidate)
								if (candidates.size >= 24) break@outer
							}
						}
					}
				}
			}

			val ranked = candidates.sortedWith(
				compareBy<BlockPos> {
					if (wantsWater && !level.getFluidState(it).`is`(FluidTags.WATER)) 1 else 0
				}.thenBy { it.distSqr(center) },
			)
			for (candidate in ranked.take(4)) {
				val path = mob.navigation.createPath(candidate, 0)
				if (path != null && path.canReach()) {
					destination = candidate
					return true
				}
			}
			return false
		}
	}
}
