package com.nanagokyuu.ultrahard.ai.executor

import com.nanagokyuu.ultrahard.ai.alliance.AllianceManager
import com.nanagokyuu.ultrahard.ai.alliance.SignalType
import com.nanagokyuu.ultrahard.config.UltraHardConfigs
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import net.minecraft.core.BlockPos
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.Mob
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

/**
 * 服务端托管的「蜘蛛战术吐丝弹」轨迹系统。
 * 无需注册新实体模型，原版与模组客户端均能清晰看到高速飞来的白雾丝团并及时横移躲避；
 * 命中后放置 4 秒自动消散的临时蛛网，并立即向联盟广播 TARGET_SNARED 召唤骷髅协同狙击！
 */
object WebProjectileManager {
	private data class WebShot(
		val shooter: WeakReference<Mob>,
		var pos: Vec3,
		var vel: Vec3,
		var remainingTicks: Int,
	)

	private val shots = WeakHashMap<ServerLevel, MutableList<WebShot>>()

	fun launch(level: ServerLevel, shooter: Mob, targetPos: Vec3) {
		val start = shooter.eyePosition
		val delta = targetPos.subtract(start)
		val dist = delta.length().coerceAtLeast(1.0)
		val flightTicks = (dist / 0.95).toInt().coerceIn(5, 18)
		val gravity = 0.035
		val vx = delta.x / flightTicks
		val vz = delta.z / flightTicks
		val vy = (delta.y + 0.5 * gravity * flightTicks * flightTicks) / flightTicks
		val list = shots.getOrPut(level) { ArrayList() }
		if (list.size >= 48) return
		list.add(WebShot(WeakReference(shooter), start, Vec3(vx, vy, vz), flightTicks + 6))
		level.playSound(null, shooter.x, shooter.y, shooter.z, SoundEvents.LLAMA_SPIT, shooter.soundSource, 0.7f, 1.45f)
	}

	fun tick(server: MinecraftServer) {
		for (level in server.allLevels) {
			val list = shots[level] ?: continue
			if (list.isEmpty()) continue
			val iter = list.iterator()
			while (iter.hasNext()) {
				val shot = iter.next()
				shot.remainingTicks--
				val nextPos = shot.pos.add(shot.vel)
				shot.vel = Vec3(shot.vel.x * 0.98, shot.vel.y - 0.035, shot.vel.z * 0.98)
				shot.pos = nextPos

				level.sendParticles(ParticleTypes.WHITE_SMOKE, nextPos.x, nextPos.y, nextPos.z, 3, 0.08, 0.08, 0.08, 0.01)
				level.sendParticles(ParticleTypes.CLOUD, nextPos.x, nextPos.y, nextPos.z, 1, 0.05, 0.05, 0.05, 0.0)

				val hitBox = AABB(nextPos.x - 0.55, nextPos.y - 0.55, nextPos.z - 0.55, nextPos.x + 0.55, nextPos.y + 0.55, nextPos.z + 0.55)
				val hitPlayer = level.getEntities(null, hitBox) {
					it is ServerPlayer && it.isAlive && !it.isCreative && !it.isSpectator
				}.filterIsInstance<ServerPlayer>().firstOrNull()

				if (hitPlayer != null) {
					onImpact(level, shot.shooter.get(), hitPlayer.blockPosition(), hitPlayer)
					iter.remove()
					continue
				}

				val blockPos = BlockPos.containing(nextPos)
				if (!level.isLoaded(blockPos) || shot.remainingTicks <= 0 || !level.getBlockState(blockPos).isAir) {
					val webPos = if (level.isLoaded(blockPos) && !level.getBlockState(blockPos).isAir) blockPos.above() else blockPos
					onImpact(level, shot.shooter.get(), webPos, null)
					iter.remove()
				}
			}
		}
	}

	private fun onImpact(level: ServerLevel, shooter: Mob?, pos: BlockPos, directHit: ServerPlayer?) {
		val duration = UltraHardConfigs.values.spiderTempWebDurationTicks
		TemporaryBlockManager.placeTemporaryWeb(level, pos, duration)
		if (directHit != null) {
			directHit.addEffect(MobEffectInstance(MobEffects.SLOWNESS, 50, 1, false, true, true))
			level.playSound(null, directHit.x, directHit.y, directHit.z, SoundEvents.COBWEB_PLACE, directHit.soundSource, 0.9f, 1.15f)
			// 蜘蛛成功网住玩家！立刻向所属联盟广播 TARGET_SNARED，触发骷髅协同蓄力狙击！
			if (shooter != null && shooter.isAlive) {
				AllianceManager.emitSignal(level, shooter, SignalType.TARGET_SNARED, directHit.position(), 70L)
			}
		}
	}

	fun clearAll() {
		shots.clear()
	}
}
