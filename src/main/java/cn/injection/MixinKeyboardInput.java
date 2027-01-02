package cn.injection;

import cn.leader.event.impl.MoveInputEvent;
import cn.leader.module.impl.combat.velocity.Velocity;
import cn.leader.util.IMinecraft;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec2;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardInput.class)
public abstract class MixinKeyboardInput extends ClientInput implements IMinecraft {

    @Inject(method = "tick", at = @At("TAIL"))
    private void leaderNextgen$tick(CallbackInfo ci) {
        Vec2 move = this.getMoveVector();
        Input keys = this.keyPresses;

        MoveInputEvent event = new MoveInputEvent(move.y, move.x, keys.jump(), keys.shift(), keys.sprint());
        instance.getEventManager().call(event);
        // Keep the lateral key selected by MoveFix, then rebuild vanilla's normalized digital input.
        boolean prediction = Velocity.windowActive();
        if (prediction) event.setForward(1F);

        this.keyPresses = new Input(
                event.getForward() > 0.0F,
                event.getForward() < 0.0F,
                event.getStrafe() > 0.0F,
                event.getStrafe() < 0.0F,
                event.isJumping(),
                event.isSneaking(),
                event.isSprint()
        );
        this.moveVector = prediction
                ? new Vec2(keyPresses.left() ? 1F : keyPresses.right() ? -1F : 0F, 1F).normalized()
                : new Vec2(event.getStrafe(), event.getForward());
    }
}
