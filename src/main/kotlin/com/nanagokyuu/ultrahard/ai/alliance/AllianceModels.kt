package com.nanagokyuu.ultrahard.ai.alliance

import java.util.UUID

/** 四大自然结盟阵营，支持逻辑自洽的跨物种混编协同。 */
enum class AllianceFaction {
	NIGHT_PACT,      // 暗夜盟约：僵尸系 + 骷髅系 + 蜘蛛/洞穴蜘蛛 + 苦力怕 + 女巫
	ILLAGER_WARBAND, // 灾厄战团：掠夺者 + 卫道士 + 唤魔者 + 劫掠兽 + 女巫
	NETHER_LEGION,   // 下界军团：凋灵骷髅 + 烈焰人 + (已激怒)猪灵/猪灵蛮兵
	VOID_SWARM,      // 虚空虫群：(已激怒)末影人 + 末影螨 / 蠹虫
}

/** 成员兵种画像与指挥权威权重。 */
enum class MemberArchetype(val leadershipScore: Int, val isRanged: Boolean = false, val isSupport: Boolean = false) {
	COMMANDER_CASTER(100, isRanged = true, isSupport = true), // 唤魔者
	MEDIC_ALCHEMIST(90, isRanged = true, isSupport = true),   // 女巫
	SHIELD_BREAKER(80),                                       // 卫道士、劫掠兽、猪灵蛮兵
	RANGED_SNIPER(75, isRanged = true),                       // 持弓骷髅、流浪者、沼骸、持弓凋灵、掠夺者、烈焰人
	FLANK_PREDATOR(65),                                       // 蜘蛛、洞穴蜘蛛、末影人
	BREACHER_BOMBER(60),                                      // 苦力怕
	MELEE_BRUISER(55),                                        // 僵尸、尸壳、溺尸、近战凋灵骷髅、猪灵
	SWARM_HARASSER(40),                                       // 蠹虫、末影螨、幼年僵尸
}

/** 组织内部 8 种显式战地交流信号。 */
enum class SignalType(val particleColorRgb: Int) {
	CONTACT(0x38D9FF),          // 青色：发现目标，全盟共享视野
	TARGET_FORTIFIED(0xFF9E2C), // 橙色：目标举盾/固守/站高台，请求破阵与包抄
	PLAYER_HEALING(0xD45BFF),   // 紫色：目标正在回血/吃食物，全盟警报请求打断
	DISTRESS(0xFF3636),         // 猩红：队友残血或后排被切，急呼护卫挡刀与急救
	CREEPER_ARMED(0xFF5522),    // 烈红：苦力怕引爆清空警告，同盟避让
	LINE_OF_FIRE(0x66F0FF),     // 冰蓝：远程狙击清线请求，前排侧让射界
	TARGET_SNARED(0xF5F5FF),    // 霜白：目标被蛛网/减速控制，通知远程协同狙击
	AVENGE(0xFFD147),           // 金色：队友阵亡，触发全盟复仇集结
}

/** 每只联盟成员同一时刻唯一持有的任务卡。 */
enum class TaskRole(val translationKey: String) {
	PATROL_ESCORT("task.ultrahard.patrol_escort"),
	VANGUARD_PIN("task.ultrahard.vanguard_pin"),
	FLANK_AMBUSHER("task.ultrahard.flank_ambusher"),
	OVERWATCH_SNIPER("task.ultrahard.overwatch_sniper"),
	BODYGUARD("task.ultrahard.bodyguard"),
	MEDIC_SUPPORT("task.ultrahard.medic_support"),
	INTERRUPTER("task.ultrahard.interrupter"),
	BREACHER_FLUSH("task.ultrahard.breacher_flush"),
	EVADE_BLAST("task.ultrahard.evade_blast"),
}

/** 精细子任务参数（例如左右翼、双僵尸人梯底座/突击者、护卫目标）。 */
enum class TaskSubRole {
	NONE,
	FLANK_LEFT,
	FLANK_RIGHT,
	BOOST_BASE,
	BOOST_JUMPER,
	SNIPE_PRIORITY,
}

data class AssignedTask(
	val role: TaskRole,
	val subRole: TaskSubRole = TaskSubRole.NONE,
	val focusEntityId: UUID? = null,
	val assignedAtTick: Long = 0L,
	val leaseUntilTick: Long = 0L,
	val urgent: Boolean = false,
)

/** 脱离 Minecraft 运行时的成员状态快照，供纯函数任务分配器直接计算与单元测试。 */
data class MemberSnapshot(
	val id: UUID,
	val archetype: MemberArchetype,
	val isElite: Boolean,
	val isArmed: Boolean,
	val isZombieBoostEligible: Boolean,
	val healthRatio: Float,
	val x: Double,
	val y: Double,
	val z: Double,
	val distanceToTarget: Double,
	val currentTask: AssignedTask?,
)

/** 当前交战目标（玩家）的态势快照。 */
data class TargetSituation(
	val x: Double,
	val y: Double,
	val z: Double,
	val isBlocking: Boolean = false,
	val isHealing: Boolean = false,
	val isSnared: Boolean = false,
)

/** 联盟当前生效的战地信号快照。 */
data class ActiveSignal(
	val type: SignalType,
	val senderId: UUID,
	val x: Double,
	val y: Double,
	val z: Double,
	val expiresAtTick: Long,
)
