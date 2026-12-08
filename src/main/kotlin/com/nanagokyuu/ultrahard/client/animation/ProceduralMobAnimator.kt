package com.nanagokyuu.ultrahard.client.animation

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.math.Axis
import com.nanagokyuu.ultrahard.animation.MobAction
import com.nanagokyuu.ultrahard.animation.MobAnimationMath
import com.nanagokyuu.ultrahard.client.UltraHardRenderAnimState
import kotlin.math.PI
import kotlin.math.sin
import net.minecraft.client.model.HumanoidModel
import net.minecraft.client.model.geom.ModelPart
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState

/**
 * 客户端程序化骨骼姿态混合器：
 * 将 MobAnimationMath 的平滑增量角度叠加到原版 EntityModel 骨骼与 PoseStack 上，
 * 确保身体、武器、护甲与发光眼睛 100% 同步动作，彻底消除僵硬木偶感。
 */
object ProceduralMobAnimator {
	@JvmStatic
	fun applyWholeBodyTransform(state: LivingEntityRenderState, poseStack: PoseStack) {
		val anim = state as? UltraHardRenderAnimState ?: return
		if (!anim.`ultrahard$hasVitality`()) return
		val action = MobAction.fromId(anim.`ultrahard$getActionId`())
		val transform = MobAnimationMath.computeWholeBodyTransform(
			action = action,
			progress = anim.`ultrahard$getActionProgress`(),
			walkSpeed = state.walkAnimationSpeed,
		)
		if (transform.translateY != 0f) {
			poseStack.translate(0.0f, transform.translateY, 0.0f)
		}
		if (transform.pitchDegrees != 0f) {
			poseStack.mulPose(Axis.XP.rotationDegrees(transform.pitchDegrees))
		}
		if (transform.rollDegrees != 0f) {
			poseStack.mulPose(Axis.ZP.rotationDegrees(transform.rollDegrees))
		}
	}

	@JvmStatic
	fun applyHumanoid(model: HumanoidModel<*>, state: LivingEntityRenderState) {
		val anim = state as? UltraHardRenderAnimState ?: return
		if (!anim.`ultrahard$hasVitality`()) return
		val action = MobAction.fromId(anim.`ultrahard$getActionId`())
		val delta = MobAnimationMath.computeHumanoidPose(
			action = action,
			progress = anim.`ultrahard$getActionProgress`(),
			ageInTicks = state.ageInTicks,
			walkSpeed = state.walkAnimationSpeed,
		)
		model.head.xRot += delta.headPitch
		model.head.yRot += delta.headYaw
		model.head.zRot += delta.headRoll

		model.body.xRot += delta.bodyPitch
		model.body.yRot += delta.bodyYaw
		model.body.zRot += delta.bodyRoll

		model.rightArm.xRot += delta.rightArmPitch
		model.rightArm.yRot += delta.rightArmYaw
		model.rightArm.zRot += delta.rightArmRoll

		model.leftArm.xRot += delta.leftArmPitch
		model.leftArm.yRot += delta.leftArmYaw
		model.leftArm.zRot += delta.leftArmRoll

		if (delta.legSpread != 0f) {
			model.rightLeg.zRot += delta.legSpread
			model.leftLeg.zRot -= delta.legSpread
		}
		if (delta.crouchOffsetY != 0f) {
			val yShift = delta.crouchOffsetY * 12f
			model.head.y += yShift
			model.body.y += yShift
			model.rightArm.y += yShift
			model.leftArm.y += yShift
		}
	}

	@JvmStatic
	fun applyIllager(
		head: ModelPart,
		arms: ModelPart,
		rightArm: ModelPart,
		leftArm: ModelPart,
		rightLeg: ModelPart,
		leftLeg: ModelPart,
		state: LivingEntityRenderState,
	) {
		val anim = state as? UltraHardRenderAnimState ?: return
		if (!anim.`ultrahard$hasVitality`()) return
		val action = MobAction.fromId(anim.`ultrahard$getActionId`())
		val delta = MobAnimationMath.computeHumanoidPose(
			action = action,
			progress = anim.`ultrahard$getActionProgress`(),
			ageInTicks = state.ageInTicks,
			walkSpeed = state.walkAnimationSpeed,
		)
		head.xRot += delta.headPitch
		head.yRot += delta.headYaw
		head.zRot += delta.headRoll

		rightArm.xRot += delta.rightArmPitch
		rightArm.yRot += delta.rightArmYaw
		rightArm.zRot += delta.rightArmRoll

		leftArm.xRot += delta.leftArmPitch
		leftArm.yRot += delta.leftArmYaw
		leftArm.zRot += delta.leftArmRoll

		arms.xRot += (delta.rightArmPitch + delta.leftArmPitch) * 0.25f

		if (delta.legSpread != 0f) {
			rightLeg.zRot += delta.legSpread
			leftLeg.zRot -= delta.legSpread
		}
	}

	@JvmStatic
	fun applyWitch(head: ModelPart, arms: ModelPart, nose: ModelPart, state: LivingEntityRenderState) {
		val anim = state as? UltraHardRenderAnimState ?: return
		if (!anim.`ultrahard$hasVitality`()) return
		val action = MobAction.fromId(anim.`ultrahard$getActionId`())
		val delta = MobAnimationMath.computeHumanoidPose(
			action = action,
			progress = anim.`ultrahard$getActionProgress`(),
			ageInTicks = state.ageInTicks,
			walkSpeed = state.walkAnimationSpeed,
		)
		head.xRot += delta.headPitch
		head.yRot += delta.headYaw
		head.zRot += delta.headRoll
		arms.xRot += delta.rightArmPitch * 0.45f
		nose.xRot += delta.headPitch * 0.35f
	}

	@JvmStatic
	fun applySpider(
		head: ModelPart,
		rightFrontLeg: ModelPart,
		leftFrontLeg: ModelPart,
		rightMiddleFrontLeg: ModelPart,
		leftMiddleFrontLeg: ModelPart,
		rightMiddleHindLeg: ModelPart,
		leftMiddleHindLeg: ModelPart,
		rightHindLeg: ModelPart,
		leftHindLeg: ModelPart,
		state: LivingEntityRenderState,
	) {
		val anim = state as? UltraHardRenderAnimState ?: return
		if (!anim.`ultrahard$hasVitality`()) return
		val action = MobAction.fromId(anim.`ultrahard$getActionId`())
		val delta = MobAnimationMath.computeSpiderPose(
			action = action,
			progress = anim.`ultrahard$getActionProgress`(),
			ageInTicks = state.ageInTicks,
		)
		head.xRot += delta.headPitch
		head.yRot += delta.headYaw
		// 扬起或压低前两对蛛腿，展现极其生动的伏击/吐丝/领命肢体语言！
		rightFrontLeg.zRot += delta.frontLegLift
		leftFrontLeg.zRot -= delta.frontLegLift
		rightMiddleFrontLeg.zRot += delta.midFrontLegSpread
		leftMiddleFrontLeg.zRot -= delta.midFrontLegSpread
		rightMiddleHindLeg.zRot -= delta.rearLegBrace * 0.4f
		leftMiddleHindLeg.zRot += delta.rearLegBrace * 0.4f
		rightHindLeg.zRot -= delta.rearLegBrace
		leftHindLeg.zRot += delta.rearLegBrace
	}

	@JvmStatic
	fun applyCreeper(head: ModelPart, state: LivingEntityRenderState) {
		val anim = state as? UltraHardRenderAnimState ?: return
		if (!anim.`ultrahard$hasVitality`()) return
		val action = MobAction.fromId(anim.`ultrahard$getActionId`())
		val t = anim.`ultrahard$getActionProgress`()
		val w = if (action == MobAction.NONE) 0f else MobAnimationMath.smoothBlendWeight(t)
		val breath = MobAnimationMath.breathWave(state.ageInTicks)
		head.xRot += breath * 0.04f
		if (w <= 0f) return
		when (action) {
			MobAction.CREEPER_STALK_LEAN -> {
				head.xRot += 0.22f * w
				head.yRot += sin(t * PI.toFloat() * 4f) * 0.48f * w
			}
			MobAction.SALUTE_ACKNOWLEDGE, MobAction.HUDDLE_WHISPER -> {
				head.xRot += sin(t * PI.toFloat() * 2f) * 0.35f * w
			}
			MobAction.DISRUPTED_STAGGER -> {
				head.yRot += sin(t * PI.toFloat() * 10f) * 0.65f * w
			}
			else -> {}
		}
	}

	@JvmStatic
	fun applyRavager(
		neck: ModelPart,
		head: ModelPart,
		mouth: ModelPart,
		rightFrontLeg: ModelPart,
		leftFrontLeg: ModelPart,
		state: LivingEntityRenderState,
	) {
		val anim = state as? UltraHardRenderAnimState ?: return
		if (!anim.`ultrahard$hasVitality`()) return
		val action = MobAction.fromId(anim.`ultrahard$getActionId`())
		val delta = MobAnimationMath.computeRavagerPose(
			action = action,
			progress = anim.`ultrahard$getActionProgress`(),
			ageInTicks = state.ageInTicks,
		)
		neck.xRot += delta.neckPitch
		head.xRot += delta.headPitch
		head.yRot += delta.headYaw
		head.zRot += delta.headRoll
		mouth.xRot += delta.mouthOpen
		rightFrontLeg.xRot += delta.frontPawCycle
		leftFrontLeg.xRot -= delta.frontPawCycle
	}
}
