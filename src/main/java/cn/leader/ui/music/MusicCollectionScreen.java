package cn.leader.ui.music;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

final class MusicCollectionScreen extends MusicPage {
    private final MusicScreen parent;
    private final boolean queue;
    private final List<Button> rows = new ArrayList<>();
    private List<MusicLibrary.Playlist> playlists = List.of();
    private List<CloudMusic.Song> songs = List.of();
    private MusicLibrary.Playlist selected;
    private CompletableFuture<?> request;
    private int generation, revision, page, playlistPage;
    private int left, top, panelWidth, panelHeight;
    private boolean opened;
    private String status = "";
    private Font face;
    private Button previous, next, reload;

    MusicCollectionScreen(MusicScreen parent, boolean queue) {
        super(Component.literal(queue ? "播放队列" : "我的歌单"));
        this.parent = parent;
        this.queue = queue;
    }

    @Override
    protected void init() {
        face = MusicFont.from(font);
        panelWidth = Math.min(420, width - 16);
        panelHeight = Math.min(275, height - 16);
        left = (width - panelWidth) / 2;
        top = (height - panelHeight) / 2;
        int right = left + panelWidth;
        addButton("返回", right - 51, top + 6, 40, 18, this::onClose);
        reload = addButton("刷新", right - 96, top + 6, 40, 18, this::refresh);
        rows.clear();
        for (int y = top + 36; y + 22 <= top + panelHeight - 30; y += 23) {
            int row = rows.size();
            rows.add(addButton("", left + 10, y, panelWidth - 20, 22, () -> select(row)));
        }
        previous = addButton("上一页", right - 108, top + panelHeight - 25, 47, 18, () -> changePage(-1));
        next = addButton("下一页", right - 57, top + panelHeight - 25, 47, 18, () -> changePage(1));
        if (!opened) {
            opened = true;
            refresh();
        } else bind();
    }

    private Button addButton(String text, int x, int y, int w, int h, Runnable click) {
        return addRenderableWidget(Button.builder(Component.literal(text), button -> click.run()).bounds(x, y, w, h).build());
    }

    private void cancelLoad() {
        generation++;
        if (request != null) request.cancel(true);
        request = null;
    }

    private void refresh() {
        cancelLoad();
        int ticket = generation;
        if (queue) {
            songs = CloudMusic.queueSongs();
            status = songs.isEmpty() ? "队列为空" : "";
            if (!songs.isEmpty()) page = Math.max(0, CloudMusic.queueIndex()) / Math.max(1, rows.size());
            bind();
            return;
        }
        revision = CloudAccount.revision();
        status = "正在读取…";
        if (selected == null) {
            playlists = List.of();
            var future = MusicLibrary.playlists();
            request = future;
            future.whenComplete((result, error) -> minecraft.execute(() -> {
                if (!accept(ticket)) return;
                if (error == null) playlists = result;
                finish(error);
            }));
        } else {
            songs = List.of();
            var future = MusicLibrary.tracks(selected.id());
            request = future;
            future.whenComplete((result, error) -> minecraft.execute(() -> {
                if (!accept(ticket)) return;
                if (error == null) songs = result;
                finish(error);
            }));
        }
        bind();
    }

    private boolean accept(int ticket) {
        return ticket == generation && revision == CloudAccount.revision();
    }

    private void finish(Throwable error) {
        request = null;
        status = error != null ? "读取失败，可点击刷新重试" : size() == 0 ? "暂无内容" : "";
        bind();
    }

    private int size() {
        return queue || selected != null ? songs.size() : playlists.size();
    }

    private void changePage(int step) {
        page += step;
        bind();
    }

    private void bind() {
        int perPage = Math.max(1, rows.size());
        int last = Math.max(0, (size() - 1) / perPage);
        page = Math.clamp(page, 0, last);
        previous.active = page > 0;
        next.active = page < last;
        reload.active = request == null;
        for (int row = 0; row < rows.size(); row++) {
            Button button = rows.get(row);
            int index = page * perPage + row;
            button.visible = index < size();
            if (!button.visible) continue;
            String label;
            if (queue || selected != null) {
                var song = songs.get(index);
                label = (index + 1) + "   " + song.title() + "  ·  " + song.artist();
            } else {
                var list = playlists.get(index);
                label = list.title() + "  ·  " + list.trackCount() + " 首";
            }
            button.setMessage(Component.literal(font.plainSubstrByWidth(label, button.getWidth() - 14)));
        }
    }

    private void select(int row) {
        int index = page * rows.size() + row;
        if (queue) {
            if (!songs.equals(CloudMusic.queueSongs())) { refresh(); return; }
            CloudMusic.playQueued(index);
        } else if (revision != CloudAccount.revision()) {
            return;
        } else if (selected != null) {
            CloudMusic.playFrom(songs, index);
        } else {
            selected = playlists.get(index);
            playlistPage = page;
            page = 0;
            refresh();
            return;
        }
        minecraft.setScreenAndShow(parent);
    }

    @Override
    public void tick() {
        if (!queue && revision != CloudAccount.revision()) minecraft.setScreenAndShow(parent);
    }

    @Override
    public boolean keyPressed(KeyEvent key) {
        if (key.key() == GLFW.GLFW_KEY_PAGE_DOWN || key.key() == GLFW.GLFW_KEY_PAGE_UP) {
            changePage(key.key() == GLFW.GLFW_KEY_PAGE_DOWN ? 1 : -1);
            return true;
        }
        return super.keyPressed(key);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int x, int y, float delta) {
        super.extractBackground(graphics, x, y, delta);
        graphics.fillGradient(left, top, left + panelWidth, top + panelHeight, 0xFA213543, 0xFC162530);
        graphics.outline(left, top, panelWidth, panelHeight, 0x88627E8F);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int x, int y, float delta) {
        super.extractRenderState(graphics, x, y, delta);
        String heading = selected == null ? title.getString() : selected.title();
        MusicFont.heading(graphics, face, face.plainSubstrByWidth(heading, (panelWidth - 120) * 4 / 5), left + 12, top + 9);
        String footer = status.isEmpty() ? "第 " + (page + 1) + " 页，共 " + size() + " 项" : status;
        graphics.text(face, footer, left + 12, top + panelHeight - 20, 0xFFB3C9D0, false);
    }

    @Override
    public void removed() {
        cancelLoad();
        super.removed();
    }

    @Override
    public void onClose() {
        if (selected == null) {
            minecraft.setScreenAndShow(parent);
        } else {
            cancelLoad();
            selected = null;
            songs = List.of();
            page = playlistPage;
            status = playlists.isEmpty() ? "暂无内容" : "";
            bind();
        }
    }
}
