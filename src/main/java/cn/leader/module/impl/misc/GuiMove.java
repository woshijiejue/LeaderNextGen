package cn.leader.module.impl.misc;

import cn.leader.event.base.annotation.EventPriority;
import cn.leader.event.base.annotation.EventTarget;
import cn.leader.event.impl.MoveInputEvent;
import cn.leader.event.impl.PacketEvent;
import cn.leader.event.impl.TickEvent;
import cn.leader.event.impl.UpdateEvent;
import cn.leader.event.impl.WorldEvent;
import cn.leader.module.Category;
import cn.leader.module.Module;
import cn.leader.module.value.impl.BoolValue;
import cn.leader.module.value.impl.ModeValue;
import cn.leader.ui.clickgui.ClickGUIScreen;
import cn.leader.util.network.PacketUtil;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket.Action;
import net.minecraft.world.inventory.AbstractContainerMenu;

import java.util.ArrayDeque;

public final class GuiMove extends Module {
    private final ModeValue mode = new ModeValue("Mode", "Vanilla", "Vanilla", "prediction");
    private final BoolValue overrideSneak = new BoolValue("Override Sneak", true);
    private final BoolValue screenCheck = new BoolValue("Screen Check", true, () -> mode.is("Vanilla"));
    private final BoolValue allowChest = new BoolValue("Allow Chest", true,
            () -> mode.is("Vanilla") && screenCheck.getValue());
    private final BoolValue allowInventory = new BoolValue("Allow Inventory", true,
            () -> mode.is("prediction") || screenCheck.getValue());
    private final BoolValue allowClickGui = new BoolValue("Allow ClickGUI", true);

    private final ArrayDeque<ServerboundContainerClickPacket> queuedClicks = new ArrayDeque<>();
    private boolean suppressingSprint;
    private boolean restoringKeys;

    public GuiMove() {
        super("GuiMove", Category.Misc);
        setDescription("Move while inventory and other screens are open");
        mode.onChange(() -> {
            if (isEnabled()) finishInteraction();
        });
    }

    @Override
    public String getSuffix() {
        return mode.getValue();
    }

    public boolean keepKeyStates(Screen screen) {
        if (!isEnabled() || mc.player == null || screen == null || screen instanceof ClickGUIScreen) return false;
        if (mode.is("Vanilla") && !screenCheck.getValue()) return true;
        if (screen instanceof InventoryScreen) return allowInventory.getValue();
        return mode.is("Vanilla") && allowChest.getValue() && screen instanceof AbstractContainerScreen<?>;
    }

    @EventTarget
    public void onTick(TickEvent event) {
        Screen screen = mc.gui.screen();
        if (suppressingSprint && !inInventory()) finishInteraction();

        // Refresh before KeyboardInput samples the keys, including the first tick after opening.
        if (screen instanceof ClickGUIScreen ? allowClickGui.getValue() : keepKeyStates(screen)) {
            KeyMapping.setAll();
            if (overrideSneak.getValue()) mc.options.keyShift.setDown(false);
            restoringKeys = true;
        } else {
            releaseKeys();
        }
    }

    @EventTarget
    public void onUpdate(UpdateEvent event) {
        if (mode.is("prediction") && inInventory() && !mc.player.isUsingItem()
                && !hasPendingInteraction() && mc.player.tickCount % 4 == 1) {
            PacketUtil.sendPacketNoEvent(new ServerboundContainerClosePacket(mc.player.inventoryMenu.containerId));
        }
    }

    @EventTarget
    @EventPriority(Integer.MAX_VALUE)
    public void onMoveInput(MoveInputEvent event) {
        if (!mode.is("prediction")) return;
        if (inInventory() && hasPendingInteraction()) {
            if (!suppressingSprint) {
                suppressingSprint = true;
                stopSprinting();
            }
            event.setSprint(false);
            mc.player.setSprinting(false);
        } else if (queuedClicks.isEmpty()) {
            suppressingSprint = false;
        }
    }

    @EventTarget
    public void onPacket(PacketEvent event) {
        if (!mode.is("prediction") || event.getType() != PacketEvent.Type.Send || mc.player == null) return;
        int inventoryId = mc.player.inventoryMenu.containerId;
        if (suppressingSprint && event.getPacket() instanceof ServerboundPlayerCommandPacket command
                && command.getAction() == Action.START_SPRINTING) {
            event.setCancelled();
            mc.player.setSprinting(false);
        } else if (event.getPacket() instanceof ServerboundContainerClosePacket close
                && close.getContainerId() == inventoryId) {
            if (inInventory() && suppressingSprint) event.setCancelled();
            else finishInteraction();
        } else if (event.getPacket() instanceof ServerboundContainerClickPacket click
                && click.containerId() == inventoryId) {
            switch (click.containerInput()) {
                case QUICK_CRAFT -> handleDrag(event, click);
                case QUICK_MOVE, SWAP, THROW -> {
                    if (!suppressingSprint) PacketUtil.sendPacket(new ServerboundContainerClosePacket(inventoryId));
                }
            }
        }
    }

    private void handleDrag(PacketEvent event, ServerboundContainerClickPacket click) {
        int header = AbstractContainerMenu.getQuickcraftHeader(click.buttonNum());
        if (!suppressingSprint && !(header == 0 && inInventory())) return;
        if (header == 0) {
            queuedClicks.clear();
            suppressingSprint = true;
            stopSprinting();
        }
        event.setCancelled();
        queuedClicks.addLast(click);
        if (header == 2) {
            flushQueuedClicks();
            suppressingSprint = hasPendingInteraction();
        }
    }

    private boolean inInventory() {
        return allowInventory.getValue() && mc.gui.screen() instanceof InventoryScreen;
    }

    private boolean hasPendingInteraction() {
        return !queuedClicks.isEmpty() || !mc.player.containerMenu.getCarried().isEmpty();
    }

    private void stopSprinting() {
        mc.player.setSprinting(false);
        PacketUtil.sendPacketNoEvent(new ServerboundPlayerCommandPacket(mc.player, Action.STOP_SPRINTING));
    }

    private void flushQueuedClicks() {
        if (queuedClicks.isEmpty()) return;
        if (mc.player != null && mc.player.connection == mc.getConnection() && mc.player.connection.isAcceptingMessages()) {
            stopSprinting();
            while (!queuedClicks.isEmpty()) PacketUtil.sendPacketNoEvent(queuedClicks.removeFirst());
        } else {
            queuedClicks.clear();
        }
    }

    private void finishInteraction() {
        flushQueuedClicks();
        suppressingSprint = false;
    }

    private void releaseKeys() {
        if (restoringKeys && mc.gui.screen() != null) KeyMapping.releaseAll();
        restoringKeys = false;
    }

    @Override
    public void onDisable() {
        finishInteraction();
        releaseKeys();
    }

    @EventTarget
    public void onWorld(WorldEvent event) {
        queuedClicks.clear();
        suppressingSprint = false;
        restoringKeys = false;
    }
}
