package cn.injection.accessor;

import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.client.multiplayer.prediction.PredictiveAction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(MultiPlayerGameMode.class)
public interface MultiPlayerGameModeAccessor {

    @Invoker("ensureHasSentCarriedItem")
    void callSyncSelectedSlot();

    @Invoker("startPrediction")
    void callSendSequencedPacket(ClientLevel level, PredictiveAction action);

    @Accessor("destroyDelay")
    void setBlockBreakingCooldown(int blockBreakingCooldown);

    @Accessor("carriedIndex")
    int leader$carriedIndex();

    @Accessor("carriedIndex")
    void leader$carriedIndex(int slot);

    @Accessor("destroyBlockPos")
    BlockPos leader$destroyPosition();

    @Accessor("destroyBlockPos")
    void leader$destroyPosition(BlockPos position);

    @Accessor("destroyingItem")
    ItemStack leader$destroyItem();

    @Accessor("destroyingItem")
    void leader$destroyItem(ItemStack item);

    @Accessor("destroyProgress")
    float leader$destroyProgress();

    @Accessor("destroyProgress")
    void leader$destroyProgress(float progress);

    @Accessor("destroyTicks")
    float leader$destroyTicks();

    @Accessor("destroyTicks")
    void leader$destroyTicks(float ticks);

    @Accessor("destroyDelay")
    int leader$destroyDelay();

    @Accessor("isDestroying")
    void leader$destroying(boolean destroying);
}
