package com.nanagokyuu.ultrahard.animation

import kotlin.math.PI
import kotlin.math.sin

/**
 * 纯函数程序化骨骼姿态数学引擎（零 Minecraft 依赖，100% 单元测试覆盖）。
 * 所有增量角度均使用弧度（rad），通过淡入/淡出融合权重平滑叠加到原版骨骼上，杜绝动作跳变。
 */
object MobAnimationMath {
	/** 人形骨架叠加姿态（适配僵尸、骷髅、末影人、灾厄村民、猪灵等）。 */
	data class HumanoidPoseDelta(
		val headPitch: Float = 0f,
		val headYaw: Float = 0f,
		val headRoll: Float = 0f,
		val bodyPitch: Float = 0f,
		val bodyYaw: Float = 0f,
		val bodyRoll: Float = 0f,
		val rightArmPitch: Float = 0f,
		val rightArmYaw: Float = 0f,
		val rightArmRoll: Float = 0f,
		val leftArmPitch: Float = 0f,
		val leftArmYaw: Float = 0f,
		val leftArmRoll: Float = 0f,
		val legSpread: Float = 0f,
		val crouchOffsetY: Float = 0f,
	)

	/** 蜘蛛八腿与头部叠加姿态。 */
	data class SpiderPoseDelta(
		val headPitch: Float = 0f,
		val headYaw: Float = 0f,
		val frontLegLift: Float = 0f,
		val midFrontLegSpread: Float = 0f,
		val rearLegBrace: Float = 0f,
		val bodySquatY: Float = 0f,
	)

	/** 劫掠兽脖颈、头部、下颌与四蹄刨地叠加姿态。 */
	data class RavagerPoseDelta(
		val neckPitch: Float = 0f,
		val headPitch: Float = 0f,
		val headYaw: Float = 0f,
		val headRoll: Float = 0f,
		val mouthOpen: Float = 0f,
		val frontPawCycle: Float = 0f,
	)

	/** 整体世界姿态偏移（由 LivingEntityRenderer.setupRotations 应用于 PoseStack）。 */
	data class WholeBodyTransform(
		val pitchDegrees: Float = 0f,
		val rollDegrees: Float = 0f,
		val translateY: Float = 0f,
	)

	/** 平滑淡入淡出权重：t=0 与 t=1 时严格归零，确保切入切出零抽搐。 */
	fun smoothBlendWeight(progress: Float, fadeIn: Float = 0.16f, fadeOut: Float = 0.22f): Float {
		val t = progress.coerceIn(0f, 1f)
		if (t <= 0f || t >= 1f) return 0f
		val inW = if (fadeIn <= 0f) 1f else smoothstep((t / fadeIn).coerceIn(0f, 1f))
		val outW = if (fadeOut <= 0f) 1f else smoothstep(((1f - t) / fadeOut).coerceIn(0f, 1f))
		return (inW * outW).coerceIn(0f, 1f)
	}

	fun smoothstep(x: Float): Float {
		val t = x.coerceIn(0f, 1f)
		return t * t * (3f - 2f * t)
	}

	/** 带轻微回弹张力的缓动曲线，让抬手指点、举斧、挥手更有力度感。 */
	fun easeOutBack(x: Float): Float {
		val t = x.coerceIn(0f, 1f)
		val c1 = 1.70158f
		val c3 = c1 + 1f
		val inv = t - 1f
		return 1f + c3 * inv * inv * inv + c1 * inv * inv
	}

	/** 常态生命感呼吸波动（约每 3 秒一次柔和胸腔/手臂起伏）。 */
	fun breathWave(ageInTicks: Float): Float = sin(ageInTicks * 0.105f)

	/** 常态奔跑前倾角（弧度），消除原版高速追击时笔直平移的僵硬感。 */
	fun sprintLeanRadians(walkSpeed: Float): Float = (walkSpeed.coerceIn(0f, 1f) * 0.14f)

	/** 计算人形生物在指定动作与帧进度下的平滑增量骨骼姿态。 */
	fun computeHumanoidPose(action: MobAction, progress: Float, ageInTicks: Float, walkSpeed: Float): HumanoidPoseDelta {
		val t = progress.coerceIn(0f, 1f)
		val w = if (action == MobAction.NONE) 0f else smoothBlendWeight(t)
		val breath = breathWave(ageInTicks)
		val runLean = sprintLeanRadians(walkSpeed)

		// 基础生命感（呼吸微动 + 奔跑前倾 + 指挥/战斗活跃度）
		var headPitch = breath * 0.03f
		var headYaw = 0f
		var headRoll = breath * 0.02f
		var bodyPitch = runLean + breath * 0.02f
		var bodyYaw = 0f
		var bodyRoll = 0f
		var rArmPitch = breath * 0.04f
		var rArmYaw = 0f
		var rArmRoll = 0.04f + breath * 0.025f
		var lArmPitch = -breath * 0.03f
		var lArmYaw = 0f
		var lArmRoll = -0.04f - breath * 0.025f
		var legSpread = 0f
		var crouchY = 0f

		if (w <= 0f) {
			return HumanoidPoseDelta(headPitch, headYaw, headRoll, bodyPitch, bodyYaw, bodyRoll, rArmPitch, rArmYaw, rArmRoll, lArmPitch, lArmYaw, lArmRoll, legSpread, crouchY)
		}

		val pulse = sin(t * PI.toFloat())
		when (action) {
			MobAction.COMMAND_POINT -> {
				val snap = easeOutBack((t * 2.4f).coerceAtMost(1f))
				headPitch += -0.15f * w + sin(t * PI.toFloat() * 2f) * 0.08f * w
				bodyYaw += -0.24f * w
				rArmPitch += (-1.55f * snap) * w
				rArmYaw += -0.18f * w
				rArmRoll += 0.12f * w
				lArmPitch += 0.25f * w
			}
			MobAction.SALUTE_ACKNOWLEDGE -> {
				// 清晰利落的点头领命 + 震肩蓄势
				headPitch += sin(t * PI.toFloat() * 2f) * 0.36f * w
				bodyPitch += 0.12f * pulse * w
				rArmPitch += -0.45f * pulse * w
				rArmRoll += 0.18f * pulse * w
				lArmRoll += -0.18f * pulse * w
			}
			MobAction.HUDDLE_WHISPER -> {
				// 结伴低头交头接耳，轻柔摇晃头部与倾身
				headPitch += 0.22f * w + sin(t * PI.toFloat() * 4f) * 0.10f * w
				headYaw += sin(t * PI.toFloat() * 2f) * 0.32f * w
				headRoll += sin(t * PI.toFloat() * 2f) * 0.12f * w
				bodyPitch += 0.18f * w
			}
			MobAction.DISTRESS_WAVE -> {
				// 残血后仰畏缩、左顾右盼、高举手臂剧烈挥舞求救
				val wave = sin(t * PI.toFloat() * 8f)
				headPitch += -0.20f * w
				headYaw += sin(t * PI.toFloat() * 4f) * 0.48f * w
				bodyPitch += -0.16f * w
				rArmPitch += (-2.55f + wave * 0.22f) * w
				rArmRoll += (0.35f + wave * 0.42f) * w
				lArmPitch += -0.85f * w
				lArmRoll += -0.25f * w
			}
			MobAction.RALLY_HOWL -> {
				// 仰天长啸：头颅后仰 40° + 双臂大幅张开震颤
				val tremor = sin(t * PI.toFloat() * 12f) * 0.06f
				headPitch += (-0.70f + tremor) * w
				bodyPitch += -0.22f * w
				rArmPitch += (-0.85f + tremor) * w
				rArmRoll += 0.95f * w
				lArmPitch += (-0.85f - tremor) * w
				lArmRoll += -0.95f * w
				legSpread += 0.18f * w
			}
			MobAction.DISRUPTED_STAGGER -> {
				// 斩首混乱：急促左右张望 + 重心不稳摇晃
				val panic = sin(t * PI.toFloat() * 10f)
				headYaw += panic * 0.65f * w
				headRoll += panic * 0.18f * w
				bodyRoll += sin(t * PI.toFloat() * 6f) * 0.16f * w
				rArmPitch += (0.35f + panic * 0.25f) * w
				lArmPitch += (0.35f - panic * 0.25f) * w
				rArmRoll += 0.35f * w
				lArmRoll += -0.35f * w
			}
			MobAction.BOOST_CROUCH -> {
				// 双僵尸人梯底座：明显屈膝弯腰、双臂前伸托起
				headPitch += 0.38f * w
				bodyPitch += 0.48f * w
				rArmPitch += -0.95f * w
				rArmYaw += 0.22f * w
				lArmPitch += -0.95f * w
				lArmYaw += -0.22f * w
				crouchY += 0.22f * w
			}
			MobAction.BOOST_VAULT -> {
				// 突击僵尸腾空翻跃：双臂前探抓台、躯干前倾
				headPitch += -0.25f * w
				bodyPitch += 0.36f * w
				rArmPitch += -2.15f * w
				lArmPitch += -2.15f * w
				legSpread += 0.30f * w
			}
			MobAction.SNIPE_AIM -> {
				// 骷髅侧身架弓瞄准：前 80% 张紧微颤，后 20% 放箭后坐力回弹
				if (t < 0.80f) {
					val tension = (t / 0.80f).coerceIn(0f, 1f)
					val tremble = sin(t * PI.toFloat() * 20f) * 0.03f * tension
					headRoll += 0.18f * w
					headYaw += -0.18f * w
					bodyYaw += 0.34f * w
					rArmPitch += (-0.18f * tension + tremble) * w
					lArmPitch += (-0.12f * tension - tremble) * w
					legSpread += 0.15f * w
				} else {
					val recoil = sin(((t - 0.80f) / 0.20f) * PI.toFloat())
					bodyPitch += -0.22f * recoil * w
					rArmPitch += -0.38f * recoil * w
					lArmPitch += -0.28f * recoil * w
				}
			}
			MobAction.HEAVY_CLEAVE_WINDUP -> {
				// 卫道士/凋灵蓄力破盾：前 70% 双臂高举过顶蓄力，后 30% 猛劈斩下！
				if (t < 0.70f) {
					val raise = easeOutBack((t / 0.70f).coerceIn(0f, 1f))
					headPitch += -0.22f * raise * w
					bodyPitch += -0.24f * raise * w
					rArmPitch += (-2.35f * raise) * w
					lArmPitch += (-2.05f * raise) * w
					rArmRoll += 0.18f * w
					lArmRoll += -0.18f * w
				} else {
					val slash = smoothstep(((t - 0.70f) / 0.30f).coerceIn(0f, 1f))
					bodyPitch += (0.42f * slash) * w
					rArmPitch += (-2.35f + 3.40f * slash) * w
					lArmPitch += (-2.05f + 2.85f * slash) * w
				}
			}
			MobAction.EVADE_DUCK -> {
				// 收到苦力怕引爆信号：双臂护头、低头弓背疾跑撤离
				headPitch += 0.45f * w
				bodyPitch += 0.34f * w
				rArmPitch += -2.05f * w
				rArmYaw += 0.55f * w
				lArmPitch += -2.05f * w
				lArmYaw += -0.55f * w
				crouchY += 0.14f * w
			}
			MobAction.BODYGUARD_BRACE -> {
				// 贴身护卫架势：沉肩前倾、双臂张开拦截挡刀
				headPitch += -0.10f * w
				bodyPitch += 0.20f * w
				rArmPitch += -1.05f * w
				rArmRoll += 0.48f * w
				lArmPitch += -1.05f * w
				lArmRoll += -0.48f * w
				legSpread += 0.22f * w
			}
			else -> {}
		}

		return HumanoidPoseDelta(
			headPitch = headPitch.coerceIn(-1.4f, 1.4f),
			headYaw = headYaw.coerceIn(-1.2f, 1.2f),
			headRoll = headRoll.coerceIn(-0.6f, 0.6f),
			bodyPitch = bodyPitch.coerceIn(-0.6f, 0.75f),
			bodyYaw = bodyYaw.coerceIn(-0.7f, 0.7f),
			bodyRoll = bodyRoll.coerceIn(-0.5f, 0.5f),
			rightArmPitch = rArmPitch.coerceIn(-3.1f, 2.2f),
			rightArmYaw = rArmYaw.coerceIn(-1.2f, 1.2f),
			rightArmRoll = rArmRoll.coerceIn(-1.4f, 1.4f),
			leftArmPitch = lArmPitch.coerceIn(-3.1f, 2.2f),
			leftArmYaw = lArmYaw.coerceIn(-1.2f, 1.2f),
			leftArmRoll = lArmRoll.coerceIn(-1.4f, 1.4f),
			legSpread = legSpread.coerceIn(0f, 0.45f),
			crouchOffsetY = crouchY.coerceIn(0f, 0.35f),
		)
	}

	/** 计算蜘蛛八腿与头部的动作姿态（伏击压低、扬前腿吐丝、扬腿领命、混乱慌张）。 */
	fun computeSpiderPose(action: MobAction, progress: Float, ageInTicks: Float): SpiderPoseDelta {
		val t = progress.coerceIn(0f, 1f)
		val w = if (action == MobAction.NONE) 0f else smoothBlendWeight(t)
		val breath = breathWave(ageInTicks) * 0.04f
		if (w <= 0f) return SpiderPoseDelta(headPitch = breath)

		return when (action) {
			MobAction.SPIDER_POUNCE_CROUCH -> {
				val shiver = sin(t * PI.toFloat() * 14f) * 0.06f
				SpiderPoseDelta(
					headPitch = (-0.28f + shiver) * w,
					frontLegLift = -0.35f * w,
					midFrontLegSpread = 0.32f * w,
					rearLegBrace = 0.45f * w,
					bodySquatY = 0.18f * w,
				)
			}
			MobAction.SPIDER_WEB_SPIT -> {
				val rearUp = easeOutBack((t * 2.2f).coerceAtMost(1f))
				SpiderPoseDelta(
					headPitch = -0.52f * rearUp * w,
					frontLegLift = 0.85f * rearUp * w,
					midFrontLegSpread = 0.42f * w,
					rearLegBrace = -0.15f * w,
				)
			}
			MobAction.SALUTE_ACKNOWLEDGE, MobAction.COMMAND_POINT -> {
				val wave = sin(t * PI.toFloat() * 4f)
				SpiderPoseDelta(
					headPitch = -0.25f * w,
					frontLegLift = (0.55f + wave * 0.25f) * w,
				)
			}
			MobAction.DISTRESS_WAVE, MobAction.DISRUPTED_STAGGER -> {
				val panic = sin(t * PI.toFloat() * 10f)
				SpiderPoseDelta(
					headYaw = panic * 0.45f * w,
					frontLegLift = (0.40f + panic * 0.30f) * w,
					midFrontLegSpread = 0.25f * w,
				)
			}
			else -> SpiderPoseDelta(headPitch = breath)
		}
	}

	/** 计算劫掠兽刨地冲锋与撞墙晕头转向姿态。 */
	fun computeRavagerPose(action: MobAction, progress: Float, ageInTicks: Float): RavagerPoseDelta {
		val t = progress.coerceIn(0f, 1f)
		val w = if (action == MobAction.NONE) 0f else smoothBlendWeight(t)
		val breath = breathWave(ageInTicks) * 0.03f
		if (w <= 0f) return RavagerPoseDelta(headPitch = breath)

		return when (action) {
			MobAction.RAVAGER_CHARGE_PAW -> {
				val paw = sin(t * PI.toFloat() * 6f)
				RavagerPoseDelta(
					neckPitch = 0.32f * w,
					headPitch = 0.28f * w,
					mouthOpen = (0.45f + sin(t * PI.toFloat() * 3f) * 0.25f) * w,
					frontPawCycle = paw * 0.65f * w,
				)
			}
			MobAction.RAVAGER_WALL_STUN -> {
				val dizzy = sin(t * PI.toFloat() * 8f)
				RavagerPoseDelta(
					neckPitch = 0.25f * w,
					headPitch = 0.22f * w,
					headYaw = dizzy * 0.55f * w,
					headRoll = dizzy * 0.38f * w,
					mouthOpen = 0.28f * w,
				)
			}
			MobAction.RALLY_HOWL -> RavagerPoseDelta(
				neckPitch = -0.35f * w,
				headPitch = -0.45f * w,
				mouthOpen = 0.72f * w,
			)
			else -> RavagerPoseDelta(headPitch = breath)
		}
	}

	/** 计算整体 PoseStack 变换（前倾、侧倾、压低身体），让移动和下蹲更具重量感。 */
	fun computeWholeBodyTransform(action: MobAction, progress: Float, walkSpeed: Float): WholeBodyTransform {
		val t = progress.coerceIn(0f, 1f)
		val w = if (action == MobAction.NONE) 0f else smoothBlendWeight(t)
		var pitchDeg = walkSpeed.coerceIn(0f, 1f) * 5.5f
		var rollDeg = 0f
		var translateY = 0f

		if (w > 0f) {
			when (action) {
				MobAction.BOOST_CROUCH -> {
					pitchDeg += 14f * w
					translateY += -0.26f * w
				}
				MobAction.BOOST_VAULT -> {
					pitchDeg += 18f * w
					translateY += 0.08f * w
				}
				MobAction.CREEPER_STALK_LEAN -> {
					pitchDeg += 16f * w
					translateY += -0.10f * w
				}
				MobAction.SPIDER_POUNCE_CROUCH -> {
					pitchDeg += -8f * w
					translateY += -0.18f * w
				}
				MobAction.EVADE_DUCK -> {
					pitchDeg += 15f * w
					translateY += -0.14f * w
				}
				MobAction.DISRUPTED_STAGGER -> {
					rollDeg += sin(t * PI.toFloat() * 6f) * 8.5f * w
				}
				MobAction.RALLY_HOWL -> {
					pitchDeg += -10f * w
				}
				else -> {}
			}
		}
		return WholeBodyTransform(
			pitchDegrees = pitchDeg.coerceIn(-25f, 28f),
			rollDegrees = rollDeg.coerceIn(-15f, 15f),
			translateY = translateY.coerceIn(-0.35f, 0.20f),
		)
	}
}
