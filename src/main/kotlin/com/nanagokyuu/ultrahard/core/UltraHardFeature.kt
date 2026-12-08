package com.nanagokyuu.ultrahard.core

import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer

/**
 * 模组各功能模块的统一生命周期契约。
 * 所有子系统均通过 [UltraHardFeatureRegistry] 注册，确保事件监听、玩家同步与关服清理无一遗漏。
 */
interface UltraHardFeature {
	val id: String
	fun register()
	fun onPlayerJoin(player: ServerPlayer) {}
	fun onServerStopping(server: MinecraftServer) {}
	fun onConfigReloaded() {}
}

/** 集中管理全部子系统生命周期，避免手动散落调用导致遗漏注册或单人换存档内存泄漏。 */
object UltraHardFeatureRegistry {
	private val features = mutableListOf<UltraHardFeature>()

	fun registerAll(vararg items: UltraHardFeature) {
		features.clear()
		features.addAll(items)
		features.forEach { it.register() }
	}

	fun onPlayerJoin(player: ServerPlayer) {
		features.forEach { it.onPlayerJoin(player) }
	}

	fun onServerStopping(server: MinecraftServer) {
		features.forEach { it.onServerStopping(server) }
	}

	fun onConfigReloaded() {
		features.forEach { it.onConfigReloaded() }
	}

	fun registeredIds(): List<String> = features.map { it.id }
}
