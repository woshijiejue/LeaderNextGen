package cn.injection.accessor;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets = "net.minecraft.client.multiplayer.prediction.BlockStatePredictionHandler$ServerVerifiedState")
public interface PredictionStateAccessor {
    @Accessor("sequence")
    int leader$sequence();

    @Accessor("sequence")
    void leader$sequence(int sequence);
}
