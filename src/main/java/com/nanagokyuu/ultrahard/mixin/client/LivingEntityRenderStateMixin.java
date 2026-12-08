package com.nanagokyuu.ultrahard.mixin.client;

import com.nanagokyuu.ultrahard.client.UltraHardRenderAnimState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(LivingEntityRenderState.class)
public abstract class LivingEntityRenderStateMixin implements UltraHardRenderAnimState {
	@Unique private int ultrahard$actionId;
	@Unique private float ultrahard$actionProgress;
	@Unique private boolean ultrahard$commander;
	@Unique private boolean ultrahard$vitality;

	@Override public int ultrahard$getActionId() { return ultrahard$actionId; }
	@Override public void ultrahard$setActionId(int actionId) { ultrahard$actionId = actionId; }

	@Override public float ultrahard$getActionProgress() { return ultrahard$actionProgress; }
	@Override public void ultrahard$setActionProgress(float progress) { ultrahard$actionProgress = progress; }

	@Override public boolean ultrahard$isCommander() { return ultrahard$commander; }
	@Override public void ultrahard$setCommander(boolean commander) { ultrahard$commander = commander; }

	@Override public boolean ultrahard$hasVitality() { return ultrahard$vitality; }
	@Override public void ultrahard$setVitality(boolean vitality) { ultrahard$vitality = vitality; }
}
