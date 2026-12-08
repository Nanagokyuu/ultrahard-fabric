package com.nanagokyuu.ultrahard.animation

import kotlin.math.abs
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MobAnimationMathTest {
	@Test
	fun `smoothBlendWeight is zero at boundaries and peaks cleanly in the middle`() {
		assertEquals(0f, MobAnimationMath.smoothBlendWeight(0f), 1e-6f)
		assertEquals(0f, MobAnimationMath.smoothBlendWeight(1f), 1e-6f)
		assertEquals(0f, MobAnimationMath.smoothBlendWeight(-0.5f), 1e-6f)
		assertEquals(0f, MobAnimationMath.smoothBlendWeight(1.5f), 1e-6f)
		assertTrue(MobAnimationMath.smoothBlendWeight(0.5f) > 0.99f)
		assertTrue(MobAnimationMath.smoothBlendWeight(0.08f) in 0.05f..0.95f)
	}

	@Test
	fun `every MobAction produces finite and safely bounded humanoid, spider, ravager, and whole-body poses`() {
		val samples = floatArrayOf(0f, 0.1f, 0.35f, 0.5f, 0.75f, 0.9f, 1.0f)
		for (action in MobAction.entries) {
			for (t in samples) {
				val hp = MobAnimationMath.computeHumanoidPose(action, t, ageInTicks = 42.5f, walkSpeed = 0.6f)
				assertTrue(hp.headPitch.isFinite() && abs(hp.headPitch) <= 1.5f)
				assertTrue(hp.headYaw.isFinite() && abs(hp.headYaw) <= 1.3f)
				assertTrue(hp.bodyPitch.isFinite() && abs(hp.bodyPitch) <= 0.8f)
				assertTrue(hp.rightArmPitch.isFinite() && abs(hp.rightArmPitch) <= 3.2f)
				assertTrue(hp.leftArmPitch.isFinite() && abs(hp.leftArmPitch) <= 3.2f)
				assertTrue(hp.crouchOffsetY.isFinite() && hp.crouchOffsetY in 0f..0.4f)

				val sp = MobAnimationMath.computeSpiderPose(action, t, ageInTicks = 42.5f)
				assertTrue(sp.headPitch.isFinite() && sp.frontLegLift.isFinite() && sp.bodySquatY.isFinite())

				val rp = MobAnimationMath.computeRavagerPose(action, t, ageInTicks = 42.5f)
				assertTrue(rp.neckPitch.isFinite() && rp.headYaw.isFinite() && rp.mouthOpen.isFinite() && rp.frontPawCycle.isFinite())

				val wb = MobAnimationMath.computeWholeBodyTransform(action, t, walkSpeed = 0.6f)
				assertTrue(wb.pitchDegrees.isFinite() && wb.pitchDegrees in -25f..28f)
				assertTrue(wb.rollDegrees.isFinite() && wb.rollDegrees in -15f..15f)
				assertTrue(wb.translateY.isFinite() && wb.translateY in -0.35f..0.20f)
			}
		}
	}

	@Test
	fun `signature actions produce distinct expressive skeletal silhouettes`() {
		val command = MobAnimationMath.computeHumanoidPose(MobAction.COMMAND_POINT, 0.5f, 0f, 0f)
		assertTrue(command.rightArmPitch < -1.0f, "COMMAND_POINT should raise right arm forward to point")

		val distress = MobAnimationMath.computeHumanoidPose(MobAction.DISTRESS_WAVE, 0.5f, 0f, 0f)
		assertTrue(distress.rightArmPitch < -2.0f, "DISTRESS_WAVE should raise arm high overhead")

		val howl = MobAnimationMath.computeHumanoidPose(MobAction.RALLY_HOWL, 0.5f, 0f, 0f)
		assertTrue(howl.headPitch < -0.5f, "RALLY_HOWL should tilt head upward")
		assertTrue(howl.rightArmRoll > 0.6f && howl.leftArmRoll < -0.6f, "RALLY_HOWL should spread both arms wide")

		val crouch = MobAnimationMath.computeHumanoidPose(MobAction.BOOST_CROUCH, 0.5f, 0f, 0f)
		assertTrue(crouch.bodyPitch > 0.35f && crouch.crouchOffsetY > 0.15f, "BOOST_CROUCH should visibly crouch")

		val cleaveRaise = MobAnimationMath.computeHumanoidPose(MobAction.HEAVY_CLEAVE_WINDUP, 0.5f, 0f, 0f)
		val cleaveSlash = MobAnimationMath.computeHumanoidPose(MobAction.HEAVY_CLEAVE_WINDUP, 0.88f, 0f, 0f)
		assertTrue(cleaveRaise.rightArmPitch < -1.5f, "HEAVY_CLEAVE_WINDUP should raise overhead first")
		assertTrue(cleaveSlash.rightArmPitch > cleaveRaise.rightArmPitch + 1.0f, "HEAVY_CLEAVE_WINDUP should swing downward")

		val spiderSpit = MobAnimationMath.computeSpiderPose(MobAction.SPIDER_WEB_SPIT, 0.5f, 0f)
		assertTrue(spiderSpit.frontLegLift > 0.6f, "SPIDER_WEB_SPIT should rear front legs upward")

		val ravagerStun = MobAnimationMath.computeRavagerPose(MobAction.RAVAGER_WALL_STUN, 0.44f, 0f)
		assertTrue(abs(ravagerStun.headYaw) > 0.2f || abs(ravagerStun.headRoll) > 0.15f, "RAVAGER_WALL_STUN should shake head dizzily")
	}

	@Test
	fun `MobAction fromId round-trips every action and defaults safely to NONE`() {
		for (action in MobAction.entries) {
			assertEquals(action, MobAction.fromId(action.id))
		}
		assertEquals(MobAction.NONE, MobAction.fromId(-1))
		assertEquals(MobAction.NONE, MobAction.fromId(999))
	}
}
