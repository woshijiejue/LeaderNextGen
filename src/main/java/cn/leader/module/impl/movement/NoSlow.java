package cn.leader.module.impl.movement;

import cn.leader.event.base.annotation.EventTarget;
import cn.leader.event.impl.MotionEvent;
import cn.leader.event.impl.PacketEvent;
import cn.leader.event.impl.SlowEvent;
import cn.leader.event.impl.UpdateEvent;
import cn.leader.module.Category;
import cn.leader.module.Module;
import cn.leader.module.impl.combat.KillAura;
import cn.leader.module.value.impl.BoolValue;
import cn.leader.module.value.impl.ModeValue;
import cn.leader.module.value.impl.NumberValue;
import cn.leader.util.network.ActionWindow;
import cn.leader.util.network.BlinkUtils;
import cn.leader.util.network.PacketUtil;
import cn.leader.util.player.EntityUtil;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.handshake.ClientIntentionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.ping.ServerboundPingRequestPacket;
import net.minecraft.network.protocol.status.ServerboundStatusRequestPacket;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemUseAnimation;

import static cn.leader.util.network.BlinkUtils.*;

public class NoSlow extends Module {
    public NoSlow(){super("NoSlow", Category.Movement);}
    private final ModeValue swordMode = new ModeValue("Sword Mode", "Prediction", "Vanilla", "Prediction", "Grim");
    private final NumberValue grimMultiplier = new NumberValue("Grim Multiplier", 0.25F, 0.2F, 0.5F, 0.01F,
            () -> swordMode.is("Grim"));
    private final BoolValue swordSprint = new BoolValue("Sword Sprint",true);
    public static boolean unblockState = false;
    public static boolean interactingBlockThisTick = false;
    public static boolean serverBlocking = false;
    public static boolean shouldSetState = false;
    public static boolean noSlowBlinked = false;
    public static boolean slowByWaitingServer = false;
    @EventTarget
    public void onMotion(MotionEvent event) {
        if (mc.player == null || mc.getConnection() == null) return;
        KillAura aura = getModule(KillAura.class);
        if (aura != null && aura.ownsFullAutoBlock()) {
            yieldForAutoBlock();
            return;
        }
        if (swordMode.is("Prediction")) {
           handlePrediction(event);
        }
    }
    private void handlePrediction(MotionEvent event) {
        boolean holdingSword = !mc.player.getMainHandItem().isEmpty()
                && mc.player.getMainHandItem().is(net.minecraft.tags.ItemTags.SWORDS);
        boolean wantBlock = holdingSword && mc.options.keyUse.isDown();

        if (interactingBlockThisTick) return;

        if (wantBlock) {
            if (unblockState) {
                if (event.isPost()) {
                    ActionWindow.tryUse();
                    EntityUtil.doItemUseWithoutBlock();
                    serverBlocking = true;
                    BlinkUtils.stopBlink();
                    noSlowBlinked = false;
                    unblockState = false;
                }
            } else {
                if (event.isPre()) {
                    if (!ActionWindow.tryUse()) return;
                    BlinkUtils.startBlink();
                    noSlowBlinked = true;
                    PacketUtil.sendPacket(
                            new ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM,
                                    BlockPos.ZERO, Direction.DOWN));
                    serverBlocking = false;
                    shouldSetState = true;
                    unblockState = true;
                }
                if (event.isPost()) {
                    if (shouldSetState) {
                        shouldSetState = false;
                    }
                }
            }
        } else {
            if (noSlowBlinked) {
                BlinkUtils.stopBlink();
                noSlowBlinked = false;
            }
            if (serverBlocking) {
                if (ActionWindow.tryUse()) {
                    PacketUtil.sendPacket(
                            new ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM,
                                    BlockPos.ZERO, Direction.DOWN));
                    serverBlocking = false;
                }
            }
            unblockState = false;
            shouldSetState = false;
        }
    }
    @EventTarget
    public void onUpdate(UpdateEvent event) {
        setSuffix(swordMode.getValue());
        if (swordMode.is("Grim")) updateGrimMode();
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
        if (!isBlocking() || (!swordMode.is("Grim") && !mc.player.getMainHandItem().is(ItemTags.SWORDS))) return;
        float multiplier = swordMode.is("Grim") ? grimMultiplier.getValue() : 1F;
        event.setForward(multiplier);
        event.setSideways(multiplier);
    }

    public boolean allowsSwordSprint() {
        return isEnabled() && swordSprint.getValue() && isBlocking() && mc.player.getMainHandItem().is(ItemTags.SWORDS);
    }

    private boolean isBlocking() {
        return mc.player != null && mc.player.isUsingItem() && mc.player.getUseItem().getUseAnimation() == ItemUseAnimation.BLOCK;
    }

    public boolean yieldForAutoBlock() {
        if (noSlowBlinked) {
            BlinkUtils.stopBlink();
            noSlowBlinked = false;
        }
        if (serverBlocking && mc.player != null && mc.getConnection() != null) {
            if (!ActionWindow.tryUse()) return false;
            PacketUtil.sendPacket(new ServerboundPlayerActionPacket(
                    ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM, BlockPos.ZERO, Direction.DOWN));
            if (mc.player.isUsingItem()) mc.player.stopUsingItem();
        }
        serverBlocking = false;
        unblockState = false;
        shouldSetState = false;
        slowByWaitingServer = false;
        return true;
    }
}
