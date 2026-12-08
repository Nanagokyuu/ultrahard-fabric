package com.nanagokyuu.ultrahard.events.damage

import com.nanagokyuu.ultrahard.combat.UltraHardCombatPipeline
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents

/**
 * 监听伤害后置事件并转发给无损战斗管线。
 * 已彻底废弃旧版在 ALLOW_DAMAGE 内重入 hurtServer 并返回 false 的破坏性实现。
 */
internal object UltraHardDamageEvents {
	fun register() {
		ServerLivingEntityEvents.AFTER_DAMAGE.register { entity, source, _, damageTaken, blocked ->
			UltraHardCombatPipeline.onAfterDamage(entity, source, damageTaken, blocked)
		}
	}
}
