package com.nanagokyuu.ultrahard.ai.combat

import com.nanagokyuu.ultrahard.ai.WorldAi
import com.nanagokyuu.ultrahard.difficulty.UltraHardDifficulties
import java.util.WeakHashMap
import kotlin.math.cos
import kotlin.math.sin
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.Mob
import net.minecraft.world.entity.ai.goal.FloatGoal
import net.minecraft.world.entity.monster.skeleton.AbstractSkeleton
import net.minecraft.world.entity.monster.zombie.Zombie
import net.minecraft.world.entity.player.Player
import net.minecraft.world.phys.Vec3

/** 亡灵共用的水中浮游与退路一格台阶后跳越障；脱离旧版 AiSupport，仅在超困难生效。 */
internal object UndeadMovement {
	private val jumpRetryAt = WeakHashMap<Mob, Long>()

	fun registerSwimming(skeleton: AbstractSkeleton) {
		val originalCanFloat = skeleton.navigation.canFloat()
		val goal = object : FloatGoal(skeleton) {
			override fun canUse(): Boolean {
				val enabled = (skeleton.level() as? ServerLevel)?.let(UltraHardDifficulties::isUltraHard) == true
				skeleton.navigation.setCanFloat(enabled || originalCanFloat)
				return enabled && skeleton.isInWater && super.canUse()
			}
		}
		skeleton.navigation.setCanFloat(originalCanFloat)
		skeleton.goalSelector.addGoal(0, goal)
	}

	fun tryBackwardJump(mob: Mob, retreating: Boolean = false) {
		if (mob !is Zombie && mob !is AbstractSkeleton) return
		val level = (mob.level() as? ServerLevel)?.takeIf(UltraHardDifficulties::isUltraHard) ?: return
		if (!mob.onGround() || mob.isPassenger || mob.isInWater || WorldAi.isSheltering(mob)) return
		val target = mob.target as? Player ?: return
		if (!target.isAlive || target.isCreative || target.isSpectator) return
		val now = level.gameTime
		if (now < (jumpRetryAt[mob] ?: Long.MIN_VALUE)) return

		val rawAway = mob.position().subtract(target.position())
		val horizontal = Vec3(rawAway.x, 0.0, rawAway.z)
		val away = if (horizontal.lengthSqr() < 1e-4) Vec3(1.0, 0.0, 0.0) else horizontal.normalize()
		val movement = mob.deltaMovement
		val path = mob.navigation.path
		val yaw = Math.toRadians(mob.yRot.toDouble())
		val input = Vec3(mob.xxa * cos(yaw) - mob.zza * sin(yaw), 0.0, mob.zza * cos(yaw) + mob.xxa * sin(yaw))
		val backingUp = retreating || input.dot(away) > 0.01 || movement.dot(away) > 0.01 ||
			(path != null && !path.isDone && path.getNextEntityPos(mob).subtract(mob.position()).dot(away) > 0.1)
		if (!backingUp && mob.distanceToSqr(target) > 9.0) return

		val offset = away.scale(1.1)
		val step = BlockPos.containing(mob.position().add(offset))
		if (!level.isLoaded(step) || !level.getBlockState(step).isFaceSturdy(level, step, Direction.UP)) return
		val landing = mob.position().add(offset.x, step.y + 1.0 - mob.y, offset.z)
		if (landing.y - mob.y !in 0.5..1.05 || !level.getFluidState(step.above()).isEmpty) return
		val box = mob.boundingBox
		if (!level.noCollision(mob, box.expandTowards(0.0, 1.25, 0.0))) return
		if (!level.noCollision(mob, box.move(0.0, 1.25, 0.0).expandTowards(offset.x, 0.0, offset.z))) return
		if (!level.noCollision(mob, box.move(landing.subtract(mob.position())))) return

		jumpRetryAt[mob] = now + 20L
		mob.jumpFromGround()
		mob.deltaMovement = Vec3(away.x * 0.28, mob.deltaMovement.y, away.z * 0.28)
	}

	fun clearAll() {
		jumpRetryAt.clear()
	}
}
