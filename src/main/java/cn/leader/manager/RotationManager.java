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

import java.util.ArrayList;
import java.util.List;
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
    private record Request(Object owner, float[] angles, float speed, MovementCorrection correction,
                           SmoothMode mode, Priority priority) {}

    private final List<Request> requests = new ArrayList<>();
    private Request active;
    private Float inputYaw;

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

    public static void restoreSentRotation(float yaw, float pitch) {
        sentYaw = yaw;
        sentYawReady = true;
        serverRotations = new float[]{yaw, pitch};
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
        clearRequest(requester);
        requests.add(new Request(requester,
                new float[]{Mth.wrapDegrees(rotations[0]), Mth.clamp(rotations[1], -90.0F, 90.0F)},
                speedPerTick <= 0.0F ? INSTANT : Math.min(speedPerTick, INSTANT),
                correction, mode == null ? SmoothMode.LINEAR : mode,
                level == null ? Priority.MEDIUM : level));
    }

    public boolean isActiveFor(Object requester) {
        return requester != null && isActive() && active.owner() == requester;
    }

    public void clearRequest(Object requester) {
        // Withdraw only the pending request. Movement and packets still use the committed rotation.
        requests.removeIf(request -> request.owner() == requester);
    }

    @EventTarget
    public void onWorld(WorldEvent event) {
        requests.clear();
        active = null;
        inputYaw = null;
        correctMovement = MovementCorrection.None;
        resetSentYaw();
    }

    public boolean isActive() {
        return active != null && mc.player != null;
    }

    public float getMovementYaw(float yaw) {
        if (!isActive() || correctMovement == MovementCorrection.None) return yaw;
        return inputYaw != null ? inputYaw : currentRotations[0];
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
        inputYaw = null;
        active = null;
        if (!event.isCancelled() && mc.player != null) {
            for (Request request : requests) {
                if (active == null || request.priority().compareTo(active.priority()) > 0) {
                    active = request;
                }
            }
        }
        requests.clear();
        if (mc.player == null) return;

        lastRotations = currentRotations;
        if (active != null) {
            targetRotations = active.angles();
            rotationSpeed = active.speed();
            correctMovement = active.correction();
            currentRotations = step(currentRotations, targetRotations, rotationSpeed, active.mode());
        } else {
            currentRotations = new float[]{mc.player.getYRot(), mc.player.getXRot()};
            correctMovement = MovementCorrection.None;
        }
    }

    private static float[] step(float[] from, float[] to, float maxStep, SmoothMode mode) {
        if (mode == SmoothMode.ADVANCED) {
            return stepDots(from, to, maxStep);
        }
        if (mode == SmoothMode.VECTOR) {
            // Limit the combined turn, preserving the shortest yaw path and the pitch/yaw ratio.
            double yaw = Mth.wrapDegrees((double) to[0] - from[0]);
            double pitch = (double) to[1] - from[1];
            double length = Math.hypot(yaw, pitch);
            if (length <= maxStep) return to.clone();
            double scale = maxStep / length;
            return new float[]{Mth.wrapDegrees((float) (from[0] + yaw * scale)), (float) (from[1] + pitch * scale)};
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
        if (mc.player == null || !isActive()) return;
        // Keep the input yaw for the entire movement step.
        inputYaw = currentRotations[0];
        if (correctMovement == MovementCorrection.Silent || correctMovement == MovementCorrection.SilentContinuous) {
            MovementUtil.fixMovement(event, inputYaw);
        }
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
