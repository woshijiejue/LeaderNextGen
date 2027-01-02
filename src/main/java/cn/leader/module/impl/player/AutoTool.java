package cn.leader.module.impl.player;

import cn.injection.accessor.MultiPlayerGameModeAccessor;
import cn.leader.event.base.annotation.EventTarget;
import cn.leader.event.impl.UpdateEvent;
import cn.leader.event.impl.WorldEvent;
import cn.leader.module.Category;
import cn.leader.module.Module;
import cn.leader.module.impl.combat.velocity.Velocity;
import cn.leader.module.value.impl.BoolValue;
import cn.leader.module.value.impl.NumberValue;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

public final class AutoTool extends Module {

    private final BoolValue swapBack = new BoolValue("Swap Back", true);

    private final BoolValue sneakOnly = new BoolValue("Sneak Only", false);
    private final NumberValue delay = new NumberValue("Switch Delay", 0, 0, 20, 1);

    private LocalPlayer owner;
    private BlockPos mining;
    private int started;
    private int selected = -1;
    private int previousSlot = -1;

    public AutoTool() {
        super("AutoTool", Category.Player);
        setDescription("Switch to the best tool while mining");
    }

    @EventTarget
    public void onUpdate(UpdateEvent event) {
        if (Velocity.ownsActions() || getModule(BedBreaker.class).controlsTool()) return;
        if (event.isCancelled() || mc.gameMode == null || !mc.gameMode.isDestroying()
                || !(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) {
            restore();
            return;
        }
        mine(hit.getBlockPos());
    }

    // Called before vanilla samples the tool, including for a one-hit block.
    public void mine(BlockPos pos) {
        if (getModule(BedBreaker.class).controlsTool()) return;
        LocalPlayer player = mc.player;
        if (owner != player) clear();
        if (player == null || mc.level == null || mc.gameMode == null || mc.gui.screen() != null
                || player.isCreative() || player.isSpectator() || player.isUsingItem()
                || (sneakOnly.getValue() && !player.isShiftKeyDown() && !player.isCrouching())) {
            restore();
            return;
        }
        int current = player.getInventory().getSelectedSlot();
        if (selected != -1 && current != selected) clear();
        if (!pos.equals(mining)) {
            owner = player;
            mining = pos.immutable();
            started = player.tickCount;
        }
        if (player.tickCount - started < delay.getValue().intValue()) return;

        BlockState state = mc.level.getBlockState(pos);
        if (state.isAir() || state.getDestroySpeed(mc.level, pos) < 0) return;
        int best = bestSlot(state, current);
        if (best == current) return;

        if (previousSlot == -1) {
            previousSlot = current;
        }

        selected = best;
        select(best);
    }

    @EventTarget
    public void onWorld(WorldEvent event) {
        clear();
    }

    @Override
    public void onDisable() {
        restore();
    }

    private int bestSlot(BlockState state, int current) {
        float bestSpeed = Math.max(1F, mc.player.getInventory().getItem(current).getDestroySpeed(state));
        int bestSlot = current;

        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = mc.player.getInventory().getItem(slot);
            if (stack.isEmpty()) continue;

            float speed = stack.getDestroySpeed(state);
            if (speed > bestSpeed) {
                bestSpeed = speed;
                bestSlot = slot;
            }
        }

        return bestSlot;
    }

    private void select(int slot) {
        mc.player.getInventory().setSelectedSlot(slot);

        if (mc.gameMode != null) {
            ((MultiPlayerGameModeAccessor) mc.gameMode).callSyncSelectedSlot();
        }
    }

    private void restore() {
        if (previousSlot != -1 && swapBack.getValue() && owner != null && owner == mc.player
                && owner.getInventory().getSelectedSlot() == selected) {
            select(previousSlot);
        }
        clear();
    }

    private void clear() {
        owner = null;
        mining = null;
        selected = previousSlot = -1;
    }
}
