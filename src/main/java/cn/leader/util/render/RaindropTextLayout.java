package cn.leader.util.render;

import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class RaindropTextLayout {
    // At 1080p, one glyph unit is at most 2.7 px. Keep long phrases under 13% of the viewport.
    static float scale(float depth, float projectionX, float projectionY, float width) {
        if (!(depth > 0F && width > 0F)) return 0F;
        float heightLimit = 0.005F * depth / Math.abs(projectionY);
        float widthLimit = 0.26F * depth / (Math.abs(projectionX) * width);
        return Math.min(0.0155F, Math.min(heightLimit, widthLimit));
    }

    static List<String> split(String line) {
        List<String> phrases = new ArrayList<>();
        BreakIterator graphemes = BreakIterator.getCharacterInstance(Locale.ROOT);
        graphemes.setText(line);
        for (int start = 0; start < line.length() && phrases.size() < 8;) {
            int end = start;
            int lastSpace = start;
            int units = 0;
            while (end < line.length()) {
                int c = line.codePointAt(end);
                if (Character.isWhitespace(c)) lastSpace = end;
                units += c >= 0x2E80 ? 2 : 1;
                if (units > 16) {
                    if (lastSpace > start) end = lastSpace;
                    break;
                }
                end = graphemes.following(end);
            }
            String phrase = line.substring(start, end).strip();
            if (!phrase.isEmpty()) phrases.add(phrase);
            start = end;
            while (start < line.length() && Character.isWhitespace(line.codePointAt(start))) {
                start += Character.charCount(line.codePointAt(start));
            }
        }
        return phrases;
    }

    private RaindropTextLayout() {}
}
