package com.nanagokyuu.ultrahard.raid

import java.util.UUID
import java.util.WeakHashMap
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.raid.Raid
import net.minecraft.world.entity.raid.Raider

/**
 * 追踪最终波袭击中的真实战斗贡献（对最终波袭击者造成过有效伤害），
 * 防止玩家躲在土盒子里挂机 5 秒白嫖最终波顶级奖励。
 */
object UltraHardRaidContribution {
	private val contributorsByRaid = WeakHashMap<Raid, MutableSet<UUID>>()

	fun recordDamage(target: LivingEntity, player: ServerPlayer) {
		if (player.isCreative || player.isSpectator) return
		val raider = target as? Raider ?: return
		val raid = raider.currentRaid ?: return
		if (raider.wave < com.nanagokyuu.ultrahard.config.UltraHardConfigs.values.raidGroups) return
		contributorsByRaid.getOrPut(raid) { HashSet() }.add(player.uuid)
	}

	@JvmStatic
	fun hasContributed(raid: Raid, playerId: UUID): Boolean =
		contributorsByRaid[raid]?.contains(playerId) == true

	@JvmStatic
	fun clearRaid(raid: Raid) {
		contributorsByRaid.remove(raid)
	}

	fun clearAll() {
		contributorsByRaid.clear()
	}
}
