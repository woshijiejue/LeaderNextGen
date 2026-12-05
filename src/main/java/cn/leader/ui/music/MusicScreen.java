package cn.leader.ui.music;

import cn.leader.util.IMinecraft;
import cn.leader.module.impl.client.NetEaseMusic;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

public final class MusicScreen extends MusicPage implements IMinecraft {
    private Font type;
    private static final int WHITE = 0xFFF1F5F5;
    private static final int SUBTLE = 0xFFADC1CB;
    private static final int ICE = 0xFF99DADB;
    private static final int BATCH = 32;
    private record SearchView(String input, String term, List<CloudMusic.Song> songs, int page, int offset, boolean more, String notice) {}
    private static SearchView lastView = new SearchView("", "", List.of(), 0, 0, false, "");
    private final Screen parent;
    private final MusicArtwork artwork = MusicArtwork.SHARED;
    private final List<TrackButton> results = new ArrayList<>();
    private List<CloudMusic.Song> songs = List.of();
    private EditBox input;
    private Control searchButton, account, previousPage, nextPage, previousTrack, nextTrack, pause, order;
    private String notice = "";
    private String pendingQuery;
    private Thread searchWorker;
    private long searchNumber;
    private String resultTerm;
    private int nextOffset;
    private boolean hasMore;
    private int page, left, top, right, bottom, trackX, trackWidth, inputY, artSize;
    private boolean wide;
    private String titleLabel = "", artistLabel = "", lyricLabel = "", statusLabel = "", noticeLabel = "", timeLabel = "";
    private String oldLyric, oldStatus, oldNotice;
    private long displayedId = -1;
    private int lastSecond = -1, lastDuration = -1, timeWidth;

    public MusicScreen(Screen parent) {
        super(Component.literal("网易云音乐"));
        this.parent = parent;
        songs = lastView.songs();
        page = lastView.page();
        notice = lastView.notice();
        resultTerm = lastView.term();
        nextOffset = lastView.offset();
        hasMore = lastView.more();
    }

    @Override
    protected void init() {
        CloudAccount.prepare();
        type = MusicFont.from(font);
        int panelWidth = Math.min(width - 12, 570);
        int panelHeight = Math.min(height - 12, 292);
        left = (width - panelWidth) / 2;
        top = (height - panelHeight) / 2;
        right = left + panelWidth;
        bottom = top + panelHeight;
        wide = panelWidth >= 365 && panelHeight >= 205;
        artSize = wide ? Math.min(146, Math.min(panelWidth / 3 - 17, panelHeight - 128)) : 42;
        trackX = wide ? left + artSize + 36 : left + 12;
        trackWidth = right - 12 - trackX;
        inputY = top + (wide ? 43 : 92);
        String query = input == null ? lastView.input() : input.getValue();
        input = addRenderableWidget(new EditBox(type, trackX + 7, inputY + 5, trackWidth - 60, 13, Component.literal("歌曲或歌手")));
        input.setBordered(false);
        input.setTextColor(WHITE);
        input.setHint(Component.literal("搜索歌曲或歌手"));
        input.setMaxLength(100);
        input.setValue(query);
        searchButton = control("搜索", right - 58, inputY, 46, 21, this::search);
        input.setResponder(value -> updateSearchButton());
        updateSearchButton();
        control("返回", right - 47, top + 6, 35, 17, this::onClose);
        account = control(CloudAccount.signedIn() ? "我的账号" : "扫码登录", right - 105, top + 6, 54, 17,
                () -> mc.setScreenAndShow(new MusicAccountScreen(this)));
        control("歌单", right - 145, top + 6, 36, 17, () -> mc.setScreenAndShow(
                CloudAccount.signedIn() ? new MusicCollectionScreen(this, false) : new MusicAccountScreen(this)));
        control("队列", right - 185, top + 6, 36, 17,
                () -> mc.setScreenAndShow(new MusicCollectionScreen(this, true)));
        results.clear();
        int listY = inputY + 27;
        for (int row = 0; row < 8 && listY + (row + 1) * 21 <= bottom - 52; row++) {
            results.add(addRenderableWidget(new TrackButton(trackX, listY + row * 21, trackWidth)));
        }
        previousPage = control("‹", right - 60, bottom - 49, 22, 15, () -> turnPage(-1));
        nextPage = control("›", right - 36, bottom - 49, 24, 15, () -> turnPage(1));
        previousPage.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("上一页")));
        nextPage.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("下一页")));
        int middle = width / 2;
        previousTrack = control("上首", middle - 66, bottom - 23, 38, 17, () -> CloudMusic.skip(-1));
        pause = control("播放", middle - 24, bottom - 23, 48, 17, CloudMusic::togglePause);
        nextTrack = control("下首", middle + 28, bottom - 23, 38, 17, () -> CloudMusic.skip(1));
        order = control(CloudMusic.orderLabel(), left + 12, bottom - 23, 58, 17, () -> {
            CloudMusic.cycleOrder();
            settings().playOrder.setValue(CloudMusic.orderLabel());
            order.setMessage(Component.literal(CloudMusic.orderLabel()));
        });
        addRenderableWidget(new VolumeSlider(right - 78, bottom - 23));
        turnPage(0);
        displayedId = -1;
        oldStatus = oldNotice = oldLyric = null;
        lastSecond = -1;
        updatePlayback();
        setInitialFocus(input);
    }

    private Control control(String label, int x, int y, int width, int height, Runnable action) {
        return addRenderableWidget(new Control(label, x, y, width, height, action));
    }

    private void turnPage(int step) {
        int rows = Math.max(1, results.size());
        int last = Math.max(0, (songs.size() - 1) / rows);
        if (step > 0 && page == last && hasMore && pendingQuery == null) {
            loadSearch(resultTerm, nextOffset);
            return;
        }
        page = Math.clamp(page + step, 0, last);
        previousPage.active = page > 0;
        nextPage.active = page < last || (hasMore && pendingQuery == null);
        previousPage.visible = nextPage.visible = last > 0 || hasMore;
        for (int row = 0; row < results.size(); row++) results.get(row).bind(page * rows + row);
    }

    private void search() {
        String query = input.getValue().strip();
        if (query.isEmpty() || query.equals(pendingQuery)) return;
        loadSearch(query, 0);
    }

    private void loadSearch(String query, int offset) {
        if (searchWorker != null) searchWorker.interrupt();
        long number = ++searchNumber;
        pendingQuery = query;
        updateSearchButton();
        notice = "正在搜索…";
        searchWorker = Thread.ofVirtual().name("Leader song search").start(() -> {
            try {
                var response = NetEaseService.search(query, offset, BATCH);
                mc.execute(() -> finish(number, query, offset, response));
            } catch (Exception failure) {
                mc.execute(() -> finish(number, query, offset, null));
            }
        });
    }

    private void updateSearchButton() {
        String query = input.getValue().strip();
        searchButton.active = !query.isEmpty() && !query.equals(pendingQuery);
    }

    private void finish(long number, String query, int offset, NetEaseService.SearchPage response) {
        if (number != searchNumber) return;
        searchWorker = null;
        pendingQuery = null;
        if (response == null) {
            notice = "搜索失败，请重试";
        } else {
            var merged = new java.util.LinkedHashMap<Long, CloudMusic.Song>();
            if (offset > 0) for (var song : songs) merged.put(song.id(), song);
            int previousSize = merged.size();
            for (var song : response.songs()) merged.putIfAbsent(song.id(), song);
            songs = List.copyOf(merged.values());
            nextOffset = offset + BATCH;
            resultTerm = query;
            hasMore = response.hasMore() && songs.size() > previousSize;
            page = previousSize / Math.max(1, results.size());
            notice = songs.isEmpty() ? "未找到歌曲" : songs.size() + " 首歌曲";
        }
        if (mc.gui.screen() != this) return;
        updateSearchButton();
        turnPage(0);
        if (response != null && input.getValue().strip().equals(query) && (input.isFocused() || searchButton.isFocused())
                && !results.isEmpty() && results.getFirst().visible) setFocused(results.getFirst());
    }

    @Override
    public boolean keyPressed(KeyEvent key) {
        if (input.isFocused() && (key.key() == GLFW.GLFW_KEY_ENTER || key.key() == GLFW.GLFW_KEY_KP_ENTER)) {
            search();
            return true;
        }
        if (key.key() == GLFW.GLFW_KEY_PAGE_DOWN || key.key() == GLFW.GLFW_KEY_PAGE_UP) {
            turnPage(key.key() == GLFW.GLFW_KEY_PAGE_DOWN ? 1 : -1);
            return true;
        }
        return super.keyPressed(key);
    }

    @Override
    public void tick() {
        super.tick();
        updatePlayback();
        String label = CloudAccount.signedIn() ? "我的账号" : "扫码登录";
        if (!label.equals(account.getMessage().getString())) account.setMessage(Component.literal(label));
    }

    private void updatePlayback() {
        long id = CloudMusic.songId();
        pause.active = id != 0;
        String label = CloudMusic.playing() ? "暂停" : "播放";
        if (!pause.getMessage().getString().equals(label)) pause.setMessage(Component.literal(label));
        previousTrack.active = nextTrack.active = CloudMusic.hasQueue();
        int textRoom = wide ? artSize + 3 : right - left - artSize - 35;
        if (displayedId != id) {
            displayedId = id;
            titleLabel = fit(id != 0 ? CloudMusic.title() : "尚未播放", textRoom);
            artistLabel = fit(id != 0 ? CloudMusic.artist() : "搜索后点选歌曲", textRoom);
        }
        String lyric = CloudMusic.lyric(0);
        if (!lyric.equals(oldLyric)) lyricLabel = fit(oldLyric = lyric, textRoom);
        String status = id == 0 ? "" : CloudMusic.status();
        if (!status.equals(oldStatus)) statusLabel = fit(oldStatus = status, right - left - 120);
        if (!notice.equals(oldNotice)) noticeLabel = fit(oldNotice = notice, trackWidth - 53);
        int seconds = CloudMusic.positionSeconds(), duration = CloudMusic.durationSeconds();
        if (seconds != lastSecond || duration != lastDuration) {
            lastSecond = seconds;
            lastDuration = duration;
            timeLabel = clock(seconds) + " / " + clock(duration);
            timeWidth = type.width(timeLabel);
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        super.extractRenderState(graphics, mouseX, mouseY, delta);
        MusicFont.heading(graphics, type, "网易云音乐", left + 14, top + 8);
        int artY = top + (wide ? 43 : 33);
        artwork.draw(graphics, left + 13, artY, artSize);
        int titleX = wide ? left + 13 : left + artSize + 23;
        int titleY = wide ? artY + artSize + 7 : artY + 2;
        graphics.text(type, titleLabel, titleX, titleY, WHITE, false);
        graphics.text(type, artistLabel, titleX, titleY + 13, SUBTLE, false);
        if (titleY + 36 < bottom - 37) graphics.text(type, lyricLabel, titleX, titleY + 28, ICE, false);
        if (wide) graphics.text(type, noticeLabel, trackX, bottom - 45, SUBTLE, false);
        float fraction = lastDuration > 0 ? Math.clamp(CloudMusic.positionMillis() / (1000F * lastDuration), 0, 1) : 0;
        graphics.fill(left + 13, bottom - 31, right - 13, bottom - 29, 0xFF465661);
        graphics.fill(left + 13, bottom - 31, left + 13 + Math.round(fraction * (right - left - 26)), bottom - 29, ICE);
        String footer = !wide && !noticeLabel.isEmpty() ? noticeLabel : statusLabel;
        if (!footer.isEmpty()) graphics.text(type, footer, left + 13, bottom - 45, SUBTLE, false);
        int timeRight = wide ? trackX - 20 : right - 76;
        if (timeRight - timeWidth > left + 13 + type.width(footer) + 4) {
            graphics.text(type, timeLabel, timeRight - timeWidth, bottom - 45, SUBTLE, false);
        }
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        super.extractBackground(graphics, mouseX, mouseY, delta);
        graphics.fill(left + 3, top + 4, right + 3, bottom + 4, 0x64101926);
        graphics.fillGradient(left, top, right, bottom, 0xF31E303F, 0xFA15232F);
        if (wide) {
            graphics.fillGradient(left + 1, top + 28, trackX - 10, bottom - 35,
                    artwork.sleeveColor(), 0x0A243444);
            int coverTop = top + 43;
            graphics.fill(left + 15, coverTop + 3, left + artSize + 15, coverTop + artSize + 3, 0x73071018);
            graphics.outline(left + 12, coverTop - 1, artSize + 2, artSize + 2, 0x525F7990);
        }
        graphics.outline(left, top, right - left, bottom - top, 0x5E7292A6);
        graphics.fill(left + 12, top + 27, right - 12, top + 28, 0x44688794);
        graphics.fill(trackX, inputY, right - 60, inputY + 21, 0xFF162630);
        graphics.outline(trackX, inputY, trackWidth - 48, 21, input.isFocused() ? 0xFF76B3BC : 0xFF526573);
        if (wide) graphics.fill(trackX - 11, top + 39, trackX - 10, bottom - 39, 0x466F8693);
    }

    private String fit(String value, int space) {
        if (space <= 0) return "";
        if (type.width(value) <= space) return value;
        return type.plainSubstrByWidth(value, Math.max(0, space - type.width("…"))) + "…";
    }

    private static String clock(int seconds) {
        return seconds / 60 + ":" + (seconds % 60 < 10 ? "0" : "") + seconds % 60;
    }

    private NetEaseMusic settings() {
        return instance.getModuleManager().getModule(NetEaseMusic.class);
    }

    private final class VolumeSlider extends AbstractSliderButton {
        VolumeSlider(int x, int y) {
            super(x, y, 66, 17, Component.empty(), CloudMusic.volume() / 100.0);
            updateMessage();
        }

        @Override protected void updateMessage() {
            setMessage(Component.literal("音量 " + Math.round(value * 100) + "%"));
        }

        @Override protected void applyValue() {
            int percent = (int) Math.round(value * 100);
            CloudMusic.setVolume(percent);
            settings().volume.setValue(percent);
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT && CloudMusic.canSeek()
                && event.x() >= left + 13 && event.x() <= right - 13
                && event.y() >= bottom - 33 && event.y() < bottom - 25) {
            CloudMusic.seek((event.x() - left - 13) / Math.max(1, right - left - 26));
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    private class Control extends Button {
        Control(String label, int x, int y, int width, int height, Runnable action) {
            super(x, y, width, height, Component.literal(label), button -> action.run(), DEFAULT_NARRATION);
        }

        @Override
        protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
            boolean lit = active && isHoveredOrFocused();
            int x = getX(), y = getY();
            boolean transport = this == previousTrack || this == nextTrack || this == pause;
            if (this == pause && active) {
                graphics.fillGradient(x, y, x + getWidth(), y + getHeight(), lit ? 0xFFE0FAF6 : 0xFFC4E7E4, 0xFF92C4CC);
            } else if (lit || !transport) {
                graphics.fill(x, y, x + getWidth(), y + getHeight(), lit ? 0xCA4F6D7F : 0x80354D5B);
            }
            if (isFocused()) graphics.outline(x, y, getWidth(), getHeight(), ICE);
            int color = active ? WHITE : 0xFF81929B;
            if (transport) {
                int centerX = x + getWidth() / 2, centerY = y + getHeight() / 2;
                if (this == pause && active) color = 0xFF19333F;
                if (this == pause && CloudMusic.playing()) {
                    graphics.fill(centerX - 3, centerY - 4, centerX - 1, centerY + 5, color);
                    graphics.fill(centerX + 1, centerY - 4, centerX + 3, centerY + 5, color);
                } else {
                    int direction = this == previousTrack ? -1 : 1;
                    for (int column = 0; column < 5; column++) {
                        int at = centerX + direction * (column - 2);
                        graphics.fill(at, centerY - 4 + column, at + 1, centerY + 5 - column, color);
                    }
                    if (this != pause) {
                        int bar = centerX + 5 * direction;
                        graphics.fill(bar, centerY - 4, bar + 1, centerY + 5, color);
                    }
                }
                return;
            }
            graphics.text(type, getMessage(), x + (getWidth() - type.width(getMessage())) / 2, y + (getHeight() - type.lineHeight) / 2, color, false);
        }
    }

    private class TrackButton extends Button {
        private int index;
        private int clockWidth;
        private String numberText;
        private String titleText = "", artistText = "", clockText = "";

        TrackButton(int x, int y, int width) {
            super(x, y, width, 20, Component.empty(), button -> ((TrackButton) button).select(), DEFAULT_NARRATION);
        }

        private void select() { CloudMusic.playFrom(songs, index); }

        private void bind(int slot) {
            index = slot;
            visible = slot < songs.size();
            if (!visible) return;
            var song = songs.get(slot);
            titleText = fit(song.title(), getWidth() - 57);
            artistText = fit(song.artist(), getWidth() - 57);
            clockText = clock(song.duration());
            clockWidth = type.width(clockText);
            numberText = Integer.toString(slot + 1);
            setMessage(Component.literal(song.title() + " · " + song.artist()));
        }

        @Override
        protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
            int x = getX(), y = getY();
            boolean selected = CloudMusic.songId() == songs.get(index).id();
            if (selected || isHoveredOrFocused()) {
                graphics.fillGradient(x, y, x + getWidth(), y + 20, selected ? 0x85475F71 : 0x70415765, 0x482E4452);
            }
            graphics.horizontalLine(x + 19, x + getWidth() - 4, y + 20, 0x205A7082);
            if (isFocused()) graphics.fill(x, y + 2, x + 2, y + 18, ICE);
            if (selected) {
                for (int bar = 0; bar < 3; bar++) {
                    int height = CloudMusic.playing() ? 3 + (int) (3 * (1 + Math.sin(CloudMusic.positionMillis() * 0.007 + bar * 2))) : 3;
                    graphics.fill(x + 5 + bar * 3, y + 14 - height, x + 7 + bar * 3, y + 14, ICE);
                }
            } else graphics.text(type, numberText, x + 6, y + 6, 0xFF95A9B9, false);
            graphics.text(type, titleText, x + 19, y + 1, selected ? ICE : WHITE, false);
            graphics.text(type, artistText, x + 19, y + 11, SUBTLE, false);
            graphics.text(type, clockText, x + getWidth() - clockWidth - 4, y + 6, SUBTLE, false);
        }
    }

    @Override
    public void onClose() {
        lastView = new SearchView(input.getValue(), resultTerm, songs, page, nextOffset, hasMore, pendingQuery == null ? notice : "");
        if (searchWorker != null) {
            searchNumber++;
            searchWorker.interrupt();
            searchWorker = null;
            pendingQuery = null;
        }
        mc.setScreenAndShow(parent);
    }
}
