package cn.leader.ui.font.base;

import net.minecraft.ChatFormatting;
import org.jetbrains.skija.Font;
import org.jetbrains.skija.Path;
import org.jetbrains.skija.Point;
import org.jetbrains.skija.TextBlob;
import org.jetbrains.skija.shaper.RunHandler;
import org.jetbrains.skija.shaper.RunInfo;
import org.jetbrains.skija.shaper.ShapingOptions;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class FontCache {
    public static final int BASE_COLOR = -1;

    private final Map<String, TextRecord> cache;

    public FontCache(int maxCapacity) {
        this.cache = new LinkedHashMap<>(256, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, TextRecord> eldest) {
                if (size() > maxCapacity) {
                    eldest.getValue().close();
                    return true;
                }
                return false;
            }
        };
    }

    public TextRecord get(String text, SkiaFont font) {
        return cache.computeIfAbsent(text, key -> new TextRecord(key, font));
    }

    public void clear() {
        cache.values().forEach(TextRecord::close);
        cache.clear();
    }

    public static class TextRecord {
        public final Segment[] segments;
        public final float width;

        public TextRecord(String text, SkiaFont font) {
            List<Segment> segmentList = new ArrayList<>();
            int color = BASE_COLOR;
            float width = 0;

            StringBuilder buffer = new StringBuilder();
            boolean bufferFallback = false;

            for (int i = 0; i < text.length(); ) {
                int codePoint = text.codePointAt(i);
                int length = Character.charCount(codePoint);

                if (codePoint == '\u00a7' && i + 1 < text.length()) {
                    width += flush(buffer, segmentList, color, bufferFallback, font);
                    ChatFormatting format = ChatFormatting.getByCode(text.charAt(i + 1));
                    if (format != null) {
                        if (format == ChatFormatting.RESET) {
                            color = BASE_COLOR;
                        } else {
                            Integer formatColor = colorOf(format);
                            if (formatColor != null) {
                                color = formatColor;
                            }
                        }
                    }
                    i += 2;
                    continue;
                }

                boolean needsFallback = font.getFallback() != null
                        && !Character.isWhitespace(codePoint)
                        && font.getFont().getUTF32Glyph(codePoint) == 0;

                if (!buffer.isEmpty() && needsFallback != bufferFallback) {
                    width += flush(buffer, segmentList, color, bufferFallback, font);
                }

                bufferFallback = needsFallback;
                buffer.appendCodePoint(codePoint);
                i += length;
            }

            width += flush(buffer, segmentList, color, bufferFallback, font);

            this.segments = segmentList.toArray(new Segment[0]);
            this.width = width;
        }

        private static Integer colorOf(ChatFormatting format) {
            return switch (format) {
                case BLACK -> 0x000000;
                case DARK_BLUE -> 0x0000AA;
                case DARK_GREEN -> 0x00AA00;
                case DARK_AQUA -> 0x00AAAA;
                case DARK_RED -> 0xAA0000;
                case DARK_PURPLE -> 0xAA00AA;
                case GOLD -> 0xFFAA00;
                case GRAY -> 0xAAAAAA;
                case DARK_GRAY -> 0x555555;
                case BLUE -> 0x5555FF;
                case GREEN -> 0x55FF55;
                case AQUA -> 0x55FFFF;
                case RED -> 0xFF5555;
                case LIGHT_PURPLE -> 0xFF55FF;
                case YELLOW -> 0xFFFF55;
                case WHITE -> 0xFFFFFF;
                default -> null;
            };
        }

        private static float flush(StringBuilder buffer, List<Segment> list, int color, boolean fallback, SkiaFont font) {
            if (buffer.isEmpty()) return 0;
            String str = buffer.toString();
            buffer.setLength(0);
            Font target = fallback ? font.getFallback() : font.getFont();
            TextBlob blob = font.getShaper().shape(str, target);
            float width = target.measureTextWidth(str);
            Float firstBaseline = blob.getFirstBaseline();
            float blobBaseline = firstBaseline == null ? 0.0F : firstBaseline;
            list.add(new Segment(blob, str, color, width, fallback, blobBaseline));
            return width;
        }

        public void close() {
            for (Segment seg : segments) {
                seg.close();
            }
        }
    }

    static final class Segment {
        final TextBlob blob;
        final int color;
        final float width;
        final boolean fallback;
        final float blobBaseline;
        private final String text;
        private Path outline;
        private boolean outlineResolved;

        Segment(TextBlob blob, String text, int color, float width, boolean fallback, float blobBaseline) {
            this.blob = blob;
            this.text = text;
            this.color = color;
            this.width = width;
            this.fallback = fallback;
            this.blobBaseline = blobBaseline;
        }

        Path outline(SkiaFont font) {
            if (!outlineResolved) {
                Path path = new Path();
                try {
                    OutlineRuns runs = new OutlineRuns(path);
                    font.getShaper().shape(text, fallback ? font.getFallback() : font.getFont(),
                            ShapingOptions.DEFAULT, Float.MAX_VALUE, runs);
                    if (runs.complete) outline = path;
                } finally {
                    if (outline == null) path.close();
                }
                outlineResolved = true;
            }
            return outline;
        }

        void close() {
            blob.close();
            if (outline != null) outline.close();
        }
    }

    // ClickGUI labels are single lines. Build their paths from the shaped runs,
    // including the actual fallback typeface selected for each run.
    private static final class OutlineRuns implements RunHandler {
        private final Path path;
        private float advance;
        private boolean complete = true;
        private boolean started;

        OutlineRuns(Path path) {
            this.path = path;
        }

        @Override public void beginLine() {
            if (started) complete = false;
            started = true;
        }
        @Override public void runInfo(RunInfo info) {}
        @Override public void commitRunInfo() {}
        @Override public Point runOffset(RunInfo info) { return new Point(advance, 0F); }
        @Override public void commitLine() {}

        @Override
        public void commitRun(RunInfo info, short[] glyphs, Point[] positions, int[] clusters) {
            if (!complete) return;
            try (Font font = info.getFont()) {
                for (int i = 0; i < glyphs.length; i++) {
                    try (Path glyph = font.getPath(glyphs[i])) {
                        if (glyph == null) {
                            complete = false;
                            return;
                        }
                        if (!glyph.isEmpty()) path.addPath(glyph, positions[i].getX(), positions[i].getY());
                    }
                }
            }
            advance += info.getAdvanceX();
        }
    }
}
