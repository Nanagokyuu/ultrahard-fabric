package com.nanagokyuu.ultrahard.elite

/**
 * 精英怪原型词条定义与单次无偏抽签规则（纯函数，可直接单元测试）。
 */
enum class EliteAffix(
	val id: String,
	val translationKey: String,
	val undeadOnly: Boolean = false,
) {
	BULWARK("bulwark", "affix.ultrahard.bulwark"),
	UMBRAL("umbral", "affix.ultrahard.umbral"),
	BLAZING("blazing", "affix.ultrahard.blazing"),
	NECROMANCER("necromancer", "affix.ultrahard.necromancer", undeadOnly = true),
	PREDATOR("predator", "affix.ultrahard.predator"),
	SIPHONING("siphoning", "affix.ultrahard.siphoning");

	companion object {
		private val byId = entries.associateBy { it.id }
		fun fromId(id: String): EliteAffix? = byId[id]
	}
}

object EliteRules {
	/**
	 * 单次随机值区间抽签（修复旧版连续调用三次 nextFloat 的概率偏移）。
	 * 血月期间按 chanceMultiplier 放大整体精英概率，总概率上限封顶 0.85。
	 */
	fun rollAffixCount(
		roll: Float,
		singleChance: Float,
		doubleChance: Float,
		tripleChance: Float,
		chanceMultiplier: Float = 1.0f,
	): Int {
		val mult = chanceMultiplier.coerceAtLeast(0.0f)
		val p3 = (tripleChance * mult).coerceIn(0.0f, 0.25f)
		val p2 = (doubleChance * mult).coerceIn(0.0f, 0.35f)
		val p1 = (singleChance * mult).coerceIn(0.0f, 0.85f - p3 - p2).coerceAtLeast(0.0f)
		return when {
			roll < p3 -> 3
			roll < p3 + p2 -> 2
			roll < p3 + p2 + p1 -> 1
			else -> 0
		}
	}

	/** 过滤出当前生物可用的词条（如招魂仅适用于亡灵，且炽焰与暗影互斥避免自相矛盾）。 */
	fun selectAffixes(
		count: Int,
		isUndead: Boolean,
		shuffledPool: List<EliteAffix>,
	): List<EliteAffix> {
		if (count <= 0) return emptyList()
		val chosen = mutableListOf<EliteAffix>()
		for (affix in shuffledPool) {
			if (chosen.size >= count) break
			if (affix.undeadOnly && !isUndead) continue
			if (affix in chosen) continue
			// 炽焰（自身发光发火）与暗影（依赖黑暗隐身）语义互斥
			if ((affix == EliteAffix.BLAZING && EliteAffix.UMBRAL in chosen) ||
				(affix == EliteAffix.UMBRAL && EliteAffix.BLAZING in chosen)
			) continue
			chosen.add(affix)
		}
		return chosen
	}

	/** 计算当前方块的暗影词条判定：光照 <= 4 潜行隐身，光照 >= 8 强制显形并陷入虚弱。 */
	fun isUmbralCloaked(blockLight: Int, isOnFire: Boolean, isGlowing: Boolean): Boolean =
		!isOnFire && !isGlowing && blockLight <= 4

	fun isUmbralExposed(blockLight: Int, isOnFire: Boolean, isGlowing: Boolean): Boolean =
		isOnFire || isGlowing || blockLight >= 8
}
