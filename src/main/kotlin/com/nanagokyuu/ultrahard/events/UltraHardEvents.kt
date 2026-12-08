package com.nanagokyuu.ultrahard.events

import com.nanagokyuu.ultrahard.events.damage.UltraHardDamageEvents
import com.nanagokyuu.ultrahard.events.player.UltraHardPlayerEvents
import com.nanagokyuu.ultrahard.survival.CampfireRespite
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.player.Player

/** 超困难核心事件门面：确保伤害、玩家生命周期与战意系统全部可靠注册并支持关服清理。 */
object UltraHardEvents {
	fun register() {
		UltraHardDamageEvents.register()
		UltraHardKillStreak.register()
		UltraHardPlayerEvents.register()
	}

	fun clearAll() {
		UltraHardKillStreak.clearAll()
		UltraHardLifesteal.clearAll()
		UltraHardSleep.clearAll()
		CampfireRespite.clearAll()
	}

	@JvmStatic
	fun hungerExhaustionMultiplier(player: Player): Float =
		UltraHardPlayerEvents.hungerExhaustionMultiplier(player)

	@JvmStatic
	fun recordEating(player: Player) = UltraHardPlayerEvents.recordEating(player)

	@JvmStatic
	fun copyPlayerState(oldPlayer: ServerPlayer, newPlayer: ServerPlayer) =
		UltraHardPlayerEvents.copyPlayerState(oldPlayer, newPlayer)
}
