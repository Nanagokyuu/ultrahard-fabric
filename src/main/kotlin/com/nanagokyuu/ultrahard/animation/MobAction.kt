package com.nanagokyuu.ultrahard.animation

/**
 * 服务端与客户端共享的怪物程序化骨骼动作定义。
 * 分为「组织交互动作」与「协同/战斗读招动作」，由客户端平滑插值驱动原版骨骼 ModelPart。
 */
enum class MobAction(val id: Int, val defaultDurationTicks: Int) {
	NONE(0, 0),

	// 组织交互动作（让玩家亲眼看见怪物在沟通、下令、领命、求救、战吼与混乱）
	COMMAND_POINT(1, 18),        // 指挥官转头抬右臂指向玩家下达战术指令
	SALUTE_ACKNOWLEDGE(2, 12),   // 队友快速点头 / 蜘蛛扬前腿 / 近战震肩回应领命
	HUDDLE_WHISPER(3, 28),       // 巡逻/结盟时互相转头低身交头接耳
	DISTRESS_WAVE(4, 24),        // 残血后仰畏缩、高举手臂剧烈挥舞求救
	RALLY_HOWL(5, 22),           // 仰天战吼 / 复仇咆哮（头后仰 40° + 双臂外展）
	DISRUPTED_STAGGER(6, 60),    // 队长阵亡后群龙无首（急促左右张望 + 重心摇晃）

	// 协同与战斗读招动作
	BOOST_CROUCH(7, 20),         // 双僵尸人梯底座：屈膝弯腰托举
	BOOST_VAULT(8, 16),          // 双僵尸人梯突击者：腾空前扑翻跃
	SNIPE_AIM(9, 26),            // 骷髅/掠夺者侧身歪头贴弦张紧瞄准 + 放箭后坐力
	HEAVY_CLEAVE_WINDUP(10, 16), // 卫道士/凋灵双手高举武器过顶蓄力猛劈
	SPIDER_POUNCE_CROUCH(11, 12),// 蜘蛛八腿外张压低贴地蓄力抖动
	SPIDER_WEB_SPIT(12, 14),     // 蜘蛛前两对蛛腿高高扬起仰头吐丝
	RAVAGER_CHARGE_PAW(13, 20),  // 劫掠兽低头沉颈、前蹄交替刨地张嘴咆哮
	RAVAGER_WALL_STUN(14, 40),   // 劫掠兽撞墙晕头转向（头部大幅左右晃动）
	CREEPER_STALK_LEAN(15, 24),  // 苦力怕猫腰前倾、头部快速左右扫视
	EVADE_DUCK(16, 26),          // 同盟双臂护头、低头弓背疾跑避爆
	BODYGUARD_BRACE(17, 24);     // 护卫张臂架势前压卡位挡刀

	companion object {
		private val byId = entries.associateBy { it.id }
		fun fromId(id: Int): MobAction = byId[id] ?: NONE
	}
}
