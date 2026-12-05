package cn.leader.ui.music;

import cn.injection.accessor.MusicFontAccessor;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GlyphSource;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.font.glyphs.EffectGlyph;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.resources.Identifier;

final class MusicFont {
    private static final FontDescription FACE = new FontDescription.Resource(Identifier.fromNamespaceAndPath("leadernextgen", "music"));

    static Font from(Font original) {
        Font.Provider provider = ((MusicFontAccessor) original).leader$fontProvider();
        return new Font(new Font.Provider() {
            @Override public GlyphSource glyphs(FontDescription description) {
                return provider.glyphs(FontDescription.DEFAULT.equals(description) ? FACE : description);
            }
            @Override public EffectGlyph effect() { return provider.effect(); }
        });
    }

    static void heading(GuiGraphicsExtractor graphics, Font face, String title, int left, int top) {
        var pose = graphics.pose();
        pose.pushMatrix();
        pose.translate(left, top);
        pose.scale(1.25F, 1.25F);
        graphics.text(face, title, 0, 0, 0xFFF1F5F5, false);
        pose.popMatrix();
    }

    private MusicFont() {}
}
