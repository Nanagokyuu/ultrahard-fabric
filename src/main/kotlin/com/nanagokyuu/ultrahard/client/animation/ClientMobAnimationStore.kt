package com.nanagokyuu.ultrahard.client.animation

import com.nanagokyuu.ultrahard.animation.MobAction
import com.nanagokyuu.ultrahard.network.MobActionSyncPayload
import java.util.concurrent.ConcurrentHashMap
import net.minecraft.client.Minecraft

/**
 * 客户端怪物程序化动作状态仓库。
 * 基于客户端实体 ageInTicks（自带 partialTick 子帧插值）计算无卡顿的平滑 progress ∈ [0, 1]。
 */
object ClientMobAnimationStore {
	private data class Entry(
		var actionId: Int = MobAction.NONE.id,
		var startAgeTicks: Float = -1f,
		var durationTicks: Int = 0,
		var isCommander: Boolean = false,
		var updatedAtMillis: Long = 0L,
	)

	private val entries = ConcurrentHashMap<Int, Entry>()

	fun onSyncPacket(payload: MobActionSyncPayload) {
		val client = Minecraft.getInstance()
		val level = client.level
		val entity = level?.getEntity(payload.entityId)
		val nowAge = entity?.tickCount?.toFloat() ?: -1f
		val nowMs = System.currentTimeMillis()

		val entry = entries.computeIfAbsent(payload.entityId) { Entry() }
		entry.isCommander = payload.isCommander
		entry.updatedAtMillis = nowMs
		if (payload.actionId != MobAction.NONE.id && payload.durationTicks > 0) {
			entry.actionId = payload.actionId
			entry.startAgeTicks = nowAge
			entry.durationTicks = payload.durationTicks
		}

		// 定期清理已卸载或超时实体的旧记录，保持内存极小
		if (entries.size > 512) {
			entries.entries.removeIf { nowMs - it.value.updatedAtMillis > 30_000L }
		}
	}

	/** 返回 (actionId, progress, isCommander)；动作播放完毕自动归回 NONE。 */
	@JvmStatic
	fun sample(entityId: Int, currentAgeInTicks: Float): SampledAnim {
		val entry = entries[entityId] ?: return SampledAnim.EMPTY
		if (entry.actionId == MobAction.NONE.id || entry.durationTicks <= 0) {
			return SampledAnim(MobAction.NONE.id, 0f, entry.isCommander)
		}
		if (entry.startAgeTicks < 0f) {
			entry.startAgeTicks = currentAgeInTicks
		}
		val elapsed = currentAgeInTicks - entry.startAgeTicks
		if (elapsed < 0f || elapsed >= entry.durationTicks.toFloat()) {
			entry.actionId = MobAction.NONE.id
			entry.durationTicks = 0
			return SampledAnim(MobAction.NONE.id, 0f, entry.isCommander)
		}
		val progress = (elapsed / entry.durationTicks.toFloat()).coerceIn(0f, 1f)
		return SampledAnim(entry.actionId, progress, entry.isCommander)
	}

	fun clear() {
		entries.clear()
	}

	data class SampledAnim(val actionId: Int, val progress: Float, val isCommander: Boolean) {
		companion object {
			val EMPTY = SampledAnim(MobAction.NONE.id, 0f, false)
		}
	}
}
