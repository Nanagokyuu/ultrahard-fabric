package com.nanagokyuu.ultrahard.animation

import com.nanagokyuu.ultrahard.network.MobActionSyncPayload
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.Mob

/**
 * 服务端动作广播器：仅在动作触发或指挥官身份变化时向 48 格内支持通道的玩家发送极轻量同步包。
 * 未安装客户端模组的原版玩家会被 ServerPlayNetworking.canSend 自动跳过，完全兼容联机。
 */
object MobActionBroadcaster {
	private const val SYNC_RADIUS_SQR = 48.0 * 48.0

	fun playAction(
		level: ServerLevel,
		mob: Mob,
		action: MobAction,
		durationTicks: Int = action.defaultDurationTicks,
		isCommander: Boolean = false,
	) {
		val payload = MobActionSyncPayload(mob.id, action.id, durationTicks.coerceAtLeast(1), isCommander)
		sendToNearby(level, mob, payload)
	}

	fun syncCommanderFlag(level: ServerLevel, mob: Mob, isCommander: Boolean) {
		val payload = MobActionSyncPayload(mob.id, MobAction.NONE.id, 0, isCommander)
		sendToNearby(level, mob, payload)
	}

	private fun sendToNearby(level: ServerLevel, mob: Mob, payload: MobActionSyncPayload) {
		for (player in level.players()) {
			if (player.distanceToSqr(mob) > SYNC_RADIUS_SQR) continue
			if (!ServerPlayNetworking.canSend(player, MobActionSyncPayload.TYPE)) continue
			ServerPlayNetworking.send(player, payload)
		}
	}
}
