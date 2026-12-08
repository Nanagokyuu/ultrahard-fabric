package com.nanagokyuu.ultrahard.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.nanagokyuu.ultrahard.client.UltraHardRenderAnimState;
import com.nanagokyuu.ultrahard.client.animation.ClientMobAnimationStore;
import com.nanagokyuu.ultrahard.client.animation.ProceduralMobAnimator;
import com.nanagokyuu.ultrahard.difficulty.UltraHardDifficulties;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.Monster;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 在提取每帧渲染状态时注入平滑动作进度，并在 setupRotations 中叠加整体前倾/下蹲/摇晃姿态。
 */
@Mixin(LivingEntityRenderer.class)
public abstract class LivingEntityRendererMixin {
	@Inject(
			method = "extractRenderState(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;F)V",
			at = @At("TAIL")
	)
	private void ultrahard$extractAnimState(
			LivingEntity entity,
			LivingEntityRenderState state,
			float partialTick,
			CallbackInfo ci
	) {
		UltraHardRenderAnimState anim = (UltraHardRenderAnimState) state;
		boolean enable = UltraHardDifficulties.isUltraHard(entity.level())
				&& (entity instanceof Enemy || entity instanceof Monster);
		anim.ultrahard$setVitality(enable);
		if (!enable) {
			anim.ultrahard$setActionId(0);
			anim.ultrahard$setActionProgress(0.0F);
			anim.ultrahard$setCommander(false);
			return;
		}
		var sampled = ClientMobAnimationStore.sample(entity.getId(), state.ageInTicks);
		anim.ultrahard$setActionId(sampled.getActionId());
		anim.ultrahard$setActionProgress(sampled.getProgress());
		anim.ultrahard$setCommander(sampled.isCommander());
	}

	@Inject(
			method = "setupRotations(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;FF)V",
			at = @At("TAIL")
	)
	private void ultrahard$applyBodyTransform(
			LivingEntityRenderState state,
			PoseStack poseStack,
			float bodyRot,
			float scale,
			CallbackInfo ci
	) {
		ProceduralMobAnimator.applyWholeBodyTransform(state, poseStack);
	}
}
