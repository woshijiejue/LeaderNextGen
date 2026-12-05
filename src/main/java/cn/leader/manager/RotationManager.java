package cn.leader.manager;

import cn.leader.event.base.annotation.EventPriority;
import cn.leader.event.base.annotation.EventTarget;
import cn.leader.event.impl.*;
import cn.leader.manager.movement.MovementCorrection;
import cn.leader.manager.rotation.Priority;
import cn.leader.manager.rotation.SmoothMode;
import cn.leader.util.IMinecraft;
import cn.leader.util.player.MovementUtil;
import net.minecraft.util.Mth;

import java.util.Random;

public class RotationManager implements IMinecraft {

    public static float[] currentRotations = {0.0F, 0.0F};
    public static float[] lastRotations = {0.0F, 0.0F};

    public static float[] targetRotations = {0.0F, 0.0F};

    public static float[] serverRotations = {0.0F, 0.0F};

    private static final float INSTANT = 180.0F;

    private static MovementCorrection correctMovement = MovementCorrection.None;
    private static float rotationSpeed = INSTANT;
    private static SmoothMode smoothMode = SmoothMode.LINEAR;
    private static Priority priority = Priority.MEDIUM;
    private static int requestTicks;
    private static Object owner;

    private static final Random DOT_RANDOM = new Random();

    private static float sentYaw;
    private static boolean sentYawReady;

    public RotationManager() {
        instance.getEventManager().register(this);
    }

    /**
     * Vanilla never wraps the yaw it sends (Entity.setYRot only sanitises non-finite values), so a
     * normal player's yaw drifts past +-360 while spinning. Wrapping into [-180, 180] instead makes
     * every +-180 boundary crossing look like a ~360 degree snap in the packet stream, which is what
     * Grim's AimModulo360 flags (raw deltaYaw > 320 with a small previous delta).
     * <p>
     * Accumulating the shortest path delta keeps the sent yaw continuous.
     */
    public static float toSentYaw(float target) {
        if (!sentYawReady) {
            sentYaw = target;
            sentYawReady = true;
            return sentYaw;
        }

        sentYaw += Mth.wrapDegrees(target - sentYaw);
        return sentYaw;
    }

    public static float getSentYaw() {
        return sentYaw;
    }

    public static void resetSentYaw() {
        sentYaw = 0.0F;
        sentYawReady = false;
    }

    public void request(float[] rotations, float speedPerTick, MovementCorrection correction) {
        request(null, rotations, speedPerTick, correction);
    }

    public void request(Object requester, float[] rotations, float speedPerTick, MovementCorrection correction) {
        request(requester, rotations, speedPerTick, correction, SmoothMode.LINEAR, Priority.MEDIUM);
    }

    public void request(Object requester, float[] rotations, float speedPerTick, MovementCorrection correction,
                        SmoothMode mode, Priority level) {
        if (rotations == null) return;
        if (requestTicks > 0 && level.ordinal() < priority.ordinal()) return;

        owner = requester;
        targetRotations = new float[]{Mth.wrapDegrees(rotations[0]), Mth.clamp(rotations[1], -90.0F, 90.0F)};
        rotationSpeed = speedPerTick <= 0.0F ? INSTANT : Math.min(speedPerTick, INSTANT);
        correctMovement = correction;
        smoothMode = mode == null ? SmoothMode.LINEAR : mode;
        priority = level == null ? Priority.MEDIUM : level;
        requestTicks = 2;
    }

    public void snap(Object requester, float[] rotations, MovementCorrection correction) {
        request(requester, rotations, INSTANT, correction);
    }

    public boolean refineInstantRequest(Object requester, float yaw, float pitch) {
        if (requester == null || owner != requester || !isActive() || !isInstant()) return false;
        targetRotations = new float[]{Mth.wrapDegrees(yaw), Mth.clamp(pitch, -90F, 90F)};
        currentRotations = targetRotations;
        return true;
    }

    public void clearRequest() {
        requestTicks = 0;
        owner = null;
        correctMovement = MovementCorrection.None;
        smoothMode = SmoothMode.LINEAR;
        priority = Priority.MEDIUM;
    }

    public void clearRequest(Object requester) {
        if (requester != null && owner != null && owner != requester) return;
        clearRequest();
    }

    @EventTarget
    public void onWorld(WorldEvent event) {
        resetSentYaw();
    }

    public boolean isActive() {
        return requestTicks > 0 && mc.player != null;
    }

    public float getMovementYaw(float yaw) {
        return isActive() && correctMovement != MovementCorrection.None ? currentRotations[0] : yaw;
    }

    public boolean isInstant() {
        return rotationSpeed >= INSTANT;
    }

    public float[] getServerRotation() {
        return serverRotations;
    }

    @EventTarget
    @EventPriority(999)
    public void onUpdate(UpdateEvent event) {
        if (mc.player == null) return;

        float[] previous = currentRotations;

        if (requestTicks > 0) {
            currentRotations = step(currentRotations, targetRotations, rotationSpeed, smoothMode);
        } else {
            currentRotations = new float[]{mc.player.getYRot(), mc.player.getXRot()};
            correctMovement = MovementCorrection.None;
        }

        lastRotations = previous;
        requestTicks = Math.max(0, requestTicks - 1);
    }

    private static float[] step(float[] from, float[] to, float maxStep, SmoothMode mode) {
        if (mode == SmoothMode.ADVANCED) {
            return stepDots(from, to, maxStep);
        }

        if (maxStep >= INSTANT) {
            return new float[]{Mth.wrapDegrees(to[0]), to[1]};
        }

        float yawDelta = Mth.wrapDegrees(to[0] - from[0]);
        float pitchDelta = to[1] - from[1];

        float yaw = from[0] + Mth.clamp(yawDelta, -maxStep, maxStep);
        float pitch = from[1] + Mth.clamp(pitchDelta, -maxStep, maxStep);

        return new float[]{Mth.wrapDegrees(yaw), Mth.clamp(pitch, -90.0F, 90.0F)};
    }

    /**
     * Advance in whole mouse dots. The look direction is not a free floating pair of floats, it is a
     * whole number of dots away from the previous direction, so every delta we send stays on the grid
     * the player's own sensitivity produces. Large corrections occasionally undershoot by one or two
     * dots because a hand does not land exactly on target every tick.
     */
    private static float[] stepDots(float[] from, float[] to, float maxStep) {
        double divisor = mouseDivisor();
        if (divisor < 1.0E-6D) {
            return new float[]{Mth.wrapDegrees(to[0]), Mth.clamp(to[1], -90.0F, 90.0F)};
        }

        int limit = Math.max(1, (int) Math.floor(Math.max(1.0F, maxStep) / divisor));

        int yawDots = (int) Math.round(Mth.wrapDegrees(to[0] - from[0]) / divisor);
        int pitchDots = (int) Math.round((to[1] - from[1]) / divisor);

        yawDots = Mth.clamp(yawDots, -limit, limit);
        pitchDots = Mth.clamp(pitchDots, -limit, limit);

        if (yawDots != 0 && Math.abs(yawDots) > 2 && DOT_RANDOM.nextDouble() < 0.28D) {
            yawDots -= Integer.signum(yawDots) * (DOT_RANDOM.nextBoolean() ? 1 : 2);
        }

        float yaw = (float) (from[0] + yawDots * divisor);
        float pitch = (float) (from[1] + pitchDots * divisor);

        return new float[]{Mth.wrapDegrees(yaw), Mth.clamp(pitch, -90.0F, 90.0F)};
    }

    private static double mouseDivisor() {
        double sensitivity = mc.options.sensitivity().get() * 0.6D + 0.2D;
        return sensitivity * sensitivity * sensitivity * 8.0D * 0.15D;
    }

    @EventTarget
    @EventPriority(999)
    public void onLook(LookEvent event) {
        if (mc.player == null || !isActive()) return;

        event.setRotation(currentRotations);
        event.setLastRotation(lastRotations);
    }

    @EventTarget
    @EventPriority(999)
    public void onRotation(RotationEvent event) {
        if (mc.player == null || !isActive()) return;

        event.setRotation(currentRotations);
        event.setLastRotation(lastRotations);
    }

    @EventTarget
    @EventPriority(999)
    public void onStrafe(StrafeEvent event) {
        event.setYaw(getMovementYaw(event.getYaw()));
    }

    @EventTarget
    @EventPriority(999)
    public void onJump(JumpEvent event) {
        event.setYaw(getMovementYaw(event.getYaw()));
    }

    @EventTarget
    @EventPriority(999)
    public void onMoveInput(MoveInputEvent event) {
        if (mc.player == null || !isActive() || correctMovement != MovementCorrection.Silent) return;

        MovementUtil.fixMovement(event, currentRotations[0]);
    }

    @EventTarget
    @EventPriority(999)
    public void onMotion(MotionEvent event) {
        if (mc.player == null) return;

        if (!event.isPre()) {
            serverRotations = new float[]{event.getYRot(), event.getXRot()};
            return;
        }

        float targetYaw = isActive() ? currentRotations[0] : event.getYRot();
        event.setYRot(toSentYaw(targetYaw));

        if (isActive()) {
            event.setXRot(currentRotations[1]);
        }
    }
}
