package cn.injection;

import cn.leader.util.render.Atmosphere;
import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Camera.class)
public abstract class MixinCamera {
    @Shadow @Final private Minecraft minecraft;
    @Shadow private Entity entity;
    @Shadow private Vec3 position;
    @Shadow private float yRot;
    @Shadow private float xRot;
    @Shadow protected abstract void setRotation(float yaw, float pitch);
    @Shadow protected abstract void setPosition(Vec3 position);
    @Shadow private float getMaxZoom(float distance) { throw new AssertionError(); }

    @Unique private Vec3 leader$anchor;
    @Unique private Vec3 leader$previousTarget;
    @Unique private float leader$yaw;
    @Unique private float leader$pitch;
    @Unique private long leader$lastFrame;
    @Unique private int leader$teleport;
    @Unique private CameraType leader$perspective;
    @Unique private Entity leader$subject;

    @Inject(method = "alignWithEntity", at = @At("HEAD"))
    private void resetFollowWhenViewChanges(float partialTick, CallbackInfo callback) {
        CameraType perspective = minecraft.options.getCameraType();
        int teleport = Atmosphere.cameraCut();
        if (perspective != leader$perspective || leader$subject != entity || teleport != leader$teleport) leader$anchor = null;
        leader$perspective = perspective;
        leader$subject = entity;
        leader$teleport = teleport;
    }

    @Inject(method = "alignWithEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;getMaxZoom(F)F"))
    private void followBeforeClipping(float partialTick, CallbackInfo callback) {
        if (entity != minecraft.player || !Atmosphere.smoothCamera()) {
            leader$anchor = null;
            return;
        }
        Vec3 target = position;
        long now = System.nanoTime();
        double elapsed = (now - leader$lastFrame) * 1E-9;
        leader$lastFrame = now;
        if (leader$anchor == null || elapsed >= 0.25 || leader$previousTarget.distanceToSqr(target) >= 16) {
            leader$anchor = target;
            leader$yaw = yRot;
            leader$pitch = xRot;
        } else {
            float blend = (float) -Math.expm1(-12 * elapsed);
            leader$yaw += Mth.wrapDegrees(yRot - leader$yaw) * blend;
            leader$pitch += (xRot - leader$pitch) * blend;
            Vec3 lag = leader$anchor.subtract(target).scale(1 - blend);
            double length = lag.length();
            if (length > 0.001) {
                float probeYaw = (float) Math.toDegrees(Math.atan2(lag.x, -lag.z));
                float probePitch = (float) Math.toDegrees(Math.asin(Mth.clamp(lag.y / length, -1, 1)));
                setRotation(probeYaw, probePitch);
                float requested = (float) Math.min(length, 0.75);
                float permitted = getMaxZoom(requested);
                if (permitted < requested) permitted = Math.max(0, permitted - 0.15F);
                leader$anchor = target.add(lag.scale(permitted / length));
            } else leader$anchor = target;
            setPosition(leader$anchor);
            setRotation(leader$yaw, leader$pitch);
        }
        leader$previousTarget = target;
    }
}

