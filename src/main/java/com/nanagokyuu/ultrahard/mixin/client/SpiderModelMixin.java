package com.nanagokyuu.ultrahard.mixin.client;

import com.nanagokyuu.ultrahard.client.animation.ProceduralMobAnimator;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.monster.spider.SpiderModel;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SpiderModel.class)
public abstract class SpiderModelMixin {
	@Shadow @Final private ModelPart head;
	@Shadow @Final private ModelPart rightFrontLeg;
	@Shadow @Final private ModelPart leftFrontLeg;
	@Shadow @Final private ModelPart rightMiddleFrontLeg;
	@Shadow @Final private ModelPart leftMiddleFrontLeg;
	@Shadow @Final private ModelPart rightMiddleHindLeg;
	@Shadow @Final private ModelPart leftMiddleHindLeg;
	@Shadow @Final private ModelPart rightHindLeg;
	@Shadow @Final private ModelPart leftHindLeg;

	@Inject(
			method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;)V",
			at = @At("TAIL")
	)
	private void ultrahard$applySpiderPose(LivingEntityRenderState state, CallbackInfo ci) {
		ProceduralMobAnimator.applySpider(
				head,
				rightFrontLeg, leftFrontLeg,
				rightMiddleFrontLeg, leftMiddleFrontLeg,
				rightMiddleHindLeg, leftMiddleHindLeg,
				rightHindLeg, leftHindLeg,
				state
		);
	}
}
