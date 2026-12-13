package cn.injection;

import cn.leader.Client;
import cn.leader.module.impl.combat.KillAura;
import cn.leader.module.impl.visual.Animation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemInHandRenderer.class)
public abstract class MixinItemInHandRenderer {
    @Shadow @Final private Minecraft minecraft;

    @Shadow
    private void applyItemArmTransform(PoseStack pose, HumanoidArm arm, float equip) {
        throw new AssertionError();
    }

    @Shadow
    private void applyItemArmAttackTransform(PoseStack pose, HumanoidArm arm, float swing) {
        throw new AssertionError();
    }

    @Shadow
    public abstract void renderItem(LivingEntity entity, ItemStack stack, ItemDisplayContext display,
                                    PoseStack pose, SubmitNodeCollector collector, int light);

    @Inject(method = "submitArmWithItem", at = @At("HEAD"), cancellable = true)
    private void renderSwordBlock(AbstractClientPlayer player, float partialTick, float pitch, InteractionHand hand,
                                  float swing, ItemStack stack, float equip, PoseStack pose,
                                  SubmitNodeCollector collector, int light, CallbackInfo ci) {
        if (player != minecraft.player || player.isScoping() || hand != InteractionHand.MAIN_HAND
                || !stack.is(ItemTags.SWORDS) || !ItemStack.isSameItem(stack, player.getMainHandItem())) return;

        var modules = Client.instance.getModuleManager();
        Animation animation = modules.getModule(Animation.class);
        KillAura aura = modules.getModule(KillAura.class);
        if (animation == null || !animation.isEnabled() || aura == null || !aura.shouldRenderSwordBlock()) return;

        HumanoidArm arm = player.getMainArm();
        boolean right = arm == HumanoidArm.RIGHT;
        int side = right ? 1 : -1;
        boolean sideDown = animation.blockMode.is("SideDown");
        pose.pushPose();
        try {
            applyItemArmTransform(pose, arm, animation.equipProgress.getValue() ? equip : 0F);
            if (!sideDown) applyItemArmAttackTransform(pose, arm, swing);

            pose.translate(-0.15F * side, 0.05F, 0.1F);
            pose.mulPose(Axis.XP.rotationDegrees(-105F));
            pose.mulPose(Axis.YP.rotationDegrees(16F * side));
            pose.mulPose(Axis.ZP.rotationDegrees(-278F * side));

            if (sideDown) {
                float squared = Mth.sin(swing * swing * Math.PI);
                float root = Mth.sin(Math.sqrt(swing) * Math.PI);
                pose.mulPose(Axis.YP.rotationDegrees(-20F * side * squared));
                pose.mulPose(Axis.ZP.rotationDegrees(-20F * side * root));
                pose.mulPose(Axis.XP.rotationDegrees(-80F * root));
            }

            renderItem(player, stack, right ? ItemDisplayContext.FIRST_PERSON_RIGHT_HAND
                    : ItemDisplayContext.FIRST_PERSON_LEFT_HAND, pose, collector, light);
        } finally {
            pose.popPose();
        }
        ci.cancel();
    }
}
