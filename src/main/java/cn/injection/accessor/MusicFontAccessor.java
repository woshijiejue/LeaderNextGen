package cn.injection.accessor;

import net.minecraft.client.gui.Font;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Font.class)
public interface MusicFontAccessor {
    @Accessor("provider")
    Font.Provider leader$fontProvider();
}
