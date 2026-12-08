package com.nanagokyuu.ultrahard.ai.executor

import java.util.WeakHashMap
import net.minecraft.core.BlockPos
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.block.Blocks

/**
 * 零污染临时方块托管器（专供蜘蛛「战术吐丝」4 秒临时蛛网使用）：
 * 1. 仅在目标格为纯空气时放置临时蛛网，绝不覆盖玩家建筑、火把、红石、门、箱子或作物；
 * 2. 到期自动无掉落清除并伴随白烟粒子；
 * 3. 服务器关闭或切换世界时强制全部恢复为空气，绝不在存档残留任何垃圾方块。
 */
object TemporaryBlockManager {
	private val expiringWebs = WeakHashMap<ServerLevel, MutableMap<BlockPos, Long>>()

	fun placeTemporaryWeb(level: ServerLevel, pos: BlockPos, durationTicks: Int): Boolean {
		if (!level.isLoaded(pos) || !level.isInWorldBounds(pos)) return false
		val current = level.getBlockState(pos)
		if (!current.isAir && !current.`is`(Blocks.COBWEB)) return false

		val expiresAt = level.gameTime + durationTicks.coerceIn(20, 200).toLong()
		val levelMap = expiringWebs.getOrPut(level) { HashMap() }
		if (current.`is`(Blocks.COBWEB)) {
			// 若该格本来就是本管理器放置的临时蛛网，仅刷新剩余时间；原版天然蛛网不接管。
			if (pos in levelMap) {
				levelMap[pos] = expiresAt
				return true
			}
			return false
		}

		if (!level.setBlock(pos, Blocks.COBWEB.defaultBlockState(), 3)) return false
		levelMap[pos.immutable()] = expiresAt
		level.sendParticles(ParticleTypes.WHITE_SMOKE, pos.x + 0.5, pos.y + 0.5, pos.z + 0.5, 6, 0.25, 0.25, 0.25, 0.02)
		return true
	}

	fun tick(server: MinecraftServer) {
		for (level in server.allLevels) {
			if (level.gameTime % 5L != 0L) continue
			val map = expiringWebs[level] ?: continue
			if (map.isEmpty()) continue
			val now = level.gameTime
			val iter = map.entries.iterator()
			while (iter.hasNext()) {
				val (pos, expiresAt) = iter.next()
				if (now < expiresAt) continue
				if (level.isLoaded(pos) && level.getBlockState(pos).`is`(Blocks.COBWEB)) {
					level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3)
					level.sendParticles(ParticleTypes.WHITE_SMOKE, pos.x + 0.5, pos.y + 0.5, pos.z + 0.5, 4, 0.2, 0.2, 0.2, 0.02)
				}
				iter.remove()
			}
		}
	}

	fun clearAll() {
		for ((level, map) in expiringWebs) {
			for (pos in map.keys) {
				if (level.isLoaded(pos) && level.getBlockState(pos).`is`(Blocks.COBWEB)) {
					level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3)
				}
			}
		}
		expiringWebs.clear()
	}
}
