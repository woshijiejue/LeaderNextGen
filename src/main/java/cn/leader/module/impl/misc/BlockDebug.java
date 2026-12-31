package cn.leader.module.impl.misc;

import cn.leader.event.base.annotation.EventTarget;
import cn.leader.event.impl.TickEvent;
import cn.leader.event.impl.WorldEvent;
import cn.leader.module.Category;
import cn.leader.module.Module;
import cn.leader.module.impl.combat.KillAura;
import cn.leader.module.impl.movement.NoSlow;
import cn.leader.util.Util;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemUseAnimation;

import java.lang.ref.WeakReference;

/** Local guard transitions, including packet-only guards. Never infer use from the key or a queued write. */
public final class BlockDebug extends Module {
    private static BlockDebug active;
    private WeakReference<LocalPlayer> player = new WeakReference<>(null);
    private boolean blocking;

    public BlockDebug() {
        super("BlockDebug", Category.Misc);
        setDescription("Show local block and release ticks for manual use, NoSlow and AutoBlock");
    }

    @Override
    public void onEnable() {
        active = this;
        sample();
    }

    @Override
    public void onDisable() {
        active = null;
        reset();
    }

    @EventTarget
    public void onWorld(WorldEvent event) {
        reset();
    }

    private void reset() {
        player.clear();
        blocking = false;
    }

    @EventTarget
    public void onTick(TickEvent event) {
        // Also catch slot swaps, death and loss of the held item.
        sample();
    }

    public static void sample() {
        if (active != null && mc.isSameThread()) active.observe(mc.player);
    }

    private void observe(LocalPlayer local) {
        if (local == null || mc.level == null || local.level() != mc.level) {
            reset();
            return;
        }
        if (!player.refersTo(local)) {
            player = new WeakReference<>(local);
            blocking = false;
        }
        boolean nativeBlock = local.isUsingItem() && local.getUseItem().getUseAnimation() == ItemUseAnimation.BLOCK;
        boolean now = local.isAlive() && (nativeBlock || NoSlow.serverBlocking || getModule(KillAura.class).holdingGuard());
        if (blocking == now) return;
        blocking = now;
        Util.debug("§6", now ? "开始格挡" : "结束格挡");
    }
}
