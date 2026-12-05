package cn.leader.ui.music;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

final class PlaybackQueue {
    private enum Order {
        SEQUENTIAL("顺序播放"), REPEAT_ONE("单曲循环"), SHUFFLE("随机播放");

        final String label;
        Order(String label) { this.label = label; }
    }

    private List<CloudMusic.Song> songs = List.of();
    private List<Integer> sequence = List.of();
    private int cursor;
    private Order order = Order.SEQUENTIAL;

    void replace(List<CloudMusic.Song> selection, int index) {
        Objects.checkIndex(index, selection.size());
        songs = List.copyOf(selection);
        rebuild(index);
    }

    void clear() {
        songs = List.of();
        sequence = List.of();
        cursor = 0;
    }

    List<CloudMusic.Song> songs() { return songs; }
    int index() { return songs.isEmpty() ? -1 : sequence.get(cursor); }
    CloudMusic.Song current() { return songs.get(index()); }
    String orderLabel() { return order.label; }

    void select(int index) {
        Objects.checkIndex(index, songs.size());
        cursor = order == Order.SHUFFLE ? sequence.indexOf(index) : index;
    }

    void advance(int offset, boolean automatic) {
        if (!automatic || order != Order.REPEAT_ONE)
            cursor = Math.floorMod((long) cursor + offset, sequence.size());
    }

    void cycleOrder() {
        setOrder(switch (order) {
            case SEQUENTIAL -> Order.REPEAT_ONE;
            case REPEAT_ONE -> Order.SHUFFLE;
            case SHUFFLE -> Order.SEQUENTIAL;
        });
    }

    void setOrder(String label) {
        for (Order value : Order.values()) {
            if (value.label.equals(label)) setOrder(value);
        }
    }

    private void setOrder(Order value) {
        if (order == value) return;
        int index = index();
        order = value;
        if (index >= 0) rebuild(index);
    }

    private void rebuild(int index) {
        var indices = new ArrayList<Integer>(songs.size());
        for (int i = 0; i < songs.size(); i++) indices.add(i);
        if (order == Order.SHUFFLE) Collections.shuffle(indices);
        sequence = indices;
        select(index);
    }
}
