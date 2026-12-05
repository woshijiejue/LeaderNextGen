package cn.leader.ui.music;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public abstract class MusicPage extends Screen {
    protected MusicPage(Component title) {
        super(title);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        graphics.fillGradient(0, 0, width, height, 0xC1172839, 0xF0101923);
        minecraft.gui.hud.extractDeferredSubtitles();
    }
}
