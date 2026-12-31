package cn.leader.module.impl.player;

import cn.leader.event.base.annotation.EventTarget;
import cn.leader.event.impl.UpdateEvent;
import cn.leader.module.Category;
import cn.leader.module.Module;
import cn.leader.module.value.impl.BoolValue;
import cn.leader.module.value.impl.NumberValue;
import cn.leader.util.Util;
import cn.leader.util.misc.TimerUtil;
import cn.leader.util.player.ClickSlotUtils;
import cn.leader.util.player.InventoryUtils;
import cn.leader.util.player.ItemUtils;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.FishingRodItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.StandingAndWallBlockItem;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

public final class ChestStealer extends Module {

    private final NumberValue minDelay = new NumberValue("Min Delay", 110, 0, 1000, 50);
    private final NumberValue maxDelay = new NumberValue("Max Delay", 140, 0, 1000, 50);
    private final BoolValue autoClose = new BoolValue("Auto Close", true);
    private final NumberValue closeDelay = new NumberValue("Close Delay", 100, 0, 1000, 1,
            () -> this.autoClose.getValue());
    private final BoolValue enderChest = new BoolValue("Ender Chest", false);
    private final BoolValue debug = new BoolValue("Debug", false);

    private final TimerUtil timer = new TimerUtil();
    private final Random random = new Random();

    private Screen lastScreen;
    private boolean contentsSeen;
    private int idleTicks;
    private record StalledMove(ItemStack stack, int stateId, int retryAt, int attempts) {}
    private final Map<Integer, StalledMove> stalledMoves = new HashMap<>();
    private int nextDelay;

    public ChestStealer() {
        super("ChestStealer", Category.Player);
        setDescription("Loots the content of chests");
    }

    @Override
    public void onEnable() {
        this.lastScreen = null;
        this.timer.reset();
    }

    @EventTarget
    public void onUpdate(UpdateEvent event) {
        Screen screen = mc.gui.screen();
        if (screen != this.lastScreen) {
            this.lastScreen = screen;
            this.contentsSeen = false;
            this.idleTicks = 0;
            this.stalledMoves.clear();
            this.nextDelay = randomDelay();
            if (screen instanceof AbstractContainerScreen<?> container && container.getMenu() instanceof ChestMenu) {
                this.timer.reset();
            }
            return;
        }

        if (mc.player == null || mc.level == null || mc.gameMode == null) return;
        if (screen instanceof AbstractContainerScreen<?> container
                && container.getMenu() instanceof ChestMenu menu && menu == mc.player.containerMenu) {
            handleChest(container, menu);
        }
    }

    private void handleChest(AbstractContainerScreen<?> container, ChestMenu menu) {
        String title = container.getTitle().getString();
        String chest = Component.translatable("container.chest").getString();
        String largeChest = Component.translatable("container.chestDouble").getString();
        String ender = Component.translatable("container.enderchest").getString();

        boolean target = title.equals(chest) || title.equals(largeChest) || title.equals("Chest")
                || title.equals("Large Chest") || title.equals("箱子") || title.equals("大型箱子")
                || (this.enderChest.getValue() && (title.equals(ender) || title.equals("Ender Chest") || title.equals("末影箱")));
        if (!target) return;

        boolean instant = this.minDelay.getValue() == 0.0F && this.maxDelay.getValue() == 0.0F;
        if (!menu.getCarried().isEmpty() || mc.player.isSpectator()) {
            this.idleTicks = 0;
            return;
        }
        List<Integer> slots = new ArrayList<>();
        boolean retryPending = false;
        for (int i = 0; i < menu.getRowCount() * 9; i++) {
            ItemStack stack = menu.getSlot(i).getItem();
            StalledMove stalled = this.stalledMoves.get(i);
            if (stalled != null) {
                if (menu.getStateId() != stalled.stateId() || !ItemStack.matches(stack, stalled.stack())) {
                    this.stalledMoves.remove(i);
                } else if (stalled.attempts() >= 2) {
                    continue;
                } else if (mc.player.tickCount < stalled.retryAt()) {
                    retryPending = true;
                    continue;
                }
            }
            if (stack.isEmpty()) continue;
            this.contentsSeen = true;
            if (canLoot(menu, i)) slots.add(i);
            else logSkip(menu, menu.getSlot(i).getItem());
        }
        if (slots.isEmpty()) {
            if (retryPending) return;
            // An opened menu can be empty while its first contents update is in flight.
            int settle = this.contentsSeen || menu.getStateId() != 0 ? 2 : 20;
            if (++this.idleTicks >= settle) closeChestWhenReady(instant ? 0 : this.nextDelay);
            return;
        }
        this.idleTicks = 0;
        if (!instant && !this.timer.finished(this.nextDelay)) return;
        Collections.shuffle(slots, this.random);

        for (int slotId : slots) {
            if (mc.gui.screen() != container || mc.player.containerMenu != menu || !menu.getCarried().isEmpty()) return;
            if (!canLoot(menu, slotId)) continue;
            ItemStack before = menu.getSlot(slotId).getItem().copy();
            ClickSlotUtils.shiftClick(menu.containerId, slotId);
            if (ItemStack.matches(before, menu.getSlot(slotId).getItem())) {
                StalledMove last = this.stalledMoves.get(slotId);
                this.stalledMoves.put(slotId, new StalledMove(before, menu.getStateId(),
                        mc.player.tickCount + 4, last == null ? 1 : last.attempts() + 1));
                continue;
            }
            this.stalledMoves.remove(slotId);
            this.timer.reset();
            this.nextDelay = randomDelay();
            if (!instant) return;
        }
    }

    private void closeChestWhenReady(int nextDelay) {
        if (this.autoClose.getValue() && this.timer.finished(nextDelay)
                && this.timer.finished(this.closeDelay.getValue().longValue())) {
            mc.player.closeContainer();
            this.timer.reset();
        }
    }

    private void logSkip(ChestMenu menu, ItemStack stack) {
        if (!this.debug.getValue() || stack.isEmpty()) return;
        if (!stack.is(ItemTags.SWORDS) && !stack.is(ItemTags.AXES)) return;

        Util.debug("[Chest] skip " + stack.getHoverName().getString()
                + " score=" + InventoryUtils.getWeaponScore(stack)
                + " best=" + (stack.is(ItemTags.AXES) ? InventoryUtils.getBestAxeWeaponScore()
                : InventoryUtils.getBestSwordWeaponScore())
                + " useful=" + isItemUseful(stack)
                + " bestInChest=" + isBestItemInChest(menu, stack)
                + " sharp=" + InventoryUtils.sharpnessBonus(stack));
    }

    private int randomDelay() {
        int min = Math.min(this.minDelay.getValue().intValue(), this.maxDelay.getValue().intValue());
        int max = Math.max(this.minDelay.getValue().intValue(), this.maxDelay.getValue().intValue());

        return min == max ? min : min + this.random.nextInt(max - min + 1);
    }

    public boolean isWorking() {
        return !this.timer.hasTimeElapsed(150L);
    }

    private boolean isItemUseful(ItemStack stack) {
        if (stack.isEmpty()) return false;

        if (ItemUtils.isGodItem(stack) || ItemUtils.isSharpnessAxe(stack)) return true;

        if (ItemUtils.isArmor(stack)) {
            var type = ItemUtils.getEquipmentType(stack);
            if (type == null) return false;
            return InventoryUtils.getProtection(stack) > InventoryUtils.getBestArmorScore(type);
        }

        if (stack.is(ItemTags.SWORDS)) {
            return isStrongerWeapon(stack, InventoryUtils.getBestSwordWeaponScore());
        }
        if (stack.is(ItemTags.PICKAXES)) {
            return InventoryUtils.getToolScore(stack) > bestToolScore(ItemTags.PICKAXES);
        }
        if (stack.is(ItemTags.AXES)) {
            return isStrongerWeapon(stack, InventoryUtils.getBestAxeWeaponScore());
        }
        if (stack.is(ItemTags.SHOVELS)) {
            return InventoryUtils.getToolScore(stack) > bestToolScore(ItemTags.SHOVELS);
        }
        if (stack.getItem() instanceof CrossbowItem) {
            return InventoryUtils.getCrossbowScore(stack) > InventoryUtils.getBestCrossbowScore();
        }
        if (stack.getItem() instanceof BowItem && InventoryUtils.getPunchLevel(stack) > 0) {
            return InventoryUtils.getPunchBowScore(stack) > InventoryUtils.getBestPunchBowScore();
        }
        if (stack.getItem() instanceof BowItem && InventoryUtils.getPowerLevel(stack) > 0) {
            return InventoryUtils.getPowerBowScore(stack) > InventoryUtils.getBestPowerBowScore();
        }
        if (stack.getItem() == Items.COMPASS) {
            return !InventoryUtils.has(Items.COMPASS);
        }
        if (stack.getItem() == Items.WATER_BUCKET
                && InventoryUtils.getItemCount(Items.WATER_BUCKET) >= InvManager.waterBucketKeep()) {
            return false;
        }
        if (stack.getItem() == Items.LAVA_BUCKET
                && InventoryUtils.getItemCount(Items.LAVA_BUCKET) >= InvManager.lavaBucketKeep()) {
            return false;
        }
        if (stack.getItem() instanceof BlockItem && ItemUtils.isValidBlock(stack)
                && InventoryUtils.getBlockCountInInventory() + stack.getCount() > InvManager.maxBlockSize()) {
            return false;
        }
        if (stack.getItem() == Items.ARROW
                && InventoryUtils.getItemCount(Items.ARROW) + stack.getCount() > InvManager.maxArrowSize()) {
            return false;
        }
        if (stack.getItem() instanceof FishingRodItem
                && InventoryUtils.getItemCount(Items.FISHING_ROD) >= 1) {
            return false;
        }
        if (stack.getItem() == Items.SNOWBALL || stack.getItem() == Items.EGG) {
            if (!InvManager.keepProjectiles()) return false;
            return InventoryUtils.getItemCount(Items.SNOWBALL) + InventoryUtils.getItemCount(Items.EGG)
                    + stack.getCount() <= InvManager.maxProjectileSize();
        }

        return !(stack.getItem() instanceof StandingAndWallBlockItem) && ItemUtils.isCommonItemUseful(stack);
    }

    private boolean isStrongerWeapon(ItemStack stack, float bestScore) {
        float score = InventoryUtils.getWeaponScore(stack);

        if (score <= 0F) return false;

        return bestScore <= 0F || score > bestScore + 0.01F;
    }

    private boolean isBestItemInChest(ChestMenu menu, ItemStack stack) {
        if (ItemUtils.isGodItem(stack) || ItemUtils.isSharpnessAxe(stack)) return true;

        for (int i = 0; i < menu.getRowCount() * 9; i++) {
            ItemStack other = menu.getSlot(i).getItem();
            if (other.isEmpty() || other == stack) continue;

            if (ItemUtils.isArmor(stack) && ItemUtils.isArmor(other)) {
                if (ItemUtils.getEquipmentType(stack) == ItemUtils.getEquipmentType(other)
                        && InventoryUtils.getProtection(other) > InventoryUtils.getProtection(stack)) {
                    return false;
                }
            } else if ((stack.is(ItemTags.SWORDS) && other.is(ItemTags.SWORDS))
                    || (stack.is(ItemTags.AXES) && other.is(ItemTags.AXES))) {
                if (InventoryUtils.getWeaponScore(other) > InventoryUtils.getWeaponScore(stack)) {
                    return false;
                }
            } else if (stack.is(ItemTags.PICKAXES) && other.is(ItemTags.PICKAXES)) {
                if (InventoryUtils.getToolScore(other) > InventoryUtils.getToolScore(stack)) {
                    return false;
                }
            } else if (stack.is(ItemTags.SHOVELS) && other.is(ItemTags.SHOVELS)) {
                if (InventoryUtils.getToolScore(other) > InventoryUtils.getToolScore(stack)) {
                    return false;
                }
            }
        }

        return true;
    }

    private boolean canLoot(ChestMenu menu, int slotId) {
        var source = menu.getSlot(slotId);
        ItemStack stack = source.getItem();
        if (stack.isEmpty() || !source.mayPickup(mc.player) || !isItemUseful(stack)
                || !isBestItemInChest(menu, stack)) return false;
        for (int i = menu.getRowCount() * 9; i < menu.slots.size(); i++) {
            var slot = menu.getSlot(i);
            if (!slot.mayPlace(stack)) continue;
            ItemStack current = slot.getItem();
            if (current.isEmpty() || (ItemStack.isSameItemSameComponents(stack, current)
                    && current.getCount() < slot.getMaxStackSize(stack))) return true;
        }
        return false;
    }

    private static float bestToolScore(net.minecraft.tags.TagKey<net.minecraft.world.item.Item> tag) {
        return InventoryUtils.getAllItems().stream()
                .filter(stack -> !stack.isEmpty() && stack.is(tag) && ItemUtils.isValidItem(stack))
                .map(InventoryUtils::getToolScore)
                .max(Float::compareTo)
                .orElse(0.0F);
    }
}
