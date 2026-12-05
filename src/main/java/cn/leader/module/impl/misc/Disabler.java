package cn.leader.module.impl.misc;

import cn.leader.event.base.annotation.EventTarget;
import cn.leader.event.impl.PacketEvent;
import cn.leader.event.impl.UpdateEvent;
import cn.leader.event.impl.WorldEvent;
import cn.leader.module.Category;
import cn.leader.module.Module;
import cn.leader.module.value.impl.BoolValue;
import cn.leader.module.value.impl.ModeValue;
import cn.leader.util.network.PacketUtil;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

public class Disabler extends Module {

    private final ModeValue mode = new ModeValue("Mode", "Prediction", "Prediction");
    private final BoolValue inventory = new BoolValue("Inventory", false, () -> this.mode.is("Prediction"));

    private final List<Packet<?>> pending = new ArrayList<>();

    public Disabler() {
        super("Disabler", Category.Misc);
        setDescription("Hides the inventory session: clicks are held until the screen closes");
    }

    @Override
    public void onEnable() {
        this.pending.clear();
    }

    @Override
    public void onDisable() {
        flush();
    }

    @EventTarget
    public void onPacket(PacketEvent event) {
        if (event.getType() != PacketEvent.Type.Send) return;
        if (!this.inventory.getValue()) return;
        if (mc.player == null) return;

        Packet<?> packet = event.getPacket();

        if (packet instanceof ServerboundContainerClosePacket) {
            flush();
            return;
        }

        if (packet instanceof ServerboundClientCommandPacket command) {
            if (command.getAction() == ServerboundClientCommandPacket.Action.PERFORM_RESPAWN) {
                flush();
            }
            return;
        }

        if (!inContainer()) return;
        if (hasCompass()) return;

        if (packet instanceof ServerboundContainerClickPacket click) {
            if (click.containerId() != mc.player.inventoryMenu.containerId) return;

            event.setCancelled(true);
            this.pending.add(click);
        }
    }

    @EventTarget
    public void onUpdate(UpdateEvent event) {
        if (mc.player == null) {
            this.pending.clear();
            return;
        }

        if (this.pending.isEmpty()) return;
        if (this.inventory.getValue() && inContainer()) return;

        flush();
    }

    @EventTarget
    public void onWorld(WorldEvent event) {
        this.pending.clear();
    }

    private void flush() {
        if (this.pending.isEmpty()) return;

        List<Packet<?>> packets = new ArrayList<>(this.pending);
        this.pending.clear();

        for (Packet<?> packet : packets) {
            PacketUtil.sendPacketNoEvent(packet);
        }
    }

    private boolean inContainer() {
        if (mc.gui == null) return false;

        Screen screen = mc.gui.screen();
        return screen instanceof AbstractContainerScreen<?>;
    }

    private boolean hasCompass() {
        for (int slot = 0; slot < 9; slot++) {
            if (mc.player.getInventory().getItem(slot).is(Items.COMPASS)) {
                return true;
            }
        }

        return false;
    }
}
