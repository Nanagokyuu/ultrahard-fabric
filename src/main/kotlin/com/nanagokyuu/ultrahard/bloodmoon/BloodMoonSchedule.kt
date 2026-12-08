package com.nanagokyuu.ultrahard.bloodmoon

/**
 * 血月周期、预警与动态刷怪上限的纯函数判定。
 * 保证开局安全期（默认第 0～7 天不触发血月，首次血月固定在第 8 夜）。
 */
object BloodMoonSchedule {
	const val DAY_TICKS = 24_000L
	const val NIGHT_START = 13_000L
	const val NIGHT_END = 23_000L

	/** 严格要求 day >= firstDay，彻底避免新存档第 0 天开局血月。 */
	fun isBloodMoonDay(day: Long, firstDay: Int, cycleDays: Int): Boolean {
		val safeFirst = firstDay.coerceAtLeast(1).toLong()
		val safeCycle = cycleDays.coerceAtLeast(1).toLong()
		if (day < safeFirst) return false
		return Math.floorMod(day - safeFirst, safeCycle) == 0L
	}

	/** 返回距离下一次血月还剩几天（1 或 2 天时用于提前预告）；当天即为血月返回 0。 */
	fun daysUntilNextBloodMoon(day: Long, firstDay: Int, cycleDays: Int): Long {
		val safeFirst = firstDay.coerceAtLeast(1).toLong()
		val safeCycle = cycleDays.coerceAtLeast(1).toLong()
		if (day < safeFirst) return safeFirst - day
		val remainder = Math.floorMod(day - safeFirst, safeCycle)
		return if (remainder == 0L) 0L else safeCycle - remainder
	}

	/** 计算用于推进调试命令的下一个（或当前）血月日期。 */
	fun nextBloodMoonDay(currentDay: Long, firstDay: Int, cycleDays: Int): Long =
		currentDay + daysUntilNextBloodMoon(currentDay, firstDay, cycleDays)

	/** 给定当前时间（ticks），返回血月之夜的剩余进度比例（1.0 为刚入夜，0.0 为黎明）。 */
	fun nightRemainingProgress(timeOfDay: Long): Float {
		val clamped = timeOfDay.coerceIn(NIGHT_START, NIGHT_END)
		return 1.0f - (clamped - NIGHT_START).toFloat() / (NIGHT_END - NIGHT_START).toFloat()
	}

	/** 动态刷怪上限检查：返回本轮最多还能为该玩家补刷几只血月亡灵。 */
	fun allowedSpawnsForPlayer(activeNearbyMobs: Int, maxPerPlayer: Int, batchSize: Int): Int {
		val remaining = (maxPerPlayer - activeNearbyMobs).coerceAtLeast(0)
		return minOf(remaining, batchSize.coerceAtLeast(0))
	}
}
