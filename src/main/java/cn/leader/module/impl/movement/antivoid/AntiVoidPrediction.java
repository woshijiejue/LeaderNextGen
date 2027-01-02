package cn.leader.module.impl.movement.antivoid;

import cn.injection.accessor.LivingEntityAccessor;
import cn.injection.accessor.MultiPlayerGameModeAccessor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

// Inbound changes are replayed only after this snapshot is committed or restored.
public final class AntiVoidPrediction {
    private record BlockChange(BlockState state, Runnable restoreSequence) {}

    private final Map<BlockPos, BlockChange> blocks = new HashMap<>();
    private final AbstractContainerMenu menu;
    private final ItemStack cursor;
    private final List<ItemStack> slots;
    private final ItemStack[] inventory;
    private final MultiPlayerGameModeAccessor mode;
    private final BlockPos target;
    private final ItemStack tool;
    private final float progress;
    private final float ticks;
    private final int delay;
    private final boolean mining;
    private final int carried;
    private final int attackTicks;

    public AntiVoidPrediction(LocalPlayer player, MultiPlayerGameMode gameMode) {
        menu = player.containerMenu;
        cursor = menu.getCarried().copy();
        var items = player.getInventory();
        inventory = new ItemStack[items.getContainerSize()];
        for (int i = 0; i < inventory.length; i++) inventory[i] = items.getItem(i).copy();
        slots = menu.slots.stream().map(slot -> slot.container == items ? ItemStack.EMPTY : slot.getItem().copy()).toList();
        mode = (MultiPlayerGameModeAccessor) gameMode;
        target = mode.leader$destroyPosition();
        ItemStack destroying = mode.leader$destroyItem();
        tool = destroying == null ? ItemStack.EMPTY : destroying.copy();
        progress = mode.leader$destroyProgress();
        ticks = mode.leader$destroyTicks();
        delay = mode.leader$destroyDelay();
        mining = gameMode.isDestroying();
        carried = mode.leader$carriedIndex();
        attackTicks = ((LivingEntityAccessor) player).leader$attackTicks();
    }

    public void remember(BlockPos pos, BlockState previous, Runnable restoreSequence) {
        blocks.putIfAbsent(pos, new BlockChange(previous, restoreSequence));
    }

    public void restore(ClientLevel level, LocalPlayer player, int elapsed) {
        blocks.forEach((pos, change) -> {
            change.restoreSequence().run();
            level.syncBlockState(pos, change.state(), null);
        });
        var items = player.getInventory();
        for (int i = 0; i < inventory.length; i++) {
            if (!ItemStack.matches(inventory[i], items.getItem(i))) items.setItem(i, inventory[i]);
        }
        if (menu == player.containerMenu) {
            if (!ItemStack.matches(cursor, menu.getCarried())) menu.setCarried(cursor);
            for (int i = 0; i < slots.size(); i++) {
                var slot = menu.slots.get(i);
                if (slot.container != items && !ItemStack.matches(slots.get(i), slot.getItem())) slot.set(slots.get(i));
            }
        }
        BlockPos current = mode.leader$destroyPosition();
        if (current != null) level.destroyBlockProgress(player.getId(), current, -1);
        mode.leader$destroyPosition(target);
        mode.leader$destroyItem(tool);
        mode.leader$destroyProgress(progress);
        mode.leader$destroyTicks(ticks);
        mode.setBlockBreakingCooldown(delay);
        mode.leader$destroying(mining);
        if (mining && target != null) {
            level.destroyBlockProgress(player.getId(), target, progress > 0 ? (int) (progress * 10) : -1);
        }
        mode.leader$carriedIndex(carried);
        ((LivingEntityAccessor) player).leader$attackTicks(attackTicks + elapsed);
    }

    public void syncSlot(LocalPlayer player) {
        mode.callSyncSelectedSlot();
        if (mode.leader$carriedIndex() != carried) {
            player.resetAttackStrengthTicker();
            player.stopUsingItem();
        }
    }
}
