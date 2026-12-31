package cn.leader.module.impl.movement;

import cn.leader.event.base.annotation.EventTarget;
import cn.leader.event.impl.MotionEvent;
import cn.leader.event.impl.SlowEvent;
import cn.leader.event.impl.UpdateEvent;
import cn.leader.event.impl.WorldEvent;
import cn.leader.module.Category;
import cn.leader.module.Module;
import cn.leader.module.impl.misc.BlockDebug;
import cn.leader.module.impl.combat.KillAura;
import cn.leader.module.impl.combat.AmunixVelocity;
import cn.leader.module.value.impl.BoolValue;
import cn.leader.module.value.impl.ModeValue;
import cn.leader.module.value.impl.NumberValue;
import cn.leader.util.network.ActionWindow;
import cn.leader.util.network.BlinkUtils;
import cn.leader.util.network.GuardBlink;
import cn.leader.util.network.PacketUtil;
import cn.leader.util.player.EntityUtil;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.ItemTags;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemUseAnimation;
import net.minecraft.world.phys.HitResult;

public class NoSlow extends Module {
    public NoSlow(){super("NoSlow", Category.Movement);}
    private final ModeValue swordMode = new ModeValue("Sword Mode", "Prediction", "Vanilla", "Prediction", "Grim", "Adaptive", "Blink");
    private final GuardBlink manualBuffer = new GuardBlink();
    private final BoolValue blinkRecovery = new BoolValue("Blink Recovery", false, () -> swordMode.is("Blink"));
    private final NumberValue moveTicks = new NumberValue("Move Ticks", 3, 2, 8, 1, () -> swordMode.is("Adaptive"));
    private final NumberValue grimMultiplier = new NumberValue("Grim Multiplier", 0.25F, 0.2F, 0.5F, 0.01F,
            () -> swordMode.is("Grim"));
    private final BoolValue swordSprint = new BoolValue("Sword Sprint",true);
    public static boolean unblockState = false;
    public static boolean interactingBlockThisTick = false;
    public static boolean serverBlocking = false;
    public static boolean shouldSetState = false;
    public static boolean noSlowBlinked = false;
    public static boolean slowByWaitingServer = false;
    private LocalPlayer manualPlayer;
    private int manualSlot;
    private int manualResume;

    @Override
    public void onDisable() {
        stopManualGuard();
        stopPredictionCycle();
    }

    @EventTarget
    public void onWorld(WorldEvent event) {
        manualPlayer = null;
        manualBuffer.discard();
        serverBlocking = false;
        if (noSlowBlinked) BlinkUtils.discardBlink(BlinkUtils.class);
        noSlowBlinked = false;
    }
    @EventTarget
    public void onMotion(MotionEvent event) {
        if (mc.player == null || mc.getConnection() == null) return;
        KillAura aura = getModule(KillAura.class);
        if (aura != null && aura.ownsFullAutoBlock()) {
            yieldForAutoBlock();
            return;
        }
        if (swordMode.is("Prediction")) {
            if (event.isPost() && noSlowBlinked) {
                BlinkUtils.stopBlink();
                noSlowBlinked = false;
            }
        }
    }

    private void updatePredictionCycle() {
        boolean holdingSword = !mc.player.getMainHandItem().isEmpty()
                && mc.player.getMainHandItem().is(net.minecraft.tags.ItemTags.SWORDS);
        boolean wantBlock = holdingSword && mc.options.keyUse.isDown();

        if (interactingBlockThisTick || !wantBlock) {
            stopPredictionCycle();
            return;
        }

        if (BlinkUtils.blinking()) return;

        if (serverBlocking) {
            // Release before this tick's movement packet. Grim then predicts the
            // unblocked tick as un-slowed and the client may move at full speed.
            PacketUtil.sendPacket(new ServerboundPlayerActionPacket(
                    ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM, BlockPos.ZERO, Direction.DOWN));
            if (mc.player.isUsingItem()) mc.player.stopUsingItem();
            setServerBlocking(false);
        } else if (ActionWindow.tryUse()) {
            // The startup/use tick is deliberately vanilla-slowed. Send USE before
            // movement, then Blink only that movement packet until Motion POST.
            EntityUtil.doItemUseWithoutBlock();
            setServerBlocking(true);
            if (BlinkUtils.startBlink()) noSlowBlinked = true;
        }
    }

    private static void setServerBlocking(boolean blocking) {
        if (serverBlocking == blocking) return;
        serverBlocking = blocking;
        BlockDebug.sample();
    }

    private void stopPredictionCycle() {
        if (serverBlocking && mc.player != null && mc.getConnection() != null) {
            if (!mc.player.isUsingItem() || isBlocking()) {
                PacketUtil.sendPacket(new ServerboundPlayerActionPacket(
                        ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM, BlockPos.ZERO, Direction.DOWN));
                if (mc.player.isUsingItem()) mc.player.stopUsingItem();
            }
        }
        setServerBlocking(false);
        if (noSlowBlinked) BlinkUtils.stopBlink();
        noSlowBlinked = false;
        unblockState = false;
        shouldSetState = false;
        slowByWaitingServer = false;
    }
    @EventTarget
    public void onUpdate(UpdateEvent event) {
        if (AmunixVelocity.ownsActions()) return;
        setSuffix(swordMode.getValue());
        if (mobileMode()) {
            stopPredictionCycle();
            updateManualGuard(event);
            return;
        }
        stopManualGuard();
        if (swordMode.is("Grim")) {
            stopPredictionCycle();
            updateGrimMode();
        } else if (swordMode.is("Prediction")) {
            KillAura aura = getModule(KillAura.class);
            if (aura != null && aura.ownsFullAutoBlock()) {
                stopPredictionCycle();
            } else {
                updatePredictionCycle();
            }
        } else {
            stopPredictionCycle();
        }
    }

    private boolean mobileMode() {
        return isEnabled() && (swordMode.is("Adaptive") || swordMode.is("Blink"));
    }

    private boolean manualSword() {
        return mobileMode() && mc.player != null && mc.level != null
                && mc.gameMode != null && mc.getConnection() != null && mc.gui.screen() == null
                && mc.player.isAlive() && !mc.player.isPassenger() && !mc.player.isSpectator()
                && mc.options.keyUse.isDown() && !mc.gameMode.isDestroying() && !BlinkUtils.blinking()
                && !getModule(KillAura.class).ownsFullAutoBlock()
                && mc.player.getMainHandItem().is(ItemTags.SWORDS)
                && mc.player.getMainHandItem().getUseAnimation() == ItemUseAnimation.BLOCK;
    }

    public boolean needsGuardTurn() {
        if (!isEnabled() || mc.player == null) return false;
        if (manualBuffer.active() || serverBlocking || noSlowBlinked) return true;
        if (mc.gameMode == null || mc.gui.screen() != null || getModule(KillAura.class).ownsFullAutoBlock()
                || !mc.player.getMainHandItem().is(ItemTags.SWORDS)) return false;
        if (isBlocking()) return true;
        if (mobileMode()) return manualSword();
        return !swordMode.is("Vanilla") && mc.options.keyUse.isDown()
                && !interactingBlockThisTick && !mc.gameMode.isDestroying();
    }

    public boolean waitingForSwordUse() {
        return manualPlayer != null && manualPlayer == mc.player && manualSword()
                && manualSlot == mc.player.getInventory().getSelectedSlot()
                && (manualBuffer.active() || mc.player.tickCount < manualResume) && mobileGuardGap() > 0
                && (mc.hitResult == null || mc.hitResult.getType() == HitResult.Type.MISS);
    }

    private void stopManualGuard() {
        manualPlayer = null;
        manualBuffer.flush();
    }

    private void updateManualGuard(UpdateEvent event) {
        int gap = mobileGuardGap();
        if (event.isCancelled() || !manualSword() || gap == 0 || (blinkGuard() && (interactingBlockThisTick
                || mc.hitResult != null && mc.hitResult.getType() != HitResult.Type.MISS))) {
            stopManualGuard();
            return;
        }
        LocalPlayer player = mc.player;
        int slot = player.getInventory().getSelectedSlot();
        if (player != manualPlayer || slot != manualSlot) {
            manualBuffer.flush();
            manualPlayer = player;
            manualSlot = slot;
            manualResume = player.tickCount;
        }
        if (manualBuffer.active()) {
            // While waitingForSwordUse owns this input, a native block is an echo
            // of the previous use. Never send a second release for the same use.
            if (isBlocking() && player.getUsedItemHand() == InteractionHand.MAIN_HAND) player.stopUsingItem();
            if (blinkGuard() && player.tickCount < manualResume && !player.isUsingItem()) return;
            try {
                if (blinkGuard() && !player.isUsingItem() && !ActionWindow.releasedThisWindow()
                        && !player.getCooldowns().isOnCooldown(player.getMainHandItem()) && ActionWindow.tryUse()) {
                    mc.gameMode.useItem(player, InteractionHand.MAIN_HAND);
                }
            } finally {
                manualBuffer.flush();
            }
            return;
        }
        // Let vanilla start the use and handle any world interactions.
        if (!isBlocking() || player.getUsedItemHand() != InteractionHand.MAIN_HAND) {
            manualResume = Math.max(manualResume, player.tickCount);
            return;
        }
        if (player.getTicksUsingItem() < 1 || ActionWindow.attackedThisWindow()
                || ActionWindow.releasedThisWindow() || !ActionWindow.tryUse()) return;
        if (blinkGuard() && !manualBuffer.begin(player.connection.getConnection())) return;
        mc.gameMode.releaseUsingItem(player);
        manualResume = player.tickCount + gap;
    }

    private void updateGrimMode() {
        if (mc.player == null || mc.level == null || mc.gameMode == null
                || mc.getConnection() == null || mc.options == null) {
            return;
        }

        KillAura aura = getModule(KillAura.class);
        if (aura != null && aura.ownsFullAutoBlock()) {
            return;
        }

        boolean holdingSword = !mc.player.getMainHandItem().isEmpty()
                && mc.player.getMainHandItem().is(net.minecraft.tags.ItemTags.SWORDS);
        var mainHand = mc.player.getMainHandItem();
        var offHand = mc.player.getOffhandItem();
        boolean mainBlockCapable = mainHand.getUseAnimation() == net.minecraft.world.item.ItemUseAnimation.BLOCK
                && mainHand.isItemEnabled(mc.level.enabledFeatures())
                && !mc.player.getCooldowns().isOnCooldown(mainHand);
        boolean offBlockCapable = offHand.getUseAnimation() == net.minecraft.world.item.ItemUseAnimation.BLOCK
                && offHand.isItemEnabled(mc.level.enabledFeatures())
                && !mc.player.getCooldowns().isOnCooldown(offHand);
        boolean blockCapable = mainBlockCapable || offBlockCapable;
        if (!holdingSword || !blockCapable || !mc.options.keyUse.isDown() || mc.player.isUsingItem()
                || interactingBlockThisTick || mc.gameMode.isDestroying() || !ActionWindow.tryUse()) return;

        EntityUtil.doItemUseWithoutBlock();
    }
    @EventTarget
    public void onSlow(SlowEvent event) {
        if (AmunixVelocity.ownsActions()) return;
        if (mc.player == null || !mc.player.getMainHandItem().is(ItemTags.SWORDS)) return;
        KillAura aura = getModule(KillAura.class);
        if (aura != null && aura.ownsFullAutoBlock()) return;
        if (swordMode.is("Prediction")) {
            event.setForward(serverBlocking ? 0.2F : 1F);
            event.setSideways(serverBlocking ? 0.2F : 1F);
            return;
        }
        if (!isBlocking() || !swordMode.is("Grim")) return;
        float multiplier = grimMultiplier.getValue();
        event.setForward(multiplier);
        event.setSideways(multiplier);
    }

    public boolean blinkGuard() {
        return isEnabled() && swordMode.is("Blink");
    }

    public boolean blinkRecovery() {
        return blinkGuard() && blinkRecovery.getValue();
    }

    /** A real interval without sword use. KillAura owns all transitions during Auto Block. */
    public int mobileGuardGap() {
        if (!mobileMode() || mc.player == null || mc.options == null) return 0;
        boolean moving = mc.options.keyUp.isDown() != mc.options.keyDown.isDown()
                || mc.options.keyLeft.isDown() != mc.options.keyRight.isDown()
                || mc.player.input.getMoveVector().lengthSquared() > 0F;
        if (!moving) return 0;
        return blinkGuard() ? GuardBlink.MAX_TICKS : moveTicks.getValue().intValue();
    }

    public boolean allowsSwordSprint() {
        return isEnabled() && swordSprint.getValue() && isBlocking() && mc.player.getMainHandItem().is(ItemTags.SWORDS);
    }

    private boolean isBlocking() {
        return mc.player != null && mc.player.isUsingItem() && mc.player.getUseItem().getUseAnimation() == ItemUseAnimation.BLOCK;
    }

    public boolean yieldForAutoBlock() {
        stopManualGuard();
        stopPredictionCycle();
        return true;
    }
}
