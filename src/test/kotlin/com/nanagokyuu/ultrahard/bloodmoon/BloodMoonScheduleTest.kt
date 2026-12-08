package com.nanagokyuu.ultrahard.bloodmoon

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class BloodMoonScheduleTest {
	@Test
	fun `day zero through seven are safe and day eight starts blood moon cycle`() {
		for (day in 0L..7L) {
			assertFalse(BloodMoonSchedule.isBloodMoonDay(day, firstDay = 8, cycleDays = 8), "Day $day should not be a Blood Moon")
		}
		assertTrue(BloodMoonSchedule.isBloodMoonDay(8L, firstDay = 8, cycleDays = 8))
		assertFalse(BloodMoonSchedule.isBloodMoonDay(9L, firstDay = 8, cycleDays = 8))
		assertTrue(BloodMoonSchedule.isBloodMoonDay(16L, firstDay = 8, cycleDays = 8))
		assertTrue(BloodMoonSchedule.isBloodMoonDay(24L, firstDay = 8, cycleDays = 8))
	}

	@Test
	fun `countdown warnings fire accurately before first and recurring blood moons`() {
		assertEquals(8L, BloodMoonSchedule.daysUntilNextBloodMoon(0L, 8, 8))
		assertEquals(2L, BloodMoonSchedule.daysUntilNextBloodMoon(6L, 8, 8))
		assertEquals(1L, BloodMoonSchedule.daysUntilNextBloodMoon(7L, 8, 8))
		assertEquals(0L, BloodMoonSchedule.daysUntilNextBloodMoon(8L, 8, 8))
		assertEquals(2L, BloodMoonSchedule.daysUntilNextBloodMoon(14L, 8, 8))
		assertEquals(1L, BloodMoonSchedule.daysUntilNextBloodMoon(15L, 8, 8))
		assertEquals(8L, BloodMoonSchedule.nextBloodMoonDay(0L, 8, 8))
		assertEquals(16L, BloodMoonSchedule.nextBloodMoonDay(9L, 8, 8))
	}

	@Test
	fun `per player spawn cap prevents runaway mob accumulation`() {
		assertEquals(2, BloodMoonSchedule.allowedSpawnsForPlayer(activeNearbyMobs = 10, maxPerPlayer = 18, batchSize = 2))
		assertEquals(1, BloodMoonSchedule.allowedSpawnsForPlayer(activeNearbyMobs = 17, maxPerPlayer = 18, batchSize = 2))
		assertEquals(0, BloodMoonSchedule.allowedSpawnsForPlayer(activeNearbyMobs = 18, maxPerPlayer = 18, batchSize = 2))
		assertEquals(0, BloodMoonSchedule.allowedSpawnsForPlayer(activeNearbyMobs = 30, maxPerPlayer = 18, batchSize = 2))
	}

	@Test
	fun `boss bar progress moves smoothly from dusk to dawn`() {
		assertEquals(1.0f, BloodMoonSchedule.nightRemainingProgress(13_000L), 1e-6f)
		assertEquals(0.5f, BloodMoonSchedule.nightRemainingProgress(18_000L), 1e-6f)
		assertEquals(0.0f, BloodMoonSchedule.nightRemainingProgress(23_000L), 1e-6f)
	}
}
