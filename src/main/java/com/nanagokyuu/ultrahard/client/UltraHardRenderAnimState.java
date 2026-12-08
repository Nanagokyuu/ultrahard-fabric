package com.nanagokyuu.ultrahard.client;

/**
 * 混入 LivingEntityRenderState 的每帧程序化动作渲染快照接口。
 */
public interface UltraHardRenderAnimState {
	int ultrahard$getActionId();
	void ultrahard$setActionId(int actionId);

	float ultrahard$getActionProgress();
	void ultrahard$setActionProgress(float progress);

	boolean ultrahard$isCommander();
	void ultrahard$setCommander(boolean commander);

	boolean ultrahard$hasVitality();
	void ultrahard$setVitality(boolean vitality);
}
