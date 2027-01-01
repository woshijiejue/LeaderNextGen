package cn.injection;

import cn.injection.accessor.PredictionStateAccessor;
import cn.leader.module.impl.movement.AntiVoid;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.multiplayer.prediction.BlockStatePredictionHandler;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BlockStatePredictionHandler.class)
public abstract class MixinBlockPrediction {
    @Shadow @Final private Long2ObjectOpenHashMap<Object> serverVerifiedStates;

    @Inject(method = "retainKnownServerState", at = @At("HEAD"))
    private void leader$rememberPrediction(BlockPos pos, BlockState previous, LocalPlayer player, CallbackInfo ci) {
        if (!AntiVoid.predicting(player)) return;
        long key = pos.asLong();
        var old = (PredictionStateAccessor) serverVerifiedStates.get(key);
        int sequence = old == null ? 0 : old.leader$sequence();
        AntiVoid.rememberBlock(pos.immutable(), previous, () -> {
            if (old == null) serverVerifiedStates.remove(key);
            else old.leader$sequence(sequence);
        });
    }
}
