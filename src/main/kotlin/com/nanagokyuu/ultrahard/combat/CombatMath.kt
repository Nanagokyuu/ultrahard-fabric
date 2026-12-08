package com.nanagokyuu.ultrahard.combat

import kotlin.math.floor

/**
 * 纯函数战斗与生存数值公式。
 * 刻意与 Minecraft 运行时解耦，以便直接在单元测试中对边界条件做精确验证。
 */
object CombatMath {
	const val MAX_MOMENTUM = 100

	/**
	 * 将浮点数耐久消耗倍率（如 1.5x）无偏折算为整数耐久消耗。
	 * 例如 amount = 1、multiplier = 1.5 时，整数部分为 1，50% 概率额外 +1。
	 */
	fun scaleDurabilityDamage(amount: Int, multiplier: Float, randomRoll: Float): Int {
		if (amount <= 0 || multiplier <= 1.0f) return amount.coerceAtLeast(0)
		val exact = amount.toDouble() * multiplier.toDouble()
		val base = floor(exact).toInt()
		val fractional = exact - base
		val extra = if (fractional > 0.0 && randomRoll < fractional) 1 else 0
		return (base + extra).coerceAtLeast(amount)
	}

	/** 精准招架时间窗判定：在盾牌生效（度过 blockDelayTicks）后的 parryWindowTicks 内格挡即视为招架。 */
	fun isWithinParryWindow(ticksUsingItem: Int, blockDelayTicks: Int, parryWindowTicks: Int): Boolean {
		if (parryWindowTicks <= 0) return false
		val activeTicks = ticksUsingItem - blockDelayTicks
		return activeTicks in 0..parryWindowTicks
	}

	/** 计算破甲叠层后的新等级（amplifier，0-based），上限为 maxStacks - 1。 */
	fun nextSunderAmplifier(currentAmplifier: Int?, maxStacks: Int): Int {
		val maxAmp = (maxStacks - 1).coerceAtLeast(0)
		return if (currentAmplifier == null) 0 else (currentAmplifier + 1).coerceAtMost(maxAmp)
	}

	/** 金甲神圣净化：每件金甲按比例缩短负面状态时长，最低保留 25% 避免瞬时归零引发异常。 */
	fun goldDebuffDurationMultiplier(goldPieces: Int, reductionPerPiece: Float): Float {
		val count = goldPieces.coerceIn(0, 4)
		val reduction = (count * reductionPerPiece).coerceIn(0.0f, 0.75f)
		return 1.0f - reduction
	}

	/** 计算最终非自然治疗倍率：融合金甲净化增益与滋补汤「温饱」增益；受「禁疗」压制时大幅衰减。 */
	fun healingMultiplier(
		goldPieces: Int,
		goldHealingBonusPerPiece: Float,
		wellFed: Boolean,
		wellFedBonus: Float,
		healSuppressed: Boolean,
	): Float {
		if (healSuppressed) return 0.25f
		val goldBonus = goldPieces.coerceIn(0, 4) * goldHealingBonusPerPiece.coerceAtLeast(0.0f)
		val foodBonus = if (wellFed) wellFedBonus.coerceAtLeast(0.0f) else 0.0f
		return (1.0f + goldBonus + foodBonus).coerceAtLeast(0.1f)
	}

	/** 将战意值（0..100）映射为 0..5 档位。 */
	fun momentumTier(momentum: Int): Int {
		val clamped = momentum.coerceIn(0, MAX_MOMENTUM)
		return when {
			clamped >= 90 -> 5
			clamped >= 70 -> 4
			clamped >= 45 -> 3
			clamped >= 25 -> 2
			clamped >= 10 -> 1
			else -> 0
		}
	}

	/** 高档战意提供的常规敌对伤害减免倍率（1.0 为无减免，5 档最高减免 15%）。 */
	fun momentumIncomingDamageMultiplier(momentum: Int): Float = when (momentumTier(momentum)) {
		5 -> 0.85f
		4 -> 0.92f
		3 -> 0.96f
		else -> 1.0f
	}

	/** 高档战意提供的移速/攻速微幅加成比例。 */
	fun momentumSpeedBonus(momentum: Int): Double = when (momentumTier(momentum)) {
		5 -> 0.12
		4 -> 0.08
		3 -> 0.05
		2 -> 0.03
		else -> 0.0
	}

	/** 精英「重甲」词条伤害修正：正面对抗减伤 40%，破防状态进入 +25% 易伤；保证任意正伤害永不被压零。 */
	fun bulwarkDamageMultiplier(isBroken: Boolean, isFrontalHit: Boolean): Float = when {
		isBroken -> 1.25f
		isFrontalHit -> 0.60f
		else -> 1.0f
	}

	/** 营火休整可回复的血量上限。 */
	fun campfireHealCap(maxHealth: Float, isSoulCampfire: Boolean, normalFraction: Float, soulFraction: Float): Float {
		val fraction = (if (isSoulCampfire) soulFraction else normalFraction).coerceIn(0.0f, 1.0f)
		return maxHealth * fraction
	}
}
