package com.nanagokyuu.ultrahard.ai.alliance

import com.nanagokyuu.ultrahard.animation.MobAction
import com.nanagokyuu.ultrahard.animation.MobActionBroadcaster
import net.minecraft.core.particles.DustParticleOptions
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.world.entity.Mob
import net.minecraft.world.phys.Vec3

/**
 * 联盟战地通信视觉与动作总线：
 * 让玩家真正“看得见、听得懂”怪物正在互相通报视野、下达命令、残血求救与提醒避爆。
 */
internal object AllianceSignalBus {
	/** 绘制从发信者飞向接收者的彩色微光信号弧线（6～8 粒抛物线微粒，不挡视野）。 */
	fun drawSignalArc(level: ServerLevel, from: Mob, to: Mob, signal: SignalType) {
		val start = from.eyePosition
		val end = to.eyePosition
		val dist = start.distanceTo(end)
		if (dist < 0.6 || dist > 32.0) return

		val dust = DustParticleOptions(signal.particleColorRgb, 0.85f)
		val steps = 7
		val arcHeight = (dist * 0.14).coerceIn(0.45, 2.2)
		for (i in 1..steps) {
			val t = i.toDouble() / (steps + 1)
			val x = start.x + (end.x - start.x) * t
			val z = start.z + (end.z - start.z) * t
			val y = start.y + (end.y - start.y) * t + 4.0 * arcHeight * t * (1.0 - t)
			level.sendParticles(dust, x, y, z, 1, 0.02, 0.02, 0.02, 0.0)
		}
	}

	/** 绘制指挥官头顶微弱的悬浮星火印记（供玩家识别并尝试“擒贼先擒王”）。 */
	fun emitCommanderMarker(level: ServerLevel, commander: Mob) {
		val dust = DustParticleOptions(0xFFD147, 0.75f)
		level.sendParticles(dust, commander.x, commander.y + commander.bbHeight + 0.35, commander.z, 2, 0.14, 0.05, 0.14, 0.0)
	}

	/** 播放信号对应的轻柔音效与肢体动画反馈。 */
	fun expressSignal(
		level: ServerLevel,
		sender: Mob,
		receivers: List<Mob>,
		signal: SignalType,
		senderIsCommander: Boolean,
	) {
		val visibleTargets = receivers.filter { it !== sender && it.isAlive }.take(3)
		for (receiver in visibleTargets) {
			drawSignalArc(level, sender, receiver, signal)
		}

		when (signal) {
			SignalType.CONTACT -> {
				MobActionBroadcaster.playAction(level, sender, MobAction.COMMAND_POINT, isCommander = senderIsCommander)
				level.playSound(null, sender.x, sender.y, sender.z, SoundEvents.NOTE_BLOCK_CHIME.value(), sender.soundSource, 0.35f, 1.35f)
			}
			SignalType.DISTRESS -> {
				MobActionBroadcaster.playAction(level, sender, MobAction.DISTRESS_WAVE, isCommander = senderIsCommander)
				level.sendParticles(ParticleTypes.DAMAGE_INDICATOR, sender.x, sender.y + sender.bbHeight + 0.25, sender.z, 3, 0.2, 0.1, 0.2, 0.02)
				level.playSound(null, sender.x, sender.y, sender.z, SoundEvents.NOTE_BLOCK_PLING.value(), sender.soundSource, 0.45f, 1.65f)
			}
			SignalType.PLAYER_HEALING -> {
				MobActionBroadcaster.playAction(level, sender, MobAction.COMMAND_POINT, isCommander = senderIsCommander)
				level.playSound(null, sender.x, sender.y, sender.z, SoundEvents.AMETHYST_BLOCK_CHIME, sender.soundSource, 0.55f, 1.6f)
			}
			SignalType.CREEPER_ARMED -> {
				level.sendParticles(
					DustParticleOptions(signal.particleColorRgb, 1.1f),
					sender.x, sender.y + 1.0, sender.z, 8, 0.4, 0.3, 0.4, 0.02,
				)
			}
			SignalType.AVENGE -> {
				MobActionBroadcaster.playAction(level, sender, MobAction.RALLY_HOWL, isCommander = senderIsCommander)
				level.playSound(null, sender.x, sender.y, sender.z, SoundEvents.RAVAGER_ROAR, sender.soundSource, 0.38f, 1.35f)
			}
			SignalType.LINE_OF_FIRE, SignalType.TARGET_SNARED, SignalType.TARGET_FORTIFIED -> {
				level.sendParticles(
					DustParticleOptions(signal.particleColorRgb, 0.9f),
					sender.x, sender.y + sender.bbHeight + 0.2, sender.z, 3, 0.15, 0.1, 0.15, 0.01,
				)
			}
		}
	}

	/** 指挥官向接令队友发出下令手势，队友做出点头/震肩领命动作。 */
	fun expressOrderIssued(level: ServerLevel, commander: Mob?, recipient: Mob, isRecipientCommander: Boolean, urgent: Boolean) {
		if (commander != null && commander !== recipient && commander.isAlive) {
			drawSignalArc(
				level,
				commander,
				recipient,
				if (urgent) SignalType.DISTRESS else SignalType.AVENGE,
			)
			MobActionBroadcaster.playAction(level, commander, MobAction.COMMAND_POINT, isCommander = true)
		}
		MobActionBroadcaster.playAction(level, recipient, MobAction.SALUTE_ACKNOWLEDGE, isCommander = isRecipientCommander)
	}

	/** 脱战巡逻交头接耳微动作。 */
	fun expressHuddle(level: ServerLevel, a: Mob, b: Mob, aCommander: Boolean, bCommander: Boolean) {
		MobActionBroadcaster.playAction(level, a, MobAction.HUDDLE_WHISPER, isCommander = aCommander)
		MobActionBroadcaster.playAction(level, b, MobAction.HUDDLE_WHISPER, isCommander = bCommander)
		drawSignalArc(level, a, b, SignalType.CONTACT)
	}

	fun lineTo(from: Vec3, to: Vec3): Vec3 = to.subtract(from)
}
