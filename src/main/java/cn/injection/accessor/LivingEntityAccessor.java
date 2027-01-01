package cn.injection.accessor;

import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(LivingEntity.class)
public interface LivingEntityAccessor {

    @Accessor("noJumpDelay")
    void setJumpCooldown(int val);
    @Accessor("attackStrengthTicker")
    int leader$attackTicks();

    @Accessor("attackStrengthTicker")
    void leader$attackTicks(int ticks);

    @Accessor("speed")
    float leader$movementSpeed();
}
