package com.nanagokyuu.ultrahard.equipment

import com.nanagokyuu.ultrahard.combat.CombatMath
import com.nanagokyuu.ultrahard.config.UltraHardConfigs
import java.util.WeakHashMap
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Item
import net.minecraft.world.item.Items

/**
 * 读取玩家实际护甲槽与手持物品，提供：
 * 1. 金制护甲「神圣净化」（缩短负面状态时长、提升非自然治疗效率）；
 * 2. 仇恨系统的装备评分（用于多人联机目标评估）。
 *
 * 注：原版导致“穿甲比裸奔更痛”的前置护甲增伤已被正式废除，护甲永远为玩家提供正向防御。
 */
object UltraHardEquipment {
	private val armorSlots = listOf(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET)
	private val goldArmor = setOf(Items.GOLDEN_HELMET, Items.GOLDEN_CHESTPLATE, Items.GOLDEN_LEGGINGS, Items.GOLDEN_BOOTS)
	private val ironArmor = setOf(Items.IRON_HELMET, Items.IRON_CHESTPLATE, Items.IRON_LEGGINGS, Items.IRON_BOOTS)
	private val diamondArmor = setOf(Items.DIAMOND_HELMET, Items.DIAMOND_CHESTPLATE, Items.DIAMOND_LEGGINGS, Items.DIAMOND_BOOTS)
	private val netheriteArmor = setOf(Items.NETHERITE_HELMET, Items.NETHERITE_CHESTPLATE, Items.NETHERITE_LEGGINGS, Items.NETHERITE_BOOTS)

	private data class CachedScore(val tick: Long, val score: Int)
	private val scoreCache = WeakHashMap<Player, CachedScore>()

	private val armorScores: Map<Item, Int> = buildMap {
		listOf(Items.LEATHER_HELMET, Items.LEATHER_CHESTPLATE, Items.LEATHER_LEGGINGS, Items.LEATHER_BOOTS).forEach { put(it, 1) }
		listOf(Items.CHAINMAIL_HELMET, Items.CHAINMAIL_CHESTPLATE, Items.CHAINMAIL_LEGGINGS, Items.CHAINMAIL_BOOTS).forEach { put(it, 2) }
		goldArmor.forEach { put(it, 2) }
		ironArmor.forEach { put(it, 3) }
		diamondArmor.forEach { put(it, 4) }
		netheriteArmor.forEach { put(it, 5) }
	}

	/** 统计当前实际穿戴的金制护甲件数（0～4）。 */
	fun goldArmorPieceCount(player: Player): Int =
		armorSlots.count { player.getItemBySlot(it).item in goldArmor }

	/** 金甲神圣净化：缩短有害状态效果的持续时间倍率。 */
	fun debuffDurationMultiplier(player: Player): Float =
		CombatMath.goldDebuffDurationMultiplier(
			goldArmorPieceCount(player),
			UltraHardConfigs.values.goldArmorDebuffReductionPerPiece,
		)

	/** 计算结合金甲净化、温饱与禁疗后的最终治疗倍率。 */
	fun healingMultiplier(player: Player, wellFed: Boolean, healSuppressed: Boolean): Float {
		val config = UltraHardConfigs.values
		return CombatMath.healingMultiplier(
			goldPieces = goldArmorPieceCount(player),
			goldHealingBonusPerPiece = config.goldArmorHealingBonusPerPiece,
			wellFed = wellFed,
			wellFedBonus = config.wellFedHealingBonus,
			healSuppressed = healSuppressed,
		)
	}

	/** 盾牌只在主手或副手持有时加三分，双持不重复计分，也不要求正在举盾。 */
	fun defenseScore(player: Player): Int {
		val now = player.level().gameTime
		scoreCache[player]?.takeIf { now >= it.tick && now - it.tick < 5L }?.let { return it.score }
		val armorScore = armorSlots.sumOf { armorScores[player.getItemBySlot(it).item] ?: 0 }
		val shieldScore = if (player.mainHandItem.`is`(Items.SHIELD) || player.offhandItem.`is`(Items.SHIELD)) 3 else 0
		return (armorScore + shieldScore).also { scoreCache[player] = CachedScore(now, it) }
	}

	fun clearCache() {
		scoreCache.clear()
	}
}
