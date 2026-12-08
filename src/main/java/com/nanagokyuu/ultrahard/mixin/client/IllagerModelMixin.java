package com.nanagokyuu.ultrahard.mixin.client;

import com.nanagokyuu.ultrahard.client.animation.ProceduralMobAnimator;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.monster.illager.IllagerModel;
import net.minecraft.client.renderer.entity.state.IllagerRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(IllagerModel.class)
public abstract class IllagerModelMixin {
	@Shadow @Final private ModelPart head;
	@Shadow @Final private ModelPart arms;
	@Shadow @Final private ModelPart rightArm;
	@Shadow @Final private ModelPart leftArm;
	@Shadow @Final private ModelPart rightLeg;
	@Shadow @Final private ModelPart leftLeg;

	@Inject(
			method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/IllagerRenderState;)V",
			at = @At("TAIL")
	)
	private void ultrahard$applyIllagerPose(IllagerRenderState state, CallbackInfo ci) {
		ProceduralMobAnimator.applyIllager(head, arms, rightArm, leftArm, rightLeg, leftLeg, state);
	}
}
